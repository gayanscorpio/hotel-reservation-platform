package com.hotel.hotelservice.service;

import com.hotel.common.time.StayRules;
import com.hotel.common.time.Times;
import com.hotel.common.web.ApiException;
import com.hotel.hotelservice.Dtos.HoldRequest;
import com.hotel.hotelservice.Dtos.HoldResponse;
import com.hotel.hotelservice.Dtos.NightPrice;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only place where stock changes. Every method is ONE database transaction,
 * and every state change is a conditional UPDATE ('... where status = X'), so
 * two requests racing for the same thing cannot both win.
 *
 * Inventory per night: free = total_units - held_units - booked_units Hold
 * lifecycle: HELD -> CONFIRMED -> CANCELLED (HELD -> RELEASED or EXPIRED when
 * unpaid)
 */
@Service
public class HoldService {

	private static final Logger log = LoggerFactory.getLogger(HoldService.class);

	public record HoldRow(String bookingRef, long roomTypeId, LocalDate checkIn, LocalDate checkOut, int units,
			long totalCents, String status, LocalDateTime expiresAt) {
	}

	private record RoomRef(long roomTypeId, String roomTypeName, long hotelId, String hotelName, int maxGuests) {
	}

	private final JdbcClient jdbc;

	public HoldService(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Transactional
	public HoldResponse hold(HoldRequest r) {
		// The same booking asking again (a retry after a timeout) gets the same answer
		// and takes no extra stock.
		Optional<HoldRow> existing = find(r.bookingRef());
		if (existing.isPresent()) {
			HoldRow h = existing.get();
			if ("HELD".equals(h.status()) || "CONFIRMED".equals(h.status())) {
				return respond(h);
			}
			throw ApiException.gone("HOLD_CLOSED", "The hold for this booking is no longer active");
		}

		int nights = StayRules.nights(r.checkIn(), r.checkOut());
		RoomRef room = roomRef(r.roomTypeId());
		if (r.guests() > room.maxGuests() * r.units()) {
			throw ApiException.badRequest("TOO_MANY_GUESTS",
					"This room type sleeps " + room.maxGuests() + " guests per room");
		}

		LocalDateTime now = Times.nowUtc();

		// (1) Record the hold first. Its primary key (booking_ref) rejects a parallel
		// duplicate BEFORE any stock moves.
		jdbc.sql("""
				insert into stock_hold (booking_ref, room_type_id, check_in, check_out, units, total_cents, status,
				                        expires_at, created_at, updated_at)
				values (:ref, :rt, :in, :out, :units, 0, 'HELD', :expires, :now, :now)
				""").param("ref", r.bookingRef()).param("rt", r.roomTypeId()).param("in", r.checkIn())
				.param("out", r.checkOut()).param("units", r.units()).param("expires", now.plusSeconds(r.ttlSeconds()))
				.param("now", now).update();

		// (2) Take the stock for ALL nights in ONE statement. The condition is checked
		// row by row inside MySQL while the
		// row is locked, so two guests cannot both take the last unit. Rows are locked
		// in primary-key order
		// (room_type_id, night), so overlapping stays can never deadlock each other.
		int taken = jdbc.sql("""
				update room_inventory
				   set held_units = held_units + :units
				 where room_type_id = :rt
				   and night >= :in and night < :out
				   and held_units + booked_units + :units <= total_units
				""").param("units", r.units()).param("rt", r.roomTypeId()).param("in", r.checkIn())
				.param("out", r.checkOut()).update();

		// Fewer rows than nights = at least one night is sold out (or has no inventory
		// row): undo everything.
		if (taken != nights) {
			log.info("hold {} refused: {} of {} nights available", r.bookingRef(), taken, nights);
			throw ApiException.conflict("NO_AVAILABILITY", "These dates are no longer available for this room type");
		}

		// (3) Price: the sum of the nightly rates, fixed now and never taken from the
		// browser.
		long perUnit = jdbc.sql("""
				select coalesce(sum(price_cents), 0) from room_inventory
				 where room_type_id = :rt and night >= :in and night < :out
				""").param("rt", r.roomTypeId()).param("in", r.checkIn()).param("out", r.checkOut()).query(Long.class)
				.single();
		jdbc.sql("update stock_hold set total_cents = :total where booking_ref = :ref")
				.param("total", perUnit * r.units()).param("ref", r.bookingRef()).update();

		log.info("hold {} created: room type {} x{} for {} nights", r.bookingRef(), r.roomTypeId(), r.units(), nights);
		return respond(find(r.bookingRef()).orElseThrow());
	}

	/** Payment succeeded: held units become booked units. Safe to call twice. */
	@Transactional
	public HoldResponse confirm(String ref) {
		HoldRow h = find(ref).orElseThrow(() -> ApiException.notFound("Hold"));
		int changed = jdbc.sql(
				"update stock_hold set status = 'CONFIRMED', updated_at = :now where booking_ref = :ref and status = 'HELD'")
				.param("now", Times.nowUtc()).param("ref", ref).update();
		if (changed == 1) {
			jdbc.sql("""
					update room_inventory
					   set held_units = held_units - :u, booked_units = booked_units + :u
					 where room_type_id = :rt and night >= :in and night < :out
					""").param("u", h.units()).param("rt", h.roomTypeId()).param("in", h.checkIn())
					.param("out", h.checkOut()).update();
			log.info("hold {} confirmed", ref);
		} else {
			String status = find(ref).orElseThrow().status(); // somebody else moved it first: what is it now?
			if (!"CONFIRMED".equals(status)) {
				throw ApiException.gone("HOLD_CLOSED", "The hold is " + status + " and can no longer be confirmed");
			}
		}
		return respond(find(ref).orElseThrow());
	}

	/**
	 * Keeps stock held while a payment is in progress (the hold would otherwise
	 * lapse).
	 */
	@Transactional
	public void extend(String ref, int seconds) {
		LocalDateTime newExpiry = Times.nowUtc().plusSeconds(seconds);
		int changed = jdbc.sql("""
				update stock_hold set expires_at = :t, updated_at = :now
				 where booking_ref = :ref and status = 'HELD' and expires_at < :t
				""").param("t", newExpiry).param("now", Times.nowUtc()).param("ref", ref).update();
		if (changed == 0) {
			HoldRow h = find(ref).orElseThrow(() -> ApiException.notFound("Hold"));
			if (!"HELD".equals(h.status()) && !"CONFIRMED".equals(h.status())) {
				throw ApiException.gone("HOLD_CLOSED", "The hold is " + h.status());
			}
		}
	}

	/**
	 * Gives the stock back: HELD -> RELEASED (unpaid) or CONFIRMED -> CANCELLED
	 * (booking cancelled). Safe to call twice.
	 */
	@Transactional
	public void release(String ref) {
		boolean released = moveOut(ref, "HELD", "RELEASED");
		boolean cancelled = !released && moveOut(ref, "CONFIRMED", "CANCELLED");
		if (released || cancelled) {
			log.info("hold {} {}", ref, released ? "released" : "cancelled");
		}
	}

	/** Safety net used by the sweeper for holds nobody released. */
	@Transactional
	public boolean expire(String ref) {
		boolean expired = moveOut(ref, "HELD", "EXPIRED");
		if (expired) {
			log.info("hold {} expired by the sweeper", ref);
		}
		return expired;
	}

	public List<String> overdueHolds(LocalDateTime cutoff) {
		return jdbc.sql("select booking_ref from stock_hold where status = 'HELD' and expires_at < :cutoff limit 200")
				.param("cutoff", cutoff).query(String.class).list();
	}

	/**
	 * Conditional status change + returning units, in one transaction. Returns
	 * false if the hold was not in state 'from'.
	 */
	private boolean moveOut(String ref, String from, String to) {
		HoldRow h = find(ref).orElse(null);
		if (h == null) {
			return false;
		}
		int changed = jdbc.sql(
				"update stock_hold set status = :to, updated_at = :now where booking_ref = :ref and status = :from")
				.param("to", to).param("now", Times.nowUtc()).param("ref", ref).param("from", from).update();
		if (changed == 0) {
			return false;
		}
		String column = "HELD".equals(from) ? "held_units" : "booked_units"; // constant, not user input
		jdbc.sql("update room_inventory set " + column + " = " + column + " - :u "
				+ "where room_type_id = :rt and night >= :in and night < :out").param("u", h.units())
				.param("rt", h.roomTypeId()).param("in", h.checkIn()).param("out", h.checkOut()).update();
		return true;
	}

	private Optional<HoldRow> find(String ref) {
		return jdbc.sql("""
				select booking_ref, room_type_id, check_in, check_out, units, total_cents, status, expires_at
				  from stock_hold where booking_ref = :ref
				""").param("ref", ref).query(HoldRow.class).optional();
	}

	private RoomRef roomRef(long roomTypeId) {
		return jdbc
				.sql("""
						select rt.id as room_type_id, rt.name as room_type_name, h.id as hotel_id, h.name as hotel_name, rt.max_guests
						  from room_type rt join hotel h on h.id = rt.hotel_id
						 where rt.id = :id and h.active = true
						""")
				.param("id", roomTypeId).query(RoomRef.class).optional()
				.orElseThrow(() -> ApiException.notFound("Room type"));
	}

	private HoldResponse respond(HoldRow h) {
		RoomRef room = roomRef(h.roomTypeId());
		List<NightPrice> nightly = jdbc.sql("""
				select night, price_cents from room_inventory
				 where room_type_id = :rt and night >= :in and night < :out order by night
				""").param("rt", h.roomTypeId()).param("in", h.checkIn()).param("out", h.checkOut())
				.query((rs, i) -> new NightPrice(rs.getDate("night").toLocalDate(), rs.getLong("price_cents"))).list();
		return new HoldResponse(h.bookingRef(), room.hotelId(), room.hotelName(), room.roomTypeId(),
				room.roomTypeName(), h.checkIn(), h.checkOut(), h.units(), h.totalCents(), nightly,
				Times.toInstant(h.expiresAt()), h.status());
	}
}
