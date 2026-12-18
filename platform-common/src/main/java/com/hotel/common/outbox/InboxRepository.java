package com.hotel.common.outbox;

import com.hotel.common.time.Times;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Idempotent consumer support. processed_event(event_id, consumer) remembers
 * which events a service has handled. A repeated event (Kafka redelivery,
 * outbox resend) is recognised and skipped.
 */

@Repository
public class InboxRepository {

	private final JdbcClient jdbc;

	public InboxRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public boolean seen(String eventId, String consumer) {
		Long n = jdbc.sql("select count(*) from processed_event where event_id = :e and consumer = :c")
				.param("e", eventId).param("c", consumer).query(Long.class).single();
		return n != null && n > 0;
	}

	/**
	 * Call inside the same transaction as the business change. Returns false if it
	 * was already marked.
	 */
	public boolean markProcessed(String eventId, String consumer) {
		return jdbc.sql("insert ignore into processed_event (event_id, consumer, processed_at) values (:e, :c, :t)")
				.param("e", eventId).param("c", consumer).param("t", Times.nowUtc()).update() == 1;
	}

}
