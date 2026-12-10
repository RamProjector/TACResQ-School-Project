package com.tacresq.app.ui.dispatcher

import androidx.activity.compose.BackHandler

import android.net.Uri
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Photo
import com.tacresq.app.R
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.IconButton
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
import com.tacresq.app.data.realtime.NotificationRealtime
import com.tacresq.app.ui.common.Banner
import com.tacresq.app.ui.common.IncidentOverviewItem
import com.tacresq.app.ui.common.formatTime
import com.tacresq.app.ui.common.PollWhileStarted
import com.tacresq.app.ui.common.repositoryCallOrFailure
import com.tacresq.app.ui.common.ScreenHeader
import com.tacresq.app.ui.common.SyncStatus
import com.tacresq.app.ui.common.SectionHeading
import com.tacresq.app.ui.common.StatusPill
import com.tacresq.app.ui.common.ZoomableIncidentImage
import com.tacresq.app.ui.common.decodeIncidentMediaBitmap
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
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
    val assignmentCompletedIncidentId: Long? = null,
    val reviewIncidentId: Long? = null,
    val reviewMedia: List<IncidentMediaAttachment> = emptyList(),
    val reviewMediaLoading: Boolean = false,
    val reviewMediaError: String? = null,
)

class DispatcherViewModel(
    private val repo: TacRepository,
    realtime: NotificationRealtime,
) : ViewModel() {
    private val _state = MutableStateFlow(DispatcherUiState())
    val state: StateFlow<DispatcherUiState> = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var refreshRequested = false
    private var historyJob: Job? = null

    init {
        // Realtime carries only a change hint. Always reload the protected location
        // RPC; debounce bursts from multiple responders and retain screen polling
        // as the recovery path when the socket is unavailable.
        viewModelScope.launch {
            realtime.responderLocationHints.collectLatest {
                delay(300)
                refresh()
            }
        }
    }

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

    fun prepareAssignment() = _state.update {
        it.copy(error = null, notice = null, assignmentCompletedIncidentId = null)
    }

    fun assign(incident: Incident, userIds: List<Long>) {
        val snapshot = _state.value
        if (snapshot.busy || !snapshot.assignmentDataFresh) {
            if (!snapshot.busy) {
                _state.update { it.copy(error = "Responder availability is stale. Refresh the queue before assigning.") }
                refresh()
            }
            return
        }
        if (userIds.isEmpty() || userIds.size > 5 || userIds.distinct().size != userIds.size) {
            _state.update { it.copy(error = "Select between one and five different available responders.") }
            return
        }
        val currentIncident = snapshot.incidents.firstOrNull { current ->
            current.id == incident.id && current.status in listOf(
                IncidentStatus.PENDING, IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE,
            )
        }
        if (currentIncident == null) {
            _state.update { it.copy(error = "This incident is no longer eligible for assignment. Refresh the dispatch queue.") }
            refresh()
            return
        }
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
        val existingTeamCount = currentIncident.assignedUserIds
            .ifEmpty { listOfNotNull(currentIncident.assignedTo) }
            .distinct().size
        if (userIds.any { it !in currentlyAvailableIds } ||
            userIds.size > (5 - existingTeamCount).coerceAtLeast(0)
        ) {
            _state.update {
                it.copy(
                    error = "One or more selected responders are no longer available, or the team is full. Availability is being refreshed.",
                    assignmentDataFresh = false,
                )
            }
            refresh()
            return
        }
        // Claim synchronously so two rapid taps cannot start duplicate assignment calls.
        _state.update {
            it.copy(
                busy = true,
                error = null,
                notice = null,
                assignmentCompletedIncidentId = null,
            )
        }
        viewModelScope.launch {
            val result = repositoryCallOrFailure { repo.assignIncident(currentIncident.id, userIds) }
            result.onSuccess { updated ->
                val names = _state.value.units.filter { it.id in userIds }.joinToString(", ") { it.name }
                _state.update { state ->
                    state.copy(
                        busy = false,
                        notice = "Incident #${updated.id} assigned to ${names.ifBlank { "the selected response team" }}.",
                        assignmentCompletedIncidentId = updated.id,
                        incidents = state.incidents.map { if (it.id == updated.id) updated else it },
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
                refresh()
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
                            notice = "$releasedName released from incident #${updated.id}.",
                            incidents = current.incidents.map { if (it.id == updated.id) updated else it },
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
                            notice = "Incident #${updated.id} updated to ${to.label}.",
                            incidents = current.incidents.map { if (it.id == updated.id) updated else it },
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
                            notice = if (claimable) "Incident #${updated.id} is now available for field claiming."
                            else "Field claiming disabled for incident #${updated.id}.",
                            incidents = state.incidents.map { if (it.id == updated.id) updated else it },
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

    suspend fun streamIncidentMedia(path: String): Result<String> =
        repo.streamIncidentMedia(path)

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

internal fun matchesDispatcherSearch(incident: Incident, query: String): Boolean {
    val normalized = query.trim()
    if (normalized.isEmpty()) return true
    return listOfNotNull(
        incident.publicNumberLabel,
        incident.incidentReference,
        incident.type.label,
        incident.description,
        incident.requesterName,
        incident.requesterPhone,
        incident.locationNotes,
    ).any { it.contains(normalized, ignoreCase = true) }
}

internal fun matchesDispatcherUnitSearch(unit: User, query: String): Boolean {
    val normalized = query.trim()
    if (normalized.isEmpty()) return true
    return listOfNotNull(unit.name, unit.role.label, unit.phone, unit.dutyStatus?.label)
        .any { it.contains(normalized, ignoreCase = true) }
}

internal fun matchesAssignmentResponderSearch(unit: User, query: String): Boolean {
    val normalized = query.trim()
    if (normalized.isEmpty()) return true
    return listOfNotNull(unit.name, unit.role.label, unit.phone)
        .any { it.contains(normalized, ignoreCase = true) }
}

internal fun dispatcherProgressActionLabel(next: IncidentStatus): String = when (next) {
    IncidentStatus.EN_ROUTE -> "Mark team deployed"
    IncidentStatus.ON_SCENE -> "Mark team on scene"
    IncidentStatus.TRANSPORTING -> "Mark transport in progress"
    IncidentStatus.RESOLVED -> "Complete incident"
    else -> next.label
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
    var assignmentReturnToReviewId by remember { mutableStateOf<Long?>(null) }
    var selectedUnitIds by remember { mutableStateOf(setOf<Long>()) }
    var releaseCandidate by remember { mutableStateOf<Pair<Incident, Long>?>(null) }
    // History state is shared so only one incident timeline can be expanded at a time.
    var expandedHistoryIncidentId by remember { mutableStateOf<Long?>(null) }
    var queueClock by remember { mutableStateOf(Instant.now()) }
    var dispatcherSearchQuery by remember { mutableStateOf("") }
    val normalizedSearchQuery = dispatcherSearchQuery.trim()
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            queueClock = Instant.now()
        }
    }
    LaunchedEffect(focusedIncidentId) {
        if (focusedIncidentId != null) dispatcherSearchQuery = ""
    }

    // Oldest known submissions stay at the top. Missing/invalid timestamps are surfaced
    // first with an explicit warning rather than silently treating them as recent.
    val matchingIncidents = state.incidents.filter { matchesDispatcherSearch(it, normalizedSearchQuery) }
    val pending = matchingIncidents
        .filter { it.status == IncidentStatus.PENDING }
        .sortedWith(compareBy<Incident> { incident ->
            incident.createdAt?.let { raw -> runCatching { Instant.parse(raw) }.getOrNull() } ?: Instant.MIN
        }.thenBy { it.id })
    val activeAssignmentStatuses = setOf(
        IncidentStatus.ASSIGNED,
        IncidentStatus.EN_ROUTE,
        IncidentStatus.ON_SCENE,
        IncidentStatus.TRANSPORTING,
    )
    val activeIncidents = matchingIncidents.filter { it.status in activeAssignmentStatuses }
    val focusedIncident = focusedIncidentId?.let { targetId -> state.incidents.firstOrNull { it.id == targetId } }
    val allClosedIncidents = matchingIncidents
        .filter { it.status == IncidentStatus.RESOLVED || it.status == IncidentStatus.CANCELLED }
        .sortedByDescending { incident ->
            incident.createdAt?.let { raw -> runCatching { Instant.parse(raw) }.getOrNull() } ?: Instant.MIN
        }
        .let { if (normalizedSearchQuery.isBlank()) it.take(5) else it }
    val focusedClosedIncident = focusedIncident?.takeIf {
        it.status == IncidentStatus.RESOLVED || it.status == IncidentStatus.CANCELLED
    }
    val recentClosedIncidents = allClosedIncidents.let { recent ->
        if (focusedClosedIncident != null && recent.none { it.id == focusedClosedIncident.id }) {
            recent + focusedClosedIncident
        } else recent
    }
    val filteredUnits = state.units.filter { matchesDispatcherUnitSearch(it, normalizedSearchQuery) }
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
    val reviewIncident = state.reviewIncidentId?.let { id -> state.incidents.firstOrNull { it.id == id } }
    if (state.reviewIncidentId != null) {
        // Hardware Back and Android's edge-swipe Back dismiss the review just like its visible Back action.
        BackHandler(enabled = true) { vm.closeIncidentReview() }
        if (reviewIncident != null) {
            IncidentReviewScreen(
                incident = reviewIncident,
                units = state.units,
                attachments = state.reviewMedia,
                loading = state.reviewMediaLoading,
                error = state.reviewMediaError,
                onDownload = vm::downloadIncidentMedia,
                onStreamVideo = vm::streamIncidentMedia,
                onRetry = vm::retryIncidentReviewMedia,
                onBack = vm::closeIncidentReview,
                onShowLocation = onShowLocation,
                onRespondAssign = {
                    vm.prepareAssignment()
                    assignmentReturnToReviewId = reviewIncident.id
                    assignmentCandidate = reviewIncident
                    selectedUnitIds = emptySet()
                    vm.closeIncidentReview()
                },
                additionalActions = {
                    when {
                        reviewIncident.status == IncidentStatus.PENDING -> {
                            TextButton(onClick = { vm.setIncidentClaimable(reviewIncident.id, !reviewIncident.isClaimable) }, enabled = !state.busy && state.assignmentDataFresh, modifier = Modifier.heightIn(min = 44.dp)) {
                                Text(if (reviewIncident.isClaimable) "Disable field claiming" else "Allow field claiming")
                            }
                            TextButton(onClick = { onOpenChat(reviewIncident.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                                Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open conversation")
                            }
                        }
                        reviewIncident.status in activeAssignmentStatuses -> {
                            val uniqueTeamIds = reviewIncident.assignedUserIds.ifEmpty { listOfNotNull(reviewIncident.assignedTo) }.distinct()
                            SectionHeading("Update dispatch progress")
                            val nextSteps = reviewIncident.status.nextSteps()
                            nextSteps.forEach { next ->
                                if (nextSteps.size == 1) {
                                    Button(onClick = { vm.advanceIncident(reviewIncident, next) }, enabled = !state.busy && state.assignmentDataFresh, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(dispatcherProgressActionLabel(next)) }
                                } else {
                                    OutlinedButton(onClick = { vm.advanceIncident(reviewIncident, next) }, enabled = !state.busy && state.assignmentDataFresh, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(dispatcherProgressActionLabel(next)) }
                                }
                            }
                            if (uniqueTeamIds.size > 1 && reviewIncident.status in listOf(IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE)) {
                                uniqueTeamIds.forEach { memberId ->
                                    val memberName = state.units.firstOrNull { it.id == memberId }?.name ?: "Field unit #$memberId"
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(memberName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { releaseCandidate = reviewIncident to memberId }, enabled = !state.busy && state.assignmentDataFresh) { Text("Release") }
                                    }
                                }
                            }
                            TextButton(onClick = { onOpenChat(reviewIncident.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                                Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open conversation")
                            }
                            val showHistory = expandedHistoryIncidentId == reviewIncident.id
                            TextButton(onClick = { expandedHistoryIncidentId = if (showHistory) null else reviewIncident.id; if (!showHistory) vm.loadAssignmentHistory(reviewIncident.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                                Text(if (showHistory) "Hide assignment history" else "View assignment history")
                            }
                            if (showHistory) AssignmentHistoryPanel(incidentId = reviewIncident.id, historyIncidentId = state.assignmentHistoryIncidentId, history = state.assignmentHistory, loading = state.assignmentHistoryLoading, error = state.assignmentHistoryError, units = state.units, currentUserId = user.id, onRetry = { vm.loadAssignmentHistory(reviewIncident.id) })
                        }
                        else -> {
                            val showHistory = expandedHistoryIncidentId == reviewIncident.id
                            TextButton(onClick = { expandedHistoryIncidentId = if (showHistory) null else reviewIncident.id; if (!showHistory) vm.loadAssignmentHistory(reviewIncident.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                                Text(if (showHistory) "Hide assignment history" else "View assignment history")
                            }
                            if (showHistory) AssignmentHistoryPanel(incidentId = reviewIncident.id, historyIncidentId = state.assignmentHistoryIncidentId, history = state.assignmentHistory, loading = state.assignmentHistoryLoading, error = state.assignmentHistoryError, units = state.units, currentUserId = user.id, onRetry = { vm.loadAssignmentHistory(reviewIncident.id) })
                        }
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Incident is no longer in the loaded queue.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = vm::closeIncidentReview) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Return to dispatch queue")
                }
            }
        }
        return
    }

    // The assignment page must use the latest queue snapshot, not the Incident object captured
    // when it opened. A refresh can change assignment state while the page is visible.
    val currentAssignmentCandidate = assignmentCandidate?.let { candidate ->
        state.incidents.firstOrNull { current ->
            current.id == candidate.id && current.status in listOf(
                IncidentStatus.PENDING, IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE,
            )
        }
    }
    LaunchedEffect(state.assignmentCompletedIncidentId, assignmentCandidate?.id) {
        val completedId = state.assignmentCompletedIncidentId
        if (completedId != null && completedId == assignmentCandidate?.id) {
            val reviewId = assignmentReturnToReviewId
            assignmentCandidate = null
            assignmentReturnToReviewId = null
            selectedUnitIds = emptySet()
            if (reviewId != null) vm.openIncidentReview(reviewId)
        }
    }
    LaunchedEffect(state.assignmentDataFresh, availableUnits) {
        if (state.assignmentDataFresh) {
            val currentlyAvailableIds = availableUnits.map { it.id }.toSet()
            selectedUnitIds = selectedUnitIds.intersect(currentlyAvailableIds)
        }
    }
    val existingTeamCount = currentAssignmentCandidate?.let { candidate ->
        candidate.assignedUserIds.ifEmpty { listOfNotNull(candidate.assignedTo) }.distinct().size
    } ?: 0
    val maxTeamSelection = (5 - existingTeamCount).coerceAtLeast(0)

    val closeAssignment: () -> Unit = {
        if (!state.busy) {
            val reviewId = assignmentReturnToReviewId
            assignmentReturnToReviewId = null
            assignmentCandidate = null
            selectedUnitIds = emptySet()
            if (reviewId != null) vm.openIncidentReview(reviewId)
        }
    }
    if (assignmentCandidate != null) {
        // Assignment is a child activity of incident review; system Back must
        // restore that review just like the visible Back action.
        BackHandler { closeAssignment() }
        val candidate = currentAssignmentCandidate
        if (candidate == null) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(enabled = !state.busy, onClick = closeAssignment) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text("Assign responders", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                Text("This incident is no longer eligible for assignment. Refresh the dispatch queue before trying again.")
                OutlinedButton(onClick = vm::refresh, enabled = !state.loading && !state.busy) { Text("Refresh queue") }
            }
        } else {
            DispatcherAssignmentScreen(
                incident = candidate,
                availableUnits = availableUnits,
                currentTeam = candidate.assignedUserIds.ifEmpty { listOfNotNull(candidate.assignedTo) }
                    .distinct().mapNotNull { memberId -> state.units.firstOrNull { it.id == memberId } },
                selectedUnitIds = selectedUnitIds,
                maxTeamSelection = maxTeamSelection,
                busy = state.busy,
                loading = state.loading,
                assignmentDataFresh = state.assignmentDataFresh,
                error = state.error,
                onBack = closeAssignment,
                onToggleUnit = { unitId, checked ->
                    selectedUnitIds = if (checked) {
                        if (selectedUnitIds.size < maxTeamSelection) selectedUnitIds + unitId else selectedUnitIds
                    } else selectedUnitIds - unitId
                },
                onRefresh = { vm.dismissMessages(); vm.refresh() },
                onAssign = { vm.assign(candidate, selectedUnitIds.toList()) },
            )
        }
        return
    }

    val queueListState = rememberLazyListState()
    val pendingEmptyBanner = pending.isNotEmpty() && availableUnits.isEmpty()
    val showPendingLoading = state.loading && state.incidents.isEmpty()
    val showPendingEmpty = !showPendingLoading && pending.isEmpty()
    val showActiveEmpty = !state.loading && activeIncidents.isEmpty()
    val showClosedSection = recentClosedIncidents.isNotEmpty() || normalizedSearchQuery.isNotBlank()
    val showUnitEmpty = state.units.isEmpty()
    val showUnitSearchEmpty = filteredUnits.isEmpty() && normalizedSearchQuery.isNotBlank()

    LaunchedEffect(
        focusedIncidentId, pending, activeIncidents, recentClosedIncidents,
        state.notice, state.error, state.loading, state.incidents.size,
        showPendingEmpty, showActiveEmpty, showClosedSection, showUnitEmpty,
        showUnitSearchEmpty, pendingEmptyBanner,
    ) {
        val targetIndex = dispatcherQueueItemIndex(
            focusedIncidentId = focusedIncidentId,
            pending = pending,
            active = activeIncidents,
            closed = recentClosedIncidents,
            noticeVisible = state.notice != null,
            errorVisible = state.error != null,
            pendingEmptyBanner = pendingEmptyBanner,
            pendingLoading = showPendingLoading,
            pendingEmpty = showPendingEmpty,
            activeEmpty = showActiveEmpty,
            closedSection = showClosedSection,
            closedEmpty = showClosedSection && recentClosedIncidents.isEmpty(),
            unitEmpty = showUnitEmpty,
            unitSearchEmpty = showUnitSearchEmpty,
        )
        if (targetIndex != null) queueListState.animateScrollToItem(targetIndex)
    }

    LazyColumn(
        state = queueListState,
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
                pending = state.incidents.count { it.status == IncidentStatus.PENDING },
                active = state.incidents.count { it.status in activeAssignmentStatuses },
                available = availableUnits.size,
                availabilityConfirmed = state.assignmentDataFresh,
            )
        }
        state.notice?.let { item { Banner(it, isError = false, onDismiss = vm::dismissMessages) } }
        state.error?.let { item { Banner(it, isError = true, onDismiss = vm::dismissMessages) } }

        item {
            OutlinedTextField(
                value = dispatcherSearchQuery,
                onValueChange = { dispatcherSearchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search incidents and field units") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (dispatcherSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { dispatcherSearchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
            )
        }
        item {
            SectionHeading(
                "Pending incidents",
                if (state.assignmentDataFresh) "Oldest requests first" else "Last loaded queue · unconfirmed",
                count = pending.size,
            )
        }
        if (pending.isNotEmpty() && availableUnits.isEmpty()) {
            item {
                Banner(
                    text = if (state.assignmentDataFresh) {
                        "No responders or drivers are currently available. Team assignment and field claiming must wait until a unit goes on duty."
                    } else {
                        "No units were marked available in the last loaded snapshot. Current availability is unconfirmed; refresh before relying on it."
                    },
                    isError = false,
                )
            }
        }
        if (state.loading && state.incidents.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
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
                        normalizedSearchQuery.isNotBlank() -> "No matching pending incidents."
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
            IncidentOverviewItem(incident, supportingText = waitingAgeLabel(incident.createdAt, queueClock), selected = focusedIncidentId == incident.id, onClick = { vm.openIncidentReview(incident.id) })
        }

        item {
            SectionHeading(
                "Active incidents",
                if (state.assignmentDataFresh) {
                    "Dispatch records one shared progress milestone for the assigned team."
                } else {
                    "Last loaded queue · unconfirmed"
                },
                count = activeIncidents.size,
            )
        }
        if (!state.loading && activeIncidents.isEmpty()) {
            item {
                Text(
                    when {
                        normalizedSearchQuery.isNotBlank() -> "No matching active incidents."
                        state.syncError != null -> "No active incidents in the last loaded queue. Current status is unconfirmed; refresh before relying on this list."
                        else -> "No active incidents right now. Newly submitted requests will appear in the pending queue."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(activeIncidents, key = { "active-" + it.id }) { incident ->
            val teamIds = incident.assignedUserIds.ifEmpty { listOfNotNull(incident.assignedTo) }
            IncidentOverviewItem(incident, supportingText = if (teamIds.isEmpty()) "No response team assigned" else "Response team assigned", selected = focusedIncidentId == incident.id, onClick = { vm.openIncidentReview(incident.id) })
        }

        if (recentClosedIncidents.isNotEmpty() || normalizedSearchQuery.isNotBlank()) {
            item {
                SectionHeading(
                    "Closed incidents",
                    "Latest 5 by request date · resolved or cancelled · read-only history",
                    count = recentClosedIncidents.size,
                )
            }
            if (recentClosedIncidents.isEmpty()) {
                item {
                    Text("No matching closed incidents.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(recentClosedIncidents, key = { it.id }) { incident ->
                IncidentOverviewItem(incident, supportingText = "Read-only incident history", selected = focusedIncidentId == incident.id, onClick = { vm.openIncidentReview(incident.id) })
            }
        }

        item {
            SectionHeading(
                "Field units",
                if (state.assignmentDataFresh) "Current availability" else "Last loaded availability · unconfirmed",
                count = filteredUnits.size,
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
        if (filteredUnits.isEmpty() && normalizedSearchQuery.isNotBlank()) {
            item {
                Text("No matching field units.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Put actionable units first without hiding other statuses or changing assignment eligibility.
        items(filteredUnits.sortedBy { it.dutyStatus != DutyStatus.AVAILABLE }, key = { "unit-" + it.id }) { unit ->
            UnitCard(unit)
        }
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

private fun dispatcherQueueItemIndex(
    focusedIncidentId: Long?,
    pending: List<Incident>,
    active: List<Incident>,
    closed: List<Incident>,
    noticeVisible: Boolean,
    errorVisible: Boolean,
    pendingEmptyBanner: Boolean,
    pendingLoading: Boolean,
    pendingEmpty: Boolean,
    activeEmpty: Boolean,
    closedSection: Boolean,
    closedEmpty: Boolean,
    unitEmpty: Boolean,
    unitSearchEmpty: Boolean,
): Int? {
    val targetId = focusedIncidentId ?: return null
    var index = 3 // Header, sync status, and summary.
    if (noticeVisible) index++
    if (errorVisible) index++
    index++ // Search.
    index++ // Pending heading.
    if (pendingEmptyBanner) index++
    if (pendingLoading || pendingEmpty) index++
    pending.indexOfFirst { it.id == targetId }.takeIf { it >= 0 }?.let { return index + it }
    index += pending.size

    index++ // Active heading.
    if (activeEmpty) index++
    active.indexOfFirst { it.id == targetId }.takeIf { it >= 0 }?.let { return index + it }
    index += active.size

    if (closedSection) {
        index++ // Closed heading.
        if (closedEmpty) index++
        closed.indexOfFirst { it.id == targetId }.takeIf { it >= 0 }?.let { return index + it }
        index += closed.size
    }

    // Field-unit section follows the incident queues. A notification target that
    // is not in a visible incident collection must not scroll to an unrelated row.
    if (unitEmpty) index++
    if (unitSearchEmpty) index++
    return null
}

@Composable
private fun DispatcherAssignmentScreen(
    incident: Incident,
    availableUnits: List<User>,
    currentTeam: List<User>,
    selectedUnitIds: Set<Long>,
    maxTeamSelection: Int,
    busy: Boolean,
    loading: Boolean,
    assignmentDataFresh: Boolean,
    error: String?,
    onBack: () -> Unit,
    onToggleUnit: (Long, Boolean) -> Unit,
    onRefresh: () -> Unit,
    onAssign: () -> Unit,
) {
    val isPending = incident.status == IncidentStatus.PENDING
    val hasCurrentTeam = currentTeam.isNotEmpty()
    var responderQuery by remember(incident.id) { mutableStateOf("") }
    val matchingAvailableUnits = availableUnits.filter { matchesAssignmentResponderSearch(it, responderQuery) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !busy) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back to dispatch queue") }
            Column(modifier = Modifier.weight(1f)) {
                Text("Assign responders", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(incident.publicNumberLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                if (isPending && !hasCurrentTeam) "Build response team" else "Add to response team",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                if (isPending && !hasCurrentTeam) "Select 1–5 available responders or drivers."
                else "Select up to $maxTeamSelection additional responders or drivers.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Selected ${selectedUnitIds.size} of $maxTeamSelection",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (error != null) Banner(error, isError = true)
        if (!assignmentDataFresh) {
            Banner("Responder availability is not confirmed. Refresh before assigning.", isError = true)
            OutlinedButton(onClick = onRefresh, enabled = !busy && !loading, modifier = Modifier.fillMaxWidth()) { Text("Refresh availability") }
        }
        SectionHeading("Incident details", "Confirm the request before dispatching", count = null)
        Text("Type · ${incident.type.label}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text("Requester · ${incident.requesterName?.takeIf { it.isNotBlank() } ?: "Not provided"}", style = MaterialTheme.typography.bodyMedium)
        Text("Contact · ${incident.requesterPhone?.takeIf { it.isNotBlank() } ?: "Not provided"}", style = MaterialTheme.typography.bodyMedium)
        Text("Location · ${incident.locationNotes?.takeIf { it.isNotBlank() } ?: "No location notes"}", style = MaterialTheme.typography.bodyMedium)
        incident.description?.takeIf { it.isNotBlank() }?.let { Text("Report · $it", style = MaterialTheme.typography.bodyMedium) }
        if (currentTeam.isNotEmpty()) {
            SectionHeading("Already assigned", "Current response team", count = currentTeam.size)
            currentTeam.forEachIndexed { index, member ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(member.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${member.role.label} · ${member.dutyStatus?.label ?: "Duty status unknown"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            when (member.isOnline) { true -> "Online"; false -> "Offline"; null -> "Unknown" },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (member.isOnline == true) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    member.phone?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (index < currentTeam.lastIndex) {
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        SectionHeading("Available responders", "Select the people you want to dispatch", count = availableUnits.size)
        OutlinedTextField(
            value = responderQuery,
            onValueChange = { responderQuery = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Search available responders") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = { if (responderQuery.isNotBlank()) IconButton(onClick = { responderQuery = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear responder search") } },
        )
        if (maxTeamSelection == 0) {
            Text("This response team has reached its five-member limit. No additional responders can be assigned.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (loading) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Refreshing responder availability…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (availableUnits.isEmpty()) {
            Text("No responders or drivers are currently available and online. Assignment is unavailable until a unit becomes available.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (matchingAvailableUnits.isEmpty()) {
            Text("No available responders match this search.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else matchingAvailableUnits.forEach { unit ->
            val selected = unit.id in selectedUnitIds
            Card(modifier = Modifier.fillMaxWidth().clickable(enabled = !busy && (selected || selectedUnitIds.size < maxTeamSelection)) { onToggleUnit(unit.id, !selected) }, shape = MaterialTheme.shapes.large, border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)), colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.Top) {
                    Checkbox(checked = selected, enabled = !busy && (selected || selectedUnitIds.size < maxTeamSelection), onCheckedChange = { onToggleUnit(unit.id, it) })
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(unit.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Text(unit.role.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StatusPill("Available", MaterialTheme.colorScheme.secondary)
                            StatusPill("Online", MaterialTheme.colorScheme.primary)
                        }
                        unit.phone?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        unit.lastSeenAt?.takeIf { it.isNotBlank() }?.let {
                            Text("Seen ${formatTime(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Text("This assigns responders to the incident as one response group. It does not appoint a team leader; field leadership must follow the authorized team roster and local operating procedure.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Assignments are checked again against the latest incident and unit availability before they are saved. A response team can contain up to five members.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onAssign,
                    enabled = !busy && assignmentDataFresh && selectedUnitIds.isNotEmpty() && selectedUnitIds.size <= maxTeamSelection,
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy) "Saving…" else "Assign team · ${selectedUnitIds.size}")
                }
                OutlinedButton(onClick = onBack, enabled = !busy, modifier = Modifier.heightIn(min = 54.dp)) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Back")
                }
            }
        }
    }
}
@Composable
private fun SummaryCard(pending: Int, active: Int, available: Int, availabilityConfirmed: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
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
    val available = unit.dutyStatus == DutyStatus.AVAILABLE
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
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
            Column(horizontalAlignment = androidx.compose.ui.Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                StatusPill(
                    unit.dutyStatus?.label ?: "Unknown",
                    if (available) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusPill(
                    when (unit.isOnline) {
                        true -> "Online"
                        false -> "Offline"
                        null -> "Presence unknown"
                    },
                    if (unit.isOnline == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                unit.lastSeenAt?.takeIf { it.isNotBlank() }?.let { timestamp ->
                    Text(
                        if (unit.isOnline == true) "Updated ${formatTime(timestamp)}" else "Last seen ${formatTime(timestamp)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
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
private fun ReviewSectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
fun IncidentReviewScreen(
    incident: Incident,
    units: List<User>,
    attachments: List<IncidentMediaAttachment>,
    loading: Boolean,
    error: String?,
    onDownload: suspend (String) -> Result<ByteArray>,
    onStreamVideo: suspend (String) -> Result<String>,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onShowLocation: (Long) -> Unit,
    onRespondAssign: (() -> Unit)?,
    additionalActions: @Composable ColumnScope.() -> Unit = {},
    teamSummary: String? = null,
    backLabel: String = "Back to queue",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imageBytes by remember(incident.id) { mutableStateOf<Map<String, ByteArray>>(emptyMap()) }
    var videoPaths by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var videoStreamUrls by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var streamingVideoIds by remember(incident.id) { mutableStateOf<Set<String>>(emptySet()) }
    var videoStreamErrors by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var downloadErrors by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var downloading by remember(incident.id) { mutableStateOf<Set<String>>(emptySet()) }
    var videoPlaybackErrors by remember(incident.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedAttachmentIndex by remember(incident.id) { mutableStateOf<Int?>(null) }
    val temporaryVideoFiles = remember(incident.id) { mutableListOf<File>() }
    DisposableEffect(incident.id) {
        onDispose { temporaryVideoFiles.forEach { it.delete() } }
    }

    fun requestVideoStream(attachment: IncidentMediaAttachment) {
        val id = attachment.attachmentId
        if (id in videoStreamUrls || id in streamingVideoIds) {
            selectedAttachmentIndex = attachments.indexOfFirst { it.attachmentId == id }.takeIf { it >= 0 }
            return
        }
        streamingVideoIds = streamingVideoIds + id
        videoStreamErrors = videoStreamErrors - id
        scope.launch {
            onStreamVideo(attachment.storagePath)
                .onSuccess { url ->
                    videoStreamUrls = videoStreamUrls + (id to url)
                    selectedAttachmentIndex = attachments.indexOfFirst { it.attachmentId == id }.takeIf { it >= 0 }
                }
                .onFailure { failure ->
                    videoStreamErrors = videoStreamErrors + (
                        id to (failure.message ?: "Video stream could not be started. Retry playback.")
                    )
                }
            streamingVideoIds = streamingVideoIds - id
        }
    }

    fun retryVideoStream(attachment: IncidentMediaAttachment) {
        val id = attachment.attachmentId
        videoStreamUrls = videoStreamUrls - id
        videoPlaybackErrors = videoPlaybackErrors - id
        videoStreamErrors = videoStreamErrors - id
        requestVideoStream(attachment)
    }

    fun closeAttachmentViewer() {
        videoStreamUrls = emptyMap()
        videoStreamErrors = emptyMap()
        videoPlaybackErrors = emptyMap()
        selectedAttachmentIndex = null
    }

    fun downloadAttachment(attachment: IncidentMediaAttachment) {
        val id = attachment.attachmentId
        if (id in downloading) return
        downloading = downloading + id
        downloadErrors = downloadErrors - id
        scope.launch {
            try {
                onDownload(attachment.storagePath)
                    .onSuccess { bytes ->
                        if (attachment.mediaKind == "image") {
                            imageBytes = imageBytes + (id to bytes)
                        } else {
                            val file = withContext(Dispatchers.IO) {
                                val extension = attachment.storagePath.substringAfterLast('.', "mp4")
                                File.createTempFile("tacresq-$id-", ".$extension", context.cacheDir)
                                    .apply { writeBytes(bytes) }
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

    // Photo previews are loaded sequentially so the report shows submitted evidence inline.
    // Videos remain on-demand because they can be substantially larger than image previews.
    LaunchedEffect(incident.id, attachments) {
        attachments.filter { it.mediaKind == "image" }.forEach { attachment ->
            val id = attachment.attachmentId
            if (id in imageBytes || id in downloading) return@forEach
            downloading = downloading + id
            downloadErrors = downloadErrors - id
            try {
                onDownload(attachment.storagePath)
                    .onSuccess { bytes -> imageBytes = imageBytes + (id to bytes) }
                    .onFailure { failure ->
                        downloadErrors = downloadErrors + (
                            id to (failure.message ?: "Photo download failed. Tap to retry.")
                        )
                    }
            } finally {
                downloading = downloading - id
            }
        }
    }

    val selectedAttachment = selectedAttachmentIndex?.let { attachments.getOrNull(it) }
    LaunchedEffect(selectedAttachment?.attachmentId) {
        val selected = selectedAttachment ?: return@LaunchedEffect
        if (selected.mediaKind == "video" && selected.attachmentId !in videoStreamUrls && selected.attachmentId !in videoPaths) {
            requestVideoStream(selected)
        }
    }

    val teamIds = incident.assignedUserIds.ifEmpty { listOfNotNull(incident.assignedTo) }.distinct()
    val teamNames = teamIds.mapNotNull { id -> units.firstOrNull { it.id == id }?.name }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val contentWidth = 840.dp
        val horizontalPadding = if (maxWidth > contentWidth + 32.dp) {
            (maxWidth - contentWidth) / 2
        } else {
            16.dp
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = 16.dp)
                .widthIn(max = contentWidth)
                .align(androidx.compose.ui.Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = backLabel)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Incident review", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Review the report and submitted evidence", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(incident.publicNumberLabel, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            StatusPill(incident.status)
            Text(incident.type.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Submitted ${incident.createdAt?.let(::formatTime) ?: "Time unavailable"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ReviewSectionCard(title = "Requester") {
            Text(
                incident.requesterName?.takeIf { it.isNotBlank() } ?: "Requester name unavailable",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                incident.requesterPhone?.takeIf { it.isNotBlank() } ?: "Phone number unavailable",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ReviewSectionCard(title = "Emergency report") {
            Text(
                incident.description?.takeIf { it.isNotBlank() } ?: "No additional emergency description was provided.",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        ReviewSectionCard(title = "Location") {
            Text(
                incident.locationNotes?.takeIf { it.isNotBlank() }
                    ?: "No landmark or access detail was provided.",
                style = MaterialTheme.typography.bodyMedium,
            )
        val coordinatesValid = incident.latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
            incident.longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
        if (coordinatesValid) {
            Text(
                String.format(
                    java.util.Locale.US,
                    "Coordinates · %.6f, %.6f",
                    incident.latitude,
                    incident.longitude,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            incident.accuracyM?.takeIf { it.isFinite() && it >= 0f }?.let { accuracy ->
                Text("Reported accuracy ±${accuracy.toInt()} m", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            incident.locationRecordedAt?.takeIf { it.isNotBlank() }?.let { recordedAt ->
                Text("Location recorded: ${recordedAt}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            incident.locationSource?.takeIf { it.isNotBlank() }?.let { source ->
                val sourceLabel = when (source.lowercase()) {
                    "gps" -> "GPS location"
                    "manual" -> "Manually selected map pin"
                    "none" -> "No location source recorded"
                    else -> "Location source: $source"
                }
                Text(sourceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { onShowLocation(incident.id) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open incident on GPS map")
            }
        } else {
            Text("No valid incident coordinates are available.", color = MaterialTheme.colorScheme.error)
        }
        }
        if (incident.requesterEditCount > 0) {
            Text(
                "Requester updated this report " + incident.requesterEditCount + " time" + (if (incident.requesterEditCount == 1) "" else "s") +
                    (incident.requesterLastEditedAt?.takeIf { it.isNotBlank() }?.let { " · last updated $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ReviewSectionCard(title = "Response team") {
            Text(
                teamSummary ?: when {
                    teamNames.isNotEmpty() -> teamNames.joinToString(", ")
                    teamIds.isNotEmpty() -> "Assigned field-unit details are unavailable."
                    else -> "No response team assigned."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val photoCount = attachments.count { it.mediaKind == "image" }
        val videoCount = attachments.count { it.mediaKind == "video" }
        SectionHeading("Evidence")
        if (!loading && error == null && attachments.isNotEmpty()) {
            Text(
                "$photoCount photos · $videoCount videos submitted",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
            )
        }
        when {
            loading -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Loading attachments…", modifier = Modifier.padding(start = 10.dp))
            }
            error != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(error, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onRetry) { Text("Retry loading attachments") }
            }
            attachments.isEmpty() -> Text("No photos or videos were attached to this SOS.")
            else -> attachments.forEach { attachment ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "Attachment ${attachments.indexOf(attachment) + 1} of ${attachments.size} · ${if (attachment.mediaKind == "video") "Video" else "Photo"}",
                            fontWeight = FontWeight.SemiBold,
                        )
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
                                        contentDescription = "Incident photo attachment · tap to enlarge",
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)
                                            .clickable { selectedAttachmentIndex = attachments.indexOf(attachment) },
                                        contentScale = ContentScale.Fit,
                                    )
                                } else {
                                    Text("This image could not be displayed.", color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = { imageBytes = imageBytes - attachment.attachmentId }) {
                                        Text("Reload photo")
                                    }
                                }
                            }
                            attachment.mediaKind == "video" -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        enabled = attachment.attachmentId !in streamingVideoIds,
                                        onClick = {
                                            if (videoStreamUrls[attachment.attachmentId] != null ||
                                                videoPaths[attachment.attachmentId] != null
                                            ) {
                                                selectedAttachmentIndex = attachments.indexOf(attachment)
                                            } else {
                                                requestVideoStream(attachment)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            when {
                                                attachment.attachmentId in streamingVideoIds -> "Preparing video stream…"
                                                videoStreamUrls[attachment.attachmentId] != null -> "Play streamed video"
                                                videoPaths[attachment.attachmentId] != null -> "Play downloaded video"
                                                else -> "Stream video"
                                            },
                                        )
                                    }
                                    TextButton(
                                        enabled = attachment.attachmentId !in downloading,
                                        onClick = { downloadAttachment(attachment) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (attachment.attachmentId in downloading) "Downloading…"
                                            else "Download for offline",
                                        )
                                    }
                                    videoStreamErrors[attachment.attachmentId]?.let {
                                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        TextButton(onClick = { retryVideoStream(attachment) }) {
                                            Text("Retry stream")
                                        }
                                    }
                                    videoPlaybackErrors[attachment.attachmentId]?.let {
                                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            else -> {
                                OutlinedButton(
                                    enabled = attachment.attachmentId !in downloading,
                                    onClick = { downloadAttachment(attachment) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Filled.Photo, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (attachment.attachmentId in downloading) "Loading…" else "Load photo")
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
        if (onRespondAssign != null && incident.status in setOf(IncidentStatus.PENDING, IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE)) {
            Button(onClick = onRespondAssign, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (incident.status == IncidentStatus.PENDING) "Respond" else "Manage response team")
            }
            Text("Assignment is revalidated against the latest dispatch queue and unit availability before it is submitted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        additionalActions()
        }
    }

    selectedAttachmentIndex?.let { selectedIndex ->
        val selectedAttachment = attachments.getOrNull(selectedIndex)
        if (selectedAttachment != null) {
            Dialog(
                onDismissRequest = { closeAttachmentViewer() },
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
                            IconButton(onClick = { closeAttachmentViewer() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Close attachment viewer", tint = Color.White)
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
                                val streamUrl = videoStreamUrls[selectedAttachment.attachmentId]
                                val downloadedPath = videoPaths[selectedAttachment.attachmentId]
                                if (streamUrl != null || downloadedPath != null) {
                                    key(selectedAttachment.attachmentId) {
                                        AndroidView(
                                            factory = { viewContext ->
                                                VideoView(viewContext).apply {
                                                    val controls = MediaController(viewContext)
                                                    controls.setAnchorView(this)
                                                    setMediaController(controls)
                                                    if (streamUrl != null) setVideoURI(Uri.parse(streamUrl))
                                                    else setVideoPath(downloadedPath!!)
                                                    setOnPreparedListener { player -> player.start() }
                                                    setOnErrorListener { _, _, _ ->
                                                        videoPlaybackErrors = videoPlaybackErrors + (
                                                            selectedAttachment.attachmentId to "This video could not be streamed. Check the connection and retry."
                                                        )
                                                        true
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().weight(1f),
                                            onRelease = { it.stopPlayback() },
                                        )
                                    }
                                } else if (selectedAttachment.attachmentId in streamingVideoIds) {
                                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                        CircularProgressIndicator(color = Color.White)
                                        Text("Preparing secure video stream…", color = Color.White, modifier = Modifier.padding(top = 64.dp))
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            videoStreamErrors[selectedAttachment.attachmentId] ?: "Video stream is not available.",
                                            color = Color.White,
                                        )
                                        TextButton(onClick = { requestVideoStream(selectedAttachment) }) {
                                            Text("Retry stream", color = Color.White)
                                        }
                                    }
                                }
                                videoPlaybackErrors[selectedAttachment.attachmentId]?.let {
                                    Text(it, color = Color.White)
                                    TextButton(onClick = { retryVideoStream(selectedAttachment) }) {
                                        Text("Retry stream", color = Color.White)
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            IconButton(
                                enabled = selectedIndex > 0,
                                onClick = { selectedAttachmentIndex = selectedIndex - 1 },
                            ) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = "Previous attachment", tint = Color.White)
                            }
                            IconButton(
                                enabled = selectedIndex < attachments.lastIndex,
                                onClick = { selectedAttachmentIndex = selectedIndex + 1 },
                            ) {
                                Icon(Icons.Filled.ArrowForward, contentDescription = "Next attachment", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
