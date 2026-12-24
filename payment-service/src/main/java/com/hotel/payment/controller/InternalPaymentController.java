package com.hotel.payment.controller;

import com.hotel.payment.component.CallerGuard;
import com.hotel.payment.dto.CreatePaymentRequest;
import com.hotel.payment.dto.PaymentDto;
import com.hotel.payment.service.PaymentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service door, used by booking-service only. The api-gateway must NOT route /internal/** to the internet.
 * Booking finds us through Eureka by the name "payment-service" and sends a service token.
 */
@RestController
@RequestMapping("/internal/payments")
public class InternalPaymentController {

    private final PaymentService service;
    private final CallerGuard guard;

    public InternalPaymentController(PaymentService service, CallerGuard guard) {
        this.service = service;
        this.guard = guard;
    }

    /** Create (or re-read) the payment for one booking attempt. Same Idempotency-Key -> same payment. */
    @PostMapping
    public PaymentDto create(@RequestHeader("Idempotency-Key") String idempotencyKey, @RequestBody CreatePaymentRequest body) {
        guard.requireInternalCaller();
        return service.create(body, idempotencyKey);
    }

    /** Current state of a payment (404 when unknown). */
    @GetMapping("/{paymentId}")
    public PaymentDto get(@PathVariable String paymentId) {
        guard.requireInternalCaller();
        return service.get(paymentId);
    }
}
