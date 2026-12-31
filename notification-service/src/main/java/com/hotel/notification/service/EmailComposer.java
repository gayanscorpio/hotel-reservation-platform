package com.hotel.notification.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Builds the email for one event. Pure text work: no database, no Kafka, easy
 * to unit-test. Everything it needs is in the event data (see booking-service
 * Events.java), so we never call booking-service.
 */
public final class EmailComposer {

	/** A finished email. */
	public record Email(String type, String bookingRef, String to, String subject, String html) {
	}

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy",
			Locale.forLanguageTag("en-NZ"));

	private EmailComposer() {
	}

	/**
	 * True for the event types that send an email (RefundRequested and unknown
	 * types do not).
	 */
	public static boolean sendsEmail(String type) {
		return switch (type == null ? "" : type) {
		case "BookingConfirmed", "BookingPaymentFailed", "BookingExpired", "BookingCancelled", "BookingRefunded" ->
			true;
		default -> false;
		};
	}

	/**
	 * Empty when the event has no guest address (the caller records that instead of
	 * sending).
	 */
	public static Optional<Email> compose(String type, Map<String, Object> d) {
		String ref = text(d, "bookingRef");
		String to = text(d, "contactEmail");
		if (ref.isBlank() || to.isBlank()) {
			return Optional.empty();
		}
		String name = text(d, "contactName").isBlank() ? "guest" : text(d, "contactName");

		String subject;
		String headline;
		String intro;
		switch (type) {
		case "BookingConfirmed" -> {
			subject = "Booking confirmed - " + ref;
			headline = "Your booking is confirmed";
			intro = "Thank you, your payment was received and your room is reserved.";
		}
		case "BookingPaymentFailed" -> {
			subject = "Payment failed - " + ref;
			headline = "We could not take your payment";
			intro = "Your payment did not go through and the booking has ended. The room was released. "
					+ "You are welcome to make a new booking.";
		}
		case "BookingExpired" -> {
			subject = "Your hold has ended - " + ref;
			headline = "Your hold has ended";
			intro = "The room was held for you but payment was not completed in time, so it was released.";
		}
		case "BookingCancelled" -> {
			subject = "Booking cancelled - " + ref;
			headline = "Your booking was cancelled";
			intro = d.get("refundCents") == null ? "Your booking has been cancelled."
					: "Your booking has been cancelled. A refund of " + money(d.get("refundCents"), d)
							+ " is on its way.";
		}
		case "BookingRefunded" -> {
			subject = "Refund processed - " + ref;
			headline = "Your refund was processed";
			Object amount = d.get("refundCents") != null ? d.get("refundCents") : d.get("totalCents");
			intro = "We have returned " + money(amount, d) + " to your original payment method.";
		}
		default -> {
			return Optional.empty();
		}
		}

		String html = """
				<div style="font-family:Arial,sans-serif;max-width:560px;margin:auto;color:#222">
				  <h2 style="color:#0f766e">%s</h2>
				  <p>Kia ora %s,</p>
				  <p>%s</p>
				  <table style="border-collapse:collapse;width:100%%">
				    %s%s%s%s%s
				  </table>
				  <p style="color:#777;font-size:12px">Booking reference %s. This is an automatic message, please do not reply.</p>
				</div>"""
				.formatted(esc(headline), esc(name), esc(intro), row("Hotel", text(d, "hotelName")),
						row("Room", text(d, "roomTypeName") + (d.get("units") == null ? "" : " x " + text(d, "units"))),
						row("Dates", dates(d)), row("Guests", text(d, "guests")),
						row("Total (incl. GST)", money(d.get("totalCents"), d)), esc(ref));

		return Optional.of(new Email(type, ref, to, subject, html));
	}

	// ---- small helpers
	// -------------------------------------------------------------------------

	private static String text(Map<String, Object> d, String key) {
		Object v = d.get(key);
		return v == null ? "" : String.valueOf(v);
	}

	/** One table row; skipped when the value is empty. */
	private static String row(String label, String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		return "<tr><td style=\"padding:4px 8px;color:#777\">" + esc(label) + "</td>"
				+ "<td style=\"padding:4px 8px\"><b>" + esc(value) + "</b></td></tr>";
	}

	private static String dates(Map<String, Object> d) {
		try {
			LocalDate in = LocalDate.parse(text(d, "checkIn"));
			LocalDate out = LocalDate.parse(text(d, "checkOut"));
			return in.format(DATE) + " to " + out.format(DATE) + " (" + text(d, "nights") + " nights)";
		} catch (RuntimeException notADate) {
			return "";
		}
	}

	/**
	 * Integer cents -> "NZD 690.00". Money stays in cents everywhere else in the
	 * platform.
	 */
	private static String money(Object cents, Map<String, Object> d) {
		if (!(cents instanceof Number n)) {
			return "";
		}
		String currency = text(d, "currency").isBlank() ? "NZD" : text(d, "currency");
		return currency + " " + BigDecimal.valueOf(n.longValue(), 2).toPlainString();
	}

	/**
	 * Escape user-controlled text so a name like "<script>" cannot inject HTML into
	 * the email.
	 */
	private static String esc(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
