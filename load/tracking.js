// k6: live-tracking read latency, Redis vs PostgreSQL, same query, same load.
// Start the simulator first so there are drivers to read:
//   ./gradlew :simulator:run --args="--drivers 500 --no-orders"
//   k6 run load/tracking.js
// Compare the two tagged results in the summary:
//   http_req_duration{source:redis}   vs   http_req_duration{source:db}
import http from 'k6/http';
import { check } from 'k6';

const BASE = __ENV.BASE || 'http://localhost:8082';
const DRIVERS = Number(__ENV.DRIVERS || 500);
const RATE = Number(__ENV.RATE || 500);

function scenario(source) {
  return {
    executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s', duration: '2m',
    preAllocatedVUs: 50, maxVUs: 300, exec: 'read', env: { SOURCE: source },
    startTime: source === 'db' ? '2m10s' : '0s',   // run one after the other, not at the same time
  };
}

export const options = {
  scenarios: { redis: scenario('redis'), db: scenario('db') },
  thresholds: {
    'http_req_duration{source:redis}': ['p(99)<1000'],
    'http_req_duration{source:db}': ['p(99)<1000'],
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

export function read() {
  const source = __ENV.SOURCE;
  const id = `drv-${String(Math.floor(Math.random() * DRIVERS)).padStart(4, '0')}`;
  const near = Math.random() < 0.5;
  const url = near
    ? `${BASE}/drivers/near?lat=12.9352&lon=77.6245&radiusM=3000&limit=20&source=${source}`
    : `${BASE}/drivers/${id}/location?source=${source}`;
  const res = http.get(url, { tags: { source } });
  check(res, { ok: (r) => r.status === 200 || r.status === 404 });
}
