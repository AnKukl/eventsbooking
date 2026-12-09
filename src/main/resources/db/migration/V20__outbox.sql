-- Transactional outbox. A message is written in the same transaction as the change it announces (a confirmed
-- booking writes BookingCreated), so both are committed together or not at all. OutboxRelay sends pending rows to
-- Kafka afterwards and stamps published_at. message_id is the id consumers deduplicate by: a row sent twice (crash
-- between send and stamp) carries the same id both times.
CREATE TABLE outbox (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message_id   UUID          NOT NULL,
    topic        VARCHAR(255)  NOT NULL,
    message_key  VARCHAR(255)  NOT NULL,
    payload      TEXT          NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL,
    published_at TIMESTAMPTZ,
    attempts     INT           NOT NULL DEFAULT 0,
    last_error   VARCHAR(1000),
    CONSTRAINT uq_outbox_message_id UNIQUE (message_id)
);

-- the relay reads pending rows in id order; published rows are left out of the index
CREATE INDEX idx_outbox_pending ON outbox (id) WHERE published_at IS NULL;
-- the cleanup removes published rows by age
CREATE INDEX idx_outbox_published_at ON outbox (published_at) WHERE published_at IS NOT NULL;
