-- One row per email that must be sent. Created by the Kafka listener, updated by the dispatcher.
CREATE TABLE notification (
    id              BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_ref     VARCHAR(40)   NOT NULL,
    type            VARCHAR(40)   NOT NULL,                 -- BookingConfirmed, BookingExpired ...
    recipient       VARCHAR(255)  NOT NULL,
    subject         VARCHAR(255)  NOT NULL,
    body            MEDIUMTEXT    NOT NULL,                 -- the finished HTML
    status          VARCHAR(12)   NOT NULL,                 -- PENDING | SENDING | SENT | FAILED | UNKNOWN
    attempts        INT           NOT NULL DEFAULT 0,
    last_error      VARCHAR(500)  NULL,
    created_at      DATETIME(6)   NOT NULL,
    next_attempt_at DATETIME(6)   NOT NULL,
    claimed_at      DATETIME(6)   NULL,
    sent_at         DATETIME(6)   NULL,
    -- THE guarantee: the same booking can never get the same email type twice.
    CONSTRAINT uq_notification_once UNIQUE (booking_ref, type),
    -- the dispatcher's query
    INDEX ix_notification_due (status, next_attempt_at)
);