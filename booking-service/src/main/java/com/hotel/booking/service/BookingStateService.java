package com.hotel.booking.service;

import com.hotel.booking.model.Booking;
import com.hotel.booking.model.BookingStatus;
import com.hotel.booking.model.Events;
import com.hotel.booking.repository.BookingRepository;
import com.hotel.common.outbox.OutboxRepository;
import com.hotel.common.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;

/**
 * The booking STATE MACHINE. The only class that changes a booking's status.
 *
 * Every change follows the same three rules:
 *  1. Atomic compare-and-set: "update ... where status in (<allowed states>)". If it changes 0 rows, someone
 *     else already moved the booking, so our change is not applied (no lost updates, no double transitions).
 *  2. A history line is written in the SAME transaction (audit trail for support).
 *  3. Outbox events (and, for Kafka consumers, the inbox "processed" mark) are written in the SAME transaction
 *     through the hook passed to {@link #transition}. So "status changed", "event will be published" and
 *     "message handled" are one atomic fact.
 *
 * No remote calls here (hotel-service, payment-service): a remote call inside a DB transaction would hold a
 * connection open while waiting on the network. Callers do the remote part before or after.
 *
 * Who uses what:
 *   guest actions  -> markPaymentPending, cancel                         (BookingService)
 *   expiry job     -> expire                                             (BookingJobs)
 *   Kafka events   -> transition / inTransaction                         (BookingProcessManager)
 */
@Service
public class BookingStateService {

    /** Kafka topic for everything other services need to know about bookings (keyed by booking reference). */
    public static final String TOPIC = "booking.events";

    private final BookingRepository repo;
    private final OutboxRepository outbox;

    public BookingStateService(BookingRepository repo, OutboxRepository outbox) {
        this.repo = repo;
        this.outbox = outbox;
    }

    /** What cancel() did, so the caller knows whether the rooms must be handed back to hotel-service. */
    public record CancelResult(Booking booking, boolean releaseRooms) {
    }

    // ---------------------------------------------------------------------------------------------
    // Generic building blocks (used by BookingProcessManager)
    // ---------------------------------------------------------------------------------------------

    /**
     * Moves a booking from any of {@code from} to {@code to}, atomically.
     * If (and only if) this call made the move, it also writes the history line and then runs {@code inTx}
     * inside the SAME transaction. Put the outbox events and the inbox "processed" mark in {@code inTx}.
     *
     * @return true if this call moved the booking; false if the booking was not in an allowed state
     *         (someone else moved it first). On false nothing was written and {@code inTx} did not run.
     */
    @Transactional
    public boolean transition(String ref, Collection<BookingStatus> from, BookingStatus to, String reason,
                              String failureCode, Runnable inTx) {
        if (repo.updateStatus(ref, from, to, failureCode) == 0) {
            return false;
        }
        repo.addHistory(ref, to, reason);
        if (inTx != null) {
            inTx.run();
        }
        return true;
    }

    /** Same as above without a failure code (everything except PAYMENT_FAILED). */
    @Transactional
    public boolean transition(String ref, Collection<BookingStatus> from, BookingStatus to, String reason,
                              Runnable inTx) {
        return transition(ref, from, to, reason, null, inTx);
    }

    /** Runs {@code work} in one transaction. For events that need several writes but no state compare-and-set. */
    @Transactional
    public void inTransaction(Runnable work) {
        work.run();
    }

    // ---------------------------------------------------------------------------------------------
    // Guest-driven transitions
    // ---------------------------------------------------------------------------------------------

    /**
     * HELD / PAYMENT_FAILED -> PAYMENT_PENDING. Called by BookingService.pay after the payment exists; also moves
     * the stored hold expiry to the extended one.
     * Throws 409 if the booking is in another state (for example it just expired).
     */
    @Transactional
    public void markPaymentPending(String reference, String paymentId, Instant newHoldExpiresAt) {
        int changed = repo.markPaymentPending(reference, paymentId,
                EnumSet.of(BookingStatus.HELD, BookingStatus.PAYMENT_FAILED), newHoldExpiresAt);
        if (changed == 0) {
            throw conflict("NOT_PAYABLE", "This booking can no longer be paid (it may have expired).");
        }
        repo.addHistory(reference, BookingStatus.PAYMENT_PENDING, "Payment started: " + paymentId);
    }

    /**
     * Guest cancels.
     *  - Not paid yet (HELD, PAYMENT_FAILED)        -> CANCELLED.
     *  - Paid, inside the free-cancellation window  -> REFUND_PENDING (payment-service refunds).
     *  - Paid, after the window                     -> CANCELLED, no refund.
     * The rooms are always handed back (the result says so); the "release pending" flag makes sure that happens
     * even if hotel-service is down right now. The free window was fixed at booking time
     * (freeCancellationUntil), so the answer cannot change later.
     */
    @Transactional
    public CancelResult cancel(String reference) {
        Booking b = require(reference);
        BookingStatus from = b.status();
        if (!from.canCancel()) {
            throw conflict("NOT_CANCELLABLE", "This booking cannot be cancelled in its current state.");
        }

        boolean paid = from == BookingStatus.CONFIRMED;
        boolean fullRefund = paid && b.freeCancellationUntil() != null
                && Instant.now().isBefore(b.freeCancellationUntil());
        BookingStatus to = fullRefund ? BookingStatus.REFUND_PENDING : BookingStatus.CANCELLED;

        // CAS from exactly the status we read. If a payment event slipped in meanwhile, this returns 0.
        if (repo.updateStatus(reference, EnumSet.of(from), to, null) == 0) {
            throw conflict("CONCURRENT_CHANGE", "The booking was changed by another request. Please refresh.");
        }
        repo.markStockReleasePending(reference);   // cleared by BookingService.releaseStock once hotel-service confirms
        repo.addHistory(reference, to, fullRefund ? "Cancelled by guest, full refund requested"
                : paid ? "Cancelled by guest after the free-cancellation period, no refund"
                : "Cancelled by guest before payment");

        Map<String, Object> data = Events.bookingData(b);
        if (fullRefund) {
            repo.setRefund(reference, b.totalCents(), "REQUESTED");
            data.put("refundCents", b.totalCents());
            outbox.add(TOPIC, reference, "BookingCancelled", data);
            outbox.add(TOPIC, reference, "RefundRequested",
                    Events.refundRequested(reference, b.paymentId(), b.totalCents(), "CANCELLED_BY_GUEST"));
        } else {
            outbox.add(TOPIC, reference, "BookingCancelled", data);
        }
        return new CancelResult(repo.findByReference(reference).orElseThrow(), true);
    }

    // ---------------------------------------------------------------------------------------------
    // Scheduled-job transition
    // ---------------------------------------------------------------------------------------------

    /**
     * The hold ran out (called by the expiry job). HELD / PAYMENT_FAILED -> EXPIRED.
     * PAYMENT_PENDING is NOT expired: a payment is in flight and its result decides the outcome.
     * Returns true only if THIS call expired it, so the job releases the rooms exactly once.
     */
    @Transactional
    public boolean expire(String reference) {
        Booking b = require(reference);
        return transition(reference, EnumSet.of(BookingStatus.HELD, BookingStatus.PAYMENT_FAILED),
                BookingStatus.EXPIRED, "Hold expired before payment", () -> {
                    repo.markStockReleasePending(reference);
                    outbox.add(TOPIC, reference, "BookingExpired", Events.bookingData(b));
                });
    }

    // ---------------------------------------------------------------------------------------------

    private Booking require(String reference) {
        return repo.findByReference(reference)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"));
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
