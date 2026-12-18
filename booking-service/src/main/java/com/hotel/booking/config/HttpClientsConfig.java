package com.hotel.booking.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientsConfig {

	/**
	 * Builder shared by HotelClient, PaymentClient and ServiceTokenProvider.
	 * 
	 * @LoadBalanced lets "http://hotel-service" resolve through Eureka. Prototype
	 *               scope is required: each client calls builder.baseUrl(...),
	 *               which changes the builder, so a shared singleton would give all
	 *               three clients the same base URL.
	 */
	@Bean
	@Scope("prototype")
	@LoadBalanced
	RestClient.Builder restClientBuilder() {
		return RestClient.builder();
	}
}
