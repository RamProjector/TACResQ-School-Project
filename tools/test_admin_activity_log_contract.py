from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PAGE = (ROOT / "backend/web/src/pages/AuditLogsPage.tsx").read_text(encoding="utf-8")


def test_activity_log_discloses_source_coverage_limits():
    assert 'className="admin-activity-log__coverage"' in PAGE
    assert "This feed shows only events recorded by connected sources." in PAGE
    assert "Direct Supabase Auth and uninstrumented Android/browser activity may be absent" in PAGE
    assert "an empty result does not prove no suspicious activity occurred." in PAGE


def test_activity_log_keeps_primary_search_and_source_category_filters():
    assert 'aria-label="Search system logs"' in PAGE
    assert 'aria-labelledby="admin-system-logs-title"' in PAGE
    assert 'id="admin-system-logs-title"' in PAGE
    assert '<option value="all">All categories</option>' in PAGE
    assert '<option value="all">All sources</option>' in PAGE


def test_activity_log_keeps_date_presets_and_advanced_actor_target_incident_filters():
    assert 'aria-label="Activity date range"' in PAGE
    assert 'aria-label="Quick date range"' in PAGE
    assert "[7, 30, 90].map((days)" in PAGE
    assert ">{days}d</button>" in PAGE
    assert 'Actor profile ID' in PAGE
    assert 'Target profile ID' in PAGE
    assert 'Incident ID' in PAGE
    assert "getAuditDateRangeError(from, to)" in PAGE
    assert "positive whole numbers" in PAGE


def test_activity_log_keeps_filter_chips_reset_refresh_and_pagination():
    assert 'aria-label="Active filters"' in PAGE
    assert 'onClick={resetFilters}' in PAGE
    assert 'aria-label="Refresh investigation activity"' in PAGE
    assert 'aria-label="Activity log pagination"' in PAGE
    assert 'Previous' in PAGE and 'Next' in PAGE


def test_activity_log_coverage_discloses_source_and_metadata_gaps():
    assert 'className="admin-activity-log__coverage"' in PAGE
    assert "This feed shows only events recorded by connected sources." in PAGE
    assert "Direct Supabase Auth and uninstrumented Android/browser activity may be absent" in PAGE
    assert "IP and device details appear only when the source records them." in PAGE
    assert "an empty result does not prove no suspicious activity occurred." in PAGE


def test_activity_log_export_remains_complete_and_bounded():
    assert 'const MAX_EXPORT_EVENTS = 2000;' in PAGE
    assert "exportAllMatchingEvents" in PAGE
    assert "The matching event count changed during export" in PAGE
    assert "The export returned an incomplete event set" in PAGE
    assert "function formatUtcTimestamp(value: string): string" in PAGE
    assert "return new Date(timestamp).toISOString();" in PAGE
    assert "formatUtcTimestamp(event.occurred_at)" in PAGE
    assert 'Export CSV' in PAGE


def test_activity_log_details_keep_sensitive_field_redaction_and_correlation_search():
    assert "SENSITIVE_AUDIT_DETAIL_KEY" in PAGE
    assert "isSensitiveAuditDetailKey" in PAGE
    assert "findRelatedEvents(reference: string)" in PAGE
    for key in ("trace_id", "auth_session_id", "provider_request_id", "notification_id", "device_id"):
        assert f'getTechnicalReference(event, "{key}")' in PAGE
    assert 'function getEventRequestCorrelationId(event: AdminInvestigationEvent): string | null' in PAGE
    assert 'if (event.source !== "api_operation_logs") return null;' in PAGE
    assert PAGE.count('getTechnicalReference(event, "correlation_id")') == 1
    assert "Laravel request correlation ID" in PAGE
    assert "No Auth-session or W3C trace reference was recorded for this event." in PAGE
    assert "Event evidence" in PAGE
    assert "Technical context" in PAGE


if __name__ == "__main__":
    tests = sorted((name, test) for name, test in globals().items() if name.startswith("test_") and callable(test))
    if not tests:
        raise SystemExit("No Activity Log contract tests were discovered.")
    for name, test in tests:
        test()
        print(f"PASS {name}")
    print(f"Passed {len(tests)} Activity Log contract tests.")
