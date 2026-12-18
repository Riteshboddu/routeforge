# Measuring: where every number comes from

Never write a number on the resume that you did not produce with one of these commands.
For each run, record in [results.md](results.md): date, command, machine (laptop model or EC2
type), config changes, and the output. Keep raw CSVs from `bench/results/`.

## 1. Route distance saved and on-time rate (optimizer vs greedy)

```bash
./gradlew :bench:optimizer                                   # 50 scenarios x 100 stops, 1 s limit
./gradlew :bench:optimizer -Pargs="--time-limit-ms 2000"     # does more time help?
./gradlew :bench:optimizer -Pargs="--osrm http://localhost:5000"   # real roads (needs OSRM)
```
Quote: mean distance saved %, on-time % for both routers, the time limit, stops per scenario,
and whether distances were straight-line or OSRM.

## 2. Optimizer solve time

From the same benchmark (p50/p95), and in the running system:
`curl -s localhost:8083/actuator/prometheus | grep optimizer_solve_seconds`.
Remember: with Guided Local Search, solve time ≈ the limit. A stronger claim is quality at a
budget, or try `-Pargs="--gls false"` to see how fast a first good answer arrives.

## 3. GPS error (Kalman filter)

```bash
./gradlew :bench:kalman                                      # offline, seeded city-like trips
./gradlew :simulator:run --args="--drivers 50 --gps-noise-m 8 --duration-min 5"   # live pipeline
```
The simulator prints `raw RMSE` vs `Kalman RMSE` every 30 s using ground truth. Use
`--speedup 1` (the default); faster simulated driving breaks the motion model and the
numbers mean nothing.

## 4. Telemetry throughput

```bash
./scripts/measure-throughput.sh 1000 120
./scripts/measure-throughput.sh 3000 120
./scripts/measure-throughput.sh 6000 120
```
The sustainable rate is the highest pings/s where consumer lag stays flat. Note that the
simulator itself uses CPU; on a laptop, run it with fewer services or on a second machine.

## 5. Order-to-assignment latency

Run the simulator for 10+ minutes, then `./scripts/stats.sh 10`. Both the SQL percentiles
(`assign_latency_p50_ms`, `p99`) and the dispatch Micrometer timer are shown. Latency is
dominated by `BATCH_WINDOW_MS` (default 15 s) by design; say so when quoting it.

## 6. Tracking read latency, Redis vs PostgreSQL

```bash
./gradlew :simulator:run --args="--drivers 500 --no-orders" &
k6 run load/tracking.js
```
Compare `http_req_duration{source:redis}` with `{source:db}` p99 in the k6 summary.

## 7. Order API load

```bash
k6 run -e RATE=200 load/orders.js
```
Increase RATE until errors appear or p99 jumps; that is the first bottleneck. Find out why
(DB pool? CPU? outbox relay?) with `/actuator/prometheus`, fix one thing, re-run, and keep both
results. That before/after pair is the best interview story you will have.

## 8. Fault tolerance

```bash
./scripts/chaos-test.sh optimizer-service
./scripts/chaos-test.sh dispatch-service
./scripts/chaos-test.sh order-service
```
Prints `lost`, `duplicates` and `recovery_s`. Run each a few times and report the worst.

## 9. Cost

Set the AWS billing alarm first (see aws-deploy.md). At the end, read the actual bill in the
AWS Billing console and quote that, not an estimate.
