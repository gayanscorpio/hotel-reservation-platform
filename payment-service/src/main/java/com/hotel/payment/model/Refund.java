package com.hotel.payment.model;

import java.time.LocalDateTime;

/** One row of the refund table. */
public record Refund(
        String id,
        String paymentId,
        String bookingRef,
        long amountCents,
        String reason,
        RefundStatus status,
        String failureCode,
        String providerRef,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
