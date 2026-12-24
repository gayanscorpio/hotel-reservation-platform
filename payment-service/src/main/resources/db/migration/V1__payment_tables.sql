-- =============================================================================
-- payment-service schema (database payment_db). Money is stored as whole cents (BIGINT), never as decimals.
-- All timestamps are UTC.
-- =============================================================================

-- One row per payment attempt. A booking can have several (attempt 1 declined, attempt 2 succeeded).
CREATE TABLE payment (
  id              VARCHAR(40)  NOT NULL,                 -- our payment id, e.g. pay_k3x9...
  booking_ref     VARCHAR(40)  NOT NULL,                 -- the booking this pays for (BK-XXXXXXXX)
  user_id         VARCHAR(64)  NOT NULL,                 -- the guest who owns it (from the JWT subject)
  amount_cents    BIGINT       NOT NULL,                 -- 12345 = NZD 123.45
  currency        CHAR(3)      NOT NULL,                 -- NZD
  attempt         INT          NOT NULL,                 -- 1, 2, 3 ... per booking
  idempotency_key VARCHAR(80)  NOT NULL,                 -- "<bookingRef>-<attempt>": a repeated request gets the SAME payment
  status          VARCHAR(20)  NOT NULL,                 -- CREATED, PROCESSING, UNKNOWN, SUCCEEDED, FAILED
  failure_code    VARCHAR(40)  NULL,                     -- CARD_DECLINED, INSUFFICIENT_FUNDS, EXPIRED_CARD, PROVIDER_ERROR
  provider_ref    VARCHAR(80)  NULL,                     -- the provider's own id for the charge (needed to refund it)
  created_at      DATETIME(3)  NOT NULL,
  updated_at      DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_payment_idem (idempotency_key),               -- the database itself stops double creation
  UNIQUE KEY uq_payment_booking_attempt (booking_ref, attempt),
  KEY ix_payment_booking (booking_ref),
  KEY ix_payment_status_updated (status, updated_at),         -- the reconciliation job looks up stuck payments
  CONSTRAINT ck_payment_amount CHECK (amount_cents > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- At most ONE refund per payment (full or partial). The UNIQUE key makes a repeated "refund requested" harmless.
CREATE TABLE refund (
  id            VARCHAR(40)  NOT NULL,                   -- e.g. ref_m8q2...
  payment_id    VARCHAR(40)  NOT NULL,
  booking_ref   VARCHAR(40)  NOT NULL,
  amount_cents  BIGINT       NOT NULL,
  reason        VARCHAR(120) NULL,                       -- why (e.g. CANCELLED_FREE, ROOM_NO_LONGER_AVAILABLE)
  status        VARCHAR(20)  NOT NULL,                   -- REQUESTED, PROCESSING, SUCCEEDED, FAILED
  failure_code  VARCHAR(40)  NULL,
  provider_ref  VARCHAR(80)  NULL,
  created_at    DATETIME(3)  NOT NULL,
  updated_at    DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_refund_payment (payment_id),
  KEY ix_refund_status_updated (status, updated_at),
  CONSTRAINT fk_refund_payment FOREIGN KEY (payment_id) REFERENCES payment (id),
  CONSTRAINT ck_refund_amount CHECK (amount_cents > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- NOTE: the "outbox" table that platform-common's OutboxRepository writes to must ALSO exist in payment_db.
-- Copy the outbox migration from booking-service as V2__outbox.sql (see payment-service/README.md, step 2).
