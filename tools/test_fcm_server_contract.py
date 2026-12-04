#!/usr/bin/env python3
"""Offline contract checks for the trusted, server-only FCM sender."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


transport = read("backend/src/app/FcmHttpV1Client.php")
client_contract = read("backend/src/app/Contracts/FcmClientContract.php")
service_provider = read("backend/src/app/Providers/AppServiceProvider.php")
error_classifier = read("backend/src/app/FcmHttpV1ErrorClassifier.php")
dispatcher = read("backend/src/app/FcmNotificationDispatcher.php")
command = read("backend/src/app/Console/Commands/DispatchFcmNotifications.php")
config = read("backend/src/config/tacru.php")
dockerfile = read("backend/Dockerfile")
env = read("backend/.env.example")
base_migration = read("supabase/migrations/20261105235016_fcm_delivery_attempts.sql")
queue_migration = read("supabase/migrations/20261114153546_fcm_delivery_queue_hardening.sql")
claim_migration = read("supabase/migrations/20261125020853_fcm_delivery_claim_active_recipient_guard.sql")
realtime_ack_migration = read("supabase/migrations/20261204110000_realtime_notification_delivery_ack.sql")
queue_test = read("tools/test_fcm_delivery_queue.sql")
docs = read("docs/FCM_SETUP.md")
cron_trigger = read("docs/FCM_SUPABASE_CRON_TRIGGER.md")
fcm_lifecycle = read("supabase/migrations/20261125020846_account_lifecycle_fcm_token_guards.sql")
account_write_guard = read("supabase/migrations/20261125020825_account_lifecycle_write_guard_triggers.sql")

contract = read("backend/src/app/Contracts/FcmClientContract.php")
provider = read("backend/src/app/Providers/AppServiceProvider.php")
assert "interface FcmClientContract" in contract
assert "FcmClientContract::class, FcmHttpV1Client::class" in provider
assert "interface FcmClientContract" in client_contract
assert "implements FcmClientContract" in transport
assert "FcmClientContract::class, FcmHttpV1Client::class" in service_provider
assert "ApplicationDefaultCredentials::getCredentials" in transport
assert "->timeout(10)" in transport
assert "->timeout(10)" in dispatcher
assert "$baseSeconds = $httpStatus === 429 ? 60 : 10;" in dispatcher
assert "https://www.googleapis.com/auth/firebase.messaging" in transport
assert "fcm.googleapis.com/v1/projects/" in transport
priority_policy = read("backend/src/app/FcmMessagePriority.php")
assert "FcmMessagePriority::androidPriority($data)" in transport
assert "$message['android'] = ['priority' => $androidPriority]" in transport
assert "incident_assigned" in priority_policy
assert "incident_request_created" in priority_policy
assert "['responder', 'driver']" in priority_policy
assert "'dispatcher'" in priority_policy
assert "recipient_role" in dispatcher
assert "recipientRolesForUrgentEvents" in dispatcher
assert "'select' => 'id,role'" in dispatcher
assert "['incident_assigned', 'incident_request_created']" in dispatcher
assert "['responder', 'driver', 'dispatcher']" in dispatcher
assert "optional lookup is unavailable" in dispatcher
assert "normal default priority" in transport
assert "['message' => $message]" in transport
assert "'status'" in error_classifier
assert "FcmHttpV1ErrorClassifier::classify" in transport
assert "type.googleapis.com/google.firebase.fcm.v1.FcmError" in error_classifier
assert "type.googleapis.com/google.rpc.BadRequest" in error_classifier
assert "$fcmErrorCode === 'UNREGISTERED'" in error_classifier
assert "$fcmErrorCode === 'INVALID_ARGUMENT'" in error_classifier
assert "$hasBadRequestDetails" in error_classifier
assert "'retryable' => $retryable" in error_classifier
assert "Retry-After" in transport and "retryAfterSeconds" in transport
assert "INVALID_ARGUMENT" in error_classifier
assert "supabase_secret_key" in config
assert "fcm_project_id" in config
assert "SUPABASE_SECRET_KEY" in env
assert "GOOGLE_APPLICATION_CREDENTIALS" in env
assert "google/auth:^1.48" in dockerfile
assert "api_claim_fcm_delivery_batch" in dispatcher
assert "p_lease_seconds" in dispatcher
assert "$configuredLimit = (int) config('tacru.fcm_batch_limit', 50);" in dispatcher
assert "$limit = $limit ?? max(1, min($configuredLimit, 50));" in dispatcher
assert "fcm_delivery_attempts" in dispatcher
assert "next_attempt_at" in dispatcher
assert "attempt_count" in dispatcher
assert "read_at" not in dispatcher
assert "claimAttempt" not in dispatcher
assert "resolution=ignore-duplicates" not in dispatcher
assert "http_build_query" in dispatcher
assert "PHP_QUERY_RFC3986" in dispatcher
assert "$this->rpcUrl('api_unregister_fcm_token_for_delivery')" in dispatcher
assert "'p_profile_id' => $profileId" in dispatcher
assert "'p_token' => $token" in dispatcher
server_cleanup = read("supabase/migrations/20261125020918_secure_fcm_delivery_token_cleanup_rpc.sql")
assert "api_unregister_fcm_token_for_delivery" in server_cleanup
assert "FROM PUBLIC, anon, authenticated" in server_cleanup
assert "TO service_role" in server_cleanup
assert "token_row.profile_id = p_profile_id" in server_cleanup
assert "token_row.token = p_token" in server_cleanup
assert "SET search_path = pg_catalog" in server_cleanup
assert "$this->client()->delete($this->tableUrl('fcm_tokens'), [" not in dispatcher
assert "permanent_failure" in dispatcher
assert "persistAttemptSafely" in dispatcher
assert "FCM delivery ledger update failed for attempt." in dispatcher
assert "continue;" in dispatcher
assert "catch (\\Throwable $exception)" in dispatcher
assert "Log::warning(" in dispatcher
assert "$exception->getMessage()" not in dispatcher
assert "persistAttemptSafely(" in dispatcher
assert "use InvalidArgumentException;" in dispatcher
assert "FCM dispatch limit must be between 1 and 50." in dispatcher
assert "if ($limit !== null && ($limit < 1 || $limit > 50))" in dispatcher
assert "catch (\\Throwable)" in dispatcher
assert "Logging must not turn a recoverable ledger failure into a batch abort." in dispatcher
assert "permanent_failure" in dispatcher
assert "TRANSPORT_FAILURE" in dispatcher
assert "'TOKEN_CLEANUP_FAILURE'" in dispatcher
assert "logCleanupFailureSafely" in dispatcher
assert "FCM invalid-token cleanup failed for attempt." in dispatcher
assert "Do not misclassify a PostgREST cleanup failure as an FCM transport failure." in dispatcher
assert "catch (\\Throwable $cleanupException)" in dispatcher
assert "catch (\\Throwable)" in dispatcher
assert "tacresq:dispatch-fcm" in command
assert "--check-config" in command
assert "FILTER_VALIDATE_INT" in command
assert "$parsedLimit < 1 || $parsedLimit > 50" in command
assert "The --limit option must be an integer between 1 and 50." in command
assert "return self::INVALID;" in command
assert "checkConfiguration" in dispatcher
assert dispatcher.index("$this->checkConfiguration();") < dispatcher.index("api_claim_fcm_delivery_batch")
assert "assertCredentialsAvailable" in transport
assert "notification_id" in base_migration and "token" in base_migration
assert "UNIQUE (notification_id, token)" in base_migration
assert "REVOKE ALL ON TABLE public.fcm_delivery_attempts" in base_migration
assert "ADD COLUMN IF NOT EXISTS attempt_count" in queue_migration
assert "ADD COLUMN IF NOT EXISTS next_attempt_at" in queue_migration
assert "ON CONFLICT ON CONSTRAINT fcm_delivery_attempts_notification_id_token_key DO UPDATE" in queue_migration
assert "p_limit > 50" in queue_migration
assert "existing.attempt_count < 8" in queue_migration
assert "existing.next_attempt_at <= statement_timestamp()" in queue_migration
assert "WHERE n.read_at IS NULL" in queue_migration
assert "SELECT candidates.notification_id, candidates.profile_id, candidates.token" in claim_migration
assert "FROM candidates" in claim_migration
assert "api_claim_fcm_delivery_batch" in claim_migration
assert "SECURITY DEFINER" in claim_migration
assert "SET search_path = pg_catalog" in claim_migration
assert "GRANT EXECUTE ON FUNCTION public.api_claim_fcm_delivery_batch(integer, integer)" in queue_migration
assert "TO service_role" in queue_migration
assert "FROM PUBLIC, anon, authenticated" in queue_migration

# Realtime acknowledgements suppress only the matching device's FCM fallback.
for required in (
    "CREATE TABLE IF NOT EXISTS public.notification_realtime_acknowledgements",
    "REFERENCES public.user_notifications(id) ON DELETE CASCADE",
    "token_hash text NOT NULL",
    "ALTER TABLE public.notification_realtime_acknowledgements ENABLE ROW LEVEL SECURITY",
    "CREATE TRIGGER tacresq_active_account_write_guard",
    "EXECUTE FUNCTION private.tacresq_reject_suspended_account_write()",
    "REVOKE ALL ON TABLE public.notification_realtime_acknowledgements",
    "CREATE OR REPLACE FUNCTION private.tacresq_fcm_token_sha256",
    "SECURITY INVOKER",
    "REVOKE ALL ON FUNCTION private.tacresq_fcm_token_sha256(text)",
    "private.tacresq_fcm_token_sha256(p_token)",
    "private.tacresq_fcm_token_sha256(t.token)",
    "CREATE OR REPLACE FUNCTION public.api_ack_notification_realtime",
    "auth.uid()",
    "p.role = 'dispatcher'",
    "p.role IN ('responder', 'driver')",
    "p.duty_status <> 'off_duty'",
    "n.recipient_user_id = v_profile_id",
    "t.profile_id = v_profile_id",
    "to_regprocedure('extensions.digest(bytea,text)')",
    "to_regprocedure('public.digest(bytea,text)')",
    "public.digest($1, $2)",
    "pg_catalog.encode(v_digest, 'hex')",
    "GRANT EXECUTE ON FUNCTION public.api_ack_notification_realtime(bigint, text)",
    "TO authenticated",
    "n.event_type = 'incident_assigned'",
    "n.event_type = 'incident_request_created'",
    "recipient_profile.role = 'dispatcher'",
    "n.created_at <= statement_timestamp() - interval '20 seconds'",
    "FROM public.notification_realtime_acknowledgements AS realtime_ack",
    "realtime_ack.token_hash",
):
    assert required in realtime_ack_migration, f"Realtime-to-FCM fallback gate missing: {required}"

# The scheduler must apply the same per-device Realtime acknowledgement gate
# as the atomic delivery claim RPC, otherwise acknowledged rows wake Render
# every minute even though the worker has nothing to send.
for required in (
    "public.notification_realtime_acknowledgements as realtime_ack",
    "realtime_ack.notification_id = n.id",
    "realtime_ack.token_hash = private.tacresq_fcm_token_sha256(t.token)",
    "recipient_profile.account_status = 'active'",
    "recipient_profile.role in ('responder', 'driver')",
    "recipient_profile.role = 'dispatcher'",
    "n.created_at <= statement_timestamp() - interval '20 seconds'",
):
    assert required in cron_trigger, f"FCM Cron due-work predicate missing delivery-claim eligibility rule: {required}"

unregister_body = fcm_lifecycle.split("CREATE OR REPLACE FUNCTION public.api_unregister_fcm_token", 1)[1].split("$function$;", 1)[0]
assert "SECURITY DEFINER" in unregister_body
assert "SET search_path = pg_catalog" in unregister_body
assert "private.tacresq_auth_profile_id_for_token_cleanup()" in unregister_body
assert "set_config('tacresq.allow_suspended_fcm_self_cleanup', 'on', true)" in unregister_body
assert "set_config('tacresq.allow_suspended_fcm_self_cleanup', NULL, true)" in unregister_body
for required in (
    "TG_TABLE_NAME = 'fcm_tokens'",
    "current_setting('tacresq.allow_suspended_fcm_self_cleanup', true) = 'on'",
    "OLD.profile_id = private.tacresq_auth_profile_id_for_token_cleanup()",
):
    assert required in account_write_guard, f"Suspended FCM cleanup trigger exception is not narrowly scoped: {required}"
assert "permanent_failure" in queue_migration
assert "service_role" in queue_test and "authenticated" in queue_test
assert "A second worker claim must not reclaim a live lease" in queue_test
assert "A failed attempt must respect next_attempt_at backoff" in queue_test
assert "Attempts at the retry ceiling must not be claimed again" in queue_test
assert "Only an expired lease below the retry ceiling must be reclaimed" in queue_test
assert "A reclaimed lease must be fresh and the exhausted lease must stay excluded" in queue_test
assert "read_at" in queue_test and "Already read notification" in queue_test
assert "Recent routine notification" in queue_test
assert "routine_notification_claims <> 2" in queue_test
assert "typed `google.firebase.fcm.v1.FcmError` detail" in docs
assert "typed `google.rpc.BadRequest` field-violation detail" in docs
assert "SUPABASE_SECRET_KEY" in docs
assert "Do not expose this command" in docs
assert "--check-config" in docs
assert "at-least-once, not exactly-once" in docs
assert "stable notification identifier" in docs

dispatcher_tests = read("backend/src/tests/Feature/FcmNotificationDispatcherTest.php")
assert "array_is_list($claimedAttempts)" in dispatcher
assert "foreach ($claimedAttempts as $attempt)" in dispatcher
assert "if (!is_array($attempt))" in dispatcher
assert "'tokens' => count($claimedAttempts)" in dispatcher
assert "test_object_claim_payload_is_rejected_as_not_a_delivery_list" in dispatcher_tests
assert "test_non_array_claim_row_is_counted_as_skipped_without_blocking_valid_rows" in dispatcher_tests
assert "test_invalid_explicit_limit_is_rejected_before_queue_claim" in dispatcher_tests
assert "test_successful_send_is_written_to_delivery_ledger" in dispatcher_tests
assert "test_assignment_send_includes_only_the_trusted_field_unit_role" in dispatcher_tests
new_request_migration = read("supabase/migrations/20261204054848_notify_dispatchers_of_new_requests.sql")
for required in (
    "incident_request_created",
    "CREATE OR REPLACE FUNCTION private.tacresq_notify_dispatcher_of_new_request()",
    "AFTER INSERT ON public.incidents",
    "dispatcher.role = 'dispatcher'",
    "dispatcher.account_status = 'active'",
    "NEW.status IS DISTINCT FROM 'pending'",
    "user_notifications_one_request_created_alert_idx",
):
    assert required in new_request_migration, f"New-request dispatcher alarm migration missing: {required}"
priority_tests = read("backend/src/tests/Unit/FcmMessagePriorityTest.php")
assert "test_responder_and_driver_assignment_alerts_are_high_priority" in priority_tests
assert "test_dispatcher_admin_and_requester_assignments_use_normal_priority" in priority_tests
assert "test_routine_events_and_unverified_roles_use_normal_priority" in priority_tests
assert "test_ledger_failure_for_one_attempt_does_not_stop_later_recipients" in dispatcher_tests
assert "test_invalid_token_cleanup_failure_is_recorded_as_retryable_cleanup_error" in dispatcher_tests
assert "test_malformed_claimed_attempt_is_skipped_without_sending" in dispatcher_tests
assert "test_invalid_token_is_marked_only_after_successful_cleanup" in dispatcher_tests
assert "test_retryable_provider_result_is_persisted_as_failed_with_backoff" in dispatcher_tests
assert "test_missing_server_configuration_fails_before_queue_claim" in dispatcher_tests
assert "test_claim_service_failure_aborts_before_any_send" in dispatcher_tests
assert "test_configured_batch_limit_is_clamped_to_database_cap" in dispatcher_tests
assert "test_permanent_provider_failure_is_not_treated_as_invalid_token" in dispatcher_tests
assert "test_send_exception_is_recorded_and_later_recipient_is_processed" in dispatcher_tests
assert "test_invalid_token_cleanup_failure_does_not_stop_next_recipient" in dispatcher_tests
assert "test_missing_fcm_project_id_fails_before_queue_claim" in dispatcher_tests
assert "test_non_array_claim_response_is_rejected_before_send" in dispatcher_tests
assert "test_empty_queue_returns_zero_counts_without_sending" in dispatcher_tests
assert "test_cleanup_failure_log_contains_only_attempt_and_exception_class" in dispatcher_tests
assert "test_container_resolves_the_final_fcm_client_through_its_contract" in read("backend/src/tests/Feature/DispatchFcmCommandTest.php")
# The trusted sender must not expose a public route or use a client-visible key.
assert "Route::post('/internal/push" not in read("backend/src/routes/api.php")
assert "supabase_publishable_key" not in dispatcher

# Each push carries its intended profile ID so Android can discard stale pushes
# that arrive after this installation has switched accounts.
assert "$profileId = (int) ($attempt['profile_id'] ?? 0);" in dispatcher
assert "$profileId < 1" in dispatcher
assert "'recipient_profile_id' => (string) $profileId" in dispatcher

# The recovered tacresq-notify Edge Function is a legacy direct-send path.
# Keep app/web clients on the durable inbox + canonical delivery ledger so
# the same event cannot bypass deduplication, leases, and retry accounting.
for source_root in (ROOT / "app/src", ROOT / "backend/web/src", ROOT / "backend/src"):
    for source_file in source_root.rglob("*"):
        if not source_file.is_file() or source_file.suffix.lower() not in {
            ".kt", ".kts", ".java", ".ts", ".tsx", ".js", ".jsx", ".php",
        }:
            continue
        source_text = source_file.read_text(encoding="utf-8", errors="ignore").lower()
        assert "tacresq-notify" not in source_text, (
            f"Legacy direct-send Edge Function must not be called by app/web/backend source: {source_file}"
        )

print("Trusted FCM server and legacy Edge Function boundary contract passed.")
