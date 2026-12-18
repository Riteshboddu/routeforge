CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE drivers (
    driver_id     text PRIMARY KEY,
    capacity      int         NOT NULL CHECK (capacity > 0),
    shift_end     timestamptz NOT NULL,
    status        text        NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE', 'BUSY', 'OFFLINE')),
    current_route uuid,
    updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE routes (
    route_id    uuid PRIMARY KEY,
    plan_id     uuid        NOT NULL,
    zone        text        NOT NULL,
    depot       geography(Point, 4326) NOT NULL,
    load        int         NOT NULL,
    duration_s  bigint      NOT NULL,
    distance_m  double precision NOT NULL,
    stops       jsonb       NOT NULL,   -- ordered list of RoutePlan.Stop
    status      text        NOT NULL DEFAULT 'PENDING'
                CHECK (status IN ('PENDING', 'ASSIGNED', 'COMPLETED', 'CANCELLED')),
    driver_id   text REFERENCES drivers (driver_id),
    created_at  timestamptz NOT NULL DEFAULT now(),
    assigned_at timestamptz
);
CREATE INDEX routes_pending_idx ON routes (created_at) WHERE status = 'PENDING';

-- THE double-assignment guard. order_id is the PRIMARY KEY, so the database itself refuses
-- to put one order on two live routes, no matter how many duplicate or replayed plans arrive
-- or how many dispatch instances run. Application checks can race; a unique index cannot.
CREATE TABLE route_orders (
    order_id     uuid PRIMARY KEY,
    route_id     uuid NOT NULL REFERENCES routes (route_id),
    delivered_at timestamptz
);
CREATE INDEX route_orders_route_idx ON route_orders (route_id);

CREATE TABLE outbox (
    id           bigserial PRIMARY KEY,
    topic        text        NOT NULL,
    msg_key      text        NOT NULL,
    payload      jsonb       NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz
);
CREATE INDEX outbox_unpublished_idx ON outbox (id) WHERE published_at IS NULL;
