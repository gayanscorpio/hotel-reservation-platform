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