package com.hotel.payment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what.
 *
 *   /actuator/health/**       anyone (Docker / Kubernetes health checks)
 *   /webhooks/provider        anyone on the network level; the handler checks an HMAC signature itself
 *   everything else           must carry a valid JWT issued by auth-service (checked with its public key)
 *
 * Extra rules inside the controllers:
 *   /internal/**  -> only tokens whose subject is in payment.security.internal-callers (booking-service)
 *   /payments/**  -> the token's subject must be the payment's owner (the guest)
 *
 * Stateless: no session, no cookie; CSRF is off because we never use cookies for authentication.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/webhooks/provider").permitAll()
                .anyRequest().authenticated())
            // Validate the JWT signature with auth-service's public key (jwk-set-uri in application.yml).
            // We do not need roles here: the controllers check the token SUBJECT (who) instead.
            .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
        return http.build();
    }
}
