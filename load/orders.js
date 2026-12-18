// k6 load test for the order API.   https://k6.io/docs/get-started/installation/
//   k6 run load/orders.js
//   k6 run -e RATE=300 load/orders.js      (orders per second at the peak)
// k6 prints p(90), p(95) and p(99) of http_req_duration at the end: those are the numbers
// to record, together with RATE and the machine you ran on.
import http from 'k6/http';
import { check } from 'k6';
import { uuidv4 } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

const BASE = __ENV.BASE || 'http://localhost:8081';
const RATE = Number(__ENV.RATE || 100);

export const options = {
  scenarios: {
    ramp: {
      executor: 'ramping-arrival-rate',   // fixed request RATE, independent of response time
      startRate: 10, timeUnit: '1s', preAllocatedVUs: 50, maxVUs: 500,
      stages: [
        { target: RATE, duration: '1m' },
        { target: RATE, duration: '2m' },
        { target: 0, duration: '20s' },
      ],
    },
  },
  thresholds: { http_req_failed: ['rate<0.01'] },
  summaryTrendStats: ['avg', 'p(50)', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

const HUBS = [[12.9352, 77.6245], [12.9784, 77.6408], [12.9698, 77.75], [12.925, 77.5938]];

export default function () {
  const [lat, lon] = HUBS[Math.floor(Math.random() * HUBS.length)];
  const now = Date.now();
  const body = JSON.stringify({
    customerId: `load-${__VU}`,
    lat: lat + (Math.random() - 0.5) * 0.06,
    lon: lon + (Math.random() - 0.5) * 0.06,
    demand: 1 + Math.floor(Math.random() * 3),
    windowStart: new Date(now + 10 * 60e3).toISOString(),
    windowEnd: new Date(now + 90 * 60e3).toISOString(),
    urgent: false,
  });
  const res = http.post(`${BASE}/orders`, body, {
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': uuidv4() },
  });
  check(res, { created: (r) => r.status === 201 });
}
