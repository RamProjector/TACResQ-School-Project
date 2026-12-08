from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "backend/web/src/pages/AdminConsole.tsx"
CSS = ROOT / "backend/web/src/pages/AdminConsole.css"
SESSIONS = ROOT / "backend/web/src/components/AdminAccountSessions.tsx"


def test_directory_page_size_is_user_configurable():
    source = SOURCE.read_text(encoding="utf-8")
    assert "useState<AdminPageSize>(() => readAdminPreferences().directoryPageSize)" in source
    assert source.index("const directoryFilterPending =") < source.index("const filteredUsers =")
    assert 'id="admin-directory-page-size"' in source
    assert 'aria-label="Accounts per page"' in source
    assert "setPage(0); setPageSize(nextPageSize); setPreferences((current) => ({ ...current, directoryPageSize: nextPageSize }))" in source
    assert "getAdminUsersPage(pageSize, page * pageSize" in source
    assert "}, [activeSection, page, pageSize, debouncedQuery, roleFilter]);" in source
    assert '<label className="admin-page-size"><span>Rows</span><select id="admin-directory-page-size" value={pageSize}' in source
    assert "Page {totalUsers === 0 ? 0 : page + 1} of {Math.max(1, Math.ceil(totalUsers / pageSize))}" in source
    assert "up to 25 profiles" not in source


def test_directory_page_size_control_has_visible_keyboard_focus():
    css = CSS.read_text(encoding="utf-8")
    assert ".admin-page-size" in css
    assert ".admin-page-size select:focus-visible" in css


def test_overview_uses_primary_sidebar_navigation_without_duplicate_shortcuts():
    source = SOURCE.read_text(encoding="utf-8")
    assert "function navigateToSection(section: AdminSection, auditQuery?: string)" in source
    assert 'className="admin-panel admin-overview-shortcuts"' in source
    assert 'Review analytics' not in source
    assert 'className="admin-navigation"' in source
    assert 'aria-label="Admin sections"' in source
    assert "Additional Admin workspaces" not in source

def test_mobile_directory_keeps_account_identity_visible_during_horizontal_scroll():
    css = CSS.read_text(encoding="utf-8")
    assert "@media (max-width:760px)" in css
    assert ".admin-table th:first-child" in css
    assert ".admin-table td:first-child" in css
    assert "position:sticky;" in css
    assert "left:0;" in css
    assert "background:#fffefa;" in css


def test_primary_navigation_includes_core_and_settings_workspaces():
    source = SOURCE.read_text(encoding="utf-8")
    nav = source.split("const adminSections:", 1)[1].split("];", 1)[0]
    for label in ("Overview", "Users & roles", "System logs", "Security"):
        assert f'label: "{label}"' in nav
    assert 'label: "Analytics & reports"' not in nav
    assert "Data & continuity" not in nav
    assert '{ id: "account-requests", label: "Account requests", icon: "account-requests" }' in nav
    assert 'label: "Device security"' not in nav
    assert 'label: "Settings"' in nav
    resolver = source.split("function resolveAdminSection", 1)[1].split("\n}", 1)[0]
    assert '["overview", "users", "account-requests", "audit", "security", "settings"]' in resolver
    assert ': "overview";' in resolver


def test_admin_settings_preferences_have_real_presentation_effects_and_responsive_styles():
    css = CSS.read_text(encoding="utf-8")
    assert ".admin-shell--compact .admin-table th" in css
    assert ".admin-shell--high-contrast" in css
    assert ".admin-shell--reduced-motion" in css
    assert ".admin-shell--hide-context-help" in css
    assert ".admin-context-help summary:focus-visible" in css
    assert ".admin-settings-grid" in css
    assert ".admin-help-grid" in css
    assert "@media (max-width:520px)" in css






def test_directory_account_details_are_expandable_and_show_user_logs_and_sessions():
    source = SOURCE.read_text(encoding="utf-8")
    assert "const [expandedAccountId, setExpandedAccountId] = useState<number | null>(null);" in source
    assert 'aria-expanded={expandedAccountId === user.id}' in source
    assert 'aria-controls={"admin-account-details-" + user.id}' in source
    assert 'aria-label={"Details for " + user.name}' in source
    assert "Profile identifier" in source
    assert "Account role" in source
    assert "Account created" in source
    assert "Operational duty status" not in source
    assert "Duty status" not in source
    assert "admin-account-details-panel" in CSS.read_text(encoding="utf-8")
    assert "admin-account-details:focus-visible" in CSS.read_text(encoding="utf-8")
    assert "getAdminInvestigationEventsPage(10, 0, \"\", \"all\", \"all\", null, null, user.id, null, null)" in source
    assert "getAdminInvestigationEventsPage(10, 0, \"\", \"all\", \"all\", null, null, null, user.id, null)" in source
    assert "accountActivityRequestVersion.current" in source
    assert "admin-account-activity__results" in CSS.read_text(encoding="utf-8")
    assert '<AdminAccountSessions key={user.id}' in source
    assert "Suspend account for" not in source
    assert "Reactivate account for" not in source
    assert "Recent suspension activity" not in source


def test_account_details_keep_activity_flat_and_session_labels_concise():
    source = SOURCE.read_text(encoding="utf-8")
    css = CSS.read_text(encoding="utf-8")
    sessions = SESSIONS.read_text(encoding="utf-8")
    assert "View activity" in source
    assert "Hide activity" in source
    assert "No events in connected sources." in source
    assert "matching log entries" not in source
    results_style = css.split(".admin-account-activity__results {", 1)[1].split("}", 1)[0]
    assert "border:0" in results_style
    assert "border-top:1px solid #e8ece5" in results_style
    assert "border-radius:0" in results_style
    assert "background:transparent" in results_style
    assert "Record present" not in sessions
    assert "Session records for {accountName}" not in sessions
    assert "No sessions were returned by Supabase Auth." in sessions


def test_overview_uses_admin_snapshot_language_and_custom_icons():
    source = SOURCE.read_text(encoding="utf-8")
    assert 'aria-label="Administration snapshot"' in source
    assert 'aria-label="Operational snapshot"' not in source
    assert '<AdminNavigationIcon name="audit" size={18} /> Recent recorded activity' in source
    assert '<AdminNavigationIcon name="users" size={19} /> Account directory' in source
    assert "<small>Directory results</small>" not in source
    assert "No matching records today." in source


def test_directory_refresh_invalidates_old_filter_timestamp_and_expanded_row():
    source = SOURCE.read_text(encoding="utf-8")
    refresh_start = source.split("const refresh = useCallback", 1)[1].split("}, [activeSection, page, pageSize, debouncedQuery, roleFilter]);", 1)[0]
    assert "setDirectoryLoadedAt(null);" in refresh_start
    assert "setUsers([]);" in refresh_start
    assert "setTotalUsers(0);" in refresh_start
    assert refresh_start.index("setUsers([]);") < refresh_start.index("getAdminUsersPage(pageSize")
    assert "setExpandedAccountId(null);" in refresh_start
    assert refresh_start.index("setDirectoryLoadedAt(null);") < refresh_start.index("getAdminUsersPage(pageSize")
    assert "Last successful retrieval:" in source



def test_directory_rows_are_scoped_to_the_active_server_query_before_effects_run():
    source = SOURCE.read_text(encoding="utf-8")
    assert 'const [directoryResultsKey, setDirectoryResultsKey] = useState<string | null>(null);' in source
    assert 'const directoryRequestKey = JSON.stringify([page, pageSize, debouncedQuery, roleFilter]);' in source
    assert 'directoryResultsKey !== directoryRequestKey' in source
    assert 'const filteredUsers = directoryFilterPending ? [] : users;' in source
    refresh = source.split("const refresh = useCallback", 1)[1].split("}, [activeSection, page, pageSize, debouncedQuery, roleFilter]);", 1)[0]
    assert "setDirectoryResultsKey(null);" in refresh
    assert 'setDirectoryResultsKey(JSON.stringify([page, pageSize, debouncedQuery, roleFilter]));' in refresh
    assert refresh.index("setDirectoryResultsKey(null);") < refresh.index("getAdminUsersPage(pageSize")
    assert refresh.index("setDirectoryLoadedAt(new Date().toISOString());") < refresh.index("setDirectoryResultsKey(JSON.stringify")
    assert 'directoryFilterPending ? "Updating account results…"' in source



def test_directory_error_state_offers_an_inline_retry():
    source = SOURCE.read_text(encoding="utf-8")
    assert 'directoryError && <button className="admin-filter-reset"' in source
    assert 'onClick={() => { void refresh(); }} disabled={refreshing}>Retry account directory</button>' in source
    assert 'role="region" aria-label="Account results; horizontally scrollable" tabIndex={0} aria-busy={loading || refreshing || directoryFilterPending}' in source
    assert 'aria-describedby="admin-directory-status"' in source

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
