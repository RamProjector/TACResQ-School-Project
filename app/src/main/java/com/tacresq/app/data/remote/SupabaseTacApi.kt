package com.tacresq.app.data.remote

import com.google.gson.annotations.SerializedName
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.tacresq.app.AppConfig
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.ResponderLocation
import com.tacresq.app.data.model.User
import com.tacresq.app.data.model.UserNotification
import com.tacresq.app.data.model.IncidentMessage
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.Response
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Streaming
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Header
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Supabase sessions with Render-throttled password sign-in and optional authenticated Render RPC transport. */
class SupabaseTacApi private constructor(
    private val renderAuth: RenderAuthWire,
    private val auth: SupabaseAuthWire,
    private val rpc: SupabaseRpcWire,
    private val storage: SupabaseStorageWire,
    private val bridgeRpc: SupabaseBridgeRpcWire?,
    private val supabaseBaseUrl: String,
) : TacApi, TacResponderLocationApi, TacNotificationApi, TacPushApi, TacPresenceApi, TacChatApi, TacIncidentMediaApi, TacAssignmentHistoryApi, TacDeviceSecurityApi, TacPasswordRecoveryApi, TacMfaApi, TacAccountApi, TacOfflineMapApi {
    override suspend fun login(body: LoginRequest): AuthResponse {
        val session = renderAuth.login(body)
        val token = session.accessToken?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("The sign-in response did not contain a session.")
        val factors = auth.factors("Bearer $token")
        val availableFactors = (factors.totp.orEmpty() + factors.phone.orEmpty() + factors.all.orEmpty())
            .distinctBy { it.id }
        val verifiedTotpFactors = availableFactors.filter {
            it.factorType.equals("totp", ignoreCase = true) && it.status.equals("verified", ignoreCase = true)
        }
        val hasUnsupportedVerifiedFactor = availableFactors.any {
            it.status.equals("verified", ignoreCase = true) && !it.factorType.equals("totp", ignoreCase = true)
        }
        if (verifiedTotpFactors.isEmpty() && hasUnsupportedVerifiedFactor) {
            throw UnsupportedMfaFactorException("This account has a verified authenticator type that TACResQ Android cannot verify yet. Contact support before signing in.")
        }
        if (verifiedTotpFactors.isNotEmpty()) {
            val profile = if (bridgeRpc != null) {
                bridgeRpc.me(EmptyRpcBody(), "Bearer $token")
            } else {
                rpc.me("Bearer $token")
            }
            return AuthResponse(
                token = token,
                user = profile,
                mfaFactors = verifiedTotpFactors.map {
                    TotpFactor(it.id, it.status, it.factorType, it.friendlyName)
                },
            )
        }
        val profile = if (bridgeRpc != null) {
            bridgeRpc.me(EmptyRpcBody(), "Bearer $token")
        } else {
            rpc.me("Bearer $token")
        }
        return AuthResponse(token = token, user = profile)
    }

    override suspend fun downloadOfflineMapObject(path: String): Response<ResponseBody> {
        require(
            path == "tacloban/manifest.json" ||
                path.matches(Regex("^tacloban/[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}\\.[0-9]+/(tacloban-map\\.zip|valhalla_tiles\\.tar|valhalla-support\\.zip)$"))
        ) { "Offline map object path is invalid." }
        return storage.downloadOfflineMapObject(TacOfflineMapApi.STORAGE_BUCKET, path)
    }

    override suspend fun requestPasswordRecovery(email: String) {
        auth.recoverPassword(RecoveryEmailRequest(email), AppConfig.AUTH_REDIRECT_URL).use { }
    }

    override suspend fun verifyPasswordRecovery(tokenHash: String): PasswordRecoverySession {
        val session = auth.verifyRecovery(RecoveryVerifyRequest(tokenHash = tokenHash))
        val accessToken = session.accessToken?.takeIf(String::isNotBlank)
            ?: throw IOException("The recovery link did not establish a valid session.")
        val expiresInSeconds = session.expiresInSeconds ?: 3_600L
        if (expiresInSeconds !in 1L..86_400L) {
            throw IOException("The recovery session returned an invalid expiry.")
        }
        return PasswordRecoverySession(
            accessToken = accessToken,
            expiresInSeconds = expiresInSeconds,
        )
    }

    override suspend fun requestPhonePasswordRecovery(phone: String) {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        // Never create an account from the recovery screen.
        auth.requestPhoneOtp(PhoneOtpRequest(phone = normalized, createUser = false)).use { }
    }

    override suspend fun verifyPhonePasswordRecovery(
        phone: String,
        code: String,
    ): PhonePasswordRecoveryChallenge {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        require(code.matches(Regex("^[0-9]{6}$"))) {
            "Enter the six-digit SMS verification code."
        }
        val session = auth.verifyPhoneOtp(PhoneOtpVerifyRequest(normalized, code))
        val accessToken = session.accessToken?.takeIf(String::isNotBlank)
            ?: throw IOException("The SMS code could not establish a recovery session.")
        val user = auth.factors("Bearer $accessToken")
        if (user.authPhone != normalized || user.phoneConfirmedAt.isNullOrBlank() ||
            user.authUserId.isNullOrBlank()
        ) {
            // The OTP is not accepted as recovery proof unless it authenticates the
            // same, already-confirmed phone currently attached to the Supabase user.
            auth.logout("Bearer $accessToken")
            throw IOException("The recovery request could not be verified. Check the number and request a new code.")
        }
        val expiresIn = session.expiresInSeconds ?: 3_600L
        if (expiresIn !in 1L..86_400L) {
            auth.logout("Bearer $accessToken")
            throw IOException("The recovery session returned an invalid expiry.")
        }
        val verifiedFactors = (user.totp.orEmpty() + user.phone.orEmpty() + user.all.orEmpty())
            .distinctBy { it.id }
            .filter { it.status.equals("verified", ignoreCase = true) }
            .map { TotpFactor(it.id, it.status, it.factorType, it.friendlyName) }
        if (verifiedFactors.any { !it.factorType.equals("totp", ignoreCase = true) }) {
            // The recovery screen currently verifies TOTP only. Revoke the first-factor
            // session rather than leaving an unsupported AAL1 session alive.
            auth.logout("Bearer $accessToken")
            throw UnsupportedMfaFactorException(
                "This account has an MFA method this app cannot verify. Contact TACResQ support for recovery."
            )
        }
        return PhonePasswordRecoveryChallenge(
            recoverySession = PasswordRecoverySession(accessToken, expiresIn),
            mfaFactors = verifiedFactors,
        )
    }

    override suspend fun verifyPhonePasswordRecoveryMfa(
        accessToken: String,
        factorId: String,
        code: String,
    ): PasswordRecoverySession {
        require(accessToken.isNotBlank())
        require(factorId.matches(Regex("^[A-Za-z0-9-]{8,128}$")))
        require(code.matches(Regex("^[0-9]{6}$"))) {
            "Enter the six-digit code from your authenticator app."
        }
        val originalUser = auth.factors("Bearer $accessToken")
        val factor = originalUser.totp.orEmpty().firstOrNull {
            it.id == factorId && it.status.equals("verified", ignoreCase = true)
        } ?: throw IOException("Choose a verified authenticator linked to this account.")
        val challenge = auth.challengeFactor(factor.id, EmptyRpcBody(), "Bearer $accessToken")
        val challengeId = challenge.id?.takeIf(String::isNotBlank)
            ?: throw IOException("The authenticator challenge could not be created.")
        val session = auth.verifyFactor(
            factor.id,
            VerifyTotpRequest(challengeId, code),
            "Bearer $accessToken",
        )
        val elevatedToken = session.accessToken?.takeIf(String::isNotBlank)
            ?: throw IOException("Authenticator verification did not return an updated recovery session.")
        if (jwtAssuranceLevel(elevatedToken) != "aal2") {
            auth.logout("Bearer $elevatedToken")
            throw IOException("Authenticator verification did not elevate the recovery session to AAL2.")
        }
        val elevatedUser = auth.factors("Bearer $elevatedToken")
        if (elevatedUser.authUserId.isNullOrBlank() ||
            elevatedUser.authUserId != originalUser.authUserId ||
            elevatedUser.totp.orEmpty().none { it.id == factorId && it.status.equals("verified", ignoreCase = true) }
        ) {
            auth.logout("Bearer $elevatedToken")
            throw IOException("The authenticator response belongs to a different account. Request recovery again.")
        }
        val expiresIn = session.expiresInSeconds ?: 3_600L
        if (expiresIn !in 1L..86_400L) {
            auth.logout("Bearer $elevatedToken")
            throw IOException("The recovery session returned an invalid expiry.")
        }
        return PasswordRecoverySession(elevatedToken, expiresIn)
    }

    override suspend fun updatePassword(accessToken: String, password: String) {
        require(accessToken.isNotBlank())
        auth.updatePassword(UpdatePasswordRequest(password), "Bearer $accessToken").use { }
    }

    override suspend fun updateMyProfile(name: String, phone: String): User {
        val normalizedName = name.trim()
        require(normalizedName.isNotBlank() && normalizedName.length <= 120) {
            "Name must contain between 1 and 120 characters."
        }
        // p_phone remains for RPC compatibility; the server rejects any value
        // that differs from the currently projected profile phone.
        return rpc.updateMyProfile(UpdateMyProfileRpc(normalizedName, phone.trim()))
    }

    override suspend fun accountPhoneState(): AccountPhoneState {
        val current = auth.factors()
        return AccountPhoneState(
            phone = current.authPhone?.takeIf(String::isNotBlank),
            phoneConfirmedAt = current.phoneConfirmedAt?.takeIf(String::isNotBlank),
            pendingPhone = current.phoneChange?.takeIf(String::isNotBlank),
        )
    }

    override suspend fun requestPhoneChange(phone: String): String? {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        val response = auth.updatePhone(UpdateAuthPhoneRequest(normalized))
        return response.phoneChange?.takeIf(String::isNotBlank) ?: normalized
    }

    override suspend fun verifyPhoneChange(phone: String, code: String): AccountPhoneState {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        require(code.matches(Regex("^[0-9]{6}$"))) {
            "Enter the six-digit SMS verification code."
        }
        val originalAuthUserId = auth.factors().authUserId?.takeIf(String::isNotBlank)
            ?: throw IOException("Your signed-in account could not be confirmed. Sign in again before verifying this number.")
        val verifiedSession = auth.verifyPhoneChange(VerifyPhoneChangeRequest(normalized, code))
        val refreshedToken = verifiedSession.accessToken?.takeIf(String::isNotBlank)
            ?: throw IOException("Supabase verified the code without returning a refreshed session.")
        val current = auth.factors("Bearer $refreshedToken")
        if (current.authUserId != originalAuthUserId) {
            throw IOException("The verification response belongs to a different account. Your current app session was not replaced.")
        }
        val verified = AccountPhoneState(
            phone = current.authPhone?.takeIf(String::isNotBlank),
            phoneConfirmedAt = current.phoneConfirmedAt?.takeIf(String::isNotBlank),
            pendingPhone = current.phoneChange?.takeIf(String::isNotBlank),
            accessToken = refreshedToken,
        )
        if (verified.phone != normalized || verified.phoneConfirmedAt.isNullOrBlank()) {
            throw IOException("Supabase has not confirmed this mobile number yet. Refresh the status or try again.")
        }
        return verified
    }

    override suspend fun resendPhoneChange(phone: String) {
        val normalized = phone.trim()
        require(normalized.matches(Regex("^\\+63[89][0-9]{9}$"))) {
            "Enter a valid Philippine mobile number in international format."
        }
        auth.resendPhoneChange(ResendPhoneChangeRequest(normalized), "phone_change").use { }
    }

    override suspend fun requestEmailChange(email: String): String? {
        val normalized = email.trim().lowercase()
        require(
            normalized.length <= 254 &&
                Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(normalized)
        ) {
            "Enter a valid email address."
        }
        val response = auth.updateUser(UpdateAuthEmailRequest(normalized), AppConfig.AUTH_REDIRECT_URL)
        return response.newEmail?.takeIf(String::isNotBlank)
    }

    override suspend fun pendingEmailChange(): String? =
        auth.factors().newEmail?.takeIf(String::isNotBlank)

    override suspend fun requiresMfaForSession(accessToken: String): Boolean {
        require(accessToken.isNotBlank())
        val assuranceLevel = jwtAssuranceLevel(accessToken) ?: return true
        val response = auth.factors("Bearer $accessToken")
        val hasVerifiedFactor = (response.totp.orEmpty() + response.phone.orEmpty() + response.all.orEmpty())
            .distinctBy { it.id }
            .any { it.status.equals("verified", ignoreCase = true) }
        // Supabase documents aal2 -> aal1 as a stale JWT after MFA is disabled.
        // Without a refresh token in this app's persisted session, fail closed and
        // require a fresh sign-in when the last verified factor has disappeared.
        return when (assuranceLevel) {
            "aal1" -> hasVerifiedFactor
            "aal2" -> !hasVerifiedFactor
            else -> true
        }
    }

    private fun jwtAssuranceLevel(accessToken: String): String? {
        return try {
            val segments = accessToken.split(".")
            if (segments.size != 3) return null
            val payload = String(Base64.getUrlDecoder().decode(segments[1]), Charsets.UTF_8)
            val claims = JsonParser.parseString(payload).asJsonObject
            claims.get("aal")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString
                ?: "aal1"
        } catch (_: Exception) {
            // An unreadable saved token is not allowed to open the app; the repository clears it.
            null
        }
    }

    override suspend fun totpFactors(): List<TotpFactor> {
        val response = auth.factors()
        return (response.totp.orEmpty() + response.all.orEmpty())
            .distinctBy { it.id }
            .filter { it.factorType.equals("totp", ignoreCase = true) }
            .map { TotpFactor(it.id, it.status, it.factorType, it.friendlyName) }
    }

    override suspend fun enrollTotp(): TotpEnrollment {
        val response = auth.enrollFactor(EnrollTotpRequest())
        val factorId = response.id?.takeIf(String::isNotBlank)
            ?: throw IOException("The authenticator setup did not return a factor identifier.")
        val totp = response.totp
            ?: throw IOException("The authenticator setup did not return a TOTP secret.")
        val secret = totp.secret?.takeIf(String::isNotBlank)
            ?: throw IOException("The authenticator setup did not return a TOTP secret.")
        val uri = totp.uri?.takeIf(String::isNotBlank)
            ?: throw IOException("The authenticator setup did not return a provisioning URI.")
        return TotpEnrollment(factorId, secret, uri)
    }

    override suspend fun verifyTotpEnrollment(factorId: String, code: String): String =
        verifyTotpFactor(factorId, code)

    override suspend fun verifyLoginTotp(
        accessToken: String,
        factorId: String,
        code: String,
    ): AuthResponse {
        require(accessToken.isNotBlank())
        require(factorId.matches(Regex("^[A-Za-z0-9-]{8,128}$")))
        require(code.matches(Regex("^[0-9]{6}$"))) {
            "Enter the six-digit code from your authenticator app."
        }
        val challenge = auth.challengeFactor(factorId, EmptyRpcBody(), "Bearer $accessToken")
        val challengeId = challenge.id?.takeIf(String::isNotBlank)
            ?: throw IOException("The authenticator challenge could not be created.")
        val session = auth.verifyFactor(
            factorId,
            VerifyTotpRequest(challengeId, code),
            "Bearer $accessToken",
        )
        val elevatedToken = session.accessToken?.takeIf(String::isNotBlank)
            ?: throw IOException("Authenticator verification did not return an updated session.")
        if (jwtAssuranceLevel(elevatedToken) != "aal2") {
            throw IOException("Authenticator verification did not elevate the session to AAL2.")
        }
        val profile = if (bridgeRpc != null) {
            bridgeRpc.me(EmptyRpcBody(), "Bearer $elevatedToken")
        } else {
            rpc.me("Bearer $elevatedToken")
        }
        return AuthResponse(token = elevatedToken, user = profile)
    }

    override suspend fun disableTotp(factorId: String, code: String): String {
        val elevatedToken = verifyTotpFactor(factorId, code)
        auth.unenrollFactor(factorId, "Bearer $elevatedToken")
        return elevatedToken
    }

    override suspend fun cancelPendingTotp(factorId: String) {
        val factor = totpFactors().firstOrNull { it.id == factorId }
            ?: throw IOException("The pending authenticator setup could not be found.")
        if (factor.status.equals("verified", ignoreCase = true)) {
            throw IOException("A verified authenticator must be confirmed with its current code before removal.")
        }
        auth.unenrollFactor(factorId, null)
    }

    private suspend fun verifyTotpFactor(factorId: String, code: String): String {
        require(factorId.matches(Regex("^[A-Za-z0-9-]{8,128}$"))) {
            "The authenticator factor is invalid. Refresh the security settings and try again."
        }
        require(code.matches(Regex("^[0-9]{6}$"))) { "Enter the six-digit code from your authenticator app." }
        val challenge = auth.challengeFactor(factorId, EmptyRpcBody())
        val challengeId = challenge.id?.takeIf(String::isNotBlank)
            ?: throw IOException("The authenticator challenge could not be created.")
        val elevatedToken = auth.verifyFactor(factorId, VerifyTotpRequest(challengeId, code))
            .accessToken?.takeIf(String::isNotBlank)
            ?: throw IOException("Authenticator verification did not return an updated session.")
        if (jwtAssuranceLevel(elevatedToken) != "aal2") {
            throw IOException("Authenticator verification did not elevate the session to AAL2.")
        }
        return elevatedToken
    }

    override suspend fun register(body: RegisterRequest): AuthResponse = authenticate(emailConfirmationAllowed = true) {
        auth.signup(SignupBody(data = mapOf("name" to body.name, "phone" to body.phone, "role" to "requester"), email = body.email, password = body.password))
    }

    override suspend fun resendSignupConfirmation(email: String) {
        require(email.isNotBlank()) { "Enter your email address." }
        auth.resendSignupConfirmation(ResendSignupBody(email = email.trim())).use { }
    }

    private suspend fun authenticate(
        emailConfirmationAllowed: Boolean = false,
        request: suspend () -> SupabaseSession,
    ): AuthResponse {
        val result = request()
        val token = result.accessToken ?: if (emailConfirmationAllowed) {
            throw EmailConfirmationRequiredException()
        } else {
            throw IllegalStateException("The sign-in response did not contain a session.")
        }
        val profile = if (bridgeRpc != null) {
            bridgeRpc.me(EmptyRpcBody(), "Bearer $token")
        } else {
            rpc.me("Bearer $token")
        }
        return AuthResponse(token = token, user = profile)
    }

    override suspend fun logout() { auth.logout() }

    override suspend fun heartbeatResponderPresence() {
        rpc.responderPresenceHeartbeat(EmptyRpcBody())
    }

    override suspend fun endResponderPresence(accessToken: String) {
        if (accessToken.isNotBlank()) {
            rpc.responderPresenceEnd(EmptyRpcBody(), "Bearer $accessToken")
        }
    }

    override suspend fun logout(token: String?) {
        if (!token.isNullOrBlank()) auth.logout("Bearer $token")
    }
    override suspend fun me(): User =
        if (bridgeRpc != null) bridgeRpc.me(EmptyRpcBody()) else rpc.me()

    override suspend fun setDutyStatus(body: DutyStatusRequest): User {
        val request = DutyStatusRpc(body.dutyStatus.wireValue)
        return if (bridgeRpc != null) bridgeRpc.setDutyStatus(request) else rpc.setDutyStatus(request)
    }

    override suspend fun myIncidents(): List<Incident> =
        if (bridgeRpc != null) bridgeRpc.myIncidents(EmptyRpcBody()) else rpc.myIncidents(EmptyRpcBody())

    override suspend fun allIncidents(): List<Incident> =
        if (bridgeRpc != null) bridgeRpc.allIncidents(EmptyRpcBody()) else rpc.allIncidents(EmptyRpcBody())

    override suspend fun units(): List<User> =
        if (bridgeRpc != null) bridgeRpc.units(EmptyRpcBody()) else rpc.units(EmptyRpcBody())

    override suspend fun activeResponderLocations(): List<ResponderLocation> =
        if (bridgeRpc != null) bridgeRpc.activeResponderLocations(EmptyRpcBody()) else rpc.activeResponderLocations(EmptyRpcBody())
    override suspend fun createIncident(body: CreateIncidentRequest): Incident {
        val request = CreateIncidentV4Rpc(
            body.type.wireValue,
            body.description,
            body.latitude,
            body.longitude,
            body.accuracyM,
            body.locationNotes,
            body.locationRecordedAt,
            body.locationSource,
            body.clientRequestId,
        )
        return if (bridgeRpc != null) bridgeRpc.createIncidentV4(request) else rpc.createIncidentV4(request)
    }
    override suspend fun cancelMyIncident(id: Long): Incident {
        val request = CancelIncidentRpc(id)
        return if (bridgeRpc != null) bridgeRpc.cancelMyIncident(request) else rpc.cancelMyIncident(request)
    }
    override suspend fun updateMyIncident(body: UpdateMyIncidentRequest): Incident =
        if (bridgeRpc != null) bridgeRpc.updateMyIncident(body) else rpc.updateMyIncident(body)
    override suspend fun updateIncidentStatus(id: Long, body: UpdateStatusRequest): Incident {
        val request = UpdateIncidentRpc(id, body.status.wireValue)
        return if (bridgeRpc != null) bridgeRpc.updateIncidentStatus(request) else rpc.updateIncidentStatus(request)
    }

    override suspend fun assignIncident(id: Long, body: AssignIncidentRequest): Incident {
        val request = AssignIncidentRpc(id, body.userId)
        return if (bridgeRpc != null) bridgeRpc.assignIncident(request) else rpc.assignIncident(request)
    }

    override suspend fun assignIncidentTeam(id: Long, body: AssignIncidentTeamRequest): Incident {
        val request = AssignIncidentTeamRpc(id, body.userIds)
        return if (bridgeRpc != null) bridgeRpc.assignIncidentTeam(request) else rpc.assignIncidentTeam(request)
    }

    override suspend fun releaseIncidentAssignment(body: ReleaseIncidentAssignmentRpc): Incident {
        require(body.incidentId > 0 && body.userId > 0) { "Incident and field-unit IDs must be positive." }
        // This security-sensitive RPC is called directly with the authenticated Supabase session.
        return rpc.releaseIncidentAssignment(body)
    }

    override suspend fun claimIncident(id: Long): com.tacresq.app.data.model.ClaimIncidentResult {
        require(id > 0) { "Incident ID must be positive." }
        val request = ClaimIncidentRpc(id)
        return rpc.claimIncident(request)
    }

    override suspend fun claimableIncidents(): List<Incident> =
        rpc.claimableIncidents(EmptyRpcBody())

    override suspend fun setIncidentClaimable(id: Long, body: SetClaimableRequest): Incident {
        require(id > 0) { "Incident ID must be positive." }
        val request = SetIncidentClaimableRpc(id, body.claimable)
        return rpc.setIncidentClaimable(request)
    }

    override suspend fun recordLocation(body: ResponderLocationRequest): Long =
        recordLocation(body, java.util.UUID.randomUUID().toString())

    override suspend fun recordLocation(body: ResponderLocationRequest, clientEventId: String): Long {
        require(runCatching { java.util.UUID.fromString(clientEventId) }.isSuccess) {
            "Location event identifier must be a UUID."
        }
        val request = RecordLocationRpc(
            incidentId = body.incidentId,
            clientEventId = clientEventId,
            latitude = body.latitude,
            longitude = body.longitude,
            accuracyM = body.accuracyM,
            recordedAt = body.recordedAt,
        )
        // Emergency location writes go directly to Supabase; Render is not on this critical path.
        return rpc.recordLocation(request)
    }

    override suspend fun myDevices(limit: Int, offset: Int): MyDevicePage {
        require(limit in 1..50 && offset in 0..10000) { "Device page is outside the supported range." }
        return rpc.myDevices(DevicePageRpc(limit, offset))
    }

    override suspend fun myDeviceEvents(deviceId: String, limit: Int, offset: Int): MyDeviceEventPage {
        require(deviceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))) {
            "Device identifier must be a canonical UUID."
        }
        require(limit in 1..50 && offset in 0..10000) { "Device event page is outside the supported range." }
        return rpc.myDeviceEvents(DeviceEventsRpc(deviceId.lowercase(), limit, offset))
    }

    override suspend fun revokeMyDevice(deviceId: String, reason: String): DeviceRevocationResult {
        require(deviceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))) {
            "Device identifier must be a canonical UUID."
        }
        val normalized = reason.trim()
        require(normalized.length in 10..500) { "Reason must contain 10 to 500 characters." }
        val result = rpc.revokeMyDevice(RevokeDeviceRpc(deviceId.lowercase(), normalized))
        require(result.trustStatus == "revoked" && !result.authSessionsTerminated) {
            "The server did not confirm registry-only revocation."
        }
        return result
    }

    override suspend fun recoverLostDevices(reason: String): DeviceRecoveryResult {
        val normalized = reason.trim()
        require(normalized.length in 10..500) { "Recovery reason must contain 10 to 500 characters." }
        val result = rpc.recoverLostDevices(RecoverDevicesRpc(normalized))
        require(!result.authSessionsTerminated && result.emergencyAccessPreserved) {
            "The server did not confirm the safe lost-device recovery contract."
        }
        return result
    }

    override suspend fun myNotifications(limit: Int): List<UserNotification> {
        require(limit in 1..100) { "Notification page size must be between 1 and 100." }
        // The current Render bridge allowlist has no notification routes yet. Use the
        // authenticated Supabase RPC directly; the same stored session token is applied.
        return rpc.myNotifications(NotificationsLimitRpc(limit))
    }

    override suspend fun myUnreadNotificationsPage(
        limit: Int,
        beforeCreatedAt: String?,
        beforeId: Long?,
    ): List<UserNotification> {
        require(limit in 1..100) { "Notification page size must be between 1 and 100." }
        require((beforeCreatedAt == null) == (beforeId == null)) { "Notification cursor is incomplete." }
        require(beforeCreatedAt?.isNotBlank() != false && (beforeId == null || beforeId > 0)) {
            "Notification cursor is invalid."
        }
        return rpc.myUnreadNotificationsPage(
            UnreadNotificationsPageRpc(limit, beforeCreatedAt, beforeId)
        )
    }

    override suspend fun acknowledgeEmergencyNotification(notificationId: Long): Boolean {
        require(notificationId > 0) { "Notification ID must be positive." }
        return rpc.acknowledgeEmergencyNotification(NotificationByIdRpc(notificationId))
    }

    override suspend fun myUnacknowledgedEmergencyAlertsPage(
        limit: Int,
        beforeCreatedAt: String?,
        beforeId: Long?,
    ): List<UserNotification> {
        require(limit in 1..100) { "Emergency alert page size must be between 1 and 100." }
        require((beforeCreatedAt == null) == (beforeId == null)) { "Emergency alert cursor is incomplete." }
        require(beforeCreatedAt?.isNotBlank() != false && (beforeId == null || beforeId > 0)) {
            "Emergency alert cursor is invalid."
        }
        return rpc.myUnacknowledgedEmergencyAlertsPage(
            UnreadNotificationsPageRpc(limit, beforeCreatedAt, beforeId)
        )
    }

    override suspend fun myNotification(notificationId: Long): UserNotification? {
        require(notificationId > 0) { "Notification ID must be positive." }
        return rpc.myNotification(NotificationByIdRpc(notificationId))
    }

    override suspend fun markNotificationRead(notificationId: Long): Boolean {
        require(notificationId > 0) { "Notification ID must be positive." }
        return rpc.markNotificationRead(MarkNotificationReadRpc(notificationId))
    }

    override suspend fun acknowledgeRealtimeNotification(notificationId: Long, token: String): Boolean {
        require(notificationId > 0) { "Notification ID must be positive." }
        require(token.length in 20..4096) { "FCM token is invalid." }
        return rpc.acknowledgeRealtimeNotification(RealtimeNotificationAckRpc(notificationId, token))
    }
    override suspend fun registerFcmToken(token: String) {
        require(token.length in 20..4096) { "FCM token is invalid." }
        rpc.registerFcmToken(FcmTokenRpc(token))
    }
    override suspend fun unregisterFcmToken(token: String) {
        require(token.length in 20..4096) { "FCM token is invalid." }
        rpc.unregisterFcmToken(FcmTokenRpc(token))
    }

    override suspend fun incidentAssignmentHistory(incidentId: Long, limit: Int): List<AssignmentHistoryEvent> {
        require(incidentId > 0) { "Incident ID must be positive." }
        require(limit in 1..100) { "Assignment history page size must be between 1 and 100." }
        // Read the RLS-protected event table directly. This endpoint is intentionally
        // not added to the optional Render bridge until its authorization contract exists.
        return rpc.incidentAssignmentHistory(
            columns = "id,incident_id,user_id,event_type,actor_user_id,source,assignment_status,incident_status,occurred_at",
            incidentIdFilter = "eq.$incidentId",
            order = "occurred_at.desc,id.desc",
            limit = limit,
        )
    }

    override suspend fun myIncidentMessages(incidentId: Long, limit: Int, beforeId: Long?): List<IncidentMessage> {
        require(incidentId > 0) { "Incident ID must be positive." }
        require(limit in 1..100) { "Message page size must be between 1 and 100." }
        require(beforeId == null || beforeId > 0) { "Message cursor must be positive." }
        return rpc.myIncidentMessages(IncidentMessagesRpc(incidentId, limit, beforeId))
    }

    override suspend fun sendIncidentMessage(incidentId: Long, message: String, clientMessageId: String): IncidentMessage {
        require(incidentId > 0) { "Incident ID must be positive." }
        val normalized = message.trim()
        require(normalized.length in 1..2000) { "Message must contain 1 to 2000 characters." }
        java.util.UUID.fromString(clientMessageId)
        return rpc.sendIncidentMessage(SendIncidentMessageRpc(incidentId, normalized, clientMessageId))
    }

    override suspend fun sendIncidentImageMessage(
        incidentId: Long,
        senderId: Long,
        message: String,
        clientMessageId: String,
        mimeType: String,
        imageBytes: ByteArray,
    ): IncidentMessage {
        require(incidentId > 0 && senderId > 0) { "A valid incident and sender are required." }
        val normalized = message.trim()
        require(normalized.length <= 2000) { "Image caption must be 2000 characters or fewer." }
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "Unsupported image type." }
        require(imageBytes.isNotEmpty() && imageBytes.size <= 5 * 1024 * 1024) { "Images must be 5 MB or smaller." }
        val messageId = java.util.UUID.fromString(clientMessageId).toString()
        val extension = when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            else -> "webp"
        }
        // The server derives the profile identity and deterministic object path.
        // The client-supplied senderId is retained only as a consistency check.
        val expectedPath = "$incidentId/$senderId/$messageId.$extension"
        val reservation = rpc.reserveIncidentImageUpload(
            ReserveIncidentImageUploadRpc(
                incidentId = incidentId,
                mimeType = mimeType,
                sizeBytes = imageBytes.size.toLong(),
                clientMessageId = messageId,
            )
        )
        val path = reservation.objectPath
        require(path == expectedPath) { "Server returned an unexpected incident attachment path." }

        if (!reservation.consumed) {
            try {
                storage.upload(
                    bucket = "incident-chat-attachments",
                    path = path,
                    contentType = mimeType,
                    body = imageBytes.toRequestBody(mimeType.toMediaType()),
                ).close()
            } catch (failure: retrofit2.HttpException) {
                // A retry after an ambiguous upload response reuses the same reservation/path.
                // HTTP 409 is not proof that the stored bytes match; finalization verifies metadata.
                if (failure.code() != 409) throw failure
            }
        }
        return rpc.sendIncidentImageMessage(
            SendIncidentImageMessageRpc(incidentId, normalized, path, mimeType, imageBytes.size.toLong(), messageId)
        )
    }

    override suspend fun uploadIncidentMedia(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: RequestBody,
    ): IncidentMediaAttachment {
        require(incidentId > 0) { "A valid incident is required." }
        val uploadId = java.util.UUID.fromString(clientUploadId).toString()
        val maxBytes = when (mimeType) {
            "image/jpeg", "image/png", "image/webp" -> 10L * 1024L * 1024L
            "video/mp4", "video/webm" -> 50L * 1024L * 1024L
            else -> throw IllegalArgumentException("Only JPEG, PNG, WebP, MP4, and WebM files are supported.")
        }
        require(sizeBytes in 1..maxBytes) {
            if (mimeType.startsWith("image/")) "Images must be 10 MiB or smaller."
            else "Videos must be 50 MiB or smaller."
        }
        val bodyLength = body.contentLength()
        require(bodyLength < 0L || bodyLength == sizeBytes) {
            "Selected media size changed before upload. Select the file again."
        }
        val reservation = rpc.reserveIncidentMediaUpload(
            ReserveIncidentMediaUploadRpc(incidentId, uploadId, mimeType, sizeBytes),
        )
        val extension = when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            else -> "webm"
        }
        require(reservation.objectPath.substringBefore('/') == incidentId.toString() &&
            reservation.objectPath.matches(Regex("^[1-9][0-9]*/[1-9][0-9]*/[0-9a-fA-F-]{36}\\.(jpg|png|webp|mp4|webm)$")) &&
            reservation.objectPath.endsWith("/$uploadId.$extension")) {
            "Server returned an invalid incident media object path."
        }
        if (!reservation.consumed) {
            try {
                storage.upload(
                    bucket = "incident-request-media",
                    path = reservation.objectPath,
                    contentType = mimeType,
                    body = body,
                ).close()
            } catch (failure: retrofit2.HttpException) {
                // A conflict is ambiguous: finalization verifies the stored object
                // against the reservation before it can become visible as an attachment.
                if (failure.code() != 409) throw failure
            }
        }
        return rpc.finalizeIncidentMediaUpload(FinalizeIncidentMediaUploadRpc(reservation.reservationId))
    }

    override suspend fun uploadIncidentMediaEdit(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: RequestBody,
        replacesAttachmentId: String?,
    ): IncidentMediaAttachment {
        require(incidentId > 0) { "A valid incident is required." }
        val uploadId = java.util.UUID.fromString(clientUploadId).toString()
        val maxBytes = when (mimeType) {
            "image/jpeg", "image/png", "image/webp" -> 10L * 1024L * 1024L
            "video/mp4", "video/webm" -> 50L * 1024L * 1024L
            else -> throw IllegalArgumentException("Only JPEG, PNG, WebP, MP4, and WebM files are supported.")
        }
        require(sizeBytes in 1..maxBytes) {
            if (mimeType.startsWith("image/")) "Images must be 10 MiB or smaller."
            else "Videos must be 50 MiB or smaller."
        }
        val bodyLength = body.contentLength()
        require(bodyLength < 0L || bodyLength == sizeBytes) {
            "Selected media size changed before upload. Select the file again."
        }
        val reservation = rpc.reserveIncidentMediaEditUpload(
            ReserveIncidentMediaEditUploadRpc(
                incidentId, uploadId, mimeType, sizeBytes, replacesAttachmentId,
            ),
        )
        val extension = when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            else -> "webm"
        }
        require(
            reservation.objectPath.substringBefore('/') == incidentId.toString() &&
                reservation.objectPath.matches(Regex("^[1-9][0-9]*/[1-9][0-9]*/[0-9a-fA-F-]{36}\\.(jpg|png|webp|mp4|webm)$")) &&
                reservation.objectPath.endsWith("/$uploadId.$extension")
        ) {
            "Server returned an invalid incident media edit path."
        }
        if (!reservation.consumed) {
            try {
                storage.upload(
                    bucket = "incident-request-media",
                    path = reservation.objectPath,
                    contentType = mimeType,
                    body = body,
                ).close()
            } catch (failure: retrofit2.HttpException) {
                // An HTTP conflict is ambiguous; finalization verifies the stored object metadata.
                if (failure.code() != 409) throw failure
            }
        }
        return rpc.finalizeIncidentMediaEditUpload(
            FinalizeIncidentMediaUploadRpc(reservation.reservationId),
        )
    }

    override suspend fun removeIncidentMediaAttachment(attachmentId: String): Boolean {
        require(java.util.UUID.fromString(attachmentId).toString() == attachmentId.lowercase()) {
            "Attachment identifier is invalid."
        }
        return rpc.removeIncidentMediaAttachment(RemoveIncidentMediaAttachmentRpc(attachmentId))
    }

    override suspend fun listIncidentMedia(incidentId: Long): List<IncidentMediaAttachment> {
        require(incidentId > 0) { "A valid incident is required." }
        return rpc.incidentMediaAttachments(
            columns = "attachment_id,incident_id,uploaded_by,storage_path,media_kind,mime_type,size_bytes,uploaded_at",
            incidentIdFilter = "eq.$incidentId",
            removedAtFilter = "is.null",
            order = "uploaded_at.asc,attachment_id.asc",
        )
    }

    override suspend fun createSignedIncidentMediaUrl(path: String): String {
        require(path.matches(Regex("^[1-9][0-9]*/[1-9][0-9]*/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}\\.(mp4|webm)$"))) {
            "Incident video path is invalid."
        }
        // Storage signs the object only after applying the caller's authenticated
        // Storage SELECT policy. The private bucket is never made public.
        val signedPath = storage.createSignedUrl(
            "incident-request-media",
            path,
            CreateSignedIncidentMediaUrlRequest(expiresIn = 900),
        ).signedUrl.trim()
        if (signedPath.isBlank()) throw IOException("Incident video playback URL was empty.")
        if (signedPath.startsWith("https://") || signedPath.startsWith("http://")) {
            val expectedBase = supabaseBaseUrl.trimEnd('/') + "/"
            if (!signedPath.startsWith(expectedBase)) {
                throw IOException("Incident video playback URL did not match the configured Storage host.")
            }
            return signedPath
        }
        val storagePath = when {
            signedPath.startsWith("/storage/v1/") -> signedPath
            signedPath.startsWith("/object/") -> "/storage/v1" + signedPath
            signedPath.startsWith("storage/v1/") -> "/" + signedPath
            else -> "/storage/v1/" + signedPath.removePrefix("/")
        }
        return supabaseBaseUrl.trimEnd('/') + storagePath
    }

    override suspend fun downloadIncidentMedia(path: String): ByteArray {
        require(path.matches(Regex("^[1-9][0-9]*/[1-9][0-9]*/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}\\.(jpg|png|webp|mp4|webm)$"))) {
            "Incident media path is invalid."
        }
        val maxDownloadBytes = 50L * 1024L * 1024L
        val body = storage.download("incident-request-media", path)
        return body.use { response ->
            val declaredLength = response.contentLength()
            if (declaredLength > maxDownloadBytes) {
                throw IOException("Incident media exceeds the supported download size.")
            }
            response.byteStream().use { input ->
                val initialCapacity = if (declaredLength in 1..maxDownloadBytes) {
                    declaredLength.toInt()
                } else {
                    32 * 1024
                }
                java.io.ByteArrayOutputStream(initialCapacity).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalBytes = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > maxDownloadBytes) {
                            throw IOException("Incident media exceeds the supported download size.")
                        }
                        output.write(buffer, 0, count)
                    }
                    if (totalBytes == 0L) {
                        throw IOException("Incident media download was empty.")
                    }
                    output.toByteArray()
                }
            }
        }
    }

    override suspend fun downloadIncidentImage(path: String): ByteArray {
        require(path.matches(Regex("^[1-9][0-9]*/[1-9][0-9]*/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}\\.(jpg|png|webp)$"))) {
            "Image attachment path is invalid."
        }
        val result = storage.downloadAuthorized(DownloadIncidentChatAttachmentRequest(path))
        if (!result.isSuccessful) {
            result.errorBody()?.close()
            throw IOException("Image attachment could not be downloaded.")
        }
        val responseBody = result.body()
            ?: throw IOException("Image attachment response was empty.")
        val bytes = responseBody.use { it.bytes() }
        val expectedDigest = result.headers()["X-TACResQ-Content-SHA256"]
        if (!hasMatchingAttachmentSha256(bytes, expectedDigest)) {
            throw IOException("Image attachment integrity verification failed.")
        }
        return bytes
    }

    companion object {
        fun create(tokenProvider: () -> String?, useRenderBridge: Boolean = false): TacApi =
            createInternal(tokenProvider, useRenderBridge, AppConfig.SUPABASE_URL, AppConfig.BASE_URL)

        internal fun createForTesting(
            tokenProvider: () -> String?,
            baseUrl: String,
            useRenderBridge: Boolean = false,
        ): TacApi = createInternal(
            tokenProvider,
            useRenderBridge = useRenderBridge,
            baseUrl = baseUrl,
            renderBaseUrl = baseUrl,
        )

        private fun createInternal(
            tokenProvider: () -> String?,
            useRenderBridge: Boolean,
            baseUrl: String,
            renderBaseUrl: String,
        ): TacApi {
            val logging = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
            val common = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("apikey", AppConfig.SUPABASE_PUBLISHABLE_KEY)
                        .header("Accept", "application/json")
                    chain.proceed(withStoredSessionAuthorization(request.build(), tokenProvider))
                }
                .addInterceptor(TraceparentInterceptor())
                .addInterceptor(logging)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            val gson = GsonBuilder().serializeNulls().create()
            val retrofit = Retrofit.Builder()
                .baseUrl(baseUrl.trimEnd('/') + "/")
                .client(common)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
            // Media can be up to 50 MiB. Keep ordinary RPC deadlines short, but give
            // private Storage uploads/downloads enough time on slower mobile networks.
            val storageClient = common.newBuilder()
                .readTimeout(5, TimeUnit.MINUTES)
                .writeTimeout(5, TimeUnit.MINUTES)
                .callTimeout(10, TimeUnit.MINUTES)
                .build()
            val storageRetrofit = Retrofit.Builder()
                .baseUrl(baseUrl.trimEnd('/') + "/")
                .client(storageClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
            val renderAuthClient = OkHttpClient.Builder()
                .addInterceptor(TraceparentInterceptor())
                .addInterceptor(logging)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
            val renderAuthRetrofit = Retrofit.Builder()
                .baseUrl(renderBaseUrl.trimEnd('/') + "/")
                .client(renderAuthClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
            val renderAuth = renderAuthRetrofit.create(RenderAuthWire::class.java)
            val bridgeRpc = if (useRenderBridge) {
                val bridgeClient = OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val original = chain.request()
                        val request = original.newBuilder()
                            .header("Accept", "application/json")
                        if (original.header("Authorization").isNullOrBlank()) {
                            tokenProvider()?.takeIf(String::isNotBlank)
                                ?.let { request.header("Authorization", "Bearer $it") }
                        }
                        chain.proceed(request.build())
                    }
                    .addInterceptor(TraceparentInterceptor())
                    .addInterceptor(logging)
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .build()
                Retrofit.Builder()
                    .baseUrl(renderBaseUrl.trimEnd('/') + "/")
                    .client(bridgeClient)
                    .addConverterFactory(GsonConverterFactory.create(gson))
                    .build()
                    .create(SupabaseBridgeRpcWire::class.java)
            } else null
            return SupabaseTacApi(
                renderAuth,
                retrofit.create(SupabaseAuthWire::class.java),
                retrofit.create(SupabaseRpcWire::class.java),
                storageRetrofit.create(SupabaseStorageWire::class.java),
                bridgeRpc,
                baseUrl,
            )
        }
    }
}

/**
 * Preserve an explicit token from a just-completed login/signup before consulting
 * the persisted session provider. This prevents an older cached token from
 * overriding the fresh token used to load the authenticated profile.
 */
internal fun withStoredSessionAuthorization(
    original: Request,
    tokenProvider: () -> String?,
): Request {
    if (!original.header("Authorization").isNullOrBlank()) return original
    val token = tokenProvider()?.takeIf { it.isNotBlank() } ?: return original
    return original.newBuilder().header("Authorization", "Bearer $token").build()
}

private interface RenderAuthWire {
    @Headers("Accept: application/json", "Cache-Control: no-store")
    @POST("supabase/auth/login")
    suspend fun login(@Body body: LoginRequest): SupabaseSession
}

private interface SupabaseAuthWire {
    @GET("auth/v1/user")
    suspend fun factors(@Header("Authorization") authorization: String? = null): SupabaseMfaFactors

    @POST("auth/v1/factors")
    suspend fun enrollFactor(@Body body: EnrollTotpRequest): SupabaseMfaEnrollment

    @POST("auth/v1/factors/{factor_id}/challenge")
    suspend fun challengeFactor(
        @Path("factor_id") factorId: String,
        @Body body: EmptyRpcBody,
        @Header("Authorization") authorization: String? = null,
    ): SupabaseMfaChallenge

    @POST("auth/v1/factors/{factor_id}/verify")
    suspend fun verifyFactor(
        @Path("factor_id") factorId: String,
        @Body body: VerifyTotpRequest,
        @Header("Authorization") authorization: String? = null,
    ): SupabaseSession

    @DELETE("auth/v1/factors/{factor_id}")
    suspend fun unenrollFactor(
        @Path("factor_id") factorId: String,
        @Header("Authorization") authorization: String? = null,
    )

    @POST("auth/v1/recover")
    suspend fun recoverPassword(
        @Body body: RecoveryEmailRequest,
        @Query("redirect_to") redirectTo: String,
    ): ResponseBody

    @POST("auth/v1/otp")
    suspend fun requestPhoneOtp(@Body body: PhoneOtpRequest): ResponseBody

    @POST("auth/v1/verify")
    suspend fun verifyPhoneOtp(@Body body: PhoneOtpVerifyRequest): SupabaseSession

    @POST("auth/v1/verify")
    suspend fun verifyRecovery(@Body body: RecoveryVerifyRequest): SupabaseSession

    @PUT("auth/v1/user")
    suspend fun updatePassword(
        @Body body: UpdatePasswordRequest,
        @Header("Authorization") authorization: String,
    ): ResponseBody

    @PUT("auth/v1/user")
    suspend fun updateUser(
        @Body body: UpdateAuthEmailRequest,
        @Query("redirect_to") redirectTo: String,
    ): AuthEmailChangeResponse

    @PUT("auth/v1/user")
    suspend fun updatePhone(@Body body: UpdateAuthPhoneRequest): AuthPhoneChangeResponse

    @POST("auth/v1/verify")
    suspend fun verifyPhoneChange(@Body body: VerifyPhoneChangeRequest): SupabaseSession

    @POST("auth/v1/resend")
    suspend fun resendPhoneChange(
        @Body body: ResendPhoneChangeRequest,
        @Query("type") type: String = "phone_change",
    ): ResponseBody

    @POST("auth/v1/signup")
    suspend fun signup(
        @Body body: SignupBody,
        @Query("redirect_to") redirectTo: String = AppConfig.AUTH_REDIRECT_URL,
    ): SupabaseSession

    @POST("auth/v1/resend")
    suspend fun resendSignupConfirmation(
        @Body body: ResendSignupBody,
        @Query("type") type: String = "signup",
        @Query("redirect_to") redirectTo: String = AppConfig.AUTH_REDIRECT_URL,
    ): ResponseBody

    @POST("auth/v1/logout")
    suspend fun logout(@Header("Authorization") authorization: String? = null, @Query("scope") scope: String = "local")
}

/**
 * Render transport for the full current application data-RPC surface. It is only
 * enabled in opt-in Supabase debug builds; release remains on direct Supabase until
 * live authenticated QA and a separately approved cutover.
 */
private interface SupabaseBridgeRpcWire {
    @POST("bridge/rpc/api_me")
    suspend fun me(@Body body: EmptyRpcBody, @Header("Authorization") authorization: String? = null): User

    @POST("bridge/rpc/api_set_duty_status")
    suspend fun setDutyStatus(@Body body: DutyStatusRpc): User

    @POST("bridge/rpc/api_my_incidents")
    suspend fun myIncidents(@Body body: EmptyRpcBody): List<Incident>

    @POST("bridge/rpc/api_all_incidents")
    suspend fun allIncidents(@Body body: EmptyRpcBody): List<Incident>

    @POST("bridge/rpc/api_active_responder_locations")
    suspend fun activeResponderLocations(@Body body: EmptyRpcBody): List<ResponderLocation>

    @POST("bridge/rpc/api_update_incident_status")
    suspend fun updateIncidentStatus(@Body body: UpdateIncidentRpc): Incident

    @POST("bridge/rpc/api_assign_incident")
    suspend fun assignIncident(@Body body: AssignIncidentRpc): Incident

    @POST("bridge/rpc/api_assign_incident_team")
    suspend fun assignIncidentTeam(@Body body: AssignIncidentTeamRpc): Incident

    @POST("bridge/rpc/api_units")
    suspend fun units(@Body body: EmptyRpcBody): List<User>

    @POST("bridge/rpc/api_create_incident_v4")
    suspend fun createIncidentV4(@Body body: CreateIncidentV4Rpc): Incident

    @POST("bridge/rpc/api_cancel_my_incident")
    suspend fun cancelMyIncident(@Body body: CancelIncidentRpc): Incident

    @POST("bridge/rpc/api_update_my_incident")
    suspend fun updateMyIncident(@Body body: UpdateMyIncidentRequest): Incident
}

private interface SupabaseRpcWire {
    @GET("rest/v1/incident_assignment_events")
    suspend fun incidentAssignmentHistory(
        @Query("select") columns: String,
        @Query("incident_id") incidentIdFilter: String,
        @Query("order") order: String,
        @Query("limit") limit: Int,
    ): List<AssignmentHistoryEvent>


    @POST("rest/v1/rpc/api_reserve_incident_media_upload")
    suspend fun reserveIncidentMediaUpload(
        @Body body: ReserveIncidentMediaUploadRpc,
    ): IncidentMediaUploadReservation

    @POST("rest/v1/rpc/api_finalize_incident_media_upload")
    suspend fun finalizeIncidentMediaUpload(
        @Body body: FinalizeIncidentMediaUploadRpc,
    ): IncidentMediaAttachment

    @POST("rest/v1/rpc/api_reserve_incident_media_edit_upload")
    suspend fun reserveIncidentMediaEditUpload(
        @Body body: ReserveIncidentMediaEditUploadRpc,
    ): IncidentMediaUploadReservation

    @POST("rest/v1/rpc/api_finalize_incident_media_edit_upload")
    suspend fun finalizeIncidentMediaEditUpload(
        @Body body: FinalizeIncidentMediaUploadRpc,
    ): IncidentMediaAttachment

    @POST("rest/v1/rpc/api_remove_incident_media_attachment")
    suspend fun removeIncidentMediaAttachment(
        @Body body: RemoveIncidentMediaAttachmentRpc,
    ): Boolean

    @GET("rest/v1/incident_media_attachments")
    suspend fun incidentMediaAttachments(
        @Query("select") columns: String,
        @Query("incident_id") incidentIdFilter: String,
        @Query("removed_at") removedAtFilter: String,
        @Query("order") order: String,
    ): List<IncidentMediaAttachment>

    @POST("rest/v1/rpc/api_responder_presence_heartbeat")
    suspend fun responderPresenceHeartbeat(@Body body: EmptyRpcBody)

    @POST("rest/v1/rpc/api_responder_presence_end")
    suspend fun responderPresenceEnd(
        @Body body: EmptyRpcBody,
        @Header("Authorization") authorization: String,
    )

    @POST("rest/v1/rpc/api_me")
    suspend fun me(@Header("Authorization") authorization: String? = null, @Body body: EmptyRpcBody = EmptyRpcBody()): User

    @POST("rest/v1/rpc/api_update_my_profile")
    suspend fun updateMyProfile(@Body body: UpdateMyProfileRpc): User

    @POST("rest/v1/rpc/api_set_duty_status")
    suspend fun setDutyStatus(@Body body: DutyStatusRpc): User

    @POST("rest/v1/rpc/api_my_incidents")
    suspend fun myIncidents(@Body body: EmptyRpcBody): List<Incident>

    @POST("rest/v1/rpc/api_all_incidents")
    suspend fun allIncidents(@Body body: EmptyRpcBody): List<Incident>

    @POST("rest/v1/rpc/api_units")
    suspend fun units(@Body body: EmptyRpcBody): List<User>

    @POST("rest/v1/rpc/api_active_responder_locations")
    suspend fun activeResponderLocations(@Body body: EmptyRpcBody): List<ResponderLocation>

    @POST("rest/v1/rpc/api_create_incident_v4")
    suspend fun createIncidentV4(@Body body: CreateIncidentV4Rpc): Incident

    @POST("rest/v1/rpc/api_cancel_my_incident")
    suspend fun cancelMyIncident(@Body body: CancelIncidentRpc): Incident

    @POST("rest/v1/rpc/api_update_my_incident")
    suspend fun updateMyIncident(@Body body: UpdateMyIncidentRequest): Incident

    @POST("rest/v1/rpc/api_update_incident_status")
    suspend fun updateIncidentStatus(@Body body: UpdateIncidentRpc): Incident

    @POST("rest/v1/rpc/api_assign_incident")
    suspend fun assignIncident(@Body body: AssignIncidentRpc): Incident

    @POST("rest/v1/rpc/api_assign_incident_team")
    suspend fun assignIncidentTeam(@Body body: AssignIncidentTeamRpc): Incident

    @POST("rest/v1/rpc/api_release_incident_assignment")
    suspend fun releaseIncidentAssignment(@Body body: ReleaseIncidentAssignmentRpc): Incident

    @POST("rest/v1/rpc/api_claim_incident")
    suspend fun claimIncident(@Body body: ClaimIncidentRpc): com.tacresq.app.data.model.ClaimIncidentResult

    @POST("rest/v1/rpc/api_claimable_incidents")
    suspend fun claimableIncidents(@Body body: EmptyRpcBody): List<Incident>

    @POST("rest/v1/rpc/api_set_incident_claimable")
    suspend fun setIncidentClaimable(@Body body: SetIncidentClaimableRpc): Incident

    @POST("rest/v1/rpc/api_record_location_v3")
    suspend fun recordLocation(@Body body: RecordLocationRpc): Long

    @POST("rest/v1/rpc/device_security_my_list_devices")
    suspend fun myDevices(@Body body: DevicePageRpc): MyDevicePage

    @POST("rest/v1/rpc/device_security_my_list_events")
    suspend fun myDeviceEvents(@Body body: DeviceEventsRpc): MyDeviceEventPage

    @POST("rest/v1/rpc/device_security_my_revoke_device")
    suspend fun revokeMyDevice(@Body body: RevokeDeviceRpc): DeviceRevocationResult

    @POST("rest/v1/rpc/device_security_revoke_all_my_devices")
    suspend fun recoverLostDevices(@Body body: RecoverDevicesRpc): DeviceRecoveryResult

    @POST("rest/v1/rpc/api_my_notifications")
    suspend fun myNotifications(@Body body: NotificationsLimitRpc): List<UserNotification>

    @POST("rest/v1/rpc/api_my_unread_notifications_page")
    suspend fun myUnreadNotificationsPage(@Body body: UnreadNotificationsPageRpc): List<UserNotification>

    @POST("rest/v1/rpc/api_ack_emergency_notification")
    suspend fun acknowledgeEmergencyNotification(@Body body: NotificationByIdRpc): Boolean

    @POST("rest/v1/rpc/api_my_unacknowledged_emergency_alerts_page")
    suspend fun myUnacknowledgedEmergencyAlertsPage(@Body body: UnreadNotificationsPageRpc): List<UserNotification>

    @POST("rest/v1/rpc/api_my_notification")
    suspend fun myNotification(@Body body: NotificationByIdRpc): UserNotification?

    @POST("rest/v1/rpc/api_mark_notification_read")
    suspend fun markNotificationRead(@Body body: MarkNotificationReadRpc): Boolean

    @POST("rest/v1/rpc/api_ack_notification_realtime")
    suspend fun acknowledgeRealtimeNotification(@Body body: RealtimeNotificationAckRpc): Boolean

    @POST("rest/v1/rpc/api_register_fcm_token")
    suspend fun registerFcmToken(@Body body: FcmTokenRpc)

    @POST("rest/v1/rpc/api_unregister_fcm_token")
    suspend fun unregisterFcmToken(@Body body: FcmTokenRpc)

    @POST("rest/v1/rpc/api_my_incident_messages")
    suspend fun myIncidentMessages(@Body body: IncidentMessagesRpc): List<IncidentMessage>

    @POST("rest/v1/rpc/api_send_incident_message")
    suspend fun sendIncidentMessage(@Body body: SendIncidentMessageRpc): IncidentMessage

    @POST("rest/v1/rpc/api_reserve_incident_image_upload")
    suspend fun reserveIncidentImageUpload(@Body body: ReserveIncidentImageUploadRpc): IncidentImageUploadReservation

    @POST("rest/v1/rpc/api_send_incident_image_message")
    suspend fun sendIncidentImageMessage(@Body body: SendIncidentImageMessageRpc): IncidentMessage
}

private interface SupabaseStorageWire {
    @POST("functions/v1/tacresq-incident-chat-download")
    @Streaming
    suspend fun downloadAuthorized(
        @Body body: DownloadIncidentChatAttachmentRequest,
    ): Response<ResponseBody>

    @POST("storage/v1/object/{bucket}/{path}")
    @Headers("x-upsert: false")
    suspend fun upload(
        @Path("bucket") bucket: String,
        @Path(value = "path", encoded = true) path: String,
        @Header("Content-Type") contentType: String,
        @Body body: RequestBody,
    ): ResponseBody

    @POST("storage/v1/object/sign/{bucket}/{path}")
    suspend fun createSignedUrl(
        @Path("bucket") bucket: String,
        @Path(value = "path", encoded = true) path: String,
        @Body body: CreateSignedIncidentMediaUrlRequest,
    ): CreateSignedIncidentMediaUrlResponse

    @GET("storage/v1/object/{bucket}/{path}")
    @Streaming
    suspend fun download(
        @Path("bucket") bucket: String,
        @Path(value = "path", encoded = true) path: String,
    ): ResponseBody

    @GET("storage/v1/object/{bucket}/{path}")
    @Streaming
    suspend fun downloadOfflineMapObject(
        @Path("bucket") bucket: String,
        @Path(value = "path", encoded = true) path: String,
    ): Response<ResponseBody>
}

private data class ReserveIncidentMediaUploadRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_client_upload_id") val clientUploadId: String,
    @SerializedName("p_mime_type") val mimeType: String,
    @SerializedName("p_size_bytes") val sizeBytes: Long,
)
private data class IncidentMediaUploadReservation(
    @SerializedName("reservation_id") val reservationId: String,
    @SerializedName("object_path") val objectPath: String,
    @SerializedName("expires_at") val expiresAt: String,
    val consumed: Boolean,
)
private data class ReserveIncidentMediaEditUploadRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_client_upload_id") val clientUploadId: String,
    @SerializedName("p_mime_type") val mimeType: String,
    @SerializedName("p_size_bytes") val sizeBytes: Long,
    @SerializedName("p_replaces_attachment_id") val replacesAttachmentId: String?,
)
private data class RemoveIncidentMediaAttachmentRpc(
    @SerializedName("p_attachment_id") val attachmentId: String,
)
private data class FinalizeIncidentMediaUploadRpc(
    @SerializedName("p_reservation_id") val reservationId: String,
)
private data class DownloadIncidentChatAttachmentRequest(val path: String)
private data class CreateSignedIncidentMediaUrlRequest(
    @SerializedName("expiresIn") val expiresIn: Int,
)
private data class CreateSignedIncidentMediaUrlResponse(
    @SerializedName("signedURL") val signedUrl: String,
)
private data class SupabaseSession(
    @SerializedName("access_token") val accessToken: String?,
    @SerializedName("expires_in") val expiresInSeconds: Long?,
)
private data class SupabaseMfaFactors(
    val factors: List<SupabaseMfaFactor>?,
    @SerializedName("id") val authUserId: String? = null,
    @SerializedName("new_email") val newEmail: String? = null,
    @SerializedName("phone") val authPhone: String? = null,
    @SerializedName("phone_confirmed_at") val phoneConfirmedAt: String? = null,
    @SerializedName("phone_change") val phoneChange: String? = null,
) {
    val all: List<SupabaseMfaFactor>? get() = factors
    val totp: List<SupabaseMfaFactor>? get() = factors?.filter { it.factorType.equals("totp", ignoreCase = true) }
    val phone: List<SupabaseMfaFactor>? get() = factors?.filter { it.factorType.equals("phone", ignoreCase = true) }
}

/** A verified authentication policy the current Android client cannot satisfy. */
class UnsupportedMfaFactorException(message: String) : Exception(message)
private data class SupabaseMfaFactor(
    val id: String,
    val status: String,
    @SerializedName("factor_type") val factorType: String,
    @SerializedName("friendly_name") val friendlyName: String?,
)
private data class SupabaseMfaEnrollment(
    val id: String?,
    val totp: SupabaseTotpData?,
)
private data class SupabaseTotpData(
    val secret: String?,
    val uri: String?,
    @SerializedName("qr_code") val qrCode: String?,
)
private data class SupabaseMfaChallenge(val id: String?)
private data class EnrollTotpRequest(
    @SerializedName("factor_type") val factorType: String = "totp",
    @SerializedName("friendly_name") val friendlyName: String = "TACResQ Android",
)
private data class VerifyTotpRequest(
    @SerializedName("challenge_id") val challengeId: String,
    val code: String,
)
private data class RecoveryEmailRequest(val email: String)
private data class PhoneOtpRequest(
    val phone: String,
    @SerializedName("create_user") val createUser: Boolean = false,
)
private data class PhoneOtpVerifyRequest(
    val phone: String,
    val token: String,
    val type: String = "sms",
)
private data class RecoveryVerifyRequest(
    @SerializedName("token_hash") val tokenHash: String,
    val type: String = "recovery",
)
private data class UpdatePasswordRequest(val password: String)
private data class UpdateAuthPhoneRequest(val phone: String)
private data class AuthPhoneChangeResponse(
    @SerializedName("phone_change") val phoneChange: String? = null,
)
private data class VerifyPhoneChangeRequest(
    val phone: String,
    val token: String,
    val type: String = "phone_change",
)
private data class ResendPhoneChangeRequest(val phone: String)
private data class SignupBody(val email: String, val password: String, val data: Map<String, String>)
private data class ResendSignupBody(val email: String)
private class EmptyRpcBody
private data class DutyStatusRpc(@SerializedName("p_duty_status") val status: String)
private data class CreateIncidentV4Rpc(
    @SerializedName("p_type") val type: String,
    @SerializedName("p_description") val description: String?,
    @SerializedName("p_latitude") val latitude: Double?,
    @SerializedName("p_longitude") val longitude: Double?,
    @SerializedName("p_accuracy_m") val accuracyM: Float?,
    @SerializedName("p_location_notes") val locationNotes: String?,
    @SerializedName("p_location_recorded_at") val locationRecordedAt: String?,
    @SerializedName("p_location_source") val locationSource: String,
    @SerializedName("p_client_request_id") val clientRequestId: String,
)
private data class CancelIncidentRpc(@SerializedName("p_id") val id: Long)
private data class UpdateIncidentRpc(@SerializedName("p_id") val id: Long, @SerializedName("p_status") val status: String)
private data class AssignIncidentRpc(@SerializedName("p_id") val id: Long, @SerializedName("p_user_id") val userId: Long)
private data class AssignIncidentTeamRpc(@SerializedName("p_id") val id: Long, @SerializedName("p_user_ids") val userIds: List<Long>)
private data class ClaimIncidentRpc(@SerializedName("p_incident_id") val incidentId: Long)
private data class SetIncidentClaimableRpc(@SerializedName("p_incident_id") val incidentId: Long, @SerializedName("p_claimable") val claimable: Boolean)
private data class RecordLocationRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_client_event_id") val clientEventId: String,
    @SerializedName("p_latitude") val latitude: Double,
    @SerializedName("p_longitude") val longitude: Double,
    @SerializedName("p_accuracy_m") val accuracyM: Float?,
    @SerializedName("p_recorded_at") val recordedAt: String,
)
private data class DevicePageRpc(
    @SerializedName("p_limit") val limit: Int,
    @SerializedName("p_offset") val offset: Int,
)
private data class DeviceEventsRpc(
    @SerializedName("p_device_id") val deviceId: String,
    @SerializedName("p_limit") val limit: Int,
    @SerializedName("p_offset") val offset: Int,
)
private data class RevokeDeviceRpc(
    @SerializedName("p_device_id") val deviceId: String,
    @SerializedName("p_reason") val reason: String,
)
private data class RecoverDevicesRpc(@SerializedName("p_reason") val reason: String)
private data class NotificationsLimitRpc(@SerializedName("p_limit") val limit: Int)
private data class UnreadNotificationsPageRpc(
    @SerializedName("p_limit") val limit: Int,
    @SerializedName("p_before_created_at") val beforeCreatedAt: String?,
    @SerializedName("p_before_id") val beforeId: Long?,
)
private data class NotificationByIdRpc(@SerializedName("p_notification_id") val notificationId: Long)
private data class MarkNotificationReadRpc(@SerializedName("p_notification_id") val notificationId: Long)
private data class RealtimeNotificationAckRpc(
    @SerializedName("p_notification_id") val notificationId: Long,
    @SerializedName("p_token") val token: String,
)
private data class FcmTokenRpc(@SerializedName("p_token") val token: String)
private data class IncidentMessagesRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_limit") val limit: Int,
    @SerializedName("p_before_id") val beforeId: Long?,
)
private data class SendIncidentMessageRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_message") val message: String,
    @SerializedName("p_client_message_id") val clientMessageId: String,
)
private data class ReserveIncidentImageUploadRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_mime_type") val mimeType: String,
    @SerializedName("p_size_bytes") val sizeBytes: Long,
    @SerializedName("p_client_message_id") val clientMessageId: String,
)
private data class IncidentImageUploadReservation(
    @SerializedName("reservation_id") val reservationId: String,
    @SerializedName("object_path") val objectPath: String,
    @SerializedName("expires_at") val expiresAt: String,
    val consumed: Boolean,
)
private data class SendIncidentImageMessageRpc(
    @SerializedName("p_incident_id") val incidentId: Long,
    @SerializedName("p_message") val message: String,
    @SerializedName("p_attachment_path") val attachmentPath: String,
    @SerializedName("p_attachment_mime_type") val attachmentMimeType: String,
    @SerializedName("p_attachment_size_bytes") val attachmentSizeBytes: Long,
    @SerializedName("p_client_message_id") val clientMessageId: String,
)

private val DutyStatus.wireValue: String get() = when (this) {
    DutyStatus.OFF_DUTY -> "off_duty"
    DutyStatus.AVAILABLE -> "available"
    DutyStatus.ASSIGNED -> "assigned"
    DutyStatus.EN_ROUTE -> "en_route"
    DutyStatus.ON_SCENE -> "on_scene"
    DutyStatus.TRANSPORTING -> "transporting"
    DutyStatus.RESOLVED -> "resolved"
}
private val com.tacresq.app.data.model.IncidentType.wireValue: String get() = name.lowercase()
private val com.tacresq.app.data.model.IncidentStatus.wireValue: String get() = name.lowercase()
