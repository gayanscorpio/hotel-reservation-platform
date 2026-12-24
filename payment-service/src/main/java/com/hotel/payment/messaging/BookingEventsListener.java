package com.hotel.payment.messaging;

import com.hotel.payment.util.JsonLite;
import com.hotel.payment.service.RefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Listens to topic booking.events and reacts to ONE message type: RefundRequested.
 * Everything else on that topic (BookingConfirmed, ...) belongs to other services and is skipped.
 *
 * The envelope (the JSON wrapper around the data) is read TOLERANTLY because it is made by the outbox relay in
 * platform-common: event type may be called "type" or "eventType"; the data "data" or "payload" (or sit at the
 * top level). If your relay uses different names, change ONLY the three small lookups in handle().
 *
 * Duplicates: Kafka delivers at-least-once, so this method may see the same message twice. That is harmless,
 * because RefundService creates at most one refund per payment (unique key in the database).
 * Failure: if RefundService throws (e.g. database down), the message is retried by the Kafka container; a
 * malformed message is logged and skipped so it can never block the topic.
 */
@Component
public class BookingEventsListener {

    private static final Logger log = LoggerFactory.getLogger(BookingEventsListener.class);

    private final RefundService refunds;

    public BookingEventsListener(RefundService refunds) {
        this.refunds = refunds;
    }

    @KafkaListener(topics = "booking.events", groupId = "payment-service")
    public void onMessage(String json) {
        handle(json);
    }

    /** Separate from onMessage so it can be unit-tested without Kafka. */
    @SuppressWarnings("unchecked")
    void handle(String json) {
        Map<String, Object> root;
        try {
            root = JsonLite.parseObject(json);
        } catch (RuntimeException bad) {
            log.warn("skipping unreadable booking event: {}", bad.getMessage());
            return;
        }
        String type = firstString(root, "type", "eventType", "event_type");
        if (!"RefundRequested".equals(type)) {
            return;                                                    // not for us
        }
        Object payload = first(root, "data", "payload");
        if (payload instanceof String text) {                         // some relays store the payload as a JSON string
            try {
                payload = JsonLite.parse(text);
            } catch (RuntimeException bad) {
                log.warn("skipping RefundRequested with unreadable payload: {}", bad.getMessage());
                return;
            }
        }
        Map<String, Object> d = payload instanceof Map<?, ?> m ? (Map<String, Object>) m : root;

        String bookingRef = firstString(d, "bookingRef");
        if (bookingRef == null) {
            log.warn("skipping RefundRequested without bookingRef");
            return;
        }
        refunds.requestRefund(bookingRef, firstString(d, "paymentId"), number(d.get("amountCents")), firstString(d, "reason"));
    }

    private static Object first(Map<String, Object> m, String... names) {
        for (String n : names) {
            if (m.get(n) != null) return m.get(n);
        }
        return null;
    }

    private static String firstString(Map<String, Object> m, String... names) {
        Object v = first(m, names);
        return v == null ? null : String.valueOf(v);
    }

    private static Long number(Object v) {
        if (v instanceof Number n) return n.longValue();
        if (v instanceof String s && !s.isBlank()) return Long.parseLong(s.trim());
        return null;
    }
}
