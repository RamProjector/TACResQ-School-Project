#!/usr/bin/env python3
"""Static contract for the restored TACResQ Admin Settings workspace."""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
CONSOLE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
WORKSPACE = (ROOT / "backend/web/src/pages/AdminSettingsWorkspace.tsx").read_text(encoding="utf-8")
TYPES = (ROOT / "backend/web/src/pages/adminSettingsTypes.ts").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")
COMPOSITION = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")
assert '{ id: "settings", label: "Settings", icon: "settings" }' in CONSOLE
assert '["overview", "users", "audit", "settings"]' in CONSOLE
assert 'label: "Analytics & reports"' not in CONSOLE
assert 'label: "Device security"' not in CONSOLE
assert "AdminDeviceSecurity" not in CONSOLE
assert 'url.searchParams.set("adminPage", "settings")' in CONSOLE
assert '"security"].includes(page ?? "")' in CONSOLE
assert '"notifications"' not in TYPES and '"privacy"' not in TYPES
assert 'label: "Notifications"' not in WORKSPACE and 'label: "Privacy & data"' not in WORKSPACE
assert '"security"' in TYPES
assert '["general", "accessibility", "security"]' in CONSOLE
assert '"notifications"' not in CONSOLE and '"privacy"' not in CONSOLE
assert 'settingsPage === "security"' in WORKSPACE

assert 'import AdminTotpSettings from "@/components/AdminTotpSettings"' in WORKSPACE
assert 'import AdminPasswordSettings from "@/components/AdminPasswordSettings"' in WORKSPACE
assert 'import AdminSecurityStatus from "@/components/AdminSecurityStatus"' in WORKSPACE
assert 'import AdminPasskeys from "@/components/AdminPasskeys"' in WORKSPACE
assert '<AdminPasswordSettings />' in WORKSPACE and '<AdminTotpSettings />' in WORKSPACE and '<AdminSecurityStatus />' in WORKSPACE and '<AdminPasskeys />' in WORKSPACE
assert '<AdminSecurityStatus />' not in CONSOLE and '<AdminPasskeys />' not in CONSOLE
password_settings = (ROOT / "backend/web/src/components/AdminPasswordSettings.tsx").read_text(encoding="utf-8")
assert 'auth.updateUser({' in password_settings and 'current_password: currentPassword' in password_settings
assert 'setCurrentPassword("")' in password_settings and 'setNewPassword("")' in password_settings
assert 'console.' not in password_settings and 'localStorage' not in password_settings
assert 'settingsPage === "accessibility"' in WORKSPACE
assert 'checked={preferences.contextualHelp}' in WORKSPACE
assert 'onContextualHelpChange' in CONSOLE
assert 'No unsaved changes' in WORKSPACE
# The directory rows selector and Settings must edit the same staged preference.
assert "setPageSize(nextPageSize); setPreferences((current) => ({ ...current, directoryPageSize: nextPageSize }))" in CONSOLE
assert 'admin-settings-overview' not in WORKSPACE
assert 'from "lucide-react"' in WORKSPACE and "RotateCcw" in WORKSPACE and "Save" in WORKSPACE
assert "SlidersHorizontal" not in WORKSPACE and "LockKeyhole" not in WORKSPACE and "Eye," not in WORKSPACE
assert "icon:" not in WORKSPACE and "<Icon" not in WORKSPACE
assert 'admin-settings-security-grid' in WORKSPACE
assert '.admin-workspace .admin-settings-grid,' in COMPOSITION
assert '.admin-workspace .admin-settings-card,' in COMPOSITION
assert '.admin-workspace .admin-settings-nav__item--active' in COMPOSITION
assert 'admin-settings-nav__item--active' in CSS
print("PASS: Settings is reachable from the Admin sidebar and deep-link resolver.")
print("PASS: Functional Workspace, Accessibility, and Sign-in & security settings render.")
print("PASS: Contextual guidance is a real persisted preference, not a decorative control.")
print("PASS: Settings has a responsive, dedicated visual treatment.")

password_settings = (ROOT / "backend/web/src/components/AdminPasswordSettings.tsx").read_text(encoding="utf-8")
assert 'import { Eye, EyeOff, KeyRound, LoaderCircle } from "lucide-react"' in password_settings
assert 'aria-label={currentPasswordVisible ? "Hide current password" : "Show current password"}' in password_settings
assert 'aria-label={newPasswordVisible ? "Hide new password" : "Show new password"}' in password_settings
assert 'aria-label={confirmationVisible ? "Hide confirmation password" : "Show confirmation password"}' in password_settings
assert 'aria-pressed={currentPasswordVisible}' in password_settings and 'aria-pressed={newPasswordVisible}' in password_settings and 'aria-pressed={confirmationVisible}' in password_settings
assert 'setCurrentPasswordVisible(false)' in password_settings and 'setNewPasswordVisible(false)' in password_settings and 'setConfirmationVisible(false)' in password_settings
assert '.admin-password-settings__visibility:focus-visible' in CSS

assert "reload this page to use the other tab's saved settings" in CONSOLE

assert '<div className="admin-password-settings__field">' in password_settings
assert '<label className="admin-password-settings__field"' not in password_settings, "Interactive visibility controls must not be nested inside label elements."

assert 'aria-describedby="admin-password-policy"' in password_settings
assert 'id="admin-password-policy"' in password_settings
assert password_settings.count('autoCapitalize="off" autoCorrect="off" spellCheck={false}') == 3

assert 'sidebarCollapseRef.current?.focus();\n    };\n    window.addEventListener("resize", closeWhenDesktop)' in CONSOLE, "Crossing to desktop while the mobile drawer is open must focus the visible desktop sidebar control."
assert 'restoreFocus && window.matchMedia("(max-width: 900px)").matches' in CONSOLE, "Desktop navigation must not return focus to the hidden mobile menu trigger."
assert 'document.getElementById("admin-workspace-main")?.focus();' in CONSOLE, "Browser history navigation must not focus a hidden mobile-only control."
assert 'mobileSidebarCloseRef.current?.focus();' in CONSOLE and 'else sidebarCollapseRef.current?.focus()' not in CONSOLE, "The open mobile drawer must place initial focus on its visible close control."
