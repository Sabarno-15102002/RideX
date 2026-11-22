
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const createSuccess = new Counter('trip_create_success');
const createFailure = new Counter('trip_create_failure');
const assignmentObserved = new Counter('trip_assignment_observed');
const stillPending = new Counter('trip_still_pending');
const createLatency = new Trend('trip_create_latency', true);

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const VUS = Number(__ENV.VUS || 10);
const DRIVERS = Number(__ENV.DRIVERS || 5);
const POLL_SECONDS = Number(__ENV.POLL_SECONDS || 60);
const POLL_INTERVAL = Number(__ENV.POLL_INTERVAL || 2);
const PASSWORD = __ENV.PASSWORD || 'Password@123';

const PICKUP_LAT = Number(__ENV.PICKUP_LAT || 12.9716);
const PICKUP_LON = Number(__ENV.PICKUP_LON || 77.5946);
const DROPOFF_LAT = Number(__ENV.DROPOFF_LAT || 12.9352);
const DROPOFF_LON = Number(__ENV.DROPOFF_LON || 77.6245);

export const options = {
  scenarios: {
    simultaneous_trip_requests: {
      executor: 'per-vu-iterations',
      vus: VUS,
      iterations: 1,
      maxDuration: '5m',
      gracefulStop: '10s',
    },
  },
  setupTimeout: '10m',
  thresholds: {
    trip_create_failure: ['count==0'],
    http_req_failed: ['rate<0.05'],
    trip_create_latency: ['p(95)<3000'],
  },
};

function json(response) {
  try {
    return response.json();
  } catch (_) {
    return null;
  }
}

function runId() {
  return `${Date.now().toString(36)}${Math.floor(Math.random() * 1e9).toString(36)}`;
}

function phoneFor(index) {
  const digits =
    `${Date.now()}${index}${Math.floor(Math.random() * 1e8)}`
      .replace(/\D/g, '');

  return `+91${digits.slice(-10)}`;
}


function request(method, path, payload, token, tags) {
  const params = {
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    tags,
    timeout: '20s',
  };

  let response;

  if (method === 'GET') {
    response = http.get(`${BASE_URL}${path}`, params);
  } else if (method === 'POST') {
    response = http.post(
      `${BASE_URL}${path}`,
      JSON.stringify(payload),
      params
    );
  } else if (method === 'PUT') {
    response = http.put(
      `${BASE_URL}${path}`,
      JSON.stringify(payload),
      params
    );
  } else if (method === 'PATCH') {
    response = http.patch(
      `${BASE_URL}${path}`,
      JSON.stringify(payload),
      params
    );
  } else {
    throw new Error(`Unsupported method ${method}`);
  }

  if (response.status >= 400) {
    console.error(
      `RIDEX_HTTP_FAILURE ${JSON.stringify({
        method,
        path,
        phase: tags && tags.phase,
        endpoint: tags && tags.endpoint,
        status: response.status,
        body: String(response.body || '').slice(0, 1000),
        durationMs: response.timings.duration,
      })}`
    );
  }

  return response;
}


function registerAndLogin(role, email, name, phone, phase) {
  const registration = request(
    'POST',
    '/api/v1/auth/register',
    {
      name,
      email,
      password: PASSWORD,
      phone,
      role,
    },
    null,
    { phase, endpoint: 'register' }
  );

  if (registration.status < 200 || registration.status >= 300) {
    throw new Error(
      `${role} registration failed (${registration.status}): ${registration.body}`
    );
  }

  const login = request(
    'POST',
    '/api/v1/auth/login',
    { email, password: PASSWORD },
    null,
    { phase, endpoint: 'login' }
  );

  const body = json(login);
  const token = body && (body.accessToken || body.token);

  if (login.status < 200 || login.status >= 300 || !token) {
    throw new Error(
      `${role} login failed (${login.status}): ${login.body}`
    );
  }

  return token;
}

export function setup() {
  if (!Number.isInteger(VUS) || VUS < 2) {
    throw new Error('VUS must be an integer >= 2.');
  }

  if (!Number.isInteger(DRIVERS) || DRIVERS < 1) {
    throw new Error('DRIVERS must be an integer >= 1.');
  }

  if (DRIVERS > VUS) {
    throw new Error('Use DRIVERS <= VUS for this contention test.');
  }

  if (!Number.isFinite(POLL_SECONDS) || POLL_SECONDS < 10) {
    throw new Error('POLL_SECONDS must be >= 10.');
  }

  const id = runId();
  const drivers = [];
  const riders = [];

  // Prepare multiple independent drivers through API Gateway.
  for (let i = 1; i <= DRIVERS; i++) {
    const email = `ridex.${id}.driver${i}@ridex.local`;

    const token = registerAndLogin(
      'DRIVER',
      email,
      `RideX Load Driver ${i}`,
      phoneFor(i),
      'driver_setup'
    );

    // Wait for Driver Service profile creation.
    let driverId = null;

    for (let attempt = 0; attempt < 20; attempt++) {
      const profile = request(
        'GET',
        '/api/v1/drivers/me',
        null,
        token,
        { phase: 'driver_setup', endpoint: 'driver_profile' }
      );

      const profileBody = json(profile);

      if (
        profile.status >= 200 &&
        profile.status < 300 &&
        profileBody &&
        profileBody.id
      ) {
        driverId = String(profileBody.id);
        break;
      }

      sleep(1);
    }

    if (!driverId) {
      throw new Error(`Driver profile not available for ${email}`);
    }

    // Onboard driver.
    const onboarding = request(
      'PUT',
      `/api/v1/drivers/${driverId}/onboarding`,
      {
        licenseNumber: `KA-LOAD-${id}-${i}`,
        vehicle: {
          registrationNumber:
            `KA${String(i).padStart(2, '0')}LD${String(
              Math.floor(Math.random() * 10000)
            ).padStart(4, '0')}`,
          make: 'Maruti',
          model: 'Swift',
          color: 'White',
          vehicleType: 'HATCHBACK',
        },
      },
      token,
      { phase: 'driver_setup', endpoint: 'driver_onboarding' }
    );

    if (onboarding.status < 200 || onboarding.status >= 300) {
      throw new Error(
        `Driver onboarding failed for ${driverId} (${onboarding.status}): ${onboarding.body}`
      );
    }

    // Make driver available.
    const available = request(
      'PATCH',
      `/api/v1/drivers/${driverId}/status`,
      { status: 'AVAILABLE' },
      token,
      { phase: 'driver_setup', endpoint: 'driver_available' }
    );

    if (available.status < 200 || available.status >= 300) {
      throw new Error(
        `Setting driver AVAILABLE failed for ${driverId} (${available.status}): ${available.body}`
      );
    }

    // Location Service receives the userId -> driverId mapping
    // asynchronously through driver.status.changed Kafka events.
    //
    // Retry only while the expected projection is not ready.
    let location = null;
    let locationReady = false;

    for (let attempt = 1; attempt <= 30; attempt++) {
      location = request(
        'PUT',
        '/api/v1/location/drivers/me',
        {
          latitude: PICKUP_LAT,
          longitude: PICKUP_LON,
        },
        token,
        { phase: 'driver_setup', endpoint: 'driver_location' }
      );

      if (location.status >= 200 && location.status < 300) {
        locationReady = true;
        break;
      }

      let errorBody = null;

      try {
        errorBody = location.json();
      } catch (_) { }

      const message =
        errorBody && errorBody.message
          ? String(errorBody.message)
          : '';

      const projectionNotReady =
        location.status === 401 &&
        message.includes(
          'Driver profile not found for authenticated user'
        );

      const statusNotReady =
        location.status === 404 &&
        message.toLowerCase().includes(
          'driver status not available'
        );

      // Do not retry unrelated errors.
      if (!projectionNotReady && !statusNotReady) {
        throw new Error(
          `Driver location update failed for ${driverId} (${location.status}): ${location.body}`
        );
      }

      sleep(1);
    }

    if (!locationReady) {
      throw new Error(
        `Location Service did not receive the driver identity/status Kafka projection for ${driverId} after 30 seconds. Last response: ${location && location.status} ${location && location.body}`
      );
    }

    drivers.push({ driverId, email });
  }

  // Create one distinct rider per VU.
  for (let i = 1; i <= VUS; i++) {
    const email = `ridex.${id}.rider${i}@ridex.local`;

    const token = registerAndLogin(
      'RIDER',
      email,
      `RideX Load Rider ${i}`,
      phoneFor(DRIVERS + i),
      'rider_setup'
    );

    riders.push({ email, token });
  }

  console.log(
    `RIDEX_RUN_META ${JSON.stringify({
      runId: id,
      drivers: drivers.map(d => d.driverId),
      driverCount: drivers.length,
      riderCount: riders.length,
      baseUrl: BASE_URL,
    })}`
  );

  // Synchronize the trip creation wave.
  return {
    riders,
    startAt: Date.now() + 7000,
    runId: id,
  };
}

export default function (data) {
  const rider = data.riders[__VU - 1];

  if (!rider) {
    throw new Error(`No rider assigned to VU ${__VU}`);
  }

  const waitMs = data.startAt - Date.now();

  if (waitMs > 0) {
    sleep(waitMs / 1000);
  }

  const payload = {
    pickupLatitude: PICKUP_LAT,
    pickupLongitude: PICKUP_LON,
    dropoffLatitude: DROPOFF_LAT,
    dropoffLongitude: DROPOFF_LON,
  };

  const createdAt = Date.now();

  // Each VU creates exactly one trip.
  const response = request(
    'POST',
    '/api/v1/trips',
    payload,
    rider.token,
    { phase: 'concurrency_wave', endpoint: 'create_trip' }
  );

  createLatency.add(response.timings.duration);

  const body = json(response);
  const tripId = body && (body.id || body.tripId);

  const ok = check(response, {
    'trip creation returns 2xx': r =>
      r.status >= 200 && r.status < 300,
    'trip creation returns trip id': () => Boolean(tripId),
  });

  if (!ok || !tripId) {
    createFailure.add(1);

    console.log(
      `RIDEX_RESULT ${JSON.stringify({
        vu: __VU,
        email: rider.email,
        tripId: null,
        driverId: null,
        status: 'CREATE_FAILED',
        httpStatus: response.status,
      })}`
    );

    return;
  }

  createSuccess.add(1);

  let trip = body;
  let status = body.status || 'UNKNOWN';

  const deadline = Date.now() + POLL_SECONDS * 1000;

  // Poll trip through API Gateway until assigned or timeout.
  while (Date.now() < deadline) {
    if (trip && trip.driverId) {
      break;
    }

    sleep(POLL_INTERVAL);

    const details = request(
      'GET',
      `/api/v1/trips/${tripId}`,
      null,
      rider.token,
      { phase: 'verification', endpoint: 'get_trip' }
    );

    if (details.status >= 200 && details.status < 300) {
      const latest = json(details);

      if (latest) {
        trip = latest;
        status = latest.status || status;
      }
    }
  }

  const driverId =
    trip && trip.driverId
      ? String(trip.driverId)
      : null;

  status = trip && trip.status
    ? trip.status
    : status;

  if (driverId) {
    assignmentObserved.add(1);
  } else {
    stillPending.add(1);
  }

  console.log(
    `RIDEX_RESULT ${JSON.stringify({
      vu: __VU,
      email: rider.email,
      tripId,
      driverId,
      status,
      elapsedMs: Date.now() - createdAt,
    })}`
  );
}
