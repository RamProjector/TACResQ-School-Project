package com.tacresq.app.data.remote

import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class FakeTacApiNotificationTest {
    @Test
    fun assignmentAndStatusNotificationsAreRecipientScopedAndReadIsIdempotent() = runBlocking {
        var currentToken: String? = null
        val api = FakeTacApi(tokenProvider = { currentToken })

        val requesterSession = api.login(LoginRequest("requester@demo.com", "demo123"))
        currentToken = requesterSession.token
        val incident = api.createIncident(
            CreateIncidentRequest(
                type = IncidentType.MEDICAL,
                description = "Synthetic notification test",
                latitude = 11.244,
                longitude = 125.003,
                accuracyM = 8f,
                locationRecordedAt = Instant.now().toString(),
                clientRequestId = UUID.randomUUID().toString(),
            ),
        )

        val secondRequesterSession = api.register(
            RegisterRequest(
                name = "Second requester",
                email = "requester.two@example.test",
                phone = "09201234567",
                password = "demo12345",
            ),
        )
        currentToken = secondRequesterSession.token
        val secondIncident = api.createIncident(
            CreateIncidentRequest(
                type = IncidentType.FIRE,
                description = "Second synthetic notification test",
                latitude = 11.245,
                longitude = 125.004,
                accuracyM = 9f,
                locationRecordedAt = Instant.now().toString(),
                clientRequestId = UUID.randomUUID().toString(),
            ),
        )

        val dispatcherSession = api.login(LoginRequest("dispatcher@demo.com", "demo123"))
        currentToken = dispatcherSession.token
        val dispatcherAlerts = api.myUnacknowledgedEmergencyAlertsPage(100, null, null)
        assertEquals(2, dispatcherAlerts.size)
        val acknowledgedRequestId = dispatcherAlerts.single { it.incidentId == secondIncident.id }.id
        assertTrue(api.acknowledgeEmergencyNotification(acknowledgedRequestId))
        val remainingDispatcherAlerts = api.myUnacknowledgedEmergencyAlertsPage(100, null, null)
        assertEquals(1, remainingDispatcherAlerts.size)
        assertEquals(incident.id, remainingDispatcherAlerts.single().incidentId)
        assertFalse(remainingDispatcherAlerts.any { it.id == acknowledgedRequestId })
        val acknowledgedRequest = api.myNotification(acknowledgedRequestId)
        assertNotNull(acknowledgedRequest?.acknowledgedAt)
        assertEquals(null, acknowledgedRequest?.readAt)

        val responderSession = api.login(LoginRequest("responder@demo.com", "demo123"))
        currentToken = responderSession.token
        api.setDutyStatus(DutyStatusRequest(DutyStatus.AVAILABLE))

        currentToken = dispatcherSession.token
        api.assignIncidentTeam(incident.id, AssignIncidentTeamRequest(listOf(responderSession.user.id)))
        assertTrue(api.myUnacknowledgedEmergencyAlertsPage(100, null, null).isEmpty())

        currentToken = requesterSession.token
        val requesterAssignmentAlerts = api.myNotifications(50)
        assertEquals(1, requesterAssignmentAlerts.size)
        assertEquals("incident_assigned", requesterAssignmentAlerts.single().eventType)
        assertEquals("Response unit assigned", requesterAssignmentAlerts.single().title)
        val requesterAlertId = requesterAssignmentAlerts.single().id

        currentToken = responderSession.token
        val responderAlerts = api.myNotifications(50)
        assertEquals(1, responderAlerts.size)
        assertEquals("New incident assignment", responderAlerts.single().title)
        assertFalse(api.markNotificationRead(requesterAlertId))
        assertTrue(api.markNotificationRead(responderAlerts.single().id))
        assertTrue(api.markNotificationRead(responderAlerts.single().id))
        assertNotNull(api.myNotifications(50).single().readAt)
        val readButUnacknowledged = api.myUnacknowledgedEmergencyAlertsPage(100, null, null)
        assertEquals(1, readButUnacknowledged.size)
        assertEquals(responderAlerts.single().id, readButUnacknowledged.single().id)

        // Shared incident progress is advanced by dispatch, not by an individual responder.
        currentToken = dispatcherSession.token
        api.updateIncidentStatus(incident.id, UpdateStatusRequest(IncidentStatus.EN_ROUTE))
        currentToken = responderSession.token
        val stillUnacknowledgedAfterAcceptance = api.myUnacknowledgedEmergencyAlertsPage(100, null, null)
        assertEquals(1, stillUnacknowledgedAfterAcceptance.size)
        assertEquals(responderAlerts.single().id, stillUnacknowledgedAfterAcceptance.single().id)
        assertTrue(api.acknowledgeEmergencyNotification(responderAlerts.single().id))
        assertTrue(api.myUnacknowledgedEmergencyAlertsPage(100, null, null).isEmpty())
        val acknowledgedResponderAlert = api.myNotification(responderAlerts.single().id)
        assertNotNull(acknowledgedResponderAlert?.acknowledgedAt)
        assertNotNull(acknowledgedResponderAlert?.readAt)

        currentToken = requesterSession.token
        val requesterAfterStatusChange = api.myNotifications(50)
        assertEquals(2, requesterAfterStatusChange.size)
        assertTrue(requesterAfterStatusChange.any { it.eventType == "incident_status_changed" })
        assertTrue(requesterAfterStatusChange.any { it.title == "Response unit assigned" && it.readAt == null })
    }
}
