from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CSS = (ROOT / "backend/web/src/pages/AdminResolution.css").read_text(encoding="utf-8")
ADMIN_CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")
SOURCE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
GUIDE = (ROOT / "docs/admin-portal-operator-guide.md").read_text(encoding="utf-8")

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
assert 'className={"admin-sidebar" + (mobileSidebarOpen ? " admin-sidebar--mobile-open" : "") + (desktopDrawerOpen ? " admin-sidebar--desktop-open" : "")}' in SOURCE
assert 'aria-controls="admin-primary-sidebar"' in SOURCE
assert "document.addEventListener(\"keydown\", closeOnEscape)" in SOURCE
assert "window.addEventListener(\"resize\", closeWhenDesktop)" in SOURCE
assert "event.key === \"Escape\"" in SOURCE and "event.key !== \"Tab\"" in SOURCE
assert "querySelectorAll<HTMLElement>" in SOURCE and "element.getClientRects().length > 0" in SOURCE
assert 'role={mobileSidebarOpen || desktopDrawerOpen ? "dialog" : undefined}' in SOURCE
assert 'aria-modal={mobileSidebarOpen || desktopDrawerOpen ? true : undefined}' in SOURCE
assert 'document.body.style.overflow = "hidden"' in SOURCE
assert "closeMobileSidebar(true);" in SOURCE
assert "visibility: hidden" in CSS and "visibility: visible" in CSS

# Desktop collapse removes the sidebar from the workspace as an off-canvas drawer.
assert "grid-template-columns: minmax(0, 1fr)" in ADMIN_CSS
assert ".admin-shell--sidebar-collapsed > .admin-sidebar" in ADMIN_CSS
assert ".admin-shell--sidebar-collapsed > .admin-sidebar.admin-sidebar--desktop-open" in ADMIN_CSS
assert "transform: translateX(0)" in ADMIN_CSS
assert ".admin-shell > .admin-sidebar-backdrop" in ADMIN_CSS
assert "position: fixed" in ADMIN_CSS
assert "transform: translateX(-105%)" in ADMIN_CSS
assert "visibility: hidden" in ADMIN_CSS
assert ".admin-desktop-sidebar-toggle" in ADMIN_CSS
assert ".admin-shell--sidebar-collapsed > .admin-main" in ADMIN_CSS
assert 'aria-label={desktopDrawerOpen ? "Close navigation" : sidebarCollapsed ? "Open navigation" : "Collapse navigation"}' in SOURCE
assert 'aria-expanded={!sidebarCollapsed || desktopDrawerOpen}' in SOURCE
assert 'aria-label={sidebarCollapsed && !desktopDrawerOpen ? "Open navigation" : "Close navigation"}' in SOURCE
assert 'const [desktopDrawerOpen, setDesktopDrawerOpen] = useState(false);' in SOURCE
assert 'admin-sidebar--desktop-open' in SOURCE
assert 'setDesktopDrawerOpen((open) => !open)' in SOURCE
assert 'mobileSidebarOpen || desktopDrawerOpen' in SOURCE
assert "sidebarCollapseRef.current?.focus()" in SOURCE
assert "sidebarExpandRef" not in SOURCE
assert "inert={sidebarCollapsed && !mobileSidebarOpen}" not in SOURCE
assert "aria-hidden={sidebarCollapsed && !mobileSidebarOpen}" not in SOURCE

# Nested panels are visually flattened into subsections, not card-on-card surfaces.
assert ".admin-shell .admin-panel .admin-panel {" in CSS
nested_panel = CSS.split(".admin-shell .admin-panel .admin-panel {", 1)[1].split("}", 1)[0]
for required in ("border: 0", "border-top: 1px solid var(--line)", "background: transparent", "box-shadow: none"):
    assert required in nested_panel, f"Nested panel hierarchy is missing {required}"
for card in (".admin-health-item", ".admin-analytics-card", ".admin-settings-card", ".admin-help-card", ".admin-recovery-card", ".admin-attachment-card"):
    assert card in CSS, f"Flattened content group missing {card}"
assert "align-items: start" in CSS and "align-self: start" in CSS

# Form labels, hints, and controls use a vertical sequence and constrained fluid sizing.
assert ".admin-shell .admin-form-label {" in CSS
label = CSS.split(".admin-shell .admin-form-label {", 1)[1].split("}", 1)[0]
assert "display: block" in label
assert ".admin-shell .admin-form-hint {" in CSS
assert 'max-width: var(--admin-form-measure)' in CSS
assert 'width: 100%' in CSS
assert "fieldset" in GUIDE.lower() and "legend" in GUIDE.lower()
assert "visible label" in GUIDE.lower()
assert "independently scrollable" in GUIDE.lower()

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
assert 'aria-expanded={!sidebarCollapsed || desktopDrawerOpen}' in SOURCE
assert 'aria-label={label} title={sidebarCollapsed ? label : undefined}' in SOURCE
assert 'PanelLeftClose' in SOURCE and 'PanelLeftOpen' in SOURCE
assert ".admin-shell--sidebar-collapsed {" in ADMIN_CSS
assert "@media (max-width: 900px)" in ADMIN_CSS
assert ".admin-sidebar-toggle:focus-visible" in ADMIN_CSS


# Mobile drawer overlays rather than shrinking the main workspace and keeps its own vertical scroll.
for required in (".admin-sidebar--mobile-open", ".admin-sidebar-backdrop", ".admin-mobile-sidebar-toggle", ".admin-mobile-sidebar-close", "position: fixed", "transform: translateX(-105%)", "overflow-y: auto", "@media (prefers-reduced-motion: reduce)"):
    assert required in CSS, f"Mobile navigation drawer is missing {required}"
assert 'className="admin-desktop-sidebar-toggle"' in SOURCE
assert "aria-expanded={!sidebarCollapsed || desktopDrawerOpen}" in SOURCE
assert "aria-expanded={mobileSidebarOpen}" in SOURCE
assert "aria-current={activeSection === id ? \"page\" : undefined}" in SOURCE

# Collapsing the desktop drawer must release the entire grid track to the workspace.
assert ".admin-shell.admin-shell--sidebar-collapsed {" in ADMIN_CSS
assert "grid-template-columns: minmax(0, 1fr) !important" in ADMIN_CSS
assert ".admin-shell.admin-shell--sidebar-collapsed > .admin-main" in ADMIN_CSS
assert "justify-self: stretch" in ADMIN_CSS
assert "max-width: none" in ADMIN_CSS
# Sidebar remains scrollable while its visual scrollbar is hidden.
assert "scrollbar-width: none" in ADMIN_CSS
assert "-ms-overflow-style: none" in ADMIN_CSS
assert ".admin-sidebar::-webkit-scrollbar" in ADMIN_CSS
assert "overflow-y: auto" in ADMIN_CSS


# Repeated directory actions expose the affected account in their accessible names.
assert 'aria-label={(expandedAccountId === user.id ? "Hide details for " : "View details for ") + user.name}' in SOURCE
assert 'aria-label={(user.account_status === "active" ? "Suspend account for " : "Reactivate account for ") + user.name}' in SOURCE
assert 'aria-label={"Change role for " + user.name}' in SOURCE
assert ".admin-table tbody tr:not(.admin-account-details-row):hover > td" in ADMIN_CSS
assert ".admin-table tbody tr:not(.admin-account-details-row):focus-within > td" in ADMIN_CSS
assert ".admin-table tbody tr.admin-account-row--expanded > td" in ADMIN_CSS

 
# Panel labels, filters, and action buttons share a consistent inset instead of touching card edges.
assert "Consistent panel inset: keep labels, filters, and action buttons off the card edges." in CSS
for required in (
    ".admin-settings-intro",
    ".admin-settings-nav",
    ".admin-settings-actions",
    ".admin-help-search",
    ".admin-health-grid",
    ".admin-analytics-metrics",
    ".admin-recovery-grid",
    ".admin-attachment-grid",
    "padding-inline: var(--admin-panel-inset)",
    "margin-inline: var(--admin-panel-inset)",
):
    assert required in CSS, f"Panel content inset is missing {required}"


# The Analytics report establishes the shared visual rhythm for every Admin page.
assert "Report-led consistency across every Admin workspace." in CSS
for required in (
    ".admin-overview-activity",
    ".admin-settings-grid",
    ".admin-help-grid",
    ".admin-recovery-grid",
    ".admin-attachment-grid",
    ".admin-analytics-detail-grid",
    ".admin-health-actions",
    "border-color: var(--line)",
    "min-height: 40px",
    "flex-wrap: wrap",
    "@media (max-width: 760px)",
):
    assert required in CSS, f"Report-led page consistency is missing {required}"


# Security keeps the live controls prominent and moves implementation caveats
# into a disclosure so they do not overwhelm routine account protection tasks.
assert ".admin-security-intro" in CSS
assert "Security coverage &amp; deployment notes" in (ROOT / "backend/web/src/components/AdminSecurityStatus.tsx").read_text(encoding="utf-8")
assert ".admin-security-events" not in CSS
