package com.hotel.common.time;

import com.hotel.common.web.ApiException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Business rules BR-1: a stay is the half-open range [checkIn, checkOut). */
public final class StayRules {

	public static final int MAX_NIGHTS = 28;
	public static final int MAX_DAYS_AHEAD = 365;

	private StayRules() {
	}

	/** Returns the number of nights, or throws a 400 that the UI can show. */
	public static int nights(LocalDate checkIn, LocalDate checkOut) {
		if (checkIn == null || checkOut == null) {
			throw ApiException.badRequest("DATES_REQUIRED", "Check-in and check-out dates are required");
		}
		long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
		if (nights < 1 || nights > MAX_NIGHTS) {
			throw ApiException.badRequest("BAD_STAY_LENGTH", "A stay is between 1 and " + MAX_NIGHTS + " nights");
		}
		LocalDate today = Times.todayNz();
		if (checkIn.isBefore(today)) {
			throw ApiException.badRequest("PAST_DATE", "Check-in cannot be in the past");
		}
		if (checkIn.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
			throw ApiException.badRequest("TOO_FAR_AHEAD", "Bookings open up to " + MAX_DAYS_AHEAD + " days ahead");
		}
		return (int) nights;
	}

}
