#!/usr/bin/env bash

set -euo pipefail

# ============================================================
# RideX - End-to-End Driver + Rider + Trip Test
#
# Flow:
#   Register DRIVER_APPLICANT
#   -> Login as DRIVER_APPLICANT
#   -> Submit driver application
#   -> Upload all required documents
#   -> Admin verifies documents and approves application
#   -> Auth Service promotes applicant to DRIVER
#   -> Login again and obtain operational Driver profile
#   -> Set driver AVAILABLE
#   -> Register/login RIDER
#   -> Match, accept, complete trip
#   -> Verify fare, payment, and trip payment projection
#
# All external calls go through API Gateway.
# Required: ADMIN_EMAIL and ADMIN_PASSWORD for a pre-provisioned ADMIN account.
# Synthetic local document fixtures are generated unless file paths are supplied.
# ============================================================

BASE_URL="${BASE_URL:-http://localhost:8080}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ADMIN_EMAIL="${ADMIN_EMAIL:-admin@ridex.local}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-SecurePassword123!}"

# ------------------------------------------------------------
# Test users
# ------------------------------------------------------------

TIMESTAMP="$(date +%s)"

DRIVER_NAME="RideX Test Driver"
DRIVER_EMAIL="driver.${TIMESTAMP}@ridex.local"
DRIVER_PASSWORD="Password@123"

RIDER_NAME="RideX Test Rider"
RIDER_EMAIL="rider.${TIMESTAMP}@ridex.local"
RIDER_PASSWORD="Password@123"

# ------------------------------------------------------------
# Location
# Bengaluru
# ------------------------------------------------------------

PICKUP_LAT="12.9716"
PICKUP_LON="77.5946"

DROPOFF_LAT="12.9352"
DROPOFF_LON="77.6245"

# ------------------------------------------------------------
# Helpers
# ------------------------------------------------------------

print_section() {
    echo
    echo "============================================================"
    echo "$1"
    echo "============================================================"
}

print_response() {
    local status="$1"
    local body="$2"

    echo
    echo "HTTP Status: $status"
    echo "Response:"
    echo "$body"
}

create_phone() {
    echo "$((6 + RANDOM % 4))$(printf '%09d' $((RANDOM % 1000000000)))"
}

create_registration() {
    echo "KA$(printf '%02d' $((RANDOM % 100)))AB$(printf '%04d' $((RANDOM % 10000)))"
}

create_license() {
    echo "KA-DRIVER-TEST-$(date +%s)"
}

extract_json() {
    local json="$1"
    shift

    python3 - "$json" "$@" <<'PY'
import json
import sys

data = json.loads(sys.argv[1])

for key in sys.argv[2:]:
    if isinstance(data, dict) and key in data:
        value = data[key]

        if value is not None:
            print(value)

        sys.exit(0)
PY
}

require_command() {
    if ! command -v "$1" >/dev/null 2>&1; then
        echo "ERROR: '$1' is required."
        exit 1
    fi
}

require_command curl
require_command python3

# ============================================================
# 1. Gateway health
# ============================================================

print_section "1. API Gateway Health"

curl -fsS "$BASE_URL/actuator/health"

echo
echo "Gateway is UP."

# ============================================================
# 2. Register DRIVER APPLICANT
# ============================================================

print_section "2. Registering DRIVER APPLICANT"

DRIVER_PHONE="+91$(create_phone)"
DRIVER_LICENSE="$(create_license)"
DRIVER_REGISTRATION="$(create_registration)"

DRIVER_REGISTER_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/auth/driver/register" \
        -H "Content-Type: application/json" \
        -d "{
            \"name\": \"$DRIVER_NAME\",
            \"email\": \"$DRIVER_EMAIL\",
            \"password\": \"$DRIVER_PASSWORD\",
            \"phone\": \"$DRIVER_PHONE\"
        }"
)

DRIVER_REGISTER_STATUS="$(echo "$DRIVER_REGISTER_RESPONSE" | tail -n1)"
DRIVER_REGISTER_BODY="$(echo "$DRIVER_REGISTER_RESPONSE" | sed '$d')"
print_response "$DRIVER_REGISTER_STATUS" "$DRIVER_REGISTER_BODY"

if [[ "$DRIVER_REGISTER_STATUS" != 2* ]]; then
    echo "ERROR: Driver applicant registration failed."
    exit 1
fi

DRIVER_USER_ID="$(extract_json "$DRIVER_REGISTER_BODY" userId id)"
echo "Driver applicant userId: ${DRIVER_USER_ID:-NOT_RETURNED}"

# ============================================================
# 3. Login DRIVER APPLICANT
# ============================================================

print_section "3. Logging in DRIVER APPLICANT"

DRIVER_LOGIN_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/auth/login" \
        -H "Content-Type: application/json" \
        -d "{
            \"email\": \"$DRIVER_EMAIL\",
            \"password\": \"$DRIVER_PASSWORD\"
        }"
)

DRIVER_LOGIN_STATUS="$(echo "$DRIVER_LOGIN_RESPONSE" | tail -n1)"
DRIVER_LOGIN_BODY="$(echo "$DRIVER_LOGIN_RESPONSE" | sed '$d')"
print_response "$DRIVER_LOGIN_STATUS" "$DRIVER_LOGIN_BODY"

if [[ "$DRIVER_LOGIN_STATUS" != 2* ]]; then
    echo "ERROR: Driver applicant login failed."
    exit 1
fi

DRIVER_TOKEN="$(extract_json "$DRIVER_LOGIN_BODY" accessToken token)"
DRIVER_ROLE="$(extract_json "$DRIVER_LOGIN_BODY" role)"

if [[ -z "${DRIVER_TOKEN:-}" ]]; then
    echo "ERROR: Could not extract driver applicant access token."
    exit 1
fi
if [[ "$DRIVER_ROLE" != "DRIVER_APPLICANT" ]]; then
    echo "ERROR: Expected DRIVER_APPLICANT role, got '${DRIVER_ROLE:-NOT_RETURNED}'."
    exit 1
fi

echo "Driver applicant JWT acquired."

# An applicant must not access operational Driver APIs before approval.
APPLICANT_DRIVER_API_RESPONSE=$(
    curl -sS -w '\n%{http_code}' -X GET "$BASE_URL/api/v1/drivers/me" \
        -H "Authorization: Bearer $DRIVER_TOKEN"
)
APPLICANT_DRIVER_API_STATUS="$(echo "$APPLICANT_DRIVER_API_RESPONSE" | tail -n1)"
if [[ "$APPLICANT_DRIVER_API_STATUS" != "403" ]]; then
    echo "ERROR: Expected DRIVER_APPLICANT access to /drivers/me to return HTTP 403; got $APPLICANT_DRIVER_API_STATUS."
    echo "$APPLICANT_DRIVER_API_RESPONSE"
    exit 1
fi
echo "Confirmed: DRIVER_APPLICANT cannot access operational Driver APIs (HTTP 403)."

# ============================================================
# 4. Submit DRIVER APPLICATION
# ============================================================

print_section "4. Submitting DRIVER APPLICATION"

DRIVER_APPLICATION_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/driver-applications" \
        -H "Authorization: Bearer $DRIVER_TOKEN" \
        -H "Content-Type: application/json" \
        -d "{
            \"fullName\": \"$DRIVER_NAME\",
            \"phoneNumber\": \"$DRIVER_PHONE\",
            \"licenseNumber\": \"$DRIVER_LICENSE\",
            \"vehicleRegistrationNumber\": \"$DRIVER_REGISTRATION\",
            \"vehicleMake\": \"Maruti\",
            \"vehicleModel\": \"Swift\",
            \"vehicleColor\": \"White\",
            \"vehicleType\": \"HATCHBACK\"
        }"
)

DRIVER_APPLICATION_STATUS="$(echo "$DRIVER_APPLICATION_RESPONSE" | tail -n1)"
DRIVER_APPLICATION_BODY="$(echo "$DRIVER_APPLICATION_RESPONSE" | sed '$d')"
print_response "$DRIVER_APPLICATION_STATUS" "$DRIVER_APPLICATION_BODY"

if [[ "$DRIVER_APPLICATION_STATUS" != 2* ]]; then
    echo "ERROR: Driver application submission failed."
    exit 1
fi

DRIVER_APPLICATION_ID="$(extract_json "$DRIVER_APPLICATION_BODY" id applicationId)"
if [[ -z "${DRIVER_APPLICATION_ID:-}" ]]; then
    echo "ERROR: Could not extract driver application ID."
    exit 1
fi
echo "Driver application ID: $DRIVER_APPLICATION_ID"

# ============================================================
# 5. Upload all required DRIVER DOCUMENTS
# ============================================================

print_section "5. Uploading DRIVER DOCUMENTS"

# Synthetic fixtures are for local E2E testing only. Override any path
# with an environment variable to use your own test documents.
TEST_DOCUMENT_DIR="$(mktemp -d)"
CHECKOUT_BRIDGE_PID=""

cleanup_test_files() {
    if [[ -n "${CHECKOUT_BRIDGE_PID:-}" ]]; then
        kill "$CHECKOUT_BRIDGE_PID" 2>/dev/null || true
    fi

    rm -rf "$TEST_DOCUMENT_DIR"
}

trap cleanup_test_files EXIT

: "${DRIVING_LICENSE_FILE:=$TEST_DOCUMENT_DIR/driving-license.pdf}"
: "${IDENTITY_PROOF_FILE:=$TEST_DOCUMENT_DIR/identity-proof.pdf}"
: "${VEHICLE_REGISTRATION_FILE:=$TEST_DOCUMENT_DIR/vehicle-registration.pdf}"
: "${VEHICLE_INSURANCE_FILE:=$TEST_DOCUMENT_DIR/vehicle-insurance.pdf}"
: "${VEHICLE_PHOTO_FILE:=$TEST_DOCUMENT_DIR/vehicle-photo.png}"

python3 - "$DRIVING_LICENSE_FILE" "$IDENTITY_PROOF_FILE" \
    "$VEHICLE_REGISTRATION_FILE" "$VEHICLE_INSURANCE_FILE" \
    "$VEHICLE_PHOTO_FILE" <<'PYDOC'
import struct, sys, zlib
from pathlib import Path

def chunk(kind, payload):
    return struct.pack('>I', len(payload)) + kind + payload + struct.pack('>I', zlib.crc32(kind + payload) & 0xffffffff)

def make_pdf(path, label):
    stream = f"BT /F1 16 Tf 30 120 Td ({label}) Tj ET".encode('ascii')
    objects = [
        b'<< /Type /Catalog /Pages 2 0 R >>',
        b'<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
        b'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 180] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>',
        b'<< /Length ' + str(len(stream)).encode() + b' >>\nstream\n' + stream + b'\nendstream',
        b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>'
    ]
    data = bytearray(b'%PDF-1.4\n')
    offsets = [0]
    for i, obj in enumerate(objects, 1):
        offsets.append(len(data))
        data.extend(f'{i} 0 obj\n'.encode()); data.extend(obj); data.extend(b'\nendobj\n')
    xref = len(data)
    data.extend(f'xref\n0 {len(offsets)}\n'.encode())
    data.extend(b'0000000000 65535 f \n')
    for off in offsets[1:]: data.extend(f'{off:010d} 00000 n \n'.encode())
    data.extend(f'trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n'.encode())
    Path(path).parent.mkdir(parents=True, exist_ok=True); Path(path).write_bytes(data)

def make_png(path):
    raw = b'\x00\x80\x80\x80'
    data = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 1, 1, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b'')
    Path(path).parent.mkdir(parents=True, exist_ok=True); Path(path).write_bytes(data)

labels = ['SYNTHETIC TEST DRIVING LICENCE', 'SYNTHETIC TEST IDENTITY PROOF', 'SYNTHETIC TEST VEHICLE REGISTRATION', 'SYNTHETIC TEST VEHICLE INSURANCE']
for path, label in zip(sys.argv[1:5], labels):
    if not Path(path).exists(): make_pdf(path, label)
if not Path(sys.argv[5]).exists(): make_png(sys.argv[5])
PYDOC

# Bash 3.2 compatibility: macOS ships Bash 3.2, which has no associative arrays.
# Use case-based getters/setters instead of declare -A.
get_document_file() {
    case "$1" in
        DRIVING_LICENSE) printf '%s' "$DRIVING_LICENSE_FILE" ;;
        IDENTITY_PROOF) printf '%s' "$IDENTITY_PROOF_FILE" ;;
        VEHICLE_REGISTRATION) printf '%s' "$VEHICLE_REGISTRATION_FILE" ;;
        VEHICLE_INSURANCE) printf '%s' "$VEHICLE_INSURANCE_FILE" ;;
        VEHICLE_PHOTO) printf '%s' "$VEHICLE_PHOTO_FILE" ;;
        *) return 1 ;;
    esac
}

get_document_mime_type() {
    case "$1" in
        DRIVING_LICENSE|IDENTITY_PROOF|VEHICLE_REGISTRATION|VEHICLE_INSURANCE) printf '%s' 'application/pdf' ;;
        VEHICLE_PHOTO) printf '%s' 'image/png' ;;
        *) return 1 ;;
    esac
}

set_document_id() {
    case "$1" in
        DRIVING_LICENSE) DRIVING_LICENSE_DOCUMENT_ID="$2" ;;
        IDENTITY_PROOF) IDENTITY_PROOF_DOCUMENT_ID="$2" ;;
        VEHICLE_REGISTRATION) VEHICLE_REGISTRATION_DOCUMENT_ID="$2" ;;
        VEHICLE_INSURANCE) VEHICLE_INSURANCE_DOCUMENT_ID="$2" ;;
        VEHICLE_PHOTO) VEHICLE_PHOTO_DOCUMENT_ID="$2" ;;
        *) return 1 ;;
    esac
}

get_document_id() {
    case "$1" in
        DRIVING_LICENSE) printf '%s' "$DRIVING_LICENSE_DOCUMENT_ID" ;;
        IDENTITY_PROOF) printf '%s' "$IDENTITY_PROOF_DOCUMENT_ID" ;;
        VEHICLE_REGISTRATION) printf '%s' "$VEHICLE_REGISTRATION_DOCUMENT_ID" ;;
        VEHICLE_INSURANCE) printf '%s' "$VEHICLE_INSURANCE_DOCUMENT_ID" ;;
        VEHICLE_PHOTO) printf '%s' "$VEHICLE_PHOTO_DOCUMENT_ID" ;;
        *) return 1 ;;
    esac
}

DRIVING_LICENSE_DOCUMENT_ID=""
IDENTITY_PROOF_DOCUMENT_ID=""
VEHICLE_REGISTRATION_DOCUMENT_ID=""
VEHICLE_INSURANCE_DOCUMENT_ID=""
VEHICLE_PHOTO_DOCUMENT_ID=""

for document_type in DRIVING_LICENSE IDENTITY_PROOF VEHICLE_REGISTRATION VEHICLE_INSURANCE VEHICLE_PHOTO; do
    document_file="$(get_document_file "$document_type")"
    document_mime_type="$(get_document_mime_type "$document_type")"
    if [[ ! -f "$document_file" ]]; then echo "ERROR: Missing document file: $document_file"; exit 1; fi
    echo "Uploading $document_type..."
    UPLOAD_RESPONSE=$(
        curl -sS -w '\n%{http_code}' \
            -X POST "$BASE_URL/api/v1/driver-applications/me/documents" \
            -H "Authorization: Bearer $DRIVER_TOKEN" \
            -F "documentType=$document_type" \
            -F "file=@${document_file};type=${document_mime_type}"
    )
    UPLOAD_STATUS="$(echo "$UPLOAD_RESPONSE" | tail -n1)"
    UPLOAD_BODY="$(echo "$UPLOAD_RESPONSE" | sed '$d')"
    print_response "$UPLOAD_STATUS" "$UPLOAD_BODY"
    if [[ "$UPLOAD_STATUS" != 2* ]]; then echo "ERROR: Upload failed for $document_type."; exit 1; fi
    doc_id="$(extract_json "$UPLOAD_BODY" id documentId)"
    if [[ -z "$doc_id" ]]; then echo "ERROR: No document ID returned for $document_type."; exit 1; fi
    set_document_id "$document_type" "$doc_id"
done

# ============================================================
# 6. Login ADMIN
# ============================================================

print_section "6. Logging in ADMIN"

if [[ -z "${ADMIN_EMAIL:-}" || -z "${ADMIN_PASSWORD:-}" ]]; then
    echo "ERROR: Set ADMIN_EMAIL and ADMIN_PASSWORD for a pre-provisioned ADMIN account."
    exit 1
fi

ADMIN_LOGIN_RESPONSE=$(
    curl -sS -w '\n%{http_code}' -X POST "$BASE_URL/api/v1/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"email\": \"$ADMIN_EMAIL\", \"password\": \"$ADMIN_PASSWORD\"}"
)
ADMIN_LOGIN_STATUS="$(echo "$ADMIN_LOGIN_RESPONSE" | tail -n1)"
ADMIN_LOGIN_BODY="$(echo "$ADMIN_LOGIN_RESPONSE" | sed '$d')"
print_response "$ADMIN_LOGIN_STATUS" "$ADMIN_LOGIN_BODY"
if [[ "$ADMIN_LOGIN_STATUS" != 2* ]]; then echo "ERROR: Admin login failed."; exit 1; fi
ADMIN_TOKEN="$(extract_json "$ADMIN_LOGIN_BODY" accessToken token)"
ADMIN_ROLE="$(extract_json "$ADMIN_LOGIN_BODY" role)"
if [[ -z "$ADMIN_TOKEN" ]]; then echo "ERROR: Could not extract admin token."; exit 1; fi
if [[ "$ADMIN_ROLE" != "ADMIN" ]]; then echo "ERROR: Expected ADMIN role, got '${ADMIN_ROLE:-NOT_RETURNED}'."; exit 1; fi

ADMIN_APPLICATION_LIST_RESPONSE=$(
    curl -sS -w '\n%{http_code}' -X GET "$BASE_URL/api/v1/admin/driver-applications" \
        -H "Authorization: Bearer $ADMIN_TOKEN"
)
ADMIN_APPLICATION_LIST_STATUS="$(echo "$ADMIN_APPLICATION_LIST_RESPONSE" | tail -n1)"
if [[ "$ADMIN_APPLICATION_LIST_STATUS" != 2* ]]; then
    echo "ERROR: Admin could not list driver applications."
    echo "$ADMIN_APPLICATION_LIST_RESPONSE"
    exit 1
fi

ADMIN_APPLICATION_DETAIL_RESPONSE=$(
    curl -sS -w '\n%{http_code}' -X GET "$BASE_URL/api/v1/admin/driver-applications/$DRIVER_APPLICATION_ID" \
        -H "Authorization: Bearer $ADMIN_TOKEN"
)
ADMIN_APPLICATION_DETAIL_STATUS="$(echo "$ADMIN_APPLICATION_DETAIL_RESPONSE" | tail -n1)"
if [[ "$ADMIN_APPLICATION_DETAIL_STATUS" != 2* ]]; then
    echo "ERROR: Admin could not retrieve driver application details."
    echo "$ADMIN_APPLICATION_DETAIL_RESPONSE"
    exit 1
fi
echo "Admin application list and detail endpoints passed."

# ============================================================
# 7. Admin verifies all uploaded documents
# ============================================================

print_section "7. Admin verifying DRIVER DOCUMENTS"

for document_type in DRIVING_LICENSE IDENTITY_PROOF VEHICLE_REGISTRATION VEHICLE_INSURANCE VEHICLE_PHOTO; do
    document_id="$(get_document_id "$document_type")"
    REVIEW_RESPONSE=$(
        curl -sS -w '\n%{http_code}' \
            -X PATCH "$BASE_URL/api/v1/admin/driver-applications/$DRIVER_APPLICATION_ID/documents/$document_id" \
            -H "Authorization: Bearer $ADMIN_TOKEN" \
            -H "Content-Type: application/json" \
            -d '{"status":"VERIFIED","reviewerNotes":"Automated local E2E test verification"}'
    )
    REVIEW_STATUS="$(echo "$REVIEW_RESPONSE" | tail -n1)"
    REVIEW_BODY="$(echo "$REVIEW_RESPONSE" | sed '$d')"
    print_response "$REVIEW_STATUS" "$REVIEW_BODY"
    if [[ "$REVIEW_STATUS" != 2* ]]; then echo "ERROR: Could not verify $document_type."; exit 1; fi
done

# ============================================================
# 8. Admin approves the driver application
# ============================================================

print_section "8. Admin approving DRIVER APPLICATION"

APPROVAL_RESPONSE=$(
    curl -sS -w '\n%{http_code}' \
        -X POST "$BASE_URL/api/v1/admin/driver-applications/$DRIVER_APPLICATION_ID/approve" \
        -H "Authorization: Bearer $ADMIN_TOKEN"
)
APPROVAL_STATUS="$(echo "$APPROVAL_RESPONSE" | tail -n1)"
APPROVAL_BODY="$(echo "$APPROVAL_RESPONSE" | sed '$d')"
print_response "$APPROVAL_STATUS" "$APPROVAL_BODY"
if [[ "$APPROVAL_STATUS" != 2* ]]; then echo "ERROR: Driver application approval failed."; exit 1; fi
APPROVED_APPLICATION_STATUS="$(extract_json "$APPROVAL_BODY" status)"
if [[ "$APPROVED_APPLICATION_STATUS" != "APPROVED" ]]; then echo "ERROR: Expected APPROVED, got '${APPROVED_APPLICATION_STATUS:-NOT_RETURNED}'."; exit 1; fi

# ============================================================
# 9. Wait for Auth Service promotion and log in as DRIVER
# ============================================================

print_section "9. Waiting for DRIVER role promotion"

DRIVER_TOKEN=""
MAX_ATTEMPTS=30
SLEEP_SECONDS=2
for ((attempt=1; attempt<=MAX_ATTEMPTS; attempt++)); do
    echo "Attempt $attempt/$MAX_ATTEMPTS: checking driver role..."
    DRIVER_LOGIN_RESPONSE=$(
        curl -sS -w '\n%{http_code}' -X POST "$BASE_URL/api/v1/auth/login" \
            -H "Content-Type: application/json" \
            -d "{\"email\": \"$DRIVER_EMAIL\", \"password\": \"$DRIVER_PASSWORD\"}"
    )
    DRIVER_LOGIN_STATUS="$(echo "$DRIVER_LOGIN_RESPONSE" | tail -n1)"
    DRIVER_LOGIN_BODY="$(echo "$DRIVER_LOGIN_RESPONSE" | sed '$d')"
    if [[ "$DRIVER_LOGIN_STATUS" == 2* ]]; then
        DRIVER_ROLE="$(extract_json "$DRIVER_LOGIN_BODY" role)"
        if [[ "$DRIVER_ROLE" == "DRIVER" ]]; then DRIVER_TOKEN="$(extract_json "$DRIVER_LOGIN_BODY" accessToken token)"; break; fi
    fi
    echo "Not promoted yet; waiting ${SLEEP_SECONDS}s..."
    sleep "$SLEEP_SECONDS"
done
if [[ -z "$DRIVER_TOKEN" ]]; then
    echo "ERROR: Auth Service did not promote the applicant to DRIVER."
    echo "$DRIVER_LOGIN_BODY"
    echo "Check Auth Service logs and driver.application.approved / driver.application.approved.dlt."
    exit 1
fi
echo "Driver promoted and fresh DRIVER JWT acquired."

# ============================================================
# 10. Get operational DRIVER profile
# ============================================================

print_section "10. Getting operational DRIVER profile"

DRIVER_GET_RESPONSE=$(
    curl -sS -w '\n%{http_code}' -X GET "$BASE_URL/api/v1/drivers/me" \
        -H "Authorization: Bearer $DRIVER_TOKEN"
)
DRIVER_GET_STATUS="$(echo "$DRIVER_GET_RESPONSE" | tail -n1)"
DRIVER_GET_BODY="$(echo "$DRIVER_GET_RESPONSE" | sed '$d')"
print_response "$DRIVER_GET_STATUS" "$DRIVER_GET_BODY"
if [[ "$DRIVER_GET_STATUS" != 2* ]]; then echo "ERROR: Operational driver profile was not created."; exit 1; fi
DRIVER_ID="$(extract_json "$DRIVER_GET_BODY" id)"
if [[ -z "$DRIVER_ID" ]]; then echo "ERROR: Could not extract Driver ID."; exit 1; fi

echo "Driver ID      : $DRIVER_ID"
echo "Driver User ID : $DRIVER_USER_ID"
echo "Application ID: $DRIVER_APPLICATION_ID"

# ============================================================
# 11. Set DRIVER AVAILABLE
# ============================================================

print_section "11. Setting DRIVER AVAILABLE"

DRIVER_STATUS_RESPONSE=$(
    curl -sS -w '\n%{http_code}' -X PATCH "$BASE_URL/api/v1/drivers/me/status" \
        -H "Authorization: Bearer $DRIVER_TOKEN" \
        -H "Content-Type: application/json" \
        -d '{"status":"AVAILABLE"}'
)
DRIVER_STATUS_CODE="$(echo "$DRIVER_STATUS_RESPONSE" | tail -n1)"
DRIVER_STATUS_BODY="$(echo "$DRIVER_STATUS_RESPONSE" | sed '$d')"
print_response "$DRIVER_STATUS_CODE" "$DRIVER_STATUS_BODY"
if [[ "$DRIVER_STATUS_CODE" != 2* ]]; then echo "ERROR: Could not set driver AVAILABLE."; exit 1; fi
echo "Driver is AVAILABLE."

# ============================================================
# 12. Register RIDER
# ============================================================

print_section "12. Registering RIDER"

RIDER_REGISTER_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/auth/register" \
        -H "Content-Type: application/json" \
        -d "{
            \"name\": \"$RIDER_NAME\",
            \"email\": \"$RIDER_EMAIL\",
            \"password\": \"$RIDER_PASSWORD\",
            \"phone\": \"+91$(create_phone)\"
        }"
)

RIDER_REGISTER_STATUS="$(echo "$RIDER_REGISTER_RESPONSE" | tail -n1)"
RIDER_REGISTER_BODY="$(echo "$RIDER_REGISTER_RESPONSE" | sed '$d')"

print_response \
    "$RIDER_REGISTER_STATUS" \
    "$RIDER_REGISTER_BODY"

if [[ "$RIDER_REGISTER_STATUS" != 2* ]]; then
    echo "ERROR: Rider registration failed."
    exit 1
fi

RIDER_USER_ID="$(
    extract_json "$RIDER_REGISTER_BODY" userId id
)"

echo
echo "Rider userId: ${RIDER_USER_ID:-NOT_RETURNED}"

# ============================================================
# 13. Login RIDER
# ============================================================

print_section "13. Logging in RIDER"

RIDER_LOGIN_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/auth/login" \
        -H "Content-Type: application/json" \
        -d "{
            \"email\": \"$RIDER_EMAIL\",
            \"password\": \"$RIDER_PASSWORD\"
        }"
)

RIDER_LOGIN_STATUS="$(echo "$RIDER_LOGIN_RESPONSE" | tail -n1)"
RIDER_LOGIN_BODY="$(echo "$RIDER_LOGIN_RESPONSE" | sed '$d')"

print_response \
    "$RIDER_LOGIN_STATUS" \
    "$RIDER_LOGIN_BODY"

if [[ "$RIDER_LOGIN_STATUS" != 2* ]]; then
    echo "ERROR: Rider login failed."
    exit 1
fi

RIDER_TOKEN="$(
    extract_json "$RIDER_LOGIN_BODY" accessToken token
)"

if [[ -z "${RIDER_TOKEN:-}" ]]; then
    echo "ERROR: Could not extract rider access token."
    exit 1
fi

echo
echo "Rider JWT acquired."

# ============================================================
# 14. Set DRIVER LOCATION
# ============================================================

print_section "14. Setting DRIVER LOCATION"

MAX_ATTEMPTS=15
SLEEP_SECONDS=1

LOCATION_BODY="{
    \"latitude\": $PICKUP_LAT,
    \"longitude\": $PICKUP_LON
}"

echo "Location request:"
echo "$LOCATION_BODY"

for ((attempt=1; attempt<=MAX_ATTEMPTS; attempt++)); do
    echo
    echo "Attempt $attempt/$MAX_ATTEMPTS: setting location..."

    DRIVER_LOCATION_RESPONSE=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X PUT \
            "$BASE_URL/api/v1/location/drivers/me" \
            -H "Authorization: Bearer $DRIVER_TOKEN" \
            -H "Content-Type: application/json" \
            -d "$LOCATION_BODY"
    )

    DRIVER_LOCATION_STATUS="$(echo "$DRIVER_LOCATION_RESPONSE" | tail -n1)"
    DRIVER_LOCATION_BODY="$(echo "$DRIVER_LOCATION_RESPONSE" | sed '$d')"

    print_response \
        "$DRIVER_LOCATION_STATUS" \
        "$DRIVER_LOCATION_BODY"

    if [[ "$DRIVER_LOCATION_STATUS" != 2* ]]; then
        echo "ERROR: Could not update driver location."
    else
        echo
        echo "Driver location updated."
        break
    fi
    if (( attempt < MAX_ATTEMPTS )); then
        echo "Waiting ${SLEEP_SECONDS}s before retrying..."
        sleep "$SLEEP_SECONDS"
    fi
done



# # ============================================================
# 15. Create TRIP
# ============================================================

print_section "15. Creating TRIP"

MAX_ATTEMPTS=15
SLEEP_SECONDS=1
TRIP_ID=""

TRIP_BODY="{
    \"pickupLatitude\": $PICKUP_LAT,
    \"pickupLongitude\": $PICKUP_LON,
    \"dropoffLatitude\": $DROPOFF_LAT,
    \"dropoffLongitude\": $DROPOFF_LON
}"

echo "Trip request:"
echo "$TRIP_BODY"

for ((attempt=1; attempt<=MAX_ATTEMPTS; attempt++)); do
    echo
    echo "Attempt $attempt/$MAX_ATTEMPTS: creating trip..."

    TRIP_RESPONSE=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X POST \
            "$BASE_URL/api/v1/trips" \
            -H "Authorization: Bearer $RIDER_TOKEN" \
            -H "Content-Type: application/json" \
            -d "$TRIP_BODY"
    )

    TRIP_STATUS="$(echo "$TRIP_RESPONSE" | tail -n1)"
    TRIP_RESPONSE_BODY="$(echo "$TRIP_RESPONSE" | sed '$d')"

    print_response "$TRIP_STATUS" "$TRIP_RESPONSE_BODY"

    if [[ "$TRIP_STATUS" == 2* ]]; then
        TRIP_ID="$(
            extract_json "$TRIP_RESPONSE_BODY" tripId id
        )"

        if [[ -n "${TRIP_ID:-}" ]]; then
            break
        fi

        echo "Trip creation succeeded, but no trip ID was returned."
    else
        echo "Trip creation attempt failed."
    fi

    if (( attempt < MAX_ATTEMPTS )); then
        echo "Waiting ${SLEEP_SECONDS}s before retrying..."
        sleep "$SLEEP_SECONDS"
    fi
done

if [[ -z "${TRIP_ID:-}" ]]; then
    echo
    echo "ERROR: Trip was not created successfully after $MAX_ATTEMPTS attempts."
    exit 1
fi

echo
echo "Trip ID: $TRIP_ID"

# ============================================================
# Helper: get trip status
# ============================================================

get_trip_status() {
    local response body code

    response=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X GET \
            "$BASE_URL/api/v1/trips/status/$TRIP_ID" \
            -H "Authorization: Bearer $RIDER_TOKEN"
    )

    code="$(echo "$response" | tail -n1)"
    body="$(echo "$response" | sed '$d')"

    echo "DEBUG HTTP STATUS: $code" >&2
    echo "DEBUG RESPONSE BODY: $body" >&2

    if [[ "$code" != 2* ]]; then
        echo "HTTP_$code"
        return 0
    fi

    extract_json "$body" status
}

wait_for_trip_status() {
    local expected="$1"
    local max_attempts="${2:-30}"
    local sleep_seconds="${3:-1}"
    local current

    for ((attempt=1; attempt<=max_attempts; attempt++)); do
        current="$(get_trip_status)"

        echo "Trip status: $current (waiting for $expected) [$attempt/$max_attempts]"

        if [[ "$current" == "$expected" ]]; then
            return 0
        fi

        if [[ "$current" == "CANCELLED" ]]; then
            echo "ERROR: Trip was cancelled while waiting for $expected."
            return 1
        fi

        sleep "$sleep_seconds"
    done

    echo
    echo "ERROR: Timed out waiting for trip status $expected."
    return 1
}

# ============================================================
# 16. Wait for DRIVER_ASSIGNED
# ============================================================

print_section "16. Waiting for DRIVER ASSIGNMENT"

wait_for_trip_status "DRIVER_ASSIGNED" 30 1

echo
echo "Driver assigned successfully."

# ============================================================
# 17. DRIVER ACCEPTS TRIP
# ============================================================

print_section "17. DRIVER ACCEPTING TRIP"

DRIVER_ACCEPT_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/accept" \
        -H "Authorization: Bearer $DRIVER_TOKEN"
)

DRIVER_ACCEPT_STATUS="$(echo "$DRIVER_ACCEPT_RESPONSE" | tail -n1)"
DRIVER_ACCEPT_BODY="$(echo "$DRIVER_ACCEPT_RESPONSE" | sed '$d')"

print_response \
    "$DRIVER_ACCEPT_STATUS" \
    "$DRIVER_ACCEPT_BODY"

if [[ "$DRIVER_ACCEPT_STATUS" != 2* ]]; then
    echo "ERROR: Driver could not accept trip."
    exit 1
fi

echo
echo "Driver accepted trip."

# ============================================================
# 18. Wait for DRIVER_ARRIVING
# ============================================================

print_section "18. Waiting for DRIVER_ARRIVING"

wait_for_trip_status "DRIVER_ARRIVING" 30 1

echo
echo "Trip is now DRIVER_ARRIVING."

# ============================================================
# 19. DRIVER ARRIVES
# ============================================================

print_section "19. DRIVER ARRIVING AT PICKUP"

DRIVER_ARRIVE_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/arrive" \
        -H "Authorization: Bearer $DRIVER_TOKEN"
)

DRIVER_ARRIVE_STATUS="$(echo "$DRIVER_ARRIVE_RESPONSE" | tail -n1)"
DRIVER_ARRIVE_BODY="$(echo "$DRIVER_ARRIVE_RESPONSE" | sed '$d')"

print_response \
    "$DRIVER_ARRIVE_STATUS" \
    "$DRIVER_ARRIVE_BODY"

if [[ "$DRIVER_ARRIVE_STATUS" != 2* ]]; then
    echo "ERROR: Driver could not mark arrival."
    exit 1
fi

echo
echo "Driver arrived at pickup."

# ============================================================
# 20. Wait for DRIVER_ARRIVED
# ============================================================

print_section "20. Waiting for DRIVER_ARRIVED"

wait_for_trip_status "DRIVER_ARRIVED" 30 1

echo
echo "Trip is now DRIVER_ARRIVED."

# ============================================================
# 21. DRIVER STARTS TRIP
# ============================================================

print_section "21. DRIVER STARTING TRIP"

DRIVER_START_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/start" \
        -H "Authorization: Bearer $DRIVER_TOKEN"
)

DRIVER_START_STATUS="$(echo "$DRIVER_START_RESPONSE" | tail -n1)"
DRIVER_START_BODY="$(echo "$DRIVER_START_RESPONSE" | sed '$d')"

print_response \
    "$DRIVER_START_STATUS" \
    "$DRIVER_START_BODY"

if [[ "$DRIVER_START_STATUS" != 2* ]]; then
    echo "ERROR: Driver could not start trip."
    exit 1
fi

echo
echo "Driver started trip."

# ============================================================
# 22. Wait for TRIP_STARTED
# ============================================================

print_section "22. Waiting for TRIP_STARTED"

wait_for_trip_status "TRIP_STARTED" 30 1

echo
echo "Trip is now TRIP_STARTED."

# ============================================================
# 23. DRIVER COMPLETES TRIP
# ============================================================

print_section "23. DRIVER COMPLETING TRIP"

# Give the trip a small non-zero duration so pricing has a realistic
# duration value.
sleep 2

DRIVER_COMPLETE_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/drivers/me/trips/$TRIP_ID/complete" \
        -H "Authorization: Bearer $DRIVER_TOKEN"
)

DRIVER_COMPLETE_STATUS="$(echo "$DRIVER_COMPLETE_RESPONSE" | tail -n1)"
DRIVER_COMPLETE_BODY="$(echo "$DRIVER_COMPLETE_RESPONSE" | sed '$d')"

print_response \
    "$DRIVER_COMPLETE_STATUS" \
    "$DRIVER_COMPLETE_BODY"

if [[ "$DRIVER_COMPLETE_STATUS" != 2* ]]; then
    echo "ERROR: Driver could not complete trip."
    exit 1
fi

echo
echo "Driver completed trip."

# ============================================================
# 24. Wait for TRIP_COMPLETED
# ============================================================

print_section "24. Waiting for TRIP_COMPLETED"

wait_for_trip_status "TRIP_COMPLETED" 30 1

echo
echo "Trip completed."

# ============================================================
# 25. Wait for FARE
# ============================================================

print_section "25. Waiting for FARE"

FARE_BODY=""
FARE_TOTAL=""

for ((attempt=1; attempt<=30; attempt++)); do
    FARE_RESPONSE=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X GET \
            "$BASE_URL/api/v1/pricing/trips/$TRIP_ID" \
            -H "Authorization: Bearer $RIDER_TOKEN"
    )

    FARE_STATUS_CODE="$(echo "$FARE_RESPONSE" | tail -n1)"
    FARE_BODY="$(echo "$FARE_RESPONSE" | sed '$d')"

    echo "DEBUG FARE HTTP STATUS: $FARE_STATUS_CODE" >&2

    if [[ "$FARE_STATUS_CODE" == 2* ]]; then
        FARE_TOTAL="$(
            extract_json "$FARE_BODY" totalFare
        )"

        if [[ -n "${FARE_TOTAL:-}" ]]; then
            break
        fi
    fi

    echo "Fare not available yet [$attempt/30]. Waiting 1s..."
    sleep 1
done

if [[ -z "${FARE_TOTAL:-}" ]]; then
    echo "ERROR: Fare was not available after trip completion."
    echo "Last response:"
    echo "$FARE_BODY"
    exit 1
fi

echo
echo "Fare response:"
echo "$FARE_BODY"
echo
echo "Total fare: $FARE_TOTAL"

# ============================================================
# 26. Wait for PAYMENT RECORD
# ============================================================

print_section "26. Waiting for PAYMENT RECORD"

PAYMENT_ID=""
PAYMENT_STATUS=""

for ((attempt=1; attempt<=30; attempt++)); do
    PAYMENT_RESPONSE=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X GET \
            "$BASE_URL/api/v1/payments/trips/$TRIP_ID" \
            -H "Authorization: Bearer $RIDER_TOKEN"
    )

    PAYMENT_HTTP_STATUS="$(echo "$PAYMENT_RESPONSE" | tail -n1)"
    PAYMENT_BODY="$(echo "$PAYMENT_RESPONSE" | sed '$d')"
    echo "DEBUG PAYMENT HTTP STATUS: $PAYMENT_HTTP_STATUS" >&2

    if [[ "$PAYMENT_HTTP_STATUS" == 2* ]]; then
        PAYMENT_ID="$(
            extract_json "$PAYMENT_BODY" id paymentId
        )"
        PAYMENT_STATUS="$(
            extract_json "$PAYMENT_BODY" status
        )"

        if [[ -n "${PAYMENT_ID:-}" ]]; then
            break
        fi
    fi

    echo "Payment record not available yet [$attempt/30]. Waiting 1s..."
    sleep 1
done

if [[ -z "${PAYMENT_ID:-}" ]]; then
    echo "ERROR: Payment record was not created after trip completion."
    echo "Last response:"
    echo "$PAYMENT_BODY"
    exit 1
fi

echo
echo "Payment ID: $PAYMENT_ID"
echo "Payment status: $PAYMENT_STATUS"

# ============================================================
# 27. Initiate PAYMENT
# ============================================================

print_section "27. Initiating PAYMENT"

PAYMENT_INITIATE_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/payments/$PAYMENT_ID/initiate" \
        -H "Authorization: Bearer $RIDER_TOKEN" \
        -H "Content-Type: application/json" \
        -d '{
            "paymentMethod": "UPI"
        }'
)

PAYMENT_INITIATE_STATUS="$(echo "$PAYMENT_INITIATE_RESPONSE" | tail -n1)"
PAYMENT_INITIATE_BODY="$(echo "$PAYMENT_INITIATE_RESPONSE" | sed '$d')"

print_response \
    "$PAYMENT_INITIATE_STATUS" \
    "$PAYMENT_INITIATE_BODY"

if [[ "$PAYMENT_INITIATE_STATUS" != 2* ]]; then
    echo "ERROR: Payment initiation failed."
    exit 1
fi

PAYMENT_STATUS="$(
    extract_json "$PAYMENT_INITIATE_BODY" status
)"

echo
echo "Payment after initiation: ${PAYMENT_STATUS:-UNKNOWN}"

# # ============================================================
# # 28. Simulate successful MOCK PAYMENT WEBHOOK
# # ============================================================

# print_section "28. Sending MOCK PAYMENT SUCCESS webhook"

# # The mock provider generates providerPaymentId as:
# #   mock_<payment idempotency key>
# # Prefer providerPaymentId returned by the initiate response. If the response
# # instead exposes idempotencyKey, derive the mock provider ID from that.
# # MOCK_PROVIDER_PAYMENT_ID can be supplied explicitly if the API response
# # doesn't expose either value.
# PAYMENT_IDEMPOTENCY_KEY="$(extract_json "$PAYMENT_INITIATE_BODY" idempotencyKey)"
# PROVIDER_PAYMENT_ID="${MOCK_PROVIDER_PAYMENT_ID:-$(extract_json "$PAYMENT_INITIATE_BODY" providerPaymentId)}"

# if [[ -z "$PROVIDER_PAYMENT_ID" && -n "$PAYMENT_IDEMPOTENCY_KEY" ]]; then
#     PROVIDER_PAYMENT_ID="mock_${PAYMENT_IDEMPOTENCY_KEY}"
# fi

# if [[ -z "$PROVIDER_PAYMENT_ID" ]]; then
#     echo "ERROR: Could not determine providerPaymentId for the mock webhook."
#     echo "The payment initiation response must include providerPaymentId or idempotencyKey,"
#     echo "or rerun with MOCK_PROVIDER_PAYMENT_ID=<actual-provider-payment-id>."
#     echo "Initiation response:"
#     echo "$PAYMENT_INITIATE_BODY"
#     exit 1
# fi

# WEBHOOK_EVENT_ID="ridex-test-success-${TIMESTAMP}-$(date +%s)-${RANDOM}"
# WEBHOOK_PAYLOAD="$(python3 - "$PROVIDER_PAYMENT_ID" "$PAYMENT_IDEMPOTENCY_KEY" "$WEBHOOK_EVENT_ID" <<'PY'
# import json
# import sys

# print(json.dumps({
#     "providerPaymentId": sys.argv[1],
#     "idempotencyKey": sys.argv[2],
#     "status": "SUCCESS",
#     "eventId": sys.argv[3],
#     "failureReason": None
# }))
# PY
# )"

# echo "Provider payment ID: $PROVIDER_PAYMENT_ID"
# echo "Webhook event ID: $WEBHOOK_EVENT_ID"

# echo "Sending mock SUCCESS webhook..."
# PAYMENT_WEBHOOK_RESPONSE=$(
#     curl -sS \
#         -w '\n%{http_code}' \
#         -X POST \
#         "$BASE_URL/api/v1/payments/webhooks/mock" \
#         -H "Content-Type: application/json" \
#         -H "X-Payment-Signature: mock-valid-signature" \
#         -d "$WEBHOOK_PAYLOAD"
# )

# PAYMENT_WEBHOOK_STATUS="$(echo "$PAYMENT_WEBHOOK_RESPONSE" | tail -n1)"
# PAYMENT_WEBHOOK_BODY="$(echo "$PAYMENT_WEBHOOK_RESPONSE" | sed '$d')"

# print_response "$PAYMENT_WEBHOOK_STATUS" "$PAYMENT_WEBHOOK_BODY"

# if [[ "$PAYMENT_WEBHOOK_STATUS" != 2* ]]; then
#     echo "ERROR: Mock payment SUCCESS webhook was rejected."
#     echo "Check that the payment attempt is PROCESSING and providerPaymentId matches."
#     exit 1
# fi

# echo "Mock payment SUCCESS webhook accepted."

# # ============================================================
# # 29. Wait for PAYMENT SUCCESS
# # ============================================================

# print_section "29. Waiting for PAYMENT SUCCESS"

# PAYMENT_SUCCESS=false

# for ((attempt=1; attempt<=30; attempt++)); do
#     PAYMENT_GET_RESPONSE=$(
#         curl -sS \
#             -w '\n%{http_code}' \
#             -X GET \
#             "$BASE_URL/api/v1/payments/trips/$TRIP_ID" \
#             -H "Authorization: Bearer $RIDER_TOKEN"
#     )

#     PAYMENT_GET_HTTP_STATUS="$(echo "$PAYMENT_GET_RESPONSE" | tail -n1)"
#     PAYMENT_BODY="$(echo "$PAYMENT_GET_RESPONSE" | sed '$d')"

#     if [[ "$PAYMENT_GET_HTTP_STATUS" == 2* ]]; then
#         PAYMENT_STATUS="$(
#             extract_json "$PAYMENT_BODY" status
#         )"

#         echo "Payment status: $PAYMENT_STATUS [$attempt/30]"

#         if [[ "$PAYMENT_STATUS" == "SUCCESS" ]]; then
#             PAYMENT_SUCCESS=true
#             break
#         fi

#         if [[ "$PAYMENT_STATUS" == "FAILED" ]]; then
#             echo "ERROR: Payment transitioned to FAILED."
#             echo "$PAYMENT_BODY"
#             exit 1
#         fi
#     else
#         echo "Payment lookup returned HTTP $PAYMENT_GET_HTTP_STATUS [$attempt/30]"
#     fi

#     sleep 1
# done

# if [[ "$PAYMENT_SUCCESS" != true ]]; then
#     echo
#     echo "ERROR: Payment did not reach SUCCESS."
#     echo
#     echo "Current payment response:"
#     echo "$PAYMENT_BODY"
#     echo
#     echo "If your MockPaymentProvider requires an explicit webhook,"
#     echo "the webhook contract/signature implementation must be added"
#     echo "to this script before the payment flow can be automated."
#     exit 1
# fi

# echo
# echo "Payment succeeded."


# # ============================================================
# # 30. Verify TRIP PAYMENT PROJECTION (WITH RETRIES)
# # ============================================================

# print_section "30. Verifying TRIP PAYMENT PROJECTION"

# MAX_RETRIES=15
# RETRY_INTERVAL=2
# PROJECTION_VERIFIED=false

# for ((attempt = 1; attempt <= MAX_RETRIES; attempt++)); do

#     echo
#     echo "Attempt $attempt/$MAX_RETRIES: Checking Trip payment projection..."

#     TRIP_PAYMENT_RESPONSE=$(
#         curl -sS \
#             -w '\n%{http_code}' \
#             -X GET \
#             "$BASE_URL/api/v1/trips/$TRIP_ID/payment" \
#             -H "Authorization: Bearer $RIDER_TOKEN"
#     )

#     TRIP_PAYMENT_HTTP_STATUS="$(echo "$TRIP_PAYMENT_RESPONSE" | tail -n1)"
#     TRIP_PAYMENT_BODY="$(echo "$TRIP_PAYMENT_RESPONSE" | sed '$d')"

#     print_response \
#         "$TRIP_PAYMENT_HTTP_STATUS" \
#         "$TRIP_PAYMENT_BODY"

#     if [[ "$TRIP_PAYMENT_HTTP_STATUS" == 2* ]]; then

#         TRIP_PAYMENT_ID="$(
#             extract_json "$TRIP_PAYMENT_BODY" paymentId
#         )"

#         TRIP_PAYMENT_STATUS="$(
#             extract_json "$TRIP_PAYMENT_BODY" status
#         )"

#         TRIP_PAYMENT_AMOUNT="$(
#             extract_json "$TRIP_PAYMENT_BODY" amount
#         )"

#         # Verify that the projection refers to the expected payment.
#         if [[ "$TRIP_PAYMENT_ID" != "$PAYMENT_ID" ]]; then
#             echo "ERROR: Trip payment projection paymentId does not match Payment Service."
#             echo "Payment Service: $PAYMENT_ID"
#             echo "Trip projection: $TRIP_PAYMENT_ID"
#             exit 1
#         fi

#         # SUCCESS may arrive asynchronously through Kafka.
#         if [[ "$TRIP_PAYMENT_STATUS" == "SUCCESS" ]]; then
#             PROJECTION_VERIFIED=true
#             break
#         fi

#         echo "Projection status is '$TRIP_PAYMENT_STATUS'; waiting for SUCCESS..."

#     else
#         echo "Projection request returned HTTP $TRIP_PAYMENT_HTTP_STATUS; retrying..."
#     fi

#     if (( attempt < MAX_RETRIES )); then
#         sleep "$RETRY_INTERVAL"
#     fi
# done

# if [[ "$PROJECTION_VERIFIED" != true ]]; then
#     echo "ERROR: Trip payment projection did not reach SUCCESS within $((MAX_RETRIES * RETRY_INTERVAL)) seconds."
#     echo "Last HTTP status: $TRIP_PAYMENT_HTTP_STATUS"
#     echo "Last projection status: ${TRIP_PAYMENT_STATUS:-UNKNOWN}"
#     echo "Payment ID: $PAYMENT_ID"
#     exit 1
# fi

# echo
# echo "Trip payment projection verified."
# echo "Payment ID : $TRIP_PAYMENT_ID"
# echo "Amount     : $TRIP_PAYMENT_AMOUNT"
# echo "Status     : $TRIP_PAYMENT_STATUS"

# # ============================================================
# # 31. FINAL TRIP VERIFICATION
# # ============================================================

# print_section "31. Final TRIP Verification"

# FINAL_TRIP_RESPONSE=$(
#     curl -sS \
#         -w '\n%{http_code}' \
#         -X GET \
#         "$BASE_URL/api/v1/trips/$TRIP_ID" \
#         -H "Authorization: Bearer $RIDER_TOKEN"
# )

# FINAL_TRIP_HTTP_STATUS="$(echo "$FINAL_TRIP_RESPONSE" | tail -n1)"
# FINAL_TRIP_BODY="$(echo "$FINAL_TRIP_RESPONSE" | sed '$d')"

# print_response \
#     "$FINAL_TRIP_HTTP_STATUS" \
#     "$FINAL_TRIP_BODY"

# if [[ "$FINAL_TRIP_HTTP_STATUS" != 2* ]]; then
#     echo "ERROR: Final trip lookup failed."
#     exit 1
# fi

# FINAL_TRIP_STATUS="$(
#     extract_json "$FINAL_TRIP_BODY" status
# )"

# FINAL_DRIVER_ID="$(
#     extract_json "$FINAL_TRIP_BODY" driverId
# )"

# if [[ "$FINAL_TRIP_STATUS" != "TRIP_COMPLETED" ]]; then
#     echo "ERROR: Final trip status is $FINAL_TRIP_STATUS."
#     exit 1
# fi

# if [[ "$FINAL_DRIVER_ID" != "$DRIVER_ID" ]]; then
#     echo "ERROR: Final trip driver does not match test driver."
#     echo "Expected: $DRIVER_ID"
#     echo "Actual  : $FINAL_DRIVER_ID"
#     exit 1
# fi

# echo
# echo "Final trip verification passed."


# ============================================================
# 28. Open Razorpay Checkout
# ============================================================

print_section "28. Opening RAZORPAY CHECKOUT"

PAYMENT_ATTEMPT_ID="$(extract_json "$PAYMENT_INITIATE_BODY" attemptId)"
PROVIDER_ORDER_ID="$(extract_json "$PAYMENT_INITIATE_BODY" providerOrderId)"
RAZORPAY_KEY_ID="$(extract_json "$PAYMENT_INITIATE_BODY" keyId)"
RAZORPAY_AMOUNT_PAISE="$(extract_json "$PAYMENT_INITIATE_BODY" amountPaise)"
RAZORPAY_CURRENCY="$(extract_json "$PAYMENT_INITIATE_BODY" currency)"
PAYMENT_PROVIDER="$(extract_json "$PAYMENT_INITIATE_BODY" provider)"

if [[ "$PAYMENT_PROVIDER" != "razorpay" ]]; then
    echo "ERROR: Expected Razorpay provider."
    exit 1
fi

for required_value in \
    "$PAYMENT_ATTEMPT_ID" \
    "$PROVIDER_ORDER_ID" \
    "$RAZORPAY_KEY_ID" \
    "$RAZORPAY_AMOUNT_PAISE" \
    "$RAZORPAY_CURRENCY"; do

    if [[ -z "$required_value" ]]; then
        echo "ERROR: Missing Razorpay checkout field."
        exit 1
    fi
done

echo "Payment ID       : $PAYMENT_ID"
echo "Attempt ID       : $PAYMENT_ATTEMPT_ID"
echo "Razorpay Order ID: $PROVIDER_ORDER_ID"
echo "Amount           : $RAZORPAY_AMOUNT_PAISE paise"
echo "Currency         : $RAZORPAY_CURRENCY"

CHECKOUT_RESULT_FILE="$TEST_DOCUMENT_DIR/razorpay-checkout-result.json"
CHECKOUT_BRIDGE_LOG="$TEST_DOCUMENT_DIR/checkout-bridge.log"
CHECKOUT_BRIDGE_PORT="${CHECKOUT_BRIDGE_PORT:-8765}"

python3 "$SCRIPT_DIR/razorpay_checkout_bridge.py" \
    --port "$CHECKOUT_BRIDGE_PORT" \
    --result-file "$CHECKOUT_RESULT_FILE" \
    >"$CHECKOUT_BRIDGE_LOG" 2>&1 &

CHECKOUT_BRIDGE_PID=$!

BRIDGE_READY=false

for ((attempt=1; attempt<=20; attempt++)); do
    if curl -fsS \
        "http://127.0.0.1:$CHECKOUT_BRIDGE_PORT/health" \
        >/dev/null 2>&1; then

        BRIDGE_READY=true
        break
    fi

    sleep 0.5
done

if [[ "$BRIDGE_READY" != true ]]; then
    echo "ERROR: Checkout bridge did not start."
    cat "$CHECKOUT_BRIDGE_LOG"
    exit 1
fi

CHECKOUT_URL="http://127.0.0.1:${CHECKOUT_BRIDGE_PORT}/?keyId=${RAZORPAY_KEY_ID}&orderId=${PROVIDER_ORDER_ID}&amount=${RAZORPAY_AMOUNT_PAISE}&currency=${RAZORPAY_CURRENCY}"

echo
echo "Opening Razorpay Checkout in your browser..."

if command -v open >/dev/null 2>&1; then
    open "$CHECKOUT_URL" >/dev/null 2>&1 || true
elif command -v xdg-open >/dev/null 2>&1; then
    xdg-open "$CHECKOUT_URL" >/dev/null 2>&1 || true
else
    echo "Open this URL manually:"
    echo "$CHECKOUT_URL"
fi

echo
echo "Complete the Razorpay TEST payment in the browser."
echo "Waiting for checkout response..."

CHECKOUT_RECEIVED=false

for ((attempt=1; attempt<=180; attempt++)); do
    if [[ -s "$CHECKOUT_RESULT_FILE" ]]; then
        CHECKOUT_RECEIVED=true
        break
    fi

    sleep 1
done

if [[ "$CHECKOUT_RECEIVED" != true ]]; then
    echo "ERROR: Timed out waiting for Razorpay Checkout."
    exit 1
fi

CHECKOUT_RESULT="$(cat "$CHECKOUT_RESULT_FILE")"

CHECKOUT_STATUS="$(extract_json "$CHECKOUT_RESULT" checkoutStatus)"

if [[ "$CHECKOUT_STATUS" == "DISMISSED" ]]; then
    echo "ERROR: Razorpay Checkout was dismissed."
    exit 1
fi

PROVIDER_PAYMENT_ID="$(extract_json "$CHECKOUT_RESULT" razorpay_payment_id)"
CHECKOUT_ORDER_ID="$(extract_json "$CHECKOUT_RESULT" razorpay_order_id)"
RAZORPAY_SIGNATURE="$(extract_json "$CHECKOUT_RESULT" razorpay_signature)"

if [[ -z "$PROVIDER_PAYMENT_ID" ||
      -z "$CHECKOUT_ORDER_ID" ||
      -z "$RAZORPAY_SIGNATURE" ]]; then

    echo "ERROR: Incomplete Razorpay Checkout response."
    cat "$CHECKOUT_RESULT_FILE"
    exit 1
fi

if [[ "$CHECKOUT_ORDER_ID" != "$PROVIDER_ORDER_ID" ]]; then
    echo "ERROR: Checkout order ID does not match RideX order."
    exit 1
fi

echo
echo "Razorpay Checkout response received."
echo "Provider Payment ID: $PROVIDER_PAYMENT_ID"


# ============================================================
# 29. Verify Razorpay Checkout with RideX backend
# ============================================================

print_section "29. VERIFYING RAZORPAY CHECKOUT"

VERIFY_BODY="$(python3 - \
    "$PROVIDER_ORDER_ID" \
    "$PROVIDER_PAYMENT_ID" \
    "$RAZORPAY_SIGNATURE" <<'PY'
import json
import sys

print(json.dumps({
    "providerOrderId": sys.argv[1],
    "providerPaymentId": sys.argv[2],
    "signature": sys.argv[3]
}))
PY
)"

VERIFY_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X POST \
        "$BASE_URL/api/v1/payments/$PAYMENT_ID/attempts/$PAYMENT_ATTEMPT_ID/verify" \
        -H "Authorization: Bearer $RIDER_TOKEN" \
        -H "Content-Type: application/json" \
        -d "$VERIFY_BODY"
)

VERIFY_HTTP_STATUS="$(echo "$VERIFY_RESPONSE" | tail -n1)"
VERIFY_BODY_RESPONSE="$(echo "$VERIFY_RESPONSE" | sed '$d')"

print_response "$VERIFY_HTTP_STATUS" "$VERIFY_BODY_RESPONSE"

if [[ "$VERIFY_HTTP_STATUS" == 2* ]]; then
    echo "Razorpay Checkout signature verification passed."
else
    echo "WARNING: Checkout verification returned HTTP $VERIFY_HTTP_STATUS."
    echo "We will still check whether the independently verified webhook"
    echo "has already finalized the payment."
fi


# ============================================================
# 30. Wait for PAYMENT SUCCESS through Razorpay webhook
# ============================================================

print_section "30. WAITING FOR PAYMENT SUCCESS"

PAYMENT_SUCCESS=false
PAYMENT_BODY=""

for ((attempt=1; attempt<=90; attempt++)); do

    PAYMENT_RESPONSE=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X GET \
            "$BASE_URL/api/v1/payments/trips/$TRIP_ID" \
            -H "Authorization: Bearer $RIDER_TOKEN"
    )

    PAYMENT_HTTP_STATUS="$(echo "$PAYMENT_RESPONSE" | tail -n1)"
    PAYMENT_BODY="$(echo "$PAYMENT_RESPONSE" | sed '$d')"

    if [[ "$PAYMENT_HTTP_STATUS" == 2* ]]; then

        PAYMENT_STATUS="$(extract_json "$PAYMENT_BODY" status)"

        echo "Payment status: $PAYMENT_STATUS [$attempt/90]"

        if [[ "$PAYMENT_STATUS" == "SUCCESS" ]]; then
            PAYMENT_SUCCESS=true
            break
        fi

        if [[ "$PAYMENT_STATUS" == "FAILED" ]]; then
            echo "ERROR: Payment transitioned to FAILED."
            echo "$PAYMENT_BODY"
            exit 1
        fi
    else
        echo "Payment lookup HTTP $PAYMENT_HTTP_STATUS [$attempt/90]"
    fi

    sleep 1
done

if [[ "$PAYMENT_SUCCESS" != true ]]; then
    echo
    echo "ERROR: Payment did not reach SUCCESS."
    echo "Last payment response:"
    echo "$PAYMENT_BODY"
    echo
    echo "Check:"
    echo "1. Razorpay webhook delivery logs."
    echo "2. ngrok inspection at http://127.0.0.1:4040"
    echo "3. Payment Service logs."
    echo "4. RAZORPAY_WEBHOOK_SECRET configuration."
    exit 1
fi

echo
echo "Payment successfully captured and confirmed by RideX."


# ============================================================
# 31. Verify TRIP PAYMENT PROJECTION
# ============================================================

print_section "31. VERIFYING TRIP PAYMENT PROJECTION"

MAX_RETRIES=30
RETRY_INTERVAL=2
PROJECTION_VERIFIED=false

TRIP_PAYMENT_HTTP_STATUS=""
TRIP_PAYMENT_BODY=""
TRIP_PAYMENT_ID=""
TRIP_PAYMENT_STATUS=""
TRIP_PAYMENT_AMOUNT=""

for ((attempt=1; attempt<=MAX_RETRIES; attempt++)); do

    TRIP_PAYMENT_RESPONSE=$(
        curl -sS \
            -w '\n%{http_code}' \
            -X GET \
            "$BASE_URL/api/v1/trips/$TRIP_ID/payment" \
            -H "Authorization: Bearer $RIDER_TOKEN"
    )

    TRIP_PAYMENT_HTTP_STATUS="$(echo "$TRIP_PAYMENT_RESPONSE" | tail -n1)"
    TRIP_PAYMENT_BODY="$(echo "$TRIP_PAYMENT_RESPONSE" | sed '$d')"

    if [[ "$TRIP_PAYMENT_HTTP_STATUS" == 2* ]]; then

        TRIP_PAYMENT_ID="$(extract_json "$TRIP_PAYMENT_BODY" paymentId)"
        TRIP_PAYMENT_STATUS="$(extract_json "$TRIP_PAYMENT_BODY" status)"
        TRIP_PAYMENT_AMOUNT="$(extract_json "$TRIP_PAYMENT_BODY" amount)"

        echo "Projection status: $TRIP_PAYMENT_STATUS [$attempt/$MAX_RETRIES]"

        if [[ "$TRIP_PAYMENT_ID" != "$PAYMENT_ID" ]]; then
            echo "ERROR: Payment ID in Trip projection does not match."
            exit 1
        fi

        if [[ "$TRIP_PAYMENT_STATUS" == "SUCCESS" ]]; then
            PROJECTION_VERIFIED=true
            break
        fi
    else
        echo "Projection HTTP $TRIP_PAYMENT_HTTP_STATUS [$attempt/$MAX_RETRIES]"
    fi

    sleep "$RETRY_INTERVAL"
done

if [[ "$PROJECTION_VERIFIED" != true ]]; then
    echo "ERROR: Trip payment projection did not reach SUCCESS."
    echo "$TRIP_PAYMENT_BODY"
    exit 1
fi

echo
echo "Trip payment projection verified."


# ============================================================
# 32. Final TRIP verification
# ============================================================

print_section "32. FINAL TRIP VERIFICATION"

FINAL_TRIP_RESPONSE=$(
    curl -sS \
        -w '\n%{http_code}' \
        -X GET \
        "$BASE_URL/api/v1/trips/$TRIP_ID" \
        -H "Authorization: Bearer $RIDER_TOKEN"
)

FINAL_TRIP_HTTP_STATUS="$(echo "$FINAL_TRIP_RESPONSE" | tail -n1)"
FINAL_TRIP_BODY="$(echo "$FINAL_TRIP_RESPONSE" | sed '$d')"

print_response "$FINAL_TRIP_HTTP_STATUS" "$FINAL_TRIP_BODY"

if [[ "$FINAL_TRIP_HTTP_STATUS" != 2* ]]; then
    echo "ERROR: Final trip lookup failed."
    exit 1
fi

FINAL_TRIP_STATUS="$(extract_json "$FINAL_TRIP_BODY" status)"
FINAL_DRIVER_ID="$(extract_json "$FINAL_TRIP_BODY" driverId)"

if [[ "$FINAL_TRIP_STATUS" != "TRIP_COMPLETED" ]]; then
    echo "ERROR: Final trip status is $FINAL_TRIP_STATUS."
    exit 1
fi

if [[ "$FINAL_DRIVER_ID" != "$DRIVER_ID" ]]; then
    echo "ERROR: Final trip driver does not match."
    exit 1
fi

echo "Final trip verification passed."


# ============================================================
# FINAL SUMMARY
# ============================================================

print_section "RideX TEST SUMMARY"

echo "Driver"
echo "  Email       : $DRIVER_EMAIL"
echo "  User ID     : ${DRIVER_USER_ID:-N/A}"
echo "  Driver ID   : $DRIVER_ID"
echo "  Application : $DRIVER_APPLICATION_ID"

echo
echo "Rider"
echo "  Email       : $RIDER_EMAIL"
echo "  User ID     : ${RIDER_USER_ID:-N/A}"

echo
echo "Trip"
echo "  Trip ID     : $TRIP_ID"
echo "  Status      : $FINAL_TRIP_STATUS"
echo "  Driver ID   : $FINAL_DRIVER_ID"

echo
echo "Fare"
echo "  Total       : $FARE_TOTAL"

echo
echo "Payment"
echo "  Payment ID  : $PAYMENT_ID"
echo "  Attempt ID  : $PAYMENT_ATTEMPT_ID"
echo "  Order ID    : $PROVIDER_ORDER_ID"
echo "  Provider ID : $PROVIDER_PAYMENT_ID"
echo "  Amount      : $TRIP_PAYMENT_AMOUNT"
echo "  Status      : $PAYMENT_STATUS"

echo
echo "Coordinates"
echo "  Pickup      : $PICKUP_LAT, $PICKUP_LON"
echo "  Dropoff     : $DROPOFF_LAT, $DROPOFF_LON"

echo
echo "============================================================"
echo "RideX end-to-end test completed successfully."
echo "============================================================"
