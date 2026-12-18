-- hotel_db: hotels, room types and the nightly inventory that every booking decision is based on.

create table hotel (
  id           bigint        not null primary key,
  name         varchar(120)  not null,
  city         varchar(60)   not null,
  address      varchar(200)  not null,
  description  varchar(1000) null,
  star_rating  tinyint       not null,
  amenities    varchar(300)  null,                 -- comma separated: 'Wi-Fi, Pool, Parking'
  latitude     decimal(9,6)  not null default 0,
  longitude    decimal(9,6)  not null default 0,
  image_color  varchar(7)    not null default '#3b82f6',
  active       boolean       not null default true,
  key idx_hotel_city (city, active)
);

create table room_type (
  id                bigint       not null primary key,
  hotel_id          bigint       not null,
  name              varchar(80)  not null,
  description       varchar(300) null,
  max_guests        int          not null,
  total_units       int          not null,          -- how many rooms of this type the hotel has
  base_price_cents  int          not null,          -- NZD cents per night, GST included
  constraint fk_room_type_hotel foreign key (hotel_id) references hotel (id)
);

-- One row per room type per night. The primary key (room_type_id, night) is also the lock order for stock updates.
create table room_inventory (
  room_type_id  bigint  not null,
  night         date    not null,
  total_units   int     not null,
  held_units    int     not null default 0,          -- reserved for a guest who has not paid yet
  booked_units  int     not null default 0,          -- paid
  price_cents   int     not null,
  primary key (room_type_id, night),
  -- the last line of defence against overbooking: MySQL itself refuses an inconsistent row (8.0.16+)
  constraint chk_inventory_capacity check (held_units >= 0 and booked_units >= 0
                                           and held_units + booked_units <= total_units),
  constraint fk_inventory_room_type foreign key (room_type_id) references room_type (id)
);

-- One row per booking that took stock. booking_ref is the booking service's reference, which makes 'hold' idempotent.
create table stock_hold (
  booking_ref   varchar(40)  not null primary key,
  room_type_id  bigint       not null,
  check_in      date         not null,
  check_out     date         not null,
  units         int          not null,
  total_cents   bigint       not null,
  status        varchar(12)  not null,               -- HELD, CONFIRMED, RELEASED, EXPIRED, CANCELLED
  expires_at    datetime(6)  not null,
  created_at    datetime(6)  not null,
  updated_at    datetime(6)  not null,
  key idx_hold_expiry (status, expires_at),
  constraint fk_hold_room_type foreign key (room_type_id) references room_type (id)
);