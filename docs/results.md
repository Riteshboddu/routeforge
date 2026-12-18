# Results log

Fill this in as you measure. One row per run. Never edit old rows; add new ones.

| Date | Metric | Command | Machine / config | Result | Notes (what you changed) |
|---|---|---|---|---|---|
| | Route distance saved | `./gradlew :bench:optimizer` | | | |
| | On-time rate | same | | | |
| | Solve time p95 | same | | | |
| | GPS RMSE raw → Kalman | `./gradlew :bench:kalman` | | | |
| | Live GPS RMSE | simulator, `--speedup 1` | | | |
| | Telemetry pings/s (stable lag) | `scripts/measure-throughput.sh` | | | |
| | Order→assignment p50 / p99 | `scripts/stats.sh` | | | |
| | Tracking p99 Redis vs DB | `k6 run load/tracking.js` | | | |
| | Orders lost under chaos | `scripts/chaos-test.sh` | | | |
| | AWS cost for the month | Billing console | | | |
