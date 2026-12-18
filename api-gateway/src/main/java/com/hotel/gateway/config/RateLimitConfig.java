package com.hotel.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import reactor.core.publisher.Mono;

@Configuration
public class RateLimitConfig {

	/**
	 * Rate limits are counted per client IP (first address of X-Forwarded-For when
	 * behind a load balancer).
	 */
	@Bean
	KeyResolver ipKeyResolver() {
		return exchange -> {
			String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
			if (forwarded != null && !forwarded.isBlank()) {
				return Mono.just(forwarded.split(",")[0].trim());
			}
			var remote = exchange.getRequest().getRemoteAddress();
			return Mono.just(remote == null ? "unknown" : remote.getAddress().getHostAddress());
		};
	}
}
