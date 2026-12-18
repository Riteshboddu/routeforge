# Decision log

One line per decision: what, why, and what we gave up. These are interview answers.
Add your own as you change things.

| # | Decision | Why | Trade-off / alternative |
|---|---|---|---|
| 1 | Java 21 + Spring Boot 3 | The language most used in Amazon interviews; Spring Boot is the industry-standard backend framework | More boilerplate than Go or Node |
| 2 | Kafka between services, no direct HTTP calls | Services stay up when others crash; replay and consumer groups come for free | SQS is simpler to run on AWS but has no ordering per key or replay; we wanted to learn partitions and offsets |
| 3 | Partition pings by driverId | Per-driver ordering, and one consumer owns each driver's Kalman state | A very chatty driver makes one partition hotter; acceptable since pings per driver are capped by the app |
| 4 | Partition orders by geohash-5 zone | All orders of a zone meet in one optimizer instance for batching | Busy zones make hot partitions; mitigated by splitting big zones per solve |
| 5 | Transactional outbox instead of "save then send" | Removes the dual-write bug where the DB commit succeeds and the Kafka send is lost | Adds a table and a relay; events arrive ~200 ms later |
| 6 | At-least-once + idempotent consumers, not exactly-once | Exactly-once across Postgres and Kafka needs distributed transactions | Every consumer must be idempotent (guarded UPDATEs, PK on order_id) |
| 7 | Plain SQL (JdbcClient), not JPA | Every query, including PostGIS, is visible and explainable | More hand-written mapping code |
| 8 | PostgreSQL + PostGIS `geography` type | Real relational DB with spatial indexes; metres on the Earth's surface | `geography` math is slower than `geometry`; fine at this scale |
| 9 | Redis GEO for live positions, Postgres as durable copy | In-memory reads for the hottest query; we can measure the difference | Two stores to keep in sync; Redis copy can be rebuilt from pings |
| 10 | Kalman filter, constant-velocity model | Optimal linear estimator for noisy position with smooth motion; uses ECE background | Lags on sharp turns; tuned `accelSigma` with `bench:kalman`; resets on gaps or huge jumps |
| 11 | Kalman state in memory, not Redis | Saving state on every ping would cost more than it saves | After a rebalance a driver's filter restarts and needs a few seconds to converge |
| 12 | OR-Tools for routing with a hard time limit | Production-grade local search; VRP is NP-hard so exact solving does not scale | Solve time ≈ the limit when using Guided Local Search |
| 13 | Soft time windows (penalty per second late) | Hard windows make a whole batch infeasible because of one impossible order | The solver may choose to be late if it saves a lot of distance; tune the penalty |
| 14 | Greedy nearest-neighbour baseline, scored by the same evaluator | Honest comparison; also the fallback if OR-Tools fails | Greedy ignores time windows by design |
| 15 | Geohash zones as the batching unit | Cheap, deterministic, prefix = proximity | Orders near a cell border can't share a route; acceptable for batching |
| 16 | Driver assignment as an ILP (SCIP via OR-Tools) | Business rules (shift, capacity, max pickup) are just more constraints | Hungarian algorithm is faster for the pure assignment problem but can't take side constraints easily |
| 17 | `route_orders.order_id` PRIMARY KEY as the double-assignment guard | The database enforces it under any concurrency or replay | One extra write per order |
| 18 | Optimizer commits Kafka offsets only after plans are acknowledged | A crash mid-batch replays orders instead of losing them | Possible duplicate plans, handled by #17 |
| 19 | Topics created by an init job; broker auto-create disabled | We hit a real bug: consumers that start before a topic exists can get a 1-partition topic and miss messages after it grows | One more container in compose |
| 20 | WebSocket map updates throttled to 1 message/s | Hundreds of pings per second would flood browsers | Map positions are up to 1 s stale |
| 21 | One EC2 instance running Docker Compose on AWS | Lowest cost; whole stack fits in ~4 GB | Not highly available; MSK/RDS/ElastiCache would be the production version |
| 22 | OSRM self-hosted for road distances | Free, real roads, no API keys | Needs a one-time data preparation and a few GB of RAM |
