package com.tacresq.app.data.remote

import com.google.gson.JsonParser
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SupabaseIncidentMediaStreamingTest {
    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun mediaApi(): TacIncidentMediaApi =
        SupabaseTacApi.createForTesting(
            tokenProvider = { "incident-media-session-token" },
            baseUrl = server.url("/").toString(),
        ) as TacIncidentMediaApi

    @Test
    fun createsShortLivedSignedUrlThroughAuthenticatedPrivateStorageEndpoint() = runBlocking {
        val path = "12/42/20000000-0000-4000-8000-000000000101.mp4"
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"signedURL":"/object/sign/incident-request-media/$path?token=temporary-stream-token"}""",
            ),
        )

        val url = mediaApi().createSignedIncidentMediaUrl(path)

        assertEquals(
            server.url("/storage/v1/object/sign/incident-request-media/$path?token=temporary-stream-token").toString(),
            url,
        )
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/storage/v1/object/sign/incident-request-media/$path", request.path)
        assertEquals("Bearer incident-media-session-token", request.getHeader("Authorization"))
        assertNotNull(request.getHeader("apikey"))
        assertEquals(
            900,
            JsonParser.parseString(request.body.readUtf8()).asJsonObject.get("expiresIn").asInt,
        )
        assertFalse(url.contains("incident-request-media/$path?download="))
    }

    @Test
    fun rejectsSignedUrlFromAnotherHost() = runBlocking {
        val path = "12/42/20000000-0000-4000-8000-000000000102.webm"
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"signedURL":"https://untrusted.example/object/sign/incident-request-media/$path?token=not-ours"}""",
            ),
        )

        try {
            mediaApi().createSignedIncidentMediaUrl(path)
            fail("A signed URL must remain on the configured Supabase host.")
        } catch (_: IOException) {
            // Expected: never hand a media player a URL supplied for another host.
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun rejectsNonVideoOrUntrustedStoragePathsBeforeRequestingASignedUrl() = runBlocking {
        try {
            mediaApi().createSignedIncidentMediaUrl("../private/other-account.mp4")
            fail("Invalid storage paths must not be signed.")
        } catch (_: IllegalArgumentException) {
            // Expected: the signed URL endpoint only accepts the app's strict incident path format.
        }
        assertEquals(0, server.requestCount)
    }
}
