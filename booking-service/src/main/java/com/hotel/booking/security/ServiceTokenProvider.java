package com.hotel.booking.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import com.hotel.common.web.ApiException;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Gets a SERVICE token from auth-service (OAuth 2.0 client credentials) and
 * caches it until shortly before it expires. HotelClient and PaymentClient call
 * token() before each remote call.
 */
@Component
public class ServiceTokenProvider {
	private static final Logger log = LoggerFactory.getLogger(ServiceTokenProvider.class);

	/**
	 * OAuth 2.0 grant type for service-to-service tokens (RFC 6749, section 4.4). A
	 * protocol word, not configuration.
	 */
	private static final String GRANT_TYPE_CLIENT_CREDENTIALS = "client_credentials";

	/**
	 * Renew this long before the real expiry, so a token never expires in flight.
	 */
	private static final Duration SAFETY_MARGIN = Duration.ofSeconds(30);

	/** Used when the reply has no lifetime: ask again after this many seconds. */
	private static final long DEFAULT_LIFETIME_SECONDS = 60;

	private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() {
	};

	private final RestClient http;
	private final String clientId;
	private final String clientSecret;

	private volatile String cachedToken; // current token
	private volatile Instant refreshAt = Instant.EPOCH; // fetch a new one after this moment

	public ServiceTokenProvider(@LoadBalanced RestClient.Builder builder,
			@Value("${clients.auth.base-url}") String baseUrl, @Value("${clients.auth.client-id}") String clientId,
			@Value("${clients.auth.client-secret}") String clientSecret) {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(2_000);
		factory.setReadTimeout(5_000);
		this.http = builder.baseUrl(baseUrl).requestFactory(factory).build();
		this.clientId = clientId;
		this.clientSecret = clientSecret;
	}

	/**
	 * The current token. One thread fetches at a time; the others reuse the result.
	 * Never log the token.
	 */
	public synchronized String token() {
		if (cachedToken != null && Instant.now().isBefore(refreshAt)) {
			return cachedToken;
		}
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", GRANT_TYPE_CLIENT_CREDENTIALS);
		try {
			Map<String, Object> reply = http.post().uri("/auth/token")
					.headers(h -> h.setBasicAuth(clientId, clientSecret))
					.contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JSON_OBJECT);

			// Accept auth-service's own names and the OAuth 2.0 standard ones.
			String accessToken = text(reply, "accessToken", "access_token");
			if (accessToken == null) {
				throw new IllegalStateException("auth-service reply has no access token");
			}
			long seconds = number(reply, "expiresIn", "expires_in");
			if (seconds <= 0) {
				seconds = DEFAULT_LIFETIME_SECONDS;
			}
			cachedToken = accessToken;
			refreshAt = Instant.now().plusSeconds(seconds).minus(SAFETY_MARGIN);
			log.info("Service token obtained for client '{}', valid {} s", clientId, seconds);

			return cachedToken;
		} catch (RestClientException | IllegalStateException e) {
			// The cause is the useful part: the outer message of a RestClientException is
			// generic.
			Throwable root = e.getCause() != null ? e.getCause() : e;
			log.error("Could not get a service token from auth-service: {}: {} (cause: {}: {})",
					e.getClass().getSimpleName(), e.getMessage(), root.getClass().getSimpleName(), root.getMessage());
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_UNAVAILABLE",
					"Could not authenticate with an internal service. Please try again.");
		}
	}

	/**
	 * Accepts both naming styles (accessToken or access_token) First non-blank
	 * string found under any of the keys, or null.
	 */
	private static String text(Map<String, Object> m, String... keys) {
		if (m != null) {
			for (String k : keys) {
				if (m.get(k) instanceof String s && !s.isBlank()) {
					return s;
				}
			}
		}
		return null;
	}

	/**
	 * Accepts both naming styles (expiresIn or expires_in) First number found under
	 * any of the keys, or 0.
	 */
	private static long number(Map<String, Object> m, String... keys) {
		if (m != null) {
			for (String k : keys) {
				if (m.get(k) instanceof Number n) {
					return n.longValue();
				}
			}
		}
		return 0;
	}
}
