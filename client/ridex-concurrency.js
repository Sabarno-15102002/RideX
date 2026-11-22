import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const createSuccess = new Counter('trip_create_success');
const createFailure = new Counter('trip_create_failure');
const assigned = new Counter('trip_assignment_observed');
const pending = new Counter('trip_still_pending');
const createLatency = new Trend('trip_create_latency', true);

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const VUS = Number(__ENV.VUS || 10);
const POLL_SECONDS = Number(__ENV.POLL_SECONDS || 45);
const POLL_INTERVAL = Number(__ENV.POLL_INTERVAL || 2);
const PASSWORD = __ENV.PASSWORD || 'Password@123';

export const options = {
  scenarios: {
    concurrent_rider_trip_requests: {
      executor: 'per-vu-iterations',
      vus: VUS,
      iterations: 1,
      maxDuration: '3m',
    },
  },
  setupTimeout: '3m',
  thresholds: {
    trip_create_failure: ['count==0'],
    http_req_failed: ['rate<0.05'],
    trip_create_latency: ['p(95)<3000'],
  },
};

function parseJson(response) {
  try { return response.json(); } catch (_) { return null; }
}

function uniqueRunId() {
  return `${Date.now().toString(36)}${Math.floor(Math.random()*1e8).toString(36)}`;
}

function phoneFor(index, runId) {
  // Unique-looking 10-digit test phone; use a dedicated test environment.
  const tail = `${Date.now()}${index}${Math.floor(Math.random()*1000)}`.replace(/\D/g, '');
  return `+91${tail.slice(-10)}`;
}

export function setup() {
  if (!Number.isInteger(VUS) || VUS < 2) throw new Error('VUS must be an integer >= 2.');
  if (!Number.isFinite(POLL_SECONDS) || POLL_SECONDS < 5) throw new Error('POLL_SECONDS must be >= 5.');

  const runId = uniqueRunId();
  const riders = [];

  // Create distinct rider identities before the concurrency wave.
  for (let i = 1; i <= VUS; i++) {
    const email = `concurrency.${runId}.rider${i}@ridex.local`;
    const registration = http.post(`${BASE_URL}/api/v1/auth/register`, JSON.stringify({
      name: `RideX Concurrency Rider ${i}`,
      email,
      password: PASSWORD,
      phone: phoneFor(i, runId),
      role: 'RIDER',
    }), { headers: { 'Content-Type': 'application/json' }, tags: { phase: 'rider_setup', endpoint: 'register' } });

    const registrationBody = parseJson(registration);
    if (registration.status < 200 || registration.status >= 300) {
      throw new Error(`Rider ${i} registration failed: HTTP ${registration.status}, body=${registration.body}`);
    }

    const login = http.post(`${BASE_URL}/api/v1/auth/login`, JSON.stringify({
      email,
      password: PASSWORD,
    }), { headers: { 'Content-Type': 'application/json' }, tags: { phase: 'rider_setup', endpoint: 'login' } });

    const loginBody = parseJson(login);
    const token = loginBody && (loginBody.accessToken || loginBody.token);
    if (login.status < 200 || login.status >= 300 || !token) {
      throw new Error(`Rider ${i} login failed: HTTP ${login.status}, body=${login.body}`);
    }
    riders.push({ email, token });
  }

  // Synchronize the VUs so their trip-create calls begin together.
  return { riders, startAt: Date.now() + 5000 };
}

export default function (data) {
  const rider = data.riders[__VU - 1];
  if (!rider) throw new Error(`No rider credentials for VU ${__VU}`);

  const waitMs = data.startAt - Date.now();
  if (waitMs > 0) sleep(waitMs / 1000);

  const payload = JSON.stringify({
    pickupLatitude: Number(__ENV.PICKUP_LAT || 12.9716),
    pickupLongitude: Number(__ENV.PICKUP_LON || 77.5946),
    dropoffLatitude: Number(__ENV.DROPOFF_LAT || 12.9352),
    dropoffLongitude: Number(__ENV.DROPOFF_LON || 77.6245),
  });

  const createdAt = Date.now();
  const response = http.post(`${BASE_URL}/api/v1/trips`, payload, {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${rider.token}`,
    },
    tags: { phase: 'concurrency', endpoint: 'create_trip' },
  });
  createLatency.add(response.timings.duration);

  const body = parseJson(response);
  const tripId = body && (body.id || body.tripId);
  const createOk = check(response, {
    'trip creation returns 2xx': r => r.status >= 200 && r.status < 300,
    'trip creation returns trip id': () => Boolean(tripId),
  });

  if (!createOk || !tripId) {
    createFailure.add(1);
    console.log(`RIDEX_RESULT ${JSON.stringify({
      vu: __VU, email: rider.email, tripId: null, driverId: null,
      status: 'CREATE_FAILED', httpStatus: response.status, body: response.body,
    })}`);
    return;
  }

  createSuccess.add(1);

  // Poll through the Gateway using the same rider identity.
  const deadline = Date.now() + POLL_SECONDS * 1000;
  let trip = body;
  let status = body.status || 'UNKNOWN';

  while (Date.now() < deadline) {
    if (status === 'DRIVER_ASSIGNED' || status === 'DRIVER_ARRIVING' ||
        status === 'DRIVER_ARRIVED' || status === 'TRIP_STARTED' ||
        status === 'TRIP_COMPLETED' || status === 'CANCELLED') {
      break;
    }

    sleep(POLL_INTERVAL);
    const details = http.get(`${BASE_URL}/api/v1/trips/${tripId}`, {
      headers: { 'Authorization': `Bearer ${rider.token}` },
      tags: { phase: 'verification', endpoint: 'get_trip' },
    });

    if (details.status >= 200 && details.status < 300) {
      const latest = parseJson(details);
      if (latest) {
        trip = latest;
        status = latest.status || status;
      }
    }
  }

  const driverId = trip && trip.driverId ? String(trip.driverId) : null;
  if (driverId) assigned.add(1);
  else pending.add(1);

  console.log(`RIDEX_RESULT ${JSON.stringify({
    vu: __VU,
    email: rider.email,
    tripId,
    driverId,
    status,
    elapsedMs: Date.now() - createdAt,
  })}`);
}
