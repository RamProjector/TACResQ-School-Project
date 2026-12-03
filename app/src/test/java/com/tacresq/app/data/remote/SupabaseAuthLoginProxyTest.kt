package com.tacresq.app.data.remote

import com.tacresq.app.AppConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException

class SupabaseAuthLoginProxyTest {
    @Test
    fun passwordSignInUsesRenderProxyThenLoadsProfileWithFreshSupabaseToken() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"fresh-login-token"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"name":"Test Requester","email":"test@example.com","role":"requester"}"""))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "stale-cached-token" },
                baseUrl = server.url("/").toString(),
            )
            val result = api.login(LoginRequest("test@example.com", "test-password"))

            val loginRequest = server.takeRequest()
            assertEquals("POST", loginRequest.method)
            assertEquals("/supabase/auth/login", loginRequest.path)
            assertNull(loginRequest.getHeader("Authorization"))
            assertNull(loginRequest.getHeader("apikey"))
            val loginBody = loginRequest.body.readUtf8()
            assertTrue(loginBody.contains("test@example.com"))
            assertTrue(loginBody.contains("test-password"))

            val profileRequest = server.takeRequest()
            assertEquals("/rest/v1/rpc/api_me", profileRequest.path)
            assertEquals("Bearer fresh-login-token", profileRequest.getHeader("Authorization"))
            assertEquals(AppConfig.SUPABASE_PUBLISHABLE_KEY, profileRequest.getHeader("apikey"))
            assertEquals("fresh-login-token", result.token)
            assertEquals(7L, result.user.id)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun renderProxyRetryAfterHeaderIsPreservedForRepositoryCooldown() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(429)
                    .addHeader("Retry-After", "900")
                    .setBody("""{"message":"Too many sign-in attempts. Please retry shortly."}"""),
            )
            val api = SupabaseTacApi.createForTesting(tokenProvider = { null }, baseUrl = server.url("/").toString())
            val failure = runCatching {
                api.login(LoginRequest("test@example.com", "test-password"))
            }.exceptionOrNull() as HttpException

            assertEquals(429, failure.code())
            assertEquals("900", failure.response()?.headers()?.get("Retry-After"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun renderBridgeProfileUsesFreshLoginTokenInsteadOfStaleCachedToken() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"fresh-login-token"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"name":"Test Requester","email":"test@example.com","role":"requester"}"""))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "stale-cached-token" },
                baseUrl = server.url("/").toString(),
                useRenderBridge = true,
            )
            val result = api.login(LoginRequest("test@example.com", "test-password"))

            val loginRequest = server.takeRequest()
            assertEquals("/supabase/auth/login", loginRequest.path)
            assertNull(loginRequest.getHeader("Authorization"))

            val profileRequest = server.takeRequest()
            assertEquals("/bridge/rpc/api_me", profileRequest.path)
            assertEquals("Bearer fresh-login-token", profileRequest.getHeader("Authorization"))
            assertEquals(7L, result.user.id)
        } finally {
            server.shutdown()
        }
    }

}
