package com.hotel.payment.provider;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A pretend payment provider for development and demos. No money, no network.
 * The "card" is a token picked by the guest on the booking page:
 *
 *   tok_success      -> money taken
 *   tok_declined     -> CARD_DECLINED
 *   tok_insufficient -> INSUFFICIENT_FUNDS
 *   tok_expired      -> EXPIRED_CARD
 *   tok_error        -> PROVIDER_ERROR
 *   tok_timeout      -> NO ANSWER (the money WAS taken at the provider, but we never hear back).
 *                       lookupCharge() later reveals the truth, exactly like a real provider would.
 *
 * Charges are remembered in memory, so after a restart of this service a "timeout" payment is no longer
 * known to the simulator (it then answers NOT_FOUND and reconciliation fails the payment after the grace time).
 * That is fine for a simulator; a real provider keeps its own records.
 */
@Component
@ConditionalOnProperty(name = "payment.provider.type", havingValue = "simulated", matchIfMissing = true)
public class SimulatedProvider implements PaymentProvider {

    /** paymentId -> final result the provider "really" has. */
    private final Map<String, Result> charges = new ConcurrentHashMap<>();
    /** refundId -> result (makes refunds idempotent). */
    private final Map<String, Result> refunds = new ConcurrentHashMap<>();
    private final long latencyMs;

    public SimulatedProvider(@Value("${payment.provider.simulated-latency-ms:200}") long latencyMs) {
        this.latencyMs = latencyMs;
    }

    @Override
    public Result charge(String paymentId, long amountCents, String currency, String methodToken) {
        pretendToWork();
        // Idempotent: the same payment id always gets the same answer.
        Result truth = charges.computeIfAbsent(paymentId, id -> decide(methodToken));
        // For tok_timeout the truth is stored (success) but the caller is told "no answer".
        if ("tok_timeout".equals(methodToken)) {
            return Result.timeout();
        }
        return truth;
    }

    @Override
    public Result lookupCharge(String paymentId) {
        Result truth = charges.get(paymentId);
        return truth == null ? Result.notFound() : truth;
    }

    @Override
    public Result refund(String refundId, String chargeProviderRef, long amountCents, String currency) {
        pretendToWork();
        return refunds.computeIfAbsent(refundId, id -> Result.ok("sim_re_" + UUID.randomUUID().toString().substring(0, 8)));
    }

    /** The provider's real decision for a token. */
    private static Result decide(String token) {
        if (token == null) {
            return Result.declined("CARD_DECLINED");
        }
        return switch (token) {
            case "tok_success", "tok_timeout" -> Result.ok("sim_ch_" + UUID.randomUUID().toString().substring(0, 8));
            case "tok_insufficient" -> Result.declined("INSUFFICIENT_FUNDS");
            case "tok_expired" -> Result.declined("EXPIRED_CARD");
            case "tok_error" -> Result.declined("PROVIDER_ERROR");
            default -> Result.declined("CARD_DECLINED");   // tok_declined and anything unknown
        };
    }

    private void pretendToWork() {
        try {
            Thread.sleep(latencyMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
