from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SECURITY = (ROOT / "backend/web/src/components/AdminSecurityStatus.tsx").read_text(encoding="utf-8")
ADMIN = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text(encoding="utf-8")
CSS = (ROOT / "backend/web/src/pages/AdminConsole.css").read_text(encoding="utf-8")

# MFA management must use the defined method parser and require AAL2.
assert 'activeSection === "security" ? "Review your current administrator session' in ADMIN
assert 'activeSection === "analytics" ? "Review request volume' in ADMIN
assert ".admin-security-status__factor-list li > span:last-child strong" in CSS
assert "@media (max-width:560px)" in CSS

assert "function hasTotpMethod(" in SECURITY
assert 'aal.currentLevel === "aal2" && hasTotpMethod(aal)' in SECURITY
assert 'data.currentLevel === "aal2" && hasTotpMethod(data)' in SECURITY
assert "hasTotpAal2" not in SECURITY

# The manual authenticator secret is hidden by default and explicitly revealed.
assert 'type={showEnrollmentSecret ? "text" : "password"}' in SECURITY
assert 'aria-label={showEnrollmentSecret ? "Hide manual setup key" : "Show manual setup key"}' in SECURITY
assert "Treat it like a password and do not share it." in SECURITY
assert ".admin-security-status__secret-field" in CSS

# The chart has a tabular alternative for precise values and assistive technology.
assert 'className="admin-analytics-data"' in ADMIN
assert "Daily request counts for the selected reporting period" in ADMIN
assert 'scope="row"' in ADMIN
assert ".admin-analytics-data__table-wrap" in CSS

print("Admin MFA and analytics UI source contract passed.")

assert "const [lastCheckedAt, setLastCheckedAt]" in SECURITY
assert "setLastCheckedAt(new Date().toISOString())" in SECURITY
assert "setSnapshot(null);" in SECURITY
assert "setLastCheckedAt(null);" in SECURITY
assert "Do not present the previous session/factor inventory as current" in SECURITY
assert "Last checked " in SECURITY and "Asia/Manila" in SECURITY
assert ".admin-security-status__checked" in CSS


# A security refresh clears stale action feedback and confirmation prompts
# before the new Supabase Auth snapshot is requested.
security_refresh = SECURITY.split("const refresh = useCallback(async () => {", 1)[1].split("}, []);", 1)[0]
assert security_refresh.index("setActionError(null);") < security_refresh.index("setSnapshot(null);")
assert security_refresh.index("setNotice(null);") < security_refresh.index("setSnapshot(null);")
assert security_refresh.index("setConfirmRemoveFactorId(null);") < security_refresh.index("setSnapshot(null);")
assert security_refresh.index("setConfirmGlobalSignOut(false);") < security_refresh.index("setSnapshot(null);")


# Analytics data and export feedback are invalidated synchronously when a
# period change or manual refresh is requested.
assert "function reloadAnalyticsReport(days: 7 | 30 | 90 = analyticsDays)" in ADMIN
analytics_reload = ADMIN.split("function reloadAnalyticsReport(", 1)[1].split("\n  }", 1)[0]
assert analytics_reload.index("setAnalytics(null);") < analytics_reload.index("setAnalyticsRefreshVersion(")
assert analytics_reload.index("setAnalyticsLoadedAt(null);") < analytics_reload.index("setAnalyticsRefreshVersion(")
assert analytics_reload.index("setAnalyticsExportNotice(null);") < analytics_reload.index("setAnalyticsRefreshVersion(")
assert 'onChange={(event) => reloadAnalyticsReport(Number(event.target.value) as 7 | 30 | 90)}' in ADMIN
assert 'onClick={() => reloadAnalyticsReport()}' in ADMIN


# Successful authenticator lifecycle actions refresh the factor snapshot before
# publishing their success notice, because refresh intentionally clears notices.
verify_action = SECURITY.split("async function verifyBackupAuthenticator", 1)[1].split("\n  async function signOutAllDevices", 1)[0]
assert verify_action.index("await refresh();") < verify_action.index('setNotice("Backup authenticator verified and added.");')
remove_action = SECURITY.split("async function removeAuthenticatorFactor", 1)[1].split("\n  async function cancelBackupEnrollment", 1)[0]
assert remove_action.index("await refresh();") < remove_action.index('setNotice(factor.name + " was removed.");')
cancel_action = SECURITY.split("async function cancelBackupEnrollment", 1)[1].split("\n  return (", 1)[0]
assert cancel_action.index("await refresh();") < cancel_action.index('setNotice("Unverified backup enrollment cancelled.");')


# Unsaved browser-local preferences are protected from accidental navigation
# and page unload. Explicitly saving clears the dirty state.
assert "function confirmDiscardPreferenceChanges()" in ADMIN
assert "if (!preferencesDirty) return true;" in ADMIN
assert "window.confirm(" in ADMIN
assert "window.addEventListener(\"beforeunload\", warnBeforeUnload);" in ADMIN
assert "window.removeEventListener(\"beforeunload\", warnBeforeUnload)" in ADMIN
assert "if (section !== activeSection && !confirmDiscardPreferenceChanges()) return;" in ADMIN
assert 'if ((activeSection !== "settings" || page !== settingsPage) && !confirmDiscardPreferenceChanges()) return;' in ADMIN
settings_navigation = ADMIN.split("function navigateToSettingsPage", 1)[1].split("function navigateToContinuityPage", 1)[0]
assert 'setActiveSection("settings");' in settings_navigation
assert 'setSettingsPage(page);' in settings_navigation
assert "setSavedPreferences(preferences);" in ADMIN


# Confirming discard restores the last saved preference values immediately.
discard_helper = ADMIN.split("function confirmDiscardPreferenceChanges()", 1)[1].split("\n  useEffect", 1)[0]
assert "const discard = window.confirm(" in discard_helper
assert "if (!discard) return false;" in discard_helper
assert discard_helper.index("setPreferences(savedPreferences);") < discard_helper.rindex("return true;")
assert "setPreferencesError(null);" in discard_helper


# Browser Back/Forward also protects unsaved settings and restores the current URL
# when the operator declines to discard.
popstate_guard = ADMIN.split("const syncSectionFromLocation = () => {", 1)[1].split("\n    };", 1)[0]
assert "if (preferencesDirty && !confirmDiscardPreferenceChanges())" in popstate_guard
assert "window.history.pushState({}, \"\", currentUrl.toString());" in popstate_guard
assert "setActiveSection(resolveAdminSection(window.location.search));" in popstate_guard
assert "}, [activeSection, settingsPage, continuityPage, preferencesDirty, confirmDiscardPreferenceChanges]);" in ADMIN

# Dynamic confirmations for destructive security actions are announced to
# assistive technology when their controls appear.
assert 'aria-label={`Confirm removal of ${factor.name}`} aria-live="polite" aria-atomic="true"' in SECURITY
assert 'aria-label="Confirm global sign-out" aria-live="polite" aria-atomic="true"' in SECURITY

# The current branch exposes a narrow Admin lifecycle workflow, while
# explicitly separating branch implementation from hosted deployment and
# incomplete same-JWT enforcement across every application surface.
assert "User management page implements reason-required suspend/reactivate actions for ordinary non-Admin accounts." in SECURITY
assert "connected Supabase migration ledger includes 20261125020926" in SECURITY
assert "grants EXECUTE to authenticated while denying anon and PUBLIC" in SECURITY
assert "SECURITY DEFINER with search_path pinned to pg_catalog" in SECURITY
assert "active Admin + AAL2/TOTP" in SECURITY
assert "expected-status compare-and-set" in SECURITY
assert "atomic lifecycle audit" in SECURITY
assert "not complete suspension enforcement across every direct RPC, Storage bucket, Edge Function, or legacy Laravel/Sanctum path" in SECURITY
assert "Already-issued access JWTs are not globally revoked by this action" in SECURITY
assert "device-verifier and Play Integrity outcomes" in SECURITY
assert "Hosted deployment, physical-device execution, and complete event coverage across every client path remain unverified." in SECURITY
assert "no trusted server-side writer currently creates these events" not in SECURITY
assert "EXECUTE remains revoked from client roles" not in SECURITY
assert "No suspend/reactivate action is exposed here." not in SECURITY


# WebAuthn factor inventory reads are not abortable; a generation guard keeps
# stale refreshes and post-unmount responses from replacing current security state.
PASSKEYS = (ROOT / "backend/web/src/components/AdminPasskeys.tsx").read_text(encoding="utf-8")
assert 'useRef' in PASSKEYS.splitlines()[0]
assert 'const loadRequestRef = useRef(0);' in PASSKEYS
passkey_load = PASSKEYS.split("const load = useCallback(async () => {", 1)[1].split("}, []);", 1)[0]
assert 'const requestId = ++loadRequestRef.current;' in passkey_load
assert 'if (requestId !== loadRequestRef.current) return;' in passkey_load
assert 'if (requestId === loadRequestRef.current) setLoading(false);' in passkey_load
passkey_effect = PASSKEYS.split("void load();", 1)[1].split("}, [load]);", 1)[0]
assert 'loadRequestRef.current += 1;' in passkey_effect


# Supabase Auth provider exceptions can contain raw internal details. Only
# explicitly authored guard messages and a small code allowlist may reach the
# Admin Security UI; all other provider errors use action-specific safe copy.
assert "function safeAuthErrorMessage(error: unknown, fallback: string)" in SECURITY
assert "const knownMessages = new Set([" in SECURITY
assert 'if (error instanceof Error && knownMessages.has(error.message)) return error.message;' in SECURITY
assert 'if (code === "insufficient_aal") return "Verify your authenticator again before continuing."' in SECURITY
assert "return fallback;" in SECURITY
for token in (
    'setError(safeAuthErrorMessage(cause, "Could not retrieve the current MFA status.',
    'setActionError(safeAuthErrorMessage(cause, "A backup authenticator could not be started.',
    'setActionError(safeAuthErrorMessage(cause, "The authenticator code could not be verified.',
    'setActionError(safeAuthErrorMessage(cause, "All-device sign-out could not be completed.',
    'setActionError(safeAuthErrorMessage(cause, "The authenticator factor could not be removed.',
    'setActionError(safeAuthErrorMessage(cause, "The pending enrollment could not be cancelled.',
):
    assert token in SECURITY, f"missing safe Admin Auth error mapping: {token}"
assert "setError(cause instanceof Error ? cause.message" not in SECURITY
assert "setActionError(cause instanceof Error ? cause.message" not in SECURITY


# A failed WebAuthn factor refresh must not leave a stale credential list or
# stale removal confirmation actionable. Clear the prior snapshot before the
# provider read and keep it empty on the current request's failure.
passkey_load = PASSKEYS.split("const load = useCallback(async () => {", 1)[1].split("}, []);", 1)[0]
assert passkey_load.index("setItems([]);") < passkey_load.index("await getSupabase().auth.mfa.listFactors()")
assert passkey_load.index("setPendingRemovalId(null);") < passkey_load.index("await getSupabase().auth.mfa.listFactors()")
passkey_load_catch = passkey_load.split("} catch {", 1)[1]
assert "setItems([]);" in passkey_load_catch
assert "setPendingRemovalId(null);" in passkey_load_catch
assert 'setTotpCode("");' in passkey_load_catch


# WebAuthn registration, step-up and factor removal are security mutations.
# A synchronous ref serializes these actions before React can commit busy state,
# preventing rapid double activation from starting concurrent ceremonies.
assert "const actionInFlightRef = useRef(false);" in PASSKEYS
for action, next_action in (
    ("async function register()", "async function verifyForStepUp"),
    ("async function verifyForStepUp", "function requestRemove"),
    ("async function confirmRemove", "return ("),
):
    block = PASSKEYS.split(action, 1)[1].split(next_action, 1)[0]
    assert "actionInFlightRef.current" in block
    assert "actionInFlightRef.current = true;" in block
    assert "actionInFlightRef.current = false;" in block
assert "if (registering || busyId || actionInFlightRef.current) return;" in PASSKEYS

# Security terminology must not imply that the device event feed is a unified
# alert engine or that a trace_id is a verified distributed trace by itself.
DEVICE_SECURITY = (ROOT / "backend/web/src/components/AdminDeviceSecurity.tsx").read_text(encoding="utf-8")
assert "source-specific device-security event feed, not a unified alert engine" in DEVICE_SECURITY
assert "Recorded trace reference" in DEVICE_SECURITY
assert "Search trace reference" in DEVICE_SECURITY
assert "Search device reference" in DEVICE_SECURITY
assert "Search Auth session" in DEVICE_SECURITY
assert "It cannot be linked to another source by timestamp or account name alone." in DEVICE_SECURITY
assert "Cross-source alerts are not currently generated." in ADMIN

# The Analytics loading state describes the protected reporting source, not a
# claim that aggregate values have been independently verified.
assert "Loading protected incident aggregates…" in ADMIN
assert "Loading verified incident aggregates…" not in ADMIN
