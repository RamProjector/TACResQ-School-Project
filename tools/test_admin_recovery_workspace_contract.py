from pathlib import Path

source = Path("backend/web/src/pages/AdminConsole.tsx").read_text()
styles = Path("backend/web/src/pages/AdminConsole.css").read_text()

# The recovery workspace is a first-class, URL-addressable Admin section.
assert 'type AdminSection = "overview" | "users" | "security" | "analytics" | "audit" | "recovery" | "settings" | "help";' in source
assert 'type AdminContinuityPage = "recovery" | "attachments";' in source
assert '{ id: "recovery", label: "Data & continuity", icon: HardDrive }' in source
assert '["overview", "users", "security", "analytics", "recovery", "settings", "help"]' in source
assert 'if (route === "attachments") return "recovery";' in source
assert '{activeSection === "recovery" && (' in source
assert 'id="admin-recovery-title"' in source

# The page must distinguish documented procedures from live evidence.
for marker in (
    "The evidence register records administrator attestations but does not verify provider artifacts, backup freshness, checksum bytes, or restore outcomes.",
    "Recovery capability is not currently verified.",
    "No backup schedule, off-site copy, backup freshness record, or completed restore drill",
    "PostgreSQL data &amp; schema",
    "Storage object bytes",
    "Auth users &amp; project settings",
    "Render Admin portal &amp; API",
    "FCM dispatcher continuity",
    "Isolated restore drill",
    "Backup freshness",
    "Off-site copy",
    "Restore success",
    "Achieved RPO / RTO",
    "Not measured",
    "Not verified",
    "Not tested",
    "Safe recovery sequence",
    "provisional RPO/RTO planning targets",
):
    assert marker in source, f"Missing recovery scope or evidence disclosure: {marker}"

for required_link in (
    "postgres-logical-backup-procedure.md",
    "storage-object-backup-procedure.md",
    "isolated-restore-drill-checklist.md",
    "backup-disaster-recovery-research-and-implementation-plan.md",
    "FCM_OPERATIONS_RUNBOOK.md",
):
    assert required_link in source, f"Missing operator procedure link: {required_link}"

# The Admin page is informational only until governed backup evidence exists.
for forbidden in (
    "Start backup",
    "Run restore",
    "Create recovery project",
    "Delete backup",
    "Schedule backup",
):
    assert forbidden not in source, f"Unverified recovery action exposed: {forbidden}"

assert "admin-recovery-grid" in styles
assert "admin-recovery-metrics" in styles
assert "@media (max-width:760px)" in styles

print("PASS: Admin recovery workspace is evidence-aware, read-only, responsive, and links approved operator procedures.")
# Navigation, overview shortcuts, and the permission matrix must describe the
# new section without implying it performs privileged recovery operations.
assert 'navigateToContinuityPage("recovery")' in source
assert "<span>Data &amp; continuity</span>" in source
assert "Data &amp; continuity</th><td>Admin portal · read-only guidance</td>" in source
assert '["recovery", "backup", "restore", "disaster recovery", "continuity", "storage backup", "rpo", "rto"]' in source
assert "grid-template-columns:repeat(auto-fit,minmax(220px,1fr))" in styles

# Recovery evidence exports are bounded, filter-aware, and fail closed when
# pagination changes or overlaps; CSV cells are protected against formulas.
evidence_component = Path("backend/web/src/components/AdminRecoveryEvidence.tsx").read_text()
evidence_styles = Path("backend/web/src/components/AdminRecoveryEvidence.css").read_text()
for marker in (
    "async function exportEvidence()",
    "const maximumRows = 2000",
    "getAdminRecoveryEvidencePage(pageSize, 0, providerFilter)",
    "page.total_count !== expectedTotal",
    "page.events.length !== expectedLength",
    "assertOrder(page.events, rows[rows.length - 1])",
    "if (ids.has(item.id))",
    "The evidence export could not be completed. No partial CSV was created",
    'aria-label="Export recovery evidence CSV"',
    "safe.replaceAll",
    r"/^[\s]*[=+@\-]/",
    "tacresq-recovery-evidence-",
    'role="navigation" aria-label="Recovery evidence pages"',
    "CSV export max 2,000",
    "disabled={loading || saving || exporting}",
    "disabled={pageIndex === 0 || loading || saving || exporting}",
    "disabled={loading || saving || exporting || paginationBlocked || pageIndex + 1 >= pageCount}",
):
    assert marker in evidence_component, f"Missing safe recovery evidence export contract: {marker}"
assert "admin-recovery-evidence__export:focus-visible" in evidence_styles
assert "admin-recovery-evidence__export { width: 100%; }" in evidence_styles

# Recovery evidence count and rows must be read from one PostgreSQL statement
# snapshot so concurrent append-only inserts cannot skew page totals.
recovery_migration = Path("supabase/migrations/20261130170000_admin_recovery_evidence_register.sql").read_text()
reader = recovery_migration.split("CREATE OR REPLACE FUNCTION public.api_admin_list_recovery_evidence", 1)[1]
assert "WITH total AS (" in reader
assert "evidence_page AS (" in reader
assert "INTO v_total, v_events" in reader
assert "GROUP BY total.total_count" in reader
assert "SELECT count(*) INTO v_total" not in reader

# Browser-level coverage proves that the actual Admin workspace can download
# the complete CSV, neutralize a formula cell, and refuse inconsistent pages.
browser_test = Path("tools/test_admin_portal_browser.py").read_text()
for marker in (
    "api_admin_list_recovery_evidence",
    "page.expect_download() as recovery_download",
    r'recovery_file.startswith(b"\xef\xbb\xbf")',
    'recovery_file.decode("utf-8-sig")',
    '"\'=1+1" not in recovery_csv',
    r'recovery_csv.count("\r\n") != 2',
    'No partial CSV was created',
):
    assert marker in browser_test, f"Missing recovery evidence browser coverage: {marker}"


# Evidence export and evidence submission are mutually exclusive. A new
# append during a multi-page export would change the source count and force a
# fail-closed abort; prevent that avoidable race at both the UI and handler.
assert "if (exportInFlight.current || loading || saving || submitInFlight.current) return;" in evidence_component
assert "if (submitInFlight.current || saving || exportInFlight.current) return;" in evidence_component
assert "disabled={loading || saving || exporting}" in evidence_component
assert "disabled={saving || loading || exporting || !reference.trim()" in evidence_component
