package com.hotel.booking.service;

import com.hotel.booking.client.HotelClient;
import com.hotel.booking.dto.Dtos.HotelHoldRequest;
import com.hotel.booking.model.Booking;
import com.hotel.booking.model.BookingStatus;
import com.hotel.booking.model.Events;
import com.hotel.booking.repository.BookingRepository;
import com.hotel.common.outbox.InboxRepository;
import com.hotel.common.outbox.IncomingEvent;
import com.hotel.common.outbox.OutboxRepository;
import com.hotel.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.Map;

/**
 * Reacts to payment events (the saga). Rules that make it safe: - remote calls
 * (hotel service) happen BEFORE the database transaction and are idempotent, so
 * a Kafka redelivery can repeat them; - the state change, the outbox event and
 * the inbox "processed" mark happen in ONE transaction (the Runnable passed to
 * states.transition); - if the state change returns false, somebody else moved
 * the booking first. We then LOOK AGAIN at the booking instead of just dropping
 * the event, because dropping a "paid" event would keep the guest's money
 * without a room.
 */
@Service
public class BookingProcessManager {

	public static final String CONSUMER = "booking-service";
	private static final String TOPIC = BookingStateService.TOPIC;
	private static final Logger log = LoggerFactory.getLogger(BookingProcessManager.class);

	private final BookingRepository repo;
	private final HotelClient hotels;
	private final BookingStateService states;
	private final OutboxRepository outbox;
	private final InboxRepository inbox;
    private final BookingService bookings;      // used only to hand the room back (releaseStock) after the commit
	private final int maxPaymentAttempts; // booking.max-payment-attempts: after this many failed attempts the failure
											// is final

	public BookingProcessManager(BookingRepository repo, HotelClient hotels, BookingStateService states,
			OutboxRepository outbox, InboxRepository inbox, BookingService bookings,
			@Value("${booking.max-payment-attempts:3}") int maxPaymentAttempts) {
		this.repo = repo;
		this.hotels = hotels;
		this.states = states;
		this.outbox = outbox;
		this.inbox = inbox;
		this.bookings = bookings;
		this.maxPaymentAttempts = maxPaymentAttempts;
	}

	// ---------------------------------------------------------------------------------------------
	// payment.succeeded
	// ---------------------------------------------------------------------------------------------

	/**
	 * The money arrived: confirm the booking (the normal case), or deal with a
	 * payment that came too late.
	 */
	public void onPaymentSucceeded(IncomingEvent e) {
		String ref = e.text("bookingRef");
		String paymentId = e.text("paymentId");
		long amount = e.number("amountCents");

		Booking b = repo.findByReference(ref).orElse(null);
		if (b == null) {
			log.warn("PaymentSucceeded for unknown booking {}", ref);
			done(e);
			return;
		}
		if (amount != b.totalCents()) {
			// Not expected (the amount comes from our own total). Do not guess: log loudly,
			// continue as normal.
			log.error("Payment {} for booking {} is {} cents but the booking total is {}", paymentId, ref, amount,
					b.totalCents());
		}
		switch (b.status()) {
		case HELD, PAYMENT_PENDING, PAYMENT_FAILED -> confirmBooking(b, e, paymentId, amount);
		case EXPIRED -> lateSuccess(b, e, paymentId, amount); // paid after the hold expired
		case CANCELLED -> refundOnly(b, e, paymentId, amount, "BOOKING_ALREADY_CANCELLED");
		default -> done(e); // CONFIRMED, REFUND_*: already handled
		}
	}

	/**
	 * Normal case. Remote confirm first (idempotent), then one transaction: state +
	 * event + inbox mark.
	 */
	private void confirmBooking(Booking b, IncomingEvent e, String paymentId, long amount) {
		String ref = b.reference();
		try {
			hotels.confirm(b.holdId()); // idempotent: held units become booked units
		} catch (ApiException ex) {
			if (ex.status() == HttpStatus.GONE || ex.status() == HttpStatus.NOT_FOUND) {
				lateSuccess(b, e, paymentId, amount); // the hold was already released
				return;
			}
			throw ex; // hotel service trouble: Kafka retries this message
		}

		boolean moved = states.transition(ref,
				EnumSet.of(BookingStatus.HELD, BookingStatus.PAYMENT_PENDING, BookingStatus.PAYMENT_FAILED),
				BookingStatus.CONFIRMED, "payment succeeded", () -> {
					repo.setPaymentId(ref, paymentId);
					outbox.add(TOPIC, ref, "BookingConfirmed", Events.bookingData(b)); // -> notification service
					inbox.markProcessed(e.eventId(), CONSUMER);
				});
		if (moved) {
			return;
		}

		// Someone moved the booking between our read and our write (for example the
		// expiry job).
		Booking now = repo.findByReference(ref).orElse(b);
		switch (now.status()) {
		case EXPIRED, CANCELLED -> {
			hotels.release(b.holdId()); // give back the room we just confirmed (never throws)
			refundOnly(now, e, paymentId, amount, "BOOKING_ENDED_DURING_PAYMENT");
		}
		default -> done(e); // already CONFIRMED / REFUND_*: nothing left to do
		}
	}

	/**
	 * Paid after the hold expired: try to take the room again; if somebody else has
	 * it by now, refund automatically. The new hold key is deterministic (ref +
	 * "-L1"), so a retry reuses the same hold.
	 */
	private void lateSuccess(Booking b, IncomingEvent e, String paymentId, long amount) {
		String ref = b.reference();
		String newHoldRef = ref + "-L1";
		try {
			hotels.hold(new HotelHoldRequest(newHoldRef, b.roomTypeId(), b.checkIn().toString(),
					b.checkOut().toString(), b.units(), b.guests(), 300));
			hotels.confirm(newHoldRef);
		} catch (ApiException ex) {
			if (ex.status() == HttpStatus.CONFLICT || ex.status() == HttpStatus.GONE) {
				refundOnly(b, e, paymentId, amount, "ROOM_NO_LONGER_AVAILABLE");
				return;
			}
			throw ex;
		}

		boolean moved = states.transition(ref, EnumSet.of(BookingStatus.EXPIRED), BookingStatus.CONFIRMED,
				"late payment: the room was held again", () -> {
					repo.setHoldRef(ref, newHoldRef);
					repo.setPaymentId(ref, paymentId);
					outbox.add(TOPIC, ref, "BookingConfirmed", Events.bookingData(b));
					inbox.markProcessed(e.eventId(), CONSUMER);
				});
		if (moved) {
			return;
		}
		Booking now = repo.findByReference(ref).orElse(b);
		if (now.status() != BookingStatus.CONFIRMED) {
			hotels.release(newHoldRef); // we hold a room for a booking that is not confirmed
		}
		done(e);
	}

	/**
	 * Money was taken but the room cannot be given: refund everything and tell the
	 * guest.
	 */
	private void refundOnly(Booking b, IncomingEvent e, String paymentId, long amount, String reason) {
		String ref = b.reference();
		boolean moved = states.transition(ref, EnumSet.of(BookingStatus.EXPIRED, BookingStatus.CANCELLED),
				BookingStatus.REFUND_PENDING, "paid too late: " + reason, () -> {
					repo.setPaymentId(ref, paymentId);
					repo.setRefund(ref, amount, "REQUESTED");
					Map<String, Object> data = Events.bookingData(b);
					data.put("refundCents", amount);
					data.put("reason", reason);
					outbox.add(TOPIC, ref, "BookingCancelled", data);
					outbox.add(TOPIC, ref, "RefundRequested", Events.refundRequested(ref, paymentId, amount, reason));
					inbox.markProcessed(e.eventId(), CONSUMER);
				});
		if (!moved) {
			done(e);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// payment.failed
	// ---------------------------------------------------------------------------------------------

	/**
     * Declined or provider error.
     *  - Attempt below the limit: PAYMENT_PENDING -> PAYMENT_FAILED. Nothing is published; the UI shows the error
     *    and the guest can pay again while the hold lasts.
     *  - Last allowed attempt: the booking ends. PAYMENT_PENDING -> EXPIRED, the stock is marked "release pending",
     *    and BookingPaymentFailed (the one email) goes to the outbox, all in ONE transaction. After the commit the
     *    room is handed back at once. BookingExpired is NOT published, so the guest gets a single email.
     */
	public void onPaymentFailed(IncomingEvent e) {
		String ref = e.text("bookingRef");
		String code = e.text("failureCode");
		Booking b = repo.findByReference(ref).orElse(null); // reads the booking row
		if (b == null) {
			done(e);
			return;
		}

		boolean finalFailure = b.paymentAttempt() >= maxPaymentAttempts; // attempts started so far, including this one
		log.info("booking {} payment failed: attempt {} of max {} -> {}", ref, b.paymentAttempt(),
                maxPaymentAttempts, finalFailure ? "FINAL, booking ends, room released" : "retry allowed, no email");
		
		boolean moved;
		if (finalFailure) {
			moved = states.transition(ref, EnumSet.of(BookingStatus.PAYMENT_PENDING), BookingStatus.EXPIRED,
					"Payment failed on the last allowed attempt (" + code + "), room released", () -> {
						repo.markStockReleasePending(ref);
						Map<String, Object> data = Events.bookingData(b);
						data.put("attempt", e.number("attempt"));
						data.put("failureCode", code);
						outbox.add(TOPIC, ref, "BookingPaymentFailed", data); // -> the one 'payment failed' email
						inbox.markProcessed(e.eventId(), CONSUMER);
					});
			if (moved) {
				bookings.releaseStock(ref); // remote call after the commit; if hotel-service is down, BookingJobs retries
			}
		} else {
			moved = states.transition(ref, EnumSet.of(BookingStatus.PAYMENT_PENDING), BookingStatus.PAYMENT_FAILED,
					"payment declined: " + code, code, () -> inbox.markProcessed(e.eventId(), CONSUMER));
		}
		if (!moved) {
			done(e);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// refund.succeeded
	// ---------------------------------------------------------------------------------------------

	/**
	 * payment-service finished the refund: REFUND_PENDING -> REFUNDED, tell the
	 * guest.
	 */
	public void onRefundSucceeded(IncomingEvent e) {
		String ref = e.text("bookingRef");
		long amount = e.number("amountCents");
		Booking b = repo.findByReference(ref).orElse(null);
		if (b == null) {
			done(e);
			return;
		}
		states.inTransaction(() -> {
			if (repo.updateStatus(ref, EnumSet.of(BookingStatus.REFUND_PENDING), BookingStatus.REFUNDED, null) == 1) {
				repo.addHistory(ref, BookingStatus.REFUNDED, "refund completed");
			}
			repo.setRefund(ref, amount, "REFUNDED");
			Map<String, Object> data = Events.bookingData(b);
			data.put("refundCents", amount);
			outbox.add(TOPIC, ref, "BookingRefunded", data); // -> refund email
			inbox.markProcessed(e.eventId(), CONSUMER);
		});
	}

	private void done(IncomingEvent e) {
		inbox.markProcessed(e.eventId(), CONSUMER);
	}
}
