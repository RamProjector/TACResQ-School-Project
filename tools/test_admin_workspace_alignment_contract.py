from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
RESOLUTION = (ROOT / "backend/web/src/pages/AdminResolution.css").read_text(encoding="utf-8")
COMPOSITION = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")
NAV_ICON = (ROOT / "backend/web/src/components/AdminNavigationIcon.tsx").read_text(encoding="utf-8")


def test_admin_workspace_uses_one_aligned_frame():
    assert "--admin-page-gutter: clamp(16px, 2vw, 30px);" in RESOLUTION
    assert "--admin-page-gap: 18px;" in RESOLUTION
    assert ".admin-workspace {" in RESOLUTION
    assert "flex-direction: column;" in RESOLUTION
    assert "padding: clamp(20px, 2.4vw, 34px) var(--admin-page-gutter) 32px;" in RESOLUTION
    assert ".admin-workspace > .audit-page {" in RESOLUTION
    assert "padding-inline: 0;" in RESOLUTION
    assert ".admin-workspace > [hidden] { display: none !important; }" in RESOLUTION


def test_nested_panels_are_flattened_without_redundant_card_surfaces():
    assert ".admin-shell .admin-panel .admin-panel {" in RESOLUTION
    nested = RESOLUTION.split(".admin-shell .admin-panel .admin-panel {", 1)[1].split("}", 1)[0]
    for marker in ("border: 0", "border-top: 1px solid var(--line)", "background: transparent", "box-shadow: none"):
        assert marker in nested, f"Nested panel hierarchy is missing {marker}"


def test_current_overview_directory_and_logs_have_distinct_compositions():
    for selector in (
        ".admin-workspace .admin-overview-grid {",
        ".admin-workspace .admin-metrics {",
        ".admin-workspace #admin-user-management > .admin-toolbar {",
    ):
        assert selector in COMPOSITION, f"Missing current Admin composition: {selector}"
    audit_source = (ROOT / "backend/web/src/pages/AuditLogsPage.tsx").read_text(encoding="utf-8")
    for selector in (
        ".admin-activity-log__heading",
        ".admin-activity-log__filters",
        ".admin-activity-log__filter-primary",
        ".admin-activity-log__filter-secondary",
        ".admin-activity-log__date-range",
        ".admin-activity-log__technical-filters",
        ".admin-activity-log__pagination",
        ".admin-activity-log__record-context",
    ):
        assert selector in COMPOSITION or selector in audit_source, f"System logs layout is missing {selector}"
    assert 'className="admin-panel admin-activity-log"' in audit_source
    assert 'id="admin-system-logs-title"' in audit_source
    assert "min-height: 42px;" in COMPOSITION
    assert '.admin-workspace .admin-activity-log__heading' in COMPOSITION
    assert 'import "./AuditLogsPage.css";' not in audit_source
    assert "audit-page__" not in audit_source and "audit-event-card__" not in audit_source
    assert ".admin-workspace .admin-panel.admin-activity-log { overflow: visible; }" in COMPOSITION
    assert "@media (min-width: 761px) and (max-width: 1450px)" in COMPOSITION
    assert "nth-child(4)" in COMPOSITION and "nth-child(5)" in COMPOSITION


def test_primary_navigation_keeps_overview_analytics_and_admin_workspaces_distinct():
    nav = SOURCE.split("const adminSections:", 1)[1].split("];", 1)[0]
    expected = ('label: "Overview"', 'label: "Analytics & reports"', 'label: "Users & roles"', 'label: "System logs"', 'label: "Settings"')
    for marker in expected:
        assert marker in nav
    assert 'id: "analytics", label: "Analytics & reports", icon: "analytics"' in nav
    assert '"analytics"' in NAV_ICON and 'name === "analytics"' in NAV_ICON
    assert '["overview", "analytics", "users", "audit", "settings"]' in SOURCE
    for removed in ("Data & continuity", 'label: "Security"', 'label: "Device security"'):
        assert removed not in nav


def test_analytics_reporting_remains_period_scoped_and_distinct_from_overview():
    assert 'id: "analytics", label: "Analytics & reports", icon: "analytics"' in SOURCE
    assert 'id="admin-analytics-title"' in SOURCE
    assert "Request performance" in SOURCE
    assert "Current status of requests created in this period; not a historical status timeline." in SOURCE
    assert "No daily request data for this period." in SOURCE
    assert 'analytics.daily_requests.length === 1 ? " admin-analytics-bars--single"' in SOURCE
    assert ".admin-analytics-bars--single .admin-analytics-bar-column { flex:0 0 40px; max-width:40px; }" in (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")
    assert "Loading analytics…" in SOURCE
    assert "If the problem continues, ask the system maintainer" not in SOURCE


def test_responsive_gutters_and_keyboard_focus_are_preserved():
    for breakpoint in ("@media (max-width: 760px)", "@media (max-width: 520px)", "@media (prefers-reduced-motion: reduce)"):
        assert breakpoint in RESOLUTION
    assert ".admin-workspace :where(button, input, select, textarea, summary):focus-visible" in RESOLUTION
    assert "overflow-wrap: anywhere;" in RESOLUTION
    assert "@media (max-width: 900px)" in RESOLUTION


def test_shared_resolution_styles_load_before_page_composition_styles():
    assert 'import "./AdminResolution.css";' in SOURCE
    assert 'import "./AdminPageComposition.css";' in SOURCE
    assert SOURCE.index('import "./AdminResolution.css";') < SOURCE.index('import "./AdminPageComposition.css";')


def test_retired_device_security_route_is_not_a_primary_workspace():
    assert '"security"' not in SOURCE.split("type AdminSection =", 1)[1].split(";", 1)[0]
    assert '"security"' not in SOURCE.split("const adminSections:", 1)[1].split("];", 1)[0]
    assert '"security"' not in SOURCE.split("function resolveAdminSection", 1)[1].split("\n}", 1)[0]
    assert "AdminDeviceSecurity" not in SOURCE
    assert not (ROOT / "backend/web/src/components/AdminDeviceSecurity.tsx").exists()
    assert not (ROOT / "backend/web/src/components/AdminDeviceSecurity.css").exists()
