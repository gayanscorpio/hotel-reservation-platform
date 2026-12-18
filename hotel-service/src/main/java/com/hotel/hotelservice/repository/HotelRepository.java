package com.hotel.hotelservice.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * All read queries of the hotel service. Plain SQL on purpose: the availability
 * query is the heart of the system.
 */
@Repository
public class HotelRepository {

	public record HotelRow(long id, String name, String city, String address, String description, int starRating,
			String amenities, double latitude, double longitude, String imageColor) {
	}

	public record RoomTypeRow(long id, long hotelId, String name, String description, int maxGuests,
			long basePriceCents) {
	}

	public record OfferRow(long hotelId, long roomTypeId, String name, int maxGuests, int freeUnits, long totalCents,
			long fromNightCents, int nights) {
	}

	private static final String HOTEL_COLUMNS = "id, name, city, address, description, star_rating, amenities, latitude, longitude, image_color";

	/**
	 * For every room type of the matching hotels: how many units are free on the
	 * WORST night of the stay, the total price and the number of nights found.
	 * 'having count(*) = :nights' makes sure every night of the stay has an
	 * inventory row, and 'min(free) >= :rooms' that every night has enough free
	 * units.
	 */
	private static final String OFFERS_SQL = """
			select h.id as hotel_id, rt.id as room_type_id, rt.name as name, rt.max_guests as max_guests,
			       min(ri.total_units - ri.held_units - ri.booked_units) as free_units,
			       sum(ri.price_cents)  as total_cents,
			       min(ri.price_cents)  as from_night_cents,
			       count(*)             as nights
			  from hotel h
			  join room_type rt      on rt.hotel_id = h.id
			  join room_inventory ri on ri.room_type_id = rt.id
			 where h.active = true
			   and %s
			   and rt.max_guests >= :guestsPerRoom
			   and ri.night >= :checkIn and ri.night < :checkOut
			 group by h.id, rt.id, rt.name, rt.max_guests
			having count(*) = :nights
			   and min(ri.total_units - ri.held_units - ri.booked_units) >= :rooms
			 order by h.id, total_cents
			""";

	private final JdbcClient jdbc;

	public HotelRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<String> cities() {
		return jdbc.sql("select distinct city from hotel where active = true order by city").query(String.class).list();
	}

	public List<HotelRow> hotelsInCity(String city) {
		return jdbc
				.sql("select " + HOTEL_COLUMNS
						+ " from hotel where city = :city and active = true order by star_rating desc, name")
				.param("city", city).query(HotelRow.class).list();
	}

	public Optional<HotelRow> hotel(long id) {
		return jdbc.sql("select " + HOTEL_COLUMNS + " from hotel where id = :id and active = true").param("id", id)
				.query(HotelRow.class).optional();
	}

	public List<RoomTypeRow> roomTypes(long hotelId) {
		return jdbc.sql("""
				select id, hotel_id, name, description, max_guests, base_price_cents
				  from room_type where hotel_id = :h order by base_price_cents
				""").param("h", hotelId).query(RoomTypeRow.class).list();
	}

	public List<OfferRow> offersInCity(String city, LocalDate checkIn, LocalDate checkOut, int nights,
			int guestsPerRoom, int rooms) {
		return jdbc.sql(OFFERS_SQL.formatted("h.city = :city")).param("city", city).param("checkIn", checkIn)
				.param("checkOut", checkOut).param("nights", nights).param("guestsPerRoom", guestsPerRoom)
				.param("rooms", rooms).query(OfferRow.class).list();
	}

	public List<OfferRow> offersForHotel(long hotelId, LocalDate checkIn, LocalDate checkOut, int nights,
			int guestsPerRoom, int rooms) {
		return jdbc.sql(OFFERS_SQL.formatted("h.id = :hotelId")).param("hotelId", hotelId).param("checkIn", checkIn)
				.param("checkOut", checkOut).param("nights", nights).param("guestsPerRoom", guestsPerRoom)
				.param("rooms", rooms).query(OfferRow.class).list();
	}
}
