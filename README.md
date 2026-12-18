# RouteForge

**Real-time delivery dispatch and route optimization.** Customers place orders, drivers stream
noisy GPS, and RouteForge batches orders by city zone, solves a vehicle routing problem with
time windows, assigns routes to drivers with an integer program, and re-routes when a driver
drops out. A live map shows it all happening on Bengaluru streets.

Java 21 · Spring Boot 3 · Apache Kafka · PostgreSQL + PostGIS · Redis GEO · Google OR-Tools · Docker · GitHub Actions

<!-- After pushing to GitHub, add the CI badge:
![CI](https://github.com/<you>/routeforge/actions/workflows/ci.yml/badge.svg) -->

## Architecture

```mermaid
flowchart LR
    SIM[Simulator<br/>customers + drivers] -- POST /orders --> ORD[order-service<br/>:8081]
    SIM -- driver.pings --> K[(Kafka)]
    ORD -- outbox: orders.created --> K
    K -- driver.pings --> TEL[telemetry-service<br/>:8082<br/>Kalman filter]
    TEL -- driver.locations --> K
    TEL --> R[(Redis GEO)]
    K -- orders.created / orders.replan --> OPT[optimizer-service<br/>:8083<br/>OR-Tools VRP]
    OPT -- routes.planned --> K
    K -- routes.planned, driver.locations, delivery.events --> DIS[dispatch-service<br/>:8084<br/>assignment ILP]
    DIS -- outbox: assignments, orders.replan --> K
    DIS -- WebSocket --> MAP[Live map]
    ORD --> PG[(PostgreSQL + PostGIS)]
    TEL --> PG
    DIS --> PG
    OPT -. road distances .-> OSRM[OSRM<br/>OpenStreetMap]
```

Services only talk through Kafka, so any one of them can crash, restart or scale out
without the others noticing. Each service owns its own database.

| Service | What it does | Key ideas to explain in an interview |
|---|---|---|
| `order-service` | REST API for orders, spatial search, stats | Idempotency keys, transactional outbox, PostGIS GiST index |
| `telemetry-service` | Ingests GPS pings, smooths them, serves live locations | Kafka partitioning by driver, Kalman filter, Redis GEO, batched writes |
| `optimizer-service` | Batches orders per geohash zone, solves CVRPTW | NP-hardness, OR-Tools local search with a time limit, commit-after-publish |
| `dispatch-service` | Assigns routes to drivers, handles breakdowns, live map | Integer linear program, DB-enforced idempotency, WebSocket throttling |
| `simulator` | Fake city: orders, drivers, noisy GPS, breakdowns | Ground truth for measuring GPS error end to end |
| `bench` | Reproducible benchmarks | Seeded scenarios, same evaluator for both routers |

Shared libraries: `common` (events, geo maths, Kalman filter), `routing-core` (routers and
the assignment ILP, no Spring), `outbox` (transactional outbox relay).

## Quick start (local, free)

You need Docker Desktop and Java 21.

```bash
docker compose up -d --build           # Postgres, Redis, Kafka, the 4 services (first build takes a few minutes)
./gradlew :simulator:run --args="--drivers 40 --orders-per-min 30"
```

Open **http://localhost:8084** for the live map. Dashed lines are planned routes waiting for a
driver, solid lines are assigned. Click a blue (busy) driver to simulate a breakdown and watch
the remaining orders get re-planned and re-assigned.

Useful extras:

```bash
./scripts/stats.sh                                    # on-time rate, latency percentiles, solve times
docker compose --profile monitoring up -d             # Prometheus :9090, Grafana :3000
./gradlew :simulator:run --args="--drivers 40 --orders-per-min 60 --speedup 10 --breakdown-every-min 2"
```

Run the tests: `./gradlew build` (integration tests start real Postgres and Kafka with
Testcontainers; they are skipped if Docker is not running).

## Results

Every number below must come from a script in this repo. See [docs/measuring.md](docs/measuring.md)
for the exact command behind each one, and record runs in [docs/results.md](docs/results.md).

| Metric | How it is measured | Result |
|---|---|---|
| Route distance saved vs greedy | `./gradlew :bench:optimizer` (50 seeded scenarios, 100 stops) | _run it_ |
| On-time delivery rate | same benchmark, both routers | _run it_ |
| Optimizer solve time (p95, 100 stops) | same benchmark | _run it_ |
| GPS error reduction (RMSE) | `./gradlew :bench:kalman` and the simulator's live report | _run it_ |
| Telemetry throughput | `./scripts/measure-throughput.sh` | _run it_ |
| Order-to-assignment latency (p50/p99) | `./scripts/stats.sh` after a simulator run | _run it_ |
| Tracking read latency, Redis vs Postgres | `k6 run load/tracking.js` | _run it_ |
| Orders lost when a service is killed | `./scripts/chaos-test.sh optimizer-service` | _run it_ |

## Documentation

- [Design doc](docs/design-doc.md): requirements, APIs, data model, failure handling, scaling
- [Decision log](docs/decision-log.md): every major choice and why
- [Study guide](docs/study-guide.md): read the code in this order, then practise these interview questions
- [Measuring](docs/measuring.md): how to produce every number honestly
- [AWS deployment](docs/aws-deploy.md): one small EC2 instance, billing alarm first
- [Pushing to GitHub](docs/github-setup.md)

## Project layout

```
common/            events, geohash, haversine, Kalman filter (+ tests)
routing-core/      greedy router, OR-Tools router, assignment ILP, scenario generator (+ tests)
outbox/            transactional outbox relay
order-service/     REST + PostGIS + outbox (+ Testcontainers tests)
telemetry-service/ Kafka -> Kalman -> Redis/Postgres
optimizer-service/ zone batching loop around routing-core
dispatch-service/  assignment, re-routing, WebSocket, static/index.html map
simulator/         fleet + customer simulator
bench/             optimizer and Kalman benchmarks
load/              k6 load tests
scripts/           chaos test, throughput test, stats, OSRM setup
infra/             Postgres init, Kafka topics, Prometheus, Grafana
```
