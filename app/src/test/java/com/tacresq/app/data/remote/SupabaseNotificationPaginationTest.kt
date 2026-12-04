package com.tacresq.app.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseNotificationPaginationTest {

    @Test
    fun unreadPageUsesCallerScopedKeysetRpcAndCompositeCursor() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """[{"id":9,"incident_id":3,"event_type":"incident_assigned","title":"Assignment","body":"Review the incident.","created_at":"2026-12-05T09:00:00Z","read_at":null}]"""
                )
            )
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "current-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacNotificationApi

            val page = api.myUnreadNotificationsPage(
                limit = 100,
                beforeCreatedAt = "2026-12-05T10:00:00Z",
                beforeId = 10L,
            )

            assertEquals(1, page.size)
            assertEquals(9L, page.single().id)
            assertEquals(null, page.single().readAt)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/rest/v1/rpc/api_my_unread_notifications_page", request.path)
            assertEquals("Bearer current-session-token", request.getHeader("Authorization"))
            val body = JSONObject(request.body.readUtf8())
            assertEquals(100, body.getInt("p_limit"))
            assertEquals("2026-12-05T10:00:00Z", body.getString("p_before_created_at"))
            assertEquals(10L, body.getLong("p_before_id"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun incompleteCursorIsRejectedBeforeNetworkRequest() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val api = SupabaseTacApi.createForTesting(
                tokenProvider = { "current-session-token" },
                baseUrl = server.url("/").toString(),
            ) as TacNotificationApi

            val failure = runCatching {
                api.myUnreadNotificationsPage(
                    limit = 100,
                    beforeCreatedAt = "2026-12-05T10:00:00Z",
                    beforeId = null,
                )
            }.exceptionOrNull()

            assertTrue(failure is IllegalArgumentException)
            assertEquals(0, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
