package com.tacresq.app.notifications

import android.annotation.SuppressLint
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.tacresq.app.TacResqApp
import com.tacresq.app.data.model.SessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Receives minimal event data; incident details are fetched only after the user opens the app. */
class TacResqFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val app = application as? TacResqApp ?: return
        app.container.pushTokenCoordinator.onTokenRefreshed(token, app.container.repository)
    }

    @SuppressLint("MissingPermission")
    override fun onMessageReceived(message: RemoteMessage) {
        if (!PushTokenCoordinator.notificationsAllowed(this)) return

        val app = application as? TacResqApp ?: return
        val recipientProfileId = message.data["recipient_profile_id"] ?: return
        // FCM may start the process before DataStore has restored the encrypted session.
        // Wait briefly for a definitive state, then fail closed: never display a push
        // whose intended account cannot be matched to the currently authenticated user.
        val sessionState = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(SESSION_RESTORE_TIMEOUT_MILLIS) {
                app.container.repository.sessionState.first { it !is SessionState.Loading }
            }
        } ?: return
        if (!PushNotificationRecipientPolicy.shouldDisplay(recipientProfileId, sessionState)) return

        val notificationId = PushNotificationIdentity.resolveNotificationId(message.data, message.messageId)
        val recipientRole = (sessionState as? SessionState.LoggedIn)?.session?.user?.role ?: return
        // FCM is the fallback transport. It uses the same ID-based publisher as
        // Supabase Realtime so a late fallback cannot duplicate an already shown alert.
        NotificationAlertPublisher.publishFallbackPrompt(
            context = this,
            notificationId = notificationId,
            eventType = message.data["event_type"],
            role = recipientRole,
            incidentId = message.data["incident_id"],
        )
    }

    companion object {
        private const val SESSION_RESTORE_TIMEOUT_MILLIS = 5_000L
        const val EXTRA_NOTIFICATION_ID = "tacresq.notification_id"
        const val EXTRA_INCIDENT_ID = "tacresq.incident_id"
        const val EXTRA_EVENT_TYPE = "tacresq.event_type"
    }
}
