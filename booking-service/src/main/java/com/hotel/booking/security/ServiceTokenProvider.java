package com.hotel.booking.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;

@Component
public class ServiceTokenProvider {

	private record TokenResponse(String accessToken, long expiresInSeconds) {
	}

	private final RestClient http;
	private final String clientId;
	private final String clientSecret;

	private volatile String cached; // current token
	private volatile Instant refreshAt = Instant.EPOCH; // fetch a new one after this moment

	public ServiceTokenProvider(RestClient.Builder builder, @Value("${clients.auth.base-url}") String baseUrl,
			@Value("${clients.auth.client-id}") String clientId,
			@Value("${clients.auth.client-secret}") String clientSecret) {
		this.http = builder.baseUrl(baseUrl).build();
		this.clientId = clientId;
		this.clientSecret = clientSecret;
	}

	/**
	 * Returns a valid token, fetching a new one only when the cached one is about
	 * to expire.
	 */
	public String token() {
		if (cached == null || Instant.now().isAfter(refreshAt)) {
			synchronized (this) { // only one thread refreshes
				if (cached == null || Instant.now().isAfter(refreshAt)) {
					TokenResponse r = http.post().uri("/auth/token")
							.headers(h -> h.setBasicAuth(clientId, clientSecret)).retrieve().body(TokenResponse.class);
					cached = r.accessToken();
					refreshAt = Instant.now().plusSeconds(Math.max(5, r.expiresInSeconds() - 30)); // 30 s safety margin
				}
			}
		}
		return cached;
	}
}
