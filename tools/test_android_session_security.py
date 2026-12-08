#!/usr/bin/env python3
"""Static guardrails for encrypted Android session persistence.

These checks complement, but do not replace, Android Keystore instrumentation tests.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


store = (ROOT / "app/src/main/java/com/tacresq/app/data/local/SessionStore.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
session_gate = repository.split("val sessionState", 1)[1].split("Temporary first-factor credentials", 1)[0]
start_session = repository.split("private suspend fun startSession(response: AuthResponse)", 1)[1].split("private suspend fun endSession()", 1)[0]
elevated_session = repository.split("private suspend fun saveElevatedSession", 1)[1].split("suspend fun register", 1)[0]
logout_flow = repository.split("suspend fun logout()", 1)[1].split("private suspend fun startSession", 1)[0]
legacy_cleanup = store.split(".onEach { prefs ->", 1)[1].split(".map { prefs ->", 1)[0]
retry_policy_test = (ROOT / "app/src/test/java/com/tacresq/app/data/local/SessionStoreRetryPolicyTest.kt").read_text()
totp_ui = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/TotpSettingsSection.kt").read_text()
totp_selection_test = (ROOT / "app/src/test/java/com/tacresq/app/ui/profile/TotpSettingsSectionTest.kt").read_text()

checks = {
    "session encryption uses Android Keystore": 'const val ANDROID_KEYSTORE = "AndroidKeyStore"' in store and 'KeyStore.getInstance(ANDROID_KEYSTORE)' in store,
    "session encryption uses AES-GCM": '"AES/GCM/NoPadding"' in store and "GCMParameterSpec" in store,
    "encryption generates a fresh IV": "cipher.iv + cipherText" in store and "setRandomizedEncryptionRequired(true)" in store,
    "persisted session is stored as one encrypted value": 'stringPreferencesKey("encrypted_session_v1")' in store and 'prefs[encryptedSessionKey] = encrypted' in store,
    "legacy plaintext session keys are removed on save": 'prefs.remove(stringPreferencesKey("token"))' in store and 'prefs.remove(stringPreferencesKey("user_json"))' in store,
    "legacy plaintext session keys are removed on first session-store read": 'dataStore.edit { current ->' in legacy_cleanup and 'current.remove(stringPreferencesKey("token"))' in legacy_cleanup and 'current.remove(stringPreferencesKey("user_json"))' in legacy_cleanup,
    "decryption failure does not fall back to plaintext": "runCatching { decrypt(encrypted) }.getOrNull()" in store and "prefs[tokenKey]" not in store,
    "new bearer token is published only after the persisted session passes MFA restore": (
        "store.save(Session(response.token, response.user))" in start_session
        and "tokenHolder.value = response.token" not in start_session
        and "tokenHolder.value = loggedIn.session.token" in session_gate
        and "mutableSessionState.value = state" in session_gate
    ),
    "elevated MFA token is persisted before replacing the in-memory bearer token": elevated_session.index("store.save(updated)") < elevated_session.index("tokenHolder.value = accessToken"),
    "restored sessions are MFA-checked before app access": "mfaApi.requiresMfaForSession" in session_gate and "store.clear()" in session_gate and "SessionState.RestoreFailed" in session_gate,
    "transient DataStore read failures retry through the explicit policy helper": ".retryWhen { cause, attempt ->" in store and "shouldRetrySessionStoreRead(cause)" in store and "internal fun shouldRetrySessionStoreRead(cause: Throwable)" in store and "emit(emptyPreferences())" not in store,
    "DataStore retries only recoverable IO failures": "cause is IOException && cause !is kotlinx.coroutines.CancellationException" in store and "onlyRecoverableIoFailuresAreRetried" in retry_policy_test and "IOException(" in retry_policy_test and "IllegalStateException(" in retry_policy_test and "SecurityException(" in retry_policy_test and "CancellationException(" in retry_policy_test,
    "DataStore read retries use bounded exponential backoff": "sessionStoreReadRetryDelayMillis(attempt)" in store and "(1_000L shl exponent).coerceAtMost(30_000L)" in store and "retryDelayUsesCappedExponentialBackoff" in retry_policy_test,
    "MFA restore publication and sign-out invalidation share a serialized session gate": (
        "SessionPublicationGate(tokenHolder)" in repository
        and "sessionPublicationGate.publishIfCurrent(checkedRevision)" in session_gate
        and "sessionPublicationGate.transitionIfCurrent(checkedRevision)" in session_gate
        and "sessionPublicationGate.transition {" in start_session
        and "sessionPublicationGate.transition {" in repository.split("private suspend fun endSession()", 1)[1].split("private suspend fun endSessionIfCurrent", 1)[0]
        and "mutableSessionState.value = SessionState.LoggedOut" in repository.split("private suspend fun endSession()", 1)[1].split("private suspend fun endSessionIfCurrent", 1)[0]
        and "endSessionIfCurrent(checkedRevision, tokenAtStart)" in repository
        and ".onEach { state ->" not in session_gate
    ),
    "session restore rejects delayed emissions that no longer match persisted state": (
        "store.session.first()" in session_gate
        and "persisted != null" in session_gate
        and "!= loggedIn.session" in session_gate
    ),
    "session state and bearer token are committed inside the same gate action": (
        "mutableSessionState.value = state" in session_gate
        and "tokenHolder.value = loggedIn.session.token" in session_gate
        and "mutableSessionState.value = SessionState.LoggedOut" in repository
    ),
    "session gate has deterministic race regression coverage": (
        "signOutWaitsForInFlightPublicationAndClearsAfterward" in read("app/src/test/java/com/tacresq/app/data/repo/SessionPublicationGateTest.kt")
        and "stalePublicationIsRejectedAfterSignOut" in read("app/src/test/java/com/tacresq/app/data/repo/SessionPublicationGateTest.kt")
    ),
    "backup TOTP enrollment and stale-factor recovery remain visible alongside verified factors": (
        "} else if (verified != null && enrollment == null) {" in totp_ui
        and "} else if (verifiedFactors.isNotEmpty() && enrollment == null) {" in totp_ui
        and "} else if (enrollment != null) {" in totp_ui
        and "The previously selected authenticator is no longer available." in totp_ui
    ),
    "pending TOTP enrollment can be cancelled while a verified factor remains": (
        "if (verifiedFactors.isNotEmpty() && pending != null)" in totp_ui
        and "val factorToCancel = pendingTotpFactorToCancel(factors, pending.id)" in totp_ui
        and "repository.cancelPendingTotp(factorToCancel.id)" in totp_ui
        and "it.id == pendingFactorId" in totp_ui
        and 'it.factorType.equals("totp", ignoreCase = true)' in totp_ui
        and 'it.status.equals("unverified", ignoreCase = true)' in totp_ui
    ),
    "TOTP factor selector preserves the chosen verified factor": "selectedBackupFactorIsReturnedWithoutChangingPrimaryFactor" in totp_selection_test and "selectedVerifiedTotpFactor(listOf(primary, backup), backup.id)" in totp_selection_test,
    "TOTP selector rejects stale and pending selections without silently switching factors": (
        "staleOrPendingSelectionNeverFallsBackToAnotherAuthenticator" in totp_selection_test
        and "noVerifiedFactorReturnsNullEvenWhenPendingFactorExists" in totp_selection_test
        and "multipleVerifiedFactorsRequireAnExplicitSelection" in totp_selection_test
        and "oneVerifiedFactorCanStillBeManagedWithoutAnExtraSelectionStep" in totp_selection_test
        and "verified.size == 1" in totp_ui
        and "else -> null" in totp_ui
    ),
        "logout clears local session before attempting remote revocation": logout_flow.index("val capturedToken = tokenHolder.value") < logout_flow.index("endSession()") < logout_flow.index("api.logout(capturedToken)"),
    "remote logout uses the captured token after token holder is cleared": "suspend fun logout(token: String?)" in (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text() and 'auth.logout("Bearer $token")' in (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text(),
    "Supabase logout explicitly revokes only the current device session": '@Query("scope") scope: String = "local"' in (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text(),
    "logout schedules remote revocation in application scope after local cleanup": logout_flow.index("val capturedToken") < logout_flow.index("endSession()") < logout_flow.index("appScope.launch(Dispatchers.IO)") < logout_flow.index("api.logout(capturedToken)"),
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} Android session security check(s) failed")
print(f"Android session security source contract OK: {len(checks)} checks.")
