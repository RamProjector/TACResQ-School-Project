package com.tacresq.app.data.remote

import com.tacresq.app.AppConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseAccountApiTest {
    @Test
    fun updateMyProfileUsesAuthenticatedSelfServiceRpc() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"id":42,"name":"Updated Name","email":"person@example.com","phone":"+639171234567","role":"requester"}""",
                ),
            )
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "account-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacAccountApi

            val updated = api.updateMyProfile("Updated Name", "+639171234567")
            val request = server.takeRequest()

            assertEquals("Updated Name", updated.name)
            assertEquals("+639171234567", updated.phone)
            assertEquals("POST", request.method)
            assertEquals("/rest/v1/rpc/api_update_my_profile", request.path)
            assertEquals("Bearer account-session-token", request.getHeader("Authorization"))
            assertEquals(AppConfig.SUPABASE_PUBLISHABLE_KEY, request.getHeader("apikey"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"p_name\":\"Updated Name\""))
            assertTrue(body.contains("\"p_phone\":\"+639171234567\""))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun emailChangeUsesAuthenticatedAuthEndpointAndPendingEmailIsReadable() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"new_email":"new-person@example.com"}"""),
            )
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"new_email":"new-person@example.com","factors":[]}"""),
            )
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "account-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacAccountApi

            assertEquals("new-person@example.com", api.requestEmailChange("New-Person@example.com"))
            val update = server.takeRequest()
            assertEquals("PUT", update.method)
            assertTrue(update.path!!.startsWith("/auth/v1/user?redirect_to="))
            assertTrue(update.path!!.contains("tacresq%3A%2F%2Fauth%2Fcallback"))
            assertEquals("Bearer account-session-token", update.getHeader("Authorization"))
            assertTrue(update.body.readUtf8().contains("\"email\":\"new-person@example.com\""))

            assertEquals("new-person@example.com", api.pendingEmailChange())
            val refresh = server.takeRequest()
            assertEquals("GET", refresh.method)
            assertEquals("/auth/v1/user", refresh.path)
            assertEquals("Bearer account-session-token", refresh.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun invalidEmailIsRejectedBeforeNetworkRequest() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "account-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacAccountApi

            val failure = runCatching { api.requestEmailChange("not-an-email") }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertEquals(0, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
