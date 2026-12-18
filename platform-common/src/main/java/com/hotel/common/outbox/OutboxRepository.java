package com.hotel.common.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hotel.common.time.Times;
import com.hotel.common.web.CorrelationIdFilter;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Transactional outbox. A service calls add() in the SAME database transaction
 * as its state change, so 'state changed' and 'event will be published' are one
 * atomic fact. OutboxPublisher sends the rows to Kafka afterwards.
 *
 * Table (created by each service's Flyway migration): outbox_event(id,
 * event_id, topic, event_key, type, payload, created_at, published_at)
 */

@Repository
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRepository {

	private final JdbcClient jdbc;
	private final ObjectMapper json;

	public OutboxRepository(JdbcClient jdbc, ObjectMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	public record OutboxRow(long id, String topic, String eventKey, String payload) {
	}

	/**
	 * Writes an event row. Must be called inside the transaction that changes the
	 * business state.
	 */
	public String add(String topic, String key, String type, Map<String, Object> data) {
		String eventId = UUID.randomUUID().toString();
		ObjectNode envelope = json.createObjectNode();
		envelope.put("eventId", eventId);
		envelope.put("type", type);
		envelope.put("key", key);
		envelope.put("occurredAt", Instant.now().toString());
		envelope.put("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY)); // may be null (scheduled jobs)
		envelope.set("data", json.valueToTree(data));

		jdbc.sql("""
				insert into outbox_event (event_id, topic, event_key, type, payload, created_at)
				values (:eventId, :topic, :key, :type, :payload, :now)
				""").param("eventId", eventId).param("topic", topic).param("key", key).param("type", type)
				.param("payload", envelope.toString()).param("now", Times.nowUtc()).update();
		return eventId;
	}

	/**
	 * Locks the oldest unpublished rows. Plain FOR UPDATE (not SKIP LOCKED) on
	 * purpose: when two instances run, the second waits for the first, so events of
	 * one booking are never published out of order.
	 */
	public List<OutboxRow> lockUnpublished(int limit) {
		return jdbc.sql("""
				select id, topic, event_key, payload
				  from outbox_event
				 where published_at is null
				 order by id
				 limit :limit
				   for update
				""").param("limit", limit).query(OutboxRow.class).list();
	}

	public void markPublished(long id) {
		jdbc.sql("update outbox_event set published_at = :now where id = :id").param("now", Times.nowUtc())
				.param("id", id).update();
	}

	public long pendingCount() {
		return jdbc.sql("select count(*) from outbox_event where published_at is null").query(Long.class).single();
	}
}
