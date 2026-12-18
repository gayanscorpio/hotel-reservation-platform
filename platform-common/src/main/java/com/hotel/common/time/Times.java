package com.hotel.common.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Time rules of the platform: - every timestamp stored in MySQL is UTC (columns
 * are DATETIME(6), values are LocalDateTime in UTC) - a stay is made of
 * calendar dates in the hotel's time zone, which is Pacific/Auckland for every
 * NZ hotel
 */
public final class Times {

	public static final ZoneId NZ = ZoneId.of("Pacific/Auckland");

	private Times() {
	}

	public static LocalDateTime nowUtc() {
		return LocalDateTime.now(ZoneOffset.UTC);
	}

	/** Today's date as a guest in New Zealand sees it (not the server's date). */
	public static LocalDate todayNz() {
		return LocalDate.now(NZ);
	}

	public static Instant toInstant(LocalDateTime utc) {
		return utc == null ? null : utc.toInstant(ZoneOffset.UTC);
	}

	public static LocalDateTime fromInstant(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}
}