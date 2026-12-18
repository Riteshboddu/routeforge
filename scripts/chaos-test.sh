#!/bin/bash
# Chaos test: kill a service in the middle of a load run, bring it back, and check that
# no order was lost or assigned twice.
#
#   ./scripts/chaos-test.sh optimizer-service     # or order-service / dispatch-service / telemetry-service
#
# What it reports:
#   recovery_s  seconds from restart until the service is healthy again
#   lost        orders accepted by the API that never made it onto a route
#   duplicates  orders on more than one live route (the DB schema makes this impossible,
#               the script checks anyway)
set -euo pipefail
VICTIM=${1:-optimizer-service}
PSQL="docker compose exec -T postgres psql -U routeforge -tA"

case $VICTIM in
  order-service) PORT=8081 ;; telemetry-service) PORT=8082 ;; optimizer-service) PORT=8083 ;; dispatch-service) PORT=8084 ;;
esac

START_TS=$(date -u +%Y-%m-%dT%H:%M:%SZ)
./gradlew -q :simulator:installDist
echo "Starting load (60 orders/min, 60 drivers) ..."
simulator/build/install/simulator/bin/simulator --drivers 60 --orders-per-min 60 --duration-min 4 > /tmp/sim-chaos.log 2>&1 &
SIM=$!
trap 'kill $SIM 2>/dev/null || true' EXIT
sleep 60

echo "Killing $VICTIM (SIGKILL, no graceful shutdown) ..."
docker compose kill -s SIGKILL "$VICTIM"
sleep 20
echo "Restarting $VICTIM ..."
t0=$(date +%s.%N)
docker compose start "$VICTIM"
until curl -sf "localhost:$PORT/actuator/health" > /dev/null; do sleep 0.5; done
t1=$(date +%s.%N)
RECOVERY=$(python3 -c "print(round($t1 - $t0, 1))")
echo "Healthy again after ${RECOVERY}s"

wait $SIM || true
echo "Load finished; waiting 90 s for the pipeline to drain ..."
sleep 90

# Orders the API accepted during the test (excluding the last 2 minutes, which may still be in a batch).
$PSQL -d orders -c "\copy (SELECT id FROM orders WHERE created_at >= '$START_TS' AND created_at < now() - interval '2 minutes') TO STDOUT" > /tmp/accepted.txt
$PSQL -d dispatch -c "\copy (SELECT order_id FROM route_orders) TO STDOUT" > /tmp/planned.txt
ACCEPTED=$(wc -l < /tmp/accepted.txt)
LOST=$(comm -23 <(sort /tmp/accepted.txt) <(sort /tmp/planned.txt) | wc -l)
DUPS=$($PSQL -d dispatch -c "SELECT count(*) FROM (SELECT ro.order_id FROM route_orders ro JOIN routes r USING (route_id) WHERE r.status IN ('PENDING','ASSIGNED') GROUP BY 1 HAVING count(*) > 1) x")

echo
echo "victim=$VICTIM accepted=$ACCEPTED lost=$LOST duplicates=$DUPS recovery_s=$RECOVERY"
echo "Record this line in docs/results.md. Run each victim a few times."
