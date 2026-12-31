package com.hotel.notification.model;

/**
 * The columns the dispatcher needs. Field names match the columns (booking_ref
 * -> bookingRef).
 */
public record Notification(long id, String bookingRef, String type, String recipient, String subject, String body,
		int attempts) {
}
