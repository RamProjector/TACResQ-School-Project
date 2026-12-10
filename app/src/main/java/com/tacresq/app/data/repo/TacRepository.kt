package com.tacresq.app.data.repo

import com.google.gson.Gson
import com.tacresq.app.data.local.SessionStore
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.CachedRequesterIncidentStatus
import com.tacresq.app.data.model.GeoFix
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import com.tacresq.app.data.model.ResponderLocation
import com.tacresq.app.data.model.Session
import com.tacresq.app.data.model.SessionState
import com.tacresq.app.data.model.User
import com.tacresq.app.data.model.UserNotification
import com.tacresq.app.data.model.IncidentMessage
import com.tacresq.app.data.model.toCachedRequesterIncidentStatus
import com.tacresq.app.data.remote.AuthResponse
import com.tacresq.app.data.remote.AssignmentHistoryEvent
import com.tacresq.app.data.remote.TacAssignmentHistoryApi
import com.tacresq.app.data.remote.TacDeviceSecurityApi
import com.tacresq.app.data.remote.MyDevicePage
import com.tacresq.app.data.remote.MyDeviceEventPage
import com.tacresq.app.data.remote.DeviceRevocationResult
import com.tacresq.app.data.remote.DeviceRecoveryResult
import com.tacresq.app.data.remote.AssignIncidentTeamRequest
import com.tacresq.app.data.remote.CreateIncidentRequest
import com.tacresq.app.data.remote.DutyStatusRequest
import com.tacresq.app.data.remote.LoginRequest
import com.tacresq.app.data.remote.RegisterRequest
import com.tacresq.app.data.remote.ReleaseIncidentAssignmentRpc
import com.tacresq.app.data.remote.ResponderLocationRequest
import com.tacresq.app.data.remote.TacApi
import com.tacresq.app.data.remote.TacResponderLocationApi
import com.tacresq.app.data.remote.TacPasswordRecoveryApi
import com.tacresq.app.data.remote.TacMfaApi
import com.tacresq.app.data.remote.TacAccountApi
import com.tacresq.app.data.remote.AccountPhoneState
import com.tacresq.app.data.remote.TotpFactor
import com.tacresq.app.data.remote.UnsupportedMfaFactorException
import com.tacresq.app.data.remote.TotpEnrollment
import com.tacresq.app.data.remote.EmailConfirmationRequiredException
import com.tacresq.app.data.remote.TacNotificationApi
import com.tacresq.app.data.remote.TacPushApi
import com.tacresq.app.data.remote.TacPresenceApi
import com.tacresq.app.data.remote.TacChatApi
import com.tacresq.app.data.remote.UpdateStatusRequest
import com.tacresq.app.data.remote.UpdateMyIncidentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import java.time.Instant

/** Holds the current bearer token so the HTTP layer can read it without depending on the repository. */
class TokenHolder {
    @Volatile
    var value: String? = null
}

class ApiException(
    message: String,
    val httpCode: Int? = null,
    val retryAfterSeconds: Int? = null,
) : Exception(message)

private data class PendingMfaLogin(
    val accessToken: String,
    val factors: List<TotpFactor>,
)

private data class PendingPasswordRecoveryMfa(
    val accessToken: String,
    val expiresAtEpochMillis: Long,
    val factors: List<TotpFactor>,
)

/**
 * Only discard a saved SOS after a response that definitively rejects the operation.
 * Authentication, throttling, timeout, and conflict responses must retain the exact
 * request envelope so the user can recover without creating a second emergency request.
 */
internal fun isDefinitiveIncidentRejection(httpCode: Int): Boolean =
    httpCode in 400..499 && httpCode !in setOf(400, 401, 403, 408, 409, 425, 429)

/** User-safe sign-in messages that distinguish credentials, throttling, and service outages. */
internal fun signInHttpErrorMessage(httpCode: Int): String = when {
    httpCode == 429 -> "Too many sign-in attempts. Wait a moment and try again."
    httpCode >= 500 -> "The sign-in service is temporarily unavailable. Please try again."
    httpCode in 400..401 -> "Email or password is incorrect."
    else -> "Sign-in couldn't be completed. Check your email confirmation or try again."
}

class TacRepository(
    private val api: TacApi,
    private val store: SessionStore,
    private val tokenHolder: TokenHolder,
    private val appScope: CoroutineScope,
) : NotificationRepository, AuthRepository {
    private val sessionPublicationGate = SessionPublicationGate(tokenHolder)

    /** Loading until the saved session is read, with a recoverable state on persistent I/O failure. */
    private val mutableSessionState = MutableStateFlow<SessionState>(SessionState.Loading)
    val sessionState: StateFlow<SessionState> = mutableSessionState.asStateFlow()

    init {
        appScope.launch {
            combine(
                store.session,
                store.sessionReadError,
                store.sessionReadLoading,
            ) { session, readError, readLoading ->
                when {
                    readLoading -> SessionState.Loading
                    readError -> SessionState.RestoreFailed
                    session == null -> SessionState.LoggedOut
                    else -> SessionState.LoggedIn(session)
                }
            }.collectLatest { state ->
                if (state == SessionState.Loading) {
                    val checkedRevision = sessionPublicationGate.currentRevision()
                    sessionPublicationGate.publishIfCurrent(checkedRevision) {
                        tokenHolder.value = null
                        mutableSessionState.value = SessionState.Loading
                    }
                    return@collectLatest
                }

                if (state == SessionState.RestoreFailed) {
                    val checkedRevision = sessionPublicationGate.currentRevision()
                    sessionPublicationGate.publishIfCurrent(checkedRevision) {
                        tokenHolder.value = null
                        mutableSessionState.value = SessionState.RestoreFailed
                    }
                    return@collectLatest
                }

                val loggedIn = state as? SessionState.LoggedIn
                if (loggedIn == null) {
                    val checkedRevision = sessionPublicationGate.currentRevision()
                    sessionPublicationGate.publishIfCurrent(checkedRevision) {
                        // A delayed LoggedOut emission must not clear a newer persisted session.
                        val persisted = runCatching { store.session.first() }.getOrNull()
                        if (persisted != null) {
                            mutableSessionState.value = SessionState.Loading
                        } else {
                            tokenHolder.value = null
                            mutableSessionState.value = SessionState.LoggedOut
                        }
                    }
                    return@collectLatest
                }

                val checkedRevision = sessionPublicationGate.currentRevision()
                val mfaApi = api as? TacMfaApi
                if (mfaApi == null) {
                    sessionPublicationGate.publishIfCurrent(checkedRevision) {
                        if (runCatching { store.session.first() }.getOrNull() != loggedIn.session) {
                            mutableSessionState.value = SessionState.Loading
                        } else {
                            tokenHolder.value = loggedIn.session.token
                            mutableSessionState.value = state
                        }
                    }
                    return@collectLatest
                }

                try {
                    val requiresMfa = mfaApi.requiresMfaForSession(loggedIn.session.token)
                    if (requiresMfa) {
                        sessionPublicationGate.transitionIfCurrent(checkedRevision) {
                            if (runCatching { store.session.first() }.getOrNull() != loggedIn.session) {
                                mutableSessionState.value = SessionState.Loading
                            } else {
                                tokenHolder.value = null
                                mutableSessionState.value = SessionState.LoggedOut
                                withContext(NonCancellable) { store.clear() }
                            }
                        }
                    } else {
                        sessionPublicationGate.publishIfCurrent(checkedRevision) {
                            if (runCatching { store.session.first() }.getOrNull() != loggedIn.session) {
                                mutableSessionState.value = SessionState.Loading
                            } else {
                                tokenHolder.value = loggedIn.session.token
                                mutableSessionState.value = state
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: HttpException) {
                    if (failure.code() == 401) {
                        sessionPublicationGate.transitionIfCurrent(checkedRevision) {
                            if (runCatching { store.session.first() }.getOrNull() != loggedIn.session) {
                                mutableSessionState.value = SessionState.Loading
                            } else {
                                tokenHolder.value = null
                                withContext(NonCancellable) { store.clear() }
                                mutableSessionState.value = SessionState.LoggedOut
                            }
                        }
                    } else {
                        sessionPublicationGate.publishIfCurrent(checkedRevision) {
                            tokenHolder.value = null
                            mutableSessionState.value = SessionState.RestoreFailed
                        }
                    }
                } catch (_: Exception) {
                    sessionPublicationGate.publishIfCurrent(checkedRevision) {
                        tokenHolder.value = null
                        mutableSessionState.value = SessionState.RestoreFailed
                    }
                }
            }
        }
    }

    /** Temporary first-factor credentials are memory-only until the TOTP challenge succeeds. */
    private var pendingMfaLogin: PendingMfaLogin? = null
    private var pendingPasswordRecoveryMfa: PendingPasswordRecoveryMfa? = null
    override val hasPendingMfaLogin: Boolean get() = pendingMfaLogin != null
    override val pendingMfaFactors: List<TotpFactor> get() = pendingMfaLogin?.factors.orEmpty()
    override val hasPendingPasswordRecoveryMfa: Boolean get() = pendingPasswordRecoveryMfa != null
    override val pendingRecoveryMfaFactors: List<TotpFactor> get() = pendingPasswordRecoveryMfa?.factors.orEmpty()

    /** Re-run the bounded DataStore restore attempt after a visible storage error. */
    fun retrySessionRestore() = store.retrySessionRead()

    override suspend fun login(email: String, password: String): Result<Unit> = call {
        val response = api.login(LoginRequest(email.trim(), password))
        if (response.requiresMfa) {
            pendingMfaLogin = PendingMfaLogin(
                accessToken = response.token,
                factors = response.mfaFactors,
            )
        } else {
            pendingMfaLogin = null
            startSession(response)
        }
    }

    override suspend fun completeMfaLogin(code: String, factorId: String): Result<Unit> = call {
        val pending = pendingMfaLogin
            ?: throw ApiException("The authenticator sign-in step expired. Sign in again.")
        if (!code.matches(Regex("^[0-9]{6}$"))) {
            throw ApiException("Enter the six-digit code from your authenticator app.")
        }
        if (pending.factors.none { it.id == factorId }) {
            throw ApiException("Choose an authenticator linked to this account.")
        }
        val response = requireMfaApi().verifyLoginTotp(
            pending.accessToken,
            factorId,
            code,
        )
        pendingMfaLogin = null
        startSession(response)
    }

    override fun cancelMfaLogin() {
        val token = pendingMfaLogin?.accessToken
        pendingMfaLogin = null
        if (!token.isNullOrBlank()) {
            appScope.launch(Dispatchers.IO) {
                try {
                    api.logout(token)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The unpersisted AAL1 token is short-lived; local sign-in remains cancelled.
                }
            }
        }
    }

    override suspend fun requestPasswordRecovery(email: String): Result<Unit> = call {
        val recoveryApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Password recovery is unavailable in demo mode.")
        recoveryApi.requestPasswordRecovery(email.trim())
    }

    override suspend fun verifyPasswordRecovery(tokenHash: String): Result<Boolean> = call {
        require(tokenHash.matches(Regex("^[A-Za-z0-9_-]{16,2048}$"))) {
            "The recovery link is invalid or expired. Request a new link."
        }
        pendingPasswordRecoveryMfa = null
        store.clearRecoverySession()
        val recoveryApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Password recovery is unavailable in demo mode.")
        val recovery = recoveryApi.verifyPasswordRecovery(tokenHash)
        prepareRecoverySession(recovery, emptyList())
    }

    override suspend fun requestPhonePasswordRecovery(phone: String): Result<Unit> = call {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        pendingPasswordRecoveryMfa = null
        store.clearRecoverySession()
        val recoveryApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Phone recovery is unavailable in demo mode.")
        recoveryApi.requestPhonePasswordRecovery(normalized)
    }

    override suspend fun verifyPhonePasswordRecovery(phone: String, code: String): Result<Boolean> = call {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        require(code.matches(Regex("^[0-9]{6}$"))) {
            "Enter the six-digit SMS verification code."
        }
        store.clearRecoverySession()
        pendingPasswordRecoveryMfa = null
        val recoveryApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Phone recovery is unavailable in demo mode.")
        val challenge = recoveryApi.verifyPhonePasswordRecovery(normalized, code)
        prepareRecoverySession(challenge.recoverySession, challenge.mfaFactors)
    }

    override suspend fun completePasswordRecoveryMfa(code: String, factorId: String): Result<Unit> = call {
        val pending = pendingPasswordRecoveryMfa
            ?: throw ApiException("The phone recovery verification expired. Request a new code.")
        if (pending.factors.none { it.id == factorId }) {
            throw ApiException("Choose an authenticator linked to this account.")
        }
        require(code.matches(Regex("^[0-9]{6}$"))) {
            "Enter the six-digit code from your authenticator app."
        }
        if (pending.expiresAtEpochMillis <= System.currentTimeMillis()) {
            pendingPasswordRecoveryMfa = null
            throw ApiException("The recovery session expired. Request a new code.")
        }
        val recoveryApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Phone recovery is unavailable in demo mode.")
        val elevated = recoveryApi.verifyPhonePasswordRecoveryMfa(pending.accessToken, factorId, code)
        pendingPasswordRecoveryMfa = null
        saveRecoverySession(elevated)
    }

    override fun cancelPasswordRecoveryMfa() {
        pendingPasswordRecoveryMfa = null
    }

    private suspend fun prepareRecoverySession(
        recovery: com.tacresq.app.data.remote.PasswordRecoverySession,
        factors: List<TotpFactor>,
    ): Boolean {
        require(recovery.accessToken.isNotBlank() && recovery.expiresInSeconds in 1L..86_400L) {
            "The recovery session is invalid or expired. Request a new recovery proof."
        }
        val verifiedFactors = factors.filter { it.status.equals("verified", ignoreCase = true) }
        if (verifiedFactors.any { !it.factorType.equals("totp", ignoreCase = true) }) {
            throw UnsupportedMfaFactorException(
                "This account has an MFA method this app cannot verify. Contact TACResQ support for recovery."
            )
        }
        return if (verifiedFactors.isNotEmpty()) {
            pendingPasswordRecoveryMfa = PendingPasswordRecoveryMfa(
                accessToken = recovery.accessToken,
                expiresAtEpochMillis = System.currentTimeMillis() + recovery.expiresInSeconds * 1_000L,
                factors = verifiedFactors,
            )
            true
        } else {
            saveRecoverySession(recovery)
            false
        }
    }

    private suspend fun saveRecoverySession(recovery: com.tacresq.app.data.remote.PasswordRecoverySession) {
        require(recovery.accessToken.isNotBlank()) {
            "The recovery session is invalid or expired. Request a new recovery link."
        }
        require(recovery.expiresInSeconds in 1L..86_400L) {
            "The recovery session returned an invalid expiry."
        }
        val expiresAt = System.currentTimeMillis() + recovery.expiresInSeconds * 1_000L
        store.saveRecoverySession(SessionStore.RecoverySession(recovery.accessToken, expiresAt))
    }

    override suspend fun hasPasswordRecoverySession(): Boolean = withContext(Dispatchers.IO) {
        try {
            store.getRecoverySession() != null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun completePasswordRecovery(password: String): Result<Unit> = call {
        val recovery = store.getRecoverySession()
            ?: throw ApiException("The recovery session expired. Request a new password-reset link.")
        if (recovery.expiresAtEpochMillis <= System.currentTimeMillis()) {
            store.clearRecoverySession()
            throw ApiException("The recovery session expired. Request a new password-reset link.")
        }
        require(password.length >= 8) { "Use at least 8 characters for your new password." }
        val recoveryApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Password recovery is unavailable in demo mode.")
        try {
            recoveryApi.updatePassword(recovery.accessToken, password)
        } catch (failure: HttpException) {
            if (failure.code() in setOf(400, 401, 403)) store.clearRecoverySession()
            throw failure
        }
        store.clearRecoverySession()
    }

    override suspend fun clearPasswordRecovery() {
        pendingPasswordRecoveryMfa = null
        store.clearRecoverySession()
    }

    val supportsPasswordChange: Boolean get() = api is TacPasswordRecoveryApi

    suspend fun updateSignedInPassword(password: String): Result<Unit> = call {
        require(password.length >= 8) { "Use at least 8 characters for your new password." }
        val accessToken = tokenHolder.value?.takeIf(String::isNotBlank)
            ?: throw ApiException("Sign in again before changing your password.")
        if (sessionState.value !is SessionState.LoggedIn) {
            throw ApiException("Your session is no longer active. Sign in again before changing your password.")
        }
        val passwordApi = api as? TacPasswordRecoveryApi
            ?: throw ApiException("Password changes are unavailable with the configured backend.")
        val mfaApi = api as? TacMfaApi
        if (mfaApi != null && mfaApi.requiresMfaForSession(accessToken)) {
            throw ApiException("Your session needs authenticator verification. Sign out and sign in again before changing your password.")
        }
        passwordApi.updatePassword(accessToken, password)
    }

    val supportsTotp: Boolean get() = api is TacMfaApi

    suspend fun totpFactors(): Result<List<TotpFactor>> = call {
        requireMfaApi().totpFactors()
    }

    suspend fun enrollTotp(): Result<TotpEnrollment> = call {
        requireSignedInForMfa()
        requireMfaApi().enrollTotp()
    }

    suspend fun verifyTotpEnrollment(factorId: String, code: String): Result<Unit> = call {
        val token = requireMfaApi().verifyTotpEnrollment(factorId, code)
        saveElevatedSession(token)
    }

    suspend fun disableTotp(factorId: String, code: String): Result<Unit> = call {
        val token = requireMfaApi().disableTotp(factorId, code)
        saveElevatedSession(token)
    }

    suspend fun cancelPendingTotp(factorId: String): Result<Unit> = call {
        requireMfaApi().cancelPendingTotp(factorId)
    }

    private fun requireMfaApi(): TacMfaApi = api as? TacMfaApi
        ?: throw ApiException("Two-step verification is available only in the Supabase-backed app.")

    private fun requireSignedInForMfa() {
        if (sessionState.value !is SessionState.LoggedIn || tokenHolder.value.isNullOrBlank()) {
            throw ApiException("Sign in again before changing two-step verification.")
        }
    }

    private suspend fun saveElevatedSession(accessToken: String) {
        require(accessToken.isNotBlank()) { "Authenticator verification did not return a valid session." }
        val checkedRevision = sessionPublicationGate.currentRevision()
        val current = (sessionState.value as? SessionState.LoggedIn)?.session
            ?: throw ApiException("Your session ended. Sign in again before changing security settings.")
        val updated = current.copy(token = accessToken)
        try {
            val saved = sessionPublicationGate.transitionIfCurrent(checkedRevision) {
                if (runCatching { store.session.first() }.getOrNull() != current) {
                    throw ApiException("Your session ended. Sign in again before changing security settings.")
                }
                try {
                    store.save(updated)
                    tokenHolder.value = accessToken
                    mutableSessionState.value = SessionState.LoggedIn(updated)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // Never leave the lower-assurance bearer active if elevation cannot be persisted.
                    tokenHolder.value = null
                    mutableSessionState.value = SessionState.LoggedOut
                    withContext(NonCancellable) { store.clear() }
                    throw failure
                }
            }
            if (saved == null) {
                throw ApiException("Your session changed. Sign in again before changing security settings.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }

    override suspend fun register(name: String, email: String, phone: String, password: String): Result<Unit> = call {
        startSession(api.register(RegisterRequest(name.trim(), email.trim(), phone.trim(), password)))
    }

    override suspend fun resendSignupConfirmation(email: String): Result<Unit> = call {
        require(email.isNotBlank()) { "Enter your email address." }
        api.resendSignupConfirmation(email.trim())
    }

    suspend fun logout() {
        // Clear local access immediately; remote presence/session cleanup must never block sign-out UI.
        val capturedToken = tokenHolder.value
        val capturedUser = (sessionState.value as? SessionState.LoggedIn)?.session?.user
        endSession()
        if (capturedToken.isNullOrBlank()) return
        // The injected application scope outlives this screen, so presence cleanup can use
        // the captured bearer token after local credentials have been cleared.
        appScope.launch(Dispatchers.IO) {
            try {
                if (capturedUser?.role == com.tacresq.app.data.model.Role.RESPONDER ||
                    capturedUser?.role == com.tacresq.app.data.model.Role.DRIVER
                ) {
                    try {
                        (api as? TacPresenceApi)?.endResponderPresence(capturedToken)
                    } catch (_: Exception) {
                        // The 90-second server TTL is the fallback if sign-out cleanup cannot reach Supabase.
                    }
                }
                api.logout(capturedToken)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Local credentials are already cleared. Server-side token expiry/revocation
                // remains authoritative even if this best-effort network call cannot complete.
            }
        }
    }

    /** Refresh session presence; assignment authorization remains enforced by Supabase. */
    suspend fun heartbeatResponderPresence(): Result<Unit> = call {
        // The local/demo FakeTacApi has no live server session to publish.
        val presenceApi = api as? TacPresenceApi ?: return@call Unit
        presenceApi.heartbeatResponderPresence()
    }

    suspend fun me(): Result<User> = call { api.me() }

    suspend fun refreshAccountProfile(): Result<User> = call {
        val refreshed = api.me()
        val current = (sessionState.value as? SessionState.LoggedIn)?.session
            ?: throw ApiException("Your session ended. Sign in again to refresh account details.")
        val updated = current.copy(user = refreshed)
        store.save(updated)
        mutableSessionState.value = SessionState.LoggedIn(updated)
        refreshed
    }

    val supportsAccountEditing: Boolean get() = api is TacAccountApi

    suspend fun updateAccountProfile(name: String, phone: String): Result<User> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Account editing is available only with the Supabase-backed app.")
        val updatedUser = accountApi.updateMyProfile(name, phone)
        val current = (sessionState.value as? SessionState.LoggedIn)?.session
            ?: throw ApiException("Your session ended. Sign in again before editing your account.")
        val updatedSession = current.copy(user = updatedUser)
        store.save(updatedSession)
        mutableSessionState.value = SessionState.LoggedIn(updatedSession)
        updatedUser
    }

    suspend fun requestAccountEmailChange(email: String): Result<String?> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Email changes are available only with the Supabase-backed app.")
        accountApi.requestEmailChange(email)
    }

    suspend fun pendingAccountEmailChange(): Result<String?> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Email changes are available only with the Supabase-backed app.")
        accountApi.pendingEmailChange()
    }

    suspend fun accountPhoneState(): Result<AccountPhoneState> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Phone verification is available only with the Supabase-backed app.")
        accountApi.accountPhoneState()
    }

    suspend fun requestAccountPhoneChange(phone: String): Result<String?> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Phone verification is available only with the Supabase-backed app.")
        accountApi.requestPhoneChange(phone)
    }

    suspend fun resendAccountPhoneChange(phone: String): Result<Unit> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Phone verification is available only with the Supabase-backed app.")
        accountApi.resendPhoneChange(phone)
    }

    suspend fun verifyAccountPhoneChange(phone: String, code: String): Result<AccountPhoneState> = call {
        val accountApi = api as? TacAccountApi
            ?: throw ApiException("Phone verification is available only with the Supabase-backed app.")
        val verified = accountApi.verifyPhoneChange(phone, code)
        val current = (sessionState.value as? SessionState.LoggedIn)?.session
            ?: throw ApiException("Your session ended. Sign in again before refreshing account details.")
        // Phone-change verification returns a replacement Auth session. Publish it
        // through the same guarded path used for MFA elevation so the API token
        // provider is updated before the follow-up profile request.
        val refreshedToken = verified.accessToken ?: current.token
        saveElevatedSession(refreshedToken)
        val refreshedSession = (sessionState.value as? SessionState.LoggedIn)?.session
            ?: throw ApiException("Your session changed. Sign in again before refreshing account details.")
        val refreshedUser = api.me()
        val updated = refreshedSession.copy(user = refreshedUser)
        val checkedRevision = sessionPublicationGate.currentRevision()
        val saved = sessionPublicationGate.transitionIfCurrent(checkedRevision) {
            if (runCatching { store.session.first() }.getOrNull() != refreshedSession) {
                throw ApiException("Your session changed. Sign in again before refreshing account details.")
            }
            store.save(updated)
            tokenHolder.value = updated.token
            mutableSessionState.value = SessionState.LoggedIn(updated)
        }
        if (saved == null) {
            throw ApiException("Your session changed. Sign in again before refreshing account details.")
        }
        verified
    }

    suspend fun setDutyStatus(status: DutyStatus): Result<User> = call {
        val user = api.setDutyStatus(DutyStatusRequest(status))
        tokenHolder.value?.let { token -> store.save(Session(token, user)) }
        user
    }

    suspend fun myIncidents(): Result<List<Incident>> = call { api.myIncidents() }

    suspend fun cacheMyIncidents(incidents: List<Incident>): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the requester before caching incident status.")
        val statusSnapshots = incidents.map(Incident::toCachedRequesterIncidentStatus)
        store.saveRequesterIncidents(ownerUserId, Gson().toJson(statusSnapshots))
    }

    suspend fun cachedMyIncidents(): Result<Pair<List<CachedRequesterIncidentStatus>, Long>?> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the requester before restoring incident status.")
        store.getRequesterIncidents(ownerUserId)?.let { cached ->
            val json = cached.statusesJson ?: return@let null
            Gson().fromJson(json, Array<CachedRequesterIncidentStatus>::class.java).toList() to cached.cachedAtEpochMillis
        }
    }

    suspend fun uploadIncidentMedia(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: okhttp3.RequestBody,
    ): Result<com.tacresq.app.data.remote.IncidentMediaAttachment> = call {
        val mediaApi = api as? com.tacresq.app.data.remote.TacIncidentMediaApi
            ?: throw ApiException("SOS media uploads are unavailable with the configured backend.")
        mediaApi.uploadIncidentMedia(incidentId, clientUploadId, mimeType, sizeBytes, body)
    }

    suspend fun uploadIncidentMediaEdit(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: okhttp3.RequestBody,
        replacesAttachmentId: String? = null,
    ): Result<com.tacresq.app.data.remote.IncidentMediaAttachment> = call {
        val mediaApi = api as? com.tacresq.app.data.remote.TacIncidentMediaApi
            ?: throw ApiException("Incident media editing is unavailable with the configured backend.")
        mediaApi.uploadIncidentMediaEdit(
            incidentId, clientUploadId, mimeType, sizeBytes, body, replacesAttachmentId,
        )
    }

    suspend fun removeIncidentMediaAttachment(attachmentId: String): Result<Boolean> = call {
        require(attachmentId.isNotBlank()) { "An attachment identifier is required." }
        val mediaApi = api as? com.tacresq.app.data.remote.TacIncidentMediaApi
            ?: throw ApiException("Incident media editing is unavailable with the configured backend.")
        mediaApi.removeIncidentMediaAttachment(attachmentId)
    }

    suspend fun incidentMedia(incidentId: Long): Result<List<com.tacresq.app.data.remote.IncidentMediaAttachment>> = call {
        require(incidentId > 0) { "Incident ID must be positive." }
        val mediaApi = api as? com.tacresq.app.data.remote.TacIncidentMediaApi
            ?: throw ApiException("Incident media review is unavailable with the configured backend.")
        mediaApi.listIncidentMedia(incidentId)
    }

    suspend fun streamIncidentMedia(path: String): Result<String> = call {
        val mediaApi = api as? com.tacresq.app.data.remote.TacIncidentMediaApi
            ?: throw ApiException("Incident media streaming is unavailable with the configured backend.")
        mediaApi.createSignedIncidentMediaUrl(path)
    }

    suspend fun downloadIncidentMedia(path: String): Result<ByteArray> = call {
        val mediaApi = api as? com.tacresq.app.data.remote.TacIncidentMediaApi
            ?: throw ApiException("Incident media retrieval is unavailable with the configured backend.")
        mediaApi.downloadIncidentMedia(path)
    }

    suspend fun allIncidents(): Result<List<Incident>> = call { api.allIncidents() }

    suspend fun units(): Result<List<User>> = call { api.units() }

    suspend fun activeResponderLocations(): Result<List<ResponderLocation>> = call { api.activeResponderLocations() }

    /** Dispatcher audit history; the Supabase table's RLS policy remains the authorization boundary. */
    suspend fun incidentAssignmentHistory(
        incidentId: Long,
        limit: Int = 50,
    ): Result<List<AssignmentHistoryEvent>> = call {
        val historyApi = api as? TacAssignmentHistoryApi
            ?: throw ApiException("Assignment history is not available with the configured backend.")
        require(incidentId > 0) { "Incident ID must be positive." }
        require(limit in 1..100) { "Assignment history page size must be between 1 and 100." }
        historyApi.incidentAssignmentHistory(incidentId, limit)
    }

    suspend fun myDevices(limit: Int = 25, offset: Int = 0): Result<MyDevicePage> = call {
        val deviceApi = api as? TacDeviceSecurityApi
            ?: throw ApiException("Device management is not available with the configured backend.")
        require(limit in 1..50 && offset in 0..10000) { "Device page is outside the supported range." }
        deviceApi.myDevices(limit, offset)
    }

    suspend fun myDeviceEvents(deviceId: String, limit: Int = 25, offset: Int = 0): Result<MyDeviceEventPage> = call {
        val deviceApi = api as? TacDeviceSecurityApi
            ?: throw ApiException("Device management is not available with the configured backend.")
        require(deviceId.isNotBlank() && limit in 1..50 && offset in 0..10000) { "Device event page is invalid." }
        deviceApi.myDeviceEvents(deviceId, limit, offset)
    }

    suspend fun revokeMyDevice(deviceId: String, reason: String): Result<DeviceRevocationResult> = call {
        val deviceApi = api as? TacDeviceSecurityApi
            ?: throw ApiException("Device management is not available with the configured backend.")
        require(deviceId.isNotBlank()) { "A device identifier is required." }
        require(reason.trim().length in 10..500) { "Reason must contain 10 to 500 characters." }
        val result = deviceApi.revokeMyDevice(deviceId, reason.trim())
        if (!result.deviceId.equals(deviceId, ignoreCase = true)
            || result.trustStatus != "revoked"
            || result.authSessionsTerminated
        ) {
            throw ApiException("The server did not confirm registry revocation with the expected Auth-session semantics.")
        }
        result
    }

    suspend fun recoverLostDevices(reason: String): Result<DeviceRecoveryResult> = call {
        val deviceApi = api as? TacDeviceSecurityApi
            ?: throw ApiException("Device recovery is not available with the configured backend.")
        require(reason.trim().length in 10..500) { "Recovery reason must contain 10 to 500 characters." }
        val result = deviceApi.recoverLostDevices(reason.trim())
        if (result.revokedDevices < 0 || result.revokedSessionBindings < 0
            || result.authSessionsTerminated || !result.emergencyAccessPreserved
        ) {
            throw ApiException("The server recovery response did not preserve the expected Auth-session and emergency-access boundaries.")
        }
        result
    }

    override suspend fun myNotifications(limit: Int): Result<List<UserNotification>> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(limit in 1..100) { "Notification page size must be between 1 and 100." }
        notificationApi.myNotifications(limit)
    }

    suspend fun myUnreadNotificationsPage(
        limit: Int = 100,
        beforeCreatedAt: String? = null,
        beforeId: Long? = null,
    ): Result<List<UserNotification>> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(limit in 1..100) { "Notification page size must be between 1 and 100." }
        require((beforeCreatedAt == null) == (beforeId == null)) { "Notification cursor is incomplete." }
        require(beforeCreatedAt?.isNotBlank() != false && (beforeId == null || beforeId > 0)) {
            "Notification cursor is invalid."
        }
        notificationApi.myUnreadNotificationsPage(limit, beforeCreatedAt, beforeId)
    }

    override suspend fun acknowledgeEmergencyNotification(notificationId: Long): Result<Boolean> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(notificationId > 0) { "Notification ID must be positive." }
        notificationApi.acknowledgeEmergencyNotification(notificationId)
    }

    override suspend fun myUnacknowledgedEmergencyAlertsPage(
        limit: Int,
        beforeCreatedAt: String?,
        beforeId: Long?,
    ): Result<List<UserNotification>> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(limit in 1..100) { "Emergency alert page size must be between 1 and 100." }
        require((beforeCreatedAt == null) == (beforeId == null)) { "Emergency alert cursor is incomplete." }
        require(beforeCreatedAt?.isNotBlank() != false && (beforeId == null || beforeId > 0)) {
            "Emergency alert cursor is invalid."
        }
        notificationApi.myUnacknowledgedEmergencyAlertsPage(limit, beforeCreatedAt, beforeId)
    }

    override suspend fun myNotification(notificationId: Long): Result<UserNotification?> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(notificationId > 0) { "Notification ID must be positive." }
        notificationApi.myNotification(notificationId)
    }

    override suspend fun markNotificationRead(notificationId: Long): Result<Boolean> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(notificationId > 0) { "Notification ID must be positive." }
        notificationApi.markNotificationRead(notificationId)
    }

    suspend fun acknowledgeRealtimeNotification(notificationId: Long, token: String): Result<Boolean> = call {
        val notificationApi = api as? TacNotificationApi
            ?: throw ApiException("Notifications are not available with the configured backend.")
        require(notificationId > 0) { "Notification ID must be positive." }
        require(token.length in 20..4096) { "FCM token is invalid." }
        notificationApi.acknowledgeRealtimeNotification(notificationId, token)
    }

    suspend fun registerFcmToken(token: String): Result<Unit> = call {
        val pushApi = api as? TacPushApi
            ?: throw ApiException("Push notifications are not available with the configured backend.")
        require(token.length in 20..4096) { "FCM token is invalid." }
        pushApi.registerFcmToken(token)
    }

    suspend fun unregisterFcmToken(token: String): Result<Unit> = call {
        val pushApi = api as? TacPushApi
            ?: return@call Unit
        require(token.length in 20..4096) { "FCM token is invalid." }
        pushApi.unregisterFcmToken(token)
    }

    suspend fun myIncidentMessages(
        incidentId: Long,
        limit: Int = 50,
        beforeId: Long? = null,
    ): Result<List<IncidentMessage>> = call {
        val chatApi = api as? TacChatApi
            ?: throw ApiException("Incident chat is not available with the configured backend.")
        require(incidentId > 0) { "Incident ID must be positive." }
        require(limit in 1..100) { "Message page size must be between 1 and 100." }
        require(beforeId == null || beforeId > 0) { "Message cursor must be positive." }
        chatApi.myIncidentMessages(incidentId, limit, beforeId)
    }

    suspend fun pendingChatMessage(): Result<SessionStore.PendingChatMessage?> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original account to restore its pending chat message.")
        store.getPendingChatMessage(ownerUserId)
    }

    suspend fun persistPendingChatMessage(incidentId: Long, message: String, clientMessageId: String): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in before sending an incident message.")
        store.savePendingChatMessage(SessionStore.PendingChatMessage(incidentId, message.trim(), clientMessageId, ownerUserId))
    }

    suspend fun pendingChatImage(): Result<SessionStore.PendingChatImage?> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original account to restore its pending image.")
        store.getPendingChatImage(ownerUserId)
    }

    suspend fun persistPendingChatImage(
        incidentId: Long,
        caption: String,
        clientMessageId: String,
        mimeType: String,
        sha256: String,
    ): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in before sending an incident image.")
        store.savePendingChatImage(
            SessionStore.PendingChatImage(incidentId, caption.trim(), clientMessageId, mimeType, sha256, ownerUserId)
        )
    }

    suspend fun clearPendingChatImage(clientMessageId: String): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original account to resolve its pending image.")
        store.clearPendingChatImage(clientMessageId, ownerUserId)
    }

    suspend fun clearPendingChatMessage(clientMessageId: String): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original account to resolve its pending chat message.")
        store.clearPendingChatMessage(clientMessageId, ownerUserId)
    }

    suspend fun sendIncidentMessage(
        incidentId: Long,
        message: String,
        clientMessageId: String,
    ): Result<IncidentMessage> = call {
        val chatApi = api as? TacChatApi
            ?: throw ApiException("Incident chat is not available with the configured backend.")
        val normalized = message.trim()
        require(incidentId > 0) { "Incident ID must be positive." }
        require(normalized.length in 1..2000) { "Message must contain 1 to 2000 characters." }
        chatApi.sendIncidentMessage(incidentId, normalized, clientMessageId)
    }

    suspend fun sendIncidentImageMessage(
        incidentId: Long,
        senderId: Long,
        message: String,
        clientMessageId: String,
        mimeType: String,
        imageBytes: ByteArray,
    ): Result<IncidentMessage> = call {
        val chatApi = api as? TacChatApi
            ?: throw ApiException("Incident chat is not available with the configured backend.")
        val normalized = message.trim()
        require(incidentId > 0 && senderId > 0) { "A valid incident and sender are required." }
        require(normalized.length <= 2000) { "Image caption must be 2000 characters or fewer." }
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "Choose a JPG, PNG, or WebP image." }
        require(imageBytes.isNotEmpty() && imageBytes.size <= 5 * 1024 * 1024) { "Images must be 5 MB or smaller." }
        chatApi.sendIncidentImageMessage(incidentId, senderId, normalized, clientMessageId, mimeType, imageBytes)
    }

    suspend fun downloadIncidentImage(path: String): Result<ByteArray> = call {
        val chatApi = api as? TacChatApi
            ?: throw ApiException("Incident chat is not available with the configured backend.")
        require(path.matches(Regex("^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\\.(jpg|png|webp)$"))) {
            "Image attachment path is invalid."
        }
        chatApi.downloadIncidentImage(path)
    }

    suspend fun claimIncident(incidentId: Long): Result<com.tacresq.app.data.model.ClaimIncidentResult> = call {
        require(incidentId > 0) { "Incident ID must be positive." }
        (api as? TacPresenceApi)?.heartbeatResponderPresence()
        api.claimIncident(incidentId)
    }

    suspend fun getClaimableIncidents(): Result<List<Incident>> = call {
        // Ensure the initial queue read follows a successful session heartbeat.
        // This avoids a first-render race between AppRoot's periodic heartbeat and
        // the responder screen's first claimable-incident request.
        (api as? TacPresenceApi)?.heartbeatResponderPresence()
        api.claimableIncidents()
    }

    suspend fun setIncidentClaimable(incidentId: Long, claimable: Boolean): Result<Incident> = call {
        require(incidentId > 0) { "Incident ID must be positive." }
        api.setIncidentClaimable(incidentId, com.tacresq.app.data.remote.SetClaimableRequest(claimable))
    }

    suspend fun createIncident(
        type: IncidentType,
        description: String?,
        fix: GeoFix?,
        locationNotes: String?,
    ): Result<Incident> {
        if (fix == null) {
            return Result.failure(
                ApiException("Capture a fresh device location or choose the incident location on the map. A landmark or access note is optional and cannot replace the location pin."),
            )
        }
        val normalizedDescription = description?.trim()?.ifBlank { null }
        val normalizedNotes = locationNotes?.trim()?.take(500)?.ifBlank { null }
        val capturedAt = fix?.let { Instant.ofEpochMilli(it.capturedAtEpochMillis).toString() }
        val source = when { fix == null -> "none"; fix.manuallySelected -> "manual"; else -> "gps" }
        val candidate = CreateIncidentRequest(
            type = type,
            description = normalizedDescription,
            latitude = fix?.latitude,
            longitude = fix?.longitude,
            accuracyM = fix?.accuracyM,
            locationNotes = normalizedNotes,
            locationRecordedAt = capturedAt,
            locationSource = source,
            clientRequestId = "",
        )
        val payloadJson = Gson().toJson(candidate)
        val fingerprint = payloadJson
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: return Result.failure(ApiException("Sign in as a requester before submitting an emergency request."))
        val pending = try {
            store.getOrCreatePendingIncident(fingerprint, payloadJson, ownerUserId)
        } catch (e: SessionStore.PendingIncidentConflictException) {
            return Result.failure(ApiException(e.message ?: "An earlier SOS submission is unresolved."))
        }
        val request = runCatching { Gson().fromJson(pending.payloadJson, CreateIncidentRequest::class.java).copy(clientRequestId = pending.requestId) }
            .getOrElse { return Result.failure(ApiException("Could not restore the pending SOS submission. Please contact support before creating another request.")) }
        val result = call { api.createIncident(request) }
        if (result.isSuccess) {
            // Only a confirmed server success clears the durable envelope. Rejections and
            // ambiguous failures remain available for explicit, owner-checked resolution.
            store.clearPendingIncidentRequestId(pending.requestId, ownerUserId)
        }
        return result
    }

    /** Retries the persisted SOS verbatim, including its original location and idempotency key. */
    suspend fun retryPendingIncident(): Result<Incident> {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: return Result.failure(ApiException("Sign in with the original requester account to retry this saved SOS."))
        val pending = try {
            store.getPendingIncidentSubmission(ownerUserId)
        } catch (e: SessionStore.PendingIncidentConflictException) {
            return Result.failure(ApiException(e.message ?: "The saved SOS could not be restored safely."))
        } catch (e: Exception) {
            return Result.failure(ApiException("The saved SOS could not be restored safely. Please contact dispatch before creating another request."))
        } ?: return Result.failure(ApiException("There is no saved SOS to retry."))
        val request = runCatching {
            Gson().fromJson(pending.payloadJson, CreateIncidentRequest::class.java)
                .copy(clientRequestId = pending.requestId)
        }.getOrElse {
            return Result.failure(ApiException("The saved SOS payload is invalid. Do not create a replacement request; contact dispatch."))
        }
        val result = call { api.createIncident(request) }
        if (result.isSuccess) {
            store.clearPendingIncidentRequestId(pending.requestId, ownerUserId)
        }
        return result
    }

    suspend fun hasPendingIncident(): Boolean {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original requester account to check saved SOS status.")
        return try {
            store.getPendingIncidentSubmission(ownerUserId) != null
        } catch (e: SessionStore.PendingIncidentConflictException) {
            throw ApiException(e.message ?: "A saved SOS cannot be used by this requester account.")
        }
    }

    suspend fun discardPendingIncident(): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original requester account to discard its saved SOS.")
        val pending = store.getPendingIncidentSubmission(ownerUserId)
            ?: return@call Unit
        store.clearPendingIncidentRequestId(pending.requestId, ownerUserId)
    }

    suspend fun pendingRequesterMedia(): Result<SessionStore.PendingRequesterMedia?> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original requester account to restore pending request evidence.")
        store.getPendingRequesterMedia(ownerUserId)
    }

    suspend fun persistPendingRequesterMedia(
        incidentId: Long,
        attachments: List<SessionStore.PendingRequesterMediaFile>,
    ): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the original requester account before saving request evidence.")
        store.savePendingRequesterMedia(
            SessionStore.PendingRequesterMedia(incidentId, ownerUserId, attachments)
        )
    }

    suspend fun clearPendingRequesterMedia(incidentId: Long): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in with the original requester account to clear pending request evidence.")
        store.clearPendingRequesterMedia(incidentId, ownerUserId)
    }

    suspend fun saveRequesterDraft(
        type: IncidentType?,
        description: String,
        locationNotes: String,
    ): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the original requester account to save this draft.")
        store.saveRequesterDraft(
            SessionStore.RequesterDraft(
                ownerUserId = ownerUserId,
                type = type?.name,
                description = description.take(2_000),
                locationNotes = locationNotes.take(500),
            )
        )
    }

    suspend fun saveRequesterDraftField(
        field: SessionStore.RequesterDraftField,
        value: String,
    ): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the original requester account to save this draft.")
        if (field == SessionStore.RequesterDraftField.INCIDENT_TYPE && value.isNotBlank()) {
            require(IncidentType.entries.any { it.name == value }) { "Choose a valid emergency type." }
        }
        store.updateRequesterDraftField(ownerUserId, field, value)
    }

    suspend fun requesterDraft(): Result<SessionStore.RequesterDraft?> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the original requester account to restore this draft.")
        store.getRequesterDraft(ownerUserId)
    }

    suspend fun clearRequesterDraft(): Result<Unit> = call {
        val ownerUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            ?: throw ApiException("Sign in as the original requester account to clear this draft.")
        store.clearRequesterDraft(ownerUserId)
    }

    /** Dispatcher: advance the shared incident milestone. Field responders do not update this state. */
    suspend fun updateIncidentStatus(id: Long, status: IncidentStatus): Result<Incident> = call {
        api.updateIncidentStatus(id, UpdateStatusRequest(status))
    }

    suspend fun cancelMyIncident(id: Long): Result<Incident> = call {
        api.cancelMyIncident(id)
    }

    suspend fun updateMyIncident(
        incident: Incident,
        type: IncidentType,
        description: String?,
        locationNotes: String?,
        latitude: Double?,
        longitude: Double?,
        accuracyM: Float?,
        locationRecordedAt: String?,
        locationSource: String,
        confirmReview: Boolean,
    ): Result<Incident> = call {
        api.updateMyIncident(
            UpdateMyIncidentRequest(
                id = incident.id,
                type = type.name.lowercase(),
                description = description?.trim()?.take(2000)?.ifBlank { null },
                latitude = latitude,
                longitude = longitude,
                accuracyM = accuracyM,
                locationNotes = locationNotes?.trim()?.take(500)?.ifBlank { null },
                locationRecordedAt = locationRecordedAt,
                locationSource = locationSource,
                confirmReview = confirmReview,
            )
        )
    }

    suspend fun assignIncident(incidentId: Long, userIds: List<Long>): Result<Incident> = call {
        require(userIds.isNotEmpty() && userIds.size <= 5 && userIds.distinct().size == userIds.size) {
            "Select between 1 and 5 different field units."
        }
        api.assignIncidentTeam(incidentId, AssignIncidentTeamRequest(userIds))
    }

    suspend fun releaseIncidentAssignment(incidentId: Long, userId: Long): Result<Incident> = call {
        require(incidentId > 0 && userId > 0) { "Incident and field-unit IDs must be positive." }
        api.releaseIncidentAssignment(ReleaseIncidentAssignmentRpc(incidentId, userId))
    }

    /** Save the latest fix before network I/O; older unsent fixes are coalesced. */
    suspend fun cacheResponderLocation(ownerUserId: Long, incidentId: Long, fix: GeoFix): Result<String> {
        return try {
            val activeUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
            require(activeUserId == ownerUserId) { "The signed-in responder changed before the location could be queued." }
            Result.success(
                store.savePendingResponderLocation(
                    SessionStore.PendingResponderLocation(
                        clientEventId = java.util.UUID.randomUUID().toString(),
                        incidentId = incidentId,
                        ownerUserId = ownerUserId,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        accuracyM = fix.accuracyM,
                        capturedAtEpochMillis = fix.capturedAtEpochMillis,
                    )
                ).clientEventId
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    suspend fun clearPendingResponderLocation(clientEventId: String) {
        store.clearPendingResponderLocation(clientEventId)
    }

    suspend fun clearPendingResponderLocationForIncident(incidentId: Long) {
        store.clearPendingResponderLocationForIncident(incidentId)
    }

    /** Reserved for the explicit foreground tracking lifecycle; callers must gate this on en_route. */
    suspend fun recordResponderLocation(
        incidentId: Long,
        fix: GeoFix,
        clientEventId: String = java.util.UUID.randomUUID().toString(),
        expectedOwnerUserId: Long? = null,
    ): Result<Long> {
        suspend fun write(): Result<Long> = call {
            if (expectedOwnerUserId != null) {
                val activeUserId = (sessionState.value as? SessionState.LoggedIn)?.session?.user?.id
                if (activeUserId != expectedOwnerUserId) {
                    throw ApiException("The signed-in responder changed; location sharing must be resumed for the current account.")
                }
            }
            val request = ResponderLocationRequest(
                incidentId = incidentId,
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyM = fix.accuracyM,
                recordedAt = Instant.ofEpochMilli(fix.capturedAtEpochMillis).toString(),
            )
            val idempotentLocationApi = api as? TacResponderLocationApi
            if (idempotentLocationApi != null) {
                idempotentLocationApi.recordLocation(request, clientEventId)
            } else {
                api.recordLocation(request)
            }
        }

        val result = write()
        val failure = result.exceptionOrNull() as? ApiException
        if (failure?.httpCode == 422 && failure.message?.contains("too quickly", ignoreCase = true) == true) {
            // Retry the identical event after the server's 8-second write throttle.
            delay(8_500L)
            return write()
        }
        return result
    }

    // ---- internals ----

    private suspend fun startSession(response: AuthResponse) {
        sessionPublicationGate.transition {
            // Keep the previous bearer unavailable until the newly persisted session passes
            // the restore/MFA gate and publishes state plus token together.
            tokenHolder.value = null
            mutableSessionState.value = SessionState.Loading
            try {
                store.save(Session(response.token, response.user))
            } catch (cancelled: CancellationException) {
                mutableSessionState.value = SessionState.LoggedOut
                throw cancelled
            } catch (failure: Exception) {
                mutableSessionState.value = SessionState.LoggedOut
                throw failure
            }
        }
    }

    private suspend fun endSession() {
        sessionPublicationGate.transition {
            tokenHolder.value = null
            pendingMfaLogin = null
            mutableSessionState.value = SessionState.LoggedOut
            withContext(NonCancellable) { store.clear() }
        }
    }

    private suspend fun endSessionIfCurrent(checkedRevision: Long, expectedToken: String) {
        sessionPublicationGate.transitionIfCurrent(checkedRevision) {
            if (tokenHolder.value == expectedToken) {
                tokenHolder.value = null
                pendingMfaLogin = null
                mutableSessionState.value = SessionState.LoggedOut
                withContext(NonCancellable) { store.clear() }
            }
        }
    }

    private suspend fun <T> call(block: suspend () -> T): Result<T> {
        val checkedRevision = sessionPublicationGate.currentRevision()
        val tokenAtStart = tokenHolder.value
        return try {
            Result.success(withContext(Dispatchers.IO) { block() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            // An expired or revoked token sends the user back to the login screen.
            if (e.code() == 401 && !tokenAtStart.isNullOrBlank()) {
                endSessionIfCurrent(checkedRevision, tokenAtStart)
            }
            val retryAfterSeconds = if (e.code() == 429) {
                e.response()?.headers()?.get("Retry-After")
                    ?.toLongOrNull()
                    ?.coerceIn(1L, 900L)
                    ?.toInt()
            } else {
                null
            }
            Result.failure(ApiException(errorMessage(e), e.code(), retryAfterSeconds))
        } catch (e: UnsupportedMfaFactorException) {
            // Preserve the safe, typed failure so login and recovery screens can
            // explain that the account's configured MFA method is not supported.
            Result.failure(e)
        } catch (e: IOException) {
            Result.failure(ApiException("No connection. Check your network and try again."))
        } catch (e: EmailConfirmationRequiredException) {
            Result.failure(e)
        } catch (e: ApiException) {
            // Preserve deliberate, user-safe validation and feature-availability messages.
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            // Do not surface arbitrary parser/library exception text to the user.
            Result.failure(ApiException("Please check the information you entered and try again."))
        } catch (e: Exception) {
            // Unexpected exceptions may contain SQL, provider, or implementation details.
            Result.failure(ApiException("Something went wrong. Please try again."))
        }
    }

    private data class ErrorBody(val message: String?, val errors: Map<String, List<String>>?)

    /** Reads API validation messages without leaking raw PostgreSQL/PostgREST internals to the UI. */
    private fun errorMessage(e: HttpException): String {
        // Auth endpoints must not reveal whether an email address is registered.
        // Keep the response generic even when Supabase returns a more specific
        // provider message such as "User already registered".
        val authPath = e.response()?.raw()?.request?.url?.encodedPath.orEmpty()
        if (authPath.endsWith("/supabase/auth/login") || authPath.endsWith("/auth/v1/token")) {
            return signInHttpErrorMessage(e.code())
        }
        if (authPath.endsWith("/auth/v1/resend")) {
            val phoneChange = e.response()?.raw()?.request?.url?.queryParameter("type") == "phone_change"
            return if (e.code() == 429) {
                if (phoneChange) "Too many SMS requests. Wait before requesting another verification code."
                else "Too many confirmation email requests. Wait a moment before trying again."
            } else {
                if (phoneChange) "We couldn't send an SMS verification code. Check the number or try again later."
                else "We couldn't send a confirmation email right now. Check the address or try again later."
            }
        }
        if (authPath.endsWith("/auth/v1/verify")) {
            return when (e.code()) {
                400, 422 -> "That SMS code is invalid or expired. Request a new code and try again."
                429 -> "Too many verification attempts. Wait before trying again."
                else -> "The mobile number could not be verified right now. Try again later."
            }
        }
        if (authPath.endsWith("/auth/v1/user") && e.code() == 429) {
            return "Too many account changes were requested. Wait before trying again."
        }
        if (authPath.endsWith("/auth/v1/signup")) {
            return if (e.code() == 429) {
                "Too many sign-up attempts. Wait a moment and try again."
            } else {
                "We couldn't complete sign-up. Check your details or try again later."
            }
        }

        val raw = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
        val body = runCatching { raw?.let { Gson().fromJson(it, ErrorBody::class.java) } }.getOrNull()
        val message = body?.errors?.values?.firstOrNull()?.firstOrNull()
            ?: body?.message
            ?: "Request failed (HTTP ${e.code()})"
        val normalized = message.lowercase()
        val internalDatabaseError = listOf(
            "violates foreign key constraint",
            "violates check constraint",
            "violates unique constraint",
            "insert or update on table",
            "sql statement",
            "postgres",
            "postgrest",
            "pgrst",
            "permission denied for table",
            "relation public.",
            "function public.",
        ).any(normalized::contains)

        return if (internalDatabaseError) {
            "The server couldn't complete this request. Please try again. If this is an emergency, contact local emergency services directly."
        } else {
            message
        }
    }
}
