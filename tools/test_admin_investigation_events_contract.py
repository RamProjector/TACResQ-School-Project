from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
migration = (ROOT / "supabase/migrations/20261122120710_admin_investigation_events.sql").read_text()
action_migration = (ROOT / "supabase/migrations/20261123045611_20261122230000_app_action_audit_coverage.sql").read_text()
operation_migration = (ROOT / "supabase/migrations/20261127030000_admin_investigation_api_operation_correlation.sql").read_text()
operation_session_migration = (ROOT / "supabase/migrations/20261127050000_add_auth_session_ids_to_audit_events.sql").read_text()
local_actor_migration = (ROOT / "supabase/migrations/20261130110000_include_local_laravel_actor_in_admin_investigation_feed.sql").read_text()
final_feed_migration = (ROOT / "supabase/migrations/20261130235500_admin_investigation_upload_telemetry.sql").read_text()
event_session_migration = (ROOT / "supabase/migrations/20261127060000_admin_event_session_context.sql").read_text()
session_feed_migration = (ROOT / "supabase/migrations/20261127070000_admin_session_activity_feed.sql").read_text()
trace_migration = (ROOT / "supabase/migrations/20261127080000_admin_trace_context_correlation.sql").read_text()
page = (ROOT / "backend/web/src/pages/AuditLogsPage.tsx").read_text()
client = (ROOT / "backend/web/src/lib/supabase.ts").read_text()
auth_runtime_test = (ROOT / "tools/test_admin_api_operation_investigation.sql").read_text()

for marker in (
    'export interface AdminInvestigationPage { contract_version: "session_trace_v1";',
    'page.contract_version !== "session_trace_v1"',
    "This database's Admin investigation feed does not include the reviewed session and trace correlation contract.",
):
    assert marker in client, f"Missing versioned Admin correlation client contract: {marker}"

for marker in (
    'if (error?.code === "PGRST202")',
    "The Admin investigation reader is not visible in this database's API schema cache.",
):
    assert marker in client, f"Missing actionable investigation migration readiness error: {marker}"

required_sql = (
    "CREATE INDEX IF NOT EXISTS incident_status_logs_created_idx",
    "CREATE INDEX IF NOT EXISTS incident_assignment_events_created_idx",
    "CREATE INDEX IF NOT EXISTS incident_claimability_logs_created_idx",
    "CREATE INDEX IF NOT EXISTS incident_request_edit_logs_created_idx",
    "CREATE POLICY incident_assignment_events_admin_require_aal2",
    "AS RESTRICTIVE",
    "private.tacresq_actor_role()",
    "auth.jwt() ->> 'aal'",
    "method.value ->> 'method' = 'totp'",
    "CREATE OR REPLACE FUNCTION public.api_admin_list_investigation_events",
    "PERFORM private.tacresq_require_admin_mfa()",
    "SECURITY DEFINER",
    "SET search_path = pg_catalog",
    "FROM public.admin_audit_logs AS a",
    "FROM public.incident_status_logs AS s",
    "FROM public.incident_claimability_logs AS c",
    "FROM public.incident_request_edit_logs AS r",
    "FROM public.incident_assignment_events AS e",
    "FROM auth.audit_log_entries AS a",
    "p_incident_id",
    "p_source",
    "LIMIT p_limit OFFSET p_offset",
    "REVOKE ALL ON FUNCTION public.api_admin_list_investigation_events",
    "GRANT EXECUTE ON FUNCTION public.api_admin_list_investigation_events",
    "incident_claimability_logs",
    "incident_request_edit_logs",
    "changed_fields",
)
for marker in required_sql:
    assert marker in migration, f"Missing investigation SQL contract: {marker}"

# Laravel API telemetry joins the Admin feed through both independently
# generated request identifiers; expose only bounded operational metadata.
for marker in (
    "CREATE OR REPLACE FUNCTION public.api_admin_list_investigation_events",
    "'operations'",
    "'device_security_events'",
    "FROM public.device_security_events AS d",
    "'auth_session_id', d.auth_session_id",
    "'severity', d.severity",
    "'api_operation_logs'",
    "FROM public.api_operation_logs AS o",
    "'correlation_id', o.correlation_id",
    "'auth_session_id', o.auth_session_id",
    "'provider_request_id', o.provider_request_id",
    "'provider', o.provider",
    "'operation', o.operation",
    "'outcome', o.outcome",
    "'http_status', o.http_status",
    "'duration_ms', o.duration_ms",
    "'error_code', o.error_code",
    "ON actor.auth_user_id = o.actor_auth_user_id",
    "PERFORM private.tacresq_require_admin_mfa()",
    "SECURITY DEFINER",
    "REVOKE ALL ON FUNCTION public.api_admin_list_investigation_events",
    "GRANT EXECUTE ON FUNCTION public.api_admin_list_investigation_events",
):
    assert marker in operation_migration, f"Missing API operation correlation contract: {marker}"
# The writer's verified Auth session field must exist in the database,
# remain historical after sign-out (no FK to auth.sessions), and be indexed.
for marker in (
    "ADD COLUMN IF NOT EXISTS auth_session_id uuid",
    "ON public.api_operation_logs (auth_session_id, created_at DESC, id DESC)",
    "WHERE auth_session_id IS NOT NULL",
    "retained after session revocation",
):
    assert marker in operation_session_migration, f"Missing API session correlation migration contract: {marker}"
assert "REFERENCES auth.sessions" not in operation_session_migration

# Local Laravel/Sanctum numeric identities remain distinct from Supabase
# profile/Auth identities and are exposed only through the protected feed.
for marker in (
    "'actor_local_user_id', o.actor_local_user_id",
    "WHEN o.actor_local_user_id IS NOT NULL THEN 'Laravel local account #'",
    "'account_lifecycle_audit_logs'",
    "FROM public.account_lifecycle_audit_logs AS l",
    "'trace_id', o.trace_id",
    "'contract_version', 'session_trace_v1'",
    "ON actor.auth_user_id = o.actor_auth_user_id",
    "PERFORM private.tacresq_require_admin_mfa()",
    "REVOKE ALL ON FUNCTION public.api_admin_list_investigation_events",
    "GRANT EXECUTE ON FUNCTION public.api_admin_list_investigation_events",
    "OR strpos(lower(e.actor_label), v_query) > 0",
    "OR strpos(lower(e.details::text), v_query) > 0",
):
    assert marker in local_actor_migration, f"Missing local Laravel actor feed contract: {marker}"
assert "actor_local_user_id = o.actor_auth_user_id" not in local_actor_migration

# The last migration that replaces the investigation reader must preserve
# every earlier source/category/correlation extension while adding FCM and
# incident-chat upload events. This guards against later CREATE OR REPLACE
# migrations silently dropping account lifecycle or Laravel auth coverage.
for marker in (
    "'account_lifecycle_audit_logs'",
    "FROM public.account_lifecycle_audit_logs AS l",
    "CASE WHEN o.provider = 'laravel_auth' THEN 'authentication' ELSE 'operations' END",
    "'actor_local_user_id', o.actor_local_user_id",
    "WHEN o.actor_local_user_id IS NOT NULL THEN 'Laravel local account #'",
    "'trace_id', o.trace_id",
    "'trace_id', d.trace_id",
    "v_query ~ '^[0-9a-f]{32}$'",
    "e.details ->> 'trace_id' = v_query",
    "'fcm_delivery_attempts'",
    "'incident_chat_upload_events'",
    "FROM public.fcm_delivery_attempts AS d",
    "FROM public.incident_chat_upload_events AS u",
    "PERFORM private.tacresq_require_admin_mfa()",
):
    assert marker in final_feed_migration, f"Final investigation reader dropped a required source or correlation contract: {marker}"
assert "request_body" not in final_feed_migration.lower()
assert "response_body" not in final_feed_migration.lower()
assert "access_token" not in final_feed_migration.lower()
assert "refresh_token" not in final_feed_migration.lower()

# Trusted event-table writers stamp signed Auth session claims without an FK
for marker in (
    "private.tacresq_current_auth_session_id()",
    "private.tacresq_stamp_auth_session_id()",
    "BEFORE INSERT ON public.%I",
    "ADD COLUMN IF NOT EXISTS auth_session_id uuid",
    "ON public.admin_audit_logs (auth_session_id)",
    "ON public.account_lifecycle_audit_logs (auth_session_id)",
):
    assert marker in event_session_migration, f"Missing event session-context contract: {marker}"
assert "REFERENCES auth.sessions" not in event_session_migration

# The unified feed projects session IDs from every trusted source and includes
# account lifecycle transitions so a session search can find them.
for marker in (
    "'account_lifecycle_audit_logs'",
    "FROM public.account_lifecycle_audit_logs AS l",
    "'auth_session_id', a.auth_session_id",
    "'auth_session_id', l.auth_session_id",
    "'auth_session_id', s.auth_session_id",
    "'auth_session_id', c.auth_session_id",
    "'auth_session_id', r.auth_session_id",
    "'auth_session_id', e.auth_session_id",
    "PERFORM private.tacresq_require_admin_mfa()",
    "GRANT EXECUTE ON FUNCTION public.api_admin_list_investigation_events",
):
    assert marker in session_feed_migration, f"Missing session-aware feed contract: {marker}"
for forbidden in (
    "INSERT INTO public.admin_audit_logs",
    "INSERT INTO public.account_lifecycle_audit_logs",
    "INSERT INTO public.incident_status_logs",
    "INSERT INTO public.incident_assignment_events",
):
    assert forbidden not in session_feed_migration, f"Feed migration must remain read-only: {forbidden}"

# W3C trace context is parsed as caller-influenced telemetry only, stored
# on trusted event writes, and exposed as a separate Admin technical reference.
for marker in (
    "private.tacresq_current_trace_id()",
    "NEW.trace_id := private.tacresq_current_trace_id()",
    "ADD COLUMN IF NOT EXISTS trace_id text",
    "'trace_id', a.trace_id",
    "'trace_id', l.trace_id",
    "'trace_id', s.trace_id",
    "'trace_id', c.trace_id",
    "'trace_id', r.trace_id",
    "'trace_id', e.trace_id",
    "'trace_id', d.trace_id",
    "'trace_id', o.trace_id",
    "e.details ->> 'trace_id' = v_query",
    "'contract_version', 'session_trace_v1'",
):
    assert marker in trace_migration, f"Missing W3C trace context migration contract: {marker}"
assert "REFERENCES auth.sessions" not in trace_migration
assert "auth.uid()" not in trace_migration
for marker in (
    "W3C trace IDs, Laravel correlation IDs, Auth session IDs, and provider request IDs remain distinct",
    'placeholder="Search people, incidents, events, trace IDs, correlation IDs or session IDs"',
    'getTechnicalReference(event, "trace_id")',
    "W3C trace ID",
    "function findRelatedEvents(reference: string)",
    'findRelatedEvents(getTechnicalReference(event, "trace_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "correlation_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "auth_session_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "provider_request_id") || "")',
    "Correlation searches must cross source/category boundaries.",
    'setCategory("all");',
    'setSource("all");',
    'setFrom("");',
    'setTo("");',
    'setActorId("");',
    'setTargetId("");',
    'setIncidentId("");',
):
    assert marker in page, f"Missing W3C trace Admin UI contract: {marker}"

trace_context = (ROOT / "backend/src/app/TraceContext.php").read_text()
bridge = (ROOT / "backend/src/app/SupabaseBridge.php").read_text()
audit_logger = (ROOT / "backend/src/app/ApiOperationAuditLogger.php").read_text()
android_trace = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/W3CTraceContext.kt").read_text()
android_api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
android_trace_test = (ROOT / "app/src/test/java/com/tacresq/app/data/remote/W3CTraceContextTest.kt").read_text()
supabase_jwt_test = (ROOT / "tools/test_supabase_jwt_context.py").read_text()
assert "request()->header('traceparent')" in trace_context
assert "preg_match(" in trace_context and "str_repeat('0', 32)" in trace_context
assert "TraceContext::currentTraceparent()" in bridge
assert "TraceContext::currentTraceparent()" in audit_logger
assert "$headers['traceparent'] = $traceparent" in bridge
assert "$additionalHeaders['traceparent'] = $traceparent" in audit_logger

# Browser and Android shared transports emit fresh W3C context per request.
for marker in (
    "function createTraceparent(): string | null",
    "globalThis.crypto.getRandomValues(bytes)",
    'headers.set("traceparent", traceparent)',
    "fetch: traceAwareFetch",
):
    assert marker in client, f"Missing browser trace propagation: {marker}"
for marker in (
    "object W3CTraceContext",
    "SecureRandom()",
    "class TraceparentInterceptor",
    "W3CTraceContext.newTraceparent()",
    "Optional telemetry must never prevent SOS or another API request.",
):
    assert marker in android_trace, f"Missing Android trace generation/interceptor: {marker}"
assert android_api.count("addInterceptor(TraceparentInterceptor())") == 2
assert "everyHttpRequestGetsFreshTraceContext" in android_trace_test
assert "generatedTraceparentUsesVersionZeroAndNonZeroIdentifiers" in android_trace_test
assert "'trace_id', private.tacresq_current_trace_id()" in supabase_jwt_test
assert "database trace parser did not extract the PostgREST traceparent header" in supabase_jwt_test

# share Auth session IDs with API-operation telemetry for cross-source search.
device_projection = operation_migration.split("FROM public.device_security_events AS d", 1)[0].split("UNION ALL")[-1]
assert "jsonb_build_object(" in device_projection
assert "'auth_session_id', d.auth_session_id" in device_projection
assert "'severity', d.severity" in device_projection
assert "d.details" not in device_projection
assert "'device_security_events'" in operation_migration

for forbidden in ("request_body", "response_body", "access_token", "refresh_token", "user_agent", "ip_address"):
    assert forbidden not in operation_migration.lower(), f"Sensitive API telemetry field exposed: {forbidden}"
assert "api_operation_logs" in client
assert 'new Set(["administrative", "authentication", "operations", "incident", "assignment"])' in client
assert 'api_operation_logs: "Laravel API operations"' in page
assert 'account_lifecycle_audit_logs: "Account lifecycle"' in page
assert 'device_security_events: "Device security events"' in page
assert 'operations: "Operations"' in page
assert '<option value="operations">API operations</option>' in page

# New committed app-action sources must be server-written and metadata-only.
for marker in (
    "CREATE TABLE public.app_action_audit_logs",
    "correlation_id uuid NOT NULL DEFAULT gen_random_uuid()",
    "actor_profile_id bigint",
    "actor_role text",
    "outcome text NOT NULL DEFAULT 'success'",
    "metadata jsonb NOT NULL DEFAULT '{}'::jsonb",
    "octet_length(metadata::text) <= 1024",
    "REVOKE ALL PRIVILEGES ON TABLE public.app_action_audit_logs",
    "private.tacresq_record_app_action_audit()",
    "tacresq_app_action_audit_immutable",
    "BEFORE UPDATE OR DELETE ON public.app_action_audit_logs",
    "AFTER INSERT ON public.incident_messages",
    "AFTER UPDATE OF read_at ON public.user_notifications",
    "AFTER UPDATE OF duty_status ON public.profiles",
    "'incident_message_sent'",
    "'notification_marked_read'",
    "'duty_status_changed'",
    "FROM public.app_action_audit_logs AS a",
    "'correlation_id', a.correlation_id",
    "'actor_role', a.actor_role",
    "'target_type', a.target_type",
    "'target_id', a.target_id",
    "'app_action_audit_logs'",
    "PERFORM private.tacresq_require_admin_mfa()",
):
    assert marker in action_migration, f"Missing app-action audit contract: {marker}"

audit_trigger = action_migration.split(
    "CREATE OR REPLACE FUNCTION private.tacresq_record_app_action_audit()", 1
)[1].split("$function$;", 1)[0]
for forbidden in (
    "NEW.message",
    "NEW.latitude",
    "NEW.longitude",
    "jsonb_build_object('attachment_path'",
    "NEW.token",
    "access_token",
    "refresh_token",
):
    assert forbidden not in audit_trigger, (
        f"Sensitive content must not be copied into app-action audit: {forbidden}"
    )

assert "app_action_audit_logs" in client
assert 'app_action_audit_logs: "App actions"' in page

# Auth rows are projected through allowlisted fields only. Do not expose raw
# provider payloads, IP addresses, or user-agent metadata in the Admin feed.
auth_projection = migration.split("FROM auth.audit_log_entries AS a", 1)[0].split("UNION ALL")[-1]
assert "payload ->> 'action'" in auth_projection
assert "payload ->> 'user_id'" in auth_projection
assert "'ip_address'" not in auth_projection
assert "user_agent" not in auth_projection
assert "to_jsonb(a)" not in auth_projection

# The disposable PostgreSQL runtime contract proves that the protected reader
# consumes a provider-owned Auth audit row without inventing session/trace
# attribution or exposing sensitive provider metadata.
for marker in (
    "INSERT INTO auth.audit_log_entries (id, payload, created_at)",
    "v_id_type = 'uuid'",
    "v_id_type = 'bigint'",
    "GENERATED ALWAYS AS IDENTITY",
    "INSERT INTO auth.audit_log_entries (payload, created_at)",
    "Unsupported auth.audit_log_entries.id type",
    "'action', 'login'",
    "'user_id', '00000000-0000-4000-8000-000000000401'",
    "'supabase_auth_audit_logs'",
    "'authentication'",
    "'provider_action' = 'login'",
    "NOT (rows.event -> 'details' ? 'auth_session_id')",
    "NOT (rows.event -> 'details' ? 'trace_id')",
    "NOT (rows.event -> 'details' ? 'ip_address')",
    "NOT (rows.event -> 'details' ? 'user_agent')",
    "NOT (rows.event -> 'details' ? 'payload')",
    "has_table_privilege('authenticated', 'auth.audit_log_entries', 'SELECT')",
    "has_table_privilege('anon', 'auth.audit_log_entries', 'SELECT')",
):
    assert marker in auth_runtime_test, f"Missing native Auth audit runtime assertion: {marker}"

# Requester edit history contains location and narrative snapshots. The
# investigation feed may reveal changed-field names, never snapshot values.
assert "'before_values'" not in migration
assert "'after_values'" not in migration
assert "changed_fields" in migration
assert "r.before_values -> field.key IS DISTINCT FROM r.after_values -> field.key" in migration

# The feed reads existing event sources; it must not create a duplicate ledger
# or grant browser clients direct access to protected event tables.
for forbidden in (
    "INSERT INTO public.admin_audit_logs",
    "INSERT INTO public.incident_status_logs",
    "INSERT INTO public.incident_assignment_events",
    "GRANT SELECT ON TABLE public.incident_claimability_logs",
    "GRANT SELECT ON TABLE public.api_operation_logs",
):
    assert forbidden not in migration, f"Unexpected write or broad grant: {forbidden}"

for marker in (
    "api_admin_list_investigation_events",
    "AdminInvestigationSource",
    "p_source: source",
    "administrative",
    "authentication",
    "incident",
    "assignment",
    "incident_id",
    "occurred_at",
    "source",
):
    assert marker in client, f"Missing client event contract: {marker}"

for marker in (
    "getAdminInvestigationEventsPage",
    "Authentication",
    "Incident",
    "Assignment",
    "Source",
    "sourceLabels",
    "All sources",
    "Coverage boundaries",
    "Feed reader: integrated.",
    "Feed reader: integrated for the optional Postgres mirror only.",
    "Supabase provider Auth audit events are separately available in external log storage; this page does not query that external stream.",
    "The project’s Postgres-persistence setting is not observable here",
    "This page reads only the optional Supabase Auth Audit Logs Postgres mirror, not the separate external provider log stream.",
    "A zero-row result means no matching records were returned, not that no activity occurred.",
    "database event writers: integrated",
    "date boundaries and displayed times use Asia/Manila",
    "Laravel API operations",
    "The repository contains device-verifier, Play Integrity, and owner/Admin revocation code paths, but hosted deployment, Android Keystore enrollment, physical-device execution, and end-to-end client enforcement remain unverified.",
    "An empty result is not a device-health signal.",
    "the shared Android and browser Supabase transports now generate one per request",
    "FCM delivery attempts",
    "provider acceptance does not prove handset receipt or user acknowledgement.",
    "Retention and integrity policy",
    "cross-source integrity/restore standard is not established",
):
    assert marker in page, f"Missing Admin investigation UI contract: {marker}"

# Export tooltip must render the actual configured cap, not a literal JSX placeholder.
assert "up to ${MAX_EXPORT_EVENTS.toLocaleString()}" in page
assert "up to {MAX_EXPORT_EVENTS.toLocaleString()}" not in page

# Audit metadata is database-backed JSON and must not cause unbounded UI work.
for marker in (
    "MAX_AUDIT_DETAIL_DEPTH = 3",
    "MAX_AUDIT_DETAIL_ITEMS = 20",
    "MAX_AUDIT_DETAIL_TEXT = 500",
    "depth >= MAX_AUDIT_DETAIL_DEPTH",
    ".slice(0, MAX_AUDIT_DETAIL_ITEMS)",
    "boundedAuditText(value)",
    "Additional nested details omitted",
):
    assert marker in page, f"Missing bounded audit-detail rendering guard: {marker}"

# The visible source inventory must match all twelve source readers after
# FCM delivery-attempt and incident-chat upload readers were added.
included_sources = page.split('<section aria-labelledby="audit-sources-included">', 1)[1].split("</section>", 1)[0]
included_labels = re.findall(r"<li><strong>([^<]+)</strong>", included_sources)
expected_labels = {
    "Admin role changes",
    "Account lifecycle",
    "Supabase Auth",
    "Incident status",
    "Incident claiming",
    "Requester edits",
    "Responder assignments",
    "App actions",
    "Device security events",
    "Laravel API operations",
    "FCM delivery attempts",
    "Incident-chat uploads",
}
assert len(included_labels) == 12, f"Expected 12 included source rows, got {len(included_labels)}: {included_labels}"
assert len(set(included_labels)) == len(included_labels), f"Duplicate source labels: {included_labels}"
assert set(included_labels) == expected_labels, f"Coverage inventory does not match source readers: {included_labels}"
assert "Twelve source readers are queried;" in page

print("PASS: Admin investigation source, authorization, privacy, and UI contracts are present.")
",
    "e.details ->> 'trace_id' = v_query",
    "'fcm_delivery_attempts'",
    "'incident_chat_upload_events'",
    "FROM public.fcm_delivery_attempts AS d",
    "FROM public.incident_chat_upload_events AS u",
    "PERFORM private.tacresq_require_admin_mfa()",
):
    assert marker in final_feed_migration, f"Final investigation reader dropped a required source or correlation contract: {marker}"
assert "request_body" not in final_feed_migration.lower()
assert "response_body" not in final_feed_migration.lower()
assert "access_token" not in final_feed_migration.lower()
assert "refresh_token" not in final_feed_migration.lower()

# Trusted event-table writers stamp signed Auth session claims without an FK
# to the live Auth session table.
for marker in (
    "private.tacresq_current_auth_session_id()",
    "private.tacresq_stamp_auth_session_id()",
    "BEFORE INSERT ON public.%I",
    "ADD COLUMN IF NOT EXISTS auth_session_id uuid",
    "ON public.admin_audit_logs (auth_session_id)",
    "ON public.account_lifecycle_audit_logs (auth_session_id)",
):
    assert marker in event_session_migration, f"Missing event session-context contract: {marker}"
assert "REFERENCES auth.sessions" not in event_session_migration

# The unified feed projects session IDs from every trusted source and includes
# account lifecycle transitions so a session search can find them.
for marker in (
    "'account_lifecycle_audit_logs'",
    "FROM public.account_lifecycle_audit_logs AS l",
    "'auth_session_id', a.auth_session_id",
    "'auth_session_id', l.auth_session_id",
    "'auth_session_id', s.auth_session_id",
    "'auth_session_id', c.auth_session_id",
    "'auth_session_id', r.auth_session_id",
    "'auth_session_id', e.auth_session_id",
    "PERFORM private.tacresq_require_admin_mfa()",
    "GRANT EXECUTE ON FUNCTION public.api_admin_list_investigation_events",
):
    assert marker in session_feed_migration, f"Missing session-aware feed contract: {marker}"
for forbidden in (
    "INSERT INTO public.admin_audit_logs",
    "INSERT INTO public.account_lifecycle_audit_logs",
    "INSERT INTO public.incident_status_logs",
    "INSERT INTO public.incident_assignment_events",
):
    assert forbidden not in session_feed_migration, f"Feed migration must remain read-only: {forbidden}"

# W3C trace context is parsed as caller-influenced telemetry only, stored
# on trusted event writes, and exposed as a separate Admin technical reference.
for marker in (
    "private.tacresq_current_trace_id()",
    "NEW.trace_id := private.tacresq_current_trace_id()",
    "ADD COLUMN IF NOT EXISTS trace_id text",
    "'trace_id', a.trace_id",
    "'trace_id', l.trace_id",
    "'trace_id', s.trace_id",
    "'trace_id', c.trace_id",
    "'trace_id', r.trace_id",
    "'trace_id', e.trace_id",
    "'trace_id', d.trace_id",
    "'trace_id', o.trace_id",
    "e.details ->> 'trace_id' = v_query",
    "'contract_version', 'session_trace_v1'",
):
    assert marker in trace_migration, f"Missing W3C trace context migration contract: {marker}"
assert "REFERENCES auth.sessions" not in trace_migration
assert "auth.uid()" not in trace_migration
for marker in (
    "W3C trace IDs, Laravel correlation IDs, Auth session IDs, and provider request IDs remain distinct",
    'placeholder="Search people, incidents, events, trace IDs, correlation IDs or session IDs"',
    'getTechnicalReference(event, "trace_id")',
    "W3C trace ID",
    "function findRelatedEvents(reference: string)",
    'findRelatedEvents(getTechnicalReference(event, "trace_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "correlation_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "auth_session_id") || "")',
    'findRelatedEvents(getTechnicalReference(event, "provider_request_id") || "")',
    "Correlation searches must cross source/category boundaries.",
    'setCategory("all");',
    'setSource("all");',
    'setFrom("");',
    'setTo("");',
    'setActorId("");',
    'setTargetId("");',
    'setIncidentId("");',
):
    assert marker in page, f"Missing W3C trace Admin UI contract: {marker}"

trace_context = (ROOT / "backend/src/app/TraceContext.php").read_text()
bridge = (ROOT / "backend/src/app/SupabaseBridge.php").read_text()
audit_logger = (ROOT / "backend/src/app/ApiOperationAuditLogger.php").read_text()
android_trace = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/W3CTraceContext.kt").read_text()
android_api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
android_trace_test = (ROOT / "app/src/test/java/com/tacresq/app/data/remote/W3CTraceContextTest.kt").read_text()
supabase_jwt_test = (ROOT / "tools/test_supabase_jwt_context.py").read_text()
assert "request()->header('traceparent')" in trace_context
assert "preg_match(" in trace_context and "str_repeat('0', 32)" in trace_context
assert "TraceContext::currentTraceparent()" in bridge
assert "TraceContext::currentTraceparent()" in audit_logger
assert "$headers['traceparent'] = $traceparent" in bridge
assert "$additionalHeaders['traceparent'] = $traceparent" in audit_logger

# Browser and Android shared transports emit fresh W3C context per request.
for marker in (
    "function createTraceparent(): string | null",
    "globalThis.crypto.getRandomValues(bytes)",
    'headers.set("traceparent", traceparent)',
    "fetch: traceAwareFetch",
):
    assert marker in client, f"Missing browser trace propagation: {marker}"
for marker in (
    "object W3CTraceContext",
    "SecureRandom()",
    "class TraceparentInterceptor",
    "W3CTraceContext.newTraceparent()",
    "Optional telemetry must never prevent SOS or another API request.",
):
    assert marker in android_trace, f"Missing Android trace generation/interceptor: {marker}"
assert android_api.count("addInterceptor(TraceparentInterceptor())") == 2
assert "everyHttpRequestGetsFreshTraceContext" in android_trace_test
assert "generatedTraceparentUsesVersionZeroAndNonZeroIdentifiers" in android_trace_test
assert "'trace_id', private.tacresq_current_trace_id()" in supabase_jwt_test
assert "database trace parser did not extract the PostgREST traceparent header" in supabase_jwt_test

# share Auth session IDs with API-operation telemetry for cross-source search.
device_projection = operation_migration.split("FROM public.device_security_events AS d", 1)[0].split("UNION ALL")[-1]
assert "jsonb_build_object(" in device_projection
assert "'auth_session_id', d.auth_session_id" in device_projection
assert "'severity', d.severity" in device_projection
assert "d.details" not in device_projection
assert "'device_security_events'" in operation_migration

for forbidden in ("request_body", "response_body", "access_token", "refresh_token", "user_agent", "ip_address"):
    assert forbidden not in operation_migration.lower(), f"Sensitive API telemetry field exposed: {forbidden}"
assert "api_operation_logs" in client
assert 'new Set(["administrative", "authentication", "operations", "incident", "assignment"])' in client
assert 'api_operation_logs: "Laravel API operations"' in page
assert 'account_lifecycle_audit_logs: "Account lifecycle"' in page
assert 'device_security_events: "Device security events"' in page
assert 'operations: "Operations"' in page
assert '<option value="operations">API operations</option>' in page

# New committed app-action sources must be server-written and metadata-only.
for marker in (
    "CREATE TABLE public.app_action_audit_logs",
    "correlation_id uuid NOT NULL DEFAULT gen_random_uuid()",
    "actor_profile_id bigint",
    "actor_role text",
    "outcome text NOT NULL DEFAULT 'success'",
    "metadata jsonb NOT NULL DEFAULT '{}'::jsonb",
    "octet_length(metadata::text) <= 1024",
    "REVOKE ALL PRIVILEGES ON TABLE public.app_action_audit_logs",
    "private.tacresq_record_app_action_audit()",
    "tacresq_app_action_audit_immutable",
    "BEFORE UPDATE OR DELETE ON public.app_action_audit_logs",
    "AFTER INSERT ON public.incident_messages",
    "AFTER UPDATE OF read_at ON public.user_notifications",
    "AFTER UPDATE OF duty_status ON public.profiles",
    "'incident_message_sent'",
    "'notification_marked_read'",
    "'duty_status_changed'",
    "FROM public.app_action_audit_logs AS a",
    "'correlation_id', a.correlation_id",
    "'actor_role', a.actor_role",
    "'target_type', a.target_type",
    "'target_id', a.target_id",
    "'app_action_audit_logs'",
    "PERFORM private.tacresq_require_admin_mfa()",
):
    assert marker in action_migration, f"Missing app-action audit contract: {marker}"

audit_trigger = action_migration.split(
    "CREATE OR REPLACE FUNCTION private.tacresq_record_app_action_audit()", 1
)[1].split("$function$;", 1)[0]
for forbidden in (
    "NEW.message",
    "NEW.latitude",
    "NEW.longitude",
    "jsonb_build_object('attachment_path'",
    "NEW.token",
    "access_token",
    "refresh_token",
):
    assert forbidden not in audit_trigger, (
        f"Sensitive content must not be copied into app-action audit: {forbidden}"
    )

assert "app_action_audit_logs" in client
assert 'app_action_audit_logs: "App actions"' in page

# Auth rows are projected through allowlisted fields only. Do not expose raw
# provider payloads, IP addresses, or user-agent metadata in the Admin feed.
auth_projection = migration.split("FROM auth.audit_log_entries AS a", 1)[0].split("UNION ALL")[-1]
assert "payload ->> 'action'" in auth_projection
assert "payload ->> 'user_id'" in auth_projection
assert "'ip_address'" not in auth_projection
assert "user_agent" not in auth_projection
assert "to_jsonb(a)" not in auth_projection

# The disposable PostgreSQL runtime contract proves that the protected reader
# consumes a provider-owned Auth audit row without inventing session/trace
# attribution or exposing sensitive provider metadata.
for marker in (
    "INSERT INTO auth.audit_log_entries (id, payload, created_at)",
    "v_id_type = 'uuid'",
    "v_id_type = 'bigint'",
    "GENERATED ALWAYS AS IDENTITY",
    "INSERT INTO auth.audit_log_entries (payload, created_at)",
    "Unsupported auth.audit_log_entries.id type",
    "'action', 'login'",
    "'user_id', '00000000-0000-4000-8000-000000000401'",
    "'supabase_auth_audit_logs'",
    "'authentication'",
    "'provider_action' = 'login'",
    "NOT (rows.event -> 'details' ? 'auth_session_id')",
    "NOT (rows.event -> 'details' ? 'trace_id')",
    "NOT (rows.event -> 'details' ? 'ip_address')",
    "NOT (rows.event -> 'details' ? 'user_agent')",
    "NOT (rows.event -> 'details' ? 'payload')",
    "has_table_privilege('authenticated', 'auth.audit_log_entries', 'SELECT')",
    "has_table_privilege('anon', 'auth.audit_log_entries', 'SELECT')",
):
    assert marker in auth_runtime_test, f"Missing native Auth audit runtime assertion: {marker}"

# Requester edit history contains location and narrative snapshots. The
# investigation feed may reveal changed-field names, never snapshot values.
assert "'before_values'" not in migration
assert "'after_values'" not in migration
assert "changed_fields" in migration
assert "r.before_values -> field.key IS DISTINCT FROM r.after_values -> field.key" in migration

# The feed reads existing event sources; it must not create a duplicate ledger
# or grant browser clients direct access to protected event tables.
for forbidden in (
    "INSERT INTO public.admin_audit_logs",
    "INSERT INTO public.incident_status_logs",
    "INSERT INTO public.incident_assignment_events",
    "GRANT SELECT ON TABLE public.incident_claimability_logs",
    "GRANT SELECT ON TABLE public.api_operation_logs",
):
    assert forbidden not in migration, f"Unexpected write or broad grant: {forbidden}"

for marker in (
    "api_admin_list_investigation_events",
    "AdminInvestigationSource",
    "p_source: source",
    "administrative",
    "authentication",
    "incident",
    "assignment",
    "incident_id",
    "occurred_at",
    "source",
):
    assert marker in client, f"Missing client event contract: {marker}"

for marker in (
    "getAdminInvestigationEventsPage",
    "Authentication",
    "Incident",
    "Assignment",
    "Source",
    "sourceLabels",
    "All sources",
    "Coverage boundaries",
    "Feed reader: integrated.",
    "Feed reader: integrated for the optional Postgres mirror only.",
    "Supabase provider Auth audit events are separately available in external log storage; this page does not query that external stream.",
    "The project’s Postgres-persistence setting is not observable here",
    "This page reads only the optional Supabase Auth Audit Logs Postgres mirror, not the separate external provider log stream.",
    "A zero-row result means no matching records were returned, not that no activity occurred.",
    "database event writers: integrated",
    "date boundaries and displayed times use Asia/Manila",
    "Laravel API operations",
    "The repository contains device-verifier, Play Integrity, and owner/Admin revocation code paths, but hosted deployment, Android Keystore enrollment, physical-device execution, and end-to-end client enforcement remain unverified.",
    "An empty result is not a device-health signal.",
    "the shared Android and browser Supabase transports now generate one per request",
    "FCM delivery attempts",
    "provider acceptance does not prove handset receipt or user acknowledgement.",
    "Retention and integrity policy",
    "cross-source integrity/restore standard is not established",
):
    assert marker in page, f"Missing Admin investigation UI contract: {marker}"

# Export tooltip must render the actual configured cap, not a literal JSX placeholder.
assert "up to ${MAX_EXPORT_EVENTS.toLocaleString()}" in page
assert "up to {MAX_EXPORT_EVENTS.toLocaleString()}" not in page

# Audit metadata is database-backed JSON and must not cause unbounded UI work.
for marker in (
    "MAX_AUDIT_DETAIL_DEPTH = 3",
    "MAX_AUDIT_DETAIL_ITEMS = 20",
    "MAX_AUDIT_DETAIL_TEXT = 500",
    "depth >= MAX_AUDIT_DETAIL_DEPTH",
    ".slice(0, MAX_AUDIT_DETAIL_ITEMS)",
    "boundedAuditText(value)",
    "Additional nested details omitted",
):
    assert marker in page, f"Missing bounded audit-detail rendering guard: {marker}"

# The visible source inventory must match all twelve source readers after
# FCM delivery-attempt and incident-chat upload readers were added.
included_sources = page.split('<section aria-labelledby="audit-sources-included">', 1)[1].split("</section>", 1)[0]
included_labels = re.findall(r"<li><strong>([^<]+)</strong>", included_sources)
expected_labels = {
    "Admin role changes",
    "Account lifecycle",
    "Supabase Auth",
    "Incident status",
    "Incident claiming",
    "Requester edits",
    "Responder assignments",
    "App actions",
    "Device security events",
    "Laravel API operations",
    "FCM delivery attempts",
    "Incident-chat uploads",
}
assert len(included_labels) == 12, f"Expected 12 included source rows, got {len(included_labels)}: {included_labels}"
assert len(set(included_labels)) == len(included_labels), f"Duplicate source labels: {included_labels}"
assert set(included_labels) == expected_labels, f"Coverage inventory does not match source readers: {included_labels}"
assert "Twelve source readers are queried;" in page

print("PASS: Admin investigation source, authorization, privacy, and UI contracts are present.")
