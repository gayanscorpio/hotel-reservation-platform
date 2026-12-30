package com.hotel.booking.service;

import com.hotel.booking.client.HotelClient;
import com.hotel.booking.client.PaymentClient;
import com.hotel.booking.dto.Dtos.BookingView;
import com.hotel.booking.dto.Dtos.CreateBookingRequest;
import com.hotel.booking.dto.Dtos.HistoryEntry;
import com.hotel.booking.dto.Dtos.HotelHoldResponse;
import com.hotel.booking.dto.Dtos.PaymentDto;
import com.hotel.booking.dto.Dtos.PaymentIntentView;
import com.hotel.booking.dto.Dtos.SupportView;
import com.hotel.booking.model.Booking;
import com.hotel.booking.model.BookingStatus;
import com.hotel.booking.repository.BookingRepository;
import com.hotel.common.time.StayRules;
import com.hotel.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Booking use cases (the "front door": controllers call only this class).
 * The state machine itself lives in BookingStateService; this class orchestrates the steps around it.
 *
 *   HELD ──pay──▶ PAYMENT_PENDING ──payment ok──▶ CONFIRMED ──cancel──▶ CANCELLED / REFUND_PENDING
 *    │               │  └─payment failed─▶ PAYMENT_FAILED ──pay again──▶ PAYMENT_PENDING
 *    └─ hold expires ─▶ EXPIRED   (late payment: re-hold the room, or refund; see BookingProcessManager)
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final BookingRepository repo;
    private final BookingStateService states;
    private final HotelClient hotels;
    private final PaymentClient payments;
    private final int payHoldSeconds;   // booking.pay-hold-seconds: hold length once payment starts (900 = 15 min)
    private final int maxPaymentAttempts;   // booking.max-payment-attempts


    public BookingService(BookingRepository repo, BookingStateService states, HotelClient hotels,
                          PaymentClient payments, @Value("${booking.pay-hold-seconds:900}") int payHoldSeconds, @Value("${booking.max-payment-attempts:3}") int maxPaymentAttempts) {
        this.repo = repo;
        this.states = states;
        this.hotels = hotels;
        this.payments = payments;
        this.payHoldSeconds = payHoldSeconds;
        this.maxPaymentAttempts = maxPaymentAttempts;
    }

    /**
     * Step 1 of a booking: hold the room. The hotel service takes the stock atomically; only then is our booking
     * row written. If we crash in between, the hold has no booking and the hotel's sweeper frees it after it
     * expires. Hold length (booking.hold-seconds) is applied inside HotelClient.
     */
    public BookingView create(String userId, CreateBookingRequest req, String idempotencyKey) {
        if (idempotencyKey != null) {
            if (idempotencyKey.isBlank() || idempotencyKey.length() > 64) {
                throw ApiException.badRequest("BAD_IDEMPOTENCY_KEY", "Idempotency-Key must be 1 to 64 characters");
            }
            // The same click again: same booking, no second hold.
            var existing = repo.findByUserAndKey(userId, idempotencyKey);
            if (existing.isPresent()) {
                return BookingMapper.toView(existing.get());
            }
        }
        int nights = StayRules.nights(req.checkIn(), req.checkOut());   // validates the stay too

        String ref = BookingReferences.next();
        HotelHoldResponse hold = hotels.hold(ref, req);                 // 409 -> SOLD_OUT

        Booking booking;
        try {
            booking = repo.insertHeld(userId, ref, idempotencyKey, req, hold);   // row + first history line, one tx
        } catch (DuplicateKeyException sameKeyRaced) {
            if (idempotencyKey == null) {
                throw sameKeyRaced;                                     // no key was sent, so not a double click
            }
            hotels.release(ref);                                        // two parallel clicks: keep the first booking
            return repo.findByUserAndKey(userId, idempotencyKey).map(BookingMapper::toView)
                    .orElseThrow(() -> sameKeyRaced);
        } catch (RuntimeException other) {
            hotels.release(ref);                                        // any other failure: free the rooms, then fail
            throw other;
        }
        log.info("booking {} created for user {}: {} night(s), total {} cents", ref, userId, nights,
                hold.totalCents());
        return BookingMapper.toView(booking);
    }

    /**
     * Step 2: start a payment attempt. The hold is extended so the stock stays reserved while the guest pays,
     * the payment service creates the payment for the amount WE stored (never the browser's), and only then does
     * the booking move to PAYMENT_PENDING (with the new hold expiry). Asking twice while a payment is pending
     * returns the same payment.
     */
    public PaymentIntentView pay(String userId, String ref) {
        Booking b = owned(userId, ref);
        
        if (b.paymentAttempt() >= maxPaymentAttempts) {
            throw ApiException.conflict("TOO_MANY_ATTEMPTS", "Payment failed too many times. Please start a new booking.");
        }

        if (b.status() == BookingStatus.PAYMENT_PENDING && b.paymentId() != null) {
            return new PaymentIntentView(b.paymentId(), b.totalCents(), b.currency(), "PAYMENT_PENDING");
        }
        if (!b.status().canPay()) {
            throw ApiException.conflict("NOT_PAYABLE", "This booking cannot be paid (" + b.status() + ")");
        }
        if (b.holdExpiresAt() != null && b.holdExpiresAt().isBefore(Instant.now())) {
            throw ApiException.gone("HOLD_EXPIRED", "The hold on this room has expired. Please search again.");
        }

        hotels.extendHold(ref);                                         // 409 "HOLD_EXPIRED" if already given up

        // Attempt number is part of the idempotency key: a network retry of the same attempt gives the same
        // payment; a retry after a FAILED payment is a new attempt.
        PaymentDto payment = payments.createPayment(ref, userId, b.totalCents(), b.currency(),
                b.paymentAttempt() + 1);

        // Atomic compare-and-set (HELD / PAYMENT_FAILED -> PAYMENT_PENDING) + stores paymentId and new expiry.
        states.markPaymentPending(ref, payment.paymentId(), Instant.now().plusSeconds(payHoldSeconds));
        return new PaymentIntentView(payment.paymentId(), b.totalCents(), b.currency(), "PAYMENT_PENDING");
    }

    /**
     * Cancels a booking. BookingStateService decides what that means:
     *   HELD / PAYMENT_FAILED -> CANCELLED (nothing was charged)
     *   CONFIRMED, free window -> REFUND_PENDING (payment-service refunds, guest gets the emails)
     *   CONFIRMED, too late    -> CANCELLED, no refund
     * Cancelling twice is harmless.
     */
    public BookingView cancel(String userId, String ref) {
        Booking b = owned(userId, ref);
        if (b.status() == BookingStatus.CANCELLED) {
            return BookingMapper.toView(b);
        }
        var result = states.cancel(ref);       // 409 if the state does not allow cancelling (e.g. PAYMENT_PENDING)
        releaseStock(ref);                     // after the commit; a failure here is retried by BookingJobs
        return BookingMapper.toView(result.booking());
    }

    public BookingView get(String userId, String ref) {
        return BookingMapper.toView(owned(userId, ref));
    }

    public List<BookingView> mine(String userId) {
        return repo.findByUser(userId).stream().map(BookingMapper::toView).toList();
    }

    /** Support agents: the booking plus the timeline of every state it went through. */
    public SupportView supportView(String ref) {
        Booking b = repo.findByReference(ref).orElseThrow(() -> ApiException.notFound("Booking"));
        List<HistoryEntry> history = repo.history(ref).stream().map(BookingMapper::toApi).toList();
        return new SupportView(BookingMapper.toView(b), history);
    }

    /**
     * Hands the stock back to the hotel. If the hotel service is down the "release pending" flag stays set and
     * BookingJobs retries. Safe to call repeatedly.
     */
    public void releaseStock(String ref) {
        if (hotels.release(ref)) {
            repo.clearStockReleasePending(ref);
        }
    }

    /** A booking is only visible to its owner; for anybody else it simply does not exist (no information leak). */
    private Booking owned(String userId, String ref) {
        return repo.findByReference(ref).filter(b -> b.userId().equals(userId))
                .orElseThrow(() -> ApiException.notFound("Booking"));
    }
}
