package com.tacresq.app.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tacresq.app.MainActivity
import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.UserNotification

/**
 * Single Android alert publisher shared by Realtime and FCM.
 *
 * Notification IDs are the idempotency key across transports and process restarts.
 * The notification inbox remains authoritative; this class only renders a verified
 * notification or a minimal FCM fallback prompt.
 */
object NotificationAlertPublisher {
    private const val PREFERENCES = "tacresq_notification_delivery"
    private const val KEY_DISPLAYED_IDS = "displayed_notification_ids"
    private const val MAX_REMEMBERED_IDS = 200

    fun wasDisplayed(context: Context, notificationId: String): Boolean {
        if (notificationId.isBlank()) return false
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(this) {
            return notificationId in preferences.getStringSet(KEY_DISPLAYED_IDS, emptySet()).orEmpty()
        }
    }

    fun rememberAsExisting(context: Context, notificationId: String) {
        if (notificationId.isBlank()) return
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(this) {
            val displayed = preferences.getStringSet(KEY_DISPLAYED_IDS, emptySet()).orEmpty()
            if (notificationId in displayed) return
            preferences.edit().putStringSet(
                KEY_DISPLAYED_IDS,
                (displayed + notificationId).toList().takeLast(MAX_REMEMBERED_IDS).toSet(),
            ).apply()
        }
    }

    fun publish(
        context: Context,
        notification: UserNotification,
        role: Role,
    ): Boolean = publish(
        context = context,
        notificationId = notification.id.toString(),
        eventType = notification.eventType,
        role = role,
        title = notification.title.orEmpty(),
        body = notification.body.orEmpty(),
        incidentId = notification.incidentId?.toString(),
    )

    fun publishFallbackPrompt(
        context: Context,
        notificationId: String,
        eventType: String?,
        role: Role,
        incidentId: String?,
    ): Boolean {
        val emergency = PushNotificationChannels.isEmergencyEvent(eventType, role)
        return publish(
            context = context,
            notificationId = notificationId,
            eventType = eventType,
            role = role,
            title = if (emergency) "Emergency assignment" else "TACResQ alert",
            body = if (emergency) {
                "A new incident has been assigned. Open TACResQ to review the details."
            } else {
                "Open TACResQ to review a new incident update."
            },
            incidentId = incidentId,
        )
    }

    private fun publish(
        context: Context,
        notificationId: String,
        eventType: String?,
        role: Role,
        title: String,
        body: String,
        incidentId: String?,
    ): Boolean {
        if (notificationId.isBlank() || !PushTokenCoordinator.notificationsAllowed(context)) return false
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(this) {
            val displayed = preferences.getStringSet(KEY_DISPLAYED_IDS, emptySet()).orEmpty()
            // Already displayed by either transport: safe to acknowledge it to the server.
            if (notificationId in displayed) return true

            PushNotificationChannels.ensure(context)
            val channelId = PushNotificationChannels.channelFor(eventType, role)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = context.getSystemService(android.app.NotificationManager::class.java)
                    .getNotificationChannel(channelId)
                if (channel?.importance == android.app.NotificationManager.IMPORTANCE_NONE) return false
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                data = Uri.Builder()
                    .scheme("tacresq")
                    .authority("notification")
                    .appendPath(notificationId)
                    .build()
                putExtra(TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(TacResqFirebaseMessagingService.EXTRA_INCIDENT_ID, incidentId)
                putExtra(TacResqFirebaseMessagingService.EXTRA_EVENT_TYPE, eventType)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val emergency = PushNotificationChannels.isEmergencyEvent(eventType, role)
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(com.tacresq.app.R.drawable.ic_tacresq_emergency_launcher)
                .setContentTitle(title.ifBlank { "TACResQ alert" })
                .setContentText(body.ifBlank { "Open TACResQ to review a new incident update." })
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(if (emergency) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .build()

            return try {
                NotificationManagerCompat.from(context).notify(
                    PushNotificationIdentity.notificationManagerTag(notificationId),
                    0,
                    notification,
                )
                val updated = (displayed + notificationId).toList().takeLast(MAX_REMEMBERED_IDS).toSet()
                preferences.edit().putStringSet(KEY_DISPLAYED_IDS, updated).apply()
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
