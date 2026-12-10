#!/usr/bin/env python3
"""Check the repository migration inventory against its documented live-ledger baseline and gaps."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATIONS = ROOT / "supabase" / "migrations"

EXPECTED = {
    "20261015080806_tacresq_core_schema.sql",
    "20261015081107_harden_rpc_exposure.sql",
    "20261015081241_rls_and_index_tuning.sql",
    "20261015092225_location_and_push.sql",
    "20261019214218_incident_one_time_location.sql",
    "20261020062532_responder_location_tracking.sql",
    "20261021103127_protect_incident_report_fields.sql",
    "20261021103137_restrict_location_rpc_search_path.sql",
    "20261021103144_restrict_trigger_search_paths.sql",
    "20261021103158_restrict_actor_helper_search_path.sql",
    "20261021103206_restrict_anonymous_rpc_execution.sql",
    "20261021103213_isolate_location_writer.sql",
    "20261021113046_revoke_anon_table_privileges.sql",
    "20261021155540_manual_incident_location_source.sql",
    "20261022040223_fix_incident_status_audit_trigger.sql",
    "20261023031801_durable_sos_idempotency.sql",
    "20261023031810_requester_single_active_and_cancel.sql",
    "20261023034639_requester_edit_workflow.sql",
    "20261023081635_20261023040000_requester_urgent_location_correction.sql",
    "20261023081706_dispatch_team_assignment.sql",
    "20261023082526_harden_dispatch_team_assignment.sql",
    "20261023082939_pin_dispatch_team_search_path.sql",
    "20261023103737_per_responder_assignment_status.sql",
    "20261105235009_persistent_in_app_notifications.sql",
    "20261105235016_fcm_delivery_attempts.sql",
    "20261107234752_notification_realtime_broadcast.sql",
    "20261108092044_incident_scoped_chat.sql",
    "20261108092648_incident_message_rate_limit_index.sql",
    "20261108092703_incident_chat_image_attachments.sql",
    "20261112170112_add_my_notification_lookup.sql",
    "20261112215429_isolate_per_responder_location_writer.sql",
    "20261112215513_location_logs_received_rate_index_concurrently.sql",
    "20261112215554_isolate_multi_responder_location_reader.sql",
    "20261112215653_admin_role_audit_foundation.sql",
    "20261112215712_admin_server_side_user_pagination.sql",
    "20261112215721_require_incident_location_fallback.sql",
    "20261112215734_require_requester_signup_contact.sql",
    "20261112215748_bound_requester_signup_contact_lengths.sql",
    "20261112215815_allow_requester_pending_cancellation.sql",
    "20261114153546_fcm_delivery_queue_hardening.sql",
    "20261114153550_fcm_token_account_switch.sql",
    "20261116042927_responder_incident_claiming.sql",
    "20261122050807_pin_api_units_search_path.sql",
    "20261122050809_optimize_rls_policy_initplans.sql",
    "20261122050811_api_operation_audit_and_fk_indexes.sql",
    "20261122050813_harden_field_claim_exclusivity.sql",
    "20261122050815_validate_requester_location_edits.sql",
    "20261122050818_harden_dispatch_claimability_lifecycle.sql",
    "20261122050820_protect_profile_identity_metadata.sql",
    "20261122050823_restrict_legacy_admin_user_list_rpc.sql",
    "20261122050825_dispatch_managed_incident_progress.sql",
    "20261122050827_allow_dispatcher_progress_duty_sync.sql",
    "20261122050832_dispatch_request_edit_notifications.sql",
    "20261122050834_incident_assignment_event_history.sql",
    "20261122050837_dispatcher_release_incident_assignment.sql",
    "20261122050839_restrict_incident_assignment_table_privileges.sql",
    "20261122050841_restrict_operational_table_writes.sql",
    "20261122050843_restrict_core_table_destructive_privileges.sql",
    "20261122050845_device_security_registry_foundation.sql",
    "20261122050847_bound_device_registry_metadata.sql",
    "20261122050850_public_data_free_dependency_health_rpc.sql",
    "20261122050851_notify_dispatcher_of_requester_cancellation.sql",
    "20261122050856_admin_analytics_summary.sql",
    "20261122050858_require_totp_for_admin_rpcs.sql",
    "20261122120710_admin_investigation_events.sql",
    "20261123045605_20261122200000_admin_directory_contact_minimization.sql",
    "20261123045607_20261122210000_incident_chat_upload_reservations.sql",
    "20261123045609_20261122213000_reconcile_incident_chat_upload_policy.sql",
    "20261123045611_20261122230000_app_action_audit_coverage.sql",
    "20261125020814_admin_audit_server_pagination.sql",
    "20261125020816_pin_incident_assignee_helper_search_path.sql",
    "20261125020817_pin_dispatch_progress_rpc_search_path.sql",
    "20261125020819_account_lifecycle_foundation.sql",
    "20261125020821_account_lifecycle_restrictive_rls.sql",
    "20261125020823_account_lifecycle_identity_helpers.sql",
    "20261125020825_account_lifecycle_write_guard_triggers.sql",
    "20261125020826_account_lifecycle_admin_mfa_guard.sql",
    "20261125020833_account_lifecycle_read_rpc_guards.sql",
    "20261125020835_account_lifecycle_assignment_helper_guard.sql",
    "20261125020836_account_lifecycle_helper_volatility.sql",
    "20261125020838_account_lifecycle_admin_transition_rpc.sql",
    "20261125020840_account_lifecycle_chat_idempotency_guards.sql",
    "20261125020842_account_lifecycle_write_rpc_entry_guards.sql",
    "20261125020844_admin_account_lifecycle_audit_reader.sql",
    "20261125020846_account_lifecycle_fcm_token_guards.sql",
    "20261125020853_fcm_delivery_claim_active_recipient_guard.sql",
    "20261125020856_account_lifecycle_dispatch_progress_guard.sql",
    "20261125020857_account_lifecycle_team_assignment_guard.sql",
    "20261125020859_account_lifecycle_assignment_release_guard.sql",
    "20261125020901_account_lifecycle_location_writer_guard.sql",
    "20261125020903_account_lifecycle_dispatcher_directory_guard.sql",
    "20261125020905_account_lifecycle_requester_edit_guard.sql",
    "20261125020907_account_lifecycle_claimability_and_responder_read_guard.sql",
    "20261125020913_account_lifecycle_duty_status_guard.sql",
    "20261125020914_reconcile_active_account_rls_inventory.sql",
    "20261125020916_secure_fcm_self_unregister_rpc.sql",
    "20261125020918_secure_fcm_delivery_token_cleanup_rpc.sql",
    "20261125020920_prevent_suspending_assigned_field_units.sql",
    "20261125020922_guard_active_assignment_targets.sql",
    "20261125020924_admin_website_account_lifecycle_controls.sql",
    "20261125020926_admin_account_lifecycle_compare_and_set.sql",
    "20261125030354_make_actor_role_lookup_read_only_safe.sql",
    "20261202083437_requester_read_only_incident_authorization.sql",
    "20261202194507_responder_session_presence_and_assignment_guard.sql",
    "20261202194516_harden_responder_presence_helper_access.sql",
    "20261202195750_use_statement_time_for_responder_presence_expiry.sql",
    "20261202200246_revoke_client_execute_on_internal_team_assignment.sql",
    "20261202200630_align_claimable_presence_lifecycle_contract_format.sql",
    "20261202203012_preserve_suspension_race_error_for_presence_assignment.sql",
    "20261204054848_notify_dispatchers_of_new_requests.sql",
    "20261205030000_fix_incident_media_storage_read_policy_path_match.sql",
    "20261205040000_fix_incident_media_read_only_authorization.sql",
    "20261205160000_incident_request_media_foundation.sql",
    "20261205170000_incident_media_active_account_guard.sql",
    "20261205180000_incident_media_suspended_write_guard.sql",
    "20261205190000_allow_incident_media_uploads_during_active_incidents.sql",
    "20261205230000_lock_down_private_media_edit_tables.sql",
    "20261206115955_dispatcher_location_receipt_freshness.sql",
    "20261208211825_account_lifecycle_soft_delete.sql",
}
# EXPECTED is the repository's reviewed applied-source baseline. This is not a
# live-ledger query and does not prove one-to-one version identity. The two
# read-only account migrations below are already represented in the live ledger
# under different versions; the trigger-grant migration is still a draft.
PENDING = {
    # 2026-12-10 responder-location Realtime and idempotent writer migrations are repository-only pending production approval.
    "20261210022300_responder_location_realtime_broadcast.sql",
    "20261210060000_responder_location_idempotency_outbox.sql",
    # Private offline map package bucket; repository-only pending production approval.
    "20261210120000_tacresq_offline_map_package_storage.sql",
    # Logical changes are live under 20261125025825 and 20261125030010,
    # but these repository filenames use different version identities.
    "20261125120000_read_only_account_profile_rls.sql",
    "20261125130000_remove_legacy_fcm_active_account_policy.sql",
    # Live ledger uses 20261202091710 for this source migration filename.
    "20261202170000_responder_incident_requester_contact_read.sql",
    # PR #370: unapplied draft; must be regenerated with `supabase migration new`.
    "20261126100000_revoke_incident_trigger_function_client_execute.sql",
    # PR #370: repository-only forward migrations; do not deploy without approval.
    "20261126160000_revoke_service_role_admin_audit_access.sql",
    "20261126170000_restrict_profile_update_to_duty_status.sql",
    "20261126180000_restrict_device_registry_sequences.sql",
    "20261126190000_restrict_profile_insert_privilege.sql",
    "20261127010000_revoke_legacy_incident_create_rpc_execute.sql",
    "20261127020000_admin_session_inventory_read_rpc.sql",
    "20261127030000_admin_investigation_api_operation_correlation.sql",
    "20261127040000_admin_sensitive_session_revocation_guard.sql",
    "20261127050000_add_auth_session_ids_to_audit_events.sql",
    "20261127060000_admin_event_session_context.sql",
    "20261127070000_admin_session_activity_feed.sql",
    "20261127080000_admin_trace_context_correlation.sql",
    # PR #370: private verifier foundation; requires an out-of-band login secret and is not deployed.
    "20261127090000_device_verifier_trusted_db_boundary.sql",
    "20261128100000_admin_device_security_inventory_and_revocation.sql",
    "20261128110000_user_device_self_service_and_bound_authorization.sql",
    "20261129100000_device_verifier_failed_proof_attempt_limits.sql",
    "20261129110000_require_recent_auth_for_device_recovery.sql",
    # PR #370: Laravel/Sanctum authentication operation source; repository-only until approval.
    "20261129120000_add_laravel_auth_audit_provider.sql",
    # PR #370: Play Integrity verifier migration; repository-only until rollout approval.
    "20261129130000_play_integrity_verifier_boundary.sql",
    # PR #370: WebAuthn MFA step-up for high-risk Admin mutations; owner config still required.
    "20261129140000_admin_webauthn_step_up.sql",
    # PR #370: distinct local Laravel actor attribution and protected feed projection.
    "20261130100000_add_local_laravel_actor_to_api_operation_logs.sql",
    "20261130110000_include_local_laravel_actor_in_admin_investigation_feed.sql",
    # PR #370: protected Admin device-event request-trace correlation; repository-only until approval.
    "20261130120000_admin_device_security_trace_correlation.sql",
    # PR #370: protected Admin read-only FCM delivery investigation projection.
    "20261130150000_admin_fcm_delivery_investigation.sql",
    "20261130170000_admin_recovery_evidence_register.sql",
    # PR #370: stable event IDs for owner-scoped Android device-history pagination.
    "20261201040000_device_history_event_ids.sql",
    # PR #370: evidence-note controls, attachment inventory, and audit correlation extensions.
    "20261130220000_admin_recovery_evidence_note_controls.sql",
    "20261130230000_admin_attachment_inventory_rpc.sql",
    "20261130234000_api_operation_audit_actor_correlation_columns.sql",
    "20261130235000_admin_incident_chat_upload_telemetry.sql",
    "20261130235500_admin_investigation_upload_telemetry.sql",
    "20261201010000_admin_incident_chat_deletion_telemetry.sql",
    "20261201020000_admin_recovery_restore_drill_note_guard.sql",
    "20261201030000_admin_directory_email_masking.sql",
    "20261201050000_reconcile_suspended_account_write_guards.sql",
    "20261201060000_admin_device_security_session_correlation.sql",
    # PR #370: trusted incident-chat download receipt telemetry and Admin reader; not deployed.
    "20261201070000_admin_incident_chat_download_telemetry.sql",
    "20261201090000_restrict_public_client_sequence_privileges.sql",
    # PR #387: Realtime-first per-device FCM fallback gate; repository-only until deployment approval.
    "20261204110000_realtime_notification_delivery_ack.sql",
    # PR #386: unread emergency keyset recovery; repository-only until deployment approval.
    "20261205130000_notification_unread_keyset_pagination.sql",
    # PR #386: human acknowledgement and actionable emergency-alert recovery; repository-only until deployment approval.
    "20261205140000_notification_human_acknowledgement.sql",
    # PR #386: human acknowledgement and actionable emergency-alert recovery; repository-only until approval.
    "20261205140000_notification_human_acknowledgement.sql",
    # Forward repair for media read authorization after the media foundation migration.
    "20261205200000_incident_media_read_authorization_forward_fix.sql",
    # PR #390: requester media edits remain unapplied until migration approval.
    "20261205210000_requester_pending_incident_media_edits.sql",
    # Public incident references: source migration is committed but not applied to hosted Supabase.
    "20261207080000_public_incident_references.sql",
        # PR #411: applied to hosted Supabase under the live ledger version alias below.
    "20261207120000_self_service_profile_updates.sql",
    "20261207130000_admin_account_profile_investigation_events.sql",
    # Applied to hosted Supabase under the live ledger version alias below.
    "20261207150000_require_verified_phone_for_profile.sql",
    # PR #417: requester pin requirement; repository-only until reviewed and approved for deployment.
    "20261209010000_requester_incident_location_pin_required.sql",
}
# These source files use local timestamps that differ from their live-ledger
# versions. This reviewed alias map records identity, not byte-identical SQL.
LIVE_VERSION_ALIASES = {
    "20261125120000_read_only_account_profile_rls.sql": (
        "20261125025825",
        "read_only_account_profile_rls",
    ),
    "20261125130000_remove_legacy_fcm_active_account_policy.sql": (
        "20261125030010",
        "remove_legacy_fcm_active_account_policy",
    ),
    "20261202170000_responder_incident_requester_contact_read.sql": (
        "20261202091710",
        "responder_incident_requester_contact_read",
    ),
    "20261207120000_self_service_profile_updates.sql": (
        "20261207050522",
        "self_service_profile_updates",
    ),
    "20261207130000_admin_account_profile_investigation_events.sql": (
        "20261207050526",
        "admin_account_profile_investigation_events",
    ),
    "20261207150000_require_verified_phone_for_profile.sql": (
        "20261207063307",
        "require_verified_phone_for_profile",
    ),
}
UNAPPLIED_DRAFTS = {
    "20261126100000_revoke_incident_trigger_function_client_execute.sql",
}
# New forward migrations on PR #370. They are not present in the connected
# project's migration ledger and must remain unapplied until explicit approval.
UNAPPLIED_FORWARD_MIGRATIONS = {
    "20261126160000_revoke_service_role_admin_audit_access.sql",
    "20261126170000_restrict_profile_update_to_duty_status.sql",
    "20261126180000_restrict_device_registry_sequences.sql",
    "20261126190000_restrict_profile_insert_privilege.sql",
    "20261127010000_revoke_legacy_incident_create_rpc_execute.sql",
    "20261127020000_admin_session_inventory_read_rpc.sql",
    "20261127030000_admin_investigation_api_operation_correlation.sql",
    "20261127040000_admin_sensitive_session_revocation_guard.sql",
    "20261127050000_add_auth_session_ids_to_audit_events.sql",
    "20261127060000_admin_event_session_context.sql",
    "20261127070000_admin_session_activity_feed.sql",
    "20261127080000_admin_trace_context_correlation.sql",
    "20261127090000_device_verifier_trusted_db_boundary.sql",
    "20261128100000_admin_device_security_inventory_and_revocation.sql",
    "20261128110000_user_device_self_service_and_bound_authorization.sql",

    # PR #370: verifier challenge failure accounting; repository-only until approval.
    "20261129100000_device_verifier_failed_proof_attempt_limits.sql",
    # PR #370: recent-authentication guard for destructive device recovery; repository-only until approval.
    "20261129110000_require_recent_auth_for_device_recovery.sql",
    "20261129120000_add_laravel_auth_audit_provider.sql",
    # PR #370: Play Integrity challenge/persistence routines; not deployed to hosted Supabase.
    "20261129130000_play_integrity_verifier_boundary.sql",
    # PR #370: WebAuthn MFA step-up; not deployed to hosted Supabase.
    "20261129140000_admin_webauthn_step_up.sql",
    # PR #370: local Laravel actor identity and Admin investigation feed projection.
    "20261130100000_add_local_laravel_actor_to_api_operation_logs.sql",
    "20261130110000_include_local_laravel_actor_in_admin_investigation_feed.sql",
    "20261130120000_admin_device_security_trace_correlation.sql",
    "20261130150000_admin_fcm_delivery_investigation.sql",
    "20261130170000_admin_recovery_evidence_register.sql",
    "20261201040000_device_history_event_ids.sql",
    "20261130220000_admin_recovery_evidence_note_controls.sql",
    "20261130230000_admin_attachment_inventory_rpc.sql",
    "20261130234000_api_operation_audit_actor_correlation_columns.sql",
    "20261130235000_admin_incident_chat_upload_telemetry.sql",
    "20261130235500_admin_investigation_upload_telemetry.sql",
    "20261201010000_admin_incident_chat_deletion_telemetry.sql",
    "20261201020000_admin_recovery_restore_drill_note_guard.sql",
    "20261201030000_admin_directory_email_masking.sql",
    "20261201050000_reconcile_suspended_account_write_guards.sql",
    "20261201060000_admin_device_security_session_correlation.sql",
    # PR #370: trusted incident-chat download receipts and protected Admin reader; not deployed.
    "20261201070000_admin_incident_chat_download_telemetry.sql",
    "20261201090000_restrict_public_client_sequence_privileges.sql",
    # PR #387: Realtime-first per-device FCM fallback gate; not deployed to hosted Supabase.
    "20261204110000_realtime_notification_delivery_ack.sql",
    # PR #386: unread emergency keyset recovery; not deployed to hosted Supabase.
    "20261205130000_notification_unread_keyset_pagination.sql",
    # PR #386: human acknowledgement and active emergency alert recovery; not deployed to hosted Supabase.
    "20261205140000_notification_human_acknowledgement.sql",
    # Incident-media read-only authorization and Storage path policy reassertion; not deployed.
    "20261205200000_incident_media_read_authorization_forward_fix.sql",
    # PR #390: requester media edit reservation/finalization RPCs; repository-only until approval.
    "20261205210000_requester_pending_incident_media_edits.sql",
    # Public incident references: do not apply to hosted Supabase until explicitly approved.
    "20261207080000_public_incident_references.sql",
    # PR #417: requester pin invariant; repository-only until review and deployment approval.
    "20261209010000_requester_incident_location_pin_required.sql",
    # 2026-12-10 responder-location migrations remain unapplied pending explicit production approval.
    "20261210022300_responder_location_realtime_broadcast.sql",
    "20261210060000_responder_location_idempotency_outbox.sql",
    # Private offline map package bucket; repository-only pending production approval.
    "20261210120000_tacresq_offline_map_package_storage.sql",
}
# The actor-role migration source is restored under its exact applied ledger
# version and checked against the hosted function catalog. Do not add a second
# migration version for the same live change.
actual = {path.name for path in MIGRATIONS.glob("*.sql")}
assert EXPECTED <= actual, (
    f"Applied migration files missing from repository. Missing={sorted(EXPECTED - actual)}"
)
assert actual <= EXPECTED | PENDING, (
    f"Untracked migration files found. Unexpected={sorted(actual - (EXPECTED | PENDING))}"
)

# Keep three distinct classes separate: exact applied-source baseline,
# version aliases already represented in the live ledger, and genuinely
# unapplied drafts. This test is static; it does not query the hosted ledger.
assert PENDING == set(LIVE_VERSION_ALIASES) | UNAPPLIED_DRAFTS | UNAPPLIED_FORWARD_MIGRATIONS, (
    "Pending migration inventory must be exactly the reviewed version aliases, "
    "unapplied drafts, and unapplied forward migrations"
)
local_versions = {path[:14] for path in actual}
for source_file, (live_version, live_name) in LIVE_VERSION_ALIASES.items():
    assert source_file in actual, f"Missing migration source for live alias: {source_file}"
    source_version = source_file[:14]
    source_name = source_file[15:-4]
    assert source_name == live_name, (
        f"Alias name mismatch for {source_file}: expected {live_name}"
    )
    assert source_version != live_version, (
        f"Alias {source_file} unexpectedly uses the live version {live_version}"
    )
    assert live_version not in local_versions, (
        f"Live alias version {live_version} must not also exist as a local migration"
    )

core = (MIGRATIONS / "20261015080806_tacresq_core_schema.sql").read_text()
for required in (
    "create or replace function public.rls_auto_enable()",
    "create event trigger ensure_rls",
    "set search_path = pg_catalog",
):
    assert required in core, f"Missing Supabase RLS baseline object: {required}"

location_guard = (MIGRATIONS / "20261112215721_require_incident_location_fallback.sql").read_text()
for required in (
    "CREATE OR REPLACE FUNCTION public.tacresq_require_incident_location()",
    "RETURNS trigger",
    "CREATE TRIGGER incidents_require_location_before_write",
    "BEFORE INSERT OR UPDATE OF latitude, longitude, location_notes, type, description",
):
    assert required in location_guard, f"Missing incident location trigger contract: {required}"
assert "GRANT EXECUTE" not in location_guard.upper(), (
    "Trigger-only incident location function must not receive a direct EXECUTE grant."
)

trigger_grant_fix = (MIGRATIONS / "20261126100000_revoke_incident_trigger_function_client_execute.sql").read_text()
for required in (
    "REVOKE ALL ON FUNCTION public.tacresq_require_incident_location()",
    "FROM PUBLIC, anon, authenticated, service_role",
    "Trigger-only incident input invariant",
):
    assert required in trigger_grant_fix, f"Missing trigger-only EXECUTE revocation contract: {required}"
assert "GRANT EXECUTE" not in trigger_grant_fix.upper()

push = (MIGRATIONS / "20261015092225_location_and_push.sql").read_text()
for required in (
    "create table if not exists public.fcm_tokens",
    "fcm_tokens_token_check",
    "fcm_tokens_profile_idx",
    "create policy fcm_tokens_self",
    "create policy fcm_tokens_insert_self",
    "create policy fcm_tokens_delete_self",
    "create or replace function public.api_register_fcm_token",
    "create or replace function public.api_unregister_fcm_token",
    "grant usage, select on sequence public.fcm_tokens_id_seq to authenticated",
):
    assert required in push, f"Missing baseline push/location object: {required}"

audit_fix = (MIGRATIONS / "20261022040223_fix_incident_status_audit_trigger.sql").read_text()
assert "AFTER INSERT OR UPDATE ON public.incidents" in audit_fix
assert "BEFORE UPDATE ON public.incidents" in audit_fix
assert "INSERT INTO public.incident_status_logs(incident_id, status, changed_by)" in audit_fix

team = (MIGRATIONS / "20261023081706_dispatch_team_assignment.sql").read_text()
for required in (
    "CREATE TABLE IF NOT EXISTS public.incident_assignments",
    "public.api_assign_incident_team(p_id bigint, p_user_ids bigint[])",
    "assigned_user_ids",
    "Select between 1 and 5 different field units",
    "private.tacresq_is_incident_assignee",
):
    assert required in team, f"Missing multi-unit dispatch contract: {required}"


notifications = (MIGRATIONS / "20261105235009_persistent_in_app_notifications.sql").read_text()
for required in (
    "CREATE TABLE IF NOT EXISTS public.user_notifications",
    "user_notifications_one_unread_assignment_idx",
    "ALTER TABLE public.user_notifications ENABLE ROW LEVEL SECURITY",
    "REVOKE ALL ON TABLE public.user_notifications FROM PUBLIC, anon, authenticated",
    "private.tacresq_notify_assignment_insert",
    "private.tacresq_notify_legacy_assignment_update",
    "private.tacresq_notify_status_log_insert",
    "public.api_my_notifications(p_limit integer DEFAULT 50)",
    "public.api_mark_notification_read(p_notification_id bigint)",
    "SET search_path = pg_catalog",
    "GRANT EXECUTE ON FUNCTION public.api_my_notifications(integer) TO authenticated",
    "GRANT EXECUTE ON FUNCTION public.api_mark_notification_read(bigint) TO authenticated",
):
    assert required in notifications, f"Missing in-app notification security contract: {required}"

notification_lookup = (MIGRATIONS / "20261112170112_add_my_notification_lookup.sql").read_text()
for required in (
    "CREATE OR REPLACE FUNCTION public.api_my_notification(p_notification_id bigint)",
    "SECURITY DEFINER",
    "SET search_path = pg_catalog",
    "WHERE n.id = p_notification_id",
    "AND n.recipient_user_id = actor_profile_id",
    "REVOKE ALL ON FUNCTION public.api_my_notification(bigint) FROM PUBLIC, anon",
    "GRANT EXECUTE ON FUNCTION public.api_my_notification(bigint) TO authenticated",
):
    assert required in notification_lookup, f"Missing caller-scoped notification lookup contract: {required}"



chat = (MIGRATIONS / "20261108092044_incident_scoped_chat.sql").read_text()
for required in (
    "CREATE TABLE IF NOT EXISTS public.incident_messages",
    "ALTER TABLE public.incident_messages ENABLE ROW LEVEL SECURITY",
    "REVOKE ALL ON TABLE public.incident_messages FROM PUBLIC, anon, authenticated",
    "private.tacresq_can_access_incident_chat",
    "public.api_my_incident_messages(",
    "public.api_send_incident_message(",
    "client_message_id",
    "pg_advisory_xact_lock(actor_profile_id)",
    "GRANT EXECUTE ON FUNCTION public.api_my_incident_messages(bigint, integer, bigint) TO authenticated",
    "GRANT EXECUTE ON FUNCTION public.api_send_incident_message(bigint, text, uuid) TO authenticated",
    "'incident_message'",
):
    assert required in chat, f"Missing incident chat security contract: {required}"

attachments = (MIGRATIONS / "20261108092703_incident_chat_image_attachments.sql").read_text()
for required in (
    "ADD COLUMN IF NOT EXISTS attachment_path text",
    "public.api_send_incident_image_message(",
    "private.tacresq_auth_profile_id()",
    "tacresq_incident_chat_attachment_insert",
    "tacresq_incident_chat_attachment_read",
    "o.metadata->>'mimetype' = p_attachment_mime_type",
    "(o.metadata->>'size')::bigint = p_attachment_size_bytes",
):
    assert required in attachments, f"Missing private incident-image attachment contract: {required}"
print("PASS: incident chat image attachments use private Storage policies and server-verified object metadata.")

api_audit = (MIGRATIONS / "20261122050811_api_operation_audit_and_fk_indexes.sql").read_text()
for required in (
    "CREATE TABLE public.api_operation_logs",
    "actor_auth_user_id uuid",
    "ALTER TABLE public.api_operation_logs ENABLE ROW LEVEL SECURITY",
    "REVOKE ALL PRIVILEGES ON TABLE public.api_operation_logs FROM PUBLIC, anon, authenticated, service_role",
    "GRANT SELECT, INSERT ON TABLE public.api_operation_logs TO service_role",
    "REVOKE ALL PRIVILEGES ON SEQUENCE public.api_operation_logs_id_seq FROM PUBLIC, anon, authenticated, service_role",
    "CREATE INDEX fcm_delivery_attempts_profile_id_idx",
    "CREATE INDEX incident_assignments_assigned_by_idx",
    "CREATE INDEX incident_request_edit_logs_requester_id_idx",
    "CREATE INDEX user_notifications_incident_id_idx",
):
    assert required in api_audit, f"Missing API audit/index hardening contract: {required}"
assert "GRANT ALL" not in api_audit.upper()
assert "GRANT INSERT ON TABLE public.api_operation_logs TO authenticated" not in api_audit

print(f"PASS: {len(EXPECTED)} repository migrations match the reviewed source baseline; {len(actual - EXPECTED)} additional file(s) are explicitly allowlisted. Live-ledger identity gaps are documented separately.")
hardening = (MIGRATIONS / "20261023082526_harden_dispatch_team_assignment.sql").read_text()
for required in (
    "ALTER FUNCTION public.api_assign_incident_team(bigint, bigint[]) SET SCHEMA private",
    "SECURITY INVOKER",
    "private.tacresq_assign_incident_team",
):
    assert required in hardening, f"Missing private dispatch RPC hardening: {required}"

print("PASS: dispatcher team-assignment schema and RPC contract are present.")

presence = (MIGRATIONS / "20261202194507_responder_session_presence_and_assignment_guard.sql").read_text()
for required in (
    "CREATE TABLE IF NOT EXISTS private.responder_presence",
    "auth.jwt() ->> 'session_id'",
    "CREATE OR REPLACE FUNCTION public.api_responder_presence_heartbeat()",
    "CREATE OR REPLACE FUNCTION public.api_responder_presence_end()",
    "private.tacresq_responder_is_online(p.id)",
    "is_online",
    "last_seen_at",
):
    assert required in presence, f"Missing responder presence migration contract: {required}"

presence_acl = (MIGRATIONS / "20261202194516_harden_responder_presence_helper_access.sql").read_text()
for required in (
    "ALTER TABLE private.responder_presence ENABLE ROW LEVEL SECURITY",
    "REVOKE ALL ON TABLE private.responder_presence FROM PUBLIC, anon, authenticated",
    "REVOKE ALL ON FUNCTION private.tacresq_responder_is_online(bigint) FROM PUBLIC, anon, authenticated",
):
    assert required in presence_acl, f"Missing responder presence ACL hardening: {required}"

presence_expiry = (MIGRATIONS / "20261202195750_use_statement_time_for_responder_presence_expiry.sql").read_text()
assert "statement_timestamp() - interval '90 seconds'" in presence_expiry

internal_assignment_acl = (MIGRATIONS / "20261202200246_revoke_client_execute_on_internal_team_assignment.sql").read_text()
assert "REVOKE ALL ON FUNCTION private.tacresq_assign_incident_team(bigint,bigint[])" in internal_assignment_acl
assert "FROM PUBLIC, anon, authenticated" in internal_assignment_acl
assert "GRANT EXECUTE" not in internal_assignment_acl.upper()

claimable_contract = (MIGRATIONS / "20261202200630_align_claimable_presence_lifecycle_contract_format.sql").read_text()
assert "account_status = 'active'" in claimable_contract
assert "FOR SHARE" in claimable_contract
assert "private.tacresq_responder_is_online(v_actor_id)" in claimable_contract

assignment_suspension_race = (MIGRATIONS / "20261202203012_preserve_suspension_race_error_for_presence_assignment.sql").read_text()
assert "p.account_status IS DISTINCT FROM 'active'" in assignment_suspension_race
assert "USING ERRCODE='55006'" in assignment_suspension_race




search_path_fix = (MIGRATIONS / "20261023082939_pin_dispatch_team_search_path.sql").read_text()
assert "SET search_path = pg_catalog" in search_path_fix

print("PASS: public assignment RPCs are invoker wrappers over a private authorization-checked implementation.")
print("PASS: private assignment RPC pins its search path to pg_catalog.")
print("PASS: missing location_and_push migration recreates FCM storage, RLS, and RPCs.")

account_switch = (MIGRATIONS / "20261114153550_fcm_token_account_switch.sql").read_text()
for required in (
    "CREATE OR REPLACE FUNCTION public.api_register_fcm_token(p_token text)",
    "SECURITY DEFINER",
    "SET search_path = pg_catalog",
    "WHERE p.auth_user_id = auth.uid()",
    "ON CONFLICT (token) DO UPDATE",
    "REVOKE ALL ON FUNCTION public.api_register_fcm_token(text)",
    "GRANT EXECUTE ON FUNCTION public.api_register_fcm_token(text)",
):
    assert required in account_switch, f"Missing FCM account-switch ownership contract: {required}"

print("PASS: FCM token ownership is transferred only to the authenticated profile.")
print("PASS: incident status logging runs after insert to satisfy the incident foreign key.")

admin = (MIGRATIONS / "20261112215653_admin_role_audit_foundation.sql").read_text()
for required in (
    "CREATE TABLE public.admin_audit_logs",
    "ALTER TABLE public.admin_audit_logs ENABLE ROW LEVEL SECURITY",
    "CREATE OR REPLACE FUNCTION public.api_admin_list_users()",
    "CREATE OR REPLACE FUNCTION public.api_admin_set_user_role(",
    "CREATE OR REPLACE FUNCTION public.api_admin_list_audit_logs(",
    "REVOKE ALL ON FUNCTION public.api_admin_set_user_role(bigint, text, text) FROM PUBLIC, anon",
    "GRANT EXECUTE ON FUNCTION public.api_admin_set_user_role(bigint, text, text) TO authenticated",
    "Provide an audit reason between 10 and 500 characters",
):
    assert required.lower() in admin.lower(), f"Missing Admin security contract: {required}"
assert "FOR INSERT TO authenticated" not in admin
assert "FOR UPDATE TO authenticated" not in admin
assert "FOR DELETE TO authenticated" not in admin
assert "DROP FUNCTION" not in admin.upper()
assert "DELETE FROM" not in admin.upper()
pagination = (MIGRATIONS / "20261112215712_admin_server_side_user_pagination.sql").read_text()
assert "LIMIT p_limit OFFSET p_offset" in pagination
assert "SET search_path = pg_catalog" in pagination
assert "DROP FUNCTION" not in pagination.upper()
assert "DELETE FROM" not in pagination.upper()
print("PASS: Admin RPC authorization, append-only audit, and bounded pagination contracts are present.")

location_fallback = (MIGRATIONS / "20261112215721_require_incident_location_fallback.sql").read_text().lower()
for required in (
    "create or replace function public.tacresq_require_incident_location()",
    "set search_path = pg_catalog",
    "latitude and longitude must be supplied together",
    "a location pin or landmark/access detail is required",
    "an emergency description is required for the other type",
    "create trigger incidents_require_location_before_write",
    "before insert or update of latitude, longitude, location_notes, type, description on public.incidents",
):
    assert required in location_fallback, f"Missing required SOS location database guard: {required}"
assert "security definer" not in location_fallback
trigger_grant_revoke = (
    MIGRATIONS / "20261126100000_revoke_incident_trigger_function_client_execute.sql"
).read_text().lower()
for required in (
    "revoke all on function public.tacresq_require_incident_location()",
    "from public, anon, authenticated, service_role",
    "trigger-only incident input invariant",
):
    assert required in trigger_grant_revoke, f"Missing trigger-only function privilege hardening: {required}"
print("PASS: SOS inserts and location/type edits require a complete pin or a nonblank landmark/access detail.")

signup_validation = (MIGRATIONS / "20261112215734_require_requester_signup_contact.sql").read_text().lower()
for required in (
    "create or replace function public.tacresq_profile_on_signup()",
    "security definer",
    "set search_path = pg_catalog",
    "a full name is required for requester registration",
    "a valid mobile number is required for requester registration",
    "requester mobile numbers must contain 7 to 15 digits",
    "'requester'",
):
    assert required in signup_validation, f"Missing server-side requester signup requirement: {required}"
assert "raw_user_meta_data ->> 'role'" not in signup_validation
print("PASS: public signup enforces name/contact requirements and always provisions requester role.")


# Device registry remains backend-only until server-side proof verification exists.
device_security = (MIGRATIONS / "20261122050845_device_security_registry_foundation.sql").read_text()
for required in (
    "CREATE TABLE IF NOT EXISTS public.user_devices",
    "CREATE TABLE IF NOT EXISTS public.device_sessions",
    "CREATE TABLE IF NOT EXISTS public.device_challenges",
    "CREATE TABLE IF NOT EXISTS public.device_security_events",
    "CREATE TABLE IF NOT EXISTS public.device_integrity_checks",
    "ALTER TABLE public.user_devices ENABLE ROW LEVEL SECURITY",
    "ALTER TABLE public.device_sessions ENABLE ROW LEVEL SECURITY",
    "ALTER TABLE public.device_challenges ENABLE ROW LEVEL SECURITY",
    "ALTER TABLE public.device_security_events ENABLE ROW LEVEL SECURITY",
    "ALTER TABLE public.device_integrity_checks ENABLE ROW LEVEL SECURITY",
    "REVOKE ALL PRIVILEGES ON TABLE",
    "FROM PUBLIC, anon, authenticated, service_role",
    "TO service_role",
    "challenge_hash ~ '^[0-9a-f]{64}$'",
    "auth_session_id uuid NOT NULL UNIQUE",
    "ON DELETE RESTRICT",
    "GRANT USAGE, SELECT ON SEQUENCE",
    "device_security_events_id_seq",
    "device_integrity_checks_id_seq",
):
    assert required.lower() in device_security.lower(), (
        f"Missing device-security registry contract: {required}"
    )
assert "GRANT SELECT, INSERT, UPDATE ON TABLE public.user_devices TO authenticated" not in device_security
assert "GRANT SELECT ON TABLE public.user_devices TO authenticated" not in device_security
assert "CREATE POLICY" not in device_security.upper(), (
    "Device registry must remain backend-only until verified server endpoints are implemented"
)
assert "DELETE FROM" not in device_security.upper()
assert "DROP TABLE" not in device_security.upper()
assert "private_key" not in device_security.lower()
assert "access_token" not in device_security.lower()
assert "refresh_token" not in device_security.lower()
print("PASS: device registry is RLS-enabled, backend-only, challenge-hash based, and contains no stored secrets.")

core_privileges = (ROOT / "tools/test_core_table_privileges.sql").read_text()
for required in (
    "has_column_privilege('authenticated', table_oid, 'duty_status', 'UPDATE')",
    "has_column_privilege('authenticated', table_oid, 'role', 'UPDATE')",
    "has_column_privilege('authenticated', table_oid, 'status', 'UPDATE')",
    "has_column_privilege('authenticated', table_oid, 'requester_id', 'UPDATE')",
    "authenticated must use authorized RPCs instead of direct incident updates",
    "authenticated must not directly INSERT into public.%",
):
    assert required in core_privileges, f"Missing exact core-table privilege assertion: {required}"
assert "PostgreSQL has_table_privilege(..., 'UPDATE') intentionally returns false" in core_privileges
core_migration = (MIGRATIONS / "20261122050843_restrict_core_table_destructive_privileges.sql").read_text()
assert "incident creation, updates, and assignment use authorization-checked RPCs" in core_migration
print("PASS: core privilege runtime contract checks narrow updates and RPC-only client creation.")

device_bounds = (MIGRATIONS / "20261122050847_bound_device_registry_metadata.sql").read_text()
for required in (
    "user_devices_device_model_length_check",
    "user_devices_app_version_length_check",
    "user_devices_public_key_length_check",
    "device_sessions_expiry_check",
    "device_sessions_revocation_consistency_check",
    "device_challenges_max_lifetime_check",
    "interval '10 minutes'",
    "device_security_events_details_size_check",
    "octet_length(details::text) <= 8192",
    "device_integrity_checks_summary_size_check",
    "octet_length(result_summary::text) <= 4096",
):
    assert required.lower() in device_bounds.lower(), (
        f"Missing device-registry resource/expiry bound: {required}"
    )
assert "GRANT" not in device_bounds.upper()
assert "DROP " not in device_bounds.upper()
print("PASS: device registry metadata and event payloads are bounded; challenges expire within ten minutes.")


# Public dependency probe is intentionally data-free and cannot mutate state.
dependency_health = (MIGRATIONS / "20261122050850_public_data_free_dependency_health_rpc.sql").read_text()
for required in (
    "CREATE OR REPLACE FUNCTION public.api_dependency_health()",
    "RETURNS text",
    "LANGUAGE sql",
    "IMMUTABLE",
    "PARALLEL SAFE",
    "SECURITY INVOKER",
    "SET search_path = pg_catalog",
    "SELECT 'tacresq_database_ok'::text",
    "REVOKE ALL PRIVILEGES",
    "FROM PUBLIC, anon, authenticated, service_role",
    "GRANT EXECUTE",
    "TO anon, authenticated",
):
    assert required.lower() in dependency_health.lower(), (
        f"Missing least-privilege database health RPC contract: {required}"
    )
assert "SECURITY DEFINER" not in dependency_health.upper()
assert "FROM public." not in dependency_health.lower()
assert "INSERT " not in dependency_health.upper()
assert "UPDATE " not in dependency_health.upper()
assert "DELETE " not in dependency_health.upper()
assert "TRUNCATE " not in dependency_health.upper()
assert "GRANT EXECUTE ON FUNCTION public.api_dependency_health() TO service_role" not in dependency_health
print("PASS: dependency health RPC is a fixed-result SECURITY INVOKER with no table access or mutation.")

# The final forward ACL reconciliation removes client access to both existing
# and future public sequences, then catches public tables added after the
# earlier account-lifecycle trigger installer.
sequence_guard = (MIGRATIONS / "20261201090000_restrict_public_client_sequence_privileges.sql").read_text()
for required in (
    "REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public",
    "FROM PUBLIC, anon, authenticated",
    "ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public",
    "REVOKE ALL ON SEQUENCES FROM PUBLIC, anon, authenticated",
    "FROM PUBLIC, anon, authenticated, service_role",
    "GRANT USAGE, SELECT ON SEQUENCE",
    "public.incident_chat_download_events_id_seq",
    "CREATE TRIGGER tacresq_active_account_write_guard",
    "private.tacresq_reject_suspended_account_write()",
):
    assert required in sequence_guard, f"Missing final public ACL/account-write guard contract: {required}"
