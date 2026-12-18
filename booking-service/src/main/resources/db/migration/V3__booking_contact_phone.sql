-- 1. CreateBookingRequest has an optional contactPhone.
-- 2. "Release pending" flag: set when a booking is cancelled/expired, cleared once hotel-service confirms the
--    rooms are back. BookingJobs.retryStockRelease retries every booking where it is still 1.
-- 3. Refund bookkeeping for BookingProcessManager / BookingStateService.cancel (skip if V1 already has them).
-- ALTER TABLE booking ADD COLUMN contact_phone VARCHAR(40) NULL;
ALTER TABLE booking ADD COLUMN stock_release_pending TINYINT(1) NOT NULL DEFAULT 0;