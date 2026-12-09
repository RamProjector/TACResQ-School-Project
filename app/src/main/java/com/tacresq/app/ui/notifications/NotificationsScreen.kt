package com.tacresq.app.ui.notifications

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import com.tacresq.app.R
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tacresq.app.data.realtime.NoopNotificationRealtime
import com.tacresq.app.data.realtime.NotificationRealtime
import com.tacresq.app.data.realtime.RealtimeConnectionState
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.Role
import com.tacresq.app.data.model.User
import com.tacresq.app.data.model.UserNotification
import com.tacresq.app.data.repo.NotificationRepository
import com.tacresq.app.notifications.EmergencyNotificationService
import com.tacresq.app.notifications.NotificationAlertPublisher
import com.tacresq.app.notifications.PushNotificationChannels
import com.tacresq.app.ui.common.Banner
import com.tacresq.app.ui.common.ScreenHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class NotificationUiState(
    val items: List<UserNotification> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val busyIds: Set<Long> = emptySet(),
    val error: String? = null,
    val actionError: String? = null,
    val lastSyncAt: String? = null,
    val focusedNotificationId: Long? = null,
    val focusedNotification: UserNotification? = null,
    val focusLookupLoading: Boolean = false,
    val focusedNotificationMissing: Boolean = false,
    val focusLookupError: String? = null,
    val realtimeStartError: Boolean = false,
    val lastAcknowledgedNotificationId: Long? = null,
)

class NotificationsViewModel(
    private val repo: NotificationRepository,
    private val realtime: NotificationRealtime = NoopNotificationRealtime(),
) : ViewModel() {
    private val _state = MutableStateFlow(NotificationUiState())
    val state: StateFlow<NotificationUiState> = _state.asStateFlow()
    val realtimeState: StateFlow<RealtimeConnectionState> = realtime.state
    private var refreshJob: kotlinx.coroutines.Job? = null
    private var refreshGeneration = 0L
    private var focusLookupJob: kotlinx.coroutines.Job? = null
    private var focusLookupGeneration = 0L

    init {
        viewModelScope.launch {
            realtime.notificationHints.collectLatest { refresh() }
        }
    }

    /**
     * Realtime is an optimization; setup or teardown failures must not block the inbox.
     * Keep server refresh available when the optional connection cannot run.
     */
    fun startRealtime() {
        try {
            realtime.start()
            _state.update { it.copy(realtimeStartError = false) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _state.update { it.copy(realtimeStartError = true) }
        }
    }

    fun stopRealtime() {
        try {
            realtime.stop()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _state.update { it.copy(realtimeStartError = true) }
        }
    }

    fun refresh() = refreshNotifications(limit = 50, force = false)

    /**
     * A push ID is only a locator. Refresh the inbox and perform a second,
     * caller-scoped lookup so older alerts outside the newest page still open.
     */
    fun focusNotification(notificationId: Long, acknowledge: Boolean = false) {
        if (notificationId <= 0L) return
        val generation = ++focusLookupGeneration
        focusLookupJob?.cancel()
        _state.update {
            it.copy(
                items = emptyList(),
                loading = true,
                refreshing = false,
                error = null,
                actionError = null,
                focusedNotificationId = notificationId,
                focusedNotification = null,
                focusLookupLoading = true,
                focusedNotificationMissing = false,
                focusLookupError = null,
            )
        }
        refreshNotifications(limit = 50, force = true)
        focusLookupJob = viewModelScope.launch {
            try {
                repo.myNotification(notificationId)
                    .onSuccess { notification ->
                        _state.update { current ->
                            if (
                                current.focusedNotificationId != notificationId ||
                                generation != focusLookupGeneration
                            ) current
                            else current.copy(
                                focusedNotification = notification,
                                focusLookupLoading = false,
                                focusedNotificationMissing = notification == null,
                                focusLookupError = null,
                            )
                        }
                        if (
                            acknowledge &&
                            notification != null &&
                            notification.acknowledgedAt == null &&
                            notification.eventType in setOf("incident_request_created", "incident_assigned")
                        ) {
                            acknowledgeEmergencyAlert(notification)
                        }
                    }
                    .onFailure {
                        _state.update { current ->
                            if (
                                current.focusedNotificationId != notificationId ||
                                generation != focusLookupGeneration
                            ) current
                            else current.copy(
                                focusLookupLoading = false,
                                focusedNotificationMissing = false,
                                focusLookupError = "Could not verify this alert. Refresh your inbox and try again.",
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { current ->
                    if (
                        current.focusedNotificationId != notificationId ||
                        generation != focusLookupGeneration
                    ) current
                    else current.copy(
                        focusLookupLoading = false,
                        focusedNotificationMissing = false,
                        focusLookupError = "Could not verify this alert. Refresh your inbox and try again.",
                    )
                }
            } finally {
                if (generation == focusLookupGeneration) {
                    _state.update { it.copy(focusLookupLoading = false) }
                }
            }
        }
    }

    private fun refreshNotifications(limit: Int, force: Boolean) {
        if (!force && refreshJob?.isActive == true) return
        val generation = ++refreshGeneration
        if (force) refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = it.items.isEmpty(),
                    refreshing = it.items.isNotEmpty(),
                    error = null,
                )
            }
            try {
                repo.myNotifications(limit = limit)
                    .onSuccess { items ->
                        if (generation != refreshGeneration) return@onSuccess
                        _state.update {
                            it.copy(
                                items = items,
                                loading = false,
                                refreshing = false,
                                error = null,
                                lastSyncAt = Instant.now().toString(),
                            )
                        }
                    }
                    .onFailure { failure ->
                        if (generation != refreshGeneration) return@onFailure
                        _state.update {
                            it.copy(
                                loading = false,
                                refreshing = false,
                                error = failure.message ?: "Could not load notifications. Try again.",
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == refreshGeneration) {
                    _state.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            error = "Could not load notifications. Try again.",
                        )
                    }
                }
            } finally {
                // A superseded request must not clear progress owned by a newer refresh.
                if (generation == refreshGeneration) {
                    _state.update { it.copy(loading = false, refreshing = false) }
                }
            }
        }
    }

    fun acknowledgeEmergencyAlert(notification: UserNotification) {
        if (
            notification.acknowledgedAt != null ||
            notification.id in _state.value.busyIds ||
            notification.eventType !in setOf("incident_request_created", "incident_assigned")
        ) return
        _state.update { it.copy(busyIds = it.busyIds + notification.id, actionError = null) }
        viewModelScope.launch {
            try {
                repo.acknowledgeEmergencyNotification(notification.id)
                    .onSuccess { acknowledged ->
                        if (acknowledged) {
                            val acknowledgedAt = Instant.now().toString()
                            _state.update { current ->
                                current.copy(
                                    items = current.items.map {
                                        if (it.id == notification.id) {
                                            it.copy(acknowledgedAt = it.acknowledgedAt ?: acknowledgedAt)
                                        } else it
                                    },
                                    focusedNotification = current.focusedNotification?.let { focused ->
                                        if (focused.id == notification.id) {
                                            focused.copy(acknowledgedAt = focused.acknowledgedAt ?: acknowledgedAt)
                                        } else focused
                                    },
                                    busyIds = current.busyIds - notification.id,
                                    actionError = null,
                                    lastAcknowledgedNotificationId = notification.id,
                                )
                            }
                        } else {
                            _state.update {
                                it.copy(
                                    busyIds = it.busyIds - notification.id,
                                    actionError = "This alert is no longer available to your account. Refresh the list.",
                                )
                            }
                            refresh()
                        }
                    }
                    .onFailure { failure ->
                        _state.update {
                            it.copy(
                                busyIds = it.busyIds - notification.id,
                                actionError = failure.message ?: "Could not acknowledge this emergency alert.",
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        busyIds = it.busyIds - notification.id,
                        actionError = "Could not acknowledge this emergency alert.",
                    )
                }
            } finally {
                _state.update { it.copy(busyIds = it.busyIds - notification.id) }
            }
        }
    }

    fun consumeAcknowledgementEvent() {
        _state.update { it.copy(lastAcknowledgedNotificationId = null) }
    }

    fun markRead(notification: UserNotification) {
        if (notification.readAt != null || notification.id in _state.value.busyIds) return
        _state.update { it.copy(busyIds = it.busyIds + notification.id, actionError = null) }
        viewModelScope.launch {
            try {
                repo.markNotificationRead(notification.id)
                    .onSuccess { marked ->
                        if (marked) {
                            val readAt = Instant.now().toString()
                            _state.update { current ->
                                current.copy(
                                    items = current.items.map {
                                        if (it.id == notification.id) it.copy(readAt = it.readAt ?: readAt) else it
                                    },
                                    focusedNotification = current.focusedNotification?.let { focused ->
                                        if (focused.id == notification.id) {
                                            focused.copy(readAt = focused.readAt ?: readAt)
                                        } else {
                                            focused
                                        }
                                    },
                                    busyIds = current.busyIds - notification.id,
                                    actionError = null,
                                )
                            }
                        } else {
                            _state.update {
                                it.copy(
                                    busyIds = it.busyIds - notification.id,
                                    actionError = "This notification is no longer available to your account. Refresh the list.",
                                )
                            }
                            refresh()
                        }
                    }
                    .onFailure { failure ->
                        _state.update {
                            it.copy(
                                busyIds = it.busyIds - notification.id,
                                actionError = failure.message ?: "Could not mark this notification as read.",
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        busyIds = it.busyIds - notification.id,
                        actionError = "Could not mark this notification as read.",
                    )
                }
            } finally {
                // A cancelled action must be retryable if the ViewModel remains alive.
                _state.update { it.copy(busyIds = it.busyIds - notification.id) }
            }
        }
    }

    /**
     * Marks only this loaded inbox page as read, serially using the existing
     * caller-scoped RPC. Avoids flooding the API with up to 50 parallel writes.
     */
    fun markLoadedAsRead(notifications: List<UserNotification>) {
        val pending = notifications.filter {
            it.readAt == null && it.id !in _state.value.busyIds
        }.distinctBy { it.id }
        if (pending.isEmpty()) return
        val pendingIds = pending.map { it.id }.toSet()
        _state.update { it.copy(busyIds = it.busyIds + pendingIds, actionError = null) }
        viewModelScope.launch {
            try {
                for (notification in pending) {
                    try {
                        repo.markNotificationRead(notification.id)
                            .onSuccess { marked ->
                                if (marked) {
                                    val readAt = Instant.now().toString()
                                    _state.update { current ->
                                        current.copy(
                                            items = current.items.map {
                                                if (it.id == notification.id) it.copy(readAt = it.readAt ?: readAt) else it
                                            },
                                            focusedNotification = current.focusedNotification?.let { focused ->
                                                if (focused.id == notification.id) {
                                                    focused.copy(readAt = focused.readAt ?: readAt)
                                                } else focused
                                            },
                                            busyIds = current.busyIds - notification.id,
                                        )
                                    }
                                } else {
                                    _state.update {
                                        it.copy(
                                            busyIds = it.busyIds - notification.id,
                                            actionError = "Some notifications could not be updated. Refresh the inbox and try again.",
                                        )
                                    }
                                }
                            }
                            .onFailure { failure ->
                                _state.update {
                                    it.copy(
                                        busyIds = it.busyIds - notification.id,
                                        actionError = failure.message ?: "Some notifications could not be marked as read.",
                                    )
                                }
                            }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        _state.update {
                            it.copy(
                                busyIds = it.busyIds - notification.id,
                                actionError = "Some notifications could not be marked as read.",
                            )
                        }
                    }
                }
            } finally {
                _state.update { it.copy(busyIds = it.busyIds - pendingIds) }
            }
        }
    }

    fun dismissActionError() = _state.update { it.copy(actionError = null) }
}

internal fun prioritizeFocusedNotification(
    items: List<UserNotification>,
    focused: UserNotification?,
): List<UserNotification> {
    if (focused == null) return items
    return listOf(focused) + items.filterNot { it.id == focused.id }
}

@Composable
fun NotificationsAndSafetyScreen(
    vm: NotificationsViewModel,
    user: User,
    onLogout: () -> Unit,
    onOpenIncident: (Long) -> Unit,
    onOpenChat: (Long) -> Unit,
    incidents: List<Incident> = emptyList(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val realtimeState by vm.realtimeState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("All") }
    val displayedNotifications = remember(state.items, state.focusedNotification) {
        prioritizeFocusedNotification(state.items, state.focusedNotification)
    }
    val pinnedNotification = displayedNotifications.firstOrNull { it.id == state.focusedNotificationId }
    val filteredNotifications = remember(displayedNotifications, searchQuery, selectedFilter, incidents) {
        val query = searchQuery.trim().lowercase(Locale.ROOT)
        displayedNotifications.filter { notification ->
            val matchesQuery = query.isBlank() ||
                notification.title.orEmpty().lowercase(Locale.ROOT).contains(query) ||
                notification.body.orEmpty().lowercase(Locale.ROOT).contains(query) ||
                notification.incidentId?.let { incidentId ->
                    incidents.firstOrNull { it.id == incidentId }?.publicNumberLabel
                        ?.lowercase(Locale.ROOT)?.contains(query)
                } == true
            val event = notification.eventType.orEmpty().lowercase(Locale.ROOT)
            val matchesFilter = when (selectedFilter) {
                "Unread" -> notification.readAt == null
                "Incidents" -> event.contains("incident")
                "Account" -> !event.contains("incident")
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }
    val notificationGroups = remember(filteredNotifications, state.focusedNotificationId) {
        val pinnedId = state.focusedNotificationId
        val today = LocalDate.now()
        filteredNotifications
            .filterNot { it.id == pinnedId }
            .groupBy { notificationDateGroup(it.createdAt, today) }
    }

    LaunchedEffect(state.focusedNotificationId) {
        if (state.focusedNotificationId != null) {
            searchQuery = ""
            selectedFilter = "All"
        }
    }

    LaunchedEffect(state.lastAcknowledgedNotificationId) {
        val notificationId = state.lastAcknowledgedNotificationId ?: return@LaunchedEffect
        NotificationAlertPublisher.cancelEmergencyAlarm(context, notificationId)
        EmergencyNotificationService.refreshNow(context)
        vm.consumeAcknowledgementEvent()
    }

    // Dispatchers and field units are monitored by the app-level foreground service.
    // Requesters retain the screen-scoped Realtime listener while the inbox is visible.
    LaunchedEffect(vm, lifecycleOwner, user.role) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val screenOwnsRealtime = user.role == Role.REQUESTER
            try {
                if (screenOwnsRealtime) vm.startRealtime()
                vm.refresh()
                while (true) {
                    delay(30_000)
                    vm.refresh()
                }
            } finally {
                if (screenOwnsRealtime) vm.stopRealtime()
            }
        }
    }

    val unreadCount = state.items.count { it.readAt == null }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                ScreenHeader(
                    title = "Notifications",
                    subtitle = "Incident updates and account alerts.",
                )
            }
            item {
                androidx.compose.material3.OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search notifications") },
                    placeholder = { Text("Title, message or request number") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                )
            }
            item {
                androidx.compose.foundation.layout.FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf("All", "Unread", "Incidents", "Account").forEach { filter ->
                        androidx.compose.material3.FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter) },
                        )
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    when {
                                        state.error != null && state.items.isEmpty() -> "Inbox unavailable"
                                        state.loading && state.items.isEmpty() -> "Loading inbox"
                                        displayedNotifications.isEmpty() -> "No notifications"
                                        unreadCount == 0 -> "All caught up"
                                        else -> "$unreadCount unread"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${state.items.size} loaded · 50 max per refresh",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            androidx.compose.material3.FilledTonalButton(
                                onClick = vm::refresh,
                                enabled = !state.loading && !state.refreshing,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                if (state.refreshing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text("Refresh")
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val liveConnected = realtimeState == RealtimeConnectionState.CONNECTED
                            val liveReconnecting = realtimeState == RealtimeConnectionState.CONNECTING ||
                                realtimeState == RealtimeConnectionState.RECONNECTING
                            val liveLabel = when {
                                state.realtimeStartError || realtimeState == RealtimeConnectionState.ERROR ->
                                    "Live updates unavailable"
                                liveConnected -> "Live updates connected"
                                liveReconnecting -> "Live updates reconnecting"
                                else -> "Periodic sync active"
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = when {
                                    state.realtimeStartError || realtimeState == RealtimeConnectionState.ERROR ->
                                        MaterialTheme.colorScheme.errorContainer
                                    liveConnected -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                },
                            ) {
                                Text(
                                    liveLabel,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        state.realtimeStartError || realtimeState == RealtimeConnectionState.ERROR ->
                                            MaterialTheme.colorScheme.onErrorContainer
                                        liveConnected -> MaterialTheme.colorScheme.onSecondaryContainer
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (unreadCount > 0) {
                                TextButton(
                                    onClick = { vm.markLoadedAsRead(state.items) },
                                    enabled = state.busyIds.isEmpty(),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) { Text("Mark loaded as read") }
                            }
                        }
                        Text(
                            state.lastSyncAt?.let { "Last successful sync · ${formatNotificationSyncTime(it)}" }
                                ?: "No successful inbox sync yet",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.error != null && state.items.isNotEmpty()) {
                            Text(
                                "Showing saved inbox results. The latest refresh failed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            state.actionError?.let { message ->
                item {
                    Banner(
                        text = message,
                        isError = true,
                        onDismiss = vm::dismissActionError,
                    )
                }
            }

            state.error?.let { message ->
                item {
                    if (state.items.isNotEmpty()) {
                        Banner(
                            text = "Couldn't refresh the inbox. Showing the last successfully loaded notifications. $message",
                            isError = true,
                        )
                    } else {
                        Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Notifications unavailable", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "Try again using Refresh above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (state.focusLookupLoading) {
                item { Banner(text = "Verifying the selected alert…", isError = false) }
            }
            state.focusLookupError?.let { message ->
                item { Banner(text = message, isError = true) }
            }
            if (
                state.focusedNotificationMissing &&
                displayedNotifications.none { it.id == state.focusedNotificationId }
            ) {
                item {
                    Banner(
                        text = "This alert was removed or isn't available to this account.",
                        isError = false,
                    )
                }
            }

            if (state.loading && displayedNotifications.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            Text("Loading your notifications…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else if (filteredNotifications.isNotEmpty()) {
                pinnedNotification?.takeIf { it in filteredNotifications }?.let { notification ->
                    item(key = "notification-selected-${notification.id}") {
                        Text(
                            "Selected alert",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        NotificationCard(
                            notification = notification,
                            incidentNumberLabel = notification.incidentId?.let { id ->
                                incidents.firstOrNull { it.id == id }?.publicNumberLabel
                            },
                            focused = notification.id == state.focusedNotificationId,
                            busy = notification.id in state.busyIds,
                            canAcknowledge = isEmergencyAlertForRole(notification, user.role),
                            onAcknowledge = { vm.acknowledgeEmergencyAlert(notification) },
                            onMarkRead = { vm.markRead(notification) },
                            onOpenIncident = { incidentId ->
                                if (notification.readAt == null) vm.markRead(notification)
                                if (notification.eventType == "incident_message") onOpenChat(incidentId)
                                else onOpenIncident(incidentId)
                            },
                        )
                    }
                }
                listOf("Today", "Yesterday", "Earlier").forEach { group ->
                    val groupItems = notificationGroups[group].orEmpty()
                    if (groupItems.isNotEmpty()) {
                        item(key = "notification-group-$group") {
                            Text(
                                group,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        items(groupItems, key = { it.id }) { notification ->
                            NotificationCard(
                                notification = notification,
                                incidentNumberLabel = notification.incidentId?.let { id ->
                                    incidents.firstOrNull { it.id == id }?.publicNumberLabel
                                },
                                focused = false,
                                busy = notification.id in state.busyIds,
                                canAcknowledge = isEmergencyAlertForRole(notification, user.role),
                                onAcknowledge = { vm.acknowledgeEmergencyAlert(notification) },
                                onMarkRead = { vm.markRead(notification) },
                                onOpenIncident = { incidentId ->
                                    if (notification.readAt == null) vm.markRead(notification)
                                    if (notification.eventType == "incident_message") onOpenChat(incidentId)
                                    else onOpenIncident(incidentId)
                                },
                            )
                        }
                    }
                }
            } else if (displayedNotifications.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("No matching notifications", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Try another search term or change the selected filter.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = {
                                searchQuery = ""
                                selectedFilter = "All"
                            }) { Text("Clear search and filters") }
                        }
                    }
                }
            } else if (state.error == null) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_incident_alert),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "No notifications yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Incident updates and account alerts will appear here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun isEmergencyAlertForRole(notification: UserNotification, role: Role): Boolean =
    PushNotificationChannels.isEmergencyEvent(notification.eventType, role)

@Composable
private fun NotificationCard(
    notification: UserNotification,
    incidentNumberLabel: String? = null,
    focused: Boolean,
    busy: Boolean,
    canAcknowledge: Boolean,
    onAcknowledge: () -> Unit,
    onMarkRead: () -> Unit,
    onOpenIncident: (Long) -> Unit,
) {
    val unread = notification.readAt == null
    val incidentId = notification.incidentId
    // Gson may provide null for a missing JSON string even when the Kotlin model
    // declares it non-null. Normalize at the UI boundary before calling Compose.
    val presentation = notificationPresentation(notification)
    val title = presentation.title
    val body = presentation.body
    val eventType = notification.eventType.orEmpty()
    val isIncidentEvent = eventType.contains("incident", ignoreCase = true)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (unread) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            if (focused) 1.5.dp else 1.dp,
            if (focused) MaterialTheme.colorScheme.primary
            else if (unread) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (unread || focused) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.fillMaxWidth().height(3.dp).background(
                        if (focused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondary,
                    ),
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = if (isIncidentEvent) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = if (isIncidentEvent) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_incident_alert),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                        )
                        incidentNumberLabel?.takeIf { it.isNotBlank() }?.let { publicReference ->
                            Text(
                                publicReference,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (unread) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Text(
                                "Unread",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Text(body, style = MaterialTheme.typography.bodyMedium)
                Text(
                    formatNotificationTime(notification.createdAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (unread || incidentId != null || canAcknowledge) {
                    androidx.compose.material3.HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        if (incidentId != null) TextButton(
                            onClick = { onOpenIncident(incidentId) },
                            enabled = !busy,
                        ) {
                            Icon(
                                imageVector = if (eventType == "incident_message") {
                                    Icons.Filled.ChatBubbleOutline
                                } else {
                                    Icons.Filled.LocationOn
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                            Text(if (eventType == "incident_message") "Open conversation" else "Open incident")
                        }
                        if (canAcknowledge) {
                            if (notification.acknowledgedAt == null) TextButton(
                                onClick = onAcknowledge,
                                enabled = !busy,
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Text("Acknowledge")
                            }
                        }
                        if (unread) TextButton(onClick = onMarkRead, enabled = !busy) {
                            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            else Text("Mark read")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidanceCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun notificationDateGroup(raw: String?, today: LocalDate): String {
    val date = raw?.let { value ->
        runCatching { Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
    } ?: return "Earlier"
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> "Earlier"
    }
}

private fun formatNotificationSyncTime(raw: String): String =
    runCatching {
        DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(raw))
    }.getOrDefault("just now")

private fun formatNotificationTime(raw: String?): String {
    if (raw.isNullOrBlank()) return "Time unavailable"
    return runCatching {
        val instant = Instant.parse(raw)
        DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
            .format(instant)
    }.getOrDefault("Time unavailable")
}
