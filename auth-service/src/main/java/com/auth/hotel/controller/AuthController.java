package com.auth.hotel.controller;

import com.auth.hotel.client.ServiceClients;
import com.auth.hotel.jwt.KeyProvider;
import com.auth.hotel.service.AuthService;
import com.auth.hotel.service.AuthService.AuthResult;
import com.auth.hotel.service.AuthService.UserView;
import com.auth.hotel.service.TokenService;
import com.hotel.common.web.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {
	public record RegisterRequest(@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(min = 10, max = 100) String password, @NotBlank @Size(max = 120) String fullName) {
	}

	public record LoginRequest(@NotBlank String email, @NotBlank String password) {
	}

	public record LoginResponse(String accessToken, long expiresIn, UserView user) {
	}

	private static final String COOKIE = "refresh_token";

	private final AuthService auth;
	private final KeyProvider keys;
	private final TokenService tokens;
	private final ServiceClients serviceClients;
	private final boolean cookieSecure;
	private final int refreshTtlDays;

	public AuthController(AuthService auth, KeyProvider keys, TokenService tokens, ServiceClients serviceClients,
			@Value("${auth.cookie.secure:false}") boolean cookieSecure,
			@Value("${auth.jwt.refresh-ttl-days:14}") int refreshTtlDays) {
		this.auth = auth;
		this.keys = keys;
		this.tokens = tokens;
		this.serviceClients = serviceClients;
		this.cookieSecure = cookieSecure;
		this.refreshTtlDays = refreshTtlDays;
	}

	/**
	 * Creates a guest account. The password is stored only as a BCrypt hash
	 * (strength 10).
	 * 
	 * @param r
	 * @return
	 */
	@PostMapping("/register")
	@org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
	public UserView register(@Valid @RequestBody RegisterRequest r) {
		return auth.register(r.email(), r.password(), r.fullName());
	}

	/**
	 * Checks email and password. Returns an access token and sets a refresh cookie.
	 * 
	 * @param r
	 * @return
	 */
	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest r) {
		return withCookie(auth.login(r.email(), r.password()));
	}

	/**
	 * The browser calls this on page load and when the access token expires. The
	 * refresh token travels as an HttpOnly cookie. Swaps the refresh cookie for a
	 * new access token without asking for the password again.
	 */
	@PostMapping("/refresh")
	public ResponseEntity<LoginResponse> refresh(@CookieValue(name = COOKIE, required = false) String refreshToken,
			@RequestHeader(value = "X-Requested-With", required = false) String requestedWith) {
		requireAjax(requestedWith);
		return withCookie(auth.refresh(refreshToken));
	}

	/**
	 * Ends the refresh session and clears the cookie.
	 * 
	 * @param refreshToken
	 * @param requestedWith
	 * @return
	 */
	@PostMapping("/logout")
	public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String refreshToken,
			@RequestHeader(value = "X-Requested-With", required = false) String requestedWith) {
		requireAjax(requestedWith);
		auth.logout(refreshToken);

		// Sends a cookie with an empty value and a lifetime of zero (Max-Age=0). The
		// browser then deletes the refresh cookie.
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString()).build();
	}

	/**
	 * 
	 * Public keys: every other service downloads this to verify our signatures.
	 * Accessed by every service, api-gateway
	 */

	@GetMapping(value = "/jwks", produces = MediaType.APPLICATION_JSON_VALUE)
	public String jwks() {
		return keys.publicJwks();
	}

	@GetMapping("/me")
	public Map<String, Object> me(@AuthenticationPrincipal Jwt jwt) {
		return Map.of("id", jwt.getSubject(), "email", String.valueOf(jwt.getClaimAsString("email")), "roles",
				jwt.getClaimAsStringList("roles") == null ? List.of() : jwt.getClaimAsStringList("roles"));
	}

	/**
	 * OAuth2 client-credentials style endpoint for service-to-service calls (not
	 * reachable through the gateway).
	 * 
	 * Gives a service its own token after it shows its client id and secret. :
	 * booking-service and other services
	 */
	@PostMapping(value = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
	public Map<String, Object> serviceToken(
			@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
			@RequestParam("grant_type") String grantType) {
		if (!"client_credentials".equals(grantType)) {
			throw ApiException.badRequest("UNSUPPORTED_GRANT", "Only client_credentials is supported");
		}
		String[] credentials = parseBasic(authorization);
		String expected = serviceClients.getServiceClients().get(credentials[0]);
		boolean ok = expected != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
				credentials[1].getBytes(StandardCharsets.UTF_8));
		if (!ok) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CLIENT", "Unknown client or wrong secret");
		}
		// return the sign token
		return Map.of("access_token", tokens.serviceToken(credentials[0]), "token_type", "Bearer", "expires_in",
				tokens.accessTtlSeconds());
	}

	private ResponseEntity<LoginResponse> withCookie(AuthResult result) {
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE,
						cookie(result.refreshToken(), Duration.ofDays(refreshTtlDays)).toString())
				.body(new LoginResponse(result.accessToken(), result.expiresInSeconds(), result.user()));
	}

	/**
	 * HttpOnly: JavaScript cannot read it. SameSite=Strict: never sent on
	 * cross-site requests. Path: only the auth endpoints.
	 */
	private ResponseCookie cookie(String value, Duration maxAge) {
		return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(cookieSecure).sameSite("Strict")
				.path("/api/auth").maxAge(maxAge).build();
	}

	private static void requireAjax(String header) {
		if (!"XMLHttpRequest".equals(header)) {
			throw new ApiException(HttpStatus.FORBIDDEN, "CSRF_BLOCKED", "Missing X-Requested-With header");
		}
	}

	private static String[] parseBasic(String header) {
		if (header == null || !header.startsWith("Basic ")) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CLIENT", "Basic authentication required");
		}
		try {
			String decoded = new String(Base64.getDecoder().decode(header.substring(6)), StandardCharsets.UTF_8);
			int colon = decoded.indexOf(':');
			if (colon < 1)
				throw new IllegalArgumentException();
			return new String[] { decoded.substring(0, colon), decoded.substring(colon + 1) };
		} catch (IllegalArgumentException e) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CLIENT", "Malformed credentials");
		}
	}

}
