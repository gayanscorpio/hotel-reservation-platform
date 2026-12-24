package com.hotel.payment.dto;

/**
 * What booking-service sends to POST /internal/payments.
 * Field names must match booking-service's PaymentClient record exactly.
 * The Idempotency-Key HEADER is the source of truth; the same value is also in the body.
 */
public record CreatePaymentRequest(
        String bookingRef,
        String userId,
        long amountCents,
        String currency,
        int attempt,
        String idempotencyKey) {
}
