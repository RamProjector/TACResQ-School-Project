package com.tacresq.app.data.remote

import com.google.gson.annotations.SerializedName
import okhttp3.RequestBody
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import com.tacresq.app.data.model.ResponderLocation
import com.tacresq.app.data.model.User
import com.tacresq.app.data.model.UserNotification
import com.tacresq.app.data.model.IncidentMessage
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

/**
 * The Laravel REST contract (see docs/API.md).
 * If your backend uses different routes or field names, change them here and in Models.kt only.
 */
/**
 * Notification capability is kept separate from the Laravel REST contract because
 * the current persistent notification RPCs are Supabase-specific.
 */
/** Supabase-backed self-service account profile and email operations. */
data class AccountPhoneState(
    val phone: String?,
    val phoneConfirmedAt: String?,
    val pendingPhone: String?,
    val accessToken: String? = null,
)

interface TacAccountApi {
    suspend fun updateMyProfile(name: String, phone: String): User
    suspend fun accountPhoneState(): AccountPhoneState
    suspend fun requestPhoneChange(phone: String): String?
    suspend fun verifyPhoneChange(phone: String, code: String): AccountPhoneState
    suspend fun resendPhoneChange(phone: String)
    /** Returns the pending email address when Supabase requires confirmation. */
    suspend fun requestEmailChange(email: String): String?
    suspend fun pendingEmailChange(): String?
}

/** Supabase Auth password recovery is separate from legacy Sanctum password changes. */
interface TacPasswordRecoveryApi {
    suspend fun requestPasswordRecovery(email: String)
    suspend fun verifyPasswordRecovery(tokenHash: String): PasswordRecoverySession
    suspend fun requestPhonePasswordRecovery(phone: String)
    suspend fun verifyPhonePasswordRecovery(phone: String, code: String): PhonePasswordRecoveryChallenge
    suspend fun verifyPhonePasswordRecoveryMfa(accessToken: String, factorId: String, code: String): PasswordRecoverySession
    suspend fun updatePassword(accessToken: String, password: String)
}

/** Supabase Authenticator-app MFA. The fake/demo backend intentionally does not implement this. */
interface TacMfaApi {
    suspend fun requiresMfaForSession(accessToken: String): Boolean
    suspend fun totpFactors(): List<TotpFactor>
    suspend fun enrollTotp(): TotpEnrollment
    suspend fun verifyTotpEnrollment(factorId: String, code: String): String
    suspend fun verifyLoginTotp(accessToken: String, factorId: String, code: String): AuthResponse
    suspend fun disableTotp(factorId: String, code: String): String
    suspend fun cancelPendingTotp(factorId: String)
}

data class TotpFactor(
    val id: String,
    val status: String,
    @SerializedName("factor_type") val factorType: String,
    @SerializedName("friendly_name") val friendlyName: String? = null,
)

data class TotpEnrollment(
    val factorId: String,
    val secret: String,
    val uri: String,
)

data class UpdateMyProfileRpc(
    @SerializedName("p_name") val name: String,
    @SerializedName("p_phone") val phone: String,
)

data class UpdateAuthEmailRequest(val email: String)

data class AuthEmailChangeResponse(
    val email: String? = null,
    @SerializedName("new_email") val newEmail: String? = null,
)

/** Supabase-backed, caller-scoped account-deletion request workflow. */
interface TacAccountDeletionApi {
    suspend fun requestAccountDeletion(confirmation: String, reason: String?): AccountDeletionRequest
    suspend fun myAccountDeletionRequest(): AccountDeletionRequest?
    suspend fun withdrawAccountDeletionRequest(): Boolean
}

data class AccountDeletionRequest(
    @SerializedName("request_id") val requestId: String,
    val status: String,
    @SerializedName("requested_at") val requestedAt: String,
    @SerializedName("reviewed_at") val reviewedAt: String? = null,
    @SerializedName("review_note") val reviewNote: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
)

interface TacNotificationApi {
    suspend fun myNotifications(limit: Int): List<UserNotification>
    suspend fun myUnreadNotificationsPage(
        limit: Int,
        beforeCreatedAt: String?,
        beforeId: Long?,
    ): List<UserNotification>
    suspend fun acknowledgeEmergencyNotification(notificationId: Long): Boolean
    suspend fun myUnacknowledgedEmergencyAlertsPage(
        limit: Int,
        beforeCreatedAt: String?,
        beforeId: Long?,
    ): List<UserNotification>
    /** Returns null when the notification is absent or is not owned by the current caller. */
    suspend fun myNotification(notificationId: Long): UserNotification?
    suspend fun markNotificationRead(notificationId: Long): Boolean
    suspend fun acknowledgeRealtimeNotification(notificationId: Long, token: String): Boolean
}

/** Supabase-only session presence; identity and session ID are derived from the signed JWT. */
interface TacPresenceApi {
    suspend fun heartbeatResponderPresence()
    suspend fun endResponderPresence(accessToken: String)
}

/** Supabase-only device-token lifecycle; FCM credentials never enter the app. */
interface TacPushApi {
    suspend fun registerFcmToken(token: String)
    suspend fun unregisterFcmToken(token: String)
}

interface TacChatApi {
    suspend fun myIncidentMessages(incidentId: Long, limit: Int, beforeId: Long?): List<IncidentMessage>
    suspend fun sendIncidentMessage(incidentId: Long, message: String, clientMessageId: String): IncidentMessage
    suspend fun sendIncidentImageMessage(
        incidentId: Long,
        senderId: Long,
        message: String,
        clientMessageId: String,
        mimeType: String,
        imageBytes: ByteArray,
    ): IncidentMessage
    suspend fun downloadIncidentImage(path: String): ByteArray
}

/** Private requester SOS media operations. Storage RLS remains the authorization boundary. */
interface TacIncidentMediaApi {
    suspend fun uploadIncidentMedia(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: RequestBody,
    ): IncidentMediaAttachment
    suspend fun uploadIncidentMediaEdit(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: RequestBody,
        replacesAttachmentId: String? = null,
    ): IncidentMediaAttachment
    suspend fun removeIncidentMediaAttachment(attachmentId: String): Boolean
    suspend fun listIncidentMedia(incidentId: Long): List<IncidentMediaAttachment>
    suspend fun downloadIncidentMedia(path: String): ByteArray
}

data class IncidentMediaAttachment(
    @SerializedName("attachment_id") val attachmentId: String,
    @SerializedName("incident_id") val incidentId: Long,
    @SerializedName("uploaded_by") val uploadedBy: Long,
    @SerializedName("storage_path") val storagePath: String,
    @SerializedName("media_kind") val mediaKind: String,
    @SerializedName("mime_type") val mimeType: String,
    @SerializedName("size_bytes") val sizeBytes: Long,
    @SerializedName("uploaded_at") val uploadedAt: String,
)

/** Supabase-only dispatcher audit read; authorization is enforced by table RLS. */
interface TacAssignmentHistoryApi {
    suspend fun incidentAssignmentHistory(incidentId: Long, limit: Int): List<AssignmentHistoryEvent>
}

data class AssignmentHistoryEvent(
    val id: Long,
    @SerializedName("incident_id") val incidentId: Long,
    @SerializedName("user_id") val userId: Long,
    @SerializedName("event_type") val eventType: String,
    @SerializedName("actor_user_id") val actorUserId: Long?,
    val source: String,
    @SerializedName("assignment_status") val assignmentStatus: String?,
    @SerializedName("incident_status") val incidentStatus: String,
    @SerializedName("occurred_at") val occurredAt: String,
)

interface TacDeviceSecurityApi {
    suspend fun myDevices(limit: Int, offset: Int): MyDevicePage
    suspend fun myDeviceEvents(deviceId: String, limit: Int, offset: Int): MyDeviceEventPage
    suspend fun revokeMyDevice(deviceId: String, reason: String): DeviceRevocationResult
    suspend fun recoverLostDevices(reason: String): DeviceRecoveryResult
}

data class MyDevicePage(
    val devices: List<MyDeviceRecord>,
    @SerializedName("total_count") val totalCount: Int,
    @SerializedName("observed_at") val observedAt: String,
    val source: String,
)
data class MyDeviceRecord(
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("device_name") val deviceName: String,
    val platform: String,
    @SerializedName("device_model") val deviceModel: String?,
    @SerializedName("app_version") val appVersion: String?,
    @SerializedName("trust_status") val trustStatus: String,
    @SerializedName("registered_at") val registeredAt: String,
    @SerializedName("last_seen_at") val lastSeenAt: String?,
    @SerializedName("last_verified_at") val lastVerifiedAt: String?,
    @SerializedName("revoked_at") val revokedAt: String?,
    @SerializedName("revoked_reason") val revokedReason: String?,
    @SerializedName("active_session_bindings") val activeSessionBindings: Int,
    @SerializedName("last_security_event_at") val lastSecurityEventAt: String?,
)
data class MyDeviceEventPage(
    val events: List<MyDeviceEvent>,
    @SerializedName("total_count") val totalCount: Int,
    val source: String,
)
data class MyDeviceEvent(
    @SerializedName("event_id") val eventId: Long,
    @SerializedName("event_type") val eventType: String,
    val severity: String,
    @SerializedName("created_at") val createdAt: String,
    val reason: String?,
)
data class DeviceRevocationResult(
    @SerializedName("device_id") val deviceId: String,
    @SerializedName("trust_status") val trustStatus: String,
    @SerializedName("auth_sessions_terminated") val authSessionsTerminated: Boolean,
)
data class DeviceRecoveryResult(
    @SerializedName("revoked_devices") val revokedDevices: Int,
    @SerializedName("revoked_session_bindings") val revokedSessionBindings: Int,
    @SerializedName("auth_sessions_terminated") val authSessionsTerminated: Boolean,
    @SerializedName("emergency_access_preserved") val emergencyAccessPreserved: Boolean,
)

/** Supabase accepted signup but requires email confirmation before a session exists. */
class EmailConfirmationRequiredException : Exception(
    "Your account was created. Confirm your email using the link we sent, then sign in. You can request another confirmation email below."
)

interface TacApi {
    suspend fun resendSignupConfirmation(email: String) {
        throw UnsupportedOperationException("Email confirmation resend is unavailable with this backend.")
    }
    @POST("login")
    suspend fun login(@Body body: LoginRequest): AuthResponse

    @POST("register")
    suspend fun register(@Body body: RegisterRequest): AuthResponse

    @POST("logout")
    suspend fun logout()

    /** Allows local-first sign-out to revoke the captured session after clearing local credentials. */
    suspend fun logout(token: String?) { logout() }

    @GET("me")
    suspend fun me(): User

    @PATCH("me/duty-status")
    suspend fun setDutyStatus(@Body body: DutyStatusRequest): User

    /** Requester: their own requests. Responder/driver: incidents assigned to them. */
    @GET("incidents/mine")
    suspend fun myIncidents(): List<Incident>

    /** Dispatcher: full incident queue, newest first. */
    @GET("incidents")
    suspend fun allIncidents(): List<Incident>

    /** Dispatcher: responders and drivers available for assignment. */
    @GET("units")
    suspend fun units(): List<User>

    /** Dispatcher only: latest reported locations for active en-route units. */
    @POST("me/active-responder-locations")
    suspend fun activeResponderLocations(): List<ResponderLocation>

    @POST("incidents")
    suspend fun createIncident(@Body body: CreateIncidentRequest): Incident

    /** Requester: cancel only while the incident is still pending dispatch assignment. */
    @POST("incidents/{id}/cancel")
    suspend fun cancelMyIncident(@Path("id") id: Long): Incident

    @POST("rest/v1/rpc/api_update_my_incident")
    suspend fun updateMyIncident(@Body body: UpdateMyIncidentRequest): Incident

    @PATCH("incidents/{id}/status")
    suspend fun updateIncidentStatus(
        @Path("id") id: Long,
        @Body body: UpdateStatusRequest,
    ): Incident

    /** Dispatcher: assign an available responder or driver to an incident. */
    @POST("incidents/{id}/assign")
    suspend fun assignIncident(
        @Path("id") id: Long,
        @Body body: AssignIncidentRequest,
    ): Incident

    /** Dispatcher: atomically assign a response team (1–5 available units). */
    @POST("incidents/{id}/assign-team")
    suspend fun assignIncidentTeam(@Path("id") id: Long, @Body body: AssignIncidentTeamRequest): Incident

    /** Dispatcher: release one assigned field unit before the team reaches the scene. */
    @POST("rest/v1/rpc/api_release_incident_assignment")
    suspend fun releaseIncidentAssignment(@Body body: ReleaseIncidentAssignmentRpc): Incident

    /** Responder/driver: claim an available open incident. */
    @POST("incidents/{id}/claim")
    suspend fun claimIncident(@Path("id") id: Long): com.tacresq.app.data.model.ClaimIncidentResult

    /** Responder/driver: fetch list of claimable open incidents. */
    @GET("incidents/claimable")
    suspend fun claimableIncidents(): List<Incident>

    /** Dispatcher: toggle field claiming availability for an incident. */
    @POST("incidents/{id}/claimable")
    suspend fun setIncidentClaimable(@Path("id") id: Long, @Body body: SetClaimableRequest): Incident

    /** Reserved for foreground responder tracking while the assigned incident is en route. */
    @POST("me/locations")
    suspend fun recordLocation(@Body body: ResponderLocationRequest): Long
}

data class LoginRequest(val email: String, val password: String)

data class RegisterRequest(
    val name: String,
    val email: String,
    val phone: String,
    val password: String,
)

data class AuthResponse(
    val token: String,
    val user: User,
    val mfaFactors: List<TotpFactor> = emptyList(),
) {
    val requiresMfa: Boolean get() = mfaFactors.isNotEmpty()
}
data class PasswordRecoverySession(
    val accessToken: String,
    val expiresInSeconds: Long,
)

data class PhonePasswordRecoveryChallenge(
    val recoverySession: PasswordRecoverySession,
    val mfaFactors: List<TotpFactor>,
)

data class DutyStatusRequest(@SerializedName("duty_status") val dutyStatus: DutyStatus)

data class CreateIncidentRequest(
    val type: IncidentType,
    val description: String?,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("accuracy_m") val accuracyM: Float?,
    @SerializedName("location_notes") val locationNotes: String? = null,
    @SerializedName("location_recorded_at") val locationRecordedAt: String? = null,
    @SerializedName("location_source") val locationSource: String = "gps",
    @SerializedName("p_client_request_id") val clientRequestId: String,
)

data class UpdateStatusRequest(val status: IncidentStatus)

data class UpdateMyIncidentRequest(
    @SerializedName("p_id") val id: Long,
    @SerializedName("p_type") val type: String,
    @SerializedName("p_description") val description: String?,
    @SerializedName("p_latitude") val latitude: Double?,
    @SerializedName("p_longitude") val longitude: Double?,
    @SerializedName("p_accuracy_m") val accuracyM: Float?,
    @SerializedName("p_location_notes") val locationNotes: String?,
    @SerializedName("p_location_recorded_at") val locationRecordedAt: String?,
    @SerializedName("p_location_source") val locationSource: String,
    @SerializedName("p_confirm_review") val confirmReview: Boolean,
)

data class AssignIncidentRequest(@SerializedName("user_id") val userId: Long)

data class ReleaseIncidentAssignmentRpc(
    @SerializedName("p_id") val incidentId: Long,
    @SerializedName("p_user_id") val userId: Long,
)

data class AssignIncidentTeamRequest(@SerializedName("user_ids") val userIds: List<Long>)

data class SetClaimableRequest(@SerializedName("claimable") val claimable: Boolean)

data class ResponderLocationRequest(
    @SerializedName("incident_id") val incidentId: Long,
    val latitude: Double,
    val longitude: Double,
    @SerializedName("accuracy_m") val accuracyM: Float?,
    @SerializedName("recorded_at") val recordedAt: String,
)
