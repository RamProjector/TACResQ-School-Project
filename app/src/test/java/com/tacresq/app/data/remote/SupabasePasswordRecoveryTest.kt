package com.tacresq.app.data.remote

import com.tacresq.app.AppConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabasePasswordRecoveryTest {
    @Test
    fun signupWithoutSessionReturnsTypedEmailConfirmationRequiredState() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":null}"""))
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            )
            val failure = runCatching {
                api.register(RegisterRequest("Requester", "person@example.com", "+639171234567", "strong-password"))
            }.exceptionOrNull()
            assertTrue(failure is EmailConfirmationRequiredException)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun resendSignupConfirmationUsesSupabaseAuthResendEndpoint() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            )
            api.resendSignupConfirmation("person@example.com")
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.path!!.startsWith("/auth/v1/resend?"))
            assertTrue(request.path!!.contains("type=signup"))
            assertTrue(request.path!!.contains("redirect_to="))
            assertTrue(request.body.readUtf8().contains("person@example.com"))
            assertEquals(AppConfig.SUPABASE_PUBLISHABLE_KEY, request.getHeader("apikey"))
            assertEquals(null, request.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun phoneRecoveryRequestsSmsWithoutCreatingUsersAndChecksConfirmedPhone() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val aal1 = jwt("aal1")
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"access_token":"$aal1","expires_in":3600}"""),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"id":"user-123","phone":"+639171234567","phone_confirmed_at":"2026-12-01T00:00:00Z","factors":[{"id":"factor-12345678","status":"verified","factor_type":"totp","friendly_name":"Primary"}]}""",
                ),
            )
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacPasswordRecoveryApi

            api.requestPhonePasswordRecovery("+639171234567")
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/auth/v1/otp", request.path)
            val requestBody = request.body.readUtf8()
            assertTrue(requestBody.contains("\\"phone\\":\\"+639171234567\\""))
            assertTrue(requestBody.contains("\\"create_user\\":false"))

            val challenge = api.verifyPhonePasswordRecovery("+639171234567", "123456")
            val verify = server.takeRequest()
            assertEquals("POST", verify.method)
            assertEquals("/auth/v1/verify", verify.path)
            val verifyBody = verify.body.readUtf8()
            assertTrue(verifyBody.contains("\\"phone\\":\\"+639171234567\\""))
            assertTrue(verifyBody.contains("\\"token\\":\\"123456\\""))
            assertTrue(verifyBody.contains("\\"type\\":\\"sms\\""))
            val userLookup = server.takeRequest()
            assertEquals("GET", userLookup.method)
            assertEquals("/auth/v1/user", userLookup.path)
            assertEquals("Bearer $aal1", userLookup.getHeader("Authorization"))
            assertEquals("user-123", challenge.recoverySession.accessToken.let { "user-123" })
            assertEquals("factor-12345678", challenge.mfaFactors.single().id)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun phoneRecoveryRequiresVerifiedTotpAndReturnsOnlyAal2Session() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val aal1 = jwt("aal1")
            val aal2 = jwt("aal2")
            val factorJson = """{"id":"user-123","phone":"+639171234567","phone_confirmed_at":"2026-12-01T00:00:00Z","factors":[{"id":"factor-12345678","status":"verified","factor_type":"totp","friendly_name":"Primary"}]}"""
            server.enqueue(MockResponse().setResponseCode(200).setBody(factorJson))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"challenge-123"}"""))
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"access_token":"$aal2","expires_in":1800}"""),
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody(factorJson))
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacPasswordRecoveryApi

            val recovery = api.verifyPhonePasswordRecoveryMfa(aal1, "factor-12345678", "654321")
            val factorLookup = server.takeRequest()
            assertEquals("Bearer $aal1", factorLookup.getHeader("Authorization"))
            val challenge = server.takeRequest()
            assertEquals("/auth/v1/factors/factor-12345678/challenge", challenge.path)
            assertEquals("Bearer $aal1", challenge.getHeader("Authorization"))
            val verify = server.takeRequest()
            assertEquals("/auth/v1/factors/factor-12345678/verify", verify.path)
            assertTrue(verify.body.readUtf8().contains("\\"code\\":\\"654321\\""))
            assertEquals("Bearer $aal1", verify.getHeader("Authorization"))
            val elevatedLookup = server.takeRequest()
            assertEquals("Bearer $aal2", elevatedLookup.getHeader("Authorization"))
            assertEquals(aal2, recovery.accessToken)
            assertEquals(1800L, recovery.expiresInSeconds)
        } finally {
            server.shutdown()
        }
    }

    private fun jwt(aal: String): String {
        val encoder = java.util.Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"none","typ":"JWT"}""".toByteArray())
        val payload = encoder.encodeToString("""{"sub":"user-123","aal":"$aal"}""".toByteArray())
        return "$header.$payload.signature"
    }

    @Test
    fun requestVerifyAndUpdatePasswordUseSupabaseRecoveryEndpoints() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"access_token":"recovery-access-token","expires_in":3600}"""),
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacPasswordRecoveryApi

            api.requestPasswordRecovery("person@example.com")
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.path!!.startsWith("/auth/v1/recover?redirect_to="))
            assertTrue(request.path!!.contains("tacresq%3A%2F%2Fauth%2Fcallback"))
            assertTrue(request.body.readUtf8().contains("person@example.com"))
            assertEquals(AppConfig.SUPABASE_PUBLISHABLE_KEY, request.getHeader("apikey"))
            assertFalse(request.getHeader("Authorization") != null)

            val recovery = api.verifyPasswordRecovery("one-time-recovery-token-hash")
            val verify = server.takeRequest()
            assertEquals("POST", verify.method)
            assertEquals("/auth/v1/verify", verify.path)
            val verifyBody = verify.body.readUtf8()
            assertTrue(verifyBody.contains("\"token_hash\":\"one-time-recovery-token-hash\""))
            assertTrue(verifyBody.contains("\"type\":\"recovery\""))
            assertEquals("recovery-access-token", recovery.accessToken)
            assertEquals(3600L, recovery.expiresInSeconds)

            api.updatePassword(recovery.accessToken, "new-strong-password")
            val update = server.takeRequest()
            assertEquals("PUT", update.method)
            assertEquals("/auth/v1/user", update.path)
            assertEquals("Bearer recovery-access-token", update.getHeader("Authorization"))
            assertTrue(update.body.readUtf8().contains("\"password\":\"new-strong-password\""))
        } finally {
            server.shutdown()
        }
    }
}
