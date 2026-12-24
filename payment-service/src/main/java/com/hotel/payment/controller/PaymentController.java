package com.hotel.payment.controller;

import com.hotel.payment.component.CallerGuard;
import com.hotel.payment.dto.ConfirmRequest;
import com.hotel.payment.dto.PaymentView;
import com.hotel.payment.service.PaymentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The guest's door (through api-gateway: /api/payments/** -> here
 * /payments/**). The guest's JWT subject must equal the payment's owner;
 * otherwise the payment looks "not found".
 */
@RestController
@RequestMapping("/payments")
public class PaymentController {

	private final PaymentService service;
	private final CallerGuard guard;

	public PaymentController(PaymentService service, CallerGuard guard) {
		this.service = service;
		this.guard = guard;
	}

	/** "Pay now": body {"methodToken":"tok_success"}. Safe to press twice. */
	@PostMapping("/{paymentId}/confirm")
	public PaymentView confirm(@PathVariable String paymentId, @RequestBody ConfirmRequest body) {
		return service.confirm(paymentId, body, guard.subject());
	}

	/** Look at my payment (the UI polls this after a timeout). */
	@GetMapping("/{paymentId}")
	public PaymentView get(@PathVariable String paymentId) {
		return service.getForGuest(paymentId, guard.subject());
	}
}
