package com.hotel.payment.repository;

import com.hotel.payment.model.Payment;
import com.hotel.payment.model.PaymentStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * All SQL for the payment table. Rule of this class: a status never changes with "read, then write".
 * Every change is ONE conditional UPDATE ("... WHERE id=? AND status IN (...)") and the caller looks at
 * the number of rows changed. Exactly one of two racing requests wins; the other sees 0 rows.
 */
@Repository
public class PaymentRepository {

    private static final String COLS = "id, booking_ref, user_id, amount_cents, currency, attempt, idempotency_key, "
            + "status, failure_code, provider_ref, created_at, updated_at";

    private final JdbcClient jdbc;

    public PaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Payment map(ResultSet rs, int row) throws SQLException {
        return new Payment(
                rs.getString("id"), rs.getString("booking_ref"), rs.getString("user_id"),
                rs.getLong("amount_cents"), rs.getString("currency"), rs.getInt("attempt"),
                rs.getString("idempotency_key"), PaymentStatus.valueOf(rs.getString("status")),
                rs.getString("failure_code"), rs.getString("provider_ref"),
                rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class));
    }

    /** Inserts a new CREATED payment. Throws DuplicateKeyException when the idempotency key or (booking, attempt) exists. */
    public void insert(Payment p) throws DuplicateKeyException {
        jdbc.sql("INSERT INTO payment (" + COLS + ") VALUES (:id,:ref,:user,:amount,:cur,:attempt,:idem,:status,NULL,NULL,:now,:now)")
                .param("id", p.id()).param("ref", p.bookingRef()).param("user", p.userId())
                .param("amount", p.amountCents()).param("cur", p.currency()).param("attempt", p.attempt())
                .param("idem", p.idempotencyKey()).param("status", p.status().name()).param("now", p.createdAt())
                .update();
    }

    public Optional<Payment> findById(String id) {
        return jdbc.sql("SELECT " + COLS + " FROM payment WHERE id = :id").param("id", id).query(PaymentRepository::map).optional();
    }

    public Optional<Payment> findByIdempotencyKey(String key) {
        return jdbc.sql("SELECT " + COLS + " FROM payment WHERE idempotency_key = :k").param("k", key).query(PaymentRepository::map).optional();
    }

    public Optional<Payment> findByBookingAndAttempt(String bookingRef, int attempt) {
        return jdbc.sql("SELECT " + COLS + " FROM payment WHERE booking_ref = :r AND attempt = :a")
                .param("r", bookingRef).param("a", attempt).query(PaymentRepository::map).optional();
    }

    /** The successful payment of a booking (used when a refund request carries no payment id). */
    public Optional<Payment> findSucceededByBooking(String bookingRef) {
        return jdbc.sql("SELECT " + COLS + " FROM payment WHERE booking_ref = :r AND status = 'SUCCEEDED' ORDER BY attempt DESC LIMIT 1")
                .param("r", bookingRef).query(PaymentRepository::map).optional();
    }

    /** Moves status from -> to only if the row is still in status "from". Returns true for the one winner. */
    public boolean transition(String id, PaymentStatus from, PaymentStatus to, LocalDateTime now) {
        return jdbc.sql("UPDATE payment SET status = :to, updated_at = :now WHERE id = :id AND status = :from")
                .param("to", to.name()).param("now", now).param("id", id).param("from", from.name())
                .update() == 1;
    }

    /** Final settlement: allowed from any of the "open" statuses; stores failure code / provider reference. */
    public boolean settle(String id, List<PaymentStatus> allowedFrom, PaymentStatus to,
                          String failureCode, String providerRef, LocalDateTime now) {
        List<String> from = allowedFrom.stream().map(Enum::name).toList();
        return jdbc.sql("UPDATE payment SET status = :to, failure_code = :fc, provider_ref = COALESCE(:pr, provider_ref), "
                        + "updated_at = :now WHERE id = :id AND status IN (:from)")
                .param("to", to.name()).param("fc", failureCode).param("pr", providerRef).param("now", now)
                .param("id", id).param("from", from)
                .update() == 1;
    }

    /** Payments stuck in the given statuses since before "olderThan" (oldest first). */
    public List<Payment> findStuck(List<PaymentStatus> statuses, LocalDateTime olderThan, int limit) {
        return jdbc.sql("SELECT " + COLS + " FROM payment WHERE status IN (:s) AND updated_at < :t ORDER BY updated_at LIMIT :n")
                .param("s", statuses.stream().map(Enum::name).toList()).param("t", olderThan).param("n", limit)
                .query(PaymentRepository::map).list();
    }
}
