package com.hotel.booking.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hotel.booking.service.BookingProcessManager;
import com.hotel.common.outbox.InboxRepository;
import com.hotel.common.outbox.IncomingEvent;
import com.hotel.common.web.CorrelationIdFilter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Listens to payment.events. If handling throws (database or hotel service
 * down) the error handler retries and finally parks the message in
 * payment.events.DLT. A repeated event is recognised by the inbox table and
 * skipped.
 */
@Component
public class PaymentEventsConsumer {
	private static final Logger log = LoggerFactory.getLogger(PaymentEventsConsumer.class);

	private final ObjectMapper json;
	private final InboxRepository inbox;
	private final BookingProcessManager manager;

	public PaymentEventsConsumer(ObjectMapper json, InboxRepository inbox, BookingProcessManager manager) {
		this.json = json;
		this.inbox = inbox;
		this.manager = manager;
	}

	@KafkaListener(topics = "payment.events", groupId = "booking-service")
	public void onMessage(String payload) throws JsonProcessingException {
		IncomingEvent e = IncomingEvent.parse(json, payload);
		if (e.correlationId() != null) {
			MDC.put(CorrelationIdFilter.MDC_KEY, e.correlationId()); // the same id as in the HTTP request that started
																		// it
		}
		try {
			if (inbox.seen(e.eventId(), BookingProcessManager.CONSUMER)) {
				log.debug("event {} already processed, skipping", e.eventId());
				return;
			}
			log.info("payment event {} for booking {}", e.type(), e.key());
			switch (e.type()) {
			case "PaymentSucceeded" -> manager.onPaymentSucceeded(e);
			case "PaymentFailed" -> manager.onPaymentFailed(e);
			case "RefundSucceeded" -> manager.onRefundSucceeded(e);
			default -> log.debug("ignoring event type {}", e.type());
			}
		} finally {
			MDC.remove(CorrelationIdFilter.MDC_KEY);
		}
	}

}
