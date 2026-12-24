package com.hotel.payment.dto;

/** What the guest's browser receives (same fields as the React type PaymentView). */
public record PaymentView(String paymentId, String status, long amountCents, String currency, String failureCode) {
}
