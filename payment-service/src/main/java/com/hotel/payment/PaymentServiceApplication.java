package com.hotel.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of payment-service.
 *
 * scanBasePackages: besides our own package we also scan com.hotel.common (platform-common), because that
 * library holds shared beans (OutboxRepository, the outbox relay, the JWT converter, the error handler).
 * Without it you get "no bean of type OutboxRepository" - the same fix as in booking-service.
 *
 * @EnableScheduling switches on @Scheduled jobs (the reconciliation job in jobs/ReconciliationJob).
 */
@SpringBootApplication(scanBasePackages = {"com.hotel.payment", "com.hotel.common"})
@EnableScheduling
public class PaymentServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PaymentServiceApplication.class, args);
    }
}
