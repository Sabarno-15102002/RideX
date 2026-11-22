# RideX — Multi-driver matching concurrency test (API Gateway only)

This is the concurrency test requested after the existing sequential lifecycle E2E. It is **not** another lifecycle script and does not accept, start, complete, or pay for trips.

## What it tests

1. Through the API Gateway, creates and onboards `DRIVERS` dedicated test drivers.
2. Sets every test driver to `AVAILABLE` and publishes each driver's location at the configured pickup point.
3. Through the API Gateway, creates `VUS` distinct rider accounts.
4. Synchronizes all k6 VUs, then sends one `POST /api/v1/trips` per rider at nearly the same time.
5. Each rider polls their own `GET /api/v1/trips/{tripId}` through the gateway.
6. The verifier checks that:
   - no trip-create request failed;
   - no driver ID observed on this run's trips is assigned to more than one trip;
   - every assigned driver ID belongs to the set of drivers prepared by this run;
   - pending/unassigned trips are reported for diagnosis.

**No direct service URL or internal reservation endpoint is called.** All test HTTP requests use `BASE_URL`, defaulting to `http://localhost:8080`.

## Requirements

- RideX Docker Compose stack running and healthy.
- API Gateway reachable.
- k6 installed (https://grafana.com/docs/k6/latest/set-up/install-k6/).
- Python 3.
- Run only in a dedicated local/test environment. The test creates accounts and trips and does not delete them.

## Run

```bash
chmod +x run-multidriver-concurrency.sh
./run-multidriver-concurrency.sh
```

Default run: **5 available drivers competing for 10 simultaneous ride requests**.

Override the load:

```bash
DRIVERS=5 VUS=10 ./run-multidriver-concurrency.sh
DRIVERS=10 VUS=20 ./run-multidriver-concurrency.sh
DRIVERS=20 VUS=50 POLL_SECONDS=90 ./run-multidriver-concurrency.sh
```

`DRIVERS` must be less than or equal to `VUS`.

To change the gateway:

```bash
BASE_URL=http://localhost:8080 DRIVERS=5 VUS=10 ./run-multidriver-concurrency.sh
```

Optional environment variables:
- `BASE_URL` — API Gateway base URL.
- `DRIVERS` — number of fresh drivers to register, onboard, and make available (default 5).
- `VUS` — number of simultaneous trip requests / unique riders (default 10).
- `POLL_SECONDS` — assignment observation window after each trip create (default 60).
- `POLL_INTERVAL` — trip status polling interval (default 2 seconds).
- `PICKUP_LAT`, `PICKUP_LON`, `DROPOFF_LAT`, `DROPOFF_LON` — trip coordinates. Drivers are placed at the pickup coordinates.
- `PASSWORD` — test account password (default `Password@123`).
- `LOG_FILE` — k6 output log path.

## How to interpret

For a run with 5 drivers and 10 riders, up to 5 trips can be assigned at once if matching succeeds and all drivers remain eligible. The remaining requests may stay `REQUESTED`/`MATCHING` because there are fewer drivers than riders.

The key invariant is:

> A driver must not be assigned to two different trips in the same active matching wave.

The Python verifier checks duplicate driver IDs and assignments to unexpected driver IDs among the trip records observed by this run. It does **not** prove global database-wide uniqueness, inspect trips outside this run, or prove that every driver was eligible at the instant of matching.

A run can have no duplicate assignments and still have pending trips. Pending trips are a signal to inspect:
- Matching Service logs and consumer lag;
- `trip.requested` and `driver.match.requested` Kafka delivery;
- Location Service nearby-driver results and availability filtering;
- Driver reservation outcomes and expiry;
- Trip Service event consumption and status transitions.

If `trip_create_latency` p95 or HTTP thresholds fail, investigate gateway/service saturation separately from matching correctness.

## Suggested progression

1. `DRIVERS=5 VUS=10`
2. `DRIVERS=10 VUS=20`
3. `DRIVERS=20 VUS=50`
4. `DRIVERS=50 VUS=100` only after the smaller runs are stable.

Record create latency p50/p95/p99, HTTP failure rate, number assigned, pending count, and duplicate assignments for each run. The included p95 < 3s and HTTP failure < 5% thresholds are development guardrails, not production SLOs.

## Important limitations

- The concurrency wave creates trips concurrently; account preparation is sequential setup traffic and excluded from the simultaneous wave.
- This is a one-wave matching/concurrency correctness test, not a sustained throughput benchmark.
- The test intentionally leaves the created trips and accounts in the database.
- It does not run the trip lifecycle or payment flow; use the existing E2E for that.
- It does not assert that every trip must be assigned. Capacity and matching outcomes depend on your service behavior and configured search radius.
