-- booking_db: the bookings, their history, and the two tables behind reliable messaging (outbox and inbox).

create table booking (
  booking_ref       varchar(40)   not null primary key,        -- BK-XXXXXXXX, also the key of the hold at the hotel service
  user_id           varchar(40)   not null,                     -- 'sub' of the guest's token
  idem_key          varchar(64)   null,                         -- Idempotency-Key of the create request
  hotel_id          bigint        not null,
  hotel_name        varchar(120)  not null,                     -- copied at booking time: the booking never changes if the hotel does
  room_type_id      bigint        not null,
  room_type_name    varchar(80)   not null,
  check_in          date          not null,
  check_out         date          not null,
  units             int           not null,
  guests            int           not null,
  total_cents       bigint        not null,                     -- GST included, fixed when the hold was created
  gst_cents         bigint        not null,
  currency          char(3)       not null default 'NZD',
  status            varchar(20)   not null,                     -- HELD, PAYMENT_PENDING, PAYMENT_FAILED, CONFIRMED, EXPIRED, CANCELLED, REFUND_PENDING, REFUNDED
  contact_name      varchar(120)  not null,
  contact_email     varchar(254)  not null,
  contact_phone     varchar(40)   null,
  hold_expires_at   datetime(6)   null,
  payment_attempts  int           not null default 0,
  payment_id        varchar(40)   null,
  hold_ref          varchar(60)   not null,                     -- reference of the stock hold (differs after a late re-hold)
  stock_released    boolean       not null default false,
  refund_cents      bigint        not null default 0,
  refund_status     varchar(12)   not null default 'NONE',      -- NONE, REQUESTED, REFUNDED
  created_at        datetime(6)   not null,
  updated_at        datetime(6)   not null,
  unique key uq_booking_idem (user_id, idem_key),               -- a double click cannot create two bookings
  key idx_booking_user (user_id, created_at),
  key idx_booking_expiry (status, hold_expires_at),
  key idx_booking_release (status, stock_released, updated_at)
);

create table booking_history (
  id           bigint       not null auto_increment primary key,
  booking_ref  varchar(40)  not null,
  status       varchar(20)  not null,
  reason       varchar(200) null,
  created_at   datetime(6)  not null,
  key idx_history_booking (booking_ref, id)
);

-- Transactional outbox: written in the same transaction as the state change, published to Kafka afterwards.
create table outbox_event (
  id            bigint       not null auto_increment primary key,
  event_id      char(36)     not null,
  topic         varchar(80)  not null,
  event_key     varchar(80)  not null,
  type          varchar(60)  not null,
  payload       longtext     not null,
  created_at    datetime(6)  not null,
  published_at  datetime(6)  null,
  unique key uq_outbox_event (event_id),
  key idx_outbox_pending (published_at, id)
);

-- Inbox: remembers handled events so a redelivered event is skipped.
create table processed_event (
  event_id      char(36)     not null,
  consumer      varchar(60)  not null,
  processed_at  datetime(6)  not null,
  primary key (event_id, consumer)
);