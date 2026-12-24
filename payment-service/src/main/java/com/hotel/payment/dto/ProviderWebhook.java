package com.hotel.payment.dto;

/**
 * Message the provider posts to /webhooks/provider when a payment that looked "unknown" finally settles.
 * outcome is SUCCEEDED or FAILED. timestamp is epoch seconds (stops old messages being replayed).
 */
public record ProviderWebhook(String paymentId, String outcome, String providerRef, String failureCode, long timestamp) {
}
