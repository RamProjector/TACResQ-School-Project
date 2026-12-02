from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ADMIN = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")

# Keep the operational pages required for users, roles, sessions, system logs, IDS/IPS, plus the Admin preferences workspace.
nav = ADMIN.split("const adminSections:", 1)[1].split("];", 1)[0]
for required in ('label: "Overview"', 'label: "Users & roles"', 'label: "System logs"', 'label: "IDS/IPS flowchart"'):
    assert required in nav, required
for excluded in ('Analytics & reports', 'Data & continuity', 'Security"'):
    assert excluded not in nav, excluded
assert 'label: "Settings"' in nav

# Removed analytics/security workspaces still fall back to Overview; Settings is a supported destination.
resolver = ADMIN.split("function resolveAdminSection", 1)[1].split("\n}", 1)[0]
assert '["overview", "users", "audit", "flowchart", "settings"]' in resolver
assert ': "overview";' in resolver

# The Overview does not surface unrelated service-health diagnostics or caveat notes.
assert "Dependency reachability" not in ADMIN
assert "Not covered by these probes" not in ADMIN
assert "Activity coverage" not in ADMIN
assert "Count details" not in ADMIN
assert "getAdminDependencyHealth" not in ADMIN

# The coursework flowchart names the user/session/permission decision, allowed
# operations, exact log fields, and administrator warning/notification step.
for required in (
    'activeSection === "flowchart"',
    "Identify the user",
    "Record the session",
    "Check role and permission",
    "Is the assignment valid?",
    "ADD, EDIT, or DELETE",
    "session_id, log_id, actions, description, ip_address, timestamp, and device_used",
    "Warn and notify the administrator",
    "admin-ips-flowchart__branches",
    "Authorized operation path",
    "Role or permission discrepancy path",
):
    assert required in ADMIN, required
for required in (".admin-ips-flowchart__steps", ".admin-ips-flowchart__branches", "counter-increment: ips-step", "@media (max-width: 600px)", "@media (max-width: 760px)"):
    assert required in CSS, required

print("Admin IDS/IPS scope contract passed.")
