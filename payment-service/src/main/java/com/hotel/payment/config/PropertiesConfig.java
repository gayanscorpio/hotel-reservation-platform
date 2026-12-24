package com.hotel.payment.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers PaymentProperties as a bean. */
@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
public class PropertiesConfig {
}
