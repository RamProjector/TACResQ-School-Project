package com.tacresq.app.data.remote

import com.tacresq.app.AppConfig
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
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
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"factors":[]}"""))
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

            val factorsRequest = server.takeRequest()
            assertEquals("GET", factorsRequest.method)
            assertEquals("/auth/v1/user", factorsRequest.path)
            assertEquals("Bearer fresh-login-token", factorsRequest.getHeader("Authorization"))
            assertEquals(AppConfig.SUPABASE_PUBLISHABLE_KEY, factorsRequest.getHeader("apikey"))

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
    fun passwordSignInRequiresTotpChallengeWhenVerifiedFactorExists() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"aal1-token"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"factors":[{"id":"factor-12345678","factor_type":"totp","status":"verified"}]}"""
            ))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"challenge-12345678"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"name":"Test Requester","email":"test@example.com","role":"requester"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"aal2-token","expires_in":3600}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":7,"name":"Test Requester","email":"test@example.com","role":"requester"}"""))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi
            val login = (api as TacApi).login(LoginRequest("test@example.com", "test-password"))
            assertTrue(login.requiresMfa)
            assertEquals("factor-12345678", login.mfaFactorId)
            assertEquals("challenge-12345678", login.mfaChallengeId)

            val passwordRequest = server.takeRequest()
            assertEquals("POST", passwordRequest.method)
            assertEquals("/supabase/auth/login", passwordRequest.path)
            assertNull(passwordRequest.getHeader("Authorization"))
            val factorsRequest = server.takeRequest()
            assertEquals("GET", factorsRequest.method)
            assertEquals("/auth/v1/user", factorsRequest.path)
            assertEquals("Bearer aal1-token", factorsRequest.getHeader("Authorization"))
            val challengeRequest = server.takeRequest()
            assertEquals("/auth/v1/factors/factor-12345678/challenge", challengeRequest.path)
            assertEquals("Bearer aal1-token", challengeRequest.getHeader("Authorization"))
            val firstProfile = server.takeRequest()
            assertEquals("/rest/v1/rpc/api_me", firstProfile.path)
            assertEquals("Bearer aal1-token", firstProfile.getHeader("Authorization"))

            val verified = api.verifyLoginTotp(
                login.token,
                login.mfaFactorId!!,
                login.mfaChallengeId!!,
                "123456",
            )
            assertEquals("aal2-token", verified.token)
            assertTrue(!verified.requiresMfa)
            val verifyRequest = server.takeRequest()
            assertEquals("/auth/v1/factors/factor-12345678/verify", verifyRequest.path)
            assertEquals("Bearer aal1-token", verifyRequest.getHeader("Authorization"))
            assertTrue(verifyRequest.body.readUtf8().contains("\"code\":\"123456\""))
            val elevatedProfile = server.takeRequest()
            assertEquals("Bearer aal2-token", elevatedProfile.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }


    @Test
    fun verifiedUnsupportedFactorFailsClosedInsteadOfStartingAnAal1Session() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"aal1-token"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"factors":[{"id":"factor-12345678","factor_type":"phone","status":"verified"}]}"""
            ))
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            )
            try {
                api.login(LoginRequest("test@example.com", "test-password"))
                fail("A verified unsupported factor must not produce an authenticated app session.")
            } catch (expected: IOException) {
                assertTrue(expected.message.orEmpty().contains("cannot verify yet"))
            }
            assertEquals(2, server.requestCount)
            server.takeRequest() // Password exchange.
            val factorsRequest = server.takeRequest()
            assertEquals("/auth/v1/user", factorsRequest.path)
            assertEquals("Bearer aal1-token", factorsRequest.getHeader("Authorization"))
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
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"factors":[]}"""))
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

            val factorsRequest = server.takeRequest()
            assertEquals("/auth/v1/user", factorsRequest.path)
            assertEquals("Bearer fresh-login-token", factorsRequest.getHeader("Authorization"))

            val profileRequest = server.takeRequest()
            assertEquals("/bridge/rpc/api_me", profileRequest.path)
            assertEquals("Bearer fresh-login-token", profileRequest.getHeader("Authorization"))
            assertEquals(7L, result.user.id)
        } finally {
            server.shutdown()
        }
    }

}
