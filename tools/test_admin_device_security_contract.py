from pathlib import Path

root = Path(__file__).resolve().parents[1]
migration = (root / "supabase/migrations/20261128100000_admin_device_security_inventory_and_revocation.sql").read_text()
client = (root / "backend/web/src/components/AdminDeviceSecurity.tsx").read_text()
styles = (root / "backend/web/src/components/AdminDeviceSecurity.css").read_text()
console = (root / "backend/web/src/pages/AdminConsole.tsx").read_text()
supabase = (root / "backend/web/src/lib/supabase.ts").read_text()
browser = (root / "tools/test_admin_portal_browser.py").read_text()

for token in ("tacresq_require_admin_mfa", "api_admin_list_device_security", "api_admin_revoke_device_binding",
              "device_security_events", "revoked_session_bindings", "auth_sessions_terminated"):
    assert token in migration, f"missing SQL security contract: {token}"
assert "char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500" in migration
assert "REVOKE ALL" in migration and "FROM PUBLIC, anon;" in migration
assert "REVOKE EXECUTE" in migration and "FROM service_role;" in migration
for token in ("getAdminDeviceSecurityPage", "revokeAdminDeviceBinding", "reason.trim().length < 10",
              "Existing Supabase Auth sessions were not terminated", "aria-modal=\"true\"",
              "device.account_role.replaceAll(\"_\", \" \")", "Account role:"):
    assert token in client, f"missing Admin device UI contract: {token}"
assert "grid-template-columns:1fr" in styles
assert "AdminDeviceSecurity" in console
assert "api_admin_list_device_security" in supabase and "api_admin_revoke_device_binding" in supabase
# A failed history read must never render as a successful empty history. Keep
# inventory/history/pagination errors separate and avoid surfacing raw provider
# exceptions in the privileged Admin interface.
for token in (
    "const [historyError, setHistoryError] = useState<string | null>(null)",
    "const [historyMoreError, setHistoryMoreError] = useState<string | null>(null)",
    "setHistoryError(\"Verification history could not be loaded. Check your access and connection, then retry.\")",
    "setHistoryMoreError(\"Older verification events could not be loaded safely. Close and reopen this device history to refresh its paging position.\")",
    "historyError ? <p",
    "Retry history",
    "historyMoreError ? \"Retry older events\"",
    "The revocation result could not be confirmed.",
    "Device inventory could not be loaded.",
):
    assert token in client, f"missing privacy-safe Admin device error state: {token}"
assert "cause.message" not in client, "Admin device UI must not surface raw provider exception text"
assert "historyError ? <p" in client, "failed event history must not be presented as an empty successful result"
assert "/rest/v1/rpc/api_admin_list_device_security" in browser
assert "Device security" in browser and "Test Android Device" in browser
assert "Verification history could not be loaded" in browser and "Retry history" in browser
assert "No verification or security events are recorded for this device." in client
assert "Device inventory could not be loaded" in browser
assert "api_admin_revoke_device_binding" in browser
assert "Approved device ownership recovery" in browser
assert "Admin device revocation requires a reason" in browser
# Inventory and event-history requests can overlap when filters change, the
# Admin switches devices, or a protected page is closed. Older responses must
# never overwrite the latest visible query/device state.
admin_ui = (root / "backend/web/src/components/AdminDeviceSecurity.tsx").read_text()
for token in (
    "useRef", "inventoryRequestRef", "historyRequestRef",
    "requestId !== inventoryRequestRef.current",
    "requestId !== historyRequestRef.current",
    "return () => { inventoryRequestRef.current += 1; }",
    "function closeHistory()", "historyRequestRef.current += 1",
    "setHistoryLoadingMore(false)",
    "setObservedAt(null)",
    "setSessionSemantics(\"\")",
):
    assert token in admin_ui, f"missing stale-response protection in Admin device UI: {token}"

for token in (
    "function isRecord(value: unknown)",
    "function isDeviceSecurityUuid(value: unknown)",
    "function isDeviceSecurityTimestamp(value: unknown)",
    "T\\d{2}:\\d{2}:\\d{2}",
    "function isAdminDeviceSecurityRecord(value: unknown)",
    "function isAdminDeviceSecurityEvent(value: unknown)",
    "Number.isSafeInteger(value.total_count)",
    "value.devices.every(isAdminDeviceSecurityRecord)",
    "value.events.every(isAdminDeviceSecurityEvent)",
    "duplicate device identifiers",
    "duplicate event identifiers",
    "data.device_id !== deviceId",
    "data.auth_sessions_terminated !== false",
    "device inventory filters are outside the allowed range",
    "device event-history filters are outside the allowed range",
    "reason.trim().length < 10",
):
    assert token in supabase, f"missing runtime validation for Admin device-security RPC data: {token}"

print("Admin device-security UI and RPC source contracts passed.")


# Owner-facing self-service, lost-device recovery, event history, and bound-session
# authorization must be implemented in executable SQL rather than UI-only flags.
self_service = (root / "supabase/migrations/20261128110000_user_device_self_service_and_bound_authorization.sql").read_text()
for token in (
    "device_security_my_list_devices", "device_security_my_list_events",
    "device_security_my_revoke_device", "device_security_revoke_all_my_devices",
    "device_security_admin_list_events", "tacresq_require_bound_device_session",
    "auth.sessions", "FOR SHARE", "lost_device_recovery",
    "emergency_access_preserved", "auth_sessions_terminated",
):
    assert token in self_service, f"missing device self-service/server authorization contract: {token}"
assert "api_create_incident_v4" not in self_service
assert "api_update_my_incident" not in self_service
assert "api_claim_incident" not in self_service
assert "api_set_incident_claimable" not in self_service
assert "api_create_incident_v4" not in self_service and "emergency_access_preserved" in self_service
# The verifier must validate the database-returned challenge context before
# dereferencing it or constructing a signed message. Unknown/malformed
# context is a bounded client rejection, not an unhandled 500.
verifier_edge = (root / "supabase/functions/tacresq-device-verifier/index.ts").read_text()
for token in (
    "function isChallengeContext(value: unknown)",
    "Number.isSafeInteger(profileId)",
    "const ISO_TIMESTAMP =",
    "!ISO_TIMESTAMP.test(context.expires_at)",
    "^[1-9]\\d*$",
    "typeof context.device_uid !== \"string\"",
    "(context.purpose === \"registration\" ? context.device_uid !== \"-\" : !UUID.test(context.device_uid))",
    "context.challenge_id !== payload.challengeId",
    "context.auth_session_id !== auth.authSessionId",
    "Date.parse(context.expires_at) <= Date.now()",
    'context.key_algorithm === "ES256"',
    'return json({ error: "Device proof is invalid or unavailable" }, 400)',
):
    assert token in verifier_edge, f"missing verifier challenge-context validation: {token}"

runtime = (root / "tools/test_admin_device_security.sql").read_text()
assert "device_self_service_contract" in runtime
assert "tacresq_require_bound_device_session" in runtime
for token in (
    "tacresq_require_recent_authentication",
    "device_security_my_revoke_device_unchecked",
    "device_security_revoke_all_my_devices_unchecked",
    "auth.sessions",
    "interval ''5 minutes''",
):
    assert token in runtime, f"missing runtime recent-auth recovery contract: {token}"

android_api = (root / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
android_repository = (root / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
android_contract = (root / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text()
android_ui = (root / "app/src/main/java/com/tacresq/app/ui/MyDevicesPanel.kt").read_text()
android_root = (root / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text()
for token in (
    "TacDeviceSecurityApi", "device_security_my_list_devices",
    "device_security_my_list_events", "device_security_my_revoke_device",
    "device_security_revoke_all_my_devices", "authSessionsTerminated",
):
    assert token in android_api + android_contract, f"missing Android device API contract: {token}"
for token in (
    "My Devices", "Lost-device recovery", "View history", "Revoke all devices",
    "New device registration is currently paused", "requester SOS and emergency access remain available",
):
    assert token in android_ui, f"missing Android device-management UI: {token}"
assert "MyDevicesPanel(repository = repository, userId = user.id)" in android_root
assert "DeviceProofVerifierApi" not in android_ui
assert "result.authSessionsTerminated" in android_repository
assert "result.emergencyAccessPreserved" in android_repository
assert "result.trustStatus != \"revoked\"" in android_repository
for token in (
    "AtomicLong",
    "deviceRequestGeneration",
    "historyRequestGeneration",
    "requestId != deviceRequestGeneration.get()",
    "requestId != historyRequestGeneration.get()",
    "fun closeHistory()",
    "historyRequestGeneration.incrementAndGet()",
    "historyDevice?.deviceId == device.deviceId",
    "devices.size == expectedOffset",
    "history.size == expectedOffset",
    "loadingMoreDevices = false",
    "historyLoadingMore = false",
    "var loadingMoreDevices by remember(userId)",
    "var busy by remember(userId)",
    "var error by remember(userId)",
    "var notice by remember(userId)",
    "var selected by remember(userId)",
    "var reason by remember(userId)",
    "var recoveryOpen by remember(userId)",
    "var recoveryReason by remember(userId)",
    "var historyDevice by remember(userId)",
    "var history by remember(userId)",
    "var historyTotal by remember(userId)",
    "var historyLoadingMore by remember(userId)",
    "var historyLoading by remember(userId)",
):
    assert token in android_ui, f"missing Android My Devices stale-response protection: {token}"
for emergency_rpc in (
    "CREATE OR REPLACE FUNCTION public.api_create_incident_v4",
    "CREATE OR REPLACE FUNCTION public.api_update_my_incident",
    "CREATE OR REPLACE FUNCTION public.api_claim_incident",
    "CREATE OR REPLACE FUNCTION public.api_set_incident_claimable",
    "CREATE OR REPLACE FUNCTION public.api_update_incident_status",
):
    assert emergency_rpc not in self_service, f"device checkpoint must not alter emergency/dispatch RPC: {emergency_rpc}"
assert "PERFORM private.tacresq_require_bound_device_session()" in self_service
assert "ORDER BY e.created_at DESC,e.id DESC" in self_service
assert "jsonb_agg(item ORDER BY occurred_at DESC,event_id DESC)" in self_service
assert "jsonb_agg(x.item ORDER BY x.registered_at DESC,x.device_id DESC)" in self_service
assert self_service.count("WHERE p.auth_user_id=auth.uid() AND p.account_status='active' FOR SHARE;") == 4
assert "d.id AS device_id" in self_service

staged = (root / "app/src/main/java/com/tacresq/app/data/security/DeviceRegistrationCoordinator.kt").read_text()
staged_tests = (root / "app/src/test/java/com/tacresq/app/data/security/DeviceRegistrationCoordinatorTest.kt").read_text()
key_store = (root / "app/src/main/java/com/tacresq/app/data/local/DeviceProofKeyStore.kt").read_text()
verifier = (root / "app/src/main/java/com/tacresq/app/data/remote/DeviceProofVerifierApi.kt").read_text()
assert "const val ENABLED = false" in staged
assert "DeviceRegistrationPolicy.ENABLED" in staged
assert "session_id" in staged and "JsonParser" in staged
assert "authSessionId: String" not in staged
assert "revokeDeviceBinding" in staged
assert "deleteLocalKeyAfterRevocation" not in staged
assert "local-key deletion requires a separately persisted local binding ID" in staged
assert "proveCurrentSession" in staged
assert "mismatched session binding" in staged
assert "Server-side device revocation was not confirmed" in staged
assert "DeviceRegistrationCoordinator(" not in android_root
assert "DeviceProofVerifierApi.create()" not in android_root
assert "DeviceProofKeyOperations" in key_store and "DeviceProofVerifierOperations" in verifier
for token in (
    "registrationIsDisabledByDefaultAndDoesNotCreateKey",
    "sessionProofUsesBearerSessionAndDoesNotCreateOrRotateKey",
    "mismatchedSessionProofDeviceResultIsRejected",
    "mismatchedSessionProofDeviceUidIsRejected",
    "revokingAnotherDeviceDoesNotDeleteThisInstallationsKey",
    "mismatchedServerRevocationResultDoesNotChangeLocalKey",
):
    assert token in staged_tests, f"missing staged registration/recovery test: {token}"

local_integration = (root / "tools/test_device_verifier_local.mjs").read_text()
for token in (
    "device_security_my_list_devices",
    "device_security_my_list_events",
    "concurrentRevocations",
    "assertBoundDeviceCheckpointAccepts",
    "assertBoundDeviceCheckpointRejects",
    "device_security_revoke_all_my_devices",
    "assertAdminMfaGuard",
    "device_security_admin_list_events",
    "api_create_incident_v4",
):
    assert token in local_integration, f"missing local device-security integration coverage: {token}"
for token in (
    "assertAdminRevokeReasonRejected",
    "adminRevokeDevice",
    "admin_device_security",
    "sosAfterDeviceRevocation",
    "dispatchDefinitions",
):
    assert token in local_integration, f"missing Admin revocation/emergency-availability integration coverage: {token}"

# My Devices must not present failed inventory/history reads as successful empty results.
assert android_ui.index("else if (error != null)") < android_ui.index("No device registrations are recorded for this account.")
assert "var historyError by remember(userId)" in android_ui
assert "var devicesMoreError by remember(userId)" in android_ui
assert "var historyMoreError by remember(userId)" in android_ui
assert "devicesMoreError?.let { Text(it, color = MaterialTheme.colorScheme.error) }" in android_ui
assert "historyMoreError?.let { Text(it, color = MaterialTheme.colorScheme.error) }" in android_ui
assert '.onFailure { devicesMoreError = "More devices could not be loaded. Retry to continue." }' in android_ui
assert '.onFailure { historyMoreError = "Older device events could not be loaded. Retry to continue." }' in android_ui
assert "var actionError by remember(userId)" in android_ui
assert android_ui.count("actionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }") == 2
assert "else if (historyError != null)" in android_ui
assert "Text(\"Retry device inventory\")" in android_ui
assert "Text(\"Retry history\")" in android_ui
assert "if (devices.isNotEmpty() || error != null)" in android_ui
assert ".message" not in android_ui
assert "Your device inventory could not be loaded. Check your connection and retry." in android_ui
assert "Device history could not be loaded. Check your connection and retry." in android_ui
assert "Device revocation could not be confirmed. If you have not signed in again within five minutes, sign out and back in, then retry." in android_ui
assert "Lost-device recovery could not be confirmed. If you have not signed in again within five minutes, sign out and back in, then retry." in android_ui
assert '.onFailure { historyError = "Device history could not be loaded. Check your connection and retry." }' in android_ui


recent_auth = (root / "supabase/migrations/20261129110000_require_recent_auth_for_device_recovery.sql").read_text()
for token in (
    "tacresq_require_recent_authentication",
    "auth.jwt() ->> 'session_id'",
    "FROM auth.sessions AS s",
    "s.created_at",
    "v_created_at < v_now - interval '5 minutes'",
    "device_security_my_revoke_device_unchecked",
    "device_security_revoke_all_my_devices_unchecked",
    "PERFORM private.tacresq_require_recent_authentication()",
    "GRANT EXECUTE ON FUNCTION public.device_security_my_revoke_device(uuid, text)",
    "GRANT EXECUTE ON FUNCTION public.device_security_revoke_all_my_devices(text)",
):
    assert token in recent_auth, f"missing recent-authentication recovery boundary: {token}"


# Admin WebAuthn is a Supabase MFA factor (not the passwordless passkey API).
passkeys = (root / "backend/web/src/components/AdminPasskeys.tsx").read_text()
passkeys_css = (root / "backend/web/src/components/AdminPasskeys.css").read_text()
for token in (
    "auth.mfa.webauthn.register({",
    "auth.mfa.webauthn.authenticate({",
    "auth.mfa.unenroll({ factorId: confirmedTarget.id })",
    "const currentTarget = beforeFactors.find((candidate) => candidate.id.toLowerCase() === factor.id.toLowerCase())",
    "auth.mfa.challengeAndVerify({",
    "fresh Google Authenticator verification",
    "auth.mfa.listFactors()",
    "auth.mfa.getAuthenticatorAssuranceLevel()",
    "currentAuthenticationMethods",
    'method === "totp"',
    "assurance?.currentLevel !== \"aal2\" || !usedTotp",
    "candidate.factor_type === \"webauthn\"",
    "window.isSecureContext",
    "VITE_TACRESQ_WEBAUTHN_RP_ID",
    '"PublicKeyCredential" in window',
    "friendlyName.length > 120",
    "mfa_webauthn_enroll_not_enabled",
    "mfa_webauthn_verify_not_enabled",
    "webauthn_credential_exists",
    "webauthn_credential_not_found",
    "Google Authenticator TOTP remains mandatory",
    "within five minutes",
    "safeWebAuthnError",
):
    assert token in passkeys, f"missing WebAuthn MFA lifecycle/step-up behavior: {token}"
assert "auth.passkey." not in passkeys, "WebAuthn MFA must not be confused with passwordless passkey credentials"
assert "experimental: { passkey: true }" not in supabase, "MFA WebAuthn must not rely on passwordless passkey opt-in"
assert 'error.message?.toLowerCase().includes("webauthn")' in supabase
assert "Verify a registered WebAuthn passkey in Admin Security" in supabase
assert "AdminPasskeys" in console
assert ".admin-passkeys__item" in passkeys_css and "@media(max-width:640px)" in passkeys_css
for token in (
    'get_by_role("heading", name="WebAuthn passkeys")',
    'page.locator(".admin-passkeys")',
    'Google Authenticator TOTP',
    'Register passkey',
    'get_by_label("Google Authenticator code")',
    'Confirm removal',
    'fresh TOTP to remove a lost passkey',
):
    assert token in browser, f"missing Chromium WebAuthn panel assertion: {token}"
# The Security Center must load the global protected event stream, not only
# the history for a selected device. Keep its loading/error/empty states,
# pagination, severity labels, and stale-response protection independent.
for token in (
    'getAdminDeviceSecurityEvents(null, 25, securityEventsOffset)',
    'const [securityEvents, setSecurityEvents]',
    'const [securityEventsTotal, setSecurityEventsTotal]',
    'const [securityEventsError, setSecurityEventsError]',
    'const [securityEventsObservedAt, setSecurityEventsObservedAt]',
    'securityEventsRequestRef',
    'requestId !== securityEventsRequestRef.current',
    'Security events &amp; alerts',
    'GLOBAL EVENT STREAM',
    'event.severity',
    'setSecurityEventsHasMore(page.events.length === 25 && securityEventsOffset + 25 < page.total_count)',
    'disabled={securityEventsOffset === 0 || securityEventsLoading || Boolean(securityEventsError)}',
    'No device-security events were returned by the integrated source.',
    'Security events could not be loaded.',
    'admin-device-security__severity--critical',
    "Recorded trace reference · <code>{event.trace_id}</code>",
    'onFindRelated(event.trace_id!)',
):
    assert token in client or token in styles, f"missing global Admin security-event UI contract: {token}"
for token in (
    'global_device_event_calls',
    'params.get("p_device_id") is None',
    '"event_type": "suspicious_activity"',
    '"severity": "high"',
    'Security events & alerts',
    'Synthetic repeated proof failures',
    '1 recorded event',
):
    assert token in browser, f"missing browser fixture/acceptance for global security events: {token}"

print("Admin WebAuthn MFA and TOTP-preservation source contracts passed.")


# Debounce the Admin inventory search so each typed character does not launch a
# separate protected Supabase RPC. The visible input remains controlled and
# accessible, while the applied query is reset to the first result page.
assert 'const [searchInput, setSearchInput] = useState("");' in client
assert 'window.setTimeout(() => {' in client
assert 'setQuery(searchInput);' in client
assert 'setOffset(0);' in client
assert '}, 300);' in client
assert 'return () => window.clearTimeout(timeoutId);' in client
assert '}, [searchInput]);' in client
assert 'value={searchInput} onChange={(event) => setSearchInput(event.target.value)}' in client
assert 'aria-label="Search registered devices and accounts"' in client


# Refreshing the global event feed must return to the newest page instead of
# leaving the operator on an older offset after new events have arrived.
assert "function refreshLatestSecurityEvents()" in client
latest_refresh = client.split("function refreshLatestSecurityEvents()", 1)[1].split("\n  }", 1)[0]
assert "if (securityEventsOffset === 0)" in latest_refresh
assert "void refreshSecurityEvents();" in latest_refresh
assert "setSecurityEventsOffset(0);" in latest_refresh
assert "onClick={refreshLatestSecurityEvents}" in client


# The history "load older" control can be activated twice before React commits
# the loading-state render. A synchronous ref lock must serialize page reads,
# and closing history must release the lock while invalidating the old request.
for token in (
    "const historyMoreRequestRef = useRef(false);",
    "historyMoreRequestRef.current || historyLoadingMore",
    "historyMoreRequestRef.current = true;",
    "historyMoreRequestRef.current = false;",
    "if (requestId === historyRequestRef.current)",
    "function closeHistory()",
):
    assert token in admin_ui, f"missing serialized device-history pagination contract: {token}"
close_history = admin_ui.split("function closeHistory()", 1)[1].split("\n  }", 1)[0]
assert "historyRequestRef.current += 1;" in close_history
assert "historyMoreRequestRef.current = false;" in close_history


# Switching directly from one device's history to another must release the
# previous device's pagination lock; the stale request is invalidated by the
# generation increment and must not strand the newly selected device.
show_history = admin_ui.split("async function showHistory(", 1)[1].split("async function loadOlderHistory()", 1)[0]
assert "const requestId = ++historyRequestRef.current;" in show_history
assert "historyMoreRequestRef.current = false;" in show_history
assert show_history.index("historyMoreRequestRef.current = false;") < show_history.index("setHistoryDevice(device);")

for token in (
    "AtomicBoolean",
    "deviceMoreRequestInFlight.compareAndSet(false, true)",
    "historyMoreRequestInFlight.compareAndSet(false, true)",
    "deviceMoreRequestInFlight.set(false)",
    "historyMoreRequestInFlight.set(false)",
    "DisposableEffect(userId)",
    "deviceGeneration.incrementAndGet()",
    "historyGeneration.incrementAndGet()",
):
    assert token in android_ui, f"missing Android device-pagination serialization or account-switch invalidation: {token}"

# Device revocation is a privileged, non-idempotent UI action. React state alone
# is not a synchronous lock, so the handler must acquire a ref before awaiting
# the RPC and release it in finally on both success and failure.
assert "const revokeRequestInFlightRef = useRef(false);" in client
revoke_handler = client.split("async function revoke()", 1)[1].split("function closeHistory()", 1)[0]
assert "revokeRequestInFlightRef.current" in revoke_handler
assert "revokeRequestInFlightRef.current = true;" in revoke_handler
assert "revokeRequestInFlightRef.current = false;" in revoke_handler
assert revoke_handler.index("revokeRequestInFlightRef.current = true;") < revoke_handler.index("await revokeAdminDeviceBinding(")
assert revoke_handler.index("revokeRequestInFlightRef.current = false;") > revoke_handler.index("finally {")

# The privileged revocation confirmation must be keyboard-operable: focus is
# moved into the dialog, trapped while open, Escape is ignored during an
# in-flight mutation, and focus returns to the initiating device action.
for token in (
    "const revokeDialogRef = useRef<HTMLElement | null>(null);",
    "const revokeTriggerRef = useRef<HTMLButtonElement | null>(null);",
    "revokeTriggerRef.current?.focus();",
    "revokeDialogRef.current;",
    'activeDialog.querySelectorAll<HTMLElement>(focusableSelector)',
    'event.key === "Escape"',
    "if (!revokeRequestInFlightRef.current) setSelected(null);",
    'event.key !== "Tab"',
    "activeDialog.contains(document.activeElement)",
    'document.addEventListener("keydown", handleDialogKeyDown)',
    'document.removeEventListener("keydown", handleDialogKeyDown)',
    "revokeTriggerRef.current = event.currentTarget;",
    "ref={revokeDialogRef}",
    'aria-describedby="admin-device-revoke-description"',
    'id="admin-device-revoke-description"',
):
    assert token in client, f"missing accessible Admin device-revocation dialog behavior: {token}"

# The global Admin device-event reader exposes minimized metadata plus validated
# W3C trace and historical Auth-session IDs for cross-feed investigation.
trace_migration = (root / "supabase/migrations/20261130120000_admin_device_security_trace_correlation.sql").read_text()
for token in (
    "device_security_admin_list_events",
    "PERFORM private.tacresq_require_admin_mfa()",
    "PERFORM private.tacresq_require_bound_device_session()",
    "'trace_id'",
    "e.trace_id ~ '^[0-9a-f]{32}$'",
    "trace IDs are not identity or authorization",
):
    assert token in trace_migration, f"missing protected device-event trace correlation: {token}"

assert "trace_id: string | null;" in supabase
assert 'value.trace_id === null || (typeof value.trace_id === "string" && /^[0-9a-f]{32}$/.test(value.trace_id))' in supabase
assert "auth_session_id: string | null;" in supabase
assert "value.auth_session_id === null" in supabase
session_migration = (root / "supabase/migrations/20261201060000_admin_device_security_session_correlation.sql").read_text()
for token in (
    "device_security_admin_list_events",
    "PERFORM private.tacresq_require_admin_mfa()",
    "PERFORM private.tacresq_require_bound_device_session()",
    "'auth_session_id'",
    "e.auth_session_id IS NOT NULL",
    "historical signed Auth session ID",
):
    assert token in session_migration, f"missing protected device-event session correlation: {token}"
for token in (
    "event.auth_session_id",
    "Find session activity",
    "event.auth_session_id,",
):
    assert token in client, f"missing device alert session-correlation UI: {token}"
assert client.count("onFindRelated(event.auth_session_id!)") >= 2, "global and per-device history must both link to Auth-session activity"
assert 'const headers = ["event_id", "occurred_at", "event_type", "severity", "account_name", "profile_id", "device_id", "reason", "source", "auth_sessions_terminated", "trace_id", "auth_session_id"]' in client
assert "event.source, event.auth_sessions_terminated, event.trace_id, event.auth_session_id," in client


# Global device-security offset paging must fail closed if rows or totals drift
# between requests. A full-looking final page is not enough when the server's
# total changes; cross-page order and identity checks remain in place as well.
global_events_reader = client.split("const refreshSecurityEvents = useCallback(async () => {", 1)[1].split("}, [securityEventsOffset]);", 1)[0]
for token in (
    "const expectedPageLength = Math.min(25, Math.max(0, page.total_count - securityEventsOffset));",
    "page.events.length !== expectedPageLength",
    "previousPage.total_count !== page.total_count",
    "securityEventsOffset === previousPage.offset + 25",
    "securityEventsOffset === previousPage.offset - 25",
    "orderingBoundary = previousPage.last ?? undefined",
    "backwardBoundary = previousPage.first ?? undefined",
    "assertNewestFirst([backwardBoundary], page.events[page.events.length - 1]);",
    "The security event page skipped an expected offset.",
    "first: page.events[0] ?? null",
    "last: page.events[page.events.length - 1] ?? null",
    "total_count: page.total_count",
):
    assert token in global_events_reader, f"missing stable device-security event pagination guard: {token}"

# Admin-originated device events must inherit the verified actor session from
# PostgREST JWT context when the SECURITY DEFINER writer omits it. Trusted
# verifier events already pass their session explicitly and remain unchanged.
for token in (
    "private.tacresq_current_auth_session_id()",
    "current_setting('request.jwt.claims', true)",
    "FROM auth.sessions AS s",
    "s.id = v_session_uuid",
    "s.user_id = v_user_uuid",
    "NEW.auth_session_id := private.tacresq_current_auth_session_id()",
    "BEFORE INSERT ON public.device_security_events",
):
    assert token in session_migration, f"missing verified Admin session writer context: {token}"

assert session_migration.rstrip().endswith("COMMIT;"), "session-correlation migration must end at its transaction commit"
assert session_migration.count("COMMIT;") == 1, "session-correlation migration must not contain duplicated trailing SQL"
