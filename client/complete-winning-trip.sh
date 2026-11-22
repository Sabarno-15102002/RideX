#!/usr/bin/env bash
set -Eeuo pipefail

if [[ -f ".ridex-concurrency.env" ]]; then
    set -a
    source ".ridex-concurrency.env"
    set +a
fi

# Complete the trip that won the API-Gateway concurrency race.
# All HTTP calls go through API Gateway. No internal service URLs are used.

BASE_URL="${BASE_URL:-http://localhost:8080}"
TRIP_ID="${TRIP_ID:-}"
DRIVER_ID="${DRIVER_ID:-}"
DRIVER_TOKEN="${DRIVER_TOKEN:-}"
RIDER_EMAIL="${RIDER_EMAIL:-}"
RIDER_PASSWORD="${RIDER_PASSWORD:-Password@123}"
POLL_ATTEMPTS="${POLL_ATTEMPTS:-40}"
POLL_SECONDS="${POLL_SECONDS:-2}"

need() {
  if [[ -z "${!1:-}" ]]; then
    echo "ERROR: Set $1 before running this script." >&2
    exit 2
  fi
}
need TRIP_ID
need DRIVER_ID
need DRIVER_TOKEN
need RIDER_EMAIL
command -v curl >/dev/null || { echo "ERROR: curl is required."; exit 2; }
command -v python3 >/dev/null || { echo "ERROR: python3 is required."; exit 2; }

section() { printf '\n============================================================\n%s\n============================================================\n' "$1"; }

# Store HTTP response body and status without losing errors under set -e.
request() {
  local method="$1" url="$2" token="${3:-}" payload="${4:-}"
  local args=(-sS --connect-timeout 5 --max-time 30 -X "$method" -w $'\n%{http_code}' "$url")
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  if [[ -n "$payload" ]]; then
    args+=(-H "Content-Type: application/json" -d "$payload")
  fi
  curl "${args[@]}"
}

http_code() { printf '%s' "$1" | tail -n1; }
http_body() { printf '%s' "$1" | sed '$d'; }

json_get() {
  python3 - "$1" "$2" <<'PY'
import json, sys
try:
    data = json.loads(sys.argv[1])
except Exception:
    sys.exit(0)
for key in sys.argv[2].split(","):
    value = data.get(key) if isinstance(data, dict) else None
    if value is not None:
        print(value)
        break
PY
}

expect_2xx() {
  local label="$1" response="$2" code body
  code="$(http_code "$response")"
  body="$(http_body "$response")"
  if [[ ! "$code" =~ ^2[0-9][0-9]$ ]]; then
    echo "ERROR: $label failed (HTTP $code)." >&2
    echo "$body" >&2
    exit 1
  fi
  echo "$label: HTTP $code"
  [[ -n "$body" ]] && echo "$body"
}

wait_trip_status() {
  local expected="$1" attempt response code body current
  for ((attempt=1; attempt<=POLL_ATTEMPTS; attempt++)); do
    response="$(request GET "$BASE_URL/api/v1/trips/status/$TRIP_ID" "$RIDER_TOKEN")"
    code="$(http_code "$response")"
    body="$(http_body "$response")"
    if [[ "$code" =~ ^2[0-9][0-9]$ ]]; then
      current="$(json_get "$body" status)"
      echo "Trip status: ${current:-UNKNOWN} (expected $expected) [$attempt/$POLL_ATTEMPTS]"
      [[ "$current" == "$expected" ]] && return 0
      if [[ "$current" == "CANCELLED" || "$current" == "TRIP_CANCELLED" ]]; then
        echo "ERROR: Trip was cancelled." >&2
        return 1
      fi
    else
      echo "Trip status lookup returned HTTP $code; retrying."
    fi
    sleep "$POLL_SECONDS"
  done
  echo "ERROR: Timed out waiting for trip status $expected." >&2
  return 1
}

wait_driver_available() {
  local attempt response code body status
  for ((attempt=1; attempt<=POLL_ATTEMPTS; attempt++)); do
    response="$(request GET "$BASE_URL/api/v1/drivers/me" "$DRIVER_TOKEN")"
    code="$(http_code "$response")"
    body="$(http_body "$response")"
    if [[ "$code" =~ ^2[0-9][0-9]$ ]]; then
      status="$(json_get "$body" status,driverStatus)"
      echo "Driver status: ${status:-UNKNOWN} [$attempt/$POLL_ATTEMPTS]"
      if [[ "$status" == "AVAILABLE" ]]; then
        echo "Verified: driver is AVAILABLE again."
        return 0
      fi
    else
      echo "Driver profile lookup returned HTTP $code; retrying."
    fi
    sleep "$POLL_SECONDS"
  done
  echo "ERROR: Driver did not return to AVAILABLE within the polling window." >&2
  echo "Last driver response:" >&2
  echo "$body" >&2
  return 1
}

section "1. API Gateway health"
health="$(curl -sS --connect-timeout 5 --max-time 15 -w $'\n%{http_code}' "$BASE_URL/actuator/health")"
expect_2xx "Gateway health" "$health"

section "2. Login rider"
login="$(request POST "$BASE_URL/api/v1/auth/login" "" "{\"email\":\"$RIDER_EMAIL\",\"password\":\"$RIDER_PASSWORD\"}")"
expect_2xx "Rider login" "$login"
RIDER_TOKEN="$(json_get "$(http_body "$login")" accessToken,token)"
if [[ -z "$RIDER_TOKEN" ]]; then
  echo "ERROR: Login response did not contain accessToken/token." >&2
  exit 1
fi

section "3. Verify this trip belongs to the expected driver"
trip="$(request GET "$BASE_URL/api/v1/trips/$TRIP_ID" "$RIDER_TOKEN")"
expect_2xx "Trip detail lookup" "$trip"
actual_driver="$(json_get "$(http_body "$trip")" driverId)"
actual_status="$(json_get "$(http_body "$trip")" status)"
echo "Trip ID: $TRIP_ID"
echo "Expected driver: $DRIVER_ID"
echo "Assigned driver: ${actual_driver:-null}"
echo "Current trip status: ${actual_status:-UNKNOWN}"
if [[ "$actual_driver" != "$DRIVER_ID" ]]; then
  echo "ERROR: This trip is not assigned to DRIVER_ID. Refusing to progress it." >&2
  exit 1
fi

case "$actual_status" in
  DRIVER_ASSIGNED) ;;
  *)
    echo "ERROR: Expected initial status DRIVER_ASSIGNED, got '$actual_status'." >&2
    echo "This script intentionally avoids replaying lifecycle actions on an already-progressed trip." >&2
    exit 1
    ;;
esac

section "4. Driver accepts trip"
response="$(request POST "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/accept" "$DRIVER_TOKEN")"
expect_2xx "Accept trip" "$response"
wait_trip_status "DRIVER_ARRIVING"

section "5. Driver arrives at pickup"
response="$(request POST "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/arrive" "$DRIVER_TOKEN")"
expect_2xx "Mark arrived" "$response"
wait_trip_status "DRIVER_ARRIVED"

section "6. Driver starts trip"
response="$(request POST "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/start" "$DRIVER_TOKEN")"
expect_2xx "Start trip" "$response"
wait_trip_status "TRIP_STARTED"

section "7. Driver completes trip"
sleep 2
response="$(request POST "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/complete" "$DRIVER_TOKEN")"
expect_2xx "Complete trip" "$response"
wait_trip_status "TRIP_COMPLETED"

section "8. Verify driver returns to AVAILABLE"
wait_driver_available

section "SUCCESS"
echo "Trip $TRIP_ID completed."
echo "Driver $DRIVER_ID is AVAILABLE again."
echo "All requests were sent through $BASE_URL."
echo "Note: this script stops after verifying driver availability; it does not initiate payment."
