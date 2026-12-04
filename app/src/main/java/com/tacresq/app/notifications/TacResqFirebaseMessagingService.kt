package com.tacresq.app.notifications

import android.annotation.SuppressLint
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.tacresq.app.TacResQApp
import com.tacresq.app.data.model.SessionState
import java.util.concurrent.TimeUnit

/**
 * Receives minimal FCM routing metadata and immediately hands reconciliation to
 * WorkManager. The authenticated inbox RPC remains the only source of alert content.
 */
class TacResqFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val app = application as? TacResQApp ?: return
        app.container.pushTokenCoordinator.onTokenRefreshed(token, app.container.repository)
    }

    @SuppressLint("MissingPermission")
    override fun onMessageReceived(message: RemoteMessage) {
        if (!PushTokenCoordinator.notificationsAllowed(this)) return

        val recipientProfileId = message.data["recipient_profile_id"]
            ?.toLongOrNull()
            ?.takeIf { it > 0L } ?: return
        val notificationId = message.data["notification_id"]
            ?.toLongOrNull()
            ?.takeIf { it > 0L } ?: return

        val app = application as? TacResQApp ?: return
        val sessionState = app.container.repository.sessionState.value
        if (!NotificationAlertPublisher.wasDisplayed(this, notificationId.toString()) &&
            PushNotificationRecipientPolicy.shouldDisplay(recipientProfileId.toString(), sessionState)
        ) {
            val role = (sessionState as? SessionState.LoggedIn)?.session?.user?.role
            if (role != null) {
                // If auth is already restored, display a generic prompt immediately so
                // high-priority FCM remains user-visible. The worker still verifies the
                // inbox record; shared ID history prevents it from duplicating this prompt.
                NotificationAlertPublisher.publishFallbackPrompt(
                    context = this,
                    notificationId = notificationId.toString(),
                    eventType = message.data["event_type"],
                    role = role,
                    incidentId = message.data["incident_id"],
                )
            }
        }

        // Do not block this short-lived FCM callback waiting for DataStore restore
        // or a network request. WorkManager persists the hint across process death.
        enqueueReconciliation(notificationId, recipientProfileId, message.priority)
    }

    private fun enqueueReconciliation(
        notificationId: Long,
        recipientProfileId: Long,
        fcmPriority: Int,
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<FcmNotificationReconciliationWorker>()
            .setInputData(
                workDataOf(
                    FcmNotificationReconciliationWorker.KEY_NOTIFICATION_ID to notificationId,
                    FcmNotificationReconciliationWorker.KEY_RECIPIENT_PROFILE_ID to recipientProfileId,
                    FcmNotificationReconciliationWorker.KEY_ENQUEUED_AT to System.currentTimeMillis(),
                ),
            )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_RETRY_DELAY_SECONDS, TimeUnit.SECONDS)
            .apply {
                if (fcmPriority == RemoteMessage.PRIORITY_HIGH) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()

        val uniqueName = "fcm-notification-$recipientProfileId-$notificationId"
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            uniqueName,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    companion object {
        private const val INITIAL_RETRY_DELAY_SECONDS = 30L
        const val EXTRA_NOTIFICATION_ID = "tacresq.notification_id"
        const val EXTRA_INCIDENT_ID = "tacresq.incident_id"
        const val EXTRA_EVENT_TYPE = "tacresq.event_type"
    }
}
