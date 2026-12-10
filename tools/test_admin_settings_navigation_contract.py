#!/usr/bin/env python3
"""Static contract for the TACResQ Admin Settings and Security workspaces."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONSOLE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
WORKSPACE = (ROOT / "backend/web/src/pages/AdminSettingsWorkspace.tsx").read_text(encoding="utf-8")
SECURITY = (ROOT / "backend/web/src/pages/AdminSecurityWorkspace.tsx").read_text(encoding="utf-8")
TYPES = (ROOT / "backend/web/src/pages/adminSettingsTypes.ts").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")
COMPOSITION = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")

assert '{ id: "settings", label: "Settings", icon: "settings" }' in CONSOLE
assert '{ id: "security", label: "Security", icon: "security" }' in CONSOLE
assert '{ id: "account-requests", label: "Account requests", icon: "account-requests" }' not in CONSOLE
assert '["overview", "users", "audit", "security", "settings"]' in CONSOLE
assert 'label: "Analytics & reports"' not in CONSOLE
assert 'label: "Device security"' not in CONSOLE
assert "AdminDeviceSecurity" not in CONSOLE and "AdminDeviceSecurity" not in SECURITY
assert '["general", "accessibility"].includes(page ?? "")' in CONSOLE
assert 'if (route === "settings" && params.get("adminSettings") === "security") return "security";' in CONSOLE
assert '"security"' not in TYPES
assert 'settingsPage === "security"' not in WORKSPACE

assert 'activeSection === "settings" ? " admin-heading--settings" : ""' in CONSOLE
assert '.admin-workspace > .admin-heading.admin-heading--settings .admin-heading__icon { display:none; }' in COMPOSITION
assert 'import AdminSecurityWorkspace from "@/pages/AdminSecurityWorkspace"' in CONSOLE
assert '<AdminSecurityWorkspace' in CONSOLE
for component in ("AdminTotpSettings", "AdminPasswordSettings", "AdminSecurityStatus", "AdminPasskeys"):
    assert f'import {component} from "@/components/{component}"' in SECURITY
    assert f'<{component} />' in SECURITY
assert '<AdminAccountSessions' in SECURITY and 'profileId={profile.id}' in SECURITY
assert 'onFindSessionActivity={onFindRelated}' in SECURITY
assert 'AdminSecurityStatus' not in WORKSPACE and 'AdminPasskeys' not in WORKSPACE
assert 'admin-settings-security-grid' in SECURITY

password_settings = (ROOT / "backend/web/src/components/AdminPasswordSettings.tsx").read_text(encoding="utf-8")
assert 'auth.updateUser({' in password_settings and 'current_password: currentPassword' in password_settings
assert 'setCurrentPassword("")' in password_settings and 'setNewPassword("")' in password_settings
assert 'console.' not in password_settings and 'localStorage' not in password_settings
assert 'settingsPage === "accessibility"' in WORKSPACE
assert 'checked={preferences.contextualHelp}' in WORKSPACE
assert 'onContextualHelpChange' in CONSOLE
assert 'Saved on this device' in WORKSPACE
assert 'from "lucide-react"' in WORKSPACE and "RotateCcw" in WORKSPACE and "Save" in WORKSPACE
assert '.admin-workspace .admin-settings-grid {' in COMPOSITION
assert '.admin-workspace .admin-settings-card,' in COMPOSITION
assert '.admin-workspace .admin-settings-nav__item--active' in COMPOSITION
settings_nav_rule = COMPOSITION.split(".admin-workspace .admin-settings-nav {", 1)[1].split("}", 1)[0]
assert "border-radius: 0" in settings_nav_rule
assert "border-bottom: 1px solid var(--admin-line)" in settings_nav_rule
assert "background: transparent" in settings_nav_rule
settings_nav_item_rule = COMPOSITION.split(".admin-workspace .admin-settings-nav__item {", 1)[1].split("}", 1)[0]
assert "border: 0" in settings_nav_item_rule
assert "display: inline-flex" in settings_nav_item_rule
assert "align-items: center" in settings_nav_item_rule
assert "padding: 0 1px 10px" in settings_nav_item_rule
settings_nav_active_rule = COMPOSITION.split(".admin-workspace .admin-settings-nav__item--active {", 1)[1].split("}", 1)[0]
assert "box-shadow: inset 0 -2px 0" in settings_nav_active_rule
assert ".admin-workspace .admin-continuity-nav {" in COMPOSITION
settings_panel_rule = COMPOSITION.split(".admin-workspace .admin-settings-panel {", 1)[1].split("}", 1)[0]
assert "border: 0" in settings_panel_rule
assert "border-radius: 0" in settings_panel_rule
assert "background: transparent" in settings_panel_rule
assert "box-shadow: none" in settings_panel_rule
settings_heading_rule = COMPOSITION.split(".admin-workspace .admin-settings-panel > .admin-panel__heading {", 1)[1].split("}", 1)[0]
assert "padding: 0 0 14px" in settings_heading_rule
assert "background: transparent" in settings_heading_rule
assert ".admin-workspace .admin-settings-grid {\n  padding: 0 0 12px;" in COMPOSITION
assert ".admin-workspace .admin-settings-actions {" in COMPOSITION
assert "justify-content: flex-start" in COMPOSITION
assert "border-top: 0" in COMPOSITION
assert 'admin-settings-nav__item--active' in CSS
assert "Restored Settings workspace" not in CSS
assert ".admin-settings-overview" not in CSS
assert len([line for line in CSS.splitlines() if line.startswith(".admin-settings-nav {")]) == 1
assert ".admin-settings-nav__item:focus-visible" in CSS
assert ".admin-settings-security-grid { display:grid;" in CSS
assert "overscroll-behavior-x:contain" in CSS
assert 'aria-current={settingsPage === id ? "page" : undefined}' in WORKSPACE
assert 'window.localStorage.setItem(ADMIN_PREFERENCES_KEY, JSON.stringify(preferences))' in CONSOLE
assert 'window.addEventListener("storage", syncPreferences)' in CONSOLE
assert 'window.addEventListener("beforeunload", warnBeforeUnload)' in CONSOLE
assert 'if ((activeSection !== "settings" || page !== settingsPage) && !confirmDiscardPreferenceChanges()) return;' in CONSOLE
assert 'aria-label={currentPasswordVisible ? "Hide current password" : "Show current password"}' in password_settings
assert 'aria-label={newPasswordVisible ? "Hide new password" : "Show new password"}' in password_settings
assert 'aria-label={confirmationVisible ? "Hide confirmation password" : "Show confirmation password"}' in password_settings
assert 'aria-describedby="admin-password-policy"' in password_settings
assert password_settings.count('autoCapitalize="off" autoCorrect="off" spellCheck={false}') == 3
print("PASS: Security is a dedicated top-level route with current-account MFA, password, passkey, backup-factor, and session controls.")
print("PASS: Settings is limited to workspace and accessibility preferences.")
