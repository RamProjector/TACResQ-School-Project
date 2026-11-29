package com.tacresq.app.data.security

import com.tacresq.app.data.local.DeviceProofKeyOperations
import com.tacresq.app.data.local.DeviceProofKeyStore
import com.tacresq.app.data.remote.DeviceProofChallenge
import com.tacresq.app.data.remote.DeviceProofMessage
import com.tacresq.app.data.remote.DeviceProofVerifierOperations
import com.tacresq.app.data.remote.DeviceProofVerifierApi
import com.tacresq.app.data.remote.DeviceProofVerification
import com.tacresq.app.data.remote.DeviceRevocationResult
import com.tacresq.app.data.repo.TacRepository
import java.nio.charset.StandardCharsets
import java.util.Base64
import com.google.gson.JsonParser

/**
 * Staged enrollment coordinator. It is deliberately not injected into AppRoot,
 * login, SOS, dispatch, chat, notification, or Admin workflows. The default
 * policy remains disabled until the hosted verifier trust boundary and an
 * independent security review are approved.
 */
internal object DeviceRegistrationPolicy {
    const val ENABLED = false
}

internal class DeviceRegistrationCoordinator(
    private val keyStore: DeviceProofKeyOperations,
    private val verifier: DeviceProofVerifierOperations,
    private val revokeServerBinding: suspend (String, String) -> DeviceRevocationResult,
    private val deleteLocalKeyAfterRevocation: () -> Unit,
    private val enabled: Boolean = DeviceRegistrationPolicy.ENABLED,
) {
    companion object {
        /** Builds the complete client transport without enabling or invoking it. */
        fun createDormant(repository: TacRepository): DeviceRegistrationCoordinator {
            val keyStore = DeviceProofKeyStore()
            return DeviceRegistrationCoordinator(
                keyStore = keyStore,
                verifier = DeviceProofVerifierApi.create(),
                revokeServerBinding = { deviceId, reason ->
                    repository.revokeMyDevice(deviceId, reason).getOrElse { throw it }
                },
                deleteLocalKeyAfterRevocation = keyStore::deleteForRecovery,
            )
        }
    }

    suspend fun register(
        accessToken: String,
        deviceName: String,
        deviceModel: String?,
        appVersion: String?,
    ): DeviceProofVerification {
        check(enabled) {
            "Device registration is paused until the hosted verifier and recovery controls are approved."
        }
        val sessionId = sessionIdFromAccessToken(accessToken)
        val publicKey = keyStore.getOrCreatePublicKey()
        val challenge = verifier.issueRegistrationChallenge(accessToken)
        val message = DeviceProofMessage.build(challenge, sessionId)
        val signature = keyStore.sign(message)
        val signatureBase64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(signature)
        // Do not log or persist the proof message, signature, access token, or private key.
        return verifier.verifyRegistration(
            accessToken = accessToken,
            challenge = challenge,
            signatureDerBase64Url = signatureBase64Url,
            publicKeySpkiBase64 = publicKey.spkiBase64,
            deviceName = deviceName,
            deviceModel = deviceModel,
            appVersion = appVersion,
        )
    }

    suspend fun proveCurrentSession(accessToken: String, deviceId: String): DeviceProofVerification {
        check(enabled) {
            "Device proof is paused until the hosted verifier and recovery controls are approved."
        }
        val sessionId = sessionIdFromAccessToken(accessToken)
        val challenge = verifier.issueSessionProofChallenge(accessToken, deviceId)
        val message = DeviceProofMessage.build(challenge, sessionId)
        val signature = keyStore.sign(message)
        val signatureBase64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(signature)
        return verifier.verifySessionProof(accessToken, challenge, signatureBase64Url)
    }

    private fun sessionIdFromAccessToken(accessToken: String): String {
        require(accessToken.isNotBlank() && accessToken.length <= 8192 && accessToken.none(Char::isWhitespace)) {
            "A valid authenticated access token is required."
        }
        val parts = accessToken.split('.')
        require(parts.size == 3) { "Authenticated access token is malformed." }
        val payload = try {
            Base64.getUrlDecoder().decode(parts[1])
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Authenticated access token payload is malformed.")
        }
        val claims = try {
            JsonParser.parseString(String(payload, StandardCharsets.UTF_8)).asJsonObject
        } catch (_: RuntimeException) {
            throw IllegalArgumentException("Authenticated access token claims are malformed.")
        }
        val sessionClaim = claims.get("session_id")
        val sessionId = if (sessionClaim?.isJsonPrimitive == true && sessionClaim.asJsonPrimitive.isString) {
            sessionClaim.asString
        } else {
            ""
        }
        require(sessionId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))) {
            "Authenticated access token does not contain a valid session identifier."
        }
        return sessionId.lowercase()
    }

    /**
     * A registered local key is deleted only after the server confirms registry
     * revocation. Failed network calls, rejected reasons, and Auth-session state
     * never cause automatic local key replacement or deletion.
     */
    /** Revokes any owned registry binding without touching this installation's local key. */
    suspend fun revokeDeviceBinding(deviceId: String, reason: String): DeviceRevocationResult {
        require(deviceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))) {
            "A canonical device identifier is required."
        }
        require(reason.trim().length in 10..500) { "Recovery reason must contain 10 to 500 characters." }
        val result = revokeServerBinding(deviceId, reason.trim())
        check(result.deviceId.equals(deviceId, ignoreCase = true)
            && result.trustStatus == "revoked" && !result.authSessionsTerminated) {
            "Server-side device revocation was not confirmed; the local key was retained."
        }
        return result
    }

    /** Delete this installation's key only when the revoked registry ID is proven to be its own. */
    suspend fun recoverCurrentDeviceKey(
        deviceId: String,
        currentDeviceId: String,
        reason: String,
    ) {
        require(deviceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))
            && currentDeviceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))
            && deviceId.equals(currentDeviceId, ignoreCase = true)) {
            "Local key recovery is allowed only for this installation's matching device binding."
        }
        revokeDeviceBinding(deviceId, reason)
        deleteLocalKeyAfterRevocation()
    }
}
