from pathlib import Path

source = Path("backend/web/src/pages/AdminConsole.tsx").read_text()

# The Admin portal intentionally keeps workflow feedback and validation,
# but no longer embeds a separate help centre or contextual reassurance copy.
for removed in (
    'id="admin-help-search"',
    "function matchesAdminHelp(query: string, terms: string[])",
    'id: "help"',
    'activeSection === "help"',
    "admin-context-help",
    "admin-help-note",
    "Admin help centre",
    "Help & about",
):
    assert removed not in source, f"Obsolete Admin guidance UI remains: {removed}"

# Confirm the primary navigation still exposes the operational workspaces.
for retained in (
    'label: "Overview"',
    'label: "User management"',
    'label: "Security"',
    'label: "Analytics & reports"',
    'label: "Activity log"',
    'label: "Data & continuity"',
    'label: "Settings"',
):
    assert retained in source, f"Admin navigation item unexpectedly missing: {retained}"

print("Admin guidance copy removal contract: passed")
