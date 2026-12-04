package com.tacresq.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tacresq.app.TacResqApp
import com.tacresq.app.data.model.SessionState
import kotlinx.coroutines.CancellationException

/**
 * Reconciles an FCM hint against the authenticated notification inbox.
 *
 * FCM callbacks have a short execution window, so they only enqueue this durable
 * work. No title, body, token, or credential is persisted in WorkManager input.
 */
class FcmNotificationReconciliationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val notificationId = inputData.getLong(KEY_NOTIFICATION_ID, INVALID_ID)
            .takeIf { it > 0L } ?: return Result.failure()
        val recipientProfileId = inputData.getLong(KEY_RECIPIENT_PROFILE_ID, INVALID_ID)
            .takeIf { it > 0L } ?: return Result.failure()
        val enqueuedAt = inputData.getLong(KEY_ENQUEUED_AT, 0L)
        if (enqueuedAt <= 0L || System.currentTimeMillis() - enqueuedAt > MAX_PENDING_AGE_MILLIS) {
            return Result.success()
        }

        val app = applicationContext as? TacResqApp ?: return Result.retry()
        val sessionState = app.container.repository.sessionState.value
        when (sessionState) {
            SessionState.Loading, SessionState.RestoreFailed, SessionState.LoggedOut -> return Result.retry()
            is SessionState.LoggedIn -> Unit
        }
        if (!PushNotificationRecipientPolicy.shouldDisplay(recipientProfileId.toString(), sessionState)) {
            // A different account is signed in. Keep only the minimal routing hint
            // until the intended account returns or the six-hour expiry is reached.
            return Result.retry()
        }

        return try {
            val lookup = app.container.repository.myNotification(notificationId)
            if (lookup.isFailure) return Result.retry()
            // Re-check identity immediately after the network request, even when the
            // caller-scoped lookup returns no row. The account may have switched while
            // the RPC was in flight; keep the hint for the intended account to retry.
            val verifiedSessionState = app.container.repository.sessionState.value
            if (!PushNotificationRecipientPolicy.shouldDisplay(
                    recipientProfileId.toString(),
                    verifiedSessionState,
                )
            ) {
                return Result.retry()
            }
            val notification = lookup.getOrNull() ?: return Result.success()
            // The inbox RPC is caller-scoped. Still require the exact requested record
            // and unread state before showing anything derived from server content.
            if (notification.id != notificationId || notification.readAt != null) {
                return Result.success()
            }
            val role = (verifiedSessionState as? SessionState.LoggedIn)?.session?.user?.role
                ?: return Result.retry()
            if (NotificationAlertPublisher.publish(applicationContext, notification, role)) {
                Result.success()
            } else {
                // Permission/channel settings may be changed by the user; do not spin
                // a durable worker forever when Android currently blocks notifications.
                Result.success()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_NOTIFICATION_ID = "notification_id"
        const val KEY_RECIPIENT_PROFILE_ID = "recipient_profile_id"
        const val KEY_ENQUEUED_AT = "enqueued_at_epoch_ms"
        const val MAX_PENDING_AGE_MILLIS = 6L * 60L * 60L * 1000L
        private const val INVALID_ID = -1L
    }
}
