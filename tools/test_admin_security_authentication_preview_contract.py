#!/usr/bin/env python3
"""Contract for the focused Admin Security workspace and event navigation."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
console = (root / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
status = (root / "backend/web/src/components/AdminSecurityStatus.tsx").read_text(encoding="utf-8")
devices = (root / "backend/web/src/components/AdminDeviceSecurity.tsx").read_text(encoding="utf-8")
client = (root / "backend/web/src/lib/supabase.ts").read_text(encoding="utf-8")

# Routine security work stays focused on live controls; the Activity Log is the
# single full-history surface rather than a second, capped event preview.
assert 'className="admin-security-intro"' in console
assert '<AdminSecurityStatus />' in console
assert '<AdminPasskeys />' in console
assert '<AdminDeviceSecurity onFindRelated={(reference) => navigateToSection("audit", reference)} />' in console
assert "Recent authentication and device-security events" not in console
assert "Admin access review" not in console
assert "Security coverage &amp; deployment notes" in status
assert "<details className=\"admin-security-status__coverage\">" in status
assert "getAdminInvestigationEventsPage(" in client
assert "api_admin_list_investigation_events" in client

# Device event correlation remains actionable and routes to Activity Log.
for marker in (
    "onFindRelated(event.trace_id!)",
    "onFindRelated(event.device_id!)",
    "onFindRelated(event.auth_session_id!)",
    "Find session activity",
    "Find traced activity",
    "Find device activity",
):
    assert marker in devices, f"Missing device-event correlation action: {marker}"

print("PASS: Security stays focused on live controls, while device-event correlation remains linked to the unified Activity Log.")
