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
