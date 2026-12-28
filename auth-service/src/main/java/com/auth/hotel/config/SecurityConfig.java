package com.auth.hotel.config;

import com.auth.hotel.jwt.KeyProvider;
import com.hotel.common.security.JwtAuthConverter;
import com.nimbusds.jose.JOSEException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(10); // slow, salted, adaptive hash
	}

	/**
	 * The auth service verifies its own tokens (for /auth/me) with the public half
	 * of its own key.
	 */
	@Bean
	JwtDecoder jwtDecoder(KeyProvider keys) throws JOSEException {
		return NimbusJwtDecoder.withPublicKey(keys.rsaKey().toRSAPublicKey()).build();
	}

	@Bean
	SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
		return http
				// The refresh cookie is SameSite=Strict and /auth/refresh also demands a custom
				// header, which a
				// cross-site form cannot send: that is the CSRF protection here.
				.csrf(c -> c.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(a -> a.requestMatchers("/error").permitAll()
						.requestMatchers(HttpMethod.GET, "/actuator/health/**").permitAll()
						.requestMatchers(HttpMethod.GET, "/auth/jwks").permitAll()
						.requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login", "/auth/refresh",
								"/auth/logout", "/auth/token")
						.permitAll().anyRequest().authenticated())
				.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(JwtAuthConverter.create()))).build();
	}

}
