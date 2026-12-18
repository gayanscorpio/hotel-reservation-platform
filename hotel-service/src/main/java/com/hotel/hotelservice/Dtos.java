package com.hotel.hotelservice;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Everything that crosses the API of the hotel service. Cached values implement
 * Serializable (Redis stores them as bytes).
 */
public final class Dtos {

	private Dtos() {
	}

	/** One room type that is free for the whole stay. */
	public record RoomOffer(long roomTypeId, String name, int maxGuests, int freeUnits, long totalCents,
			long fromNightCents, int nights) implements Serializable {
	}

	public record HotelOffer(long id, String name, String city, String address, int starRating, List<String> amenities,
			String imageColor, long fromTotalCents, long fromNightCents, List<RoomOffer> rooms)
			implements Serializable {
	}

	public record RoomTypeInfo(long id, String name, String description, int maxGuests, long basePriceCents)
			implements Serializable {
	}

	public record HotelInfo(long id, String name, String city, String address, String description, int starRating,
			List<String> amenities, String imageColor, double latitude, double longitude, List<RoomTypeInfo> roomTypes)
			implements Serializable {
	}

	/**
	 * Hotel page: static information plus, when dates were given, what is
	 * available.
	 */
	public record HotelDetail(HotelInfo hotel, List<RoomOffer> offers) {
	}

	public record NightPrice(LocalDate night, long cents) {
	}

	public record HoldRequest(@NotBlank String bookingRef, @NotNull Long roomTypeId, @NotNull LocalDate checkIn,
			@NotNull LocalDate checkOut, @Min(1) @Max(10) int units, @Min(1) @Max(40) int guests,
			@Min(30) @Max(7200) int ttlSeconds) {
	}

	public record HoldResponse(String bookingRef, long hotelId, String hotelName, long roomTypeId, String roomTypeName,
			LocalDate checkIn, LocalDate checkOut, int units, long totalCents, List<NightPrice> nightly,
			Instant expiresAt, String status) {
	}

	public record InventoryUpdate(@NotNull LocalDate from, @NotNull LocalDate to, @Min(0) int totalUnits,
			Long priceCents) {
	}
}
