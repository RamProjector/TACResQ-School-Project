#!/usr/bin/env python3
"""Security contract for trusted incident-chat attachment download and digest flow."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
migration = (ROOT / "supabase/migrations/20261201070000_admin_incident_chat_download_telemetry.sql").read_text()
edge = (ROOT / "supabase/functions/tacresq-incident-chat-download/index.ts").read_text()
security = (ROOT / "supabase/functions/_shared/attachment_download_security.mjs").read_text()
android = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
integrity = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/AttachmentIntegrity.kt").read_text()
web = (ROOT / "backend/web/src/lib/supabase.ts").read_text()
ui = (ROOT / "backend/web/src/components/AdminAttachmentInventory.tsx").read_text()
technical_status = (ROOT / "docs/admin-portal-technical-status.md").read_text()

for marker in (
    "CREATE TABLE public.incident_chat_download_events",
    "ENABLE ROW LEVEL SECURITY",
    "GRANT INSERT ON TABLE public.incident_chat_download_events TO service_role",
    "auth_session_id uuid NOT NULL",
    "content_sha256 text NOT NULL CHECK (content_sha256 ~ '^[0-9a-f]{64}$')",
    "CREATE TRIGGER incident_chat_download_events_immutable",
    "CREATE TRIGGER tacresq_active_account_write_guard",
    "private.tacresq_reject_suspended_account_write()",
    "PERFORM private.tacresq_require_admin_mfa();",
    "NOT BETWEEN 1 AND 100",
    "verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt",
):
    assert marker in migration, f"Download telemetry migration missing {marker}"
for forbidden in ("object_path", "attachment_path", "signed_url", "message_content", "INSERT INTO public.incident_chat_download_events"):
    assert forbidden not in migration.split("CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_download_events", 1)[1], (
        f"Admin reader must not expose or write {forbidden}"
    )

for marker in (
    'userClient.auth.getUser(match[1])',
    'validateAttachmentDownloadClaims(tokenClaims, supabaseUrl)',
    'isAllowedAttachmentDownloadPath(path)',
    'Authorization: authorization',
    'fetch(storageUrl',
    'async function readBoundedBody(stream: ReadableStream<Uint8Array> | null, maxBytes: number)',
    'const reader = stream.getReader()',
    'total += value.byteLength',
    'if (total > maxBytes)',
    'await reader.cancel("Attachment exceeds the permitted size.")',
    'bytes = await readBoundedBody(storageResponse.body, MAX_BYTES)',
    'crypto.subtle.digest("SHA-256", bytes)',
    'writer.from("incident_chat_download_events").insert',
    '"x-tacresq-content-sha256": sha256',
    'path.split("/").map(encodeURIComponent).join("/")',
):
    assert marker in edge, f"Edge download trust boundary missing {marker}"
for marker in (
    'claims.iss !== issuer',
    'claims.role !== "authenticated"',
    'claims.session_id',
    'claims.exp <= nowSeconds',
    'export function isAllowedAttachmentDownloadPath',
):
    assert marker in security, f"Shared attachment claim/path validator missing {marker}"
assert 'Authorization: authorization' in edge
assert 'storageResponse.arrayBuffer()' not in edge, "Storage bytes must be size-limited during streaming, not after full buffering"
wildcard_origin_header = '"access-control-allow-origin": '
wildcard_origin_value = chr(34) + chr(42) + chr(34)
assert wildcard_origin_header + wildcard_origin_value not in edge, (
    "Native-only attachment download must not allow wildcard CORS"
)
assert 'if (request.method === "OPTIONS") return response(\'{"error":"method_not_allowed"}\', 405);' in edge, (
    "Browser preflight must not be accepted without an explicit browser client and origin allowlist"
)
assert 'serviceKey' in edge and 'Authorization: authorization' in edge
assert 'serviceKey' not in edge.split('const storageResponse = await fetch', 1)[1].split('if (!storageResponse.ok)', 1)[0], (
    "Storage download must use caller JWT, never service role"
)

for marker in (
    'functions/v1/tacresq-incident-chat-download',
    'downloadAuthorized(DownloadIncidentChatAttachmentRequest(path))',
    'X-TACResQ-Content-SHA256',
    'hasMatchingAttachmentSha256(bytes, expectedDigest)',
):
    assert marker in android, f"Android download integrity path missing {marker}"
for marker in ("MessageDigest.getInstance(\"SHA-256\")", "MessageDigest.isEqual", "5 * 1024 * 1024"):
    assert marker in integrity, f"Android digest validator missing {marker}"
for marker in (
    'api_admin_list_incident_chat_download_events',
    'verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt',
    "content_sha256",
):
    assert marker in web, f"Admin download telemetry reader missing {marker}"
assert "Verified attachment download responses" in ui
assert "does not prove that a client received, opened" in technical_status
assert "does not prove that a client received, opened" not in ui

print("PASS: attachment download uses caller-authorized Storage, trusted server SHA-256 receipt, Android digest comparison, and MFA-protected Admin telemetry.")
