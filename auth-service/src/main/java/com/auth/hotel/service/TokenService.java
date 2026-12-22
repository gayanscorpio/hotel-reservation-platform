package com.auth.hotel.service;

import com.auth.hotel.jwt.KeyProvider;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/**
 * Creates signed JWTs (RS256). Short-lived: the browser renews them with the
 * refresh token.
 */
@Service
public class TokenService {
	private final KeyProvider keys;
	private final JwtEncoder encoder;
	private final String issuer;
	private final String audience;
	private final Duration accessTtl;

	public TokenService(KeyProvider keys, @Value("${auth.jwt.issuer:hotel-platform-auth}") String issuer,
			@Value("${auth.jwt.audience:hotel-platform}") String audience,
			@Value("${auth.jwt.access-ttl-minutes:10}") long accessTtlMinutes) {
		this.keys = keys;
		this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(keys.rsaKey())));
		this.issuer = issuer;
		this.audience = audience;
		this.accessTtl = Duration.ofMinutes(accessTtlMinutes);
	}

	public long accessTtlSeconds() {
		return accessTtl.toSeconds();
	}

	/**
	 * Token for a person: sub = user id, roles, and for hotel managers the hotel
	 * ids they manage.
	 */
	public String accessToken(String userId, String email, String fullName, List<String> roles, List<Long> hotelIds) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)) // services accept only
																								// tokens meant for this
																								// platform
				.subject(userId).issuedAt(now).expiresAt(now.plus(accessTtl)).id(UUID.randomUUID().toString())
				.claim("email", email).claim("name", fullName).claim("roles", roles).claim("hotel_ids", hotelIds)
				.build();
		return sign(claims);
	}

	/**
	 * Token for a service (client credentials): role SERVICE opens the /internal/**
	 * endpoints.
	 */
	public String serviceToken(String clientId) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject(clientId)
				.issuedAt(now).expiresAt(now.plus(accessTtl)).id(UUID.randomUUID().toString())
				.claim("roles", List.of("SERVICE")).build();
		return sign(claims);
	}

	private String sign(JwtClaimsSet claims) {
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(keys.rsaKey().getKeyID()).build();
		return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

}
