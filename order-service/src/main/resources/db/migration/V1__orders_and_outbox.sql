-- Flyway runs files named V<number>__<name>.sql once each, in order, and records them in
-- flyway_schema_history. Never edit a migration that has run; add a new one instead.

CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE orders (
    id              uuid PRIMARY KEY,
    -- The client sends the same key when it retries, so a retry never creates a 2nd order.
    idempotency_key text        NOT NULL UNIQUE,
    customer_id     text        NOT NULL,
    -- geography (not geometry) means distances are computed on the Earth in metres.
    location        geography(Point, 4326) NOT NULL,
    zone            text        NOT NULL,          -- geohash prefix, the batching unit
    demand          int         NOT NULL CHECK (demand > 0),
    window_start    timestamptz NOT NULL,
    window_end      timestamptz NOT NULL,
    urgent          boolean     NOT NULL DEFAULT false,
    status          text        NOT NULL DEFAULT 'PENDING'
                    CHECK (status IN ('PENDING', 'ASSIGNED', 'DELIVERED')),
    driver_id       text,
    assigned_at     timestamptz,
    delivered_at    timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CHECK (window_end > window_start)
);

-- GiST is the index type for spatial data (an R-tree under the hood). It makes
-- "orders within 2 km of this point" use the index instead of scanning every row.
CREATE INDEX orders_location_gix ON orders USING gist (location);
CREATE INDEX orders_status_idx ON orders (status);

-- Transactional outbox: the event is written in the SAME transaction as the order.
-- A background relay publishes unsent rows to Kafka. So either both the order and its
-- event exist, or neither does. There is no window where the DB commit succeeds but the
-- Kafka send is lost (the "dual write" problem).
CREATE TABLE outbox (
    id           bigserial PRIMARY KEY,
    topic        text        NOT NULL,
    msg_key      text        NOT NULL,
    payload      jsonb       NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz
);
-- A partial index: only unpublished rows are indexed, so the relay's query stays fast
-- even after millions of published rows.
CREATE INDEX outbox_unpublished_idx ON outbox (id) WHERE published_at IS NULL;
