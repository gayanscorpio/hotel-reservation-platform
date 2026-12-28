package com.hotel.booking.client;

import com.hotel.booking.dto.Dtos.CreatePaymentRequest;
import com.hotel.booking.dto.Dtos.PaymentDto;
import com.hotel.booking.security.ServiceTokenProvider;
import com.hotel.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;

import java.util.function.Supplier;

/**
 * Synchronous REST client for payment-service. booking-service asks for only two things:
 *   1. "create a payment for this booking and amount"  (the guest then confirms it directly)
 *   2. "show me this payment" (support)
 * The RESULT of a payment is never read from a response here: it arrives later as a Kafka event
 * (payment.events). That is what keeps the flow correct when payment-service is slow or restarts.
 *
 * Endpoints (internal, role SERVICE), compare with payment-service when you write it:
 *   POST /internal/payments       body CreatePaymentRequest, header Idempotency-Key
 *   GET  /internal/payments/{id}
 */
@Component
public class PaymentClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentClient.class);

    private final RestClient http;
    private final ServiceTokenProvider tokens;

    public PaymentClient(@LoadBalanced RestClient.Builder builder, ServiceTokenProvider tokens,
                         @Value("${clients.payment.base-url}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(5_000);
        this.http = builder.baseUrl(baseUrl).requestFactory(factory).build();
        this.tokens = tokens;
    }

    /**
     * Creates a payment.
     *
     * The idempotency key is "<bookingRef>-<attempt>": a network retry of the SAME attempt returns the SAME
     * payment (never two charges), while a retry after a failed payment is a NEW attempt with a new key.
     * Because the key makes the call safe to repeat, it is retried once on a connection problem.
     */
    public PaymentDto createPayment(String bookingRef, String userId, long amountCents, String currency, int attempt) {
        String key = bookingRef + "-" + attempt;
        CreatePaymentRequest body = new CreatePaymentRequest(bookingRef, userId,
                amountCents, currency, attempt, key);
        Supplier<PaymentDto> once = () -> http.post().uri("/internal/payments")
                .headers(h -> {
                    h.setBearerAuth(tokens.token());
                    h.set("Idempotency-Key", key);
                })
                .body(body).retrieve().body(PaymentDto.class);
        return call("createPayment", () -> {
            try {
                return once.get();
            } catch (ResourceAccessException e) {
                log.warn("Retrying createPayment once for {}: {}", key, e.getMessage());
                return once.get();
            }
        });
    }

    /** Looks up one payment (support). Returns null if payment-service does not know it. */
    public PaymentDto find(String paymentId) {
        try {
            return http.get().uri("/internal/payments/{id}", paymentId)
                    .headers(h -> h.setBearerAuth(tokens.token()))
                    .retrieve().body(PaymentDto.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) return null;
            throw translate("find", e);
        } catch (ResourceAccessException e) {
            // Support must still see the booking when payment-service is down: show UNKNOWN instead of failing.
            log.warn("payment-service unreachable while looking up {}: {}", paymentId, e.getMessage());
            return new PaymentDto(paymentId, "UNKNOWN", 0, "NZD");
        }
    }

    // ---------------------------------------------------------------------------------------------

    private <T> T call(String op, Supplier<T> action) {
        try {
            return action.get();
        } catch (RestClientResponseException e) {
            throw translate(op, e);
        } catch (ResourceAccessException e) {
            log.error("payment-service {} unreachable: {}", op, e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_SERVICE_UNAVAILABLE",
                    "Payments are not available right now. You have not been charged. Please try again.");
        }
    }

    private ApiException translate(String op, RestClientResponseException e) {
        int s = e.getStatusCode().value();
        log.error("payment-service {} failed: HTTP {} {}", op, s, e.getResponseBodyAsString());
        return new ApiException(s >= 500 ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY,
                "PAYMENT_SERVICE_ERROR", "Payments are not available right now. Please try again.");
    }
}
