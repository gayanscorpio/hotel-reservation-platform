package com.hotel.payment.repository;

import com.hotel.payment.model.Refund;
import com.hotel.payment.model.RefundStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** All SQL for the refund table. Same "one conditional UPDATE" rule as PaymentRepository. */
@Repository
public class RefundRepository {

    private static final String COLS = "id, payment_id, booking_ref, amount_cents, reason, status, failure_code, provider_ref, created_at, updated_at";

    private final JdbcClient jdbc;

    public RefundRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Refund map(ResultSet rs, int row) throws SQLException {
        return new Refund(
                rs.getString("id"), rs.getString("payment_id"), rs.getString("booking_ref"),
                rs.getLong("amount_cents"), rs.getString("reason"), RefundStatus.valueOf(rs.getString("status")),
                rs.getString("failure_code"), rs.getString("provider_ref"),
                rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class));
    }

    /** Throws DuplicateKeyException when this payment already has a refund (that makes duplicate requests harmless). */
    public void insert(Refund r) throws DuplicateKeyException {
        jdbc.sql("INSERT INTO refund (" + COLS + ") VALUES (:id,:pay,:ref,:amount,:reason,:status,NULL,NULL,:now,:now)")
                .param("id", r.id()).param("pay", r.paymentId()).param("ref", r.bookingRef())
                .param("amount", r.amountCents()).param("reason", r.reason()).param("status", r.status().name())
                .param("now", r.createdAt()).update();
    }

    public Optional<Refund> findByPaymentId(String paymentId) {
        return jdbc.sql("SELECT " + COLS + " FROM refund WHERE payment_id = :p").param("p", paymentId).query(RefundRepository::map).optional();
    }

    /** from -> to, only if still in "from". */
    public boolean transition(String id, RefundStatus from, RefundStatus to, LocalDateTime now) {
        return jdbc.sql("UPDATE refund SET status = :to, updated_at = :now WHERE id = :id AND status = :from")
                .param("to", to.name()).param("now", now).param("id", id).param("from", from.name()).update() == 1;
    }

    /** Final settlement from REQUESTED or PROCESSING. */
    public boolean settle(String id, RefundStatus to, String failureCode, String providerRef, LocalDateTime now) {
        return jdbc.sql("UPDATE refund SET status = :to, failure_code = :fc, provider_ref = COALESCE(:pr, provider_ref), updated_at = :now "
                        + "WHERE id = :id AND status IN ('REQUESTED','PROCESSING')")
                .param("to", to.name()).param("fc", failureCode).param("pr", providerRef).param("now", now).param("id", id)
                .update() == 1;
    }

    /** Refunds that are REQUESTED/PROCESSING since before "olderThan" (a service crashed half way). */
    public List<Refund> findOpenOlderThan(LocalDateTime olderThan, int limit) {
        return jdbc.sql("SELECT " + COLS + " FROM refund WHERE status IN ('REQUESTED','PROCESSING') AND updated_at < :t ORDER BY updated_at LIMIT :n")
                .param("t", olderThan).param("n", limit).query(RefundRepository::map).list();
    }
}
