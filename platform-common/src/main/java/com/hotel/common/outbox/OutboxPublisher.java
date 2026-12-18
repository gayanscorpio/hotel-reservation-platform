package com.hotel.common.outbox;

import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes outbox rows to Kafka. Delivery is AT-LEAST-ONCE: if the process
 * dies after Kafka accepted a row but before the row is marked published, the
 * row is sent again. That is why every consumer is idempotent (inbox / unique
 * keys). If Kafka is down the rows simply stay in the table and are sent when
 * it is back: nothing is lost.
 */

@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

	private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
	private static final int BATCH = 100;

	private final OutboxRepository outbox;
	private final KafkaTemplate<String, String> kafka;
	private final TransactionTemplate tx;

	public OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka, TransactionTemplate tx) {
		this.outbox = outbox;
		this.kafka = kafka;
		this.tx = tx;
	}

	@Scheduled(fixedDelayString = "${outbox.poll-ms:500}")
	public void publishPending() {
		try {
			int sent;
			do {
				Integer n = tx.execute(status -> {
					var rows = outbox.lockUnpublished(BATCH);
					for (var row : rows) {
						try {
							// wait for the broker's acknowledgement before marking the row: 'published'
							// must mean 'Kafka has it'
							kafka.send(row.topic(), row.eventKey(), row.payload()).get(10, TimeUnit.SECONDS);
						} catch (Exception e) {
							throw new IllegalStateException("Kafka publish failed for outbox row " + row.id(), e);
						}
						outbox.markPublished(row.id());
					}
					return rows.size();
				});
				sent = n == null ? 0 : n;
			} while (sent == BATCH);
		} catch (RuntimeException e) {
			// rolled back: the rows stay unpublished and are retried on the next tick
			log.warn("outbox publish failed, will retry: {}", e.getMessage());
		}
	}
}
