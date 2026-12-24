package com.hotel.payment.model;

/**
 * Life of one payment attempt.
 *
 *   CREATED     booking-service asked for a payment; nobody has paid yet.
 *   PROCESSING  the guest pressed Pay; we are talking to the provider right now.
 *   UNKNOWN     the provider did not answer in time: the money MAY have been taken. We must not guess.
 *               The reconciliation job asks the provider later.
 *   SUCCEEDED   money taken (final).
 *   FAILED      no money taken (final).
 */
public enum PaymentStatus {
    CREATED, PROCESSING, UNKNOWN, SUCCEEDED, FAILED;

    /** True when nothing can change any more. */
    public boolean isFinal() {
        return this == SUCCEEDED || this == FAILED;
    }
}
