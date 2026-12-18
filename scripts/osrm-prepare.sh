#!/bin/bash
# Downloads OpenStreetMap data for South India and prepares it for OSRM (one-time, ~15-30 min,
# needs ~8 GB of free RAM). After this, start OSRM with:
#   docker compose --profile osrm up -d osrm
#   OSRM_URL=http://osrm:5000 docker compose up -d optimizer-service
# and pass --osrm-url http://localhost:5000 to the simulator for road-following drivers.
#
# Smaller and faster alternative: download a Bengaluru-only extract from https://extract.bbbike.org
# (choose .osm.pbf) and save it as infra/osrm/data/region.osm.pbf, then run this script with SKIP_DOWNLOAD=1.
set -euo pipefail
DATA=infra/osrm/data
mkdir -p "$DATA"
if [ "${SKIP_DOWNLOAD:-0}" != "1" ]; then
  curl -L -o "$DATA/region.osm.pbf" https://download.geofabrik.de/asia/india/southern-zone-latest.osm.pbf
fi
IMG=osrm/osrm-backend:v5.25.0
# extract: turn raw map data into a routable graph using the car profile
docker run --rm -t -v "$PWD/$DATA:/data" $IMG osrm-extract -p /opt/car.lua /data/region.osm.pbf
# partition + customize: precompute the multi-level structure used by the MLD algorithm
docker run --rm -t -v "$PWD/$DATA:/data" $IMG osrm-partition /data/region.osrm
docker run --rm -t -v "$PWD/$DATA:/data" $IMG osrm-customize /data/region.osrm
echo "OSRM data ready in $DATA"
