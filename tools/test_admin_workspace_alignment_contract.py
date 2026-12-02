from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminResolution.css").read_text(encoding="utf-8")
COMPOSITION = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")


def test_every_admin_page_uses_one_activity_log_aligned_workspace_frame():
    assert "--admin-page-gutter: clamp(16px, 2vw, 30px);" in CSS
    assert "--admin-page-gap: 18px;" in CSS
    assert ".admin-workspace {" in CSS
    assert "flex-direction: column;" in CSS
    assert "padding: clamp(20px, 2.4vw, 34px) var(--admin-page-gutter) 32px;" in CSS
    assert ".admin-workspace > .audit-page {" in CSS
    assert "padding-inline: 0;" in CSS
    assert ".admin-workspace > [hidden] { display: none !important; }" in CSS


def test_nested_summary_and_content_cards_are_flattened_without_hiding_data():
    for selector in (
        ".admin-workspace .admin-settings-card,",
        ".admin-workspace .admin-analytics-card,",
        ".admin-workspace .admin-recovery-card,",
        ".admin-workspace .admin-attachment-card,",
        ".admin-workspace .admin-health-item",
        ".admin-workspace .admin-help-card",
    ):
        assert selector in CSS
    assert "background: transparent;" in CSS
    assert "box-shadow: none;" in CSS
    assert ".admin-workspace .admin-table tbody td { padding-block: 13px; }" in CSS


def test_redundant_overview_shortcuts_and_duplicate_page_titles_are_removed():
    assert 'className="admin-overview-shortcuts"' not in SOURCE
    assert '<h2 id="admin-user-management-title"><Users size={19} /> Account directory</h2>' in SOURCE
    assert '<h2 id="admin-security-page-title"><ShieldCheck size={20} /> Account protection</h2>' in SOURCE
    assert 'aria-label="Admin sections"' in SOURCE


def test_responsive_gutters_and_keyboard_focus_are_preserved():
    for breakpoint in ("@media (max-width: 760px)", "@media (max-width: 520px)", "@media (prefers-reduced-motion: reduce)"):
        assert breakpoint in CSS
    assert ".admin-workspace :where(button, input, select, textarea, summary):focus-visible" in CSS
    assert "box-shadow: inset 0 0 0 2px #789b80;" in CSS

def test_nested_workspace_sections_share_spacing_and_reflow_without_overflow():
    assert ".admin-workspace > .admin-overview-grid {" in CSS
    assert "grid-template-columns: repeat(2, minmax(0, 1fr));" in CSS
    assert ".admin-workspace > .admin-overview-grid > .admin-panel {" in CSS
    assert ".admin-workspace .admin-settings-subsection {" in CSS
    assert ".admin-workspace .admin-settings-status > strong {" in CSS
    assert "overflow-wrap: anywhere;" in CSS
    assert "@media (max-width: 900px)" in CSS
    assert ".admin-workspace > .admin-overview-grid {" in CSS
    assert "grid-template-columns: minmax(0, 1fr);" in CSS


def test_page_specific_compositions_are_distinct_and_responsive():
    for selector in (
        ".admin-workspace .admin-overview-grid {",
        ".admin-workspace .admin-metrics {",
        ".admin-workspace #admin-user-management > .admin-toolbar {",
        ".admin-workspace .admin-analytics-metrics {",
        ".admin-workspace .admin-analytics-detail-grid {",
        ".admin-workspace > .admin-security-intro {",
        ".admin-workspace .admin-settings-nav,",
        ".admin-workspace .admin-continuity-nav {",
    ):
        assert selector in COMPOSITION
    assert "grid-template-columns: minmax(0, 1.12fr) minmax(320px, .88fr);" in COMPOSITION
    assert "grid-template-columns: repeat(4, minmax(0, 1fr));" in COMPOSITION
    assert "grid-template-columns: minmax(240px, 1fr) minmax(150px, 190px) minmax(100px, 120px) auto;" in COMPOSITION
    assert "@media (max-width: 1100px)" in COMPOSITION
    assert "@media (max-width: 760px)" in COMPOSITION
    assert "@media (max-width: 520px)" in COMPOSITION


def test_page_composition_styles_are_loaded_after_shared_resolution_styles():
    resolution_import = 'import "./AdminResolution.css";'
    composition_import = 'import "./AdminPageComposition.css";'
    assert resolution_import in SOURCE
    assert composition_import in SOURCE
    assert SOURCE.index(resolution_import) < SOURCE.index(composition_import)
    assert "/* Page-specific composition pass:" not in CSS
    assert "/* Page-specific composition pass:" in COMPOSITION
    assert ".admin-workspace #admin-user-management > .admin-toolbar {" in COMPOSITION


def test_settings_workspace_is_a_separate_controlled_presentation_component():
    component_path = ROOT / "backend/web/src/pages/AdminSettingsWorkspace.tsx"
    component = component_path.read_text(encoding="utf-8")
    assert 'import AdminSettingsWorkspace from "@/pages/AdminSettingsWorkspace";' in SOURCE
    assert "settingsPage={settingsPage}" in SOURCE
    assert "onDirectoryPageSizeChange={(next) => {" in SOURCE
    assert "onReset={resetPreferences}" in SOURCE
    assert "onSave={savePreferences}" in SOURCE
    assert 'type AdminSettingsPage = "general" | "accessibility" | "notifications" | "privacy";' not in SOURCE
    settings_types = (ROOT / "backend/web/src/pages/adminSettingsTypes.ts").read_text(encoding="utf-8")
    assert "export type AdminSettingsPage =" in settings_types
    assert "export type AdminPreferences =" in settings_types
    assert 'aria-label="Settings pages"' in component
    assert 'aria-current={settingsPage === id ? "page" : undefined}' in component
    assert "onDensityChange" in component
    assert "onReducedMotionChange" in component
    assert "onHighContrastChange" in component
    assert "onDirectoryPageSizeChange" in component
    assert "Data subject rights and request handling" in component
    assert "Emergency alert delivery" in component
    assert "localStorage" not in component
    assert "@/lib/supabase" not in component
    assert "Data subject rights and request handling" not in SOURCE
    assert "Emergency alert delivery" not in SOURCE

def test_notification_center_is_extracted_and_keeps_data_mutations_parent_controlled():
    component_path = ROOT / "backend/web/src/pages/AdminNotificationCenter.tsx"
    component = component_path.read_text(encoding="utf-8")
    assert 'import AdminNotificationCenter from "@/pages/AdminNotificationCenter";' in SOURCE
    assert "<AdminNotificationCenter" in SOURCE
    assert "onOpenChange={handleNotificationOpenChange}" in SOURCE
    assert "onRefresh={() => void refreshNotifications()}" in SOURCE
    assert "onMarkRead={(id) => void markNotificationRead(id)}" in SOURCE
    assert "getMyAdminNotifications" not in component
    assert "markMyAdminNotificationRead" not in component
    assert "AdminInboxNotification" in component
    assert 'aria-label="Filter notifications"' in component
    assert 'aria-pressed={filter === "unread"}' in component
    assert "No unread notifications." in component
    assert 'aria-label="Refresh notifications"' in component
    assert "Escape" in component
    assert "notificationPanelRef" not in SOURCE
    assert "notificationButtonRef" not in SOURCE
    assert ".admin-notification-filters" in (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")


if __name__ == "__main__":
    contract_tests = sorted(
        (name, test)
        for name, test in globals().items()
        if name.startswith("test_") and callable(test)
    )
    if not contract_tests:
        raise SystemExit("No Admin contract tests were discovered.")
    for name, test in contract_tests:
        test()
        print(f"PASS {name}")
    print(f"Passed {len(contract_tests)} Admin contract tests.")
