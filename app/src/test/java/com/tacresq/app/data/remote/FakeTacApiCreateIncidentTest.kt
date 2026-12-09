package com.tacresq.app.data.remote

import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import java.time.Instant
import java.util.UUID

class FakeTacApiCreateIncidentTest {
    @Test
    fun acceptsManualMapPinAndPersistsTheCompleteRequest() = runTest {
        val api = requesterApi()
        val request = validRequest().copy(
            locationSource = "manual",
            latitude = 11.2443,
            longitude = 125.0030,
            accuracyM = null,
            locationRecordedAt = Instant.now().toString(),
            locationNotes = "Main entrance, second floor",
        )

        val created = api.createIncident(request)

        assertEquals(IncidentStatus.PENDING, created.status)
        assertEquals(request.type, created.type)
        assertEquals(request.description, created.description)
        assertEquals(request.latitude, created.latitude)
        assertEquals(request.longitude, created.longitude)
        assertEquals("manual", created.locationSource)
        assertEquals(request.locationNotes, created.locationNotes)
        assertTrue(api.myIncidents().any { it.id == created.id })
    }

    @Test
    fun rejectsPinlessAndInvalidNewRequestsBeforeCreatingAnIncident() = runTest {
        val api = requesterApi()

        expectHttpCode(422) { api.createIncident(validRequest().copy(latitude = null, longitude = null)) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(latitude = 91.0)) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(longitude = 181.0)) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(locationSource = "none")) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(locationRecordedAt = null)) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(locationRecordedAt = "not-a-timestamp")) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(locationSource = "manual")) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(accuracyM = -1f)) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(accuracyM = 100_001f)) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(description = "x".repeat(2_001))) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(locationNotes = "x".repeat(501))) }
        expectHttpCode(422) { api.createIncident(validRequest().copy(type = IncidentType.OTHER, description = "  ")) }

        assertTrue(api.myIncidents().isEmpty())
    }

    @Test
    fun rejectsStaleAndFarFutureLocationTimestamps() = runTest {
        val api = requesterApi()
        expectHttpCode(422) {
            api.createIncident(
                validRequest().copy(
                    locationRecordedAt = Instant.now().minusSeconds(16 * 60L).toString(),
                ),
            )
        }
        expectHttpCode(422) {
            api.createIncident(
                validRequest().copy(
                    locationRecordedAt = Instant.now().plusSeconds(6 * 60L).toString(),
                ),
            )
        }
        assertTrue(api.myIncidents().isEmpty())
    }

    @Test
    fun rejectedAttemptDoesNotConsumeRequestIdAndCorrectedRetryCanSucceed() = runTest {
        val api = requesterApi()
        val request = validRequest().copy(latitude = null, longitude = null)

        expectHttpCode(422) { api.createIncident(request) }

        val corrected = request.copy(
            latitude = 11.2443,
            longitude = 125.0030,
            accuracyM = null,
            locationSource = "manual",
        )
        val created = api.createIncident(corrected)
        assertEquals(IncidentStatus.PENDING, created.status)
        assertEquals(1, api.myIncidents().size)
    }

    @Test
    fun acceptedRequestRetryReturnsOriginalIncidentAndRejectsChangedPayload() = runTest {
        val api = requesterApi()
        val request = validRequest()

        val first = api.createIncident(request)
        val retry = api.createIncident(request)
        assertEquals(first.id, retry.id)
        assertEquals(1, api.myIncidents().size)

        expectHttpCode(409) {
            api.createIncident(request.copy(description = "A different emergency"))
        }
    }

    @Test
    fun acceptedRetryTreatsTrimmedAndBlankTextLikeTheLiveRpc() = runTest {
        val api = requesterApi()
        val request = validRequest().copy(
            description = "  Medical assistance needed  ",
            locationNotes = "  Near the public market  ",
        )

        val first = api.createIncident(request)
        val retry = api.createIncident(
            request.copy(
                description = "Medical assistance needed",
                locationNotes = "Near the public market",
            ),
        )

        assertEquals(first.id, retry.id)
        assertEquals("Medical assistance needed", first.description)
        assertEquals("Near the public market", first.locationNotes)
        assertEquals(1, api.myIncidents().size)
    }

    @Test
    fun acceptedRetryTreatsWhitespaceOnlyOptionalTextAsNull() = runTest {
        val api = requesterApi()
        val request = validRequest().copy(description = "   ", locationNotes = "   ")

        val first = api.createIncident(request)
        val retry = api.createIncident(request.copy(description = null, locationNotes = null))

        assertEquals(first.id, retry.id)
        assertEquals(null, first.description)
        assertEquals(null, first.locationNotes)
        assertEquals(1, api.myIncidents().size)
    }

    @Test
    fun requesterCannotCreateASecondActiveRequest() = runTest {
        val api = requesterApi()
        val first = api.createIncident(validRequest())

        expectHttpCode(422) {
            api.createIncident(validRequest().copy(clientRequestId = UUID.randomUUID().toString()))
        }

        assertEquals(1, api.myIncidents().size)
        assertTrue(first.id > 0L)
    }

    private suspend fun requesterApi(): FakeTacApi {
        var token: String? = null
        val api = FakeTacApi(tokenProvider = { token })
        token = api.login(LoginRequest("requester@demo.com", "demo123")).token
        return api
    }

    private fun validRequest() = CreateIncidentRequest(
        type = IncidentType.MEDICAL,
        description = "Medical assistance needed",
        latitude = 11.2443,
        longitude = 125.0030,
        accuracyM = 12f,
        locationNotes = "Near the public market",
        locationRecordedAt = Instant.now().toString(),
        locationSource = "gps",
        clientRequestId = UUID.randomUUID().toString(),
    )

    private suspend fun expectHttpCode(code: Int, action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull()
        assertTrue("Expected HTTP $code but received $failure", failure is HttpException)
        assertEquals(code, (failure as HttpException).code())
    }
}
