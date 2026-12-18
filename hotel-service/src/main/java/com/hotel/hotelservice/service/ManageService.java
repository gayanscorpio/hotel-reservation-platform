package com.hotel.hotelservice.service;

import com.hotel.common.security.JwtAuthConverter;
import com.hotel.common.web.ApiException;
import com.hotel.hotelservice.Dtos.InventoryUpdate;
import java.time.temporal.ChronoUnit;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Hotel manager functions (FR-M1, FR-M2). */
@Service
public class ManageService {

	private final JdbcClient jdbc;

	public ManageService(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Changes the number of units (and optionally the price) for a range of nights.
	 * Stock can never go below what is already held or booked (FR-M2): checked here
	 * with a clear message, and enforced again by the CHECK constraint on
	 * room_inventory.
	 */
	@Transactional
	@CacheEvict(cacheNames = { "search", "hotel" }, allEntries = true)
	public int updateInventory(Jwt jwt, long roomTypeId, InventoryUpdate u) {
		Long hotelId = jdbc.sql("select hotel_id from room_type where id = :id").param("id", roomTypeId)
				.query(Long.class).optional().orElseThrow(() -> ApiException.notFound("Room type"));

		boolean admin = JwtAuthConverter.hasRole(jwt, "ADMIN");
		if (!admin && !JwtAuthConverter.hotelIds(jwt).contains(hotelId)) {
			throw new ApiException(HttpStatus.FORBIDDEN, "NOT_YOUR_HOTEL", "You do not manage this hotel"); // ownership
																											// check
		}
		if (u.to().isBefore(u.from()) || ChronoUnit.DAYS.between(u.from(), u.to()) > 366) {
			throw ApiException.badRequest("BAD_RANGE", "The date range is not valid (maximum 367 nights)");
		}

		Long committed = jdbc.sql("""
				select count(*) from room_inventory
				 where room_type_id = :rt and night between :from and :to
				   and held_units + booked_units > :total
				""").param("rt", roomTypeId).param("from", u.from()).param("to", u.to()).param("total", u.totalUnits())
				.query(Long.class).single();
		if (committed != null && committed > 0) {
			throw ApiException.conflict("STOCK_BELOW_COMMITTED",
					committed + " night(s) already have more rooms held or booked than " + u.totalUnits());
		}

		return jdbc.sql("""
				update room_inventory
				   set total_units = :total, price_cents = coalesce(:price, price_cents)
				 where room_type_id = :rt and night between :from and :to
				""").param("total", u.totalUnits()).param("price", u.priceCents()).param("rt", roomTypeId)
				.param("from", u.from()).param("to", u.to()).update();
	}

}
