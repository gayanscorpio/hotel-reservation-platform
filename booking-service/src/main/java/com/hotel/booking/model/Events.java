package com.hotel.booking.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the JSON payloads that booking-service publishes on Kafka (through the outbox).
 * The payload carries everything notification-service needs to write an email, so it never has to call back
 * into booking-service. Dates are ISO strings, so the JSON is the same whatever mapper each side uses.
 * The maps are mutable on purpose: callers add extra keys (refundCents, reason, attempt ...).
 *
 * Event types used on topic "booking.events":
 *   BookingConfirmed, BookingCancelled, BookingExpired, BookingPaymentFailed, BookingRefunded, RefundRequested
 */
public final class Events {

    private Events() {
    }

    /** Facts about a booking that every booking event contains. */
    public static Map<String, Object> bookingData(Booking b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bookingRef", b.reference());
        m.put("hotelId", b.hotelId());
        m.put("hotelName", b.hotelName());
        m.put("roomTypeName", b.roomTypeName());
        m.put("checkIn", b.checkIn().toString());
        m.put("checkOut", b.checkOut().toString());
        m.put("nights", b.nights());
        m.put("units", b.units());
        m.put("guests", b.guests());
        m.put("totalCents", b.totalCents());
        m.put("gstCents", b.gstCents());
        m.put("currency", b.currency());
        m.put("contactName", b.contactName());
        m.put("contactEmail", b.contactEmail());
        return m;
    }

    /** The message payment-service reads to start a refund. */
    public static Map<String, Object> refundRequested(String bookingRef, String paymentId, long amountCents,
                                                      String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bookingRef", bookingRef);
        m.put("paymentId", paymentId);
        m.put("amountCents", amountCents);
        m.put("reason", reason);
        return m;
    }
}
