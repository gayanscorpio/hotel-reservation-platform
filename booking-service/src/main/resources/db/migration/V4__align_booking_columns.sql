-- Make the booking table match BookingRepository (the code and V1 were written with different names).
alter table booking
  rename column booking_ref       to reference,
  rename column idem_key          to idempotency_key,
  rename column units             to rooms,
  rename column contact_name      to guest_name,
  rename column contact_email     to guest_email,
  rename column payment_attempts  to payment_attempt,
  rename column hold_ref          to hold_id,
  add column id                 bigint      not null auto_increment unique first,
  add column city               varchar(60) null after hotel_name,
  add column nights             int         not null default 0 after check_out,
  add column failure_code       varchar(40) null,
  add column free_cancel_until  datetime(6) null;

alter table booking_history rename column reason to note;