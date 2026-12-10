#!/usr/bin/env python3
"""Source contract for the fail-closed Supabase Storage bucket inventory."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
inventory = (ROOT / "tools/check_storage_bucket_inventory.sql").read_text(encoding="utf-8").lower()
storage_test = (ROOT / "tools/test_incident_chat_storage_policies.sql").read_text(encoding="utf-8").lower()
policy_migration = (ROOT / "supabase/migrations/20261125020840_account_lifecycle_chat_idempotency_guards.sql").read_text(encoding="utf-8").lower()
offline_map_migration = (ROOT / "supabase/migrations/20261210120000_tacresq_offline_map_package_storage.sql").read_text(encoding="utf-8").lower()
offline_map_test = (ROOT / "tools/test_offline_map_package_storage.sql").read_text(encoding="utf-8").lower()

# A new bucket must fail the release contract until its ownership, policy,
# retention, and suspended-session behavior are explicitly reviewed.
assert "from storage.buckets" in inventory
assert "where id not in ('incident-chat-attachments', 'incident-request-media', 'tacresq-map-packages')" in inventory
assert "unreviewed storage bucket(s) detected" in inventory
assert "expected the reviewed private storage buckets" in inventory
assert "incident-request-media" in inventory
assert "tacresq-map-packages" in inventory

# The reviewed bucket is private and bounded to the MIME types/size the app
# currently supports. Do not weaken the check to a bucket-name-only assertion.
assert "public is false" in inventory
assert "file_size_limit = 5242880" in inventory
assert "image/jpeg" in inventory and "image/png" in inventory and "image/webp" in inventory

# Both object operations must remain explicitly inventoried and tied to
# current active profile + incident membership authorization.
for policy in (
    "tacresq_incident_chat_attachment_insert",
    "tacresq_incident_chat_attachment_read",
    "tacresq_incident_request_media_insert",
    "tacresq_incident_request_media_read",
    "tacresq_offline_map_package_read",
):
    assert policy in inventory, f"Missing reviewed Storage object policy: {policy}"
assert "tacresq_auth_profile_id" in inventory
assert "tacresq_actor_role" in inventory
assert "allow_only_operation" in inventory
assert "object.get_authenticated" in inventory
assert "valhalla-support" in inventory
assert "tacresq_auth_can_access_incident_chat" in inventory
assert "pg_get_expr(pol.polwithcheck" in inventory
assert "pg_get_expr(pol.polqual" in inventory

# The runtime SQL test must exercise suspended-session denial for both reads
# and writes, not only inspect policy text.
for marker in (
    "suspended",
    "upload",
    "download",
    "incident-chat-attachments",
):
    assert marker in storage_test, f"Storage replay test lacks {marker!r} coverage"
for marker in (
    "tacresq-map-packages",
    "public is false",
    "52428800",
    "application/json",
    "application/zip",
    "application/x-tar",
    "object.get_authenticated",
    "private.tacresq_auth_profile_id()",
    "private.tacresq_actor_role()",
    "requester",
    "responder",
    "driver",
    "dispatcher",
    "tacloban/manifest.json",
    "valhalla-support",
):
    assert marker in offline_map_migration, f"Offline map migration lacks {marker!r}"
for marker in ("suspended", "admin", "object.get_authenticated", "object.list", "tacresq-map-packages", "tacloban/manifest.json"):
    assert marker in offline_map_test, f"Offline map Storage test lacks {marker!r}"
assert "drop policy if exists tacresq_offline_map_package_read" in offline_map_migration
assert "on conflict (id) do nothing" in offline_map_migration
assert "for select" in offline_map_migration
assert "to authenticated" in offline_map_migration
assert "for insert" not in offline_map_migration
assert "for update" not in offline_map_migration
assert "for delete" not in offline_map_migration

media_test = (ROOT / "tools/test_incident_request_media_storage_policies.sql").read_text(encoding="utf-8").lower()
for marker in ("suspended", "upload", "download", "incident-request-media", "api_finalize_incident_media_upload"):
    assert marker in media_test, f"Requester media replay test lacks {marker!r} coverage"

# Active-aware chat helpers are part of the effective Storage policy boundary.
assert "tacresq_auth_profile_id" in policy_migration
assert policy_migration.count("tacresq_auth_profile_id") >= 2, (
    "Chat idempotency paths must resolve the caller through the active-profile identity helper."
)

# Inventory output must not disclose object paths or signed URLs.
assert "metadata-only report" in inventory
assert "signed urls" in inventory
assert "object paths" in inventory

# Numeric-only, bounded size metadata can be cast safely; all other values
# contribute zero to the metadata-only aggregate.
assert "when o.metadata->>'size' ~ '^[0-9]{1,18}$'" in inventory
assert "then (o.metadata->>'size')::bigint" in inventory
assert "else 0" in inventory
assert "end), 0) as declared_object_bytes" in inventory
assert "left join storage.objects o on o.bucket_id = b.id" in inventory

# Pin each reviewed policy's operation and authenticated-only audience.
assert "pol.polcmd = 'a'" in inventory
assert "pol.polcmd = 'r'" in inventory
assert "pol.polpermissive is true" in inventory
assert "pol.polroles = array['authenticated'::regrole::oid]" in inventory

# Extra permissive policies for PUBLIC or authenticated clients can widen
# access even if the reviewed policies remain present; keep the fail-closed
# policy-expansion check in the inventory.
assert "unexpected_client_policies" in inventory
assert "pol.polcmd in ('*', 'r', 'a', 'w')" in inventory
assert "0 = any(pol.polroles)" in inventory
assert "'authenticated'::regrole::oid = any(pol.polroles)" in inventory
assert "unreviewed permissive storage client policy(ies) detected" in inventory

print("Supabase Storage bucket and requester media inventory contract passed.")
