from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
RESOLUTION = (ROOT / "backend/web/src/pages/AdminResolution.css").read_text(encoding="utf-8")
COMPOSITION = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")
AUDIT_CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")


def test_four_page_admin_workspace_uses_one_aligned_frame():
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


def test_current_overview_directory_flowchart_and_logs_have_distinct_compositions():
    for selector in (
        ".admin-workspace .admin-overview-grid {",
        ".admin-workspace .admin-metrics {",
        ".admin-workspace #admin-user-management > .admin-toolbar {",
        ".admin-workspace .admin-ips-flowchart__steps {",
        ".admin-workspace .admin-ips-flowchart__branches {",
    ):
        assert selector in COMPOSITION, f"Missing current Admin composition: {selector}"
    for selector in (
        ".audit-page__filters",
        ".audit-page__filter-primary",
        ".audit-page__filter-secondary",
        ".audit-page__date-range",
        ".audit-page__technical-filters",
        ".audit-page__pagination",
    ):
        assert selector in AUDIT_CSS, f"System logs layout is missing {selector}"


def test_removed_workspaces_do_not_return_to_primary_navigation():
    nav = SOURCE.split("const adminSections:", 1)[1].split("];", 1)[0]
    expected = ('label: "Overview"', 'label: "Users & roles"', 'label: "System logs"', 'label: "IDS/IPS flowchart"')
    for marker in expected:
        assert marker in nav
    for removed in ("Analytics & reports", "Data & continuity", "Settings", 'label: "Security"'):
        assert removed not in nav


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

def test_system_logs_fit_laptop_content_width_without_hiding_event_details():
    audit = (ROOT / "backend/web/src/pages/AuditLogsPage.css").read_text(encoding="utf-8")
    assert "@media (min-width: 761px) and (max-width: 1450px)" in audit
    assert ".audit-page .audit-page__table {\n    width: 100%;\n    min-width: 0;" in audit
    assert ".audit-page .audit-page__table th:nth-child(4)" in audit
    assert ".audit-page .audit-page__table td:nth-child(5)" in audit
    assert ".audit-page .audit-page__event-cell" in audit
    assert ".audit-page .audit-page__advanced-grid" in audit
    assert "@media (max-width: 760px)" in audit
    assert ".audit-page .audit-page__pagination > div" in audit
