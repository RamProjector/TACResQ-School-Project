from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
STYLES = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")


def test_top_level_navigation_updates_the_route_and_moves_keyboard_focus():
    assert "const adminHeadingRef = useRef<HTMLHeadingElement>(null);" in SOURCE
    assert "if (locationChanged) adminHeadingRef.current?.focus();" in SOURCE
    assert '<h1 ref={adminHeadingRef} tabIndex={-1}>' in SOURCE
    assert "window.history.pushState" in SOURCE
    assert 'if (url.searchParams.get("adminPage") !== route) url.searchParams.set("adminPage", route);' in SOURCE
    assert 'if (url.toString() !== window.location.href) {' in SOURCE
    resolver = SOURCE.split("function resolveAdminSection", 1)[1].split("\n}", 1)[0]
    assert '["overview", "users", "audit", "flowchart", "settings"]' in resolver
    assert 'if (route === "audit-logs") return "audit";' in resolver
    assert ': "overview";' in resolver


def test_mobile_drawer_stays_hidden_until_open_and_supports_escape_and_backdrop():
    for marker in (
        ".admin-sidebar.admin-sidebar--mobile-open",
        "transform:translateX(-105%);",
        "visibility:hidden;",
        "visibility:visible;",
        ".admin-mobile-sidebar-toggle",
        ".admin-mobile-sidebar-close",
        ".admin-sidebar-backdrop",
        "@media (max-width:900px)",
        "@media (prefers-reduced-motion:reduce)",
    ):
        assert marker in STYLES, f"Missing responsive Admin navigation styling: {marker}"
    assert 'document.addEventListener("keydown", closeOnEscape)' in SOURCE
    assert 'event.key === "Escape"' in SOURCE
    assert 'document.addEventListener("keydown", closeOnEscape)' in SOURCE
    assert 'aria-label="Open navigation"' in SOURCE
    assert 'aria-label="Close navigation"' in SOURCE
    assert 'aria-label="Primary navigation"' in SOURCE


def test_navigation_items_keep_accessible_names_and_current_page_state():
    assert '<nav className="admin-navigation" aria-label="Admin sections">' in SOURCE
    assert 'aria-label={label} title={sidebarCollapsed ? label : undefined}' in SOURCE
    assert 'aria-current={activeSection === id ? "page" : undefined}' in SOURCE
    nav = SOURCE.split("const adminSections:", 1)[1].split("];", 1)[0]
    for label in ("Overview", "Users & roles", "System logs", "IDS/IPS flowchart", "Settings"):
        assert f'label: "{label}"' in nav
