package com.auth.hotel.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hotel.common.time.Times;

@Repository
public class UserRepository {
	private final JdbcClient jdbc;

	public UserRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public record UserRow(String id, String email, String passwordHash, String fullName, boolean enabled,
			int failedLogins, LocalDateTime lockedUntil) {
	}

	private static final String COLUMNS = "id, email, password_hash, full_name, enabled, failed_logins, locked_until";

	public Optional<UserRow> findByEmail(String email) {
		return jdbc.sql("select " + COLUMNS + " from app_user where email = :email").param("email", email)
				.query(UserRow.class).optional();
	}

	public Optional<UserRow> findById(String id) {
		return jdbc.sql("select " + COLUMNS + " from app_user where id = :id").param("id", id).query(UserRow.class)
				.optional();
	}

	public void insert(String id, String email, String passwordHash, String fullName) {
		jdbc.sql("""
				insert into app_user (id, email, password_hash, full_name, enabled, failed_logins, created_at)
				values (:id, :email, :hash, :name, true, 0, :now)
				""").param("id", id).param("email", email).param("hash", passwordHash).param("name", fullName)
				.param("now", Times.nowUtc()).update();
	}

	public void addRole(String userId, String role) {
		jdbc.sql("insert ignore into user_role (user_id, role) values (:u, :r)").param("u", userId).param("r", role)
				.update();
	}

	public void addHotel(String userId, long hotelId) {
		jdbc.sql("insert ignore into user_hotel (user_id, hotel_id) values (:u, :h)").param("u", userId)
				.param("h", hotelId).update();
	}

	public List<String> roles(String userId) {
		return jdbc.sql("select role from user_role where user_id = :u order by role").param("u", userId)
				.query(String.class).list();
	}

	public List<Long> hotelIds(String userId) {
		return jdbc.sql("select hotel_id from user_hotel where user_id = :u order by hotel_id").param("u", userId)
				.query(Long.class).list();
	}

	/**
	 * One atomic statement counts the failure and locks the account at the limit.
	 * MySQL evaluates SET assignments left to right and later ones see the earlier
	 * results, so locked_until is assigned BEFORE failed_logins is incremented.
	 */
	public void recordFailure(String id, int maxFailures, LocalDateTime lockUntil) {
		jdbc.sql("""
				update app_user
				   set locked_until  = case when failed_logins + 1 >= :max then :until else locked_until end,
				       failed_logins = failed_logins + 1
				 where id = :id
				""").param("max", maxFailures).param("until", lockUntil).param("id", id).update();
	}

	public void resetFailures(String id) {
		jdbc.sql("update app_user set failed_logins = 0, locked_until = null where id = :id").param("id", id).update();
	}

}
