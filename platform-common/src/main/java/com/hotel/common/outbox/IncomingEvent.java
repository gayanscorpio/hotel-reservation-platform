package com.hotel.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The envelope every event travels in: { eventId, type, key, occurredAt,
 * correlationId, data: {...} } 'key' is the booking reference: Kafka keeps all
 * events of one booking in order because they share the key.
 */

public record IncomingEvent(String eventId, String type, String key, String occurredAt, String correlationId,
		JsonNode data) {

	public static IncomingEvent parse(ObjectMapper json, String payload) throws JsonProcessingException {
		JsonNode n = json.readTree(payload);
		return new IncomingEvent(n.path("eventId").asText(), n.path("type").asText(), n.path("key").asText(),
				n.path("occurredAt").asText(null), n.path("correlationId").asText(null), n.path("data"));
	}

	public String text(String field) {
		return data.path(field).asText(null);
	}

	public long number(String field) {
		return data.path(field).asLong();
	}
}
