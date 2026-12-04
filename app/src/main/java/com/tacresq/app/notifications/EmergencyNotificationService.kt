package com.tacresq.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.app.ServiceCompat
import com.tacresq.app.R
import com.tacresq.app.AppConfig
import com.tacresq.app.TacResqApp
import com.tacresq.app.data.realtime.RealtimeConnectionState
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.SessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * App-wide primary notification listener. This service, not the inbox screen, owns
 * the Supabase Realtime connection for dispatchers and for responders/drivers
 * who are signed in and on duty.
 *
 * Realtime payloads are hints only. Every alert is loaded from the caller-scoped
 * notification RPC before being shown. Reconnect hints reconcile missed records.
 */
class EmergencyNotificationService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var activeProfileId: Long? = null
    private val refreshMutex = Mutex()
    private val emergencyAlarmTracker = EmergencyAlarmTracker()
    private var emergencyAlarmPlayer: MediaPlayer? = null
    private var emergencyAudioManager: AudioManager? = null
    private var emergencyAudioFocusRequest: AudioFocusRequest? = null
    @Volatile
    private var emergencyAlarmShouldPlay = false
    @Volatile
    private var hasEmergencyAudioFocus = false
    private val emergencyAudioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasEmergencyAudioFocus = true
                if (emergencyAlarmShouldPlay) {
                    runCatching { emergencyAlarmPlayer?.start() }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasEmergencyAudioFocus = false
                emergencyAlarmPlayer?.let { player ->
                    runCatching { player.release() }
                }
                emergencyAlarmPlayer = null
                abandonEmergencyAudioFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                hasEmergencyAudioFocus = false
                runCatching { emergencyAlarmPlayer?.pause() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureMonitoringChannel()
        startForegroundCompat(buildMonitoringNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_REFRESH && monitorJob?.isActive == true) {
            val profileId = activeProfileId
            if (profileId != null) {
                serviceScope.launch {
                    val container = (application as? TacResqApp)?.container ?: return@launch
                    val sessionState = container.repository.sessionState.first { it !is SessionState.Loading }
                    val user = (sessionState as? SessionState.LoggedIn)?.session?.user
                    if (
                        user != null &&
                        user.id == profileId &&
                        (user.role == Role.DISPATCHER ||
                            (user.role in setOf(Role.RESPONDER, Role.DRIVER) &&
                                user.dutyStatus != null && user.dutyStatus != DutyStatus.OFF_DUTY))
                    ) {
                        refreshAndPublish(container, user.id, user.role)
                    }
                }
            }
            return START_STICKY
        }
        val requestedProfileId = intent
            ?.getLongExtra(EXTRA_PROFILE_ID, INVALID_PROFILE_ID)
            ?.takeIf { it > 0L }
        if (monitorJob?.isActive == true) {
            if (requestedProfileId == null || requestedProfileId == activeProfileId) {
                return START_STICKY
            }
            monitorJob?.cancel()
            (application as? TacResqApp)?.container?.notificationRealtime?.stop()
            monitorJob = null
        }
        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch {
                val app = application as? TacResqApp ?: run {
                    stopSelf()
                    return@launch
                }
                val container = app.container
                val sessionState = container.repository.sessionState.first { it !is SessionState.Loading }
                val session = (sessionState as? SessionState.LoggedIn)?.session
                val user = session?.user ?: run {
                    stopSelf()
                    return@launch
                }
                if (requestedProfileId != null && user.id != requestedProfileId) {
                    stopSelf()
                    return@launch
                }
                val isDispatcher = user.role == Role.DISPATCHER
                val isFieldUnit = user.role == Role.RESPONDER || user.role == Role.DRIVER
                val eligible = AppConfig.USE_SUPABASE_API &&
                    (isDispatcher || (isFieldUnit &&
                        user.dutyStatus != null &&
                        user.dutyStatus != DutyStatus.OFF_DUTY))
                if (!eligible) {
                    stopSelf()
                    return@launch
                }
                activeProfileId = user.id

                // Establish a baseline before joining the socket. Existing inbox history
                // is not replayed as a burst of new alerts on first installation.
                refreshAndPublish(container, user.id, user.role)

                val hintsJob = launch {
                    container.notificationRealtime.notificationHints.collect {
                        refreshAndPublish(container, user.id, user.role)
                    }
                }
                val reconciliationJob = launch {
                    while (true) {
                        delay(30_000)
                        val currentSessionState = container.repository.sessionState.first {
                            it !is SessionState.Loading
                        }
                        val currentUser = (currentSessionState as? SessionState.LoggedIn)?.session?.user
                        val stillEligible = currentUser != null &&
                            currentUser.id == user.id &&
                            currentUser.role == user.role &&
                            (currentUser.role == Role.DISPATCHER ||
                                (currentUser.dutyStatus != null &&
                                    currentUser.dutyStatus != DutyStatus.OFF_DUTY))
                        if (!stillEligible) {
                            // Do not keep a private listener alive after sign-out,
                            // account switching, role changes, or going off duty.
                            stopSelf()
                            return@launch
                        }
                        if (container.notificationRealtime.state.value in setOf(
                                RealtimeConnectionState.UNAVAILABLE,
                                RealtimeConnectionState.FALLBACK_SYNC,
                            )
                        ) {
                            // Initial token/config readiness may lag service startup. Retry
                            // the socket without interrupting the authenticated inbox fallback.
                            container.notificationRealtime.start()
                        }
                        refreshAndPublish(container, user.id, user.role)
                    }
                }
                try {
                    container.notificationRealtime.start()
                    hintsJob.join()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The Realtime client owns bounded reconnect. Periodic inbox
                    // reconciliation recovers events even if a hint was missed.
                } finally {
                    hintsJob.cancel()
                    reconciliationJob.cancel()
                }
            }
        }
        return START_STICKY
    }

    private suspend fun refreshAndPublish(
        container: com.tacresq.app.AppContainer,
        profileId: Long,
        role: Role,
    ) = refreshMutex.withLock {
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val baselineKey = "$KEY_BASELINE_ESTABLISHED:$profileId"
        val baselineEstablished = preferences.getBoolean(baselineKey, false)

        // Restart every sweep from the newest unread row. A transaction can commit
        // late with an older created_at/id; the next reconciliation must be able to
        // discover it. Notification-ID deduplication prevents replay across sweeps.
        val completed = reconcileUnreadNotificationPages(
            loadPage = { limit, beforeCreatedAt, beforeId ->
                container.repository.myUnreadNotificationsPage(limit, beforeCreatedAt, beforeId)
            },
            processPage = { notifications ->
                notifications.forEach notificationLoop@ { notification ->
                    if (notification.readAt != null) return@notificationLoop
                    if (!baselineEstablished) {
                        // Do not replay a historical inbox on first install. An unread
                        // emergency arrival/assignment may still need immediate attention.
                        val isImmediateEmergencyAlert =
                            (role == Role.DISPATCHER && notification.eventType == "incident_request_created") ||
                                ((role == Role.RESPONDER || role == Role.DRIVER) &&
                                    notification.eventType == "incident_assigned")
                        if (isImmediateEmergencyAlert) {
                            publishAndAcknowledge(container, notification, role)
                        } else {
                            NotificationAlertPublisher.rememberAsExisting(
                                this,
                                notification.id.toString(),
                            )
                        }
                    } else if (!NotificationAlertPublisher.wasDisplayed(this, notification.id.toString())) {
                        publishAndAcknowledge(container, notification, role)
                    }
                }
            },
        )

        // Never establish the first-install baseline after a partial page scan. A
        // failed page is retried from the newest row on the next Realtime/30s sweep.
        if (completed && !baselineEstablished) {
            preferences.edit().putBoolean(baselineKey, true).apply()
        }

        // Human acknowledgement is independent from read_at and the per-device
        // Realtime delivery receipt. Read-but-unacknowledged emergency alerts remain
        // in this caller-scoped page until the user explicitly acknowledges them.
        val activeEmergencyAlerts = mutableListOf<com.tacresq.app.data.model.UserNotification>()
        val emergencyScanCompleted = reconcileUnreadNotificationPages(
            loadPage = { limit, beforeCreatedAt, beforeId ->
                container.repository.myUnacknowledgedEmergencyAlertsPage(limit, beforeCreatedAt, beforeId)
            },
            processPage = { page -> activeEmergencyAlerts += page },
        )
        if (emergencyScanCompleted) {
            emergencyAlarmTracker.replaceActive(activeEmergencyAlerts.map { it.id })
            val audible = NotificationAlertPublisher.reconcileEmergencyAlarms(this, activeEmergencyAlerts, role)
            updateEmergencyAlarmSound(audible && emergencyAlarmTracker.hasActiveAlerts())
        } else if (activeEmergencyAlerts.isNotEmpty()) {
            emergencyAlarmTracker.observe(activeEmergencyAlerts.map { it.id })
            activeEmergencyAlerts.forEach {
                NotificationAlertPublisher.publishEmergencyAlarm(this, it, role)
            }
            updateEmergencyAlarmSound(
                PushNotificationChannels.emergencyAlertsAudible(this) &&
                    emergencyAlarmTracker.hasActiveAlerts(),
            )
        }
    }

    private fun requestEmergencyAudioFocus(): Boolean {
        val manager = getSystemService(AudioManager::class.java) ?: return false
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(
                emergencyAudioFocusListener,
                Handler(Looper.getMainLooper()),
            )
            .build()
        emergencyAudioManager = manager
        emergencyAudioFocusRequest = request
        hasEmergencyAudioFocus =
            manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasEmergencyAudioFocus
    }

    private fun abandonEmergencyAudioFocus() {
        val manager = emergencyAudioManager
        val request = emergencyAudioFocusRequest
        if (manager != null && request != null) {
            runCatching { manager.abandonAudioFocusRequest(request) }
        }
        emergencyAudioManager = null
        emergencyAudioFocusRequest = null
        hasEmergencyAudioFocus = false
    }

    private fun updateEmergencyAlarmSound(shouldPlay: Boolean) {
        emergencyAlarmShouldPlay = shouldPlay
        if (!shouldPlay) {
            emergencyAlarmPlayer?.let { player ->
                runCatching { if (player.isPlaying) player.stop() }
                runCatching { player.release() }
            }
            emergencyAlarmPlayer = null
            abandonEmergencyAudioFocus()
            return
        }
        if (emergencyAlarmPlayer != null || !requestEmergencyAudioFocus()) return
        runCatching {
            val player = MediaPlayer()
            val alarmAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            player.setAudioAttributes(alarmAttributes)
            val descriptor = resources.openRawResourceFd(R.raw.tacresq_emergency_alarm)
            descriptor.use {
                player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            player.isLooping = true
            player.setOnPreparedListener { prepared ->
                if (emergencyAlarmShouldPlay && hasEmergencyAudioFocus) {
                    runCatching { prepared.start() }
                } else if (!emergencyAlarmShouldPlay) {
                    runCatching { prepared.release() }
                    if (emergencyAlarmPlayer === prepared) emergencyAlarmPlayer = null
                }
            }
            player.setOnErrorListener { failed, _, _ ->
                runCatching { failed.release() }
                if (emergencyAlarmPlayer === failed) emergencyAlarmPlayer = null
                abandonEmergencyAudioFocus()
                true
            }
            emergencyAlarmPlayer = player
            player.prepareAsync()
        }.onFailure {
            emergencyAlarmPlayer?.let { player -> runCatching { player.release() } }
            emergencyAlarmPlayer = null
            abandonEmergencyAudioFocus()
        }
    }

    private suspend fun publishAndAcknowledge(
        container: com.tacresq.app.AppContainer,
        notification: com.tacresq.app.data.model.UserNotification,
        role: Role,
    ) {
        val displayed = NotificationAlertPublisher.publish(this, notification, role)
        if (displayed && role in setOf(Role.DISPATCHER, Role.RESPONDER, Role.DRIVER)) {
            container.pushTokenCoordinator.registeredTokensForRealtimeAck().forEach { fcmToken ->
                container.repository.acknowledgeRealtimeNotification(notification.id, fcmToken)
            }
        }
    }

    private fun ensureMonitoringChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                MONITORING_CHANNEL,
                "Emergency monitoring",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows when TACResQ is monitoring emergency assignments"
                setShowBadge(false)
            },
        )
    }

    private fun buildMonitoringNotification(): Notification =
        NotificationCompat.Builder(this, MONITORING_CHANNEL)
            .setSmallIcon(R.drawable.ic_tacresq_emergency_launcher)
            .setContentTitle("TACResQ emergency monitoring")
            .setContentText("Listening for emergency notifications")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            ServiceCompat.startForeground(
                this,
                FOREGROUND_NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        (application as? TacResqApp)?.container?.notificationRealtime?.stop()
        activeProfileId = null
        emergencyAlarmTracker.replaceActive(emptyList())
        updateEmergencyAlarmSound(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_STOP = "com.tacresq.app.notifications.STOP_EMERGENCY_MONITOR"
        private const val ACTION_REFRESH = "com.tacresq.app.notifications.REFRESH_EMERGENCY_MONITOR"
        private const val EXTRA_PROFILE_ID = "com.tacresq.app.notifications.PROFILE_ID"
        private const val INVALID_PROFILE_ID = -1L
        private const val MONITORING_CHANNEL = "tacresq_emergency_monitoring"
        private const val FOREGROUND_NOTIFICATION_ID = 7301
        private const val PREFERENCES = "tacresq_notification_delivery"
        private const val KEY_BASELINE_ESTABLISHED = "realtime_baseline_established"

        fun startIntent(context: android.content.Context, profileId: Long): Intent =
            Intent(context, EmergencyNotificationService::class.java)
                .putExtra(EXTRA_PROFILE_ID, profileId)

        fun stopIntent(context: android.content.Context): Intent =
            Intent(context, EmergencyNotificationService::class.java).setAction(ACTION_STOP)

        fun refreshNow(context: android.content.Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, EmergencyNotificationService::class.java).setAction(ACTION_REFRESH),
            )
        }
    }
}
