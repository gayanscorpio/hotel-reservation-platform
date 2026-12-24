package com.auth.hotel.service;

import com.auth.hotel.jwt.Hashing;
import com.auth.hotel.repository.RefreshTokenRepository;
import com.auth.hotel.repository.UserRepository;
import com.auth.hotel.repository.UserRepository.UserRow;
import com.hotel.common.time.Times;
import com.hotel.common.web.ApiException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

	public record UserView(String id, String email, String name, List<String> roles) {
	}

	public record AuthResult(String accessToken, long expiresInSeconds, String refreshToken, UserView user) {
	}

	private static final SecureRandom RANDOM = new SecureRandom();

	private final UserRepository users;
	private final RefreshTokenRepository refreshTokens;
	private final TokenService tokens;
	private final PasswordEncoder encoder;
	private final int lockMaxFailures;
	private final int lockMinutes;
	private final int refreshTtlDays;
	private final String dummyHash;

	public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, TokenService tokens,
			PasswordEncoder encoder, @Value("${auth.lock-max-failures:5}") int lockMaxFailures,
			@Value("${auth.lock-minutes:15}") int lockMinutes,
			@Value("${auth.jwt.refresh-ttl-days:14}") int refreshTtlDays) {
		this.users = users;
		this.refreshTokens = refreshTokens;
		this.tokens = tokens;
		this.encoder = encoder;
		this.lockMaxFailures = lockMaxFailures;
		this.lockMinutes = lockMinutes;
		this.refreshTtlDays = refreshTtlDays;
		this.dummyHash = encoder.encode("not-a-real-password"); // lets us do equal work when the email is unknown
	}

	/** Public self-registration always creates a plain GUEST. */
	@Transactional
	public UserView register(String email, String password, String fullName) {
		String normalized = normalize(email);
		if (users.findByEmail(normalized).isPresent()) {
			throw ApiException.conflict("EMAIL_IN_USE", "An account with this email already exists");
		}
		String id = UUID.randomUUID().toString();
		users.insert(id, normalized, encoder.encode(password), fullName.trim());
		users.addRole(id, "GUEST");
		return new UserView(id, normalized, fullName.trim(), List.of("GUEST"));
	}

	/**
	 * noRollbackFor: a wrong password throws, but the failed-attempt counter must
	 * still be saved. The same generic error is returned for unknown email and
	 * wrong password (no account enumeration).
	 */
	@Transactional(noRollbackFor = ApiException.class)
	public AuthResult login(String email, String password) {
		UserRow user = users.findByEmail(normalize(email)).orElse(null);
		if (user == null) {
			encoder.matches(password, dummyHash);
			throw badCredentials();
		}
		LocalDateTime now = Times.nowUtc();
		if (user.lockedUntil() != null && user.lockedUntil().isAfter(now)) {
			throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
					"Too many attempts. Try again later.");
		}
		if (!user.enabled() || !encoder.matches(password, user.passwordHash())) {
			users.recordFailure(user.id(), lockMaxFailures, now.plusMinutes(lockMinutes));
			throw badCredentials();
		}
		users.resetFailures(user.id());
		return issue(user, UUID.randomUUID().toString()); // a new login starts a new token family
	}

	/**
	 * Refresh token rotation: every refresh returns a NEW refresh token and revokes
	 * the old one. Using an already-revoked token means it was stolen or replayed,
	 * so the whole family is revoked.
	 * 
	 * Takes the refresh token from the cookie (the original, not hashed) and
	 * returns new tokens.
	 */
	@Transactional(noRollbackFor = ApiException.class)
	public AuthResult refresh(String rawToken) {

		// Check 1: no cookie or an empty one means 401.
		if (rawToken == null || rawToken.isBlank()) {
			throw unauthorized();
		}

		// Check 2: auth_db stores only the SHA-256 hash of each refresh token, never
		// the token itself. So a database leak does not expose usable tokens. This line
		// hashes the incoming token and looks it up. If no row matches (fake, wrong or
		// deleted token), it throws 401.
		var row = refreshTokens.findByHash(Hashing.sha256Hex(rawToken)).orElseThrow(AuthService::unauthorized);

		// Check 3, the theft detector. A revoked token is one already used (or logged
		// out). It should never come back. If it does, someone is replaying an old
		// token. So the whole family is revoked (every token in this login chain,
		// including the newest). Then it returns 401, and the real guest must log in
		// again.
		if (row.revokedAt() != null) {
			refreshTokens.revokeFamily(row.familyId());
			throw unauthorized();
		}

		// Check 4: the token's time has run out (for example, after 7 days idle). It
		// returns 401. The family is not revoked, because an expired token is normal,
		// not theft.
		if (row.expiresAt().isBefore(Times.nowUtc())) {
			throw unauthorized();
		}

		// Check 5: loads the account the token belongs to. If the user was deleted, it
		// returns 401.
		UserRow user = users.findById(row.userId()).orElseThrow(AuthService::unauthorized);

		// Check 6: the account is switched off (banned or deactivated). Refresh is
		// refused. This is how you cut off a user within one access-token lifetime.
		if (!user.enabled()) {
			throw unauthorized();
		}

		// Rotation: marks this token as used, so it can never work again.
		if (!refreshTokens.revoke(row.id())) {
			// Someone used this token a moment ago. Only one caller may win.
			throw unauthorized();
		}

		// Creates a new access token (JWT) and a new refresh token, stores the new
		// refresh token's hash, and returns both. The new token uses the same familyId,
		// so the whole chain can be revoked together later.
		return issue(user, row.familyId());
	}

	@Transactional
	public void logout(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			return;
		}
		refreshTokens.findByHash(Hashing.sha256Hex(rawToken)).ifPresent(r -> refreshTokens.revokeFamily(r.familyId()));
	}

	private AuthResult issue(UserRow user, String familyId) {
		List<String> roles = users.roles(user.id());
		List<Long> hotelIds = users.hotelIds(user.id());
		String access = tokens.accessToken(user.id(), user.email(), user.fullName(), roles, hotelIds);

		byte[] random = new byte[32]; // 256 bits of randomness
		RANDOM.nextBytes(random);
		String rawRefresh = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
		refreshTokens.insert(UUID.randomUUID().toString(), user.id(), Hashing.sha256Hex(rawRefresh), familyId,
				Times.nowUtc().plusDays(refreshTtlDays));

		return new AuthResult(access, tokens.accessTtlSeconds(), rawRefresh,
				new UserView(user.id(), user.email(), user.fullName(), roles));
	}

	private static String normalize(String email) {
		return email.trim().toLowerCase();
	}

	private static ApiException badCredentials() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Email or password is not correct");
	}

	private static ApiException unauthorized() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED", "Please log in again");
	}

}
