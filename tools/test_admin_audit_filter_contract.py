from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
FILTERS = (ROOT / "backend/web/src/lib/adminAuditFilters.ts").read_text(encoding="utf-8")
AUDIT_PAGE = (ROOT / "backend/web/src/pages/AuditLogsPage.tsx").read_text(encoding="utf-8")
APP_ACTION_MIGRATION = (ROOT / "supabase/migrations/20261123045611_20261122230000_app_action_audit_coverage.sql").read_text(encoding="utf-8")
ADMIN_CSS = (ROOT / "backend/web/src/pages/AdminPageComposition.css").read_text(encoding="utf-8")

# The validator must reject malformed calendar dates and impossible dates,
# while allowing either boundary to be omitted.
assert r"/^\d{4}-\d{2}-\d{2}$/" in FILTERS
assert "getUTCFullYear() === year" in FILTERS
assert "getUTCMonth() === month - 1" in FILTERS
assert "getUTCDate() === day" in FILTERS
assert "The start date must be on or before the end date." in FILTERS

# Invalid ranges must stop before the protected RPC is called.
assert "getAuditDateRangeError(from, to)" in AUDIT_PAGE
assert "if (dateRangeError || idFilterError)" in AUDIT_PAGE
assert 'setError(dateRangeError || idFilterError || "Invalid audit filter.")' in AUDIT_PAGE
assert "Boolean(dateRangeError || idFilterError)" in AUDIT_PAGE
assert "getAdminInvestigationEventsPage(" in AUDIT_PAGE
assert 'new URLSearchParams(window.location.search).get("auditQuery")' in AUDIT_PAGE
assert 'url.searchParams.delete("auditQuery")' in AUDIT_PAGE
assert 'window.history.replaceState(window.history.state, "", url.toString())' in AUDIT_PAGE

# Keyboard focus and reduced-motion preferences must be explicitly respected.
assert ":focus-visible" in ADMIN_CSS
assert "prefers-reduced-motion: reduce" in ADMIN_CSS

print("Admin audit filter and accessibility source contract passed.")


# Quick ranges use the fixed Manila calendar and remain accessible as a button group.
assert 'function manilaDateOffset(daysAgo: number)' in AUDIT_PAGE
assert 'timeZone: "Asia/Manila"' in AUDIT_PAGE
assert 'function isDatePresetSelected(days: number, from: string, to: string)' in AUDIT_PAGE
assert 'role="group" aria-label="Quick date range"' in AUDIT_PAGE
assert 'aria-pressed={isDatePresetSelected(days, from, to)}' in AUDIT_PAGE
assert 'setFrom(manilaDateOffset(days - 1)); setTo(manilaDateOffset(0));' in AUDIT_PAGE
assert '.admin-workspace .admin-activity-log .admin-activity-log__date-presets button[aria-pressed="true"]' in ADMIN_CSS
assert '.admin-workspace .admin-activity-log :is(button' in ADMIN_CSS and ":focus-visible" in ADMIN_CSS

# Results and metadata are invalidated immediately, before the debounced request.
query_effect_marker = AUDIT_PAGE.index("// Invalidate the prior result as soon as filters/page change")
query_effect_start = AUDIT_PAGE.rfind("useEffect(() => {", 0, query_effect_marker)
query_effect_end = AUDIT_PAGE.index("}, [page, query, category, source, from, to, actorId, targetId, incidentId, actorFilterId, targetFilterId, incidentFilterId, idFilterError, refreshVersion, dateRangeError]);", query_effect_start)
query_effect = AUDIT_PAGE[query_effect_start:query_effect_end]
assert query_effect.index("setEvents([]);") < query_effect.index("window.setTimeout")
assert query_effect.index("setTotal(0);") < query_effect.index("window.setTimeout")
assert query_effect.index("setLoading(true);") < query_effect.index("window.setTimeout")

# The displayed refresh timestamp belongs only to the currently applied query.
assert "setLastSuccessfulRefresh(null);" in AUDIT_PAGE
assert "setLastSuccessfulRefresh(new Date().toISOString());" in AUDIT_PAGE

# Disclosure controls only reference a details region while that region is mounted.
assert 'aria-controls={expanded === event.event_id ? "audit-event-details-" + event.event_id : undefined}' in AUDIT_PAGE
assert '{expanded === event.event_id && (' in AUDIT_PAGE


# Clipboard success/error feedback is scoped to the active audit query.
query_effect_marker = AUDIT_PAGE.index("// Invalidate the prior result as soon as filters/page change")
query_effect_start = AUDIT_PAGE.rfind("useEffect(() => {", 0, query_effect_marker)
query_effect_end = AUDIT_PAGE.index("}, [page, query, category, source, from, to, actorId, targetId, incidentId, actorFilterId, targetFilterId, incidentFilterId, idFilterError, refreshVersion, dateRangeError]);", query_effect_start)
query_effect = AUDIT_PAGE[query_effect_start:query_effect_end]
assert query_effect.index("setCopiedEventId(null);") < query_effect.index("if (dateRangeError || idFilterError)")
assert query_effect.index("setCopyError(null);") < query_effect.index("if (dateRangeError || idFilterError)")


# An asynchronous clipboard result must not restore feedback for an event that
# disappeared from the active investigation result set while copying.
assert "const visibleEventIds = useRef<Set<string>>(new Set());" in AUDIT_PAGE
assert "visibleEventIds.current = new Set(events.map((event) => String(event.event_id)));" in AUDIT_PAGE
copy_handler = AUDIT_PAGE.split("async function copyEventId(eventId: string)", 1)[1].split("\n  }", 1)[0]
assert "if (visibleEventIds.current.has(eventId)) setCopiedEventId(eventId);" in copy_handler
assert "if (!visibleEventIds.current.has(eventId)) return;" in copy_handler


# Correlation and provider request references are searchable from the expanded
# event details. The server-side query searches the JSON details payload, so
# this action finds records sharing the exact reference without inventing links.
for marker in (
    'function getTechnicalReference(event: AdminInvestigationEvent, key: string): string | null',
    'getTechnicalReference(event, "correlation_id")',
    'getTechnicalReference(event, "auth_session_id")',
    'aria-label="Find events from this Auth session"',
    'findRelatedEvents(getTechnicalReference(event, "auth_session_id") || "")',
    'getTechnicalReference(event, "provider_request_id")',
    'aria-label="Find events with this correlation ID"',
    'aria-label="Find events with this provider request ID"',
    'findRelatedEvents(getTechnicalReference(event, "correlation_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "provider_request_id") || "")',
):
    assert marker in AUDIT_PAGE, f"Missing searchable investigation reference behavior: {marker}"

# The seventh, metadata-only app-action source must be described accurately in
# the UI and operator guide without implying comprehensive activity tracking.
assert 'app_action_audit_logs: "App actions"' in AUDIT_PAGE
# The App actions source selector remains backed by
# the migration that extends the protected investigation RPC, not just a label.
assert "'app_action_audit_logs'" in APP_ACTION_MIGRATION
assert "FROM public.app_action_audit_logs AS a" in APP_ACTION_MIGRATION
assert "'notification_marked_read' THEN 'Notification marked as read'" in APP_ACTION_MIGRATION
assert 'Object.entries(value as Record<string, unknown>)' in AUDIT_PAGE
assert 'boundedAuditText(formatDetailLabel(key)) + ": " + formatDetailValue(item, depth + 1)' in AUDIT_PAGE


# Actor, target, and incident filters must reach the protected server query.
# Empty values mean "all"; malformed, non-positive, fractional, or unsafe IDs
# are rejected locally rather than silently becoming an unfiltered request.
assert "function parseOptionalPositiveId(value: string): number | null" in AUDIT_PAGE
assert r"/^[1-9]\d*$/.test(value)" in AUDIT_PAGE
assert "Number.isSafeInteger(parsed)" in AUDIT_PAGE
for marker in (
    'const [actorId, setActorId] = useState("")',
    'const [targetId, setTargetId] = useState("")',
    'const [incidentId, setIncidentId] = useState("")',
    "const actorFilterId = parseOptionalPositiveId(actorId)",
    "const targetFilterId = parseOptionalPositiveId(targetId)",
    "const incidentFilterId = parseOptionalPositiveId(incidentId)",
    "Actor, target, and incident filters must be positive whole numbers.",
    "actorFilterId,",
    "targetFilterId,",
    "incidentFilterId,",
    'Actor profile ID',
    'Target profile ID',
    'Incident ID',
    'setActorId("")',
    'setTargetId("")',
    'setIncidentId("")',
    "idFilterError",
):
    assert marker in AUDIT_PAGE, f"Missing server-backed audit identifier filter contract: {marker}"

# Defense-in-depth rendering must suppress credential, message, attachment,
# and precise-location keys even if an upstream event detail is misconfigured.
assert "SENSITIVE_AUDIT_DETAIL_KEY" in AUDIT_PAGE
for sensitive_key in ("access_token", "refresh_token", "authorization", "cookie", "otp", "device_token", "message_body", "attachment_bytes", "raw_payload", "latitude", "longitude"):
    assert sensitive_key in AUDIT_PAGE, f"Audit detail renderer must redact {sensitive_key}"
assert "safeEntries = entries.filter(([key]) => !isSensitiveAuditDetailKey(key))" in AUDIT_PAGE
assert "sensitive field" in AUDIT_PAGE


# Key normalization must also catch camelCase/PascalCase and punctuation
# variants emitted by JSON serializers.
assert "function isSensitiveAuditDetailKey(key: string)" in AUDIT_PAGE
assert '.replace(/([a-z0-9])([A-Z])/g, "$1_$2")' in AUDIT_PAGE
assert "entries.filter(([key]) => !isSensitiveAuditDetailKey(key))" in AUDIT_PAGE
assert '.replace(/[^a-zA-Z0-9]+/g, "_")' in AUDIT_PAGE
assert ".toLowerCase()" in AUDIT_PAGE


# Activity Log is a focused report view: no duplicate coverage essay or
# second lifecycle panel, while lifecycle rows remain available in the feed.
assert '<section className="admin-panel admin-activity-log" aria-labelledby="admin-system-logs-title" aria-busy={loading}>' in AUDIT_PAGE
assert 'id="audit-page-title"' not in AUDIT_PAGE
assert "Audit coverage and limitations" not in AUDIT_PAGE
assert "Included sources and known limitations" not in AUDIT_PAGE
assert "audit-page__lifecycle" not in AUDIT_PAGE
assert "Export CSV" in AUDIT_PAGE
assert "Export this page" not in AUDIT_PAGE
assert "<summary><ChevronDown size={14} /> More filters" in AUDIT_PAGE
assert "Activity log pagination" in AUDIT_PAGE
assert "exportAllMatchingEvents" in AUDIT_PAGE
assert "MAX_EXPORT_EVENTS = 2000" in AUDIT_PAGE
