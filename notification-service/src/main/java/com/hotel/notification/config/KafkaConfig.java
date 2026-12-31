package com.hotel.notification.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * If the listener throws (for example the database is down), Kafka must NOT
 * skip the message. Spring's default gives up after 9 tries and drops it; we
 * retry every 2 s without limit, so no email is lost. Unreadable messages never
 * throw (the listener logs and skips them), so nothing can block the topic.
 */
@Configuration
public class KafkaConfig {

	@Bean
	CommonErrorHandler kafkaErrorHandler() {
		return new DefaultErrorHandler(new FixedBackOff(2000L, FixedBackOff.UNLIMITED_ATTEMPTS));
	}
}
