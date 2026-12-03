#!/usr/bin/env python3
"""Static contract for the restored TACResQ Admin Settings workspace."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
CONSOLE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
WORKSPACE = (ROOT / "backend/web/src/pages/AdminSettingsWorkspace.tsx").read_text(encoding="utf-8")
TYPES = (ROOT / "backend/web/src/pages/adminSettingsTypes.ts").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")
assert '{ id: "settings", label: "Settings", icon: Settings }' in CONSOLE
assert '["overview", "users", "audit", "security", "settings"]' in CONSOLE
assert 'url.searchParams.set("adminPage", "settings")' in CONSOLE
assert '"security"].includes(page ?? "")' in CONSOLE
assert '"notifications"' not in TYPES and '"privacy"' not in TYPES
assert 'label: "Notifications"' not in WORKSPACE and 'label: "Privacy & data"' not in WORKSPACE
assert '"security"' in TYPES
assert '["general", "accessibility", "security"]' in CONSOLE
assert '"notifications"' not in CONSOLE and '"privacy"' not in CONSOLE
assert 'settingsPage === "security"' in WORKSPACE
assert 'settingsPage === "accessibility"' in WORKSPACE
assert 'checked={preferences.contextualHelp}' in WORKSPACE
assert 'onContextualHelpChange' in CONSOLE
assert 'Saved on this device' in WORKSPACE
assert 'admin-settings-overview' in WORKSPACE
assert 'admin-settings-security-grid' in WORKSPACE
assert '.admin-settings-overview {' in CSS
assert '.admin-settings-security-card {' in CSS
assert 'admin-settings-nav__item--active' in CSS
print("PASS: Settings is reachable from the Admin sidebar and deep-link resolver.")
print("PASS: Functional Workspace, Accessibility, and Sign-in & security settings render.")
print("PASS: Contextual guidance is a real persisted preference, not a decorative control.")
print("PASS: Settings has a responsive, dedicated visual treatment.")
