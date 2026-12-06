from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CSS = (ROOT / "backend/web/src/pages/AdminResolution.css").read_text(encoding="utf-8")
ADMIN_CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")
SOURCE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
GUIDE = (ROOT / "docs/admin-portal-operator-guide.md").read_text(encoding="utf-8")
NOTIFICATIONS = (ROOT / "backend/web/src/pages/AdminNotificationCenter.tsx").read_text(encoding="utf-8")

# Desktop sidebar scrolls independently; mobile switches to an overlay drawer while preserving workspace width.
assert ".admin-shell > .admin-sidebar {" in CSS
sidebar = CSS.split(".admin-shell > .admin-sidebar {", 1)[1].split("}", 1)[0]
for required in ("height: 100vh", "height: 100dvh", "min-height: 0", "overflow-y: auto", "overscroll-behavior-y: contain", "-webkit-overflow-scrolling: touch"):
    assert required in sidebar, f"Desktop sidebar scrolling is missing {required}"
assert "@media (max-width: 900px)" in CSS
mobile_sidebar = CSS.split("@media (max-width: 900px)", 1)[1].split("/* Keep one primary panel surface", 1)[0]
assert "overflow: visible" in mobile_sidebar
assert ".admin-navigation" in ADMIN_CSS
assert '<nav className="admin-navigation" aria-label="Admin sections">' in SOURCE
assert 'const ADMIN_SIDEBAR_COLLAPSED_KEY = "tacresq.admin.sidebar-collapsed.v1";' in SOURCE
assert "readAdminSidebarCollapsed()" in SOURCE
assert "window.localStorage.setItem(ADMIN_SIDEBAR_COLLAPSED_KEY, String(sidebarCollapsed))" in SOURCE
assert 'aria-controls="admin-primary-sidebar"' in SOURCE
assert "document.addEventListener(\"keydown\", closeOnEscape)" in SOURCE
assert "window.addEventListener(\"resize\", closeWhenDesktop)" in SOURCE
assert "event.key === \"Escape\"" in SOURCE and "event.key !== \"Tab\"" in SOURCE
assert "querySelectorAll<HTMLElement>" in SOURCE and "element.getClientRects().length > 0" in SOURCE
assert 'document.body.style.overflow = "hidden"' in SOURCE
assert "closeMobileSidebar(true);" in SOURCE
assert "visibility: hidden" in CSS and "visibility: visible" in CSS
assert '"No unread items"' in NOTIFICATIONS
assert '"No notifications recorded."' in NOTIFICATIONS
assert 'className="admin-notification-state" role="status"' in NOTIFICATIONS
assert "All caught up" not in NOTIFICATIONS

# Nested panels are visually flattened into subsections, not card-on-card surfaces.
assert ".admin-shell .admin-panel .admin-panel {" in CSS
nested_panel = CSS.split(".admin-shell .admin-panel .admin-panel {", 1)[1].split("}", 1)[0]
for required in ("border: 0", "border-top: 1px solid var(--line)", "background: transparent", "box-shadow: none"):
    assert required in nested_panel, f"Nested panel hierarchy is missing {required}"
nested_panel = CSS.split(".admin-shell .admin-panel .admin-panel {", 1)[1].split("}", 1)[0]
for required in ("border: 0", "border-top: 1px solid var(--line)", "background: transparent", "box-shadow: none"):
    assert required in nested_panel, f"Nested panel hierarchy is missing {required}"
assert "align-items: start" in CSS and "align-self: start" in CSS

# Form labels, hints, and controls use a vertical sequence and constrained fluid sizing.
assert ".admin-shell .admin-form-label {" in CSS
label = CSS.split(".admin-shell .admin-form-label {", 1)[1].split("}", 1)[0]
assert "display: block" in label
assert ".admin-shell .admin-form-hint {" in CSS
assert 'max-width: var(--admin-form-measure)' in CSS
assert 'width: 100%' in CSS
# The operator guide retains authorization and audit criteria without a diagram page.
assert "IDS/IPS flowchart" not in GUIDE
assert "Authorization and permission checks" in GUIDE
assert "session_id" in GUIDE and "device_used" in GUIDE
assert "**ADD**, **EDIT**, and **DELETE**" in GUIDE

# Keep the existing accessible navigation, focus, and responsive layout contracts intact.
assert 'className="admin-skip-link" href="#admin-workspace-main"' in SOURCE
assert ".admin-nav-item:focus-visible" in ADMIN_CSS
print("Admin HCI layout and form contract passed.")

# Visual polish remains restrained and respects motion preferences.
assert ".admin-shell .admin-panel::before" in CSS
assert "linear-gradient(90deg, transparent" in CSS
assert "0 10px 26px rgba(20, 42, 49, .045)" in CSS
assert "@media (prefers-reduced-motion: no-preference)" in CSS
assert "@media (prefers-reduced-motion: reduce)" in CSS
reduced = CSS.rsplit("@media (prefers-reduced-motion: reduce)", 1)[1]
assert "transition: none !important" in reduced
assert "animation: admin-dialog-enter" in CSS
assert ".audit-page__date-presets button" in CSS


# Intentional scroll regions have visible, themed scrollbar affordances across engines.
for required in (
    "scrollbar-width: thin",
    "scrollbar-color: var(--admin-scrollbar-thumb) var(--admin-scrollbar-track)",
    "scrollbar-gutter: stable",
    "::-webkit-scrollbar",
    "::-webkit-scrollbar-track",
    "::-webkit-scrollbar-thumb",
    "::-webkit-scrollbar-thumb:hover",
    ".admin-sidebar",
    ".admin-navigation",
    ".admin-settings-nav",
    ".admin-analytics-data__table-wrap",
    ".admin-table-wrap",
    ".admin-analytics-bars",
    ".admin-modal",
):
    assert required in CSS, f"Admin scrollbar affordance is missing {required}"
assert "scrollbar-color: auto" in CSS  # preserve forced-colors user-agent behavior

# Audit subcontent is presented as a restrained hierarchy rather than nested cards.
for selector in (
    ".admin-shell .audit-page__coverage",
    ".admin-shell .audit-page__coverage-details",
    ".admin-shell .audit-page__lifecycle",
    ".admin-shell .audit-page__filters",
    ".admin-shell .audit-event-card",
    ".admin-shell .audit-event-card__details",
):
    assert selector in CSS, f"Minimal audit surface rule missing {selector}"
assert ".admin-shell .audit-event-card {\n  padding-inline: 0;\n  border-bottom: 1px solid #e5eae2;" in CSS


# Common navigation quality-of-life controls remain keyboard and motion aware.
assert 'const directorySearchRef = useRef<HTMLInputElement>(null);' in SOURCE
assert 'event.key !== "/"' in SOURCE
assert "directorySearchRef.current?.focus();" in SOURCE
assert '<kbd aria-hidden="true">/</kbd>' in SOURCE
assert 'className="admin-back-to-top"' in SOURCE
assert 'preferences.reducedMotion ? "auto" : "smooth"' in SOURCE
assert ".admin-search kbd {" in ADMIN_CSS
assert ".admin-back-to-top {" in ADMIN_CSS
assert "@media (prefers-reduced-motion: reduce)" in ADMIN_CSS

forced_colors = CSS.rsplit("@media (forced-colors: active)", 1)[1].split("\n}\n", 1)[0]
assert ".admin-settings-nav" in forced_colors
assert ".admin-analytics-data__table-wrap" in forced_colors


# The desktop navigation rail can collapse without removing accessible section names.
assert 'const [sidebarCollapsed, setSidebarCollapsed] = useState(() => readAdminSidebarCollapsed());' in SOURCE
assert 'aria-label={label} title={sidebarCollapsed ? label : undefined}' in SOURCE
assert 'PanelLeftClose' in SOURCE and 'PanelLeftOpen' in SOURCE
assert ".admin-shell--sidebar-collapsed {" in ADMIN_CSS
assert "@media (max-width: 900px)" in ADMIN_CSS
assert ".admin-sidebar-toggle:focus-visible" in ADMIN_CSS


# Desktop collapse preserves a persistent, keyboard-accessible icon rail.
assert 'aria-expanded={!sidebarCollapsed}' in SOURCE
assert 'aria-label={sidebarCollapsed ? "Expand navigation" : "Collapse navigation"}' in SOURCE
assert 'aria-label={label} title={sidebarCollapsed ? label : undefined}' in SOURCE
assert ".admin-shell.admin-shell--sidebar-collapsed {" in ADMIN_CSS
assert "grid-template-columns: 76px minmax(0, 1fr) !important" in ADMIN_CSS
assert ".admin-shell.admin-shell--sidebar-collapsed > .admin-sidebar .admin-nav-item" in ADMIN_CSS
assert "width: 46px" in ADMIN_CSS
assert "justify-content: center" in ADMIN_CSS
assert "display: none !important" in ADMIN_CSS
assert "transform: none" in ADMIN_CSS
assert "visibility: visible" in ADMIN_CSS
assert ".admin-shell.admin-shell--sidebar-collapsed > .admin-main" in ADMIN_CSS
assert "grid-column: 2" in ADMIN_CSS
assert "desktopDrawerOpen" not in SOURCE

# Mobile drawer overlays rather than shrinking the main workspace and keeps its own vertical scroll.
for required in (".admin-sidebar--mobile-open", ".admin-sidebar-backdrop", ".admin-mobile-sidebar-toggle", ".admin-mobile-sidebar-close", "position: fixed", "transform: translateX(-105%)", "overflow-y: auto", "@media (prefers-reduced-motion: reduce)"):
    assert required in CSS, f"Mobile navigation drawer is missing {required}"
# The desktop collapse control belongs to the sidebar header, not a floating outer control.
assert 'className="admin-sidebar-toggle"' in SOURCE
assert SOURCE.index('className="admin-sidebar-toggle"') < SOURCE.index('<nav className="admin-navigation"')
assert "aria-expanded={mobileSidebarOpen}" in SOURCE
assert "aria-current={activeSection === id ? \"page\" : undefined}" in SOURCE

# Collapsing the desktop drawer must release the entire grid track to the workspace.
assert ".admin-shell.admin-shell--sidebar-collapsed {" in ADMIN_CSS
assert ".admin-shell.admin-shell--sidebar-collapsed > .admin-main" in ADMIN_CSS
# Sidebar remains scrollable while its visual scrollbar is hidden.
assert "overflow-y: auto" in ADMIN_CSS


# Repeated directory actions expose the affected account in their accessible names.
assert 'aria-label={(expandedAccountId === user.id ? "Hide details for " : "View details for ") + user.name}' in SOURCE
# Account suspension/reactivation controls are intentionally outside this Admin scope.
assert "Suspend account" not in SOURCE
assert "Reactivate account" not in SOURCE
assert 'aria-label={"Change role for " + user.name}' in SOURCE
assert ".admin-table tbody tr:not(.admin-account-details-row):hover > td" in ADMIN_CSS
assert ".admin-table tbody tr:not(.admin-account-details-row):focus-within > td" in ADMIN_CSS
assert ".admin-table tbody tr.admin-account-row--expanded > td" in ADMIN_CSS


# Notifications render through a body portal with viewport positioning so page
# stacking contexts and clipping cannot cover the compact dropdown.
NOTIFICATIONS = (ROOT / "backend/web/src/pages/AdminNotificationCenter.tsx").read_text(encoding="utf-8")
assert 'import { createPortal } from "react-dom";' in NOTIFICATIONS
assert "createPortal(" in NOTIFICATIONS and "document.body" in NOTIFICATIONS
assert "panelRef.current?.contains(event.target)" in NOTIFICATIONS
assert 'window.addEventListener("scroll", updatePosition, true)' in NOTIFICATIONS
assert "position: fixed" in ADMIN_CSS and "z-index: 2147483000" in ADMIN_CSS
assert "width: min(360px, calc(100vw - 24px))" in ADMIN_CSS
assert "max-height: min(440px, calc(100dvh - 24px))" in ADMIN_CSS
assert ".admin-notification-panel__header {\n  gap: 10px;\n  padding: 11px 13px 9px;" in ADMIN_CSS
