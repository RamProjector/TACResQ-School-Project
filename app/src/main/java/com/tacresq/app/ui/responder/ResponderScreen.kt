package com.tacresq.app.ui.responder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.VideoView
import android.widget.MediaController
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tacresq.app.data.model.DutyStatus
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.User
import com.tacresq.app.data.remote.IncidentMediaAttachment
import com.tacresq.app.data.model.nextSteps
import com.tacresq.app.data.model.statusFor
import com.tacresq.app.data.repo.TacRepository
import com.tacresq.app.location.LocationProvider
import com.tacresq.app.location.ResponderLocationTrackingController
import com.tacresq.app.ui.common.Banner
import com.tacresq.app.ui.common.IncidentCard
import com.tacresq.app.ui.common.PollWhileStarted
import com.tacresq.app.ui.common.repositoryCallOrFailure
import com.tacresq.app.ui.common.ScreenHeader
import com.tacresq.app.ui.common.SyncStatus
import com.tacresq.app.ui.common.SectionHeading
import com.tacresq.app.ui.common.StatusPill
import com.tacresq.app.ui.common.actionLabel
import com.tacresq.app.ui.common.ZoomableIncidentImage
import com.tacresq.app.ui.common.decodeIncidentMediaBitmap
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import java.util.Locale
import java.io.File

internal fun shouldShowResponderClaimableEmptyState(
    dutyStatus: DutyStatus,
    loading: Boolean,
    claimableError: String?,
    claimableCount: Int,
    activeCount: Int,
): Boolean = dutyStatus == DutyStatus.AVAILABLE &&
    !loading &&
    claimableError == null &&
    claimableCount == 0 &&
    activeCount == 0

data class ResponderUiState(
    val incidents: List<Incident> = emptyList(),
    val claimableIncidents: List<Incident> = emptyList(),
    val claimableError: String? = null,
    val dutyStatus: DutyStatus = DutyStatus.OFF_DUTY,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val claimMessage: String? = null,
    val trackingIncidentId: Long? = null,
    val trackingStarting: Boolean = false,
    val trackingError: String? = null,
    val lastLocationSentAt: Long? = null,
    val lastLocationAccuracyM: Float? = null,
    val syncError: String? = null,
    val lastSyncedAtEpochMs: Long? = null,
    val evidenceIncidentId: Long? = null,
    val evidenceAttachments: List<IncidentMediaAttachment> = emptyList(),
    val evidenceLoading: Boolean = false,
    val evidenceError: String? = null,
)

/** Used for both the Field Responder and Driver roles. */
class ResponderViewModel(
    private val repo: TacRepository,
    private val location: LocationProvider,
    private val tracking: ResponderLocationTrackingController,
) : ViewModel() {
    private val _state = MutableStateFlow(ResponderUiState())
    val state: StateFlow<ResponderUiState> = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var refreshRequested = false

    init {
        viewModelScope.launch {
            tracking.status.collect { status ->
                _state.update {
                    it.copy(
                        trackingIncidentId = status.incidentId,
                        trackingStarting = status.starting,
                        trackingError = status.message,
                        lastLocationSentAt = status.lastSentAtEpochMillis,
                        lastLocationAccuracyM = status.lastAccuracyMeters,
                    )
                }
            }
        }
    }

    fun refresh() {
        if (refreshJob?.isActive == true) {
            // If an action completes during a refresh, queue one follow-up so the
            // screen cannot finish with the pre-action server snapshot.
            refreshRequested = true
            return
        }
        _state.update { it.copy(refreshing = true) }
        refreshJob = viewModelScope.launch {
            try {
                val me = repo.me()
                val mine = repo.myIncidents()
                val refreshError = me.exceptionOrNull() ?: mine.exceptionOrNull()
                val currentUserId = me.getOrNull()?.id
                val serverIncidents = mine.getOrNull()
                val trackingId = tracking.status.value.incidentId
                val trackingEnded = trackingId != null && serverIncidents != null &&
                    (currentUserId == null || serverIncidents.none {
                        it.id == trackingId && it.statusFor(currentUserId) == IncidentStatus.EN_ROUTE
                    })
                if (trackingEnded) {
                    tracking.stop("Location sharing stopped because this incident is no longer assigned en route.")
                }
                val userDuty = me.getOrNull()?.dutyStatus ?: _state.value.dutyStatus
                // Do not present an empty list as "no available incidents" when the
                // claimable-request query failed or the current duty state is unverified.
                val claimableResult = if (me.isSuccess && userDuty == DutyStatus.AVAILABLE) {
                    repo.getClaimableIncidents()
                } else null
                val claimable = claimableResult?.getOrNull().orEmpty()
                val claimableError = when {
                    me.isFailure && userDuty == DutyStatus.AVAILABLE ->
                        "Could not verify your current duty status. Claimable requests are hidden until a successful refresh."
                    claimableResult?.isFailure == true ->
                        claimableResult?.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                            ?: "Could not load incidents available for claiming. Refresh before claiming."
                    else -> null
                }
                _state.update { s ->
                    // The aggregate can stay en-route while another unit is still travelling.
                    // Stop only when this device's own assignment is no longer en route.
                    s.copy(
                        loading = false,
                        refreshing = false,
                        dutyStatus = userDuty,
                        incidents = serverIncidents ?: s.incidents,
                        claimableIncidents = claimable,
                        claimableError = claimableError,
                        trackingIncidentId = if (trackingEnded) null else s.trackingIncidentId,
                        trackingError = if (trackingEnded) "Location sharing stopped because this incident is no longer assigned en route." else s.trackingError,
                        syncError = refreshError?.message,
                        lastSyncedAtEpochMs = if (refreshError == null) System.currentTimeMillis() else s.lastSyncedAtEpochMs,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // Unexpected repository exceptions must not leave the refresh spinner stuck
                // or unlock duty controls as if the assignment check had succeeded.
                _state.update { s ->
                    s.copy(
                        loading = false,
                        refreshing = false,
                        syncError = failure.message ?: "Could not verify assignments. Refresh and try again.",
                        claimableError = if (s.dutyStatus == DutyStatus.AVAILABLE) failure.message ?: "Could not verify claimable requests. Refresh and try again." else null,
                    )
                }
            } finally {
                _state.update { it.copy(refreshing = false) }
                val runQueuedRefresh = refreshRequested
                refreshRequested = false
                refreshJob = null
                if (runQueuedRefresh) refresh()
            }
        }
    }

    fun setDuty(status: DutyStatus) = act { repo.setDutyStatus(status) }

    fun resumeTracking(incidentId: Long) {
        if (_state.value.busy) return
        // Claim the action synchronously so rapid taps cannot start duplicate verification/tracking.
        _state.update {
            it.copy(
                busy = true,
                trackingError = null,
                // A resumed session must not present a previous session's send as current.
                lastLocationSentAt = null,
                lastLocationAccuracyM = null,
            )
        }
        viewModelScope.launch {
            try {
                val current = repositoryCallOrFailure { repo.myIncidents() }
                val me = repositoryCallOrFailure { repo.me() }
                val incident = current.getOrNull()?.firstOrNull { it.id == incidentId }
                val ownStatus = incident?.assignedUserStatuses
                    ?.firstOrNull { it.userId == me.getOrNull()?.id }?.status ?: incident?.status
                val failure = when {
                    current.isFailure -> current.exceptionOrNull()?.message ?: "Could not verify the active assignment."
                    me.isFailure -> me.exceptionOrNull()?.message ?: "Could not verify your responder identity."
                    ownStatus != IncidentStatus.EN_ROUTE -> "Location sharing is allowed only for your own en-route unit status. Refresh the assignment and try again."
                    !location.hasApproximatePermission() -> "Approximate location permission is not available. Location sharing remains off."
                    else -> null
                }
                if (failure == null) {
                    repositoryCallOrFailure { tracking.start(incidentId) }
                        .onFailure { startFailure ->
                            _state.update {
                                it.copy(
                                    trackingIncidentId = null,
                                    trackingStarting = false,
                                    trackingError = startFailure.message ?: "Location sharing could not start. Resume it explicitly.",
                                    error = startFailure.message ?: "Location sharing could not start. Resume it explicitly.",
                                )
                            }
                        }
                } else {
                    _state.update { it.copy(trackingError = failure, error = failure) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(
                        trackingError = failure.message ?: "Could not verify the active assignment. Location sharing remains off.",
                        error = failure.message ?: "Could not verify the active assignment. Location sharing remains off.",
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun stopTracking(message: String = "Location sharing stopped.") {
        tracking.stop(message)
        _state.update { it.copy(trackingIncidentId = null, trackingError = message) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun dismissClaimMessage() {
        _state.update { it.copy(claimMessage = null) }
    }

    fun claimIncident(incidentId: Long) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, claimMessage = null) }
        viewModelScope.launch {
            val result = repo.claimIncident(incidentId)
            val outcome = result.getOrNull()
            val errorMsg = if (result.isFailure) {
                result.exceptionOrNull()?.message ?: "Could not claim incident."
            } else if (outcome?.status == "error") {
                outcome.message ?: "Could not claim incident."
            } else null

            val successMsg = if (outcome?.status == "claimed") {
                "Incident #${incidentId} claimed successfully!"
            } else if (outcome?.status == "already_assigned") {
                "You are already assigned to incident #${incidentId}."
            } else null

            _state.update { s ->
                s.copy(
                    busy = false,
                    error = errorMsg,
                    claimMessage = successMsg,
                )
            }
            refresh()
        }
    }

    private fun act(call: suspend () -> Result<*>) {
        if (_state.value.busy) return
        // Set busy before launching; Compose may deliver another tap before the coroutine runs.
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val result = try {
                    call()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Result.failure<Nothing>(failure)
                }
                _state.update { s ->
                    s.copy(
                        error = result.exceptionOrNull()?.message
                            ?: if (result.isFailure) "The action failed. Refresh and try again." else null,
                    )
                }
                if (result.isSuccess) {
                    // refresh() queues a follow-up when an earlier sync is still active.
                    // Do not cancel and replace the job: its finally block could clear the
                    // reference to the newer job and make overlapping refreshes possible.
                    refresh()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(error = failure.message ?: "The action failed. Refresh and try again.")
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
    private var evidenceJob: Job? = null

    fun loadIncidentEvidence(incidentId: Long) {
        if (incidentId <= 0) return
        if (_state.value.incidents.none { it.id == incidentId }) {
            _state.update { it.copy(evidenceIncidentId = incidentId, evidenceLoading = false,
                evidenceAttachments = emptyList(), evidenceError = "This request is no longer in your assigned incident list. Refresh before opening its evidence.") }
            return
        }
        if (_state.value.evidenceIncidentId == incidentId && _state.value.evidenceLoading) return
        evidenceJob?.cancel()
        _state.update { it.copy(evidenceIncidentId = incidentId, evidenceAttachments = emptyList(),
            evidenceLoading = true, evidenceError = null) }
        evidenceJob = viewModelScope.launch {
            repo.incidentMedia(incidentId)
                .onSuccess { attachments ->
                    _state.update { current ->
                        if (current.evidenceIncidentId != incidentId) current
                        else current.copy(evidenceAttachments = attachments, evidenceLoading = false, evidenceError = null)
                    }
                }
                .onFailure { failure ->
                    _state.update { current ->
                        if (current.evidenceIncidentId != incidentId) current
                        else current.copy(evidenceLoading = false,
                            evidenceError = failure.message ?: "Request evidence could not be loaded.")
                    }
                }
        }
    }

    suspend fun downloadIncidentMedia(path: String): Result<ByteArray> =
        repo.downloadIncidentMedia(path)

}

@Composable
fun ResponderScreen(
    vm: ResponderViewModel,
    user: User,
    onLogout: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenMap: (Long) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var trackingNowEpochMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.trackingIncidentId, state.lastLocationSentAt) {
        while (state.trackingIncidentId != null && isActive) {
            trackingNowEpochMillis = System.currentTimeMillis()
            delay(15_000L)
        }
    }
    PollWhileStarted { vm.refresh() }
    val context = LocalContext.current
    val mediaScope = rememberCoroutineScope()
    var previewDownloadJob by remember { mutableStateOf<Job?>(null) }
    var expandedEvidenceIncidentId by remember { mutableStateOf<Long?>(null) }
    var previewingEvidence by remember { mutableStateOf<IncidentMediaAttachment?>(null) }
    var previewEvidenceBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewEvidenceVideoPath by remember { mutableStateOf<String?>(null) }
    var previewEvidenceLoading by remember { mutableStateOf(false) }
    var previewEvidenceError by remember { mutableStateOf<String?>(null) }

    fun dismissEvidencePreview() {
        previewDownloadJob?.cancel()
        previewDownloadJob = null
        previewEvidenceLoading = false
        previewingEvidence = null
        previewEvidenceBitmap = null
        previewEvidenceVideoPath = null
        previewEvidenceError = null
    }

    DisposableEffect(Unit) {
        onDispose { previewDownloadJob?.cancel() }
    }

    fun openEvidence(attachment: IncidentMediaAttachment) {
        previewDownloadJob?.cancel()
        previewingEvidence = attachment
        previewEvidenceBitmap = null
        previewEvidenceVideoPath = null
        previewEvidenceError = null
        previewEvidenceLoading = true
        previewDownloadJob = mediaScope.launch {
            var preparedVideoFile: File? = null
            try {
                val result = vm.downloadIncidentMedia(attachment.storagePath)
                if (!isActive || previewingEvidence != attachment) return@launch
                if (result.isSuccess) {
                    val bytes = result.getOrThrow()
                    if (attachment.mediaKind == "image") {
                        val bitmap = withContext(Dispatchers.IO) { decodeIncidentMediaBitmap(bytes) }
                        if (!isActive) return@launch
                        if (bitmap == null) previewEvidenceError = "This image could not be decoded."
                        else previewEvidenceBitmap = bitmap
                    } else {
                        val extension = if (attachment.mimeType == "video/webm") "webm" else "mp4"
                        withContext(Dispatchers.IO) {
                            File.createTempFile("tacresq-responder-evidence-", ".$extension", context.cacheDir).also { file ->
                                // Track the file before writing so cancellation or an I/O
                                // failure cannot orphan a partially written cache file.
                                preparedVideoFile = file
                                file.writeBytes(bytes)
                            }
                        }
                        if (!isActive) return@launch
                        previewEvidenceVideoPath = preparedVideoFile?.absolutePath
                        // Ownership transfers to the preview-path DisposableEffect.
                        preparedVideoFile = null
                    }
                } else {
                    previewEvidenceError = result.exceptionOrNull()?.message
                        ?: "Request evidence could not be downloaded."
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isActive) {
                    previewEvidenceError = failure.message
                        ?: "Request evidence could not be prepared."
                }
            } finally {
                preparedVideoFile?.delete()
                if (previewingEvidence == attachment) previewEvidenceLoading = false
            }
        }
    }

    var permissionActionIncident by remember { mutableStateOf<Incident?>(null) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val incident = permissionActionIncident
        permissionActionIncident = null
        if (incident != null) {
            if (granted) vm.resumeTracking(incident.id)
            else vm.stopTracking("Approximate location permission was denied; location sharing remains off.")
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val incident = permissionActionIncident
        if (incident != null && granted) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                permissionActionIncident = null
                vm.resumeTracking(incident.id)
            } else {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        } else if (incident != null) {
            permissionActionIncident = null
            vm.stopTracking("Notifications are required to show the active location-sharing service.")
        }
    }

    fun beginOrResumeWithPermission(incident: Incident) {
        permissionActionIncident = incident
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            permissionActionIncident = null
            vm.resumeTracking(incident.id)
        } else {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    val active = state.incidents.filter { it.status.isActive }
    val history = state.incidents.filterNot { it.status.isActive }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            ScreenHeader(
                title = "Field response",
                subtitle = "Review your assignments, claim dispatch-approved incidents, and manage optional location sharing.",
                onOpenNotifications = onOpenNotifications,
            )
        }

        if (state.syncError != null) item { SyncStatus(state.lastSyncedAtEpochMs, state.syncError) }

        // The claimable-request error card below already provides a retry action
        // backed by the same refresh operation. Keep one recovery affordance visible.
        if (state.dutyStatus != DutyStatus.AVAILABLE || state.claimableError == null) {
            item {
                OutlinedButton(
                    onClick = vm::refresh,
                    enabled = !state.refreshing && !state.loading,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (state.refreshing || state.loading) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp), strokeWidth = 2.dp)
                        Text("Refreshing assignments…")
                    } else {
                        Text("Refresh assignments")
                    }
                }
            }
        }

        item {
            DutyCard(
                current = state.dutyStatus,
                canChange = active.isEmpty() && !state.loading && !state.refreshing && state.syncError == null,
                unavailableMessage = when {
                    state.loading || state.refreshing -> "Checking assignments before allowing duty changes."
                    state.syncError != null -> "Could not verify assignments. Refresh before changing duty status."
                    else -> "Status follows your incident progress."
                },
                busy = state.busy,
                onChange = vm::setDuty,
            )
        }

        state.error?.let { message ->
            item { Banner(message, isError = true, onDismiss = vm::dismissError) }
        }

        state.claimMessage?.let { message ->
            item { Banner(message, isError = false, onDismiss = vm::dismissClaimMessage) }
        }

        if (state.dutyStatus == DutyStatus.AVAILABLE && state.claimableError != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Claimable requests unavailable", style = MaterialTheme.typography.titleSmall)
                        Text(
                            state.claimableError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(onClick = vm::refresh, enabled = !state.refreshing) {
                            Text("Retry")
                        }
                    }
                }
            }
        }

        if (state.dutyStatus == DutyStatus.AVAILABLE && state.claimableIncidents.isNotEmpty()) {
            item { SectionHeading("Available for field claiming", "Open incidents ready for assignment", count = state.claimableIncidents.size) }
            items(state.claimableIncidents, key = { "claim_${it.id}" }) { incident ->
                IncidentCard(incident) {
                    val assignedCount = incident.assignedUserIds.ifEmpty { listOfNotNull(incident.assignedTo) }.distinct().size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text(
                            "This incident was made available for field units by dispatch.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        StatusPill("$assignedCount/5 assigned", MaterialTheme.colorScheme.primary)
                    }
                    Button(
                        onClick = { vm.claimIncident(incident.id) },
                        enabled = !state.busy && !state.refreshing && state.claimableError == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.AssignmentTurnedIn, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Claim ${incident.publicNumberLabel}")
                    }
                }
            }
        }

        // A failed sync is already explained by SyncStatus and the disabled DutyCard.
        // Do not render a second "Assignments unavailable" card for the same failure.
        if (active.isEmpty() && state.loading) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Checking assignments", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Verifying your current response status.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        if (shouldShowResponderClaimableEmptyState(
                dutyStatus = state.dutyStatus,
                loading = state.loading || state.refreshing,
                claimableError = state.claimableError,
                claimableCount = state.claimableIncidents.size,
                activeCount = active.size,
            )
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Icon(
                                Icons.Filled.AssignmentTurnedIn,
                                contentDescription = null,
                                modifier = Modifier.padding(10.dp).size(22.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("No incidents available", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "You're available for field assignments. New incidents will appear here when dispatch makes them claimable.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (active.isNotEmpty()) {
            item {
                SectionHeading(
                    "Your active responses",
                    "Your assigned incidents and optional location sharing",
                    count = active.size,
                )
            }
            if (active.any { it.statusFor(user.id) == IncidentStatus.EN_ROUTE }) {
                item {
                    Text(
                        "Incident progress is maintained by dispatch. GPS sharing reports your location; it does not confirm arrival or change incident status.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (active.any { incident ->
                    val latitude = incident.latitude
                    val longitude = incident.longitude
                    latitude != null && longitude != null &&
                        latitude.isFinite() && longitude.isFinite() &&
                        latitude in -90.0..90.0 && longitude in -180.0..180.0
                }
            ) {
                item {
                    Text(
                        "Route previews send your approximate current location and the incident's location to the configured routing service. If it fails, no second provider is contacted; use external Maps and confirm the destination with dispatch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        items(active, key = { it.id }) { incident ->
            var requestDetailsExpanded by remember(incident.id) { mutableStateOf(false) }
            IncidentCard(incident) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Team progress", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val ownStatus = incident.statusFor(user.id)
                    StatusPill(ownStatus.label, ownStatus)
                }
                OutlinedButton(
                    onClick = { requestDetailsExpanded = !requestDetailsExpanded },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (requestDetailsExpanded) "Hide request details" else "View request details")
                }
                if (requestDetailsExpanded) {
                    ResponderRequestDetails(incident)
                }
                OutlinedButton(
                    onClick = {
                        if (expandedEvidenceIncidentId == incident.id) {
                            expandedEvidenceIncidentId = null
                        } else {
                            expandedEvidenceIncidentId = incident.id
                            vm.loadIncidentEvidence(incident.id)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (expandedEvidenceIncidentId == incident.id) "Hide request evidence" else "View request evidence")
                }
                if (expandedEvidenceIncidentId == incident.id) {
                    when {
                        state.evidenceIncidentId != incident.id || state.evidenceLoading -> {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Loading request evidence…", modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                        state.evidenceError != null -> {
                            Text(state.evidenceError.orEmpty(), color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { vm.loadIncidentEvidence(incident.id) }) { Text("Retry") }
                        }
                        state.evidenceAttachments.isEmpty() -> {
                            Text("No photos or videos are attached to this request.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        else -> {
                            state.evidenceAttachments.forEach { attachment ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(if (attachment.mediaKind == "image") "Photo evidence" else "Video evidence",
                                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            (attachment.sizeBytes / 1024).toString() + " KiB · " + attachment.mimeType,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { openEvidence(attachment) }) { Text("Open") }
                                }
                            }
                        }
                    }
                }

                val latitude = incident.latitude
                val longitude = incident.longitude
                if (
                    latitude != null && longitude != null &&
                    latitude.isFinite() && longitude.isFinite() &&
                    latitude in -90.0..90.0 && longitude in -180.0..180.0
                ) {
                    OutlinedButton(
                        onClick = { onOpenMap(incident.id) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open in-app route preview")
                    }
                } else {
                    Text(
                        "No valid map pin. Use the landmark and confirm the destination with dispatch.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                val ownStatus = incident.statusFor(user.id)
                if (ownStatus == IncidentStatus.ASSIGNED || ownStatus == IncidentStatus.EN_ROUTE) {
                    val sharing = state.trackingIncidentId == incident.id
                    val trackingMessage = state.trackingError.takeIf { sharing }
                    val deliveryFreshness = responderLocationDeliveryFreshness(
                        state.lastLocationSentAt,
                        trackingNowEpochMillis,
                    )
                    val deliveryDelayed = sharing && deliveryFreshness == ResponderLocationDeliveryFreshness.DELAYED
                    val deliveryTimestampInvalid = sharing && deliveryFreshness == ResponderLocationDeliveryFreshness.INVALID_TIMESTAMP
                    val trackingNeedsAttention = sharing && !state.trackingStarting &&
                        (trackingMessage != null || deliveryDelayed || deliveryTimestampInvalid)
                    val trackingStatusLabel = when {
                        trackingMessage != null && !state.trackingStarting -> "Needs attention"
                        deliveryDelayed -> "Location delayed"
                        deliveryTimestampInvalid -> "Check device time"
                        sharing && (state.trackingStarting || deliveryFreshness == ResponderLocationDeliveryFreshness.WAITING) -> "Starting"
                        sharing -> "Updating"
                        else -> "Off"
                    }
                    val trackingTint = when {
                        trackingNeedsAttention -> MaterialTheme.colorScheme.error
                        sharing -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(
                            1.dp,
                            when {
                                trackingNeedsAttention -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                                sharing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                else -> MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = when {
                                trackingNeedsAttention -> MaterialTheme.colorScheme.errorContainer
                                sharing -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "Location sharing",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                StatusPill(trackingStatusLabel, trackingTint)
                            }
                            val lastLocationSentAt = state.lastLocationSentAt
                            Text(
                                when {
                                    !sharing -> "Location sharing is off."
                                    lastLocationSentAt == null && trackingMessage != null ->
                                        "Waiting for the first confirmed location update."
                                    lastLocationSentAt == null ->
                                        "Waiting for location…"
                                    deliveryDelayed ->
                                        "No confirmed location update for over 60 seconds. Dispatch may be seeing an outdated position; check connectivity and location access."
                                    deliveryTimestampInvalid ->
                                        "The last location-send time is invalid. Verify the device clock and confirm your position with dispatch."
                                    trackingMessage != null ->
                                        trackingMessage
                                    else ->
                                        "Approximate location updates are reaching the server for this en-route response."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (sharing && lastLocationSentAt != null && !deliveryTimestampInvalid) {
                                val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                                    .format(java.util.Date(lastLocationSentAt))
                                val ageSeconds = ((trackingNowEpochMillis - lastLocationSentAt) / 1_000L).coerceAtLeast(0L)
                                val ageLabel = when {
                                    ageSeconds < 60L -> "${ageSeconds}s ago"
                                    ageSeconds < 3_600L -> "${ageSeconds / 60L}m ago"
                                    else -> "${ageSeconds / 3_600L}h ago"
                                }
                                Text(
                                    "Last confirmed send $time · $ageLabel${state.lastLocationAccuracyM?.let { " · reported accuracy ±${it.toInt()} m" } ?: " · accuracy unavailable"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (deliveryDelayed || deliveryTimestampInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            trackingMessage?.let {
                                Text(it, color = if (trackingNeedsAttention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                            if (sharing) {
                                OutlinedButton(onClick = { vm.stopTracking("Location sharing stopped by you.") }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Stop location sharing")
                                }
                            } else if (ownStatus == IncidentStatus.EN_ROUTE) {
                                Button(onClick = { beginOrResumeWithPermission(incident) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Resume location sharing")
                                }
                            } else {
                                Text(
                                    "Location sharing becomes available after dispatch records the team as en route.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item { SectionHeading("Incident history", "Resolved and cancelled assignments", count = history.size) }
            items(history, key = { it.id }) { incident ->
                IncidentCard(incident)
            }
        }
    }



    DisposableEffect(previewEvidenceVideoPath) {
        val path = previewEvidenceVideoPath
        onDispose { path?.let { File(it).delete() } }
    }

    previewingEvidence?.let { attachment ->
        Dialog(
            onDismissRequest = { dismissEvidencePreview() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black,
                shape = androidx.compose.ui.graphics.RectangleShape,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text(
                            if (attachment.mediaKind == "image") "Request photo evidence" else "Request video evidence",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = { dismissEvidencePreview() }) { Text("Close", color = Color.White) }
                    }
                    val videoPath = previewEvidenceVideoPath
                    when {
                        previewEvidenceLoading -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) { CircularProgressIndicator() }
                        previewEvidenceBitmap != null -> ZoomableIncidentImage(
                            bitmap = previewEvidenceBitmap!!,
                            modifier = Modifier.fillMaxSize(),
                            contentDescription = "Request photo evidence",
                        )
                        videoPath != null -> AndroidView(
                            factory = { viewContext ->
                                VideoView(viewContext).apply {
                                    val controls = MediaController(viewContext)
                                    controls.setAnchorView(this)
                                    setMediaController(controls)
                                    setVideoPath(videoPath)
                                    setOnPreparedListener { player -> player.start() }
                                    setOnErrorListener { _, _, _ ->
                                        previewEvidenceError = "This video format could not be played on this device."
                                        true
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    previewEvidenceError?.let { message ->
                        Text(message, color = Color.White, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }

}


@Composable
private fun ResponderRequestDetails(incident: Incident) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(
            "Request details",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            incident.publicNumberLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Requester contact",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (incident.requesterName.isNullOrBlank() && incident.requesterPhone.isNullOrBlank()) {
                Text("No requester contact details were provided.", style = MaterialTheme.typography.bodyMedium)
            } else {
                incident.requesterName?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                incident.requesterPhone?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        val latitude = incident.latitude
        val longitude = incident.longitude
        if (
            latitude != null && longitude != null &&
            latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Incident coordinates",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    String.format(Locale.US, "%.6f, %.6f", latitude, longitude),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        incident.accuracyM?.takeIf { it.isFinite() && it >= 0f }?.let { accuracy ->
            Text("Reported location accuracy: ±${accuracy.toInt()} m", style = MaterialTheme.typography.bodySmall)
        }
        incident.locationRecordedAt?.takeIf { it.isNotBlank() }?.let { recordedAt ->
            Text("Location captured: $recordedAt", style = MaterialTheme.typography.bodySmall)
        }
        incident.locationSource?.takeIf { it.isNotBlank() }?.let { source ->
            val label = when (source.lowercase()) {
                "gps" -> "GPS location"
                "manual" -> "Manually selected map pin"
                "none" -> "No location source recorded"
                else -> "Location source: $source"
            }
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        if (incident.requesterEditCount > 0) {
            Text(
                "Requester updated this report ${incident.requesterEditCount} time${if (incident.requesterEditCount == 1) "" else "s"}" +
                    (incident.requesterLastEditedAt?.takeIf { it.isNotBlank() }?.let { " · last updated $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@Composable
private fun DutyCard(
    current: DutyStatus,
    canChange: Boolean,
    unavailableMessage: String,
    busy: Boolean,
    onChange: (DutyStatus) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Duty status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                StatusPill(
                    current.label,
                    if (current == DutyStatus.AVAILABLE) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canChange) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = current == DutyStatus.AVAILABLE,
                        onClick = { onChange(DutyStatus.AVAILABLE) },
                        enabled = !busy && current != DutyStatus.AVAILABLE,
                        label = { Text("Available") },
                    )
                    FilterChip(
                        selected = current == DutyStatus.OFF_DUTY,
                        onClick = { onChange(DutyStatus.OFF_DUTY) },
                        enabled = !busy && current != DutyStatus.OFF_DUTY,
                        label = { Text("Off duty") },
                    )
                }
            } else {
                Text(unavailableMessage, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
