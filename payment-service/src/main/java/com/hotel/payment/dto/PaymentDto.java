package com.hotel.payment.dto;

/** The answer to booking-service (service to service). Same shape as booking's PaymentDto. */
public record PaymentDto(String paymentId, String status, long amountCents, String currency) {
}
