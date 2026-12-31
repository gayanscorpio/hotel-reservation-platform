package com.hotel.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed view of the "notification:" block in application.yml (kebab-case keys
 * map to these names).
 */
@ConfigurationProperties(prefix = "notification")
public record NotificationProperties(String from, int maxAttempts, long retryBackoffSeconds, long stuckAfterSeconds,
		int batchSize) {
}