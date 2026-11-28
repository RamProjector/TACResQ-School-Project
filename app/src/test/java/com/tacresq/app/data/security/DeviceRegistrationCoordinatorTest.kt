package com.tacresq.app.data.security

import com.tacresq.app.data.local.DeviceProofKeyOperations
import com.tacresq.app.data.local.DeviceProofKeySecurityLevel
import com.tacresq.app.data.local.DeviceProofKeyStoreException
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
        val coordinator = DeviceRegistrationCoordinator(keys, verifier)

        assertFalse(DeviceRegistrationPolicy.ENABLED)
        assertFailsWith<IllegalStateException> {
            coordinator.register("access-token", "a2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21", "Phone", "Model", "1.0")
        }
        assertEquals(0, keys.createCalls)
        assertEquals(0, verifier.issueCalls)
    }

    @Test
    fun enabledStagedFlowSignsCanonicalMessageAndVerifiesWithoutLoggingMaterial() = runBlocking {
        val keys = FakeKeys()
        val verifier = FakeVerifier(challenge)
        val coordinator = DeviceRegistrationCoordinator(keys, verifier, enabled = true)

        val result = coordinator.register(
            accessToken = "access-token",
            authSessionId = "a2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21",
            deviceName = "Test phone",
            deviceModel = "Synthetic",
            appVersion = "1.0",
        )

        assertEquals("active", result.trustStatus)
        assertEquals(1, keys.createCalls)
        assertEquals(1, keys.signCalls)
        assertEquals(1, verifier.issueCalls)
        assertEquals(1, verifier.verifyCalls)
        assertEquals("access-token", verifier.lastAccessToken)
        assertTrue(verifier.lastSignature.isNotBlank())
        assertFalse(keys.deleteCalls > 0)
    }

    @Test
    fun invalidatedOrBrokenKeyDoesNotTriggerAutomaticDeletionOrReplacement() = runBlocking {
        val keys = FakeKeys().apply { failSigning = true }
        val verifier = FakeVerifier(challenge)
        val coordinator = DeviceRegistrationCoordinator(keys, verifier, enabled = true)

        assertFailsWith<DeviceProofKeyStoreException> {
            coordinator.register("access-token", "a2b6b2e2-9a5d-4d7c-8c13-1d3e7b4a6f21", "Phone", "Model", "1.0")
        }
        assertEquals(1, keys.createCalls)
        assertEquals(1, keys.signCalls)
        assertEquals(0, keys.deleteCalls)
        assertEquals(0, verifier.verifyCalls)
    }

    @Test
    fun recoveryRetainsKeyWhenServerRevocationFails() = runBlocking {
        val keys = FakeKeys()
        val coordinator = DeviceRegistrationCoordinator(keys, FakeVerifier(challenge), enabled = true)
        assertFailsWith<IllegalStateException> {
            coordinator.recoverRegisteredKey("device-id", "Lost phone, reported by owner") { _, _ ->
                error("network unavailable")
            }
        }
        assertEquals(0, keys.deleteCalls)
    }

    @Test
    fun recoveryDeletesKeyOnlyAfterRegistryRevocationConfirmed() = runBlocking {
        val keys = FakeKeys()
        val coordinator = DeviceRegistrationCoordinator(keys, FakeVerifier(challenge), enabled = true)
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
        val coordinator = DeviceRegistrationCoordinator(keys, FakeVerifier(challenge), enabled = true)
        assertFailsWith<IllegalStateException> {
            coordinator.recoverRegisteredKey("device-id", "Lost phone, reported by owner") { id, _ ->
                DeviceRevocationResult(id, "revoked", authSessionsTerminated = true)
            }
        }
        assertEquals(0, keys.deleteCalls)
    }

    private class FakeKeys : DeviceProofKeyOperations {
        var createCalls = 0
        var signCalls = 0
        var deleteCalls = 0
        var failSigning = false

        override fun getOrCreatePublicKey(): DeviceProofPublicKey {
            createCalls++
            return DeviceProofPublicKey("AQ==", DeviceProofKeySecurityLevel.UNKNOWN)
        }

        override fun sign(message: ByteArray): ByteArray {
            signCalls++
            if (failSigning) throw DeviceProofKeyStoreException("Synthetic key failure")
            assertTrue(message.isNotEmpty())
            return byteArrayOf(0x30, 0x06, 0x02, 0x01, 0x01, 0x02, 0x01, 0x01)
        }

        override fun deleteForRecovery() {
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
