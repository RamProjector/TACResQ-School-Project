package com.tacresq.app.ui.notifications

import com.tacresq.app.data.model.UserNotification

/**
 * Short, event-focused copy for inbox cards. The durable notification payload remains
 * untouched so the full server record is still available to incident detail screens,
 * audit/debugging, search, and future notification clients.
 */
internal data class NotificationPresentation(
    val title: String,
    val body: String,
)

internal fun notificationPresentation(notification: UserNotification): NotificationPresentation {
    val fallbackTitle = notification.title.orEmpty().ifBlank { "Notification" }
    val fallbackBody = compactNotificationBody(notification.body.orEmpty())
    return when (notification.eventType.orEmpty()) {
        "incident_request_created" -> NotificationPresentation(
            title = "New emergency request",
            body = "A new emergency request was submitted.",
        )
        "incident_cancelled" -> NotificationPresentation(
            title = "Request cancelled",
            body = "The requester cancelled this emergency request.",
        )
        "incident_assigned" -> NotificationPresentation(
            title = "Response unit assigned",
            body = "A response unit has been assigned.",
        )
        "incident_status_changed" -> NotificationPresentation(
            title = "Request status updated",
            body = "The incident status has changed.",
        )
        "incident_request_updated" -> NotificationPresentation(
            title = "Request details updated",
            body = "The requester updated the emergency details.",
        )
        "incident_message" -> NotificationPresentation(
            title = "New incident message",
            body = "A new message is available.",
        )
        else -> NotificationPresentation(fallbackTitle, fallbackBody)
    }
}

/** Keep unknown/account alerts readable without repeating navigation instructions. */
private fun compactNotificationBody(raw: String): String {
    val cleaned = raw.orEmpty()
        .replace(Regex("(?i)\\s*open TACResQ[^.]*\\.?"), "")
        .replace(Regex("(?i)\\s*review the updated queue[^.]*\\.?"), "")
        .trim()
    if (cleaned.isBlank()) return "Open TACResQ to view this update."
    val sentenceBoundary = Regex("(?<=[.!?])\\s+").find(cleaned)?.range?.first
    val firstSentence = (sentenceBoundary?.let { cleaned.substring(0, it) } ?: cleaned).trim()
    val concise = firstSentence.ifBlank { cleaned }
    return if (concise.length <= 140) concise else concise.take(137).trimEnd() + "…"
}
