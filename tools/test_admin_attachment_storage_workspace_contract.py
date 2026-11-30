from pathlib import Path

source = Path("backend/web/src/pages/AdminConsole.tsx").read_text()
styles = Path("backend/web/src/pages/AdminConsole.css").read_text()
inventory = Path("backend/web/src/components/AdminAttachmentInventory.tsx").read_text()
inventory_styles = Path("backend/web/src/components/AdminAttachmentInventory.css").read_text()
inventory_sql = Path("tools/report_incident_chat_attachment_inventory.sql").read_text()

# Attachment safeguards are an internal view of the consolidated Data & continuity workspace.
assert 'type AdminSection = "overview" | "users" | "security" | "analytics" | "audit" | "recovery" | "settings" | "help";' in source
assert 'type AdminContinuityPage = "recovery" | "attachments";' in source
assert '{ id: "recovery", label: "Data & continuity", icon: HardDrive }' in source
assert 'const [continuityPage, setContinuityPage]' in source
assert 'url.searchParams.set("adminPage", page);' in source
assert 'continuityPage === "attachments"' in source
assert 'id="admin-attachment-title"' in source
assert 'if (route === "attachments") return "recovery";' in source

# Show the exact evidence boundary and staged rollout caveat.
for marker in (
    "Live metadata inventory",
    "Read-only aggregate metadata from Supabase Storage",
    "Upload/download success telemetry, byte-level integrity checks",
    "incident-chat-attachments",
    "No cleanup schedule",
    "approved retention period",
    "Object bytes not verified",
    "does not download or hash object bytes",
    "Real Storage acceptance",
    "Retention decision",
):
    assert marker in source, f"Missing attachment storage boundary: {marker}"

for marker in (
    "PROTECTED LIVE INVENTORY",
    "Incident-chat Storage snapshot",
    "getAdminAttachmentInventory()",
    "getAdminIncidentChatUploadEventsPage(10, 0)",
    "getAdminIncidentChatDeletionEventsPage(10, 0)",
    "Stored objects",
    "Referenced objects",
    "Unreferenced objects",
    "Storage policy contract",
    "Unexpected client policies",
    "Configured maximum",
    "Allowed MIME types",
    "Successful upload events",
    "Storage object deletion events",
    "does not record downloads",
    "does not identify the deleted object path",
    "This inventory does not download or hash object bytes",
):
    assert marker in inventory, f"Missing live attachment inventory behavior: {marker}"

assert "incident-chat-attachments" in inventory_sql
assert "storage.objects" in inventory_sql
assert "bucket_is_public" in inventory_sql
    assert marker in source, f"Missing attachment storage boundary: {marker}"

for required_link in (
    "incident-chat-attachment-lifecycle-review.md",
    "incident-chat-upload-reservation-design.md",
    "report_incident_chat_attachment_inventory.sql",
    "storage-object-backup-procedure.md",
):
    assert required_link in source, f"Missing attachment operator reference: {required_link}"

# This is not an unrestricted media browser or cleanup control.
for forbidden in (
    "View all attachments",
    "Download attachment",
    "Delete orphaned objects",
    "Clean up storage",
    "Enable reservation enforcement",
):
    assert forbidden not in source, f"Unapproved attachment action exposed: {forbidden}"

assert ".admin-attachment-live__metrics" in inventory_styles
assert ".admin-attachment-live__details" in inventory_styles
assert "@media (max-width: 900px)" in inventory_styles
assert "@media (max-width: 560px)" in inventory_styles

print("PASS: Admin attachment storage workspace is privacy-bounded, evidence-aware, read-only, and responsive.")
assert 'placeholder="Search workspaces, roles, security, reports, recovery, storage…"' in source
assert "recovery, or storage." in source
