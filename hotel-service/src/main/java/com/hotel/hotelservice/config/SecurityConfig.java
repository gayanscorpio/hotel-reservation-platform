package com.hotel.hotelservice.config;

import com.hotel.common.security.JwtAuthConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

	@Bean
	SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
		return http.csrf(c -> c.disable()) // stateless, bearer tokens only
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(
						a -> a.requestMatchers("/error").permitAll().requestMatchers("/actuator/health/**").permitAll()
								.requestMatchers(HttpMethod.GET, "/api/hotels/**").permitAll() // search and hotel pages are public
								.requestMatchers("/internal/**").hasRole("SERVICE") // only other services (service
																					// token)
								.requestMatchers("/api/manage/**").hasAnyRole("HOTEL_MANAGER", "ADMIN").anyRequest()
								.authenticated())
				.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(JwtAuthConverter.create()))).build();
	}

}
