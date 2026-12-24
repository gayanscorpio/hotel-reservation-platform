package com.hotel.payment.provider;

/**
 * The only door to the outside money world (Stripe, Windcave, POLi ...). Everything else in this service
 * talks to THIS interface, so replacing the simulator by a real provider means writing one new class.
 *
 * Rules every implementation must follow:
 *  - charge() and refund() must be idempotent for the same id (a retry must never take money twice).
 *  - A network timeout must be reported as Outcome.TIMEOUT (we do not know), never as a failure.
 */
public interface PaymentProvider {

    /** Take money. paymentId doubles as the provider-side idempotency key. */
    Result charge(String paymentId, long amountCents, String currency, String methodToken);

    /** Ask what happened to an earlier charge (used by reconciliation). */
    Result lookupCharge(String paymentId);

    /** Give money back. refundId is the provider-side idempotency key. */
    Result refund(String refundId, String chargeProviderRef, long amountCents, String currency);

    enum Outcome {
        SUCCEEDED,   // money moved
        DECLINED,    // provider said no (see failureCode)
        TIMEOUT,     // no answer: outcome unknown
        NOT_FOUND    // provider never heard of this id (lookup only)
    }

    record Result(Outcome outcome, String providerRef, String failureCode) {
        public static Result ok(String providerRef) { return new Result(Outcome.SUCCEEDED, providerRef, null); }
        public static Result declined(String code) { return new Result(Outcome.DECLINED, null, code); }
        public static Result timeout() { return new Result(Outcome.TIMEOUT, null, null); }
        public static Result notFound() { return new Result(Outcome.NOT_FOUND, null, null); }
    }
}
