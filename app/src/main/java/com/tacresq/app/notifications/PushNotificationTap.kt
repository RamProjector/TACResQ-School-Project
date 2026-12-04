package com.tacresq.app.notifications

import android.content.Intent

/**
 * A push tap is only a locator for the authenticated notification inbox.
 * It is never treated as proof that the current user may access an incident.
 */
data class PushNotificationTap(
    val notificationId: String,
    val acknowledge: Boolean = false,
) {
    companion object {
        const val EXTRA_ACKNOWLEDGE_ALERT = "com.tacresq.app.extra.ACKNOWLEDGE_ALERT"

        fun from(intent: Intent?): PushNotificationTap? {
            val id = intent?.getStringExtra(TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID)
                ?.takeIf(PushNotificationIdentity::isValidNotificationId)
                ?: return null
            return PushNotificationTap(id, intent.getBooleanExtra(EXTRA_ACKNOWLEDGE_ALERT, false))
        }
    }
}
