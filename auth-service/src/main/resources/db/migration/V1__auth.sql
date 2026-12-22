-- auth_db: who the users are, what they may do, and the refresh tokens that keep them logged in.

create table app_user (
  id             char(36)     not null primary key,         -- UUID, the 'sub' claim of every token
  email          varchar(254) not null,
  password_hash  varchar(100) not null,                     -- bcrypt, never the password
  full_name      varchar(120) not null,
  enabled        boolean      not null default true,
  failed_logins  int          not null default 0,
  locked_until   datetime(6)  null,
  created_at     datetime(6)  not null,
  unique key uq_user_email (email)
);

create table user_role (
  user_id  char(36)    not null,
  role     varchar(30) not null,                            -- GUEST, HOTEL_MANAGER, SUPPORT, ADMIN
  primary key (user_id, role),
  constraint fk_role_user foreign key (user_id) references app_user (id) on delete cascade
);

-- which hotels a HOTEL_MANAGER may manage (becomes the 'hotel_ids' claim)
create table user_hotel (
  user_id   char(36) not null,
  hotel_id  bigint   not null,
  primary key (user_id, hotel_id),
  constraint fk_hotel_user foreign key (user_id) references app_user (id) on delete cascade
);

create table refresh_token (
  id          char(36)     not null primary key,
  user_id     char(36)     not null,
  token_hash  char(64)     not null,                        -- SHA-256 of the token: a leaked table cannot be used to log in
  family_id   char(36)     not null,                        -- all tokens of one login; revoked together on reuse
  expires_at  datetime(6)  not null,
  revoked_at  datetime(6)  null,
  created_at  datetime(6)  not null,
  unique key uq_refresh_hash (token_hash),
  key idx_refresh_family (family_id),
  constraint fk_refresh_user foreign key (user_id) references app_user (id) on delete cascade
);