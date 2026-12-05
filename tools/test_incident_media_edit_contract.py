"""Guard requester media edit authorization, quota, retention, and client integration contracts."""
from pathlib import Path

migration = Path("supabase/migrations/20261205210000_requester_pending_incident_media_edits.sql").read_text()
foundation = Path("supabase/migrations/20261205160000_incident_request_media_foundation.sql").read_text()
active_upload = Path("supabase/migrations/20261205190000_allow_incident_media_uploads_during_active_incidents.sql").read_text()

required = (
    "private.incident_media_edit_upload_reservations",
    "private.incident_media_edit_events",
    "public.api_reserve_incident_media_edit_upload",
    "public.api_finalize_incident_media_edit_upload",
    "public.api_remove_incident_media_attachment",
    "CREATE OR REPLACE FUNCTION public.api_reserve_incident_media_upload",
    "v_used_count >= 5",
    "p_mime_type IS NULL",
    "Attachment changes save immediately.",
    "Close editor",
    "i.status = 'pending'",
    "NOT EXISTS (",
    "FROM public.incident_assignments a",
    "p_replaces_attachment_id",
    "v_effective_count >= 5",
    "removed_at = now()",
    "replaced_by_attachment_id",
    "consumed_at = now()",
    "incident_media_edit_events",
    "removed_at IS NULL",
    "a.storage_path = name",
    "private.tacresq_auth_can_access_incident_media(a.incident_id)",
)
missing = [item for item in required if item not in migration]
if "i.status IN ('pending', 'assigned', 'en_route', 'on_scene', 'transporting')" not in active_upload:
    missing.append("existing active-incident initial-upload continuity remains present")
if "api_reserve_incident_media_upload" not in foundation:
    missing.append("existing initial upload reservation remains present")
if "DELETE FROM storage.objects" in migration.upper():
    missing.append("migration must not introduce storage object deletion")
if r"\\." in migration:
    missing.append("SQL media object-path regex must use a single escaped literal dot")
runtime = Path("tools/test_incident_request_media_storage_policies.sql").read_text()
for item in (
    "api_reserve_incident_media_edit_upload",
    "api_finalize_incident_media_edit_upload",
    "api_remove_incident_media_attachment",
    "Requester media edits must be rejected after assignment",
    "Requester media replacement did not finalize",
    "Soft-removed media must no longer be readable through Storage",
    "Soft-removed and unfinalized media objects must be retained privately for controlled retention",
    "An unfinalized assignment-race upload must not be readable through Storage",
    "Media edit finalization must be rejected if dispatch assigns the incident during upload",
    "Replacement reservation retry must remain idempotent after finalization",
    "Initial reservations must count in-flight edit uploads against the shared five-file ceiling",
    "Requester edit reservations must count in-flight initial uploads against the shared five-file ceiling",
):
    if item not in runtime:
        missing.append("runtime SQL coverage missing: " + item)
lifecycle = Path("tools/test_account_lifecycle_foundation.sql").read_text()
for item in (
    "api_reserve_incident_media_edit_upload",
    "api_finalize_incident_media_edit_upload",
    "api_remove_incident_media_attachment",
    "Suspended requester unexpectedly reserved an incident media edit upload",
    "Suspended requester unexpectedly finalized an incident media edit upload",
    "Suspended requester unexpectedly removed an incident media attachment",
):
    if item not in lifecycle:
        missing.append("suspended-account runtime coverage missing: " + item)
if missing:
    raise SystemExit("Incident media edit security contract failed: " + ", ".join(missing))
print(f"Incident media edit security contract passed: {len(required) + 3} checks.")
