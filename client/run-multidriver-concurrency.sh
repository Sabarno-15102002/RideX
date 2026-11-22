#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
VUS="${VUS:-10}"
DRIVERS="${DRIVERS:-5}"
POLL_SECONDS="${POLL_SECONDS:-60}"
POLL_INTERVAL="${POLL_INTERVAL:-2}"
LOG_FILE="${LOG_FILE:-ridex-multidriver-concurrency.log}"

command -v k6 >/dev/null 2>&1 || { echo "ERROR: k6 is required."; exit 1; }
command -v python3 >/dev/null 2>&1 || { echo "ERROR: python3 is required."; exit 1; }

echo "RideX multi-driver concurrency test"
echo "Gateway: $BASE_URL"
echo "Drivers: $DRIVERS | Riders/trip requests: $VUS"
echo "Polling window: ${POLL_SECONDS}s"
echo
echo "All HTTP traffic in this test goes through the API Gateway."
echo "Setup creates $DRIVERS drivers and $VUS riders; accounts are not deleted."
echo

set +e
BASE_URL="$BASE_URL" VUS="$VUS" DRIVERS="$DRIVERS" \
POLL_SECONDS="$POLL_SECONDS" POLL_INTERVAL="$POLL_INTERVAL" \
k6 run ridex-multidriver-concurrency.js 2>&1 | tee "$LOG_FILE"
K6_STATUS=${PIPESTATUS[0]}
set -e

set +e
python3 verify-concurrency.py "$LOG_FILE"
VERIFY_STATUS=$?
set -e

if [[ "$K6_STATUS" -ne 0 ]]; then
  echo "k6 reported a failed threshold or execution error (exit $K6_STATUS)."
  exit "$K6_STATUS"
fi
exit "$VERIFY_STATUS"
