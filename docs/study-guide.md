# Study guide: own every line before the interview

Amazon interviewers spend 15+ minutes on a resume project and push until you say "I don't
know". The goal of this guide is that you never have to. Work through it milestone by
milestone. For each one: read the files in the order listed, run the tests, then close the
files and **re-type the core logic yourself from memory** (the tests tell you when you have it
right). Then answer the questions out loud without notes.

> Rule of thumb: if you can't whiteboard it, delete it from the resume or learn it.

---

## Milestone 1: Order service (week 1)

**Read, in order**
1. `order-service/src/main/resources/db/migration/V1__orders_and_outbox.sql`
2. `OrderController.java` → `OrderService.java` → `OrderRepository.java`
3. `outbox/OutboxRepository.java` → `outbox/OutboxRelay.java`
4. `OrderServiceIntegrationTest.java`

**Concepts to master**: HTTP status codes (201 vs 200 vs 400), idempotency keys,
`INSERT ... ON CONFLICT`, database transactions (ACID), the dual-write problem, transactional
outbox, `FOR UPDATE SKIP LOCKED`, at-least-once delivery, GiST/R-tree spatial indexes,
`geography` vs `geometry`, Flyway migrations, Testcontainers.

**Do it yourself**: re-write `OrderService.create` and `OutboxRelay.publishBatch` from memory.
Then add `GET /orders?status=PENDING&limit=` with a proper index.

**Questions**
- A client times out and retries `POST /orders`. What happens? What if two retries arrive at the same millisecond?
  _ON CONFLICT on the unique key is one atomic statement; the loser gets the existing order back with 200._
- Why not save the order and then call `kafkaTemplate.send()`?
  _If the process dies between the two, the order exists but no event was sent (or vice versa if you send first). The outbox puts both in one transaction._
- The relay sent the message but crashed before marking it published. Now what? _It is sent again; consumers are idempotent._
- How does `ST_DWithin` use the index? What would happen without it? _GiST prunes by bounding boxes; without it, a full table scan computing distance for every row._

## Milestone 2: Simulator and telemetry (week 2)

**Read**: `common/.../kalman/KalmanFilter2D.java` (with the test), `GpsSmoother.java`,
`telemetry-service/.../PingListener.java`, `SmootherRegistry.java`, `LocationStore.java`,
`simulator/.../Simulator.java`, `GpsAccuracyTracker.java`, `bench/.../KalmanBenchmark.java`.

**Concepts**: Kafka topics, partitions, keys, consumer groups, offsets, rebalancing, batch
listeners; Kalman predict/update, covariance, Kalman gain, process vs measurement noise,
RMSE; Redis data types (GEO is a sorted set with geohash scores), pipelining; batched SQL.

**Do it yourself**: derive the 4x4 `F` and `Q` matrices on paper, then re-type `predict` and
`correct`. Run `./gradlew :bench:kalman` and explain why the error curve has a minimum.

**Questions**
- Why partition by driver ID? What if one driver sends 100x more pings? _Ordering + state ownership; a hot partition. Fix: rate-limit at the edge, or sub-key._
- Two telemetry instances, 6 partitions, one crashes. What happens to its drivers? _Rebalance moves its partitions; new filters start and converge in a few seconds._
- What does the Kalman gain mean intuitively? _How much to trust the new reading vs the prediction; high R → small gain._
- Why does a very small `accelSigma` make things worse? _The model insists the driver moves straight; at turns it lags._
- Why reset the filter on a big jump? _A confident filter (small P) would take a long time to follow a real jump; we measured this live._
- Why pipeline Redis writes? _One round trip for N commands instead of N round trips._

## Milestone 3: Route optimizer (week 3)

**Read**: `routing-core/.../vrp/RoutingProblem.java`, `GreedyRouter.java`,
`SolutionEvaluator.java`, `OrToolsRouter.java`, `scenario/ScenarioGenerator.java`,
`common/.../geo/Geohash.java`, `optimizer-service/.../ZoneOptimizer.java`, `BatchLoop.java`,
`bench/.../OptimizerBenchmark.java`.

**Concepts**: TSP and VRP, NP-hardness, why exact methods don't scale, construction heuristics,
local search (2-opt, relocate, exchange), metaheuristics (guided local search), soft vs hard
constraints, dimensions in OR-Tools, geohash encoding, manual offset commits.

**Do it yourself**: implement 2-opt on top of `GreedyRouter` (reverse a segment when it shortens
the route) and benchmark it as a third router. This is a great interview story.

**Questions**
- Time complexity of greedy nearest neighbour? _O(n²) per batch (n steps, each scanning n stops)._
- Why can't you solve routing exactly at scale? _NP-hard: the number of orderings grows like n!; exact solvers blow up past a few dozen stops._
- What happens if the optimizer crashes halfway through a batch? _Offsets weren't committed, so orders are re-read and re-planned. Possible duplicate plans are absorbed by dispatch's primary key._
- Why is the solve time ≈ the time limit? _GLS keeps improving until stopped. We trade time for quality; the benchmark can sweep limits._
- Why geohash zones? Weakness? _Cheap proximity grouping; border effects._

## Milestone 4: Dispatch, re-routing and the map (week 4)

**Read**: `routing-core/.../assign/AssignmentSolver.java` (+ test), `V1__dispatch.sql`,
`DispatchService.java`, `DispatchRepository.java`, `DispatchListeners.java`,
`AssignmentScheduler.java`, `live/LiveMapSocket.java`, `static/index.html`,
`DispatchIdempotencyIntegrationTest.java`.

**Concepts**: integer linear programming, binary variables, constraints, objective, big-M and
slack variables, LP relaxation, total unimodularity, Hungarian algorithm; optimistic guards
(`UPDATE ... WHERE status=...`), row locks, WebSockets, broadcast vs work-queue consumers.

**Do it yourself**: write the ILP on paper (variables, objective, constraints). Then add a
"max routes per driver per shift" rule as a new constraint.

**Questions**
- How do you guarantee an order is never assigned to two drivers? _route_orders.order_id is a primary key; plus guarded status updates. The DB enforces it, not app code._
- Why an ILP instead of greedy "closest driver"? _Greedy can grab the driver another route needed more; ILP optimizes all pairs together and takes side constraints._
- Why do the `u` slack variables exist? _Feasibility when routes > drivers._
- Why is the driver-locations listener a different consumer group per instance? _Every instance needs every position (broadcast); other topics are work queues._

## Weeks 5 and 6: AWS, load, chaos

Follow [aws-deploy.md](aws-deploy.md) and [measuring.md](measuring.md). For every number you
put on the resume, know: the command, the machine, the config, and one thing you changed
because of what you measured.

**Questions**
- How would this design change for 1 million orders a day across 50 cities?
  _Shard by city (topic partitions keyed by city+zone, dispatch per region), managed Kafka (MSK) with replication factor 3, RDS with read replicas or per-city DBs, ElastiCache Redis cluster, autoscaling optimizer workers on queue lag, and S3 for history. Back-of-envelope: 1M/day ≈ 12 orders/s average, maybe 100/s at peak; pings dominate: 50k drivers at 1 Hz = 50k msgs/s → ~50+ partitions._
- What did you measure that surprised you, and what did you change because of it?
  _Use your own answer from your runs (examples: the Kalman reset, the topic partition race, the pool size or partition count you tuned)._
- Why Kafka over SQS? Why not microservices calling each other over HTTP?

## Leadership Principles hooks

- **Customer Obsession**: optimizing on-time rate, not only distance (soft windows with a penalty).
- **Dive Deep**: the Kalman reset bug found by comparing against ground truth.
- **Frugality**: one EC2 box, OSRM instead of paid map APIs, billing alarm on day 1.
- **Bias for Action / Deliver Results**: weeks 1-4 already form a complete system.
- **Insist on the Highest Standards**: every number reproducible, chaos tests in the repo.
