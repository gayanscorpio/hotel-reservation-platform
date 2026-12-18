package com.hotel.booking.controller;

import com.hotel.booking.dto.Dtos.BookingView;
import com.hotel.booking.dto.Dtos.CreateBookingRequest;
import com.hotel.booking.dto.Dtos.PaymentIntentView;
import com.hotel.booking.dto.Dtos.SupportView;
import com.hotel.booking.service.BookingService;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The user id always comes from the verified token ('sub'), never from the
 * request body or URL.
 */
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

	private final BookingService bookings;

	public BookingController(BookingService bookings) {
		this.bookings = bookings;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public BookingView create(@Valid @RequestBody CreateBookingRequest request,
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			@AuthenticationPrincipal Jwt jwt) {
		return bookings.create(jwt.getSubject(), request, idempotencyKey);
	}

	@GetMapping
	public List<BookingView> mine(@AuthenticationPrincipal Jwt jwt) {
		return bookings.mine(jwt.getSubject());
	}

	@GetMapping("/{ref}")
	public BookingView get(@PathVariable String ref, @AuthenticationPrincipal Jwt jwt) {
		return bookings.get(jwt.getSubject(), ref);
	}

	@PostMapping("/{ref}/pay")
	public PaymentIntentView pay(@PathVariable String ref, @AuthenticationPrincipal Jwt jwt) {
		return bookings.pay(jwt.getSubject(), ref);
	}

	@PostMapping("/{ref}/cancel")
	public BookingView cancel(@PathVariable String ref, @AuthenticationPrincipal Jwt jwt) {
		return bookings.cancel(jwt.getSubject(), ref);
	}

	/**
	 * Support agents and admins (see SecurityConfig): any booking, with its
	 * history.
	 */
	@GetMapping("/support/{ref}")
	public SupportView support(@PathVariable String ref) {
		return bookings.supportView(ref);
	}

}
