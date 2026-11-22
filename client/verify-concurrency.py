
#!/usr/bin/env python3

import json
import sys
from collections import defaultdict
from pathlib import Path


def extract_json(line, marker):
    if marker not in line:
        return None

    raw = line.split(marker, 1)[1]

    start = raw.find("{")
    end = raw.rfind("}")

    if start == -1 or end == -1 or end < start:
        return None

    try:
        return json.loads(raw[start:end + 1])
    except json.JSONDecodeError:
        return None


if len(sys.argv) != 2:
    print("Usage: python3 verify-concurrency.py <k6-output.log>")
    sys.exit(2)

path = Path(sys.argv[1])

if not path.exists():
    print(f"Log not found: {path}")
    sys.exit(2)

meta = None
results = []

for line in path.read_text(errors="replace").splitlines():

    parsed_meta = extract_json(line, "RIDEX_RUN_META ")

    if parsed_meta:
        meta = parsed_meta

    parsed_result = extract_json(line, "RIDEX_RESULT ")

    if parsed_result:
        results.append(parsed_result)


if not meta:
    print("FAIL: run metadata was not found in k6 output.")
    sys.exit(1)


driver_ids = set(str(x) for x in meta.get("drivers", []))

created = [
    r for r in results
    if r.get("tripId")
]

failed = [
    r for r in results
    if r.get("status") == "CREATE_FAILED"
]

pending = [
    r for r in created
    if not r.get("driverId")
]

assigned_by_driver = defaultdict(list)

for result in created:
    driver_id = result.get("driverId")

    if driver_id:
        assigned_by_driver[str(driver_id)].append(result)


duplicates = {
    driver: trips
    for driver, trips in assigned_by_driver.items()
    if len(trips) > 1
}

unexpected = {
    driver: trips
    for driver, trips in assigned_by_driver.items()
    if driver not in driver_ids
}


print("\n=== RideX Multi-driver Concurrency Verification ===")

print(f"Prepared drivers:       {len(driver_ids)}")
print(f"Trip requests created:  {len(created)}")
print(f"Trip creation failures: {len(failed)}")
print(f"Trips assigned:         {sum(len(v) for v in assigned_by_driver.values())}")
print(f"Trips pending:          {len(pending)}")
print(f"Distinct assigned IDs:  {len(assigned_by_driver)}")
print(f"Duplicate driver IDs:   {len(duplicates)}")
print(f"Unexpected driver IDs:  {len(unexpected)}")

for driver, trips in duplicates.items():
    print(f"\nFAIL: Driver assigned multiple trips: {driver}")

    for trip in trips:
        print(f"  Trip: {trip.get('tripId')}")

for driver in unexpected:
    print(f"\nFAIL: Unexpected driver assignment: {driver}")

for trip in pending:
    print(
        f"PENDING: trip={trip.get('tripId')} "
        f"status={trip.get('status')}"
    )


if not created:
    print("\nFAIL: No successful trip creations were found.")
    sys.exit(1)

if failed or duplicates or unexpected:
    print("\nFAIL: Concurrency invariant violated.")
    sys.exit(1)

if len(results) != int(meta.get("riderCount", 0)):
    print(
        f"\nWARNING: Expected {meta.get('riderCount')} results, "
        f"but parsed {len(results)}."
    )

print("\nPASS: No duplicate driver assignments observed.")

if pending:
    print(
        "NOTE: Some trips remain pending. "
        "Investigate matching capacity and event processing."
    )
