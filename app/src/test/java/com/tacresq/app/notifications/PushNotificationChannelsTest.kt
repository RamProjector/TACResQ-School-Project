package com.tacresq.app.notifications

import com.tacresq.app.data.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushNotificationChannelsTest {
    @Test
    fun responderAndDriverAssignmentsUseEmergencyChannel() {
        listOf(Role.RESPONDER, Role.DRIVER).forEach { role ->
            assertTrue(PushNotificationChannels.isEmergencyEvent("incident_assigned", role))
            assertEquals(
                PushNotificationChannels.EMERGENCY_CHANNEL,
                PushNotificationChannels.channelFor("incident_assigned", role),
            )
        }
    }

    @Test
    fun newEmergencyRequestsUseEmergencyChannelForDispatchersOnly() {
        assertTrue(PushNotificationChannels.isEmergencyEvent("incident_request_created", Role.DISPATCHER))
        assertEquals(
            PushNotificationChannels.EMERGENCY_CHANNEL,
            PushNotificationChannels.channelFor("incident_request_created", Role.DISPATCHER),
        )
        listOf(Role.REQUESTER, Role.RESPONDER, Role.DRIVER, Role.ADMIN).forEach { role ->
            assertFalse(PushNotificationChannels.isEmergencyEvent("incident_request_created", role))
            assertEquals(
                PushNotificationChannels.ALERTS_CHANNEL,
                PushNotificationChannels.channelFor("incident_request_created", role),
            )
        }
    }

    @Test
    fun dispatcherNewRequestIsClassifiedSeparatelyFromFieldUnitAssignment() {
        assertTrue(PushNotificationChannels.isNewRequestForDispatcher("incident_request_created", Role.DISPATCHER))
        assertFalse(PushNotificationChannels.isNewRequestForDispatcher("incident_request_created", Role.RESPONDER))
        assertFalse(PushNotificationChannels.isNewRequestForDispatcher("incident_assigned", Role.DISPATCHER))
    }

    @Test
    fun requesterDispatcherAndAdminAssignmentsStayOnOrdinaryChannel() {
        listOf(Role.REQUESTER, Role.DISPATCHER, Role.ADMIN).forEach { role ->
            assertFalse(PushNotificationChannels.isEmergencyEvent("incident_assigned", role))
            assertEquals(
                PushNotificationChannels.ALERTS_CHANNEL,
                PushNotificationChannels.channelFor("incident_assigned", role),
            )
        }
    }

    @Test
    fun routineAndUnknownEventsStayOnOrdinaryChannelForEveryRole() {
        Role.values().forEach { role ->
            listOf(
                "incident_status_changed",
                "incident_message",
                "incident_request_updated",
                "incident_cancelled",
                "unknown_event",
                null,
            ).forEach { eventType ->
                assertFalse(PushNotificationChannels.isEmergencyEvent(eventType, role))
                assertEquals(
                    PushNotificationChannels.ALERTS_CHANNEL,
                    PushNotificationChannels.channelFor(eventType, role),
                )
            }
        }
    }

    @Test
    fun missingRecipientRoleFailsClosedToOrdinaryChannel() {
        assertFalse(PushNotificationChannels.isEmergencyEvent("incident_assigned", null))
        assertEquals(
            PushNotificationChannels.ALERTS_CHANNEL,
            PushNotificationChannels.channelFor("incident_assigned", null),
        )
    }
}
