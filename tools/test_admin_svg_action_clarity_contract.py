from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONSOLE = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
NOTIFICATIONS = (ROOT / "backend/web/src/pages/AdminNotificationCenter.tsx").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")

shortcuts = CONSOLE.split('<div className="admin-overview-shortcuts__grid">', 1)[1].split("</div>", 1)[0]
assert '<AdminNavigationIcon name="users" size={20} />' in shortcuts
assert '<AdminNavigationIcon name="audit" size={20} />' in shortcuts
assert "Manage accounts" in shortcuts and "Investigate system logs" in shortcuts
assert shortcuts.count("<ArrowRight") == 2
assert "→" not in shortcuts
assert '.admin-overview-shortcuts__grid button > svg:last-child' in CSS

# The persistent inbox header refresh remains available during an error.
# Do not render a second retry control for the same refresh operation.
assert 'aria-label="Refresh notifications"' in NOTIFICATIONS
error_state = NOTIFICATIONS.split('className="admin-notification-state admin-notification-state--error"', 1)[1].split("</div>", 1)[0]
assert "{error}" in error_state
assert "onRefresh" not in error_state
assert ">Try again<" not in NOTIFICATIONS

print("Admin SVG shortcut and duplicate-action contracts passed.")
