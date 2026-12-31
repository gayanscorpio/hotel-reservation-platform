package com.hotel.notification.messaging;

import com.hotel.notification.repository.NotificationRepository;
import com.hotel.notification.service.EmailComposer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Reads topic booking.events and turns each email-worthy event into ONE row in
 * the notification table. It does NOT send anything: sending is the
 * dispatcher's job. So a slow or broken mail server never blocks Kafka.
 *
 * The envelope is read tolerantly (same idea as payment-service): the type may
 * be called "type" or "eventType", the data "data" or "payload" (a JSON object,
 * or a JSON object stored as a string).
 *
 * Duplicates: Kafka may deliver a message twice. repo.insert() returns false
 * the second time (unique key), and we simply move on. That is the first layer
 * of "the guest never gets two emails".
 */
@Component
public class BookingEventsListener {

	private static final Logger log = LoggerFactory.getLogger(BookingEventsListener.class);

	private final NotificationRepository repo;
	private final JsonMapper json;

	public BookingEventsListener(NotificationRepository repo, JsonMapper json) {
		this.repo = repo;
		this.json = json;
	}

	@KafkaListener(topics = "booking.events", groupId = "notification-service")
	public void onMessage(String message) {
		Map<String, Object> root = readMap(message);
		if (root == null) {
			return; // unreadable: logged, skipped
		}
		String type = firstText(root, "type", "eventType", "event_type");
		if (!EmailComposer.sendsEmail(type)) {
			return; // RefundRequested etc.: no email
		}
		Object payload = root.get("data") != null ? root.get("data") : root.get("payload");
		Map<String, Object> data = payload instanceof String s ? readMap(s)
				: payload instanceof Map<?, ?> m ? castMap(m) : root;
		if (data == null) {
			return;
		}

		var email = EmailComposer.compose(type, data);
		if (email.isEmpty()) {
			// No guest address: record it as FAILED so a person can see it. (bookingRef may
			// be missing too.)
			String ref = String.valueOf(data.getOrDefault("bookingRef", "unknown"));
			repo.insert(ref, type, "-", "(no recipient)", "", "FAILED", "event has no contactEmail");
			log.warn("event {} for {} has no recipient; recorded as FAILED", type, ref);
			return;
		}
		var e = email.get();
		boolean created = repo.insert(e.bookingRef(), e.type(), e.to(), e.subject(), e.html(), "PENDING", null);
		// Never log the address or the body. Reference and type are enough to follow
		// what happened.
		log.info("{} for {}: {}", e.type(), e.bookingRef(), created ? "queued" : "duplicate ignored");
	}

	// ---- helpers
	// -------------------------------------------------------------------------------

	private Map<String, Object> readMap(String text) {
		try {
			return castMap(json.readValue(text, Map.class));
		} catch (RuntimeException bad) {
			log.warn("skipping unreadable message: {}", bad.getMessage());
			return null;
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> castMap(Map<?, ?> m) {
		return (Map<String, Object>) m;
	}

	private static String firstText(Map<String, Object> m, String... names) {
		for (String n : names) {
			if (m.get(n) != null) {
				return String.valueOf(m.get(n));
			}
		}
		return null;
	}
}
