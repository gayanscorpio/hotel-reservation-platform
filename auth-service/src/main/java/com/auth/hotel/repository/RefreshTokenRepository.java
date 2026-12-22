package com.auth.hotel.repository;

import com.hotel.common.time.Times;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshTokenRepository {

	private final JdbcClient jdbc;

	public RefreshTokenRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public record RefreshRow(String id, String userId, String tokenHash, String familyId, LocalDateTime expiresAt,
			LocalDateTime revokedAt) {
	}

	public void insert(String id, String userId, String tokenHash, String familyId, LocalDateTime expiresAt) {
		jdbc.sql("""
				insert into refresh_token (id, user_id, token_hash, family_id, expires_at, created_at)
				values (:id, :user, :hash, :family, :exp, :now)
				""").param("id", id).param("user", userId).param("hash", tokenHash).param("family", familyId)
				.param("exp", expiresAt).param("now", Times.nowUtc()).update();
	}

	public Optional<RefreshRow> findByHash(String tokenHash) {
		return jdbc.sql("""
				select id, user_id, token_hash, family_id, expires_at, revoked_at
				  from refresh_token where token_hash = :hash
				""").param("hash", tokenHash).query(RefreshRow.class).optional();
	}

	public void revoke(String id) {
		jdbc.sql("update refresh_token set revoked_at = :now where id = :id and revoked_at is null")
				.param("now", Times.nowUtc()).param("id", id).update();
	}

	/**
	 * Reuse of an old token means theft: every token of that login 'family' is
	 * revoked.
	 */
	public void revokeFamily(String familyId) {
		jdbc.sql("update refresh_token set revoked_at = :now where family_id = :family and revoked_at is null")
				.param("now", Times.nowUtc()).param("family", familyId).update();
	}
}
