package com.hotel.booking.client;

import com.hotel.booking.dto.Dtos.CreateBookingRequest;
import com.hotel.booking.dto.Dtos.HotelHoldRequest;
import com.hotel.booking.dto.Dtos.HotelHoldResponse;
import com.hotel.booking.security.ServiceTokenProvider;
import com.hotel.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Synchronous REST client for hotel-service (the owner of room inventory).
 *
 * The hold in hotel-service is keyed by the BOOKING REFERENCE (there is no separate hold id), so:
 *  - repeating hold() after a timeout cannot hold twice, and
 *  - extend / confirm / release all take the booking reference.
 *
 * Every call uses a SERVICE token, short timeouts (connect 2 s, read 5 s), and translates remote errors into
 * ApiException so the guest sees a clean message.
 *
 * Endpoint paths below are what I assumed; compare them with hotel-service's HoldController and change
 * the four URI strings if they differ:
 *   POST /internal/holds                   body HotelHoldRequest
 *   POST /internal/holds/{ref}/extend      body {"ttlSeconds": n}
 *   POST /internal/holds/{ref}/confirm
 *   POST /internal/holds/{ref}/release     idempotent
 */
@Component
public class HotelClient {

    private static final Logger log = LoggerFactory.getLogger(HotelClient.class);

    private final RestClient http;
    private final ServiceTokenProvider tokens;
    private final int holdSeconds;      // booking.hold-seconds     (600  = 10 minutes)
    private final int payHoldSeconds;   // booking.pay-hold-seconds (900  = 15 minutes)

    public HotelClient(@LoadBalanced RestClient.Builder builder, ServiceTokenProvider tokens,
                       @Value("${clients.hotel.base-url}") String baseUrl,
                       @Value("${booking.hold-seconds}") int holdSeconds,
                       @Value("${booking.pay-hold-seconds}") int payHoldSeconds) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(5_000);
        this.http = builder.baseUrl(baseUrl).requestFactory(factory).build();
        this.tokens = tokens;
        this.holdSeconds = holdSeconds;
        this.payHoldSeconds = payHoldSeconds;
    }

    /**
     * Holds the rooms for holdSeconds. hotel-service decrements stock with one atomic conditional UPDATE, so two
     * guests racing for the last room cannot both succeed: the loser gets 409, which we report as SOLD_OUT.
     * The response carries hotelId, names and the total price (hotel-service is the source of truth for price).
     * Dates go as ISO strings, matching HotelHoldRequest.
     */
    public HotelHoldResponse hold(String bookingRef, CreateBookingRequest req) {
        return hold(new HotelHoldRequest(bookingRef, req.roomTypeId(),
                req.checkIn().toString(), req.checkOut().toString(), req.units(), req.guests(), holdSeconds));
    }

    /**
     * Same call with a ready-made request. BookingProcessManager uses it for a late payment, to hold the room
     * again under a new key and with its own (short) time to live.
     * IMPORTANT: hotel-service must treat a repeated hold with the SAME bookingRef as "return the existing
     * hold" (200), not as 409, otherwise a Kafka redelivery would be mistaken for "sold out".
     */
    public HotelHoldResponse hold(HotelHoldRequest body) {
        return call("hold", () -> http.post().uri("/internal/holds")
                        .headers(h -> h.setBearerAuth(tokens.token()))
                        .body(body).retrieve().body(HotelHoldResponse.class),
                "SOLD_OUT", "Sorry, those rooms were just taken. Please choose other dates or another room.");
    }

    /** Pushes the hold expiry out to payHoldSeconds when payment starts. 409 means it already expired. */
    public void extendHold(String bookingRef) {
        call("extend", () -> http.post().uri("/internal/holds/{ref}/extend", bookingRef)
                        .headers(h -> h.setBearerAuth(tokens.token()))
                        .body(Map.of("ttlSeconds", payHoldSeconds)).retrieve().toBodilessEntity(),
                "HOLD_EXPIRED", "Your hold has expired. Please search again.");
    }

    /** Turns the hold into a permanent booking after payment succeeded. Idempotent in hotel-service. */
    public void confirm(String bookingRef) {
        call("confirm", () -> http.post().uri("/internal/holds/{ref}/confirm", bookingRef)
                        .headers(h -> h.setBearerAuth(tokens.token()))
                        .retrieve().toBodilessEntity(),
                "HOLD_CONFIRM_FAILED", "Could not confirm the rooms.");
    }

    /**
     * Gives the rooms back. Idempotent, and deliberately NEVER throws: it runs on cleanup paths (failed insert,
     * cancel, expiry). Returns true when hotel-service confirmed the release, false when it could not be reached;
     * in that case the booking keeps stock_release_pending = 1 and BookingJobs.retryStockRelease tries again.
     */
    public boolean release(String bookingRef) {
        try {
            http.post().uri("/internal/holds/{ref}/release", bookingRef)
                    .headers(h -> h.setBearerAuth(tokens.token()))
                    .retrieve().toBodilessEntity();
            return true;
        } catch (RuntimeException e) {
            log.warn("Could not release hold {} now; it will be retried: {}", bookingRef, e.getMessage());
            return false;
        }
    }

    // ---------------------------------------------------------------------------------------------

    /**
     * Runs one remote call and translates failures:
     *   409            -> 409 with the given business code (sold out / expired)
     *   other 4xx      -> 502 (our request was wrong: a bug, not the guest's fault)
     *   5xx / timeout  -> 503 "try again"
     */
    private <T> T call(String op, Supplier<T> action, String conflictCode, String conflictMessage) {
        try {
            return action.get();
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            if (s == 409) {
                throw new ApiException(HttpStatus.CONFLICT, conflictCode, conflictMessage);
            }
            // 404/410 on confirm/extend/release = the hold no longer exists. BookingProcessManager relies on
            // seeing GONE here (it then tries to hold the room again or refunds). Do not turn it into 502.
            if (!op.equals("hold") && (s == 404 || s == 410)) {
                throw new ApiException(HttpStatus.GONE, "HOLD_GONE", "The room hold no longer exists.");
            }
            if (op.equals("hold") && s == 404) {
                throw new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND", "That room type does not exist.");
            }
            log.error("hotel-service {} failed: HTTP {} {}", op, s, e.getResponseBodyAsString());
            throw new ApiException(s >= 500 ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY,
                    "HOTEL_SERVICE_ERROR", "Hotel service is not available right now. Please try again.");
        } catch (ResourceAccessException e) {   // connect/read timeout, connection refused
            log.error("hotel-service {} unreachable: {}", op, e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "HOTEL_SERVICE_UNAVAILABLE",
                    "Hotel service is not available right now. Please try again.");
        }
    }
}
