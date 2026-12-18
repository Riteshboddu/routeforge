#!/bin/bash
# Prints the headline numbers from the running system (last N minutes, default 60).
#   ./scripts/stats.sh 30
MIN=${1:-60}
echo "== Orders (from PostgreSQL, order-service) =="
curl -s "localhost:8081/orders/stats?minutes=$MIN" | python3 -m json.tool
echo
echo "== Optimizer solve time (seconds) =="
curl -s localhost:8083/actuator/prometheus | grep -E '^optimizer_solve_seconds\{.*quantile' || echo "(no solves yet)"
echo
echo "== Order-to-assignment latency (seconds, dispatch) =="
curl -s localhost:8084/actuator/prometheus | grep -E '^dispatch_order_to_assignment_seconds\{.*quantile' || echo "(none yet)"
echo
echo "== Telemetry =="
curl -s localhost:8082/actuator/prometheus | grep -E '^telemetry_(pings_total|tracked_drivers)'
