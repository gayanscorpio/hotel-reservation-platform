package com.hotel.booking.service;

import com.hotel.booking.dto.Dtos.BookingView;
import com.hotel.booking.dto.Dtos.HistoryEntry;
import com.hotel.booking.model.Booking;
import com.hotel.booking.model.BookingStatus;

import java.time.Instant;

/**
 * Converts internal objects into the API objects the UI receives (Dtos). Keeping this in one place means the
 * rules the UI shows ("can I pay?", "is cancellation free?") are decided by the server, never guessed in the browser.
 */
final class BookingMapper {

    private BookingMapper() {
    }

    static BookingView toView(Booking b) {
        Instant now = Instant.now();

        // Payment is possible only from a payable state AND while the hold is still alive.
        boolean holdAlive = b.holdExpiresAt() != null && now.isBefore(b.holdExpiresAt());
        boolean canPay = b.status().canPay() && holdAlive;

        // Free cancellation: only meaningful for a paid booking, and only until the deadline stored at booking time.
        boolean freeCancellation = b.status() == BookingStatus.CONFIRMED
                && b.freeCancellationUntil() != null && now.isBefore(b.freeCancellationUntil());
        long refundCents = freeCancellation ? b.totalCents() : 0;

        return new BookingView(
                b.reference(), b.status().name(), b.hotelId(), b.hotelName(), b.roomTypeName(),
                b.checkIn(), b.checkOut(), b.nights(), b.units(), b.guests(),
                b.totalCents(), b.gstCents(), b.currency(), b.holdExpiresAt(), b.paymentId(),
                b.contactName(), b.contactEmail(), b.contactPhone(),
                canPay, b.status().canCancel(), freeCancellation,
                b.checkIn().minusDays(2),              // last day of free cancellation (shown as a date)
                refundCents, b.createdAt());
    }

    static HistoryEntry toApi(com.hotel.booking.model.HistoryEntry h) {
        return new HistoryEntry(h.status(), h.note(), h.at());
    }
}
