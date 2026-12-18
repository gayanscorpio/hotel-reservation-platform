package com.hotel.booking.model;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One row of the booking table, as an immutable value. Money is integer cents; instants are UTC;
 * check-in/check-out are plain calendar dates (the stay is [checkIn, checkOut), see StayRules).
 * Field names follow the API: units (rooms booked), contactName/contactEmail/contactPhone.
 */
public record Booking(
        long id,
        String reference,            // public id shown to the guest, e.g. KS-7H3K9Q (API name: bookingRef)
        String userId,               // owner (the JWT subject, a string)
        BookingStatus status,
        long hotelId,
        String hotelName,            // copied at booking time so the booking never changes if the hotel is renamed
        String city,                 // hotel-service's hold response has no city, so this stays null for now
        long roomTypeId,
        String roomTypeName,
        LocalDate checkIn,
        LocalDate checkOut,
        int nights,
        int guests,
        int units,                   // number of rooms booked (column "rooms")
        long totalCents,             // GST included
        long gstCents,               // the GST part of totalCents (total * 15 / 115)
        String currency,             // "NZD"
        String contactName,
        String contactEmail,         // where the confirmation is sent
        String contactPhone,         // optional
        String holdId,               // hold key in hotel-service: it is the booking reference
        Instant holdExpiresAt,
        String paymentId,            // set once payment has started, else null
        int paymentAttempt,          // how many payment attempts were started (0 = none)
        String failureCode,          // reason of the last failed payment, else null
        Instant freeCancellationUntil,
        Instant createdAt) {
}
