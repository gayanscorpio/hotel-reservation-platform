package com.hotel.common.config;

import com.hotel.common.outbox.InboxRepository;
import com.hotel.common.outbox.OutboxPublisher;
import com.hotel.common.outbox.OutboxRepository;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Outbox + inbox, switched on only in services that have both Kafka and a
 * database.
 */

@AutoConfiguration(after = { JdbcClientAutoConfiguration.class, KafkaAutoConfiguration.class,
		TransactionAutoConfiguration.class })
@ConditionalOnClass(KafkaTemplate.class)
@ConditionalOnBean({ JdbcClient.class, KafkaTemplate.class })
@EnableScheduling
@Import({ OutboxRepository.class, OutboxPublisher.class, InboxRepository.class })
public class OutboxAutoConfiguration {

}
