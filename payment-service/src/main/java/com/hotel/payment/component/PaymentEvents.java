package com.hotel.payment.component;

import com.hotel.common.outbox.OutboxRepository;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * The ONLY place that creates outgoing events. Each method writes a row into the outbox table; the outbox relay
 * (platform-common) later sends it to Kafka. Call these inside the same database transaction as the status change,
 * so "payment is SUCCEEDED" and "PaymentSucceeded will be sent" can never get out of step.
 *
 * Topic: payment.events    Kafka key: bookingRef (all events of one booking stay in order).
 * Field names are exactly what booking-service's BookingProcessManager reads.
 */
@Component
public class PaymentEvents {

    public static final String TOPIC = "payment.events";
    private final OutboxRepository outbox;

    public PaymentEvents(OutboxRepository outbox) {
        this.outbox = outbox;
    }

    public void paymentSucceeded(String bookingRef, String paymentId, long amountCents) {
        Map<String, Object> d = new HashMap<>();
        d.put("bookingRef", bookingRef);
        d.put("paymentId", paymentId);
        d.put("amountCents", amountCents);
        outbox.add(TOPIC, bookingRef, "PaymentSucceeded", d);
    }

    public void paymentFailed(String bookingRef, String paymentId, String failureCode, int attempt) {
        Map<String, Object> d = new HashMap<>();
        d.put("bookingRef", bookingRef);
        d.put("paymentId", paymentId);
        d.put("failureCode", failureCode);
        d.put("attempt", attempt);
        outbox.add(TOPIC, bookingRef, "PaymentFailed", d);
    }

    public void refundSucceeded(String bookingRef, String paymentId, long amountCents) {
        Map<String, Object> d = new HashMap<>();
        d.put("bookingRef", bookingRef);
        d.put("paymentId", paymentId);
        d.put("amountCents", amountCents);
        outbox.add(TOPIC, bookingRef, "RefundSucceeded", d);
    }
}
