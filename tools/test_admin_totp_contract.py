#!/usr/bin/env python3
"""Contract checks for TACResQ Admin TOTP settings and privileged MFA enforcement."""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
gate = (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text()
totp_settings = (ROOT / "backend/web/src/components/AdminTotpSettings.tsx").read_text()
settings_workspace = (ROOT / "backend/web/src/pages/AdminSettingsWorkspace.tsx").read_text()
security_workspace = (ROOT / "backend/web/src/pages/AdminSecurityWorkspace.tsx").read_text()
home = (ROOT / "backend/web/src/pages/Home.tsx").read_text()
admin = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text()
migration = (ROOT / "supabase/migrations/20261122050858_require_totp_for_admin_rpcs.sql").read_text().lower()
audit_page_migration = (ROOT / "supabase/migrations/20261125020814_admin_audit_server_pagination.sql").read_text().lower()

for marker in (
    'factortype: "totp"',
    'friendlyname: "tacresq administrator"',
    "auth.mfa.enroll(",
    "auth.mfa.listfactors()",
    'candidate.status === "verified"',
    'candidate.factor_type !== "totp"',
    "auth.mfa.challengeandverify({ factorid, code })",
    'method.method === "totp"',
    'data.currentlevel !== "aal2"',
    'autocomplete="one-time-code"',
    'pattern="[0-9]{6}"',
):
    assert marker in (gate + totp_settings).lower(), f"Missing Admin TOTP flow marker: {marker}"

assert "AdminMfaGate" in home and 'profile.role === "admin"' in home
assert '<AdminPasswordSettings />' in security_workspace and '<AdminTotpSettings />' in security_workspace and '<AdminSecurityStatus />' in security_workspace and '<AdminPasskeys />' in security_workspace
assert "const refreshVersion = useRef(0)" in totp_settings, "TOTP settings refreshes must reject out-of-order responses."
assert "const requestId = ++refreshVersion.current" in totp_settings
assert "if (requestId !== refreshVersion.current) return" in totp_settings
assert "if (requestId === refreshVersion.current) setLoading(false)" in totp_settings, "Only the newest TOTP status request may clear the loading state."
assert "refreshVersion.current += 1;" in totp_settings and "mountedRef.current = false;" in totp_settings, "Pending TOTP status reads and actions must be invalidated when the Settings component unmounts."
assert "const mountedRef = useRef(false)" in totp_settings, "TOTP actions must not update the Settings view after it unmounts."
assert "mountedRef.current = true" in totp_settings and "mountedRef.current = false" in totp_settings
assert "cleanupOwnedPendingEnrollment" not in totp_settings and "pendingEnrollmentId" not in totp_settings, (
    "Navigation must not automatically unenroll a pending factor: Supabase has no atomic conditional unenroll, "
    "so a second session could verify it between a status read and removal."
)
cleanup_effect = totp_settings.split("useEffect(() => {", 1)[1].split("}, [refresh]);", 1)[0]
assert "refreshVersion.current += 1;" in cleanup_effect
assert "Preserve pending factors on navigation" in cleanup_effect
assert "auth.mfa.unenroll" not in cleanup_effect, "Unmount must never remove an authenticator factor."
assert "if (!mountedRef.current) return;" in totp_settings, "An enrollment response arriving after navigation must not render a stale QR setup."
cancel_body = totp_settings.split("async function cancelPendingEnrollment", 1)[1].split("async function disableTotp", 1)[0]
pending_check = cancel_body.find('currentFactor.status !== "unverified"')
unenroll_call = cancel_body.find("auth.mfa.unenroll({ factorId })")
assert pending_check >= 0 and unenroll_call > pending_check, (
    "Pending-factor removal must be an explicit user action and must recheck that the factor is still unverified."
)
verify_body = totp_settings.split("async function verifyEnrollment", 1)[1].split("async function cancelPendingEnrollment", 1)[0]
assert "let factorVerified = false" in verify_body
assert "pendingEnrollmentId" not in verify_body, "Verified enrollment must not depend on an unmount cleanup marker."
assert "getAuthenticatorAssuranceLevel()" in verify_body, "Successful factor verification must perform a follow-up AAL check."
assert "const [aalConfirmationPending, setAalConfirmationPending] = useState(false)" in totp_settings
assert "async function retryAalConfirmation()" in totp_settings
aal_retry_body = totp_settings.split("async function retryAalConfirmation()", 1)[1].split("async function verifyEnrollment", 1)[0]
assert "getAuthenticatorAssuranceLevel()" in aal_retry_body, "AAL recovery must repeat the provider assurance-level check, not only refresh the factor inventory."
assert 'setAalConfirmationPending(false)' in aal_retry_body and 'setAalConfirmationPending(false)' in verify_body, "AAL recovery state must clear only after a confirmed AAL2/TOTP session."
assert "Retry AAL2 confirmation" in totp_settings, "AAL confirmation failures must expose a real retry control."
assert "Use Retry AAL2 confirmation after re-authenticating with your authenticator." in aal_retry_body, "A failed AAL retry must direct administrators to the actual AAL2 retry control."
assert "Use Retry AAL2 confirmation before continuing." in verify_body, "A successful factor verification followed by an AAL read failure must name the actual recovery control."
assert "authenticator remains enrolled" in aal_retry_body.lower(), "Failed AAL recovery must explain that the verified factor remains enrolled."
assert "The authenticator was verified, but the elevated session could not be confirmed" in verify_body, "A successful factor verification followed by an AAL read failure must not be reported as an invalid OTP."

# Explicit TOTP disable may finish its provider-side operation after navigation,
# but it must never update the unmounted Settings component.
disable_body = totp_settings.split("async function disableTotp", 1)[1].split("\n  return (", 1)[0]
assert "if (mountedRef.current) {" in disable_body, "TOTP disable success feedback must be guarded after asynchronous provider calls."
assert re.search(
    r'if \(mountedRef[.]current\) \{\s*'
    r'setCode\(""\);\s*'
    r'setDisableRequested\(false\);\s*'
    r'setFactors\(\[\]\);\s*'
    r'setNotice\("TOTP is off[.] Active refresh sessions were revoked\."\);\s*\}',
    disable_body,
), "All TOTP disable success-state updates must remain inside the mounted guard."
for state_update in (
    'setCode("");',
    "setDisableRequested(false);",
    "setFactors([]);",
    'setNotice("TOTP is off. Active refresh sessions were revoked.");',
):
    assert state_update in disable_body, f"Missing expected TOTP disable success update: {state_update}"
    assert disable_body.find("if (mountedRef.current) {") < disable_body.find(state_update), (
        f"TOTP disable success update must be inside a mounted guard: {state_update}"
    )
assert "if (mountedRef.current) {\n        await refresh();" in disable_body, (
    "TOTP disable failure must skip refresh after unmount."
)
assert re.search(
    r'if \(mountedRef[.]current\) \{\s*setCode\(""\);\s*setError\("TOTP could not be disabled[.]',
    disable_body,
), (
    "TOTP disable failure feedback must be guarded after refresh."
)
assert "if (mountedRef.current) setBusy(false);" in disable_body, (
    "TOTP disable finally must not update busy state after unmount."
)
assert 'role="switch"' in totp_settings and 'aria-checked={true}' in totp_settings and 'aria-checked={false}' in totp_settings
assert totp_settings.count('aria-label="Administrator TOTP"') == 2, "Both TOTP switch states must expose one stable, visible-label-matching accessible name."
assert 'auth.mfa.enroll({' in totp_settings and 'auth.mfa.challengeAndVerify' in totp_settings
assert 'auth.mfa.unenroll' in totp_settings and 'auth.signOut({ scope: "global" })' in totp_settings
assert "Previously issued access tokens may remain valid until they expire" in totp_settings, "Disabling MFA must disclose the access-token expiry window before confirmation."
assert "Privileged administrator actions will stay locked until TOTP is enabled again" in totp_settings, "The UI must explain the effect of disabling TOTP while server-side AAL2 remains enforced."
assert "Add backup authenticator" not in totp_settings, "Backup enrollment must have one canonical location in Security → Account protection."
assert "Backup authenticators can be managed in the backup-authenticator section below." in totp_settings, "The TOTP switch must direct administrators to the existing backup-factor manager."
assert "const actionInFlightRef = useRef(false)" in totp_settings
for handler in ("startEnrollment", "verifyEnrollment", "cancelPendingEnrollment", "disableTotp"):
    body = totp_settings.split(f"async function {handler}", 1)[1].split("\n  }", 1)[0]
    assert "actionInFlightRef.current" in body, f"{handler} must synchronously lock duplicate Auth mutations."
assert "if (busy || actionInFlightRef.current || loading || enabled || pending.length > 0) return;" in totp_settings, "The Settings enrollment flow must only enable TOTP when the account currently has no verified factor and no Auth mutation is in flight."
assert "admin-totp-security-note" not in totp_settings, "Technical implementation notes belong in repository documentation, not the Admin UI."
assert 'return { state: "ready" };' in gate, "An administrator with TOTP off must be able to reach Settings and explicitly enable it."

assert "[session?.user.id, session?.access_token, passwordRecovery]" in home, "Profile role must be rechecked when the auth token/session changes, and profile reads must be skipped while a password recovery session is active."
assert "<AdminMfaGate key={session.access_token}" in home, "A new auth session must restart the Admin MFA gate."
assert "AdminDeviceSecurity" not in admin and "Device security" not in admin, "The retired device-registry workspace must remain retired."
assert "<AdminSecurityWorkspace" in admin and "<AdminSecurityStatus />" in security_workspace and "<AdminPasskeys />" in security_workspace, "Personal account security belongs in the dedicated Security workspace."
assert "Administrator access requires Google Authenticator TOTP." not in admin
assert 'activeSection === "audit" && <AuditLogsPage profile={profile} />' in admin and 'aria-labelledby="admin-system-logs-title"' in (ROOT / "backend/web/src/pages/AuditLogsPage.tsx").read_text(), "System logs must use the dedicated searchable investigation page with its visible heading as the accessible name."
assert "previousFocus = useRef<HTMLElement | null>(null)" in admin, "The role-change dialog must remember its opener for keyboard focus restoration."
assert "previousFocus.current = document.activeElement instanceof HTMLElement" in admin
assert "if (trigger?.isConnected) trigger.focus()" in admin, "Closing the role-change dialog must restore focus to its trigger when it still exists."
assert "complete administrative audit history" not in admin.lower(), "Do not imply that role-change-only records cover every admin or operational event."
assert "page * pageSize >= userPage.total_count" in admin, "User management must recover when the current page becomes out of range after the account set shrinks."
assert "Math.ceil(userPage.total_count / pageSize) - 1" in admin, "Out-of-range user pagination must return to the last valid page instead of showing a false empty state."
assert "const [debouncedQuery, setDebouncedQuery] = useState(\"\")" in admin, "User search must keep a debounced query separate from the live input."
assert "window.setTimeout(() => {" in admin and "setDebouncedQuery(query.trim())" in admin and "}, 250)" in admin, "User directory search must debounce and normalize server queries."
assert "getAdminUsersPage(pageSize, page * pageSize, debouncedQuery, roleFilter)" in admin, "User directory RPC must use the debounced query."
# Dependency-health probes were intentionally removed from the coursework-scoped Admin overview.
assert "getAdminDependencyHealth" not in admin, "The Overview must not retain the removed dependency-health probe."
assert "!root?.contains(document.activeElement)" in admin and "(event.shiftKey ? last : first).focus()" in admin, "Role-change dialog must recover focus if keyboard navigation escapes its modal boundary."


# Audit history is a dedicated URL-addressable page, not a capped dashboard panel.
audit_page = (ROOT / "backend/web/src/pages/AuditLogsPage.tsx").read_text()
supabase_client = (ROOT / "backend/web/src/lib/supabase.ts").read_text()
assert 'import AuditLogsPage from "@/pages/AuditLogsPage"' in admin
assert 'const params = new URLSearchParams(search);' in admin and 'const route = params.get("adminPage") ?? "overview";' in admin
assert "resolveAdminSection(window.location.search)" in admin
assert 'window.history.pushState' in admin
assert 'activeSection === "audit" && <AuditLogsPage profile={profile} />' in admin
assert 'getAdminInvestigationEventsPage(' in audit_page and "const PAGE_SIZE = 25" in audit_page
assert "page * PAGE_SIZE >= result.total_count" in audit_page, "Audit pagination must recover when concurrent changes invalidate the current offset."
assert "Math.ceil(result.total_count / PAGE_SIZE) - 1" in audit_page, "Audit pagination must return to the last valid page after the record count shrinks."
assert "getAdminAuditLogsPage" in supabase_client
# Analytics must reject malformed/inconsistent aggregates before rendering them.
analytics_validator = supabase_client.split("export async function getAdminAnalyticsSummary", 1)[1].split("export async function getAdminInvestigationEventsPage", 1)[0]
for requirement in (
    "Number.isFinite(Date.parse(value))",
    'summary.reporting_timezone !== "Asia/Manila"',
    "validDuration(summary.average_assignment_minutes)",
    "validDuration(summary.median_assignment_minutes)",
    "summary.assigned_request_count > summary.total_requests",
    "dailyTotal !== summary.total_requests",
    "summary.pending + summary.active + summary.resolved + summary.cancelled > summary.total_requests",
):
    assert requirement in analytics_validator, f"Analytics response validation omits {requirement}"
assert r"/^\d{4}-\d{2}-\d{2}$/" in analytics_validator, "Analytics day validation must use a real YYYY-MM-DD digit pattern."
assert 'new Date(point.day + "T00:00:00Z")' in analytics_validator, "Analytics day keys must be validated as timezone-neutral dates."
assert 'function formatAnalyticsDay(value: string)' in admin and 'new Date(value + "T00:00:00Z")' in admin and 'timeZone: "UTC"' in admin, "Daily analytics labels must not shift based on the administrator's browser timezone."
assert "admin-audit-panel" not in admin
assert "api_admin_list_audit_logs_page" in supabase_client
assert '<h3 id={"audit-technical-title-" + event.event_id}>Technical context</h3>' in audit_page, "Internal identifiers must remain in the separate technical-context disclosure."
assert 'className="admin-activity-log__technical-filters"' in audit_page and "<summary><ChevronDown size={14} /> More filters" in audit_page, "Numeric actor/target filters must stay in the collapsed advanced filter group."
assert "Actor profile ID" in audit_page and "Target profile ID" in audit_page
assert 'if (value === "account_lifecycle_audit_logs") return "Administrative record";' in audit_page and "getAdminInvestigationEventsPage(" in audit_page, "Account lifecycle events must remain in the unified protected feed without exposing an unnecessary source label."
assert "api_admin_list_account_lifecycle_events" in supabase_client
assert "Account lifecycle history will appear after the reviewed database migration is applied." in supabase_client
assert "SENSITIVE_AUDIT_DETAIL_KEY" in audit_page, "Activity details must redact credentials and sensitive fields."

assert (ROOT / "docs/security/admin-session-revocation-and-auth-audit-boundaries.md").exists()

# The Security page reports live Supabase Auth state without exposing factor secrets.
# The sign-in gate verifies existing factors only. Enrollment and cancellation are owned by Settings.
assert "parseTotpEnrollment" not in gate
assert 'state: "enroll"' not in gate
assert "qrCode" not in gate and "secret" not in gate
assert "Do not silently enroll or delete factors during" in gate
assert 'return { state: "ready" };' in gate
security_status = (ROOT / "backend/web/src/components/AdminSecurityStatus.tsx").read_text()
passkeys = (ROOT / "backend/web/src/components/AdminPasskeys.tsx").read_text()
assert 'import AdminSecurityStatus from "@/components/AdminSecurityStatus"' in security_workspace
assert "<AdminSecurityStatus />" in security_workspace
assert "getAuthenticatorAssuranceLevel()" in security_status
assert "listFactors()" in security_status
assert "const refreshVersion = useRef(0)" in security_status, "MFA status refreshes must reject out-of-order responses."
assert "const requestId = ++refreshVersion.current" in security_status
assert "if (requestId !== refreshVersion.current) return" in security_status
assert "refreshVersion.current += 1" in security_status, "MFA status refreshes must be invalidated when the component effect is cleaned up."
assert "currentLevel" in security_status and "usedTotp" in security_status
assert 'typeof method === "string"' in security_status
assert 'typeof method === "string"' in (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text()
assert "factor.friendly_name" in security_status and "factor.status" in security_status
assert "factor.secret" not in security_status
assert "auth.experimental.recoveryCodes" not in security_status, "Do not assume experimental recovery codes are enabled for project users."
assert "auth.mfa.enroll(" in security_status and "auth.mfa.challengeAndVerify(" in security_status
backup_enrollment = security_status.split("async function addBackupAuthenticator()", 1)[1].split("async function verifyBackupAuthenticator", 1)[0]
assert "getAuthenticatorAssuranceLevel()" in backup_enrollment, "Backup enrollment must recheck the live session rather than trust a stale rendered MFA snapshot."
assert 'aal.currentLevel !== "aal2" || !usedTotp' in backup_enrollment, "Backup enrollment must require fresh TOTP-verified AAL2 immediately before creating a factor."
assert "enrollment.secret" in security_status and "enrollment.qrCode" in security_status
assert "auth.mfa.unenroll({ factorId: currentFactor.id })" in security_status, "Backup cancellation must remove only the freshly re-read factor."
cancel_backup_body = security_status.split("async function cancelBackupEnrollment()", 1)[1].split("\n  return (", 1)[0]
assert "auth.mfa.listFactors()" in cancel_backup_body and 'currentFactor.status !== "unverified"' in cancel_backup_body, "Backup cancellation must re-read provider status and refuse to remove a factor verified in another session."
assert cancel_backup_body.find('currentFactor.status !== "unverified"') < cancel_backup_body.find("auth.mfa.unenroll({ factorId: currentFactor.id })"), "A fresh unverified-status check must precede backup-factor cancellation."
assert "if (!mountedRef.current) return;" in cancel_backup_body, "Backup cancellation must stop before provider mutation if the Settings view has unmounted."
assert "auth.mfa.unenroll(" not in gate, "The sign-in gate must not add or remove authenticator factors."
assert "cancelEnrollment" not in gate, "Pending-factor cleanup belongs to the account Settings control."
assert "auth.mfa.unenroll(" not in gate.split("async function prepareAdminMfa()", 1)[1].split("export default function AdminMfaGate", 1)[0], "Sign-in preparation must not delete pending factors from other devices."
assert "snapshot.factors.length >= 10" in security_status
assert "Backup authenticator" in security_status and "separate device" in security_status
assert "{verifiedFactors.length < 2 && (" in security_status, "The Security page must prominently warn when fewer than two verified factors are enrolled."
assert "Add a backup authenticator to prevent lockout" in security_status
assert '"Primary factor locked" : "Remove"' in security_status, "The sole verified factor must be visibly locked rather than presenting a contradictory Remove action."
assert "Keep at least one verified authenticator registered for administrator access." in security_status, "Factor removal must preserve at least one verified authenticator."
assert "This page cannot remove verified factors" not in security_status
assert "availableFactors" in (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text()
assert "Authenticator device" in (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text()
# Global session revocation is limited to the current Admin account and requires
# a fresh TOTP/AAL2 check immediately before the provider call.
assert 'auth.signOut({ scope: "global" })' in security_status
global_sign_out = security_status.split("async function signOutAllDevices()", 1)[1].split("async function cancelBackupEnrollment()", 1)[0]
assert "getAuthenticatorAssuranceLevel()" in global_sign_out
assert 'data.currentLevel !== "aal2" || !usedTotp' in global_sign_out
assert "setConfirmGlobalSignOut(true)" in security_status
assert "already-issued access tokens may remain valid until they expire." in security_status.lower()
assert "Sign out this admin account everywhere" in security_status
assert "does not sign out other users’ accounts" in security_status
assert "Confirm sign out this account everywhere" in security_status
assert "account suspension/reactivation is not currently available from the admin ui" in passkeys.lower(), "Passkey guidance must not imply unavailable account-suspension controls are live."
assert "currently enabled protected Admin operations" in passkeys
assert "not a replacement for Google Authenticator TOTP" in passkeys
assert "complete a real browser or hardware-key test before relying on it" in passkeys
assert "protected role changes and device-registry revocation may be unavailable" in passkeys
assert "admin-security-status__danger-action" in security_status
assert "parseTotpFactorInventory(factorsResult.data?.all)" in security_status
assert 'if (candidate.factor_type !== "totp") continue;' in security_status
assert 'if (candidate.factor_type !== "totp") continue;' in (ROOT / "backend/web/src/components/AdminMfaGate.tsx").read_text()
assert "p_actor_user_id: actorUserId" not in analytics_validator

for marker in (
    "private.tacresq_require_admin_mfa",
    "revoke all on function public.api_admin_list_users()",
    "auth.jwt() ->> 'aal'",
    "jsonb_array_elements",
    "method ->> 'method'",
    "method #>> '{}'",
    "when 'string' then",
    "api_admin_list_users_page_internal",
    "api_admin_set_user_role_internal",
    "api_admin_list_audit_logs_internal",
    "api_admin_analytics_summary_internal",
    "admin_audit_logs_require_aal2",
    "as restrictive",
):
    assert marker in migration, f"Missing database MFA enforcement marker: {marker}"

# The shared gate must validate both the verified JWT assurance claims
# and the current database role, not merely the browser's displayed role.
helper_match = re.search(
    r"create or replace function private[.]tacresq_require_admin_mfa[(][)].*?as [$]function[$](.*?)[$]function[$];",
    migration,
    flags=re.DOTALL,
)
assert helper_match, "Missing private Admin MFA helper body"
helper_body = helper_match.group(1)
for requirement in (
    "auth.uid() is null",
    "auth.jwt() ->> 'aal'",
    "method ->> 'method'",
    "method #>> '{}'",
    "when 'string' then",
    "p.role = 'admin'",
):
    assert requirement in helper_body, f"Admin MFA helper omits required check: {requirement}"

# Verify each public wrapper checks MFA before delegating to its private
# implementation; merely mentioning both names elsewhere is insufficient.
wrapper_targets = {
    "api_admin_list_users_page": "api_admin_list_users_page_internal",
    "api_admin_set_user_role": "api_admin_set_user_role_internal",
    "api_admin_list_audit_logs": "api_admin_list_audit_logs_internal",
    "api_admin_analytics_summary": "api_admin_analytics_summary_internal",
}
for public_name, internal_name in wrapper_targets.items():
    match = re.search(
        rf"create or replace function public\.{public_name}\b.*?as \$function\$(.*?)\$function\$;",
        migration,
        flags=re.DOTALL,
    )
    assert match, f"Missing public MFA wrapper body: {public_name}"
    body = match.group(1)
    mfa_check = body.find("perform private.tacresq_require_admin_mfa()")
    delegation = body.find(f"return public.{internal_name}(")
    assert mfa_check >= 0 and delegation > mfa_check, (
        f"{public_name} must enforce TOTP before calling {internal_name}"
    )

    internal_signature = {
        "api_admin_list_users_page": "api_admin_list_users_page_internal(integer, integer, text, text)",
        "api_admin_set_user_role": "api_admin_set_user_role_internal(bigint, text, text)",
        "api_admin_list_audit_logs": "api_admin_list_audit_logs_internal(integer)",
        "api_admin_analytics_summary": "api_admin_analytics_summary_internal(timestamptz, timestamptz)",
    }[public_name]
    assert re.search(
        rf"revoke all on function public\.{re.escape(internal_signature)}\s+from public, anon, authenticated",
        migration,
    ), f"Private implementation remains executable by a client role: {internal_name}"
    assert re.search(
        rf"grant execute on function public\.{public_name}\([^;]+?\)\s+to authenticated",
        migration,
    ), f"Authenticated role lacks the protected wrapper grant: {public_name}"

# The dedicated audit-history endpoint independently enforces the shared TOTP gate
# and bounds/searches/filtering before returning a server-paginated result.
audit_wrapper = re.search(
    r"create or replace function public[.]api_admin_list_audit_logs_page[(].*?as [$]function[$](.*?)[$]function[$];",
    audit_page_migration,
    flags=re.DOTALL,
)
assert audit_wrapper, "Missing dedicated paginated audit RPC"
assert "create index if not exists admin_audit_logs_actor_created_idx" in audit_page_migration
for requirement in (
    "perform private.tacresq_require_admin_mfa()",
    "limit p_limit offset p_offset",
    "strpos(lower(coalesce(a.reason, '')), v_query)",
    "a.actor_user_id::text",
    "a.target_user_id::text",
    "p_from",
    "p_to",
    "p_actor_user_id",
    "p_target_user_id",
    "jsonb_build_object",
    "total_count",
):
    assert requirement in audit_wrapper.group(1), f"Paginated audit RPC omits {requirement}"
assert "p_limit > 100" in audit_wrapper.group(1)
assert "p_offset > 1000000" in audit_wrapper.group(1)
assert "revoke all on function public.api_admin_list_audit_logs_page" in audit_page_migration
assert "grant execute on function public.api_admin_list_audit_logs_page" in audit_page_migration

# Direct table reads must require both the AAL2 claim and a TOTP AMR entry.
policy_match = re.search(
    r"create policy admin_audit_logs_require_aal2(.*?);",
    migration,
    flags=re.DOTALL,
)
assert policy_match, "Missing restrictive audit-log MFA policy"
policy = policy_match.group(1)
assert "as restrictive" in policy and "for select" in policy
assert "->> 'aal') = 'aal2'" in policy
assert "method ->> 'method'" in policy and "method #>> '{}'" in policy

assert "grant execute on function public.api_admin_list_users()" not in migration, (
    "The legacy unbounded Admin user-list RPC must remain revoked."
)
# Sign-in must not silently unenroll pending TOTP factors created on another device.
prepare_start = gate.find("async function prepareAdminMfa()")
prepare_end = gate.find("export default function AdminMfaGate", prepare_start)
assert prepare_start >= 0 and prepare_end > prepare_start, "Missing Admin MFA preparation flow"
prepare_body = gate[prepare_start:prepare_end]
assert "auth.mfa.unenroll(" not in prepare_body, (
    "Admin sign-in must not delete pending factors from another active enrollment."
)

assert "service_role" not in gate.lower(), "The browser must not use a service-role key."
# Role changes must serialize concurrent updates and preserve the audit trail.
role_migration = (
    ROOT / "supabase/migrations/20261112215653_admin_role_audit_foundation.sql"
).read_text().lower()
role_match = re.search(
    r"create or replace function public[.]api_admin_set_user_role[(].*?"
    r"as [$]function[$](.*?)[$]function[$];",
    role_migration,
    flags=re.DOTALL,
)
assert role_match, "Missing Admin role-change RPC implementation"
role_body = role_match.group(1)
row_lock = role_body.find("for update")
role_read = role_body.find("old_role := target_row.role")
assert row_lock >= 0 and role_read > row_lock, (
    "Target profile must be locked before its current role is evaluated"
)
assert "p_role not in ('requester', 'responder', 'driver', 'dispatcher')" in role_body
assert "target_row.role = 'admin'" in role_body
active_incident_guard = role_body.find(
    "status in ('assigned', 'en_route', 'on_scene', 'transporting')"
)
profile_update = role_body.find("update public.profiles")
audit_insert = role_body.find("insert into public.admin_audit_logs")
assert active_incident_guard >= 0 and profile_update > active_incident_guard, (
    "Active-incident eligibility must be checked before changing the profile"
)
assert "public.incident_assignments" in role_body, (
    "Role changes must account for team assignments as well as incidents.assigned_to"
)
assert audit_insert > profile_update, (
    "The role update and its audit event must remain in the same RPC transaction"
)
assert "trim(p_reason)" in role_body and "user_role_changed" in role_body

# Personal account protection has one dedicated Security route; the separate device registry UI remains retired.
assert "AdminSecurityWorkspace" in admin
assert "AdminDeviceSecurity" not in admin
assert '<h2 id="admin-security-status-title"><ShieldCheck size={19} /> Current MFA status</h2>' in security_status, "The live MFA status component must retain its current-status heading."
assert "Recent authentication and device-security events" not in admin
assert "Admin access review" not in admin
assert "api_admin_list_investigation_events" in (ROOT / "supabase/migrations/20261122120710_admin_investigation_events.sql").read_text().lower()

# The unified investigation feed is a separate callable Admin endpoint. Keep its
# trusted MFA check inside the database function and before any source-history reads.
investigation_migration = (
    ROOT / "supabase/migrations/20261122120710_admin_investigation_events.sql"
).read_text().lower()
investigation_wrapper = re.search(
    r"create or replace function public[.]api_admin_list_investigation_events[(].*?as [$]function[$](.*?)[$]function[$];",
    investigation_migration,
    flags=re.DOTALL,
)
assert investigation_wrapper, "Missing unified Admin investigation RPC"
investigation_body = investigation_wrapper.group(1)
investigation_mfa = investigation_body.find("perform private.tacresq_require_admin_mfa()")
first_history_read = investigation_body.find("from public.admin_audit_logs")
assert investigation_mfa >= 0 and first_history_read > investigation_mfa, (
    "Investigation RPC must enforce the shared Admin MFA gate before reading audit history"
)
source_cte = investigation_body.find("with source_events as (")
assert source_cte > investigation_mfa, "Investigation source CTE must follow Admin MFA enforcement"
for validation in (
    "if p_limit is null or p_limit < 1 or p_limit > 100",
    "if length(v_query) > 120",
    "if p_category is null or p_category not in (",
    "if p_source is null or p_source not in (",
    "if p_from is not null and p_to is not null and p_from >= p_to",
    "if (p_actor_user_id is not null and p_actor_user_id < 1)",
):
    position = investigation_body.find(validation)
    assert investigation_mfa < position < source_cte, (
        f"Investigation input validation must run after MFA and before source reads: {validation}"
    )

# Keep the investigation feed bounded and allowlisted before it touches source data.
for requirement in (
    "p_limit < 1 or p_limit > 100",
    "p_offset < 0 or p_offset > 1000000",
    "length(v_query) > 120",
    "'supabase_auth_audit_logs'",
    "'incident_status_logs'",
    "'incident_claimability_logs'",
    "'incident_request_edit_logs'",
    "'incident_assignment_events'",
    "p_category not in (",
    "p_source not in (",
):
    assert requirement in investigation_body, (
        f"Investigation RPC is missing its bounded/allowlisted contract: {requirement}"
    )
auth_projection = investigation_body.split("from auth.audit_log_entries as a", 1)[0].rsplit(
    "'auth:'", 1
)[1]
assert "'provider_action'" in auth_projection
auth_details = auth_projection.split("jsonb_build_object(", 1)[1].split(
    ") AS details", 1
)[0]
assert "'provider_action'" in auth_details
assert "a.payload ->> 'action'" in auth_details, (
    "Auth investigation details must retain only the normalized provider action"
)
assert re.search(r"\\ba[.]payload\\b(?!\\s*->>)", auth_details) is None, (
    "Auth investigation details must not expose the raw provider audit payload object"
)
assert "ip_address" not in auth_projection.lower(), (
    "Auth investigation projection must not expose IP address fields"
)

# Preserve half-open date ranges and stable ordering so adjacent pages do not
# duplicate boundary events or reshuffle records with equal timestamps.
for requirement in (
    "p_from is null or e.occurred_at >= p_from",
    "p_to is null or e.occurred_at < p_to",
    "order by occurred_at desc, event_id desc",
    "order by page_row.occurred_at desc, page_row.event_id desc",
    "'total_count', (select count(*) from filtered)",
):
    assert requirement in investigation_body, (
        f"Investigation feed pagination is missing its date/order contract: {requirement}"
    )
for searchable_field in (
    "e.event_id",
    "e.source",
    "e.category",
    "e.event_type",
    "e.actor_label",
    "e.target_label",
    "e.summary",
    "e.actor_user_id::text",
    "e.target_user_id::text",
    "e.incident_id::text",
    "e.details::text",
):
    assert searchable_field in investigation_body, (
        f"Investigation search no longer covers {searchable_field}"
    )

assert "revoke all on function public.api_admin_list_investigation_events(" in investigation_migration
assert "from public, anon, authenticated" in investigation_migration.split(
    "revoke all on function public.api_admin_list_investigation_events(", 1
)[1].split(";", 1)[0], "Investigation RPC must revoke PUBLIC and anon execution"
assert "grant execute on function public.api_admin_list_investigation_events(" in investigation_migration
assert "to authenticated" in investigation_migration.split(
    "grant execute on function public.api_admin_list_investigation_events(", 1
)[1].split(";", 1)[0], "Investigation RPC must remain authenticated-callable through its MFA-checked body"

webauthn_step_up = (ROOT / "supabase/migrations/20261129140000_admin_webauthn_step_up.sql").read_text().lower()
for marker in (
    "private.tacresq_require_recent_admin_webauthn_step_up",
    "perform private.tacresq_require_admin_mfa()",
    "auth.jwt() -> 'amr'",
    "amr.value ->> 'method' = 'mfa/webauthn'",
    "v_now - interval '5 minutes'",
    "v_now + interval '30 seconds'",
    "public.api_admin_set_user_role(",
    "public.api_admin_set_account_status(",
    "public.api_admin_revoke_device_binding(",
    "api_admin_set_account_status_webauthn_internal",
    "api_admin_revoke_device_binding_webauthn_internal",
    "to authenticated",
):
    assert marker in webauthn_step_up, f"Missing WebAuthn step-up migration contract: {marker}"
assert "mfa/webauthn" in webauthn_step_up and "totp" not in webauthn_step_up.split("create or replace function private.tacresq_require_recent_admin_webauthn_step_up", 1)[1].split("$function$;", 1)[0], "WebAuthn helper must delegate TOTP/AAL2 enforcement to the shared Admin MFA guard"
assert "experimental: { passkey: true }" not in (ROOT / "backend/web/src/lib/supabase.ts").read_text(), "MFA WebAuthn must not depend on passwordless passkey opt-in"

assert '<p>Scan the QR code with Google Authenticator, then verify a current six-digit code to turn TOTP on.</p>' in totp_settings
assert '<p>"Scan the QR code' not in totp_settings, "TOTP enrollment instructions must not display stray quotation marks."
print("Admin TOTP + WebAuthn step-up, investigation-feed MFA ordering, role-change atomicity, wrapper grants, and audit RLS contracts passed.")

assert 'const codeInputRef = useRef<HTMLInputElement>(null)' in totp_settings
assert '<input ref={codeInputRef} id="admin-totp-enroll-code"' in totp_settings
assert '<input ref={codeInputRef} id="admin-totp-disable-code"' in totp_settings
assert 'setCode("");\n        setError("That code could not be verified.' in totp_settings
assert 'setCode("");\n          setError("TOTP could not be disabled.' in totp_settings
assert totp_settings.count('codeInputRef.current?.focus()') == 2, "Failed TOTP verification must clear the one-time code and restore focus to its input."

security_status = (ROOT / "backend/web/src/components/AdminSecurityStatus.tsx").read_text(encoding="utf-8")
assert 'const backupCodeInputRef = useRef<HTMLInputElement>(null)' in security_status
assert 'const removalCodeInputRef = useRef<HTMLInputElement>(null)' in security_status
assert '<input ref={backupCodeInputRef} id="admin-backup-code"' in security_status
assert '<input ref={removalCodeInputRef}' in security_status
assert "pendingEnrollmentId" not in security_status, "Navigation must not automatically unenroll a pending factor that another session may have verified."
assert "useEffect(() => () => {" not in security_status, "Unmount must preserve pending factors; cancellation must remain an explicit account-owner action."
assert re.search(r'setVerificationCode\(""\);\s*setActionError\(safeAuthErrorMessage\(cause, "The authenticator code could not be verified[.]', security_status), "Failed backup-code verification must clear the code and report a safe error."
assert re.search(r'setRemovalCode\(""\);\s*setActionError\(safeAuthErrorMessage\(cause, "The authenticator factor could not be removed[.]', security_status), "Failed factor removal must clear the code and report a safe error."
assert 'backupCodeInputRef.current?.focus()' in security_status and 'removalCodeInputRef.current?.focus()' in security_status
backup_verify_body = security_status.split("async function verifyBackupAuthenticator", 1)[1].split("async function signOutAllDevices", 1)[0]
assert "let factorVerified = false" in backup_verify_body and "factorVerified = true" in backup_verify_body
assert "if (factorVerified)" in backup_verify_body and "await refresh()" in backup_verify_body
assert "backup authenticator was verified, but this session could not be confirmed at TOTP-verified AAL2" in backup_verify_body

assert 'const totpCodeInputRef = useRef<HTMLInputElement>(null)' in passkeys
assert '<input ref={totpCodeInputRef} id={`admin-webauthn-totp-${item.id}`}' in passkeys
assert 'aria-describedby={`admin-webauthn-totp-help-${item.id}`}' in passkeys
assert 'window.requestAnimationFrame(() => totpCodeInputRef.current?.focus())' in passkeys
assert 'let keepRemovalPrompt = true' in passkeys
assert 'keepRemovalPrompt = false;\n        setPendingRemovalId(null);' in passkeys
assert '.admin-passkeys__item-content > strong' in (ROOT / "backend/web/src/components/AdminPasskeys.css").read_text(encoding="utf-8")

assert 'code === "mfa_web_authn_enroll_not_enabled"' in passkeys, "Use Supabase's documented WebAuthn enrollment-disabled error code."
assert 'code === "mfa_web_authn_verify_not_enabled"' in passkeys, "Use Supabase's documented WebAuthn verification-disabled error code."
