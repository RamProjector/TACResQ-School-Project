package com.tacresq.app.ui.dispatcher

import android.widget.VideoView
import android.widget.MediaController
import androidx.compose.foundation.Image
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.clickable
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ChatBubbleOutline
import com.tacresq.app.R
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.nextSteps
import com.tacresq.app.data.model.ResponderLocation
import com.tacresq.app.data.model.User
import com.tacresq.app.data.remote.AssignmentHistoryEvent
import com.tacresq.app.data.remote.IncidentMediaAttachment
import com.tacresq.app.data.repo.TacRepository
import com.tacresq.app.ui.common.Banner
import com.tacresq.app.ui.common.IncidentCard
import com.tacresq.app.ui.common.formatTime
import com.tacresq.app.ui.common.PollWhileStarted
import com.tacresq.app.ui.common.repositoryCallOrFailure
import com.tacresq.app.ui.common.ScreenHeader
import com.tacresq.app.ui.common.SyncStatus
import com.tacresq.app.ui.common.SectionHeading
import com.tacresq.app.ui.common.StatusPill
import com.tacresq.app.ui.common.ZoomableIncidentImage
import com.tacresq.app.ui.common.decodeIncidentMediaBitmap
import com.tacresq.app.ui.common.IncidentVideoThumbnail
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

data class DispatcherUiState(
    val incidents: List<Incident> = emptyList(),
    val units: List<User> = emptyList(),
    val responderLocations: List<ResponderLocation> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val syncError: String? = null,
    // Assignment is safe only when queue and unit availability are fresh.
    val assignmentDataFresh: Boolean = false,
    val lastSyncedAtEpochMs: Long? = null,
    val assignmentHistoryIncidentId: Long? = null,
    val assignmentHistory: List<AssignmentHistoryEvent> = emptyList(),
    val assignmentHistoryLoading: Boolean = false,
    val assignmentHistoryError: String? = null,
    val reviewIncidentId: Long? = null,
    val reviewMedia: List<IncidentMediaAttachment> = emptyList(),
    val reviewMediaLoading: Boolean = false,
    val reviewMediaError: String? = null,
)

class DispatcherViewModel(private val repo: TacRepository) : ViewModel() {
    private val _state = MutableStateFlow(DispatcherUiState())
    val state: StateFlow<DispatcherUiState> = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var refreshRequested = false
    private var historyJob: Job? = null

    fun refresh() {
        if (refreshJob?.isActive == true) {
            // Coalesce overlapping lifecycle/poll refreshes into one follow-up pass.
            refreshRequested = true
            return
        }
        _state.update { it.copy(loading = true, assignmentDataFresh = false) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val incidents = repositoryCallOrFailure { repo.allIncidents() }
                val units = repositoryCallOrFailure { repo.units() }
                val responderLocations = repositoryCallOrFailure { repo.activeResponderLocations() }
                val refreshError = incidents.exceptionOrNull()
                    ?: units.exceptionOrNull()
                    ?: responderLocations.exceptionOrNull()
                _state.update { current ->
                    current.copy(
                        incidents = incidents.getOrNull() ?: current.incidents,
                        units = units.getOrNull() ?: current.units,
                        responderLocations = responderLocations.getOrNull() ?: current.responderLocations,
                        loading = false,
                        syncError = refreshError?.message,
                        assignmentDataFresh = incidents.isSuccess && units.isSuccess,
                        lastSyncedAtEpochMs = if (refreshError == null) System.currentTimeMillis() else current.lastSyncedAtEpochMs,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        assignmentDataFresh = false,
                        syncError = failure.message ?: "Could not refresh the dispatch queue. Try again.",
                    )
                }
            } finally {
                // Only the job that currently owns refreshJob may clear it. A stale
                // completion must never erase a newer refresh reference.
                if (refreshJob === kotlinx.coroutines.currentCoroutineContext()[Job]) {
                    val runQueuedRefresh = refreshRequested
                    refreshRequested = false
                    refreshJob = null
                    if (runQueuedRefresh) refresh()
                }
            }
        }
        refreshJob = job
        job.start()
    }

    fun assign(incident: Incident, userIds: List<Long>) {
        val snapshot = _state.value
        if (snapshot.busy || !snapshot.assignmentDataFresh ||
            userIds.isEmpty() || userIds.size > 5 || userIds.distinct().size != userIds.size
        ) return
        val currentIncident = snapshot.incidents.firstOrNull { current ->
            current.id == incident.id && current.status in listOf(
                IncidentStatus.PENDING, IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE,
            )
        } ?: return
        val activeAssignmentStatuses = setOf(
            IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE,
            IncidentStatus.ON_SCENE, IncidentStatus.TRANSPORTING,
        )
        val assignedUnitIds = snapshot.incidents
            .filter { current ->
                current.status in activeAssignmentStatuses ||
                    (current.status == IncidentStatus.PENDING &&
                        (current.assignedTo != null || current.assignedUserIds.isNotEmpty()))
            }
            .flatMap { current -> current.assignedUserIds + listOfNotNull(current.assignedTo) }
            .toSet()
        val currentlyAvailableIds = snapshot.units.filter { unit ->
            unit.dutyStatus == DutyStatus.AVAILABLE &&
                unit.isOnline == true &&
                unit.id !in assignedUnitIds
        }.map { it.id }.toSet()
        val existingTeamCount = if (currentIncident.status == IncidentStatus.PENDING) 0 else {
            currentIncident.assignedUserIds.ifEmpty { listOfNotNull(currentIncident.assignedTo) }.distinct().size
        }
        if (userIds.any { it !in currentlyAvailableIds } ||
            userIds.size > (5 - existingTeamCount).coerceAtLeast(0)
        ) return
        // Claim synchronously so two rapid taps cannot start duplicate assignment calls.
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            val result = repositoryCallOrFailure { repo.assignIncident(currentIncident.id, userIds) }
            result.onSuccess { updated ->
                val names = _state.value.units.filter { it.id in userIds }.joinToString(", ") { it.name }
                _state.update { state ->
                    state.copy(
                        busy = false,
                        notice = "The incident was assigned to ${names.ifBlank { "the selected response team" }}.",
                        incidents = state.incidents.map { if (it.id == updated.id) updated.withPublicReferenceFrom(it) else it },
                    )
                }
                refresh()
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        busy = false,
                        error = failure.message ?: "The assignment could not be confirmed. Refresh the queue before retrying.",
                        assignmentDataFresh = false,
                    )
                }
            }
        }
    }

    fun releaseAssignment(incident: Incident, userId: Long) {
        val snapshot = _state.value
        if (snapshot.busy || !snapshot.assignmentDataFresh) return
        val currentIncident = snapshot.incidents.firstOrNull { it.id == incident.id } ?: return
        val team = currentIncident.assignedUserIds.ifEmpty { listOfNotNull(currentIncident.assignedTo) }.distinct()
        if (currentIncident.status !in listOf(IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE) ||
            userId !in team || team.size <= 1
        ) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            repo.releaseIncidentAssignment(currentIncident.id, userId)
                .onSuccess { updated ->
                    val releasedName = _state.value.units.firstOrNull { it.id == userId }?.name ?: "Selected unit"
                    _state.update { current ->
                        current.copy(
                            busy = false,
                            notice = "$releasedName was released from the incident.",
                            incidents = current.incidents.map { if (it.id == updated.id) updated.withPublicReferenceFrom(it) else it },
                        )
                    }
                    refresh()
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            busy = false,
                            error = failure.message ?: "The field unit could not be released. Refresh before retrying.",
                            assignmentDataFresh = false,
                        )
                    }
                }
        }
    }

    fun advanceIncident(incident: Incident, to: IncidentStatus) {
        val snapshot = _state.value
        if (snapshot.busy || !snapshot.assignmentDataFresh) return
        val currentIncident = snapshot.incidents.firstOrNull { it.id == incident.id } ?: return
        if (to !in currentIncident.status.nextSteps()) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            repo.updateIncidentStatus(currentIncident.id, to)
                .onSuccess { updated ->
                    _state.update { current ->
                        current.copy(
                            busy = false,
                            notice = "Incident status updated to ${to.label}.",
                            incidents = current.incidents.map { if (it.id == updated.id) updated.withPublicReferenceFrom(it) else it },
                        )
                    }
                    refresh()
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            busy = false,
                            error = failure.message ?: "Incident progress could not be updated. Refresh before retrying.",
                            assignmentDataFresh = false,
                        )
                    }
                }
        }
    }

    fun setIncidentClaimable(incidentId: Long, claimable: Boolean) {
        val snapshot = _state.value
        // Match the disabled UI state at the ViewModel boundary too: stale callbacks
        // must not mutate claimability after the queue refresh has failed or gone stale.
        if (snapshot.busy || !snapshot.assignmentDataFresh ||
            snapshot.incidents.none { it.id == incidentId }
        ) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, notice = null) }
            repo.setIncidentClaimable(incidentId, claimable)
                .onSuccess { updated ->
                    _state.update { state ->
                        state.copy(
                            busy = false,
                            notice = if (claimable) "The incident is now available for field claiming."
                            else "Field claiming was disabled for the incident.",
                            incidents = state.incidents.map { if (it.id == updated.id) updated.withPublicReferenceFrom(it) else it },
                        )
                    }
                    // Let an in-flight refresh finish; refresh() coalesces a follow-up pass.
                    refresh()
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            busy = false,
                            error = failure.message ?: "Claimability could not be confirmed. Refresh the dispatch queue before retrying.",
                            assignmentDataFresh = false,
                        )
                    }
                }
        }
    }

    fun openIncidentReview(incidentId: Long) {
        if (incidentId <= 0) return
        _state.update {
            it.copy(
                reviewIncidentId = incidentId,
                reviewMedia = emptyList(),
                reviewMediaLoading = true,
                reviewMediaError = null,
            )
        }
        viewModelScope.launch {
            repo.incidentMedia(incidentId)
                .onSuccess { attachments ->
                    _state.update { current ->
                        if (current.reviewIncidentId == incidentId) {
                            current.copy(reviewMedia = attachments, reviewMediaLoading = false, reviewMediaError = null)
                        } else current
                    }
                }
                .onFailure { failure ->
                    _state.update { current ->
                        if (current.reviewIncidentId == incidentId) {
                            current.copy(
                                reviewMediaLoading = false,
                                reviewMediaError = failure.message ?: "Incident attachments could not be loaded. Retry the review.",
                            )
                        } else current
                    }
                }
        }
    }

    fun retryIncidentReviewMedia() {
        _state.value.reviewIncidentId?.let(::openIncidentReview)
    }

    fun closeIncidentReview() {
        _state.update {
            it.copy(
                reviewIncidentId = null,
                reviewMedia = emptyList(),
                reviewMediaLoading = false,
                reviewMediaError = null,
            )
        }
    }

    suspend fun downloadIncidentMedia(path: String): Result<ByteArray> =
        repo.downloadIncidentMedia(path)

    fun loadAssignmentHistory(incidentId: Long) {
        if (incidentId <= 0) return
        historyJob?.cancel()
        _state.update {
            it.copy(
                assignmentHistoryIncidentId = incidentId,
                assignmentHistory = emptyList(),
                assignmentHistoryLoading = true,
                assignmentHistoryError = null,
            )
        }
        historyJob = viewModelScope.launch {
            val result = repo.incidentAssignmentHistory(incidentId, 50)
            _state.update { current ->
                if (current.assignmentHistoryIncidentId != incidentId) current
                else current.copy(
                    assignmentHistory = result.getOrNull().orEmpty(),
                    assignmentHistoryLoading = false,
                    assignmentHistoryError = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun dismissMessages() = _state.update { it.copy(notice = null, error = null) }
}

@Composable
fun DispatcherScreen(vm: DispatcherViewModel, user: User, onLogout: () -> Unit, focusedIncidentId: Long? = null, onOpenChat: (Long) -> Unit = {}, onOpenNotifications: () -> Unit = {}, onShowLocation: (Long) -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()
    val syncStatusError = state.syncError?.let { message ->
        if (!state.loading && !state.assignmentDataFresh) {
            "$message Assignment actions are paused until incident and field-unit data refresh successfully."
        } else message
    } ?: if (!state.loading && !state.assignmentDataFresh) {
        "Assignment actions are paused until incident and field-unit data refresh successfully."
    } else null
    PollWhileStarted { vm.refresh() }
    var assignmentCandidate by remember { mutableStateOf<Incident?>(null) }
    var selectedUnitIds by remember { mutableStateOf(setOf<Long>()) }
    var releaseCandidate by remember { mutableStateOf<Pair<Incident, Long>?>(null) }
    // History state is shared so only one incident timeline can be expanded at a time.
    var expandedHistoryIncidentId by remember { mutableStateOf<Long?>(null) }
    var queueClock by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            queueClock = Instant.now()
        }
    }

    // Oldest known submissions stay at the top. Missing/invalid timestamps are surfaced
    // first with an explicit warning rather than silently treating them as recent.
    val pending = state.incidents
        .filter { it.status == IncidentStatus.PENDING }
        .sortedWith(compareBy<Incident> { incident ->
            incident.createdAt?.let { raw -> runCatching { Instant.parse(raw) }.getOrNull() } ?: Instant.MIN
        }.thenBy { it.id })
    val activeIncidents = state.incidents.filter { it.status.isActive }
    val recentClosedIncidents = state.incidents
        .filter { it.status == IncidentStatus.RESOLVED || it.status == IncidentStatus.CANCELLED }
        .sortedByDescending { incident ->
            incident.createdAt?.let { raw -> runCatching { Instant.parse(raw) }.getOrNull() } ?: Instant.MIN
        }
        .take(5)
    val active = activeIncidents.size
    val activeAssignmentStatuses = setOf(
        IncidentStatus.ASSIGNED,
        IncidentStatus.EN_ROUTE,
        IncidentStatus.ON_SCENE,
        IncidentStatus.TRANSPORTING,
    )
    val activelyAssignedUnitIds = state.incidents
        .filter { incident ->
            incident.status in activeAssignmentStatuses ||
                (incident.status == IncidentStatus.PENDING &&
                    (incident.assignedTo != null || incident.assignedUserIds.isNotEmpty()))
        }
        .flatMap { incident -> incident.assignedUserIds + listOfNotNull(incident.assignedTo) }
        .toSet()
    val availableUnits = if (state.assignmentDataFresh) {
        state.units.filter {
            it.dutyStatus == DutyStatus.AVAILABLE &&
                it.isOnline == true &&
                it.id !in activelyAssignedUnitIds
        }
    } else emptyList()
    val focusedIncident = focusedIncidentId?.let { targetId -> state.incidents.firstOrNull { it.id == targetId } }
    val reviewIncident = state.reviewIncidentId?.let { id -> state.incidents.firstOrNull { it.id == id } }
    if (state.reviewIncidentId != null) {
        if (reviewIncident != null) {
            IncidentReviewScreen(
                incident = reviewIncident,
                units = state.units,
                attachments = state.reviewMedia,
                loading = state.reviewMediaLoading,
                error = state.reviewMediaError,
                onDownload = vm::downloadIncidentMedia,
                onRetry = vm::retryIncidentReviewMedia,
                onBack = vm::closeIncidentReview,
                onShowLocation = onShowLocation,
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Incident is no longer in the loaded queue.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = vm::closeIncidentReview) { Text("Back to queue") }
            }
        }
        return
    }

    // The dialog must use the latest queue snapshot, not the Incident object captured
    // when it opened. A refresh can change assignment state while the dialog is visible.
    val currentAssignmentCandidate = assignmentCandidate?.let { candidate ->
        state.incidents.firstOrNull { current ->
            current.id == candidate.id && current.status in listOf(
                IncidentStatus.PENDING, IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE,
            )
        }
    }
    LaunchedEffect(state.assignmentDataFresh, availableUnits) {
        if (state.assignmentDataFresh) {
            val currentlyAvailableIds = availableUnits.map { it.id }.toSet()
            selectedUnitIds = selectedUnitIds.intersect(currentlyAvailableIds)
        }
    }
    val existingTeamCount = currentAssignmentCandidate?.let { candidate ->
        if (candidate.status == IncidentStatus.PENDING) 0
        else candidate.assignedUserIds.ifEmpty { listOfNotNull(candidate.assignedTo) }.distinct().size
    } ?: 0
    val maxTeamSelection = (5 - existingTeamCount).coerceAtLeast(0)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            ScreenHeader(
                title = "Dispatch queue",
                subtitle = "Oldest requests first.",
                onOpenNotifications = onOpenNotifications,
            )
        }
        if (focusedIncidentId != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Opened from alert", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    when {
                        focusedIncident != null -> IncidentCard(focusedIncident) {
                            TextButton(onClick = { onOpenChat(focusedIncident.id) }) { Text("Open conversation") }
                        }
                        state.loading -> Text("Loading the incident from the current dispatch queue…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Text(
                            "This incident is not in the current authorized dispatch queue. Refresh before acting on an older alert.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            SyncStatus(
                lastSyncedAtEpochMs = state.lastSyncedAtEpochMs,
                error = syncStatusError,
                actionLabel = if (state.loading) "Refreshing…" else "Refresh",
                actionEnabled = !state.busy && !state.loading,
                onAction = vm::refresh,
            )
        }
        item {
            SummaryCard(
                pending = pending.size,
                active = active,
                available = availableUnits.size,
                availabilityConfirmed = state.assignmentDataFresh,
            )
        }
        state.notice?.let { item { Banner(it, isError = false, onDismiss = vm::dismissMessages) } }
        state.error?.let { item { Banner(it, isError = true, onDismiss = vm::dismissMessages) } }

        item {
            SectionHeading(
                "Pending incidents",
                if (state.assignmentDataFresh) "Oldest requests first" else "Last loaded queue · unconfirmed",
            )
        }
        if (state.loading && state.incidents.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Loading incident queue", fontWeight = FontWeight.SemiBold)
                            Text("Fetching incidents and field-unit availability.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else if (pending.isEmpty()) {
            item {
                Text(
                    when {
                        state.syncError != null ->
                            "No pending incidents in the last loaded queue. Current status is unconfirmed; refresh before relying on this list."
                        state.loading ->
                            "Checking for pending incidents…"
                        else ->
                            "No pending incidents."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(pending, key = { "pending-" + it.id }) { incident ->
            val hasValidLocation =
                incident.latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
                    incident.longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
            IncidentCard(incident) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        waitingAgeLabel(incident.createdAt, queueClock),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            selectedUnitIds = emptySet()
                            assignmentCandidate = incident
                        },
                        enabled = !state.busy && state.assignmentDataFresh && availableUnits.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Respond")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { vm.openIncidentReview(incident.id) },
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Review")
                        }
                        TextButton(
                            onClick = { onShowLocation(incident.id) },
                            enabled = hasValidLocation,
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Location")
                        }
                        TextButton(
                            onClick = { onOpenChat(incident.id) },
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Chat")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { vm.setIncidentClaimable(incident.id, !incident.isClaimable) },
                            enabled = !state.busy && state.assignmentDataFresh,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(if (incident.isClaimable) "Disable field claiming" else "Allow field claiming")
                        }
                    }
                }
            }
        }

        item {
            SectionHeading(
                "Active incidents",
                if (state.assignmentDataFresh) {
                    "Dispatch records one shared progress milestone for the assigned team."
                } else {
                    "Last loaded queue · unconfirmed"
                },
            )
        }
        if (!state.loading && activeIncidents.isEmpty()) {
            item {
                Text(
                    if (state.syncError != null) {
                        "No active incidents in the last loaded queue. Current status is unconfirmed; refresh before relying on this list."
                    } else {
                        "No active incidents right now. Newly submitted requests will appear in the pending queue."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(activeIncidents, key = { "active-" + it.id }) { incident ->
            val teamIds = incident.assignedUserIds.ifEmpty { listOfNotNull(incident.assignedTo) }.distinct()
            val teamNames = state.units.filter { it.id in teamIds }.joinToString(", ") { it.name }
            val remainingTeamSlots = (5 - teamIds.size).coerceAtLeast(0)
            val nextStep = incident.status.nextSteps().firstOrNull()
            val hasValidLocation =
                incident.latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
                    incident.longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
            IncidentCard(incident) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Response team", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${teamIds.size} / 5 assigned",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (teamIds.isEmpty()) "No field units assigned"
                        else teamNames.ifBlank { "${teamIds.size} assigned · member details unavailable" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (incident.status == IncidentStatus.PENDING) {
                        Button(
                            onClick = {
                                selectedUnitIds = emptySet()
                                assignmentCandidate = incident
                            },
                            enabled = !state.busy && state.assignmentDataFresh && availableUnits.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Assign response team")
                        }
                    } else if (nextStep != null) {
                        Button(
                            onClick = { vm.advanceIncident(incident, nextStep) },
                            enabled = !state.busy && state.assignmentDataFresh,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(
                                when (nextStep) {
                                    IncidentStatus.EN_ROUTE -> "Mark team deployed"
                                    IncidentStatus.ON_SCENE -> "Mark team on scene"
                                    IncidentStatus.TRANSPORTING -> "Mark transport in progress"
                                    IncidentStatus.RESOLVED -> "Complete incident"
                                    else -> nextStep.label
                                }
                            )
                        }
                    }
                    if (incident.status in listOf(IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE) && teamIds.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            teamIds.forEach { memberId ->
                                val memberName = state.units.firstOrNull { it.id == memberId }?.name ?: "Field unit #$memberId"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(memberName, style = MaterialTheme.typography.bodySmall)
                                    TextButton(
                                        onClick = { releaseCandidate = incident to memberId },
                                        enabled = !state.busy && state.assignmentDataFresh,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    ) { Text("Release") }
                                }
                            }
                        }
                    }
                    if (incident.status in listOf(IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE) && remainingTeamSlots > 0 && availableUnits.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                selectedUnitIds = emptySet()
                                assignmentCandidate = incident
                            },
                            enabled = !state.busy && state.assignmentDataFresh,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add responders")
                        }
                    }
                    if (incident.status in listOf(IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE) && remainingTeamSlots == 0) {
                        Text("Response team full · 5 units", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { vm.openIncidentReview(incident.id) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Review")
                        }
                        TextButton(
                            onClick = { onShowLocation(incident.id) },
                            enabled = hasValidLocation,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_location_pin_simple), contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Location")
                        }
                        TextButton(
                            onClick = { onOpenChat(incident.id) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Chat")
                        }
                    }
                    if (!hasValidLocation) {
                        Text(
                            "Incident location is unavailable or invalid.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val showHistory = expandedHistoryIncidentId == incident.id
                    TextButton(
                        onClick = {
                            expandedHistoryIncidentId = if (showHistory) null else incident.id
                            if (!showHistory) vm.loadAssignmentHistory(incident.id)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(if (showHistory) "Hide assignment history" else "Assignment history")
                    }
                    if (showHistory) {
                        AssignmentHistoryPanel(
                            incidentId = incident.id,
                            historyIncidentId = state.assignmentHistoryIncidentId,
                            history = state.assignmentHistory,
                            loading = state.assignmentHistoryLoading,
                            error = state.assignmentHistoryError,
                            units = state.units,
                            currentUserId = user.id,
                            onRetry = { vm.loadAssignmentHistory(incident.id) },
                        )
                    }
                }
            }
        }

        if (recentClosedIncidents.isNotEmpty()) {
            item {
                SectionHeading("Closed incidents", "Latest 5 by request date · resolved or cancelled · read-only history")
            }
            items(recentClosedIncidents, key = { "closed-${it.id}" }) { incident ->
                val showClosedHistory = expandedHistoryIncidentId == incident.id
                IncidentCard(incident) {
                    TextButton(
                        onClick = {
                            expandedHistoryIncidentId = if (showClosedHistory) null else incident.id
                            if (!showClosedHistory) vm.loadAssignmentHistory(incident.id)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (showClosedHistory) "Hide assignment history" else "View assignment history") }
                    if (showClosedHistory) {
                        AssignmentHistoryPanel(
                            incidentId = incident.id,
                            historyIncidentId = state.assignmentHistoryIncidentId,
                            history = state.assignmentHistory,
                            loading = state.assignmentHistoryLoading,
                            error = state.assignmentHistoryError,
                            units = state.units,
                            currentUserId = user.id,
                            onRetry = { vm.loadAssignmentHistory(incident.id) },
                        )
                    }
                }
            }
        }

        item {
            SectionHeading(
                "Field units",
                if (state.assignmentDataFresh) "Current availability" else "Last loaded availability · unconfirmed",
            )
        }
        if (state.loading && state.units.isEmpty()) {
            item { Text("Loading field-unit availability…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else if (state.units.isEmpty()) {
            item {
                Text(
                    if (state.syncError != null) "Field-unit availability is unavailable. Refresh after checking your connection."
                    else "No field units are available to display.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Put actionable units first without hiding other statuses or changing assignment eligibility.
        items(state.units.sortedBy { it.dutyStatus != DutyStatus.AVAILABLE }, key = { "unit-" + it.id }) { unit ->
            UnitCard(unit)
        }
    }

    currentAssignmentCandidate?.let { incident ->
        AlertDialog(
            onDismissRequest = { assignmentCandidate = null; selectedUnitIds = emptySet() },
            title = { Text("Build response team") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (incident.status == IncidentStatus.PENDING)
                            "Choose 1–5 available responders or drivers. Assignments are submitted together."
                        else
                            "Choose up to ${maxTeamSelection} additional available responders or drivers. New members can be added only before the incident reaches the scene."
                    )
                    Text(
                        "This assigns responders to the incident as one response group. It does not appoint a team leader; field leadership must follow the authorized team roster and local operating procedure.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (availableUnits.isEmpty()) {
                        Text(
                            "No responders available.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    availableUnits.forEach { unit ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = unit.id in selectedUnitIds,
                                enabled = !state.busy || unit.id in selectedUnitIds,
                                onCheckedChange = { checked ->
                                    selectedUnitIds = if (checked) {
                                        if (selectedUnitIds.size < maxTeamSelection) selectedUnitIds + unit.id else selectedUnitIds
                                    } else selectedUnitIds - unit.id
                                },
                            )
                            Column(modifier = Modifier.weight(1f).padding(top = 10.dp)) {
                                Text(unit.name, fontWeight = FontWeight.SemiBold)
                                Text("${unit.role.label} · ${unit.dutyStatus?.label ?: "Status unavailable"} · Online", style = MaterialTheme.typography.bodySmall)
                                unit.lastSeenAt?.takeIf { it.isNotBlank() }?.let { seenAt ->
                                    Text(
                                        "Presence updated ${formatTime(seenAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Text("${selectedUnitIds.size} of ${maxTeamSelection} available slots selected", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !state.busy && state.assignmentDataFresh && selectedUnitIds.isNotEmpty() && selectedUnitIds.size <= maxTeamSelection,
                    onClick = {
                        val ids = selectedUnitIds.toList()
                        assignmentCandidate = null
                        selectedUnitIds = emptySet()
                        vm.assign(incident, ids)
                    },
                ) { Text(if (state.busy) "Assigning…" else "Assign team") }
            },
            dismissButton = {
                TextButton(onClick = { assignmentCandidate = null; selectedUnitIds = emptySet() }, enabled = !state.busy) { Text("Cancel") }
            },
        )
    }

    releaseCandidate?.let { (incident, memberId) ->
        val memberName = state.units.firstOrNull { it.id == memberId }?.name ?: "this field unit"
        AlertDialog(
            onDismissRequest = { if (!state.busy) releaseCandidate = null },
            title = { Text("Release field unit?") },
            text = {
                Text("Remove $memberName from ${incident.publicNumberLabel}? The remaining response team will stay assigned. This cannot be undone automatically.")
            },
            confirmButton = {
                TextButton(
                    enabled = !state.busy && state.assignmentDataFresh,
                    onClick = {
                        releaseCandidate = null
                        vm.releaseAssignment(incident, memberId)
                    },
                ) { Text(if (state.busy) "Releasing…" else "Release unit") }
            },
            dismissButton = {
                TextButton(onClick = { releaseCandidate = null }, enabled = !state.busy) { Text("Keep assigned") }
            },
        )
    }
}

@Composable
private fun SummaryCard(pending: Int, active: Int, available: Int, availabilityConfirmed: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Dispatch overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DispatchMetric(pending, "Pending")
                DispatchMetric(active, "Active")
                DispatchMetric(available, if (availabilityConfirmed) "Ready units" else "Ready*")
            }
            if (!availabilityConfirmed) {
                Text(
                    "* Last loaded count; current availability is unconfirmed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun AssignmentHistoryPanel(
    incidentId: Long,
    historyIncidentId: Long?,
    history: List<AssignmentHistoryEvent>,
    loading: Boolean,
    error: String?,
    units: List<User>,
    currentUserId: Long,
    onRetry: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Assignment history", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            when {
                historyIncidentId != incidentId || loading -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Loading audit events…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                error != null -> {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text("Retry history") }
                }
                history.isEmpty() -> {
                    Text(
                        "No assignment events were returned for this incident.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> history.asReversed().forEach { event ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val eventLabel = when (event.eventType) {
                            "assigned" -> "Field unit assigned"
                            "released" -> "Field unit released"
                            "incident_closed" -> "Incident closed"
                            else -> "Assignment event"
                        }
                        val memberName = units.firstOrNull { it.id == event.userId }?.name
                            ?: "Field unit #${event.userId}"
                        val actorLabel = when (event.actorUserId) {
                            null -> "System"
                            currentUserId -> "You"
                            else -> "Another dispatcher/admin"
                        }
                        Text(eventLabel, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "$memberName · by $actorLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            formatTime(event.occurredAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.DispatchMetric(value: Int, label: String) {
    androidx.compose.material3.Surface(
        modifier = Modifier.weight(1f),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun UnitCard(unit: User) {
    // Assignment eligibility still uses duty status and fresh online presence.
    // The compact field-unit roster shows one clear presence state only.
    val presenceLabel = if (unit.isOnline == true) "Online" else "Offline"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(unit.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    unit.role.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                unit.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                    Text(
                        "Contact: $phone",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StatusPill(
                presenceLabel,
                if (unit.isOnline == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

}

private fun waitingAgeLabel(createdAt: String?, now: Instant): String {
    val submittedAt = createdAt?.let { raw -> runCatching { Instant.parse(raw) }.getOrNull() }
        ?: return "Waiting time unavailable — verify submission time."
    val seconds = Duration.between(submittedAt, now).seconds
    if (seconds < 0L) return "Submission time is in the future — verify timestamp."
    return when {
        seconds < 60L -> "Waiting ${seconds}s"
        seconds < 3_600L -> "Waiting ${seconds / 60L}m"
        seconds < 86_400L -> "Waiting ${seconds / 3_600L}h ${seconds % 3_600L / 60L}m"
        else -> "Waiting ${seconds / 86_400L}d ${seconds % 86_400L / 3_600L}h"
    }
}


@Composable
private fun IncidentReviewScreen(
    incident: Incident,
    units: List<User>,
    attachments: List<IncidentMediaAttachment>,
    loading: Boolean,
    error: String?,
    onDownload: suspend (String) -> Result<ByteArray>,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onShowLocation: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imageBytes by remember(incident.id) { mutableStateOf<Map<String, ByteArray>>(emptyMap()) }
    var videoPaths by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var downloadErrors by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var downloading by remember(incident.id) { mutableStateOf<Set<String>>(emptySet()) }
    var videoPlaybackErrors by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedAttachmentIndex by remember(incident.id) { mutableStateOf<Int?>(null) }
    val temporaryVideoFiles = remember(incident.id) { mutableListOf<File>() }
    DisposableEffect(incident.id) {
        onDispose { temporaryVideoFiles.forEach { it.delete() } }
    }

    // Load every attachment when the review opens. Keep downloads sequential to
    // avoid allocating several large image/video payloads at the same time.
    LaunchedEffect(incident.id, attachments) {
        attachments.forEach { attachment ->
            val id = attachment.attachmentId
            val alreadyLoaded = if (attachment.mediaKind == "image") {
                id in imageBytes
            } else {
                id in videoPaths
            }
            if (alreadyLoaded || id in downloading) return@forEach

            downloading = downloading + id
            downloadErrors = downloadErrors - id
            try {
                onDownload(attachment.storagePath)
                    .onSuccess { bytes ->
                        if (attachment.mediaKind == "image") {
                            imageBytes = imageBytes + (id to bytes)
                        } else {
                            val file = withContext(Dispatchers.IO) {
                                val extension = attachment.storagePath.substringAfterLast('.', "mp4")
                                File.createTempFile(
                                    "tacresq-$id-",
                                    ".$extension",
                                    context.cacheDir,
                                ).apply { writeBytes(bytes) }
                            }
                            temporaryVideoFiles += file
                            videoPaths = videoPaths + (id to file.absolutePath)
                        }
                    }
                    .onFailure { failure ->
                        downloadErrors = downloadErrors + (
                            id to (failure.message ?: "Attachment download failed. Tap to retry.")
                        )
                    }
            } finally {
                downloading = downloading - id
            }
        }
    }

    val teamIds = incident.assignedUserIds.ifEmpty { listOfNotNull(incident.assignedTo) }.distinct()
    val teamNames = teamIds.mapNotNull { id -> units.firstOrNull { it.id == id }?.name }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                Text("Back to queue")
            }
            Text("Incident review", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(incident.publicNumberLabel.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(incident.type.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                StatusPill(incident.status)
                Text(
                    "Submitted ${incident.createdAt?.let(::formatTime) ?: "time unavailable"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Emergency report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    incident.description?.takeIf { it.isNotBlank() } ?: "No additional emergency description was provided.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }

        val coordinatesValid = incident.latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
            incident.longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Location", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    incident.locationNotes?.takeIf { it.isNotBlank() }
                        ?: "No landmark or access detail was provided.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (coordinatesValid) {
                    Text(
                        "${incident.latitude}, ${incident.longitude}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { onShowLocation(incident.id) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    ) { Text("Show on GPS map") }
                } else {
                    Text(
                        "Valid incident coordinates unavailable",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Response team", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                when {
                    teamNames.isNotEmpty() -> teamNames.forEach { name ->
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                    }
                    teamIds.isNotEmpty() -> Text(
                        "Assigned field-unit details are unavailable.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        "No response team assigned.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val photoCount = attachments.count { it.mediaKind == "image" }
        val videoCount = attachments.count { it.mediaKind == "video" }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Evidence", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("${attachments.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!loading && error == null && attachments.isNotEmpty()) {
                    Text(
                        "$photoCount photos · $videoCount videos",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    loading -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Loading evidence…", modifier = Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    error != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onRetry) { Text("Retry loading evidence") }
                    }
                    attachments.isEmpty() -> Text(
                        "No photos or videos were attached to this SOS.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> attachments.forEachIndexed { index, attachment ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "${if (attachment.mediaKind == "video") "Video" else "Photo"} ${index + 1}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        if (attachment.mediaKind == "video") "VIDEO" else "PHOTO",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "${attachment.mimeType} · ${"%.1f".format(attachment.sizeBytes / 1_048_576.0)} MiB · ${formatTime(attachment.uploadedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val image = imageBytes[attachment.attachmentId]
                                val videoPath = videoPaths[attachment.attachmentId]
                                when {
                                    image != null && attachment.mediaKind == "image" -> {
                                        val bitmap = remember(image) { decodeIncidentMediaBitmap(image) }
                                        if (bitmap != null) {
                                            Image(
                                                bitmap = bitmap,
                                                contentDescription = "Incident photo attachment ${index + 1} of ${attachments.size}; tap to enlarge",
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 230.dp)
                                                    .clickable { selectedAttachmentIndex = index },
                                                contentScale = ContentScale.Crop,
                                            )
                                            TextButton(
                                                onClick = { selectedAttachmentIndex = index },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("View full photo") }
                                        } else {
                                            Text("This image could not be displayed.", color = MaterialTheme.colorScheme.error)
                                            TextButton(onClick = { imageBytes = imageBytes - attachment.attachmentId }) {
                                                Text("Reload photo")
                                            }
                                        }
                                    }
                                    videoPath != null && attachment.mediaKind == "video" -> {
                                        IncidentVideoThumbnail(
                                            videoPath = videoPath,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 210.dp),
                                            onClick = { selectedAttachmentIndex = index },
                                            contentDescription = "Video attachment ${index + 1} of ${attachments.size}; play full-screen",
                                        )
                                        OutlinedButton(
                                            onClick = { selectedAttachmentIndex = index },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                        ) { Text("Play video full screen") }
                                        videoPlaybackErrors[attachment.attachmentId]?.let { playbackError ->
                                            Text(playbackError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                            TextButton(
                                                onClick = {
                                                    videoPaths[attachment.attachmentId]?.let { File(it).delete() }
                                                    videoPaths = videoPaths - attachment.attachmentId
                                                    videoPlaybackErrors = videoPlaybackErrors - attachment.attachmentId
                                                },
                                            ) { Text("Reload video") }
                                        }
                                    }
                                    else -> {
                                        OutlinedButton(
                                            enabled = attachment.attachmentId !in downloading,
                                            onClick = {
                                                downloading = downloading + attachment.attachmentId
                                                downloadErrors = downloadErrors - attachment.attachmentId
                                                scope.launch {
                                                    onDownload(attachment.storagePath)
                                                        .onSuccess { bytes ->
                                                            if (attachment.mediaKind == "image") {
                                                                imageBytes = imageBytes + (attachment.attachmentId to bytes)
                                                            } else {
                                                                val file = withContext(Dispatchers.IO) {
                                                                    val extension = attachment.storagePath.substringAfterLast('.', "mp4")
                                                                    File.createTempFile(
                                                                        "tacresq-${attachment.attachmentId}-",
                                                                        ".$extension",
                                                                        context.cacheDir,
                                                                    ).apply { writeBytes(bytes) }
                                                                }
                                                                temporaryVideoFiles += file
                                                                videoPaths = videoPaths + (attachment.attachmentId to file.absolutePath)
                                                            }
                                                        }
                                                        .onFailure { failure ->
                                                            downloadErrors = downloadErrors + (
                                                                attachment.attachmentId to (failure.message ?: "Attachment download failed. Tap to retry.")
                                                            )
                                                        }
                                                    downloading = downloading - attachment.attachmentId
                                                }
                                            },
                                        ) {
                                            Text(
                                                when {
                                                    attachment.attachmentId in downloading -> "Loading…"
                                                    attachment.mediaKind == "video" -> "Load video"
                                                    else -> "Load photo"
                                                },
                                            )
                                        }
                                    }
                                }
                                downloadErrors[attachment.attachmentId]?.let {
                                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedAttachmentIndex?.let { selectedIndex ->
        val selectedAttachment = attachments.getOrNull(selectedIndex)
        if (selectedAttachment != null) {
            Dialog(
                onDismissRequest = { selectedAttachmentIndex = null },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black,
                    shape = RectangleShape,
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "${selectedIndex + 1} of ${attachments.size}",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            TextButton(onClick = { selectedAttachmentIndex = null }) {
                                Text("Close", color = Color.White)
                            }
                        }
                        when (selectedAttachment.mediaKind) {
                            "image" -> {
                                val bytes = imageBytes[selectedAttachment.attachmentId]
                                val bitmap = bytes?.let { remember(it) { decodeIncidentMediaBitmap(it) } }
                                if (bitmap != null) {
                                    ZoomableIncidentImage(
                                        bitmap = bitmap,
                                        contentDescription = "Full-screen incident photo. Pinch to zoom, drag to pan, double tap to toggle zoom.",
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                        onSwipePrevious = { if (selectedIndex > 0) selectedAttachmentIndex = selectedIndex - 1 },
                                        onSwipeNext = { if (selectedIndex < attachments.lastIndex) selectedAttachmentIndex = selectedIndex + 1 },
                                    )
                                } else {
                                    Text("Photo is not available yet.", color = Color.White)
                                }
                            }
                            "video" -> {
                                val path = videoPaths[selectedAttachment.attachmentId]
                                if (path != null) {
                                    key(selectedAttachment.attachmentId) {
                                        AndroidView(
                                            factory = { viewContext ->
                                                VideoView(viewContext).apply {
                                                    val controls = MediaController(viewContext)
                                                    controls.setAnchorView(this)
                                                    setMediaController(controls)
                                                    setVideoPath(path)
                                                    setOnPreparedListener { player -> player.start() }
                                                    setOnErrorListener { _, _, _ ->
                                                        videoPlaybackErrors = videoPlaybackErrors + (
                                                            selectedAttachment.attachmentId to "This video format could not be played on this device."
                                                        )
                                                        true
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().weight(1f),
                                        )
                                    }
                                } else {
                                    Text("Video is not available yet.", color = Color.White)
                                }
                                videoPlaybackErrors[selectedAttachment.attachmentId]?.let {
                                    Text(it, color = Color.White)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            TextButton(
                                enabled = selectedIndex > 0,
                                onClick = { selectedAttachmentIndex = selectedIndex - 1 },
                            ) { Text("Previous", color = Color.White) }
                            TextButton(
                                enabled = selectedIndex < attachments.lastIndex,
                                onClick = { selectedAttachmentIndex = selectedIndex + 1 },
                            ) { Text("Next", color = Color.White) }
                        }
                    }
                }
            }
        }
    }
}
