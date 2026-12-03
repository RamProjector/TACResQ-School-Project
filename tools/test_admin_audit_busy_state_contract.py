from pathlib import Path

source = Path("backend/web/src/pages/AuditLogsPage.tsx").read_text()

page_start = source.index('<section className="admin-panel admin-activity-log" aria-labelledby="admin-system-logs-title" aria-busy={loading}>')
page_end = source.index('</section>', page_start)
page = source[page_start:page_end]

assert "aria-busy={loading}" in page, "Audit history must expose active query state"
assert 'className="admin-activity-log__summary" role="status" aria-live="polite"' in source, "Audit query summary must remain politely announced"
assert 'role="alert"' in source, "Audit query failures must remain announced"

print("Admin audit query busy-state contract: passed")

assert "aria-busy={loading}" in source, "The consolidated Activity Log feed must expose its busy state."
