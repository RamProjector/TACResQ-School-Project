from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ADMIN = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
GUIDE = (ROOT / "docs/admin-portal-operator-guide.md").read_text(encoding="utf-8")
TECHNICAL = (ROOT / "docs/admin-portal-technical-status.md").read_text(encoding="utf-8")

# The Admin portal has no diagram page, navigation item, route, or diagram-only styling.
assert 'label: "IDS/IPS flowchart"' not in ADMIN
assert 'activeSection === "flowchart"' not in ADMIN
assert 'id: "flowchart"' not in ADMIN
resolver = ADMIN.split("function resolveAdminSection", 1)[1].split("\n}", 1)[0]
assert '"flowchart"' not in resolver
assert "admin-ips-flowchart" not in ADMIN

# Authorization and audit requirements remain documented in the repository.
for required in (
    "session_id", "log_id", "actions", "description", "ip_address",
    "timestamp", "device_used", "ADD", "EDIT", "DELETE",
    "reject unauthorized operations", "administrator warning and notification",
):
    assert required in GUIDE or required in TECHNICAL, required

print("Admin authorization documentation and diagram-removal contract passed.")
