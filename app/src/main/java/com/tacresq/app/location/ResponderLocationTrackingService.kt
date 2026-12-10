package com.tacresq.app.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tacresq.app.R
import com.tacresq.app.TacResqApp
import com.tacresq.app.data.routing.RouteCoordinate
import com.tacresq.app.data.routing.RouteMode
import com.tacresq.app.data.routing.RouteRequestReason
import com.tacresq.app.data.routing.RouteProgressTracker
import com.tacresq.app.data.routing.RouteResult
import com.tacresq.app.data.routing.RouteReroutePolicy
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.statusFor
import com.tacresq.app.data.repo.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import retrofit2.HttpException

internal fun Throwable?.hasHttpStatus(vararg expectedCodes: Int): Boolean {
    val statusCode = when (this) {
        is ApiException -> httpCode
        is HttpException -> code()
        else -> null
    } ?: return false
    return statusCode in expectedCodes
}

/** Observable status for the user-facing responder screen; the service remains the tracking owner. */
data class ResponderTrackingStatus(
    val incidentId: Long? = null,
    val active: Boolean = false,
    val starting: Boolean = false,
    val lastSentAtEpochMillis: Long? = null,
    val lastAccuracyMeters: Float? = null,
    val message: String? = null,
    val navigationActive: Boolean = false,
    val navigationRoute: RouteResult? = null,
    val navigationProgress: com.tacresq.app.data.routing.RouteProgress? = null,
    val navigationMessage: String? = null,
    val navigationCalculating: Boolean = false,
)

/** App-scoped commands and status for the explicit, user-started location foreground service. */
class ResponderLocationTrackingController(context: Context) {
    private val appContext = context.applicationContext
    private val _status = MutableStateFlow(ResponderTrackingStatus())
    @Volatile private var activeSessionId: Long? = null
    val status: StateFlow<ResponderTrackingStatus> = _status.asStateFlow()

    fun start(incidentId: Long): Result<Unit> {
        return start(incidentId, navigationEnabled = false)
    }

    fun startNavigation(incidentId: Long): Result<Unit> {
        return start(incidentId, navigationEnabled = true)
    }

    private fun start(incidentId: Long, navigationEnabled: Boolean): Result<Unit> {
        require(incidentId > 0L)
        val current = _status.value
        if (current.incidentId != null && current.incidentId != incidentId && (current.active || current.starting)) {
            return Result.failure(IllegalStateException("Another response is already sharing location. Stop it before starting a different assignment."))
        }
        val previous = current.takeIf { it.incidentId == incidentId }
        val intent = Intent(appContext, ResponderLocationTrackingService::class.java)
            .setAction(ResponderLocationTrackingService.ACTION_START)
            .putExtra(ResponderLocationTrackingService.EXTRA_INCIDENT_ID, incidentId)
            .putExtra(ResponderLocationTrackingService.EXTRA_START_NAVIGATION, navigationEnabled)
        return try {
            ContextCompat.startForegroundService(appContext, intent)
            _status.value = previous?.copy(
                starting = true,
                navigationActive = navigationEnabled || previous.navigationActive,
                message = if (navigationEnabled) "Starting live navigation and location sharing…" else "Starting location sharing…",
                navigationMessage = if (navigationEnabled) previous.navigationMessage
                    ?: "Waiting for a fresh location to calculate the first route." else previous.navigationMessage,
            ) ?: ResponderTrackingStatus(
                incidentId = incidentId,
                starting = true,
                navigationActive = navigationEnabled,
                message = if (navigationEnabled) "Starting live navigation and location sharing…" else "Starting location sharing…",
                navigationMessage = if (navigationEnabled) "Waiting for a fresh location to calculate the first route." else null,
            )
            Result.success(Unit)
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    fun stop(message: String = "Location sharing stopped.") {
        activeSessionId = null
        val intent = Intent(appContext, ResponderLocationTrackingService::class.java)
            .setAction(ResponderLocationTrackingService.ACTION_STOP)
        runCatching { appContext.startService(intent) }
        _status.value = ResponderTrackingStatus(message = message)
    }

    internal fun serviceStarted(incidentId: Long, sessionId: Long, navigationEnabled: Boolean = false) {
        activeSessionId = sessionId
        val previous = _status.value.takeIf { it.incidentId == incidentId }
        _status.value = ResponderTrackingStatus(
            incidentId = incidentId,
            active = true,
            lastSentAtEpochMillis = previous?.lastSentAtEpochMillis,
            lastAccuracyMeters = previous?.lastAccuracyMeters,
            message = "Sharing approximate location with authorized dispatch while this response is en route.",
            navigationActive = navigationEnabled || previous?.navigationActive == true,
            navigationRoute = previous?.navigationRoute,
            navigationMessage = previous?.navigationMessage,
            navigationCalculating = previous?.navigationCalculating == true,
        )
    }

    internal fun locationSent(incidentId: Long, sessionId: Long, sentAtEpochMillis: Long, accuracyMeters: Float?) {
        if (!isCurrentSession(incidentId, sessionId)) return
        _status.value = _status.value.copy(
            active = true,
            starting = false,
            lastSentAtEpochMillis = sentAtEpochMillis,
            lastAccuracyMeters = accuracyMeters,
            message = null,
        )
    }

    internal fun navigationWaiting(incidentId: Long, sessionId: Long, message: String) {
        if (isCurrentSession(incidentId, sessionId)) {
            _status.value = _status.value.copy(
                active = true,
                navigationActive = true,
                navigationCalculating = false,
                navigationRoute = null,
                navigationProgress = null,
                navigationMessage = message,
            )
        }
    }

    internal fun navigationRequestStarted(incidentId: Long, sessionId: Long, reason: RouteRequestReason) {
        if (isCurrentSession(incidentId, sessionId)) {
            _status.value = _status.value.copy(
                active = true,
                navigationActive = true,
                navigationCalculating = true,
                navigationMessage = when (reason) {
                    RouteRequestReason.INITIAL -> "Calculating your route…"
                    RouteRequestReason.OFF_ROUTE -> "You appear off route; recalculating…"
                },
            )
        }
    }

    internal fun navigationProgressUpdated(incidentId: Long, sessionId: Long, progress: com.tacresq.app.data.routing.RouteProgress?) {
        if (isCurrentSession(incidentId, sessionId) && _status.value.navigationActive) {
            _status.value = _status.value.copy(navigationProgress = progress)
        }
    }

    internal fun navigationRouteUpdated(incidentId: Long, sessionId: Long, route: RouteResult, reason: RouteRequestReason) {
        if (isCurrentSession(incidentId, sessionId)) {
            _status.value = _status.value.copy(
                active = true,
                navigationActive = true,
                navigationRoute = route,
                navigationProgress = null,
                navigationCalculating = false,
                navigationMessage = if (reason == RouteRequestReason.OFF_ROUTE) "Route updated after an off-route deviation. ETA may be stale; traffic, hazards, and emergency access are not verified." else "Live route geometry active. ETA may be stale; traffic, hazards, and emergency access are not verified.",
            )
        }
    }

    internal fun navigationFailed(incidentId: Long, sessionId: Long, message: String) {
        if (isCurrentSession(incidentId, sessionId)) {
            _status.value = _status.value.copy(
                active = true,
                navigationActive = true,
                navigationCalculating = false,
                navigationMessage = message,
            )
        }
    }

    internal fun serviceMessage(incidentId: Long, sessionId: Long, message: String) {
        if (isCurrentSession(incidentId, sessionId)) {
            _status.value = _status.value.copy(active = true, starting = false, message = message)
        }
    }

    private fun isCurrentSession(incidentId: Long, sessionId: Long): Boolean =
        activeSessionId == sessionId && _status.value.incidentId == incidentId

    internal fun serviceStopped(message: String, expectedSessionId: Long? = null) {
        if (expectedSessionId != null && activeSessionId != expectedSessionId) return
        activeSessionId = null
        _status.value = ResponderTrackingStatus(message = message)
    }
}

/**
 * Explicitly started only after a responder chooses to share location. The service owns the
 * fused-location callback and sends coarse fixes through the existing assignment-checked RPC.
 */
class ResponderLocationTrackingService : Service() {
    companion object {
        const val ACTION_START = "com.tacresq.app.location.START_RESPONDER_SHARING"
        const val ACTION_STOP = "com.tacresq.app.location.STOP_RESPONDER_SHARING"
        const val EXTRA_INCIDENT_ID = "incident_id"
        const val EXTRA_START_NAVIGATION = "start_navigation"
        private const val NOTIFICATION_CHANNEL_ID = "responder_location_sharing"
        private const val NOTIFICATION_ID = 2401
        private const val RETRY_DELAY_MILLIS = 12_000L

        fun hasRequiredPermissions(context: Context): Boolean {
            val coarseGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            val notificationsGranted = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            return coarseGranted && notificationsGranted
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var activeIncidentId: Long? = null
    // Distinguishes stop/restart cycles for the same incident ID.
    @Volatile private var trackingSessionId: Long = 0L
    @Volatile private var navigationEnabled = false
    @Volatile private var activeDestination: RouteCoordinate? = null
    @Volatile private var currentNavigationRoute: RouteResult? = null
    private val reroutePolicy = RouteReroutePolicy()
    @Volatile private var routeProgressTracker: com.tacresq.app.data.routing.RouteProgressTracker? = null
    private var trackingJob: Job? = null
    private var assignmentMonitorJob: Job? = null
    private lateinit var controller: ResponderLocationTrackingController

    override fun onCreate() {
        super.onCreate()
        controller = (application as TacResqApp).container.responderLocationTracking
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val stoppedIncidentId = activeIncidentId
                stopActiveSharing("Location sharing stopped from the notification.")
                if (stoppedIncidentId == null) {
                    stopSelf(startId)
                } else {
                    serviceScope.launch {
                        runCatching {
                            (application as TacResqApp).container.repository
                                .clearPendingResponderLocationForIncident(stoppedIncidentId)
                        }
                        stopSelf(startId)
                    }
                }
            }
            ACTION_START -> {
                val incidentId = intent.getLongExtra(EXTRA_INCIDENT_ID, -1L)
                val startNavigation = intent.getBooleanExtra(EXTRA_START_NAVIGATION, false)
                if (incidentId <= 0L) {
                    stopActiveSharing("Location sharing could not start because the assignment was invalid.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                if (activeIncidentId != null) {
                    if (activeIncidentId == incidentId) {
                        if (startNavigation) enableNavigation(incidentId, trackingSessionId)
                        else controller.serviceStarted(incidentId, trackingSessionId, navigationEnabled)
                    } else {
                        controller.serviceMessage(
                            activeIncidentId!!,
                            trackingSessionId,
                            "Another response is already sharing location. Stop it before starting a different assignment.",
                        )
                    }
                    return START_NOT_STICKY
                }
                if (!ResponderLocationTrackingService.hasRequiredPermissions(this)) {
                    controller.serviceStopped("Allow approximate location and notifications before sharing during a response.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val appContainer = (application as TacResqApp).container
                if (startNavigation && appContainer.routingProvider == null) {
                    controller.serviceStopped("In-app routing is not enabled or configured. No location sharing or route request was started.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                navigationEnabled = startNavigation
                currentNavigationRoute = null
                routeProgressTracker = null
                activeDestination = null
                reroutePolicy.reset()
                try {
                    updateForegroundNotification(startNavigation)
                } catch (failure: Exception) {
                    controller.serviceStopped("Location sharing could not start. Return to TACResQ and resume sharing.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                trackingSessionId += 1L
                val sessionId = trackingSessionId
                activeIncidentId = incidentId
                controller.serviceStarted(incidentId, sessionId, startNavigation)
                if (startNavigation) controller.navigationWaiting(incidentId, sessionId, "Waiting for a fresh location to calculate the first route.")
                trackingJob = serviceScope.launch { trackAssignment(incidentId, sessionId) }
                assignmentMonitorJob = serviceScope.launch { monitorAssignment(incidentId, sessionId) }
            }
            else -> {
                stopActiveSharing("Location sharing stopped because the service request was invalid.")
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun trackAssignment(incidentId: Long, sessionId: Long) {
        val appContainer = (application as TacResqApp).container
        val repository = appContainer.repository
        val locationProvider = appContainer.locationProvider
        try {
            while (isActiveSession(incidentId, sessionId)) {
                val userResult = repository.me()
                if (!isActiveSession(incidentId, sessionId)) return
                val user = userResult.getOrNull()
                if (user == null) {
                    val failure = userResult.exceptionOrNull()
                    if (failure.hasHttpStatus(401, 403)) {
                        stopActiveSharing("Location sharing stopped because the responder session is no longer authorized.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                        if (activeIncidentId == null) stopSelf()
                        return
                    }
                    controller.serviceMessage(incidentId, sessionId, "Could not verify the active responder session; location updates are paused.")
                    delay(RETRY_DELAY_MILLIS)
                    continue
                }
                val assignmentsResult = repository.myIncidents()
                if (!isActiveSession(incidentId, sessionId)) return
                val assignments = assignmentsResult.getOrNull()
                if (assignments == null) {
                    val failure = assignmentsResult.exceptionOrNull()
                    if (failure.hasHttpStatus(401, 403)) {
                        stopActiveSharing("Location sharing stopped because this responder session is no longer authorized.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                        if (activeIncidentId == null) stopSelf()
                        return
                    }
                    controller.serviceMessage(incidentId, sessionId, "Could not verify the active assignment; location updates are paused.")
                    delay(RETRY_DELAY_MILLIS)
                    continue
                }
                val activeAssignment = assignments.firstOrNull {
                    it.id == incidentId && it.statusFor(user.id) == IncidentStatus.EN_ROUTE
                }
                if (activeAssignment == null) {
                    runCatching { repository.clearPendingResponderLocationForIncident(incidentId) }
                    stopActiveSharing("Location sharing stopped because this assignment is no longer en route.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                    if (activeIncidentId == null) stopSelf()
                    return
                }
                refreshNavigationDestination(incidentId, sessionId, activeAssignment.latitude, activeAssignment.longitude)
                if (!ResponderLocationTrackingService.hasRequiredPermissions(this) ||
                    !locationProvider.hasApproximatePermission()
                ) {
                    stopActiveSharing("Approximate location permission was withdrawn; no further location will be sent.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                    if (activeIncidentId == null) stopSelf()
                    return
                }
                merge(
                    locationProvider.responderForegroundUpdates(),
                    locationProvider.connectivityRestoredEvents().map { locationProvider.currentResponderFix() },
                ).collect { capture ->
                    if (!isActiveSession(incidentId, sessionId)) return@collect
                    when (capture) {
                        is LocationCaptureResult.Success -> {
                            if (!locationProvider.isFresh(capture.fix)) {
                                controller.serviceMessage(incidentId, sessionId, "Waiting for a fresh location fix; no stale position was sent.")
                            } else {
                                val queuedEventId = repository.cacheResponderLocation(user.id, incidentId, capture.fix).getOrNull()
                                val eventId = queuedEventId ?: java.util.UUID.randomUUID().toString()
                                val result = repository.recordResponderLocation(incidentId, capture.fix, eventId, expectedOwnerUserId = user.id)
                                if (!isActiveSession(incidentId, sessionId)) return@collect
                                val failure = result.exceptionOrNull()
                                if (failure == null) {
                                    queuedEventId?.let { runCatching { repository.clearPendingResponderLocation(it) } }
                                    controller.locationSent(
                                        incidentId,
                                        sessionId,
                                        System.currentTimeMillis(),
                                        capture.fix.accuracyM,
                                    )
                                } else if (failure.hasHttpStatus(401, 403, 404)) {
                                    queuedEventId?.let { runCatching { repository.clearPendingResponderLocation(it) } }
                                    runCatching { repository.clearPendingResponderLocationForIncident(incidentId) }
                                    stopActiveSharing("Location sharing stopped because the session or assignment is no longer authorized.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                                    if (activeIncidentId == null) stopSelf()
                                    return@collect
                                } else {
                                    controller.serviceMessage(incidentId, sessionId, if (queuedEventId != null) "Latest fix remains encrypted locally; the next fresh fix or validated-network recovery attempt will be sent." else "Latest location could not be sent and local retry storage is unavailable; TACResQ will retry with the next fresh fix.")
                                }
                                if (isActiveSession(incidentId, sessionId)) {
                                    if (navigationEnabled) {
                                        routeProgressTracker?.let { tracker ->
                                            val progress = tracker.update(
                                                RouteCoordinate(capture.fix.latitude, capture.fix.longitude),
                                                capture.fix.accuracyM,
                                                System.currentTimeMillis(),
                                            )
                                            controller.navigationProgressUpdated(incidentId, sessionId, progress)
                                        }
                                    }
                                    maybeRecalculateRoute(incidentId, sessionId, capture.fix)
                                }
                            }
                        }
                        LocationCaptureResult.PermissionDenied -> {
                            stopActiveSharing("Approximate location permission was withdrawn; no further location will be sent.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                            if (activeIncidentId == null) stopSelf()
                            return@collect
                        }
                        LocationCaptureResult.ServicesDisabled -> {
                            stopActiveSharing("Location services are off. Re-enable location and explicitly resume sharing.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                            if (activeIncidentId == null) stopSelf()
                            return@collect
                        }
                        LocationCaptureResult.TimedOut,
                        LocationCaptureResult.InvalidFix,
                        LocationCaptureResult.Unavailable,
                        -> controller.serviceMessage(incidentId, sessionId, "Waiting for a valid current location; no stale position was sent.")
                    }
                }
                if (isActiveSession(incidentId, sessionId)) delay(RETRY_DELAY_MILLIS)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            stopActiveSharing("Location permission is no longer available; no further location will be sent.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
            if (activeIncidentId == null) stopSelf()
        } catch (_: Exception) {
            if (isActiveSession(incidentId, sessionId)) {
                controller.serviceMessage(incidentId, sessionId, "Location sharing paused after an unexpected error. Return to TACResQ and resume.")
                stopActiveSharing("Location sharing stopped after an unexpected error.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                if (activeIncidentId == null) stopSelf()
            }
        }
    }

    private fun enableNavigation(incidentId: Long, sessionId: Long) {
        val routingProvider = (application as TacResqApp).container.routingProvider
        if (routingProvider == null) {
            controller.serviceMessage(incidentId, sessionId, "In-app routing is not enabled or configured. Location sharing remains active.")
            return
        }
        if (!navigationEnabled) {
            try {
                updateForegroundNotification(navigationEnabled = true)
            } catch (_: Exception) {
                controller.serviceMessage(
                    incidentId,
                    sessionId,
                    "Live navigation could not update its persistent notification. Location sharing remains active.",
                )
                return
            }
            navigationEnabled = true
            currentNavigationRoute = null
            routeProgressTracker = null
            reroutePolicy.reset()
        }
        controller.serviceStarted(incidentId, sessionId, navigationEnabled = true)
        controller.navigationWaiting(incidentId, sessionId, "Waiting for a fresh location to calculate the first route.")
    }

    private fun refreshNavigationDestination(incidentId: Long, sessionId: Long, latitude: Double?, longitude: Double?) {
        if (!isActiveSession(incidentId, sessionId)) return
        val destination = if (
            latitude != null && longitude != null && latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
        ) RouteCoordinate(latitude, longitude) else null
        if (destination == activeDestination) return
        activeDestination = destination
        currentNavigationRoute = null
        routeProgressTracker = null
        reroutePolicy.resetForNewDestination()
        if (navigationEnabled) {
            controller.navigationWaiting(
                incidentId,
                sessionId,
                if (destination == null) "This assignment has no valid destination coordinate. Confirm the location with dispatch."
                else "Destination updated; waiting for a fresh fix and route-request cooldown.",
            )
        }
    }

    private suspend fun maybeRecalculateRoute(incidentId: Long, sessionId: Long, fix: com.tacresq.app.data.model.GeoFix) {
        if (!isActiveSession(incidentId, sessionId) || !navigationEnabled) return
        val appContainer = (application as TacResqApp).container
        val destination = activeDestination
        val provider = appContainer.routingProvider
        if (provider == null) {
            controller.navigationFailed(incidentId, sessionId, "In-app routing is not enabled or configured. Location sharing remains active.")
            return
        }
        if (destination == null) {
            controller.navigationFailed(incidentId, sessionId, "This assignment has no valid destination coordinate. Confirm the location with dispatch.")
            return
        }
        val origin = RouteCoordinate(fix.latitude, fix.longitude)
        val reason = reroutePolicy.consider(
            origin = origin,
            accuracyMeters = fix.accuracyM,
            route = currentNavigationRoute,
            nowMillis = System.currentTimeMillis(),
        ) ?: return
        controller.navigationRequestStarted(incidentId, sessionId, reason)
        val result = try {
            provider.route(origin, destination, RouteMode.DRIVING, incidentId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
        if (!isActiveSession(incidentId, sessionId) || !navigationEnabled || activeDestination != destination) return
        val route = result.getOrNull()?.takeIf { it.isUsable(System.currentTimeMillis()) }
        if (route != null) {
            reroutePolicy.recordRequestResult(succeeded = true, nowMillis = System.currentTimeMillis())
            currentNavigationRoute = route
            routeProgressTracker = RouteProgressTracker(route)
            controller.navigationRouteUpdated(incidentId, sessionId, route, reason)
        } else {
            reroutePolicy.recordRequestResult(succeeded = false, nowMillis = System.currentTimeMillis())
            controller.navigationFailed(
                incidentId,
                sessionId,
                result.exceptionOrNull()?.message ?: "No current route was returned. Location sharing remains active; confirm the route with dispatch.",
            )
        }
    }

    /** Re-check consent scope and assignment state even if the device produces no new fix. */
    private suspend fun monitorAssignment(incidentId: Long, sessionId: Long) {
        val repository = (application as TacResqApp).container.repository
        try {
            while (isActiveSession(incidentId, sessionId)) {
                delay(30_000L)
                if (!isActiveSession(incidentId, sessionId)) return
                if (!ResponderLocationTrackingService.hasRequiredPermissions(this)) {
                    stopActiveSharing("Location or notification permission was withdrawn; sharing has stopped.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                    if (activeIncidentId == null) stopSelf()
                    return
                }
                val userResult = repository.me()
                if (!isActiveSession(incidentId, sessionId)) return
                val user = userResult.getOrNull()
                if (user == null) {
                    val failure = userResult.exceptionOrNull()
                    if (failure.hasHttpStatus(401, 403)) {
                        stopActiveSharing("Location sharing stopped because the responder session is no longer authorized.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                        if (activeIncidentId == null) stopSelf()
                        return
                    }
                    controller.serviceMessage(incidentId, sessionId, "Could not refresh assignment status; every location write remains server-authorized.")
                    continue
                }
                val assignmentsResult = repository.myIncidents()
                if (!isActiveSession(incidentId, sessionId)) return
                val assignments = assignmentsResult.getOrNull()
                if (assignments == null) {
                    val failure = assignmentsResult.exceptionOrNull()
                    if (failure.hasHttpStatus(401, 403)) {
                        stopActiveSharing("Location sharing stopped because this responder session is no longer authorized.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                        if (activeIncidentId == null) stopSelf()
                        return
                    }
                    controller.serviceMessage(incidentId, sessionId, "Could not refresh assignment status; every location write remains server-authorized.")
                    continue
                }
                val activeAssignment = assignments.firstOrNull {
                    it.id == incidentId && it.statusFor(user.id) == IncidentStatus.EN_ROUTE
                }
                if (activeAssignment == null) {
                    runCatching { repository.clearPendingResponderLocationForIncident(incidentId) }
                    stopActiveSharing("Location sharing stopped because this assignment is no longer en route.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                    if (activeIncidentId == null) stopSelf()
                    return
                }
                refreshNavigationDestination(incidentId, sessionId, activeAssignment.latitude, activeAssignment.longitude)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (isActiveSession(incidentId, sessionId)) {
                stopActiveSharing("Location sharing stopped because the active assignment could not be verified.", expectedIncidentId = incidentId, expectedSessionId = sessionId)
                if (activeIncidentId == null) stopSelf()
            }
        }
    }

    private fun isActiveSession(incidentId: Long, sessionId: Long): Boolean =
        activeIncidentId == incidentId && trackingSessionId == sessionId

    private fun stopActiveSharing(
        message: String,
        expectedIncidentId: Long? = null,
        expectedSessionId: Long? = null,
    ) {
        val oldIncidentId = activeIncidentId
        // A cancelled job may finish an in-flight request after stop/restart, including
        // a restart of the same incident. Only its exact session may stop the service.
        if (expectedIncidentId != null && oldIncidentId != expectedIncidentId) return
        if (expectedSessionId != null && trackingSessionId != expectedSessionId) return
        trackingSessionId += 1L
        activeIncidentId = null
        navigationEnabled = false
        activeDestination = null
        currentNavigationRoute = null
        routeProgressTracker = null
        reroutePolicy.reset()
        trackingJob?.cancel()
        trackingJob = null
        assignmentMonitorJob?.cancel()
        assignmentMonitorJob = null
        if (::controller.isInitialized) controller.serviceStopped(message, expectedSessionId)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (oldIncidentId == null) stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Responder location sharing",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows when TACResQ is sharing a responder's location with authorized dispatch."
                    setShowBadge(false)
                },
            )
        }
    }

    private fun updateForegroundNotification(navigationEnabled: Boolean) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            createNotification(navigationEnabled),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
    }

    private fun createNotification(navigationEnabled: Boolean): Notification {
        val stopIntent = Intent(this, ResponderLocationTrackingService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            NOTIFICATION_ID,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(if (navigationEnabled) "TACResQ live navigation is active" else "TACResQ location sharing is active")
            .setContentText(if (navigationEnabled) "Your route is updating and authorized dispatch can see your recent position." else "Authorized dispatch can see your recent position for this en-route response.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, if (navigationEnabled) "Stop navigation & sharing" else "Stop sharing", stopPendingIntent)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        val hadActiveTracking = activeIncidentId != null
        val endedSessionId = trackingSessionId
        trackingJob?.cancel()
        trackingJob = null
        assignmentMonitorJob?.cancel()
        assignmentMonitorJob = null
        trackingSessionId += 1L
        activeIncidentId = null
        navigationEnabled = false
        activeDestination = null
        currentNavigationRoute = null
        routeProgressTracker = null
        reroutePolicy.reset()
        serviceScope.cancel()
        if (hadActiveTracking && ::controller.isInitialized) {
            controller.serviceStopped("Location sharing stopped because Android ended the tracking service. Resume sharing in TACResQ.", endedSessionId.takeIf { it > 0L })
        }
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Do not stop here: the user may still be on an active response and the ongoing
        // foreground-service notification remains available as an explicit stop control.
        super.onTaskRemoved(rootIntent)
    }
}
