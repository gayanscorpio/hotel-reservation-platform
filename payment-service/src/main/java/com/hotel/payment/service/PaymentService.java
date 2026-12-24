package com.hotel.payment.service;

import com.hotel.common.web.ApiException;
import com.hotel.payment.component.PaymentEvents;
import com.hotel.payment.config.PaymentProperties;
import com.hotel.payment.dto.ConfirmRequest;
import com.hotel.payment.dto.CreatePaymentRequest;
import com.hotel.payment.dto.PaymentDto;
import com.hotel.payment.dto.PaymentView;
import com.hotel.payment.model.Payment;
import com.hotel.payment.model.PaymentStatus;
import com.hotel.payment.provider.PaymentProvider;
import com.hotel.payment.repository.PaymentRepository;
import com.hotel.payment.util.Ids;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

/**
 * The heart of payment-service: create a payment, let the guest pay it, settle it, tell booking-service.
 *
 * Three rules everything here follows:
 *  1. IDEMPOTENT: asking twice gives the same payment; pressing Pay twice never charges twice.
 *  2. NO DATABASE TRANSACTION AROUND THE PROVIDER CALL: a slow provider must not hold database locks.
 *     Pattern: (a) claim CREATED->PROCESSING, (b) call provider, (c) settle + write event in ONE short transaction.
 *  3. "I DON'T KNOW" IS A STATE: a provider timeout becomes UNKNOWN, never FAILED, because the money may have moved.
 *
 * Card data never reaches this service - only a methodToken.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final PaymentProvider provider;
    private final PaymentEvents events;
    private final TransactionTemplate tx;
    private final PaymentProperties props;

    public PaymentService(PaymentRepository payments, PaymentProvider provider, PaymentEvents events,
                          TransactionTemplate tx, PaymentProperties props) {
        this.payments = payments;
        this.provider = provider;
        this.events = events;
        this.tx = tx;
        this.props = props;
    }

    // ------------------------------------------------------------------ 1. create (called by booking-service)

    /** Creates the payment request for one booking attempt, or returns the one that already exists. */
    public PaymentDto create(CreatePaymentRequest req, String idempotencyKeyHeader) {
        String key = idempotencyKeyHeader != null && !idempotencyKeyHeader.isBlank() ? idempotencyKeyHeader : req.idempotencyKey();
        validate(req, key);

        // Same key already used? Then this is a retry: answer with the original (after checking it is the same request).
        var existing = payments.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            return toDto(sameRequestOrConflict(existing.get(), req));
        }

        Payment fresh = new Payment(Ids.newId("pay"), req.bookingRef(), req.userId(), req.amountCents(),
                req.currency().toUpperCase(), req.attempt(), key, PaymentStatus.CREATED, null, null,
                Ids.nowUtc(), Ids.nowUtc());
        try {
            payments.insert(fresh);
            log.info("payment created id={} booking={} attempt={} amountCents={}", fresh.id(), fresh.bookingRef(), fresh.attempt(), fresh.amountCents());
            return toDto(fresh);
        } catch (DuplicateKeyException race) {
            // Two identical requests arrived at the same moment; the database let only one in. Return the winner.
            Payment winner = payments.findByIdempotencyKey(key)
                    .or(() -> payments.findByBookingAndAttempt(req.bookingRef(), req.attempt()))
                    .orElseThrow(() -> race);
            return toDto(sameRequestOrConflict(winner, req));
        }
    }

    private void validate(CreatePaymentRequest req, String key) {
        if (key == null || key.isBlank() || key.length() > 80) {
            throw ApiException.badRequest("BAD_IDEMPOTENCY_KEY", "Idempotency-Key must be 1 to 80 characters");
        }
        if (req.bookingRef() == null || req.bookingRef().isBlank() || req.userId() == null || req.userId().isBlank()) {
            throw ApiException.badRequest("BAD_REQUEST", "bookingRef and userId are required");
        }
        if (req.attempt() < 1) {
            throw ApiException.badRequest("BAD_REQUEST", "attempt must be 1 or more");
        }
        if (req.amountCents() <= 0 || req.amountCents() > props.maxAmountCents()) {
            throw ApiException.badRequest("BAD_AMOUNT", "amountCents must be between 1 and " + props.maxAmountCents());
        }
        if (req.currency() == null || !props.allowedCurrencies().contains(req.currency().toUpperCase())) {
            throw ApiException.badRequest("BAD_CURRENCY", "Currency not supported: " + req.currency());
        }
    }

    /** A repeated key must carry the same booking, amount and currency; otherwise it is a client bug. */
    private Payment sameRequestOrConflict(Payment p, CreatePaymentRequest req) {
        boolean same = p.bookingRef().equals(req.bookingRef()) && p.amountCents() == req.amountCents()
                && p.currency().equalsIgnoreCase(req.currency()) && p.attempt() == req.attempt();
        if (!same) {
            throw ApiException.conflict("IDEMPOTENCY_MISMATCH", "This Idempotency-Key was already used for a different payment");
        }
        return p;
    }

    // ------------------------------------------------------------------ 2. read

    /** Used by booking-service to look at a payment (404 means: unknown id). */
    public PaymentDto get(String paymentId) {
        return toDto(payments.findById(paymentId).orElseThrow(() -> ApiException.notFound("Payment")));
    }

    /** The guest looks at his own payment. Somebody else's payment looks exactly like "not found". */
    public PaymentView getForGuest(String paymentId, String userId) {
        return toView(ownedBy(paymentId, userId));
    }

    private Payment ownedBy(String paymentId, String userId) {
        Payment p = payments.findById(paymentId).orElseThrow(() -> ApiException.notFound("Payment"));
        if (!p.userId().equals(userId)) {
            throw ApiException.notFound("Payment");
        }
        return p;
    }

    // ------------------------------------------------------------------ 3. confirm (the guest pays)

    /** The guest pressed Pay. Safe to call again and again: only the first call reaches the provider. */
    public PaymentView confirm(String paymentId, ConfirmRequest body, String userId) {
        if (body == null || body.methodToken() == null || body.methodToken().isBlank() || body.methodToken().length() > 80) {
            throw ApiException.badRequest("BAD_METHOD", "methodToken is required");
        }
        Payment p = ownedBy(paymentId, userId);

        // Already settled, or someone is on it: just show the current state (idempotent).
        if (p.status() != PaymentStatus.CREATED) {
            return toView(p);
        }
        // A payment request nobody paid for 30 minutes is too old (the booking hold is long gone).
        if (Duration.between(p.createdAt(), Ids.nowUtc()).getSeconds() > props.intentTtlSeconds()) {
            throw ApiException.gone("PAYMENT_EXPIRED", "This payment request has expired. Please start the booking again.");
        }

        // (a) Claim it. If two requests race, exactly one gets true; the other just reports the state.
        if (!payments.transition(p.id(), PaymentStatus.CREATED, PaymentStatus.PROCESSING, Ids.nowUtc())) {
            return toView(payments.findById(p.id()).orElse(p));
        }

        // (b) Talk to the provider. NO transaction is open here.
        PaymentProvider.Result r;
        try {
            r = provider.charge(p.id(), p.amountCents(), p.currency(), body.methodToken());
        } catch (RuntimeException e) {
            // We cannot tell whether the provider charged. Unknown, never "failed".
            log.warn("provider error for payment {}: {}", p.id(), e.toString());
            r = PaymentProvider.Result.timeout();
        }

        // (c) Settle.
        applyOutcome(p, r);
        return toView(payments.findById(p.id()).orElse(p));
    }

    // ------------------------------------------------------------------ 4. settle (confirm, webhook and reconciliation all use this)

    /**
     * Turns a provider answer into the final state, in ONE short transaction together with the outgoing event.
     * Returns true if THIS call did the settling (so exactly one caller ever publishes the event).
     */
    public boolean applyOutcome(Payment p, PaymentProvider.Result r) {
        switch (r.outcome()) {
            case SUCCEEDED:
                return settle(p, PaymentStatus.SUCCEEDED, null, r.providerRef());
            case DECLINED:
                return settle(p, PaymentStatus.FAILED, r.failureCode() == null ? "CARD_DECLINED" : r.failureCode(), null);
            case TIMEOUT:
                // Not final: remember "unknown". Reconciliation asks the provider later. No event yet.
                payments.transition(p.id(), PaymentStatus.PROCESSING, PaymentStatus.UNKNOWN, Ids.nowUtc());
                return false;
            default:
                return false;   // NOT_FOUND is handled by the reconciliation job (it knows about the grace time)
        }
    }

    private boolean settle(Payment p, PaymentStatus to, String failureCode, String providerRef) {
        Boolean won = tx.execute(status -> {
            boolean changed = payments.settle(p.id(), List.of(PaymentStatus.PROCESSING, PaymentStatus.UNKNOWN),
                    to, failureCode, providerRef, Ids.nowUtc());
            if (!changed) {
                return false;                       // somebody else already settled it
            }
            if (to == PaymentStatus.SUCCEEDED) {
                events.paymentSucceeded(p.bookingRef(), p.id(), p.amountCents());
            } else {
                events.paymentFailed(p.bookingRef(), p.id(), failureCode, p.attempt());
            }
            return true;
        });
        boolean did = Boolean.TRUE.equals(won);
        if (did) {
            log.info("payment {} -> {} booking={} code={}", p.id(), to, p.bookingRef(), failureCode);
        }
        return did;
    }

    // ------------------------------------------------------------------ mapping

    private static PaymentDto toDto(Payment p) {
        return new PaymentDto(p.id(), p.status().name(), p.amountCents(), p.currency());
    }

    private static PaymentView toView(Payment p) {
        return new PaymentView(p.id(), p.status().name(), p.amountCents(), p.currency(), p.failureCode());
    }
}
