#!/usr/bin/env python3
"""Static regression checks for mandatory requester incident coordinates."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATION = ROOT / "supabase/migrations/20261209010000_requester_incident_location_pin_required.sql"
SQL = MIGRATION.read_text().lower()
FUNCTION = SQL.split("as $function$", 1)[1].split("$function$;", 1)[0]

checks = {
    "the current versioned create RPC is replaced": "create or replace function public.api_create_incident_v4(" in SQL,
    "both coordinates are required": "p_latitude is null or p_longitude is null" in FUNCTION,
    "the database insert trigger is installed for incident inserts and location/type updates": (
        "drop trigger if exists incidents_require_location_before_write on public.incidents" in SQL
        and "drop trigger if exists tacresq_require_incident_location on public.incidents" in SQL
        and "create trigger incidents_require_location_before_write" in SQL
        and "before insert or update of" in SQL
        and "latitude, longitude, accuracy_m, location_notes, location_recorded_at" in SQL
        and "location_source, type, description" in SQL
        and "on public.incidents" in SQL
        and "execute function public.tacresq_require_incident_location()" in SQL
    ),
    "the installed database trigger independently requires a pin": (
        "create or replace function public.tacresq_require_incident_location()" in SQL
        and "if tg_op = 'insert' then" in SQL
        and "landmark notes cannot replace coordinates" in SQL
    ),
    "the database trigger rejects removing an existing pin": (
        "old.latitude is not null or old.longitude is not null" in SQL
    ),
    "the database trigger validates coordinate ranges": (
        "new.latitude not between -90 and 90" in SQL
        and "new.longitude not between -180 and 180" in SQL
    ),
    "the database trigger validates source, timestamp, and manual-pin accuracy": all(
        text in SQL for text in (
            "new.location_source not in ('gps', 'manual')",
            "new.location_recorded_at is null",
            "new.location_source = 'manual' and new.accuracy_m is not null",
            "new.accuracy_m > 100000",
        )
    ),
    "the database trigger rejects stale and far-future capture timestamps": (
        "new.location_recorded_at > clock_timestamp() + interval '5 minutes'" in SQL
        and "new.location_recorded_at < clock_timestamp() - interval '15 minutes'" in SQL
    ),
    "historical pinless rows remain editable when location metadata is unchanged": (
        "old.latitude is not null or old.longitude is not null" in SQL
        and "location_metadata_changed boolean := tg_op = 'insert'" in SQL
    ),
    "latitude is range checked": "p_latitude between -90 and 90" in FUNCTION,
    "longitude is range checked": "p_longitude between -180 and 180" in FUNCTION,
    "the requester must be active and locked before submission": "account_status = 'active'" in FUNCTION and "for update" in FUNCTION,
    "only gps and manual location sources are accepted": "p_location_source not in ('gps', 'manual')" in FUNCTION,
    "the RPC requires a location timestamp before reserving an idempotency key": (
        "p_location_recorded_at is null" in FUNCTION
        and FUNCTION.index("p_location_recorded_at is null") < FUNCTION.index("insert into public.incident_submission_keys")
    ),
    "the RPC rejects stale and far-future capture timestamps before reserving an idempotency key": all(
        marker in FUNCTION for marker in (
            "p_location_recorded_at > clock_timestamp() + interval '5 minutes'",
            "p_location_recorded_at < clock_timestamp() - interval '15 minutes'",
        )
    ) and FUNCTION.index("p_location_recorded_at < clock_timestamp() - interval '15 minutes'") < FUNCTION.index("insert into public.incident_submission_keys"),
    "the RPC rejects manual pins with claimed GPS accuracy before reserving a key": (
        "p_location_source = 'manual' and p_accuracy_m is not null" in FUNCTION
        and FUNCTION.index("p_location_source = 'manual' and p_accuracy_m is not null") < FUNCTION.index("insert into public.incident_submission_keys")
    ),
    "the RPC bounds GPS accuracy and rejects non-finite values before reserving a key": (
        "p_accuracy_m > 100000" in FUNCTION
        and "p_accuracy_m::text in ('nan', 'infinity', '-infinity')" in FUNCTION
        and FUNCTION.index("p_accuracy_m > 100000") < FUNCTION.index("insert into public.incident_submission_keys")
    ),
    "landmark notes are explicitly not a coordinate substitute": "landmark notes cannot replace coordinates" in FUNCTION,
    "previously accepted idempotent retries are returned before new pin validation": FUNCTION.index("if saved_response is not null") < FUNCTION.index("if p_latitude is null"),
    "invalid new requests are rejected before idempotency keys are claimed": FUNCTION.index("p_latitude is null") < FUNCTION.index("insert into public.incident_submission_keys"),
    "new idempotency keys are inserted only after validation": "if not saved_key_found then" in FUNCTION and FUNCTION.index("p_latitude is null") < FUNCTION.index("if not saved_key_found then"),
    "idempotent payload fingerprint still includes coordinates and landmark notes": all(
        field in FUNCTION for field in ("'latitude', p_latitude", "'longitude', p_longitude", "'location_notes', nullif(trim(p_location_notes), '')")
    ),
    "identical retries still return the original response": "return saved_response" in FUNCTION and "set response_payload = saved_response" in FUNCTION,
    "every payload-fingerprint conflict maps to HTTP 409": FUNCTION.count("this request identifier is already tied to a different sos. start a new request.' using errcode = 'pt409'") == 2,
    "validation failures map to HTTP 422 and idempotency conflicts map to HTTP 409": (
        "using errcode = 'pt422'" in FUNCTION
        and "using errcode = 'pt409'" in FUNCTION
        and "when sqlstate '22023' then" in FUNCTION
    ),
    "only authenticated clients retain execute permission": (
        "revoke all on function public.api_create_incident_v4" in SQL
        and "from public, anon, service_role" in SQL
        and "to authenticated" in SQL
    ),
}


ACL_MIGRATION = ROOT / "supabase/migrations/20261126100000_revoke_incident_trigger_function_client_execute.sql"
ACL_SQL = ACL_MIGRATION.read_text().lower()
assert ACL_MIGRATION.name < MIGRATION.name, "Trigger-function ACL hardening must precede the pin-required migration"
assert "revoke all on function public.tacresq_require_incident_location()" in ACL_SQL
assert "from public, anon, authenticated, service_role" in ACL_SQL
assert "grant execute on function public.tacresq_require_incident_location()" not in SQL

failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(f"{'PASS' if ok else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} requester location-pin check(s) failed")
print(f"Requester location-pin contract OK: {len(checks)} checks.")
