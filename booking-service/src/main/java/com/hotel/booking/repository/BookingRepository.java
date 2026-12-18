package com.hotel.booking.repository;

import com.hotel.booking.dto.Dtos.CreateBookingRequest;
import com.hotel.booking.dto.Dtos.HotelHoldResponse;
import com.hotel.booking.model.Booking;
import com.hotel.booking.model.BookingStatus;
import com.hotel.booking.model.HistoryEntry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * All SQL for the booking-service's own database. No business rules here: the repository only stores and
 * fetches. Rules ("is this move allowed?") live in BookingStateService.
 *
 * Tables this class expects (check them against V1__booking_schema.sql and add what is missing):
 *
 *   booking(id BIGINT PK AUTO_INCREMENT, reference VARCHAR(16) UNIQUE NOT NULL, user_id VARCHAR(64) NOT NULL,
 *           status VARCHAR(20) NOT NULL, hotel_id BIGINT, hotel_name VARCHAR(120), city VARCHAR(60),
 *           room_type_id BIGINT, room_type_name VARCHAR(120), check_in DATE, check_out DATE, nights INT,
 *           guests INT, rooms INT, total_cents BIGINT, gst_cents BIGINT, currency CHAR(3),
 *           guest_name VARCHAR(120), guest_email VARCHAR(190), hold_id VARCHAR(64),
 *           hold_expires_at DATETIME(3), payment_id VARCHAR(64) NULL, payment_attempt INT NOT NULL DEFAULT 0,
 *           failure_code VARCHAR(40) NULL, free_cancel_until DATETIME(3), idempotency_key VARCHAR(80) NULL,
 *           created_at DATETIME(3) NOT NULL, updated_at DATETIME(3) NOT NULL,
 *           UNIQUE KEY uk_user_idem (user_id, idempotency_key), KEY ix_user (user_id, created_at))
 *
 *   booking_history(id BIGINT PK AUTO_INCREMENT, booking_ref VARCHAR(16) NOT NULL, status VARCHAR(20) NOT NULL,
 *                   note VARCHAR(255) NULL, created_at DATETIME(3) NOT NULL, KEY ix_ref (booking_ref))
 *
 * All DATETIME columns hold UTC. They are read and written as LocalDateTime (no driver time zone surprises).
 * MySQL allows many NULLs in a unique index, so bookings created without an idempotency key never clash.
 */
@Repository
public class BookingRepository {

    private static final ZoneId NZ = ZoneId.of("Pacific/Auckland");

    private static final String COLUMNS =
            "id, reference, user_id, status, hotel_id, hotel_name, city, room_type_id, room_type_name, "
                    + "check_in, check_out, nights, guests, rooms, total_cents, gst_cents, currency, guest_name, "
                    + "guest_email, contact_phone, hold_id, hold_expires_at, payment_id, payment_attempt, "
                    + "failure_code, free_cancel_until, created_at";

    /** Turns one result-set row into a Booking. Kept in one place so every query returns the same shape. */
    private static final RowMapper<Booking> MAPPER = (rs, rowNum) -> new Booking(
            rs.getLong("id"),
            rs.getString("reference"),
            rs.getString("user_id"),
            BookingStatus.valueOf(rs.getString("status")),
            rs.getLong("hotel_id"),
            rs.getString("hotel_name"),
            rs.getString("city"),
            rs.getLong("room_type_id"),
            rs.getString("room_type_name"),
            rs.getObject("check_in", java.time.LocalDate.class),
            rs.getObject("check_out", java.time.LocalDate.class),
            rs.getInt("nights"),
            rs.getInt("guests"),
            rs.getInt("rooms"),
            rs.getLong("total_cents"),
            rs.getLong("gst_cents"),
            rs.getString("currency"),
            rs.getString("guest_name"),
            rs.getString("guest_email"),
            rs.getString("contact_phone"),
            rs.getString("hold_id"),
            instant(rs, "hold_expires_at"),
            rs.getString("payment_id"),
            rs.getInt("payment_attempt"),
            rs.getString("failure_code"),
            instant(rs, "free_cancel_until"),
            instant(rs, "created_at"));

    private final JdbcTemplate jdbc;

    public BookingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------------------------------------
    // Reads
    // ---------------------------------------------------------------------------------------------

    /** Finds a booking by its public reference. Empty if it does not exist. */
    public Optional<Booking> findByReference(String reference) {
        return jdbc.query("select " + COLUMNS + " from booking where reference = ?", MAPPER, reference)
                .stream().findFirst();
    }

    /** Used for idempotency: has this user already created a booking with this key? */
    public Optional<Booking> findByUserAndKey(String userId, String idempotencyKey) {
        return jdbc.query("select " + COLUMNS + " from booking where user_id = ? and idempotency_key = ?",
                MAPPER, userId, idempotencyKey).stream().findFirst();
    }

    /** All bookings of one user, newest first (the "My bookings" page). Uses index ix_user. */
    public List<Booking> findByUser(String userId) {
        return jdbc.query("select " + COLUMNS + " from booking where user_id = ? order by created_at desc",
                MAPPER, userId);
    }

    /**
     * References of bookings whose hold ran out without payment: still HELD or PAYMENT_FAILED and past
     * hold_expires_at. PAYMENT_PENDING is excluded on purpose: a payment is in flight and its result decides.
     * Limited to 200 per sweep so one sweep never runs long; the next sweep takes the rest.
     */
    public List<String> dueForExpiry(Instant now) {
        return jdbc.queryForList("select reference from booking where status in ('HELD','PAYMENT_FAILED') "
                + "and hold_expires_at < ? order by hold_expires_at limit 200", String.class, toUtc(now));
    }

    /**
     * References whose rooms still have to be handed back to hotel-service (the first release attempt failed or
     * never ran). {@code olderThan} gives the normal release a few seconds to finish before the retry job
     * tries again.
     */
    public List<String> stockReleasePending(Instant olderThan) {
        return jdbc.queryForList("select reference from booking where stock_release_pending = 1 "
                + "and updated_at < ? order by updated_at limit 200", String.class, toUtc(olderThan));
    }

    /** Remembers (in the same transaction as the status change) that the rooms must be released. */
    public void markStockReleasePending(String reference) {
        jdbc.update("update booking set stock_release_pending = 1 where reference = ?", reference);
    }

    /** The rooms were released: stop retrying. */
    public void clearStockReleasePending(String reference) {
        jdbc.update("update booking set stock_release_pending = 0 where reference = ?", reference);
    }

    /** The audit trail of one booking, oldest first. */
    public List<HistoryEntry> history(String reference) {
        return jdbc.query("select created_at, status, note from booking_history where booking_ref = ? order by id",
                (rs, i) -> new HistoryEntry(instant(rs, "created_at"), rs.getString("status"), rs.getString("note")),
                reference);
    }

    // ---------------------------------------------------------------------------------------------
    // Writes
    // ---------------------------------------------------------------------------------------------

    /**
     * Inserts a new booking in state HELD together with its first history line, in ONE transaction.
     * Throws DuplicateKeyException if (user_id, idempotency_key) already exists; the caller handles that.
     *
     * The free-cancellation deadline is fixed now: midnight (New Zealand time) at the start of the day that is
     * two days before check-in. Storing it means a later rule change cannot alter an existing booking.
     */
    @Transactional
    public Booking insertHeld(String userId, String reference, String idempotencyKey,
                              CreateBookingRequest req, HotelHoldResponse hold) {
        int nights = (int) ChronoUnit.DAYS.between(req.checkIn(), req.checkOut());
        Instant freeUntil = req.checkIn().minusDays(2).atStartOfDay(NZ).toInstant();
        // hotel-service returns the expiry as an ISO string; OffsetDateTime reads both "...Z" and "...+13:00".
        Instant expiresAt = java.time.OffsetDateTime.parse(hold.expiresAt()).toInstant();
        // GST is included in the total: gst = total * 15 / 115 (integer cents, rounded down).
        long gstCents = hold.totalCents() * 15 / 115;
        LocalDateTime now = utcNow();

        jdbc.update("insert into booking (reference, user_id, status, hotel_id, hotel_name, city, room_type_id, "
                        + "room_type_name, check_in, check_out, nights, guests, rooms, total_cents, gst_cents, currency, "
                        + "guest_name, guest_email, contact_phone, hold_id, hold_expires_at, payment_attempt, "
                        + "free_cancel_until, idempotency_key, created_at, updated_at) "
                        + "values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,0,?,?,?,?)",
                reference, userId, BookingStatus.HELD.name(), hold.hotelId(), hold.hotelName(), null,
                req.roomTypeId(), hold.roomTypeName(), req.checkIn(), req.checkOut(), nights, req.guests(),
                req.units(), hold.totalCents(), gstCents, "NZD", req.contactName(), req.contactEmail(),
                req.contactPhone(), reference /* hold key in hotel-service = booking reference */,
                toUtc(expiresAt), toUtc(freeUntil), idempotencyKey, now, now);

        addHistory(reference, BookingStatus.HELD, "Rooms held until " + expiresAt);
        return findByReference(reference).orElseThrow();
    }

    /**
     * Atomic compare-and-set of the status: changes it ONLY if the current status is one of {@code allowedFrom}.
     * Returns the number of rows changed: 1 = we moved it, 0 = someone else got there first (or the move is
     * illegal). Two concurrent requests can therefore never both succeed.
     * {@code failureCode} is stored on PAYMENT_FAILED and cleared on any other status.
     */
    public int updateStatus(String reference, Collection<BookingStatus> allowedFrom,
                            BookingStatus to, String failureCode) {
        // Bind values in the same order as the ? marks in the SQL below.
        Object[] full = new Object[4 + allowedFrom.size()];
        full[0] = to.name();
        full[1] = failureCode;
        full[2] = toUtc(Instant.now());
        full[3] = reference;
        int k = 4;
        for (BookingStatus s : allowedFrom) {
            full[k++] = s.name();
        }
        return jdbc.update("update booking set status = ?, failure_code = ?, updated_at = ? "
                + "where reference = ? and status in (" + placeholders(allowedFrom.size()) + ")", full);
    }

    /**
     * Records that a payment attempt started: stores the paymentId, bumps the attempt counter, moves the hold
     * expiry to {@code newHoldExpiresAt} (hotel-service extended its hold, so our copy must follow) and moves
     * to PAYMENT_PENDING, but only from a state that allows paying. Returns 1 on success, 0 if the state was wrong.
     */
    public int markPaymentPending(String reference, String paymentId, Collection<BookingStatus> allowedFrom,
                                  Instant newHoldExpiresAt) {
        Object[] full = new Object[4 + allowedFrom.size()];
        full[0] = paymentId;
        full[1] = toUtc(newHoldExpiresAt);
        full[2] = toUtc(Instant.now());
        full[3] = reference;
        int k = 4;
        for (BookingStatus s : allowedFrom) {
            full[k++] = s.name();
        }
        return jdbc.update("update booking set status = 'PAYMENT_PENDING', payment_id = ?, hold_expires_at = ?, "
                + "payment_attempt = payment_attempt + 1, failure_code = null, updated_at = ? "
                + "where reference = ? and status in (" + placeholders(allowedFrom.size()) + ")", full);
    }

    /** Stores the id of the payment that paid (or tried to pay) this booking. */
    public void setPaymentId(String reference, String paymentId) {
        jdbc.update("update booking set payment_id = ?, updated_at = ? where reference = ?",
                paymentId, toUtc(Instant.now()), reference);
    }

    /** Points the booking at a new hold key (used when a late payment makes us hold the room again). */
    public void setHoldRef(String reference, String holdRef) {
        jdbc.update("update booking set hold_id = ?, updated_at = ? where reference = ?",
                holdRef, toUtc(Instant.now()), reference);
    }

    /** Records the refund amount and its progress: REQUESTED -> REFUNDED. */
    public void setRefund(String reference, long refundCents, String refundStatus) {
        jdbc.update("update booking set refund_cents = ?, refund_status = ?, updated_at = ? where reference = ?",
                refundCents, refundStatus, toUtc(Instant.now()), reference);
    }

    /** Appends one line to the audit trail. Always called in the same transaction as the status change. */
    public void addHistory(String reference, BookingStatus status, String note) {
        jdbc.update("insert into booking_history (booking_ref, status, note, created_at) values (?,?,?,?)",
                reference, status.name(), note, utcNow());
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    /** "?,?,?" for an IN (...) list. Only the COUNT is concatenated into the SQL; values are always bound. */
    private static String placeholders(int n) {
        return String.join(",", java.util.Collections.nCopies(n, "?"));
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static LocalDateTime toUtc(Instant i) {
        return i == null ? null : LocalDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime t = rs.getObject(column, LocalDateTime.class);
        return t == null ? null : t.toInstant(ZoneOffset.UTC);
    }
}
