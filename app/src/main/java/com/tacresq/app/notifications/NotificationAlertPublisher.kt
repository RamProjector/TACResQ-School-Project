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
    private const val KEY_DISPLAYED_IDS = "displayed_notification_ids_ordered"
    private const val LEGACY_KEY_DISPLAYED_IDS = "displayed_notification_ids"
    private const val MAX_REMEMBERED_IDS = 200
    private const val KEY_ACTIVE_EMERGENCY_IDS = "active_emergency_notification_ids"

    fun wasDisplayed(context: Context, notificationId: String): Boolean {
        if (notificationId.isBlank()) return false
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(this) {
            return notificationId in readDisplayedIds(preferences)
        }
    }

    fun rememberAsExisting(context: Context, notificationId: String) {
        if (notificationId.isBlank()) return
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(this) {
            val displayed = readDisplayedIds(preferences)
            if (notificationId in displayed) return
            displayed.add(notificationId)
            trimOldest(displayed)
            persistDisplayedIds(preferences, displayed)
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

    fun publishEmergencyAlarm(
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
        ongoing = true,
    )

    fun cancelEmergencyAlarm(context: Context, notificationId: Long) {
        if (notificationId < 1) return
        NotificationManagerCompat.from(context).cancel(
            PushNotificationIdentity.notificationManagerTag(notificationId.toString()),
            0,
        )
    }

    fun reconcileEmergencyAlarms(
        context: Context,
        notifications: List<UserNotification>,
        role: Role,
    ): Boolean {
        val appContext = context.applicationContext
        PushNotificationChannels.ensure(appContext)
        val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val previousIds = preferences.getStringSet(KEY_ACTIVE_EMERGENCY_IDS, emptySet()).orEmpty()
        if (!PushNotificationChannels.emergencyAlertsEnabled(appContext)) {
            previousIds.forEach { id ->
                NotificationManagerCompat.from(appContext).cancel(
                    PushNotificationIdentity.notificationManagerTag(id),
                    0,
                )
            }
            preferences.edit().putStringSet(KEY_ACTIVE_EMERGENCY_IDS, emptySet()).apply()
            return false
        }

        val activeIds = notifications.map { it.id.toString() }.toSet()
        (previousIds - activeIds).forEach { id ->
            NotificationManagerCompat.from(appContext).cancel(
                PushNotificationIdentity.notificationManagerTag(id),
                0,
            )
        }
        notifications.forEach { notification ->
            runCatching { publishEmergencyAlarm(appContext, notification, role) }
        }
        preferences.edit().putStringSet(KEY_ACTIVE_EMERGENCY_IDS, activeIds).apply()
        // One failed notification post must not silence the independent alarm
        // for another actionable incident. App/channel settings remain the gate.
        return PushNotificationChannels.emergencyAlertsAudible(appContext)
    }

    fun publishFallbackPrompt(
        context: Context,
        notificationId: String,
        eventType: String?,
        role: Role,
        incidentId: String?,
    ): Boolean {
        val newRequest = PushNotificationChannels.isNewRequestForDispatcher(eventType, role)
        val emergency = PushNotificationChannels.isEmergencyEvent(eventType, role)
        return publish(
            context = context,
            notificationId = notificationId,
            eventType = eventType,
            role = role,
            title = when {
                newRequest -> "New emergency request"
                emergency -> "Emergency assignment"
                else -> "TACResQ alert"
            },
            body = when {
                newRequest -> "A new emergency request is waiting in the dispatch queue. Open TACResQ to review and assign a response unit."
                emergency -> "A new incident has been assigned. Open TACResQ to review the details."
                else -> "Open TACResQ to review a new incident update."
            },
            incidentId = incidentId,
        )
    }

    /**
     * SharedPreferences StringSet does not promise iteration order. Persist the
     * bounded history as a JSON array so eviction is genuinely oldest-first.
     * Migrate the legacy set on first read; IDs remain local to this installation.
     */
    private fun readDisplayedIds(preferences: android.content.SharedPreferences): LinkedHashSet<String> {
        val ordered = preferences.getString(KEY_DISPLAYED_IDS, null)
        if (!ordered.isNullOrBlank()) {
            return try {
                val array = org.json.JSONArray(ordered)
                LinkedHashSet<String>(array.length()).apply {
                    for (index in 0 until array.length()) {
                        array.optString(index).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            } catch (_: Exception) {
                linkedSetOf()
            }
        }
        return LinkedHashSet(preferences.getStringSet(LEGACY_KEY_DISPLAYED_IDS, emptySet()).orEmpty())
    }

    private fun trimOldest(ids: LinkedHashSet<String>) {
        while (ids.size > MAX_REMEMBERED_IDS) {
            val iterator = ids.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun persistDisplayedIds(
        preferences: android.content.SharedPreferences,
        ids: LinkedHashSet<String>,
    ) {
        val array = org.json.JSONArray()
        ids.forEach(array::put)
        preferences.edit()
            .putString(KEY_DISPLAYED_IDS, array.toString())
            .remove(LEGACY_KEY_DISPLAYED_IDS)
            .apply()
    }

    private fun publish(
        context: Context,
        notificationId: String,
        eventType: String?,
        role: Role,
        title: String,
        body: String,
        incidentId: String?,
        ongoing: Boolean = false,
    ): Boolean {
        if (notificationId.isBlank() || !PushTokenCoordinator.notificationsAllowed(context)) return false
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        synchronized(this) {
            val displayed = readDisplayedIds(preferences)
            // Realtime and FCM share one handled-ID history. Baseline history is
            // intentionally suppressed too, so never re-display a known ID.
            if (notificationId in displayed && !ongoing) return true

            PushNotificationChannels.ensure(context)
            val channelId = PushNotificationChannels.channelFor(eventType, role)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = context.getSystemService(android.app.NotificationManager::class.java)
                    .getNotificationChannel(channelId)
                if (channel?.importance == android.app.NotificationManager.IMPORTANCE_NONE) return false
                if (ongoing && channelId != PushNotificationChannels.EMERGENCY_CHANNEL) return false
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
                // Keep incident-specific titles and descriptions off the lock screen.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    NotificationCompat.Builder(context, channelId)
                        .setSmallIcon(com.tacresq.app.R.drawable.ic_tacresq_emergency_launcher)
                        .setContentTitle("TACResQ emergency alert")
                        .setContentText("Open TACResQ to view emergency details.")
                        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                        .build(),
                )
                .setAutoCancel(!ongoing)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(ongoing)
                .setCategory(if (ongoing) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
                .setPriority(if (emergency) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            if (ongoing) {
                val acknowledgeIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    data = Uri.parse("tacresq://notifications/$notificationId/acknowledge")
                    putExtra(TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID, notificationId)
                    putExtra(PushNotificationTap.EXTRA_ACKNOWLEDGE_ALERT, true)
                }
                val acknowledgePendingIntent = PendingIntent.getActivity(
                    context,
                    "ack:$notificationId".hashCode(),
                    acknowledgeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                notification.addAction(0, "Acknowledge", acknowledgePendingIntent)
            }
            val builtNotification = notification.build()

            return try {
                NotificationManagerCompat.from(context).notify(
                    PushNotificationIdentity.notificationManagerTag(notificationId),
                    0,
                    builtNotification,
                )
                displayed.add(notificationId)
                trimOldest(displayed)
                persistDisplayedIds(preferences, displayed)
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
