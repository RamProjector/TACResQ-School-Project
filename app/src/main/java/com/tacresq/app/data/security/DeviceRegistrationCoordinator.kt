package com.tacresq.app.data.security

import com.tacresq.app.data.local.DeviceProofKeyOperations
import com.tacresq.app.data.remote.DeviceProofChallenge
import com.tacresq.app.data.remote.DeviceProofMessage
import com.tacresq.app.data.remote.DeviceProofVerifierOperations
import com.tacresq.app.data.remote.DeviceProofVerification
import com.tacresq.app.data.remote.DeviceRevocationResult
import java.util.Base64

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
    private val enabled: Boolean = DeviceRegistrationPolicy.ENABLED,
) {
    suspend fun register(
        accessToken: String,
        authSessionId: String,
        deviceName: String,
        deviceModel: String?,
        appVersion: String?,
    ): DeviceProofVerification {
        check(enabled) {
            "Device registration is paused until the hosted verifier and recovery controls are approved."
        }
        val publicKey = keyStore.getOrCreatePublicKey()
        val challenge = verifier.issueRegistrationChallenge(accessToken)
        val message = DeviceProofMessage.build(challenge, authSessionId)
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

    /**
     * A registered local key is deleted only after the server confirms registry
     * revocation. Failed network calls, rejected reasons, and Auth-session state
     * never cause automatic local key replacement or deletion.
     */
    suspend fun recoverRegisteredKey(
        deviceId: String,
        reason: String,
        revokeOnServer: suspend (String, String) -> DeviceRevocationResult,
    ) {
        require(reason.trim().length in 10..500) { "Recovery reason must contain 10 to 500 characters." }
        val result = revokeOnServer(deviceId, reason.trim())
        check(result.trustStatus == "revoked" && !result.authSessionsTerminated) {
            "Server-side device revocation was not confirmed; the local key was retained."
        }
        keyStore.deleteForRecovery()
    }
}
