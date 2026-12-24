package com.hotel.payment.service;

import com.hotel.payment.component.PaymentEvents;
import com.hotel.payment.model.Payment;
import com.hotel.payment.model.PaymentStatus;
import com.hotel.payment.model.Refund;
import com.hotel.payment.model.RefundStatus;
import com.hotel.payment.provider.PaymentProvider;
import com.hotel.payment.repository.PaymentRepository;
import com.hotel.payment.repository.RefundRepository;
import com.hotel.payment.util.Ids;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Gives money back when booking-service asks (event RefundRequested on topic booking.events).
 *
 * Safe against repeats: the refund table has ONE row per payment (unique key), so a duplicated Kafka message,
 * a retry after a crash, or two service copies at once all lead to the same single refund. The provider call uses
 * the refund id as its idempotency key, so even a repeated provider call never refunds twice.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentProvider provider;
    private final PaymentEvents events;
    private final TransactionTemplate tx;

    public RefundService(PaymentRepository payments, RefundRepository refunds, PaymentProvider provider,
                         PaymentEvents events, TransactionTemplate tx) {
        this.payments = payments;
        this.refunds = refunds;
        this.provider = provider;
        this.events = events;
        this.tx = tx;
    }

    /**
     * Entry point from the Kafka listener.
     * @param paymentId may be null: then the successful payment of the booking is used
     * @param amountCents null or 0 means "refund everything"; larger than the payment is cut down to the payment
     */
    public void requestRefund(String bookingRef, String paymentId, Long amountCents, String reason) {
        Optional<Payment> found = paymentId != null && !paymentId.isBlank()
                ? payments.findById(paymentId)
                : payments.findSucceededByBooking(bookingRef);

        if (found.isEmpty()) {
            log.warn("refund requested for booking {} but there is no such payment - nothing to refund", bookingRef);
            return;
        }
        Payment p = found.get();
        if (p.status() != PaymentStatus.SUCCEEDED) {
            // Nothing was taken (or we do not know yet). Never refund money that was not collected.
            log.warn("refund requested for payment {} in status {} - ignored", p.id(), p.status());
            return;
        }
        long amount = (amountCents == null || amountCents <= 0 || amountCents > p.amountCents()) ? p.amountCents() : amountCents;

        Refund r = new Refund(Ids.newId("ref"), p.id(), p.bookingRef(), amount, reason, RefundStatus.REQUESTED,
                null, null, Ids.nowUtc(), Ids.nowUtc());
        try {
            refunds.insert(r);
        } catch (DuplicateKeyException already) {
            r = refunds.findByPaymentId(p.id()).orElseThrow(() -> already);   // repeat of an earlier request
        }
        process(r, p);
    }

    /** Runs (or re-runs) one refund. Also used by the reconciliation job for refunds that got stuck. */
    public void process(Refund r, Payment p) {
        if (r.status() == RefundStatus.SUCCEEDED || r.status() == RefundStatus.FAILED) {
            return;                                                          // already final
        }
        // REQUESTED -> PROCESSING (only one worker wins). A stuck PROCESSING refund is simply retried.
        if (r.status() == RefundStatus.REQUESTED) {
            refunds.transition(r.id(), RefundStatus.REQUESTED, RefundStatus.PROCESSING, Ids.nowUtc());
        }

        PaymentProvider.Result res;
        try {
            res = provider.refund(r.id(), p.providerRef(), r.amountCents(), p.currency());   // no transaction open
        } catch (RuntimeException e) {
            log.warn("provider error while refunding {}: {} - will retry", r.id(), e.toString());
            return;                                                          // stays PROCESSING; the job retries
        }

        switch (res.outcome()) {
            case SUCCEEDED -> tx.executeWithoutResult(s -> {
                if (refunds.settle(r.id(), RefundStatus.SUCCEEDED, null, res.providerRef(), Ids.nowUtc())) {
                    events.refundSucceeded(r.bookingRef(), r.paymentId(), r.amountCents());
                    log.info("refund {} succeeded booking={} amountCents={}", r.id(), r.bookingRef(), r.amountCents());
                }
            });
            case DECLINED -> {
                // The provider refuses (e.g. card closed). A person must look at it: no event, status FAILED.
                refunds.settle(r.id(), RefundStatus.FAILED, res.failureCode(), null, Ids.nowUtc());
                log.error("refund {} FAILED ({}) booking={} - needs manual handling", r.id(), res.failureCode(), r.bookingRef());
            }
            default -> log.info("refund {} outcome unknown - will retry", r.id());   // TIMEOUT / NOT_FOUND
        }
    }
}
