package com.tacresq.app.data.remote

import com.tacresq.app.AppConfig
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseMfaTest {

    @Test
    fun restoredAal1SessionWithVerifiedTotpRequiresChallengeBeforeAppAccess() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"factors":[{"id":"factor-12345678","factor_type":"totp","status":"verified"}]}"""
            ))
            val token = jwtWithAal("aal1")
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            assertTrue(api.requiresMfaForSession(token))
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/auth/v1/user", request.path)
            assertEquals("Bearer $token", request.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }



    @Test
    fun restoredAal1SessionWithoutVerifiedFactorsCanContinue() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"factors":[]}"""))
            val token = jwtWithAal("aal1")
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            assertTrue(!api.requiresMfaForSession(token))
            assertEquals("/auth/v1/user", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun malformedRestoredSessionRequiresReauthentication() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            assertTrue(api.requiresMfaForSession("not-a-jwt"))
            assertEquals(0, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun restoredAal2SessionWithVerifiedFactorDoesNotNeedAnotherChallenge() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"factors":[{"id":"factor-12345678","factor_type":"totp","status":"verified"}]}"""
            ))
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            assertTrue(!api.requiresMfaForSession(jwtWithAal("aal2")))
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/auth/v1/user", request.path)
            assertEquals("Bearer ${jwtWithAal("aal2")}", request.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun staleAal2SessionAfterLastFactorRemovalRequiresFreshSignIn() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"factors":[]}"""))
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { null },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            assertTrue(api.requiresMfaForSession(jwtWithAal("aal2")))
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/auth/v1/user", request.path)
        } finally {
            server.shutdown()
        }
    }

    private fun jwtWithAal(aal: String): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"user-123","aal":"$aal"}""".toByteArray())
        return "$header.$payload.signature"
    }

    @Test
    fun enrollAndVerifyTotpUsesChallengeAndReturnsElevatedSessionToken() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"factors":[{"id":"factor-12345678","factor_type":"totp","status":"verified","friendly_name":"Phone"}]}"""
            ))
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"id":"factor-12345678","totp":{"secret":"JBSWY3DPEHPK3PXP","uri":"otpauth://totp/TACResQ:user?secret=JBSWY3DPEHPK3PXP","qr_code":"data:image/svg+xml;base64,AA=="}}"""
            ))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"challenge-123"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"access_token":"${jwtWithAal("aal2")}","expires_in":3600}"""
            ))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "current-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            val factors = api.totpFactors()
            assertEquals(1, factors.size)
            assertEquals("verified", factors.single().status)
            val listRequest = server.takeRequest()
            assertEquals("GET", listRequest.method)
            assertEquals("/auth/v1/user", listRequest.path)
            assertEquals("Bearer current-session-token", listRequest.getHeader("Authorization"))

            val enrollment = api.enrollTotp()
            assertEquals("factor-12345678", enrollment.factorId)
            assertEquals("JBSWY3DPEHPK3PXP", enrollment.secret)
            val enrollRequest = server.takeRequest()
            assertEquals("POST", enrollRequest.method)
            assertEquals("/auth/v1/factors", enrollRequest.path)
            assertTrue(enrollRequest.body.readUtf8().contains("\"factor_type\":\"totp\""))

            val elevated = api.verifyTotpEnrollment(enrollment.factorId, "123456")
            assertEquals(jwtWithAal("aal2"), elevated)
            val challengeRequest = server.takeRequest()
            assertEquals("/auth/v1/factors/factor-12345678/challenge", challengeRequest.path)
            assertEquals("POST", challengeRequest.method)
            val verifyRequest = server.takeRequest()
            assertEquals("/auth/v1/factors/factor-12345678/verify", verifyRequest.path)
            val verifyBody = verifyRequest.body.readUtf8()
            assertTrue(verifyBody.contains("\"challenge_id\":\"challenge-123\""))
            assertTrue(verifyBody.contains("\"code\":\"123456\""))
            assertEquals(AppConfig.SUPABASE_PUBLISHABLE_KEY, verifyRequest.getHeader("apikey"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun disablingTotpVerifiesCurrentCodeBeforeDeletingFactorWithElevatedToken() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"challenge-456"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"access_token":"${jwtWithAal("aal2")}","expires_in":3600}"""
            ))
            server.enqueue(MockResponse().setResponseCode(204))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "old-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            val token = api.disableTotp("factor-22222222", "654321")
            assertEquals(jwtWithAal("aal2"), token)
            server.takeRequest()
            server.takeRequest()
            val deleteRequest = server.takeRequest()
            assertEquals("DELETE", deleteRequest.method)
            assertEquals("/auth/v1/factors/factor-22222222", deleteRequest.path)
            assertEquals("Bearer " + jwtWithAal("aal2"), deleteRequest.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }
    @Test
    fun pendingFactorCanBeCancelledWithoutChallengingExistingVerifiedFactor() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody(
                """{"factors":[
                    {"id":"factor-verified1","factor_type":"totp","status":"verified"},
                    {"id":"factor-pending1","factor_type":"totp","status":"unverified"}
                ]}"""
            ))
            server.enqueue(MockResponse().setResponseCode(204))

            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "current-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacMfaApi

            api.cancelPendingTotp("factor-pending1")

            val listRequest = server.takeRequest()
            assertEquals("GET", listRequest.method)
            assertEquals("/auth/v1/user", listRequest.path)
            val deleteRequest = server.takeRequest()
            assertEquals("DELETE", deleteRequest.method)
            assertEquals("/auth/v1/factors/factor-pending1", deleteRequest.path)
            assertEquals("Bearer current-session-token", deleteRequest.getHeader("Authorization"))
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

}
