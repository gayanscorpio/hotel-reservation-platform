package com.hotel.payment.jobs;

import com.hotel.payment.config.PaymentProperties;
import com.hotel.payment.model.Payment;
import com.hotel.payment.model.PaymentStatus;
import com.hotel.payment.provider.PaymentProvider;
import com.hotel.payment.repository.PaymentRepository;
import com.hotel.payment.repository.RefundRepository;
import com.hotel.payment.util.Ids;
import com.hotel.payment.service.PaymentService;
import com.hotel.payment.service.RefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Cleans up the "we don't know" cases. Runs every payment.reconcile.delay-ms on EVERY copy of the service; that is safe
 * because every change is a conditional UPDATE (only one copy can settle a payment) and the provider calls are idempotent.
 *
 *  A. Payments stuck in PROCESSING/UNKNOWN: ask the provider what really happened and settle them.
 *       provider says SUCCEEDED -> SUCCEEDED + PaymentSucceeded event
 *       provider says DECLINED  -> FAILED    + PaymentFailed event
 *       provider says TIMEOUT   -> try again next round
 *       provider has no record  -> after the grace time no money can have moved: FAILED (PROVIDER_ERROR)
 *  B. Refunds stuck in REQUESTED/PROCESSING (crash, provider timeout): run them again.
 */
@Component
public class ReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentProvider provider;
    private final PaymentService paymentService;
    private final RefundService refundService;
    private final PaymentProperties props;

    public ReconciliationJob(PaymentRepository payments, RefundRepository refunds, PaymentProvider provider,
                             PaymentService paymentService, RefundService refundService, PaymentProperties props) {
        this.payments = payments;
        this.refunds = refunds;
        this.provider = provider;
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${payment.reconcile.delay-ms:30000}", initialDelayString = "${payment.reconcile.delay-ms:30000}")
    public void run() {
        try {
            reconcilePayments();
            retryRefunds();
        } catch (RuntimeException e) {
            log.error("reconciliation round failed (will try again): {}", e.toString());   // never crash the scheduler
        }
    }

    void reconcilePayments() {
        var cfg = props.reconcile();
        LocalDateTime cutoff = Ids.nowUtc().minusSeconds(cfg.unknownAfterSeconds());
        List<Payment> stuck = payments.findStuck(List.of(PaymentStatus.PROCESSING, PaymentStatus.UNKNOWN), cutoff, cfg.batchSize());
        for (Payment p : stuck) {
            PaymentProvider.Result r;
            try {
                r = provider.lookupCharge(p.id());
            } catch (RuntimeException e) {
                log.warn("lookup failed for payment {}: {}", p.id(), e.toString());
                continue;
            }
            if (r.outcome() == PaymentProvider.Outcome.NOT_FOUND) {
                long ageSeconds = Duration.between(p.createdAt(), Ids.nowUtc()).getSeconds();
                if (ageSeconds < cfg.notFoundGraceSeconds()) {
                    continue;                                          // the provider may simply be slow; wait
                }
                r = PaymentProvider.Result.declined("PROVIDER_ERROR");  // never charged: safe to fail
            }
            if (paymentService.applyOutcome(p, r)) {
                log.info("reconciled payment {} -> {}", p.id(), r.outcome());
            }
        }
    }

    void retryRefunds() {
        var cfg = props.reconcile();
        LocalDateTime cutoff = Ids.nowUtc().minusSeconds(cfg.refundRetryAfterSeconds());
        refunds.findOpenOlderThan(cutoff, cfg.batchSize()).forEach(r ->
                payments.findById(r.paymentId()).ifPresent(p -> refundService.process(r, p)));
    }
}
