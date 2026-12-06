#!/usr/bin/env python3
"""Offline contract checks for authenticated, session-scoped responder presence.

These source assertions complement (but do not replace) PostgreSQL migration replay
and authenticated Android/device integration tests.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
migration = (ROOT / "supabase/migrations/20261202194507_responder_session_presence_and_assignment_guard.sql").read_text()
hardening = (ROOT / "supabase/migrations/20261202194516_harden_responder_presence_helper_access.sql").read_text()
expiry = (ROOT / "supabase/migrations/20261202195750_use_statement_time_for_responder_presence_expiry.sql").read_text()
assignment_acl = (ROOT / "supabase/migrations/20261202200246_revoke_client_execute_on_internal_team_assignment.sql").read_text()
suspension_race = (ROOT / "supabase/migrations/20261202203012_preserve_suspension_race_error_for_presence_assignment.sql").read_text()
api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text()
supabase_api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text()
models = (ROOT / "app/src/main/java/com/tacresq/app/data/model/Models.kt").read_text()
dispatcher_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()
replay = (ROOT / "tools/test_supabase_migration_replay.sh").read_text()
claiming_test = (ROOT / "tools/test_responder_incident_claiming.sql").read_text()

checks = {
    "presence is stored per profile and signed Auth session in the private schema": (
        "CREATE TABLE IF NOT EXISTS private.responder_presence" in migration
        and "PRIMARY KEY (profile_id, session_id)" in migration
        and "session_id uuid NOT NULL" in migration
    ),
    "heartbeat derives profile and session from the authenticated JWT, not client arguments": (
        "auth.uid()" in migration
        and "auth.jwt() ->> 'session_id'" in migration
        and "CREATE OR REPLACE FUNCTION public.api_responder_presence_heartbeat()" in migration
        and "p_profile_id" not in migration.split("CREATE OR REPLACE FUNCTION public.api_responder_presence_heartbeat()", 1)[1].split("$function$;", 1)[0]
    ),
    "heartbeat only accepts active responder and driver profiles": (
        "p.role IN ('responder','driver')" in migration
        and "p.account_status = 'active'" in migration
    ),
    "presence expires after missed heartbeats and stale rows are bounded": (
        "interval '90 seconds'" in migration
        and "interval '30 days'" in migration
        and "statement_timestamp() - interval '90 seconds'" in expiry
        and "REVOKE ALL ON FUNCTION private.tacresq_responder_is_online(bigint) FROM PUBLIC, anon, authenticated" in expiry
    ),
    "clients can call only the authenticated heartbeat/end RPCs, not read the table or helper": (
        "GRANT EXECUTE ON FUNCTION public.api_responder_presence_heartbeat() TO authenticated" in migration
        and "GRANT EXECUTE ON FUNCTION public.api_responder_presence_end() TO authenticated" in migration
        and "REVOKE ALL ON FUNCTION private.tacresq_responder_is_online(bigint) FROM PUBLIC, anon, authenticated" in migration
        and "ALTER TABLE private.responder_presence ENABLE ROW LEVEL SECURITY" in hardening
        and "REVOKE ALL ON TABLE private.responder_presence FROM PUBLIC, anon, authenticated" in hardening
    ),
    "dispatcher assignment requires fresh online presence as well as available duty status": (
        "p.duty_status='available'" in migration
        and "AND private.tacresq_responder_is_online(p.id)" in migration
    ),
    "field claim and claimable queue both enforce live presence server-side": (
        "IF NOT private.tacresq_responder_is_online(v_actor_id)" in migration
        and "OR NOT private.tacresq_responder_is_online(v_actor_id)" in migration
    ),
    "Android API exposes session presence without a client-supplied identity": (
        "interface TacPresenceApi" in api
        and "suspend fun heartbeatResponderPresence()" in api
        and "suspend fun endResponderPresence(accessToken: String)" in api
        and "@POST(\"rest/v1/rpc/api_responder_presence_heartbeat\")" in supabase_api
        and "@POST(\"rest/v1/rpc/api_responder_presence_end\")" in supabase_api
    ),
    "heartbeat uses direct authenticated Supabase RPC and logout ends presence before Auth revocation": (
        "rpc.responderPresenceHeartbeat(EmptyRpcBody())" in supabase_api
        and 'rpc.responderPresenceEnd(EmptyRpcBody(), "Bearer $accessToken")' in supabase_api
        and "endResponderPresence(capturedToken)" in repository
        and repository.index("endResponderPresence(capturedToken)") < repository.index("api.logout(capturedToken)")
    ),
    "Android heartbeats only responder/driver sessions independently of GPS consent": (
        "role != Role.RESPONDER && role != Role.DRIVER" in app_root
        and "container.repository.heartbeatResponderPresence()" in app_root
        and "delay(30_000L)" in app_root
        and "Presence is independent of GPS consent" in app_root
    ),
    "claim queue and claim action refresh presence before making the request": (
        repository.split("suspend fun getClaimableIncidents()", 1)[1].split("suspend fun setIncidentClaimable", 1)[0].index("heartbeatResponderPresence()")
        < repository.split("suspend fun getClaimableIncidents()", 1)[1].split("suspend fun setIncidentClaimable", 1)[0].index("api.claimableIncidents()")
        and repository.split("suspend fun claimIncident(", 1)[1].split("suspend fun getClaimableIncidents()", 1)[0].index("heartbeatResponderPresence()")
        < repository.split("suspend fun claimIncident(", 1)[1].split("suspend fun getClaimableIncidents()", 1)[0].index("api.claimIncident(incidentId)")
    ),
    "dispatcher field-unit directory defaults to online-first and exposes presence filters": (
        'var unitFilter by rememberSaveable(user.id) { mutableStateOf("all") }' in app_root
        and '"online" -> units.filter { it.isOnline == true }' in app_root
        and '"offline" -> units.filter { it.isOnline != true }' in app_root
        and 'compareByDescending<User> { it.isOnline == true }' in app_root
        and '"all" to "All units · online first"' in app_root
        and '"online" to "Online only"' in app_root
        and '"offline" to "Offline only"' in app_root
        and 'androidx.compose.material3.IconButton(' in app_root
        and 'unit.role.label' in app_root
    ),
    "dispatcher model parses online and last-seen metadata": (
        '@SerializedName("is_online") val isOnline: Boolean? = null' in models
        and '@SerializedName("last_seen_at") val lastSeenAt: String? = null' in models
    ),
    "suspension-first assignment preserves SQLSTATE 55006 after the responder row lock": (
        "p.account_status IS DISTINCT FROM 'active'" in suspension_race
        and "USING ERRCODE='55006'" in suspension_race
    ),
    "internal assignment implementation stays non-client-executable": (
        "REVOKE ALL ON FUNCTION private.tacresq_assign_incident_team(bigint,bigint[])" in assignment_acl
        and "FROM PUBLIC, anon, authenticated" in assignment_acl
        and "GRANT EXECUTE" not in assignment_acl
    ),
    "field-claim SQL test rejects offline responder and accepts fresh presence": (
        "v_result->>'code' IS DISTINCT FROM 'OFFLINE'" in claiming_test
        and "INSERT INTO private.responder_presence" in claiming_test
        and "(v_result->>'status') IS DISTINCT FROM 'claimed'" in claiming_test
    ),
    "clean-replay fixture rejects assignment to a responder without a heartbeat": (
        "INSERT INTO private.responder_presence" in replay
        and "Dispatcher must not assign a field unit without a fresh responder session heartbeat" in replay
        and "statement_timestamp() - interval '120 seconds'" in replay
        and "Dispatcher must not assign a responder whose presence heartbeat has expired" in replay
    ),
    "both dispatcher field-unit lists show one online/offline presence state without duty-status duplication": (
        'if (unit.isOnline == true) "Online" else "Offline"' in app_root
        and 'unit.dutyStatus?.label ?: "Status unavailable"' not in app_root
        and 'unit.dutyStatus?.label' not in app_root.split('destination == AppDestination.SECONDARY && role == Role.DISPATCHER -> {', 1)[1].split('destination == AppDestination.CHAT -> {', 1)[0]
    ),
    "only fresh, unassigned responders are eligible for a new team": (
        "val activelyAssignedUnitIds = state.incidents" in dispatcher_screen
        and "it.id !in activelyAssignedUnitIds" in dispatcher_screen
        and "val availableUnits = if (state.assignmentDataFresh)" in dispatcher_screen
        and "it.dutyStatus == DutyStatus.AVAILABLE &&" in dispatcher_screen
        and "it.isOnline == true &&" in dispatcher_screen
        and 'val presenceLabel = if (unit.isOnline == true) "Online" else "Offline"' in dispatcher_screen
        and 'presenceLabel,' in dispatcher_screen
        and 'unit.dutyStatus?.label' not in dispatcher_screen.split("private fun UnitCard(unit: User)", 1)[1].split("private fun waitingAgeLabel", 1)[0]
        and 'unit.lastSeenAt' not in dispatcher_screen.split("private fun UnitCard(unit: User)", 1)[1].split("private fun waitingAgeLabel", 1)[0]
        and "it.dutyStatus == DutyStatus.AVAILABLE &&" in dispatcher_screen
        and "it.isOnline == true &&" in dispatcher_screen
    ),
}

for label, passed in checks.items():
    if not passed:
        raise SystemExit(f"FAIL: {label}")
    print(f"PASS: {label}")

print("Responder session-presence contract passed.")
