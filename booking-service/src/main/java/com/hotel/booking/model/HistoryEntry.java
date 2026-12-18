package com.hotel.booking.model;

import java.time.Instant;

/** One line of a booking's audit trail (table booking_history). Shown on the support page. */
public record HistoryEntry(Instant at, String status, String note) {
}
