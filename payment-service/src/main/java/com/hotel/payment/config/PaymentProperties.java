package com.hotel.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

/**
 * Typed view of the "payment:" block in application.yml, so no class reads raw strings.
 * Spring fills this record from payment.* (kebab-case names map to camelCase).
 */
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(
        Set<String> allowedCurrencies,
        long maxAmountCents,
        long intentTtlSeconds,
        Provider provider,
        Reconcile reconcile,
        Security security) {

    public record Provider(String type, long simulatedLatencyMs, String webhookSecret) { }

    public record Reconcile(long delayMs, long unknownAfterSeconds, long notFoundGraceSeconds,
                            long refundRetryAfterSeconds, int batchSize) { }

    /** internalCallers = token subjects allowed to call /internal/** (the booking-service client id). */
    public record Security(Set<String> internalCallers) { }
}
