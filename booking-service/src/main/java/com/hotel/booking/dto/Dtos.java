package com.hotel.booking.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * API objects of the booking service (what the UI sees) and the small remote
 * objects used to call other services.
 */

public final class Dtos {
	private Dtos() {
	}

	// ---------- API (UI <-> booking service) ----------

	public record CreateBookingRequest(@NotNull Long roomTypeId, @NotNull LocalDate checkIn,
			@NotNull LocalDate checkOut, @Min(1) @Max(10) int units, @Min(1) @Max(40) int guests,
			@NotBlank @Size(max = 120) String contactName, @NotBlank @Email @Size(max = 254) String contactEmail,
			@Size(max = 40) String contactPhone) {
	}

	public record BookingView(String bookingRef, String status, long hotelId, String hotelName, String roomTypeName,
			LocalDate checkIn, LocalDate checkOut, int nights, int units, int guests, long totalCents, long gstCents,
			String currency, Instant holdExpiresAt, String paymentId, String contactName, String contactEmail,
			String contactPhone, boolean canPay, boolean canCancel, boolean freeCancellation,
			LocalDate freeCancellationUntil, long refundCents, Instant createdAt) {
	}

	public record PaymentIntentView(String paymentId, long amountCents, String currency, String status) {
	}

	public record HistoryEntry(String status, String reason, Instant at) {
	}

	public record SupportView(BookingView booking, List<HistoryEntry> history) {
	}

	// ---------- remote: hotel service ----------

	/**
	 * Dates travel as ISO strings (2027-01-14) so the JSON is the same whatever
	 * mapper configuration each side has.
	 */
	public record HotelHoldRequest(String bookingRef, long roomTypeId, String checkIn, String checkOut, int units,
			int guests, int ttlSeconds) {
	}

	public record HotelHoldResponse(String bookingRef, long hotelId, String hotelName, long roomTypeId,
			String roomTypeName, String checkIn, String checkOut, int units, long totalCents,
			List<Map<String, Object>> nightly, String expiresAt, String status) {
	}

	// ---------- remote: payment service ----------

	public record CreatePaymentRequest(String bookingRef, String userId, long amountCents, String currency, int attempt,
			String idempotencyKey) {
	}

	public record PaymentDto(String paymentId, String status, long amountCents, String currency) {
	}

}
