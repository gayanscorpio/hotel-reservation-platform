package com.hotel.booking.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientsConfig {

	/**
	 * Plain builder: used by Eureka itself and by any client that calls a fixed
	 * URL.
	 */
	@Bean
	@Primary
	RestClient.Builder plainRestClientBuilder() {
		return RestClient.builder();
	}

	/**
	 * Load-balanced builder: turns "http://hotel-service" into a real host and port
	 * from Eureka.
	 */
	@Bean
	@LoadBalanced
	RestClient.Builder loadBalancedRestClientBuilder(OutboundCallLogger outboundLogger) {
		return RestClient.builder().requestInterceptor(outboundLogger);
	}
}
