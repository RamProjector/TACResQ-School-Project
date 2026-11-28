package com.tacresq.app.data.security

import com.tacresq.app.data.local.DeviceProofKeyOperations
import com.tacresq.app.data.local.DeviceProofKeySecurityLevel
import com.tacresq.app.data.local.DeviceProofKeyInvalidatedException
import com.tacresq.app.data.local.DeviceProofPublicKey
import com.tacresq.app.data.remote.DeviceProofChallenge
import com.tacresq.app.data.remote.DeviceProofVerifierOperations
import com.tacresq.app.data.remote.DeviceProofVerification
import com.tacresq.app.data.remote.DeviceRevocationResult
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceRegistrationCoordinatorTest {
    private val sessionId = "a2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21"
    private val accessToken = jwtWithSessionId(sessionId)
    private val challenge = DeviceProofChallenge(
        challengeId = "a2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21",
        challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 }),
        purpose = "registration",
        profileId = "42",
        deviceUid = "-",
        expiresAt = "2026-11-28T15:00:00Z",
    )

    @Test
    fun registrationIsDisabledByDefaultAndDoesNotCreateKey() = runBlocking {
        val keys = FakeKeys()
        val verifier = FakeVerifier(challenge)
        val coordinator = createCoordinator(keys, verifier)

        assertFalse(DeviceRegistrationPolicy.ENABLED)
        assertFailsWith<IllegalStateException> {
            coordinator.register(accessToken, "Phone", "Model", "1.0")
        }
        assertEquals(0, keys.createCalls)
        assertEquals(0, verifier.issueCalls)
    }

    @Test
    fun enabledStagedFlowSignsCanonicalMessageAndVerifiesWithoutLoggingMaterial() = runBlocking {
        val keys = FakeKeys()
        val verifier = FakeVerifier(challenge)
        val coordinator = createCoordinator(keys, verifier, enabled = true)

        val result = coordinator.register(
            accessToken = accessToken,
            deviceName = "Test phone",
            deviceModel = "Synthetic",
            appVersion = "1.0",
        )

        assertEquals("active", result.trustStatus)
        assertEquals(1, keys.createCalls)
        assertEquals(1, keys.signCalls)
        assertEquals(1, verifier.issueCalls)
        assertEquals(1, verifier.verifyCalls)
        assertEquals(accessToken, verifier.lastAccessToken)
        assertTrue(keys.lastMessage.contains(sessionId))
        assertTrue(verifier.lastSignature.isNotBlank())
        assertFalse(keys.deleteCalls > 0)
    }

    @Test
    fun malformedAccessTokenCannotSupplyAnUntrustedSessionId() = runBlocking {
        val keys = FakeKeys()
        val verifier = FakeVerifier(challenge)
        val coordinator = DeviceRegistrationCoordinator(keys, verifier, { keys.deleteForRecovery() }, enabled = true)

        assertFailsWith<IllegalArgumentException> {
            coordinator.register("not-a-jwt", "Phone", "Model", "1.0")
        }
        assertEquals(0, keys.createCalls)
        assertEquals(0, verifier.issueCalls)
    }

    @Test
    fun invalidatedOrBrokenKeyDoesNotTriggerAutomaticDeletionOrReplacement() = runBlocking {
        val keys = FakeKeys().apply { failSigning = true }
        val verifier = FakeVerifier(challenge)
        val coordinator = DeviceRegistrationCoordinator(keys, verifier, { keys.deleteForRecovery() }, enabled = true)

        assertFailsWith<DeviceProofKeyInvalidatedException> {
            coordinator.register(accessToken, "Phone", "Model", "1.0")
        }
        assertEquals(1, keys.createCalls)
        assertEquals(1, keys.signCalls)
        assertEquals(0, keys.deleteCalls)
        assertEquals(0, verifier.verifyCalls)
    }

    @Test
    fun recoveryRetainsKeyWhenServerRevocationFails() = runBlocking {
        val keys = FakeKeys()
        val coordinator = createCoordinator(keys, FakeVerifier(challenge), enabled = true)
        assertFailsWith<IllegalStateException> {
            coordinator.recoverRegisteredKey("device-id", "Lost phone, reported by owner")
        }
        assertEquals(0, keys.deleteCalls)
    }

    @Test
    fun recoveryDeletesKeyOnlyAfterRegistryRevocationConfirmed() = runBlocking {
        val keys = FakeKeys()
        val coordinator = DeviceRegistrationCoordinator(keys, FakeVerifier(challenge), { keys.deleteForRecovery() }, enabled = true)
        coordinator.recoverRegisteredKey("device-id", "Lost phone, reported by owner") { id, reason ->
            assertEquals("device-id", id)
            assertEquals("Lost phone, reported by owner", reason)
            DeviceRevocationResult(id, "revoked", authSessionsTerminated = false)
        }
        assertEquals(1, keys.deleteCalls)
    }

    @Test
    fun recoveryDoesNotDeleteKeyIfServerClaimsAuthTermination() = runBlocking {
        val keys = FakeKeys()
        val coordinator = DeviceRegistrationCoordinator(keys, FakeVerifier(challenge), { keys.deleteForRecovery() }, enabled = true)
        assertFailsWith<IllegalStateException> {
            coordinator.recoverRegisteredKey("device-id", "Lost phone, reported by owner") { id, _ ->
                DeviceRevocationResult(id, "revoked", authSessionsTerminated = true)
            }
        }
        assertEquals(0, keys.deleteCalls)
    }



    private fun createCoordinator(
        keys: FakeKeys,
        verifier: FakeVerifier,
        enabled: Boolean = false,
        revoke: suspend (String, String) -> DeviceRevocationResult = { _, _ -> error("No server revocation configured") },
    ) = DeviceRegistrationCoordinator(
        keyStore = keys,
        verifier = verifier,
        revokeServerBinding = revoke,
        deleteLocalKeyAfterRevocation = keys::deleteForRecovery,
        enabled = enabled,
    )

    private fun jwtWithSessionId(sessionId: String): String {
        val payload = """{"sub":"00000000-0000-4000-8000-000000000042","session_id":"$sessionId"}"""
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray())
        return "header.$encoded.signature"
    }

    private class FakeKeys : DeviceProofKeyOperations {
        var createCalls = 0
        var signCalls = 0
        var deleteCalls = 0
        var failSigning = false
        var lastMessage = ""

        override fun getOrCreatePublicKey(): DeviceProofPublicKey {
            createCalls++
            return DeviceProofPublicKey("AQ==", DeviceProofKeySecurityLevel.UNKNOWN)
        }

        override fun sign(message: ByteArray): ByteArray {
            signCalls++
            lastMessage = String(message, Charsets.UTF_8)
            if (failSigning) throw DeviceProofKeyInvalidatedException(IllegalStateException("Synthetic key invalidation"))
            assertTrue(message.isNotEmpty())
            return byteArrayOf(0x30, 0x06, 0x02, 0x01, 0x01, 0x02, 0x01, 0x01)
        }

        fun deleteForRecovery() {
            deleteCalls++
        }
    }

    private class FakeVerifier(private val challenge: DeviceProofChallenge) : DeviceProofVerifierOperations {
        var issueCalls = 0
        var verifyCalls = 0
        var lastAccessToken = ""
        var lastSignature = ""

        override suspend fun issueRegistrationChallenge(accessToken: String): DeviceProofChallenge {
            issueCalls++
            lastAccessToken = accessToken
            return challenge
        }

        override suspend fun verifyRegistration(
            accessToken: String,
            challenge: DeviceProofChallenge,
            signatureDerBase64Url: String,
            publicKeySpkiBase64: String,
            deviceName: String,
            deviceModel: String?,
            appVersion: String?,
        ): DeviceProofVerification {
            verifyCalls++
            lastAccessToken = accessToken
            lastSignature = signatureDerBase64Url
            return DeviceProofVerification(
                deviceId = "d2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21",
                deviceUid = "b2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21",
                trustStatus = "active",
                verifiedAt = "2026-11-28T15:00:00Z",
            )
        }
    }
}
