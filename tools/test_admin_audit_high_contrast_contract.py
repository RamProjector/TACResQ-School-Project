from pathlib import Path

css = Path("backend/web/src/pages/AdminConsole.css").read_text()

required_selectors = [
    ".admin-shell--high-contrast .audit-page__filters",
    ".admin-shell--high-contrast .audit-page__filter-primary",
    ".admin-shell--high-contrast .audit-page__filter-secondary",
    ".admin-shell--high-contrast .audit-page__technical-filters",
    ".admin-shell--high-contrast .audit-page__active-filters",
    ".admin-shell--high-contrast .audit-event-card",
    ".admin-shell--high-contrast .audit-event-card__details",
    ".admin-shell--high-contrast .audit-page__date-presets button[aria-pressed=\"true\"]",
    ".admin-shell--high-contrast .audit-page__pagination button:focus-visible",
    ".admin-shell--high-contrast .audit-event-card__references button:focus-visible",
]

missing = [selector for selector in required_selectors if selector not in css]
assert not missing, f"Missing audit high-contrast coverage: {missing}"
assert "outline:3px solid #8a321c" in css
assert "background:#e4f0e5" in css

page = Path("backend/web/src/pages/AuditLogsPage.tsx").read_text()
for removed in ("audit-page__coverage", "audit-page__lifecycle", "audit-page__lifecycle-pagination"):
    assert removed not in page, f"Removed Activity Log content must not remain in the rendered page: {removed}"

print("Admin audit high-contrast contract: passed")
