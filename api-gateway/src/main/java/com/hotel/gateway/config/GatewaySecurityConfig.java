package com.hotel.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;

/**
 * The gateway is the first gate: it verifies the JWT (signature with the auth
 * service's public key, audience, expiry) and rejects anonymous calls to
 * private end points. Each service checks roles and ownership again (defense in
 * depth).
 */

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {
	 @Bean
	  SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http) {
	    return http
	        .csrf(ServerHttpSecurity.CsrfSpec::disable)        // bearer tokens in a header: no ambient credentials to forge
	        .authorizeExchange(a -> a
	            .pathMatchers(HttpMethod.OPTIONS).permitAll()
	            .pathMatchers("/actuator/health/**").permitAll()
	            .pathMatchers("/api/auth/token").denyAll()      // service-to-service tokens are never issued through the edge
	            .pathMatchers("/api/auth/**").permitAll()       // register, login, refresh, logout
	            .pathMatchers(HttpMethod.GET, "/api/hotels/**").permitAll()   // searching is public
	            .pathMatchers("/api/payments/webhook").permitAll()            // verified by HMAC signature in the payment service
	            .anyExchange().authenticated())
	        .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))
	        .build();
	  }

}
