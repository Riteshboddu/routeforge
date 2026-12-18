#!/bin/bash
# Creates every topic up front with the right partition count.
# Why: if a consumer starts before a topic exists, the broker may auto-create it with ONE
# partition. When the producer later raises it to 6, consumers that are already running do
# not notice for several minutes and silently miss messages. We hit exactly this bug while
# testing; creating topics first (and disabling auto-create) removes the race.
set -euo pipefail
BOOTSTRAP=${BOOTSTRAP:-kafka:9092}
PARTITIONS=${PARTITIONS:-6}
for t in orders.created orders.replan driver.pings driver.locations routes.planned assignments delivery.events; do
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$t" --partitions "$PARTITIONS" --replication-factor 1
done
/opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --list
