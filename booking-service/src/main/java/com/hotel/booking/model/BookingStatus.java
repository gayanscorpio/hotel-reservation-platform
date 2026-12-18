package com.hotel.booking.model;

/**
 * Every state a booking can be in. The allowed moves between states are enforced in ONE place,
 * BookingStateService, using atomic "update ... where status in (...)" statements.
 *
 *   HELD ──pay──▶ PAYMENT_PENDING ──ok──▶ CONFIRMED ──cancel(free)──▶ REFUND_PENDING ──▶ REFUNDED
 *     │                 │                     └──cancel(late)──▶ CANCELLED
 *     │                 └──declined──▶ PAYMENT_FAILED ──pay again──▶ PAYMENT_PENDING
 *     ├──hold timeout──▶ EXPIRED         (also from PAYMENT_FAILED)
 *     └──user cancels──▶ CANCELLED       (also from PAYMENT_FAILED)
 */
public enum BookingStatus {
    HELD,             // rooms are held for a limited time, nothing charged
    PAYMENT_PENDING,  // payment started, waiting for the payment-service result (Kafka event)
    PAYMENT_FAILED,   // card declined or provider error; the guest may retry while the hold lasts
    CONFIRMED,        // paid; confirmation email is sent by notification-service
    EXPIRED,          // hold ran out before payment
    CANCELLED,        // cancelled by the guest (no refund due, or nothing was paid)
    REFUND_PENDING,   // cancelled after payment; payment-service is refunding
    REFUNDED;         // refund finished

    /** The guest may start (or restart) payment only from these states. */
    public boolean canPay() {
        return this == HELD || this == PAYMENT_FAILED;
    }

    /**
     * The guest may cancel from these states. PAYMENT_PENDING is deliberately excluded: money may be moving
     * right now, so cancelling would race with the payment result. The guest waits for the outcome.
     */
    public boolean canCancel() {
        return this == HELD || this == PAYMENT_FAILED || this == CONFIRMED;
    }
}
