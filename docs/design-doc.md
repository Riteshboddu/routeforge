# RouteForge design doc

_Status: v1. Owner: (your name). Keep this updated as the system changes; interviewers love
"here is the design doc I wrote before building it"._

## 1. Problem

A city delivery operation receives a steady stream of orders, each with a delivery address,
a size, and a time window the customer chose. A fleet of two-wheeler drivers is spread across
the city. We must decide, continuously:

1. Which orders travel together on one route, and in what order (routing).
2. Which driver takes which route (assignment).
3. What to do when reality changes: a driver breaks down, or an urgent order arrives (re-routing).

We want short total distance (cost), deliveries inside their windows (customer experience),
and fast decisions (an order should get a driver within one batch window).

## 2. Requirements

**Functional**
- Create and fetch orders; find orders near a point.
- Ingest driver GPS pings and serve live driver locations and "drivers near a point".
- Batch orders by zone, compute capacity- and time-window-feasible routes.
- Assign routes to available drivers; re-plan orders when a driver becomes unavailable.
- Show drivers and routes live on a map.

**Non-functional**
- No order is ever lost or assigned to two drivers, even if any service crashes mid-way.
- Each service scales horizontally; adding instances adds capacity.
- Every performance claim is reproducible from scripts in the repo.
- Runs on a laptop with Docker; deployable to one small cloud VM.

**Non-goals (v1)**: payments, customer/driver apps, authentication, multi-region, pickups
from multiple warehouses per route, traffic-aware travel times.

## 3. Architecture

Four Spring Boot services communicate only through Kafka topics (see README diagram).

| Topic | Key | Producer | Consumers |
|---|---|---|---|
| `orders.created` | zone (geohash-5) | order-service (outbox) | optimizer |
| `orders.replan` | zone | dispatch (outbox), optimizer (dropped stops) | optimizer |
| `driver.pings` | driverId | simulator / driver app | telemetry |
| `driver.locations` | driverId | telemetry | dispatch (broadcast), simulator |
| `routes.planned` | zone | optimizer | dispatch |
| `assignments` | driverId | dispatch (outbox) | order-service, simulator |
| `delivery.events` | driverId | simulator / driver app, dispatch API | order-service, dispatch |

**Why keys matter**: Kafka orders messages only within a partition. Keying pings by driver
keeps each driver's pings in order (the Kalman filter needs that) and pins each driver to one
telemetry consumer (so its filter state can live in memory). Keying orders by zone sends a
zone's orders to one optimizer instance, so they can be batched together.

## 4. Data model

**orders DB** (order-service): `orders(id, idempotency_key UNIQUE, location geography, zone,
demand, window_start, window_end, status, driver_id, assigned_at, delivered_at, created_at)`
with a GiST index on `location`; `outbox(id, topic, msg_key, payload, published_at)`.

**telemetry DB**: `driver_last_position(driver_id PK, location, speed_mps, updated_at)`.
Redis holds the hot copy: GEO set `drivers:live` and hash `driver:{id}`.

**dispatch DB**: `drivers(driver_id, capacity, shift_end, status, current_route)`,
`routes(route_id, zone, depot, load, duration_s, stops jsonb, status, driver_id)`,
`route_orders(order_id PRIMARY KEY, route_id, delivered_at)`, `outbox`.

## 5. APIs

```
POST /orders            Idempotency-Key header; 201 created, 200 replay of same key, 400 invalid
GET  /orders/{id}
GET  /orders/near?lat&lon&radiusM&status&limit
GET  /orders/stats?minutes
GET  /drivers/{id}/location?source=redis|db         (telemetry)
GET  /drivers/near?lat&lon&radiusM&limit&source=     (telemetry)
POST /drivers           {driverId, capacity, shiftHours}  (dispatch)
POST /drivers/{id}/unavailable                         (dispatch: simulate breakdown)
GET  /routes/active                                    (dispatch)
WS   /ws/live                                          (dispatch: map updates, 1 msg/s)
```

## 6. Key flows

**Order to driver**
1. `POST /orders` inserts the order and an outbox row in one transaction.
2. The outbox relay publishes `orders.created` (at least once).
3. The optimizer buffers orders per zone for `BATCH_WINDOW_MS` (or less if urgent), solves each
   zone with OR-Tools (1 s limit, greedy fallback), publishes `routes.planned`, waits for Kafka
   acks, and only then commits its consumer offsets.
4. Dispatch stores each route and claims its orders in `route_orders` (PK on order_id).
5. Every 2 s dispatch solves the assignment ILP over pending routes and available drivers,
   flips route and driver status with guarded UPDATEs, and writes `assignments` to its outbox.
6. Order-service marks orders ASSIGNED; the driver app (simulator) starts driving.

**Breakdown**: `DRIVER_UNAVAILABLE` → dispatch marks the driver OFFLINE, cancels the route,
deletes undelivered `route_orders` rows, and emits those orders to `orders.replan` as urgent.
The optimizer plans them immediately; dispatch assigns them to someone else.

## 7. Failure handling

| Failure | What happens | Why nothing is lost or duplicated |
|---|---|---|
| order-service crashes after DB commit | Outbox row is still there; relay publishes on restart | Order and event are one transaction |
| Relay crashes after Kafka send, before marking sent | Event sent twice | Consumers are idempotent |
| Optimizer crashes mid-batch | Offsets not committed; orders redelivered and re-planned | Commit happens only after plans are acknowledged |
| Optimizer publishes a plan twice / re-solves differently | Dispatch claims each order once | `route_orders.order_id` PRIMARY KEY |
| Two dispatch instances assign at once | `FOR UPDATE SKIP LOCKED` + `UPDATE ... WHERE status='AVAILABLE'` | Only one can win each driver and route |
| Telemetry instance dies | Partitions move to another instance; filters restart | Filter converges in seconds; positions keep flowing |
| OSRM down | Haversine × 1.35 fallback | Worse routes, not no routes |
| OR-Tools finds nothing in time | Greedy fallback, counted in a metric | Always some plan |

Measured with `scripts/chaos-test.sh` (see results.md).

## 8. Scaling

- Telemetry scales with partitions of `driver.pings` (one consumer thread per partition).
- Optimizer scales with zones: more instances split zone partitions. Solve time is bounded by
  the per-solve time limit and `MAX_STOPS` (big zones are split).
- Dispatch: the ILP grows with routes × drivers in one round; at city scale, shard dispatch by
  region (e.g. geohash-4) so each instance solves a smaller problem.
- Reads of live locations hit Redis; Postgres is the durable copy.

## 9. Alternatives considered

See [decision-log.md](decision-log.md).

## 10. Future work (good next steps to build yourself)

- **Delay detection**: compare each driver's progress with the planned ETAs and trigger
  re-optimization when a driver falls more than N minutes behind.
- Insert urgent orders into existing routes instead of creating new ones.
- Traffic-aware travel times (time-dependent matrix).
- Dead-letter topic for messages that fail parsing repeatedly.
- Authentication on the APIs; TLS between services.
