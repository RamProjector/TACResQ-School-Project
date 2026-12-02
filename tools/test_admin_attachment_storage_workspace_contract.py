from pathlib import Path
import re

console = Path("backend/web/src/pages/AdminConsole.tsx").read_text()
console_styles = Path("backend/web/src/pages/AdminConsole.css").read_text()
inventory = Path("backend/web/src/components/AdminAttachmentInventory.tsx").read_text()
inventory_styles = Path("backend/web/src/components/AdminAttachmentInventory.css").read_text()
client = Path("backend/web/src/lib/supabase.ts").read_text()
inventory_sql = Path("supabase/migrations/20261130230000_admin_attachment_inventory_rpc.sql").read_text()
upload_sql = Path("supabase/migrations/20261130235000_admin_incident_chat_upload_telemetry.sql").read_text()
deletion_sql = Path("supabase/migrations/20261201010000_admin_incident_chat_deletion_telemetry.sql").read_text()
download_sql = Path("supabase/migrations/20261201070000_admin_incident_chat_download_telemetry.sql").read_text()

# The attachment workspace is nested in the Data & continuity route and is
# backed by the dedicated protected live inventory component.
assert 'type AdminSection = "overview" | "users" | "security" | "analytics" | "audit" | "recovery" | "settings" | "help";' in console
assert 'type AdminContinuityPage = "recovery" | "attachments";' in console
assert '{ id: "recovery", label: "Data & continuity", icon: HardDrive }' in console
assert 'continuityPage === "attachments"' in console
assert 'id="admin-attachment-title"' in console
assert 'if (route === "attachments") return "recovery";' in console
assert 'import AdminAttachmentInventory from "@/components/AdminAttachmentInventory";' in console
assert "<AdminAttachmentInventory />" in console
assert "PRIVATE INCIDENT MEDIA" in console
assert "This Admin workspace is not a media browser." in console

# Live inventory UI: bucket configuration, policy drift, object/reference
# aggregates, reservation consistency, and independently bounded telemetry.
for marker in (
    'getAdminAttachmentInventory()',
    'getAdminIncidentChatUploadEventsPage(10, pageIndex * 10)',
    '</>\n      )}\n\n      <section className="admin-attachment-live__uploads"',
    'getAdminIncidentChatDeletionEventsPage(10, pageIndex * 10)',
    "Live attachment inventory could not be loaded.",
    "Trusted upload telemetry could not be loaded.",
    "Trusted deletion telemetry could not be loaded.",
    "Trusted download telemetry could not be loaded.",
    "Verified attachment download responses",
    "server-computed SHA-256 receipts",
    "not proof the client received or opened it",
    "Private bucket present",
    "Public bucket detected",
    "Stored objects",
    "Referenced objects",
    "Unreferenced objects",
    "Pending uploads",
    "Unreserved orphan candidates",
    "Messages missing objects",
    "Reservation records",
    "Reservation warning signals",
    "Storage policy contract",
    "Unexpected client policies",
    "Additional Storage buckets",
    "Configured maximum",
    "Allowed MIME types",
    "Versioning",
    "Lifecycle configuration",
    "Path ownership mismatches",
    "Message metadata mismatches",
    "Reservation metadata mismatches",
    "Invalid object path shapes",
    "Missing / invalid sizes",
    "Over-limit objects",
    "Unsupported MIME metadata",
    "Successful upload events",
    "Storage object deletion events",
    "uploadPageIndex",
    "deletionPageIndex",
    "downloadPageIndex",
    "aria-label=\"Upload event pages\"",
    "aria-label=\"Deletion event pages\"",
    "aria-label=\"Download response pages\"",
    "uploadRequestRef",
    "deletionRequestRef",
    "downloadRequestRef",
    "requestId !== uploadRequestRef.current",
    "requestId !== deletionRequestRef.current",
    "requestId !== downloadRequestRef.current",
    "setUploadPageIndex(lastPage)",
    "setDeletionPageIndex(lastPage)",
    "setDownloadPageIndex(lastPage)",
    "does not download or hash object bytes",
    "They do not identify the deleted object path",
):
    assert marker in inventory, f"Missing live attachment inventory capability: {marker}"

# Byte totals are decimal text because PostgreSQL bigint can exceed the
# JavaScript safe-integer range. Keep parsing exact and reject malformed input
# without accidentally escaping the digit matcher itself.
assert "if (!/^-?" + chr(92) + "d+$/.test(value))" in inventory
assert 'amount = BigInt(value)' in inventory
assert 'Number(value)' not in inventory
assert '(amount * 10n + divisor / 2n) / divisor' in inventory

# The component must not expose file browsing, signed URLs, object paths,
# download controls, destructive cleanup, or policy mutation.
for forbidden in (
    "createSignedUrl(",
    "download(",
    "Delete orphaned objects",
    "Clean up storage",
    "Enable reservation enforcement",
    "object_path",
    "attachment_path",
    "signed_url",
):
    assert forbidden not in inventory, f"Unapproved attachment data/action exposed: {forbidden}"

# The browser uses only the three named RPC readers and validates their
# bounded, typed response contracts before rendering any metadata.
assert client.count("data.events.length !== Math.min(limit, Math.max(0, (data.total_count as number) - offset))") == 3
assert client.count('raw.actor_name.trim() !== raw.actor_name || raw.actor_name.length < 1 || raw.actor_name.length > 200') == 3

for marker in (
    'rpc("api_admin_incident_chat_attachment_inventory")',
    'rpc("api_admin_list_incident_chat_upload_events"',
    'rpc("api_admin_list_incident_chat_deletion_events"',
    'rpc("api_admin_list_incident_chat_download_events"',
    "api_admin_list_incident_chat_download_events: { Args: { p_limit: number; p_offset: number }; Returns: AdminAttachmentDownloadEventsPage }",
    'inventory_semantics !== "live_metadata_aggregate_not_byte_integrity_verified"',
    'telemetry_semantics !== "successful_storage_object_insert_metadata_only_not_download_or_byte_integrity"',
    'telemetry_semantics !== "storage_object_delete_metadata_only_not_download_or_byte_integrity"',
    'telemetry_semantics !== "verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt"',
    "p_limit: limit, p_offset: offset",
    "data.events.length !== Math.min(limit, Math.max(0, (data.total_count as number) - offset))",
    "raw.bucket_id !== \"incident-chat-attachments\"",
):
    assert marker in client, f"Missing typed attachment RPC client contract: {marker}"

# Inventory RPC is an MFA-gated, stable read-only aggregate. Its result must
# not contain object names, paths, reservation IDs, message content or bytes.
for marker in (
    "STABLE",
    "SECURITY DEFINER",
    "SET search_path = pg_catalog",
    "PERFORM private.tacresq_require_admin_mfa();",
    "FROM storage.objects o",
    "FROM public.incident_messages m",
    "FROM private.incident_chat_upload_reservations r",
    "'inventory_semantics', 'live_metadata_aggregate_not_byte_integrity_verified'",
    "REVOKE ALL ON FUNCTION public.api_admin_incident_chat_attachment_inventory()",
    "GRANT EXECUTE ON FUNCTION public.api_admin_incident_chat_attachment_inventory()",
):
    assert marker in inventory_sql, f"Missing protected inventory SQL contract: {marker}"
inventory_body = inventory_sql.split("AS $function$", 1)[1].split("$function$;", 1)[0]
for forbidden in (
    "'object_path'",
    "'attachment_path'",
    "'signed_url'",
    "'message_content'",
    "'coordinates'",
    "INSERT INTO",
    "UPDATE ",
    "DELETE FROM",
):
    assert forbidden.lower() not in inventory_body.lower(), (
        f"Inventory RPC must not expose or mutate attachment data: {forbidden}"
    )

# Upload/deletion telemetry stores metadata only, is append-only, and records
# Storage events at the database boundary. Reader RPCs enforce Admin MFA and
# hard bounds; telemetry failure is explicitly non-blocking and may be lossy.
for migration, table, trigger, function, semantics in (
    (upload_sql, "incident_chat_upload_events", "AFTER INSERT ON storage.objects",
     "api_admin_list_incident_chat_upload_events", "successful_storage_object_insert_metadata_only_not_download_or_byte_integrity"),
    (deletion_sql, "incident_chat_deletion_events", "AFTER DELETE ON storage.objects",
     "api_admin_list_incident_chat_deletion_events", "storage_object_delete_metadata_only_not_download_or_byte_integrity"),
):
    assert f"CREATE TABLE public.{table}" in migration
    assert "ENABLE ROW LEVEL SECURITY" in migration
    assert "REVOKE ALL PRIVILEGES ON TABLE public." + table in migration
    assert "immutable" in migration.lower()
    assert trigger in migration
    assert f"CREATE OR REPLACE FUNCTION public.{function}" in migration
    reader_body = migration.split(f"CREATE OR REPLACE FUNCTION public.{function}", 1)[1].split("$function$;", 1)[0]
    assert "PERFORM private.tacresq_require_admin_mfa();" in reader_body
    assert "NOT BETWEEN 1 AND 100" in reader_body
    assert "NOT BETWEEN 0 AND 100000" in reader_body
    assert semantics in reader_body
    assert "object_path" not in reader_body
    assert "signed_url" not in reader_body
    assert "RAISE WARNING" in migration and "WHEN OTHERS" in migration

# Download telemetry is a distinct, append-only trusted Edge Function source.
# The Admin reader is MFA-gated and reports a server-prepared response digest,
# not proof of client receipt or a general-purpose media download capability.
for marker in (
    "CREATE TABLE public.incident_chat_download_events",
    "auth_session_id uuid NOT NULL",
    "content_sha256 text NOT NULL",
    "ALTER TABLE public.incident_chat_download_events ENABLE ROW LEVEL SECURITY",
    "REVOKE ALL PRIVILEGES ON TABLE public.incident_chat_download_events",
    "GRANT INSERT ON TABLE public.incident_chat_download_events TO service_role",
    "CREATE TRIGGER incident_chat_download_events_immutable",
    "BEFORE UPDATE OR DELETE ON public.incident_chat_download_events",
    "CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_download_events",
    "PERFORM private.tacresq_require_admin_mfa();",
    "NOT BETWEEN 1 AND 100",
    "NOT BETWEEN 0 AND 100000",
    "'telemetry_semantics', 'verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt'",
    "REVOKE ALL ON FUNCTION public.api_admin_list_incident_chat_download_events(integer, integer)",
    "GRANT EXECUTE ON FUNCTION public.api_admin_list_incident_chat_download_events(integer, integer)",
):
    assert marker in download_sql, f"Missing protected download telemetry contract: {marker}"
download_reader = download_sql.split("CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_download_events", 1)[1].split("$function$;", 1)[0]
for forbidden in ("object_path", "attachment_path", "signed_url", "filename", "request_body", "response_body"):
    assert forbidden not in download_reader.lower(), f"Download telemetry reader must not expose {forbidden}."
assert "AdminAttachmentDownloadEventsPage" in client
assert "AdminAttachmentDownloadEvent" in client
assert "getAdminIncidentChatDownloadEventsPage(10, pageIndex * 10)" in inventory

# UI styling must retain the established panel and remain usable at narrow
# widths; the live component owns its own responsive grid rules.
assert "admin-attachment-grid" in console_styles
assert "admin-attachment-metrics" in console_styles
assert "@media" in console_styles
assert "admin-attachment-live__metrics" in inventory_styles
assert "admin-attachment-live__details" in inventory_styles
assert "@media (max-width: 560px)" in inventory_styles
assert "grid-template-columns: 1fr;" in inventory_styles

# Event telemetry has its own protected readers and must remain visible even
# when the separate aggregate inventory query is unavailable.
inventory_gate = inventory.index('</>\n      )}\n\n      <section className="admin-attachment-live__uploads"')
upload_section = inventory.index('aria-labelledby="admin-attachment-upload-events-title"')
assert inventory_gate < upload_section, "attachment telemetry must not be hidden behind aggregate inventory success"
assert "Trusted upload telemetry could not be loaded." in inventory
assert "Trusted deletion telemetry could not be loaded." in inventory
assert "Trusted download telemetry could not be loaded." in inventory

print("PASS: Admin attachment workspace is live, MFA-protected, aggregate-only, bounded, append-only for telemetry, non-destructive, and responsive.")
