package com.hotel.booking.jobs;

import com.hotel.booking.repository.BookingRepository;
import com.hotel.booking.service.BookingService;
import com.hotel.booking.service.BookingStateService;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Background work. Both jobs are safe on several instances at once: every step is a conditional UPDATE, so
 * if two instances pick the same booking only one of them changes it (the other gets "false" and does nothing).
 */
@Component
public class BookingJobs {

    private static final Logger log = LoggerFactory.getLogger(BookingJobs.class);

    private final BookingRepository repo;
    private final BookingStateService states;
    private final BookingService bookings;

    public BookingJobs(BookingRepository repo, BookingStateService states, BookingService bookings) {
        this.repo = repo;
        this.states = states;
        this.bookings = bookings;
    }

    /**
     * Holds that nobody paid in time become EXPIRED and give their rooms back (FR-B5).
     * states.expire() moves HELD / PAYMENT_FAILED -> EXPIRED atomically and returns true only for the instance
     * that did it, so the rooms are released exactly once. It also writes the BOOKING_EXPIRED outbox event and
     * marks the stock as "release pending" in the same transaction.
     */
    @Scheduled(fixedDelayString = "${booking.expiry-sweep-ms:20000}")
    public void expireHolds() {
        try {
            for (String ref : repo.dueForExpiry(Instant.now())) {
                if (states.expire(ref)) {
                    log.info("booking {} expired", ref);
                    bookings.releaseStock(ref);   // remote call, outside the DB transaction
                }
            }
        } catch (RuntimeException e) {
            log.warn("expiry sweep failed, will retry: {}", e.getMessage());
        }
    }

    /**
     * Stock that could not be returned earlier (hotel service was down) is returned now. The 10 second margin
     * gives the normal release, which runs right after the status change, time to finish first.
     */
    @Scheduled(fixedDelayString = "${booking.release-retry-ms:30000}")
    public void retryStockRelease() {
        try {
            for (String ref : repo.stockReleasePending(Instant.now().minusSeconds(10))) {
                bookings.releaseStock(ref);
            }
        } catch (RuntimeException e) {
            log.warn("stock release retry failed: {}", e.getMessage());
        }
    }
}
