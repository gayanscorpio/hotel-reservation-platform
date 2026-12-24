package com.hotel.payment.model;

import java.time.LocalDateTime;

/** One row of the payment table (immutable snapshot; the repository changes rows with conditional UPDATEs). */
public record Payment(
        String id,
        String bookingRef,
        String userId,
        long amountCents,          // whole cents: 12345 = NZD 123.45
        String currency,
        int attempt,
        String idempotencyKey,
        PaymentStatus status,
        String failureCode,        // only when FAILED
        String providerRef,        // the provider's id for the charge (needed to refund)
        LocalDateTime createdAt,   // UTC
        LocalDateTime updatedAt) { // UTC
}
