#!/usr/bin/env bash
set -euo pipefail

# ============================================================
# RideX - Negative / Failure Scenario E2E Tests
#
# Tests API Gateway authentication, role authorization,
# request validation, and payment webhook signature rejection.
#
# All requests go through API Gateway.
# ============================================================

BASE_URL="${BASE_URL:-http://localhost:8080}"
TIMESTAMP="$(date +%s)-${RANDOM}"
RIDER_NAME="RideX Negative Test Rider"
RIDER_EMAIL="negative.rider.${TIMESTAMP}@ridex.local"
RIDER_PASSWORD="Password@123"

require_command() {
    command -v "$1" >/dev/null 2>&1 || {
        echo "ERROR: '$1' is required."
        exit 1
    }
}
require_command curl
require_command python3

section() {
    echo
    echo "============================================================"
    echo "$1"
    echo "============================================================"
}

extract_json() {
    local json="$1"
    local key="$2"
    python3 - "$json" "$key" <<'PY'
import json, sys
try:
    obj = json.loads(sys.argv[1])
    value = obj.get(sys.argv[2]) if isinstance(obj, dict) else None
    if value is not None:
        print(value)
except Exception:
    pass
PY
}

request() {
    # Usage: request METHOD PATH [TOKEN] [JSON_BODY]
    local method="$1"
    local path="$2"
    local token="${3:-}"
    local body="${4:-}"
    local args=(-sS -w $'\n%{http_code}' -X "$method" "$BASE_URL$path")
    if [[ -n "$token" ]]; then
        args+=(-H "Authorization: Bearer $token")
    fi
    if [[ -n "$body" ]]; then
        args+=(-H "Content-Type: application/json" -d "$body")
    fi
    curl "${args[@]}"
}

expect_4xx() {
    local name="$1"
    local response="$2"
    local code body
    code="$(echo "$response" | tail -n1)"
    body="$(echo "$response" | sed '$d')"
    echo "$name -> HTTP $code"
    if [[ ! "$code" =~ ^4[0-9][0-9]$ ]]; then
        echo "FAIL: Expected a 4xx response."
        echo "$body"
        exit 1
    fi
    echo "PASS"
}

section "1. API Gateway health"
curl -fsS "$BASE_URL/actuator/health"
echo

section "2. Unauthenticated access to protected driver endpoint"
RESPONSE="$(request GET "/api/v1/drivers/me")"
expect_4xx "No JWT" "$RESPONSE"

section "3. Invalid JWT access to protected driver endpoint"
RESPONSE="$(request GET "/api/v1/drivers/me" "this-is-not-a-valid-jwt")"
expect_4xx "Malformed JWT" "$RESPONSE"

section "4. Register a rider for role-authorization checks"
REGISTER_RESPONSE="$(request POST "/api/v1/auth/register" "" "{
  \"name\": \"$RIDER_NAME\",
  \"email\": \"$RIDER_EMAIL\",
  \"password\": \"$RIDER_PASSWORD\",
  \"phone\": \"+91$((6 + RANDOM % 4))$(printf '%09d' $((RANDOM % 1000000000)))\",
  \"role\": \"RIDER\"
}")"
REGISTER_STATUS="$(echo "$REGISTER_RESPONSE" | tail -n1)"
REGISTER_BODY="$(echo "$REGISTER_RESPONSE" | sed '$d')"
echo "Rider registration -> HTTP $REGISTER_STATUS"
if [[ ! "$REGISTER_STATUS" =~ ^2[0-9][0-9]$ ]]; then
    echo "FAIL: Could not create test rider."
    echo "$REGISTER_BODY"
    exit 1
fi

section "5. Login rider"
LOGIN_RESPONSE="$(request POST "/api/v1/auth/login" "" "{
  \"email\": \"$RIDER_EMAIL\",
  \"password\": \"$RIDER_PASSWORD\"
}")"
LOGIN_STATUS="$(echo "$LOGIN_RESPONSE" | tail -n1)"
LOGIN_BODY="$(echo "$LOGIN_RESPONSE" | sed '$d')"
if [[ ! "$LOGIN_STATUS" =~ ^2[0-9][0-9]$ ]]; then
    echo "FAIL: Rider login failed (HTTP $LOGIN_STATUS)."
    echo "$LOGIN_BODY"
    exit 1
fi
RIDER_TOKEN="$(extract_json "$LOGIN_BODY" accessToken)"
if [[ -z "$RIDER_TOKEN" ]]; then
    RIDER_TOKEN="$(extract_json "$LOGIN_BODY" token)"
fi
if [[ -z "$RIDER_TOKEN" ]]; then
    echo "FAIL: Access token not found in login response."
    echo "$LOGIN_BODY"
    exit 1
fi
echo "Rider JWT acquired."

section "6. Rider must not access driver-only profile endpoint"
RESPONSE="$(request GET "/api/v1/drivers/me" "$RIDER_TOKEN")"
expect_4xx "Rider calling driver endpoint" "$RESPONSE"

section "7. Invalid trip payload must be rejected"
# Deliberately invalid coordinates and incomplete trip payload.
RESPONSE="$(request POST "/api/v1/trips" "$RIDER_TOKEN" '{
  "pickupLatitude": 999,
  "pickupLongitude": 999,
  "dropoffLatitude": -999,
  "dropoffLongitude": -999
}')"
expect_4xx "Invalid trip coordinates" "$RESPONSE"

section "8. Invalid mock-payment webhook signature must be rejected"
# The webhook endpoint and header are taken from the supplied happy-path
# script. This payload intentionally uses an invalid signature.
RESPONSE="$(
    curl -sS \
        -w $'\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/payments/webhooks/mock" \
        -H "Content-Type: application/json" \
        -H "X-Payment-Signature: definitely-invalid-signature" \
        -d '{
          "providerPaymentId": "mock_negative_test",
          "idempotencyKey": "negative_test",
          "status": "SUCCESS",
          "eventId": "negative-test-invalid-signature",
          "failureReason": null
        }'
)"
expect_4xx "Invalid webhook signature" "$RESPONSE"

section "NEGATIVE SCENARIO SUMMARY"
echo "All negative E2E checks passed."
echo "Rider email: $RIDER_EMAIL"
