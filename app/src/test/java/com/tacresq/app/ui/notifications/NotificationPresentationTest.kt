package com.tacresq.app.ui.notifications

import com.tacresq.app.data.model.UserNotification
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationPresentationTest {
    private fun notification(eventType: String, title: String, body: String) = UserNotification(
        id = 1L,
        incidentId = 42L,
        eventType = eventType,
        title = title,
        body = body,
        createdAt = "2026-12-10T06:55:00Z",
        readAt = null,
    )

    @Test
    fun newRequestCardUsesShortEventFocusedCopy() {
        val presentation = notificationPresentation(
            notification(
                "incident_request_created",
                "New emergency request",
                "A new emergency request is waiting in the dispatch queue. Open TACResQ to review and assign a response unit.",
            ),
        )

        assertEquals("New emergency request", presentation.title)
        assertEquals("A new emergency request was submitted.", presentation.body)
    }

    @Test
    fun requesterCancellationCardDoesNotRepeatDispatchInstructions() {
        val presentation = notificationPresentation(
            notification(
                "incident_cancelled",
                "Requester cancelled an emergency",
                "A requester cancelled a pending emergency. Open the dispatch queue to review the updated queue.",
            ),
        )

        assertEquals("Request cancelled", presentation.title)
        assertEquals("The requester cancelled this emergency request.", presentation.body)
    }

    @Test
    fun otherIncidentEventsHaveConsistentConciseCopy() {
        assertEquals(
            NotificationPresentation("Response unit assigned", "A response unit has been assigned."),
            notificationPresentation(notification("incident_assigned", "Unit assigned", "Long server text")),
        )
        assertEquals(
            NotificationPresentation("Request status updated", "The incident status has changed."),
            notificationPresentation(notification("incident_status_changed", "Incident status updated", "Long server text")),
        )
        assertEquals(
            NotificationPresentation("Request details updated", "The requester updated the emergency details."),
            notificationPresentation(notification("incident_request_updated", "Request updated", "Long server text")),
        )
        assertEquals(
            NotificationPresentation("New incident message", "A new message is available."),
            notificationPresentation(notification("incident_message", "New incident message", "Long server text")),
        )
    }

    @Test
    fun unknownNotificationsKeepUsefulFirstSentenceWithoutNavigationInstructions() {
        val presentation = notificationPresentation(
            notification(
                "account_alert",
                "Account alert",
                "Your profile was updated. Open TACResQ to review your profile and settings.",
            ),
        )

        assertEquals("Account alert", presentation.title)
        assertEquals("Your profile was updated.", presentation.body)
    }

    @Test
    fun unknownLongBodyIsBounded() {
        val presentation = notificationPresentation(
            notification("account_alert", "Account alert", "A".repeat(180)),
        )
        assertEquals(140, presentation.body.length)
        assertEquals("…", presentation.body.takeLast(1))
    }
}
