package com.hotel.notification.repository;

import com.hotel.notification.model.Notification;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * All SQL of the service. Every status change is a CONDITIONAL update ("where
 * status = ..."), so two pods cannot clash.
 */
@Repository
public class NotificationRepository {

	private final JdbcClient jdbc;

	public NotificationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static Timestamp ts(Instant t) {
		return Timestamp.from(t);
	}

	/**
	 * Saves a new email. Returns false when this booking already has this email
	 * type (= duplicate, nothing saved).
	 */
	public boolean insert(String ref, String type, String to, String subject, String body, String status,
			String error) {
		try {
			jdbc.sql("""
					insert into notification (booking_ref, type, recipient, subject, body, status, last_error,
					                          created_at, next_attempt_at)
					values (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
					.params(ref, type, to, subject, body, status, error, ts(Instant.now()), ts(Instant.now())).update();
			return true;
		} catch (DuplicateKeyException duplicate) {
			return false; // the unique key refused it: already handled
		}
	}

	/** PENDING rows that are due now, oldest first. */
	public List<Notification> findDue(int limit) {
		return jdbc.sql("""
				select id, booking_ref, type, recipient, subject, body, attempts
				from notification
				where status = 'PENDING' and next_attempt_at <= ?
				order by id limit ?""").params(ts(Instant.now()), limit).query(Notification.class).list();
	}

	/**
	 * PENDING -> SENDING. True only for the ONE caller that wins (others see 0
	 * rows).
	 */
	public boolean claim(long id) {
		return jdbc.sql("""
				update notification set status = 'SENDING', attempts = attempts + 1, claimed_at = ?
				where id = ? and status = 'PENDING'""").params(ts(Instant.now()), id).update() == 1;
	}

	public void markSent(long id) {
		jdbc.sql("""
				update notification set status = 'SENT', sent_at = ?, last_error = null
				where id = ? and status = 'SENDING'""").params(ts(Instant.now()), id).update();
	}

	/**
	 * SMTP failed: back to PENDING with a later time, or FAILED when the attempts
	 * are used up.
	 */
	public void markFailedAttempt(long id, String error, Instant nextTry, int maxAttempts) {
		String shortError = error == null ? "unknown" : error.substring(0, Math.min(error.length(), 500));
		jdbc.sql("""
				update notification
				set status = case when attempts >= ? then 'FAILED' else 'PENDING' end,
				    last_error = ?, next_attempt_at = ?
				where id = ? and status = 'SENDING'""").params(maxAttempts, shortError, ts(nextTry), id).update();
	}

	/**
	 * Rows stuck in SENDING (crash after sending?) -> UNKNOWN. Never resent
	 * automatically. Returns how many.
	 */
	public int markStuckUnknown(Instant olderThan) {
		return jdbc.sql("""
				update notification
				set status = 'UNKNOWN', last_error = 'stopped while sending; check the mailbox before resending'
				where status = 'SENDING' and claimed_at < ?""").params(ts(olderThan)).update();
	}
}