package com.tacresq.app.ui.requester

import androidx.activity.compose.BackHandler

import android.content.ContentResolver
import android.net.Uri
import android.widget.Toast
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.os.SystemClock
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.CarCrash
import androidx.compose.material.icons.outlined.Flood
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.locationbutton.compose.LocationButton
import androidx.core.locationbutton.compose.LocationButtonTextType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tacresq.app.data.local.SessionStore
import com.tacresq.app.data.model.CachedRequesterIncidentStatus
import com.tacresq.app.data.model.GeoFix
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import com.tacresq.app.data.model.IncidentType
import com.tacresq.app.data.model.User
import com.tacresq.app.data.repo.ApiException
import com.tacresq.app.data.repo.TacRepository
import com.tacresq.app.data.repo.isDefinitiveIncidentRejection
import com.tacresq.app.location.LocationCaptureResult
import com.tacresq.app.location.LocationProvider
import com.tacresq.app.location.LocationSettingsCheck
import com.tacresq.app.ui.common.Banner
import com.tacresq.app.ui.common.IncidentCard
import com.tacresq.app.ui.common.hasValidIncidentLocationPin
import com.tacresq.app.ui.common.MapLoadStatusOverlay
import com.tacresq.app.ui.common.PollWhileStarted
import com.tacresq.app.ui.common.repositoryCallOrFailure
import com.tacresq.app.ui.common.ScreenHeader
import com.tacresq.app.ui.common.SectionHeading
import com.tacresq.app.ui.common.StatusPill
import com.tacresq.app.ui.common.SyncStatus
import com.tacresq.app.ui.common.formatTime
import com.tacresq.app.ui.common.ZoomableIncidentImage
import com.tacresq.app.ui.common.decodeIncidentMediaBitmap
import com.tacresq.app.ui.theme.tacResQCardStroke
import com.tacresq.app.ui.common.IncidentVideoThumbnail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Instant
import java.util.Locale
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import kotlin.math.abs
import kotlin.math.ceil

private const val REQUESTER_MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

internal fun mergeRequesterEvidenceUris(
    existing: List<String>,
    incoming: List<String>,
    maxFiles: Int = 5,
): List<String> {
    require(maxFiles > 0) { "The attachment limit must be positive." }
    return (existing + incoming).distinct().take(maxFiles)
}

data class PendingRequesterMedia(
    val clientUploadId: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val filePath: String,
) {
    fun requestBody(): RequestBody = RequesterFileRequestBody(File(filePath), mimeType, sizeBytes)
}

private class RequesterFileRequestBody(
    private val file: File,
    private val mimeType: String,
    private val expectedSize: Long,
) : RequestBody() {
    override fun contentType(): MediaType = mimeType.toMediaType()
    override fun contentLength(): Long = expectedSize

    override fun writeTo(sink: BufferedSink) {
        if (!file.isFile || file.length() != expectedSize) {
            throw IOException("The saved camera evidence is missing or has changed. Keep the request open and record the evidence again.")
        }
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > expectedSize) throw IOException("The saved evidence changed during upload.")
                sink.write(buffer, 0, count)
            }
            if (total != expectedSize) throw IOException("The saved evidence could not be read completely.")
        }
    }
}

private class UriContentRequestBody(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val mimeType: String,
    private val expectedSize: Long,
) : RequestBody() {
    override fun contentType(): MediaType = mimeType.toMediaType()
    override fun contentLength(): Long = expectedSize

    override fun writeTo(sink: BufferedSink) {
        val input = resolver.openInputStream(uri)
            ?: throw IOException("The selected media file is no longer available.")
        input.use { stream ->
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                if (total > expectedSize) {
                    throw IOException("The selected file changed size before upload. Select it again.")
                }
                sink.write(buffer, 0, count)
            }
            if (total != expectedSize) {
                throw IOException("The selected file could not be read completely. Select it again.")
            }
        }
    }
}

data class RequesterUiState(
    val incidents: List<Incident> = emptyList(),
    val loading: Boolean = true,
    val sending: Boolean = false,
    val pendingSosAvailable: Boolean = false,
    val pendingSosCanBeDiscarded: Boolean = false,
    val pendingSosCheckInProgress: Boolean = true,
    val pendingSosCheckError: String? = null,
    val restoredDraft: SessionStore.RequesterDraft? = null,
    val draftRestoreComplete: Boolean = false,
    val draftSaving: Boolean = false,
    val draftSavedAtEpochMillis: Long? = null,
    val draftSaveError: String? = null,
    val capturingLocation: Boolean = false,
    val locationFix: GeoFix? = null,
    val locationError: String? = null,
    val notice: String? = null,
    val error: String? = null,
    val syncError: String? = null,
    val lastSyncedAtEpochMs: Long? = null,
    val cachedIncidentStatuses: List<CachedRequesterIncidentStatus> = emptyList(),
    val isShowingCachedIncidentStatuses: Boolean = false,
    val hasCurrentIncidentStatus: Boolean = false,
    val refreshInProgress: Boolean = false,
    val mediaUploadIncidentId: Long? = null,
    val mediaUploadProgress: String? = null,
    val failedMediaUploads: List<PendingRequesterMedia> = emptyList(),
    val editMediaIncidentId: Long? = null,
    val editMediaAttachments: List<com.tacresq.app.data.remote.IncidentMediaAttachment> = emptyList(),
    val editMediaLoading: Boolean = false,
    val editMediaBusy: Boolean = false,
    val editMediaError: String? = null,
)

internal fun requesterRequestLabel(incidentId: Long, incidents: List<Incident>): String =
    incidents.firstOrNull { it.id == incidentId }?.publicNumberLabel ?: "Incident number syncing"

internal fun requesterHistoryLabel(incidentId: Long, incidents: List<Incident>): String {
    val incident = incidents.firstOrNull { it.id == incidentId } ?: return requesterRequestLabel(incidentId, incidents)
    val sequence = requesterSequenceNumber(incidentId, incidents)
    val reference = incident.incidentReference?.takeIf { it.isNotBlank() }
    return if (sequence > 0 && reference != null) {
        "Your request #$sequence · reference #$reference"
    } else {
        requesterRequestLabel(incidentId, incidents)
    }
}

internal fun requesterLocationRequirementError(hasFreshPin: Boolean): String? =
    if (hasFreshPin) null else "Capture a fresh device location or choose the incident location on the map. A landmark or access note is optional and cannot replace the location pin."

internal fun canConfirmRequesterMapLocation(
    mapStyleLoaded: Boolean,
    mapDataLoaded: Boolean,
    mapLoadError: Boolean,
    startsAtTaclobanDefault: Boolean,
    userAdjustedMap: Boolean,
): Boolean = mapStyleLoaded && mapDataLoaded && !mapLoadError &&
    (!startsAtTaclobanDefault || userAdjustedMap)

/** Stable requester-local ordinal; the public TRQ reference remains a separate identifier. */
internal fun requesterSequenceNumber(incidentId: Long, incidents: List<Incident>): Int {
    val chronological = incidents.sortedWith(compareBy<Incident> { it.createdAt.orEmpty() }.thenBy { it.id })
    val index = chronological.indexOfFirst { it.id == incidentId }
    return if (index < 0) 0 else index + 1
}

/** The primary active request has its own home card; keep it out of history. */
internal fun requesterHistoryIncidents(
    incidents: List<Incident>,
    primaryActiveIncidentId: Long?,
): List<Incident> = incidents.filter { it.id != primaryActiveIncidentId }

internal fun requesterEditResponseMatches(
    updated: Incident,
    type: IncidentType,
    description: String,
    locationNotes: String,
    latitude: Double?,
    longitude: Double?,
    locationSource: String,
): Boolean {
    fun coordinateMatches(actual: Double?, expected: Double?): Boolean = when {
        actual == null || expected == null -> actual == expected
        !actual.isFinite() || !expected.isFinite() -> false
        else -> abs(actual - expected) <= 0.000001
    }

    return updated.type == type &&
        updated.description.orEmpty() == description.trim() &&
        updated.locationNotes.orEmpty() == locationNotes.trim() &&
        coordinateMatches(updated.latitude, latitude) &&
        coordinateMatches(updated.longitude, longitude) &&
        updated.locationSource == locationSource
}

internal fun canUseCurrentRequesterActions(
    hasCurrentIncidentStatus: Boolean,
    refreshInProgress: Boolean,
): Boolean = hasCurrentIncidentStatus && !refreshInProgress

private fun requesterIncidentIcon(type: IncidentType) = when (type) {
    IncidentType.MEDICAL -> Icons.Outlined.MedicalServices
    IncidentType.FIRE -> Icons.Outlined.LocalFireDepartment
    IncidentType.VEHICULAR -> Icons.Outlined.CarCrash
    IncidentType.DISASTER -> Icons.Outlined.Flood
    IncidentType.OTHER -> Icons.Outlined.Warning
}

@Composable
private fun RequesterHistoryCard(
    incident: Incident,
    localSequence: Int,
) {
    var expanded by rememberSaveable(incident.id) { mutableStateOf(false) }
    val description = incident.description?.trim().orEmpty()
    val locationNotes = incident.locationNotes?.trim().orEmpty()
    val hasDetails = description.isNotEmpty() || locationNotes.isNotEmpty() ||
        incident.latitude != null || incident.longitude != null
    val submitted = formatTime(incident.createdAt)
    val location = locationNotes.ifBlank { "Location details in report" }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = tacResQCardStroke(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(requesterIncidentIcon(incident.type), contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        incident.type.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        if (localSequence > 0) "Your request #$localSequence" else "Your request",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                }
                StatusPill(incident.status.requesterLabel, incident.status)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    incident.publicNumberLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (submitted.isNotBlank()) {
                    Text(
                        submitted,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                location,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (hasDetails) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.Start),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                ) {
                    Text(if (expanded) "Hide details" else "View details")
                }
            }
            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (description.isNotEmpty()) {
                    Text("Emergency details", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                    Text(description, style = MaterialTheme.typography.bodyMedium)
                }
                if (locationNotes.isNotEmpty()) {
                    Text("Landmark / access", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                    Text(locationNotes, style = MaterialTheme.typography.bodyMedium)
                }
                if (incident.latitude != null && incident.longitude != null) {
                    Text("Location pin recorded", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("No location pin on record", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

class RequesterViewModel(
    private val repo: TacRepository,
    private val location: LocationProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(RequesterUiState())
    val state: StateFlow<RequesterUiState> = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var refreshRequested = false
    private var pendingSosCheckJob: Job? = null
    private var pendingSosCheckRequested = false
    private var pendingMediaRestoreJob: Job? = null
    private val requesterDraftWriteMutex = Mutex()
    private var requesterDraftWritesInFlight = 0

    fun restorePendingRequesterMedia() {
        pendingMediaRestoreJob?.cancel()
        pendingMediaRestoreJob = viewModelScope.launch {
            repo.pendingRequesterMedia()
                .onSuccess { record ->
                    val restored = record?.attachments.orEmpty().map { item ->
                        PendingRequesterMedia(
                            clientUploadId = item.clientUploadId,
                            displayName = item.displayName,
                            mimeType = item.mimeType,
                            sizeBytes = item.sizeBytes,
                            filePath = item.filePath,
                        )
                    }
                    val missing = restored.filterNot { media ->
                        val file = File(media.filePath)
                        file.isFile && file.length() == media.sizeBytes
                    }
                    _state.update {
                        it.copy(
                            mediaUploadIncidentId = record?.incidentId,
                            failedMediaUploads = restored,
                            error = if (missing.isNotEmpty()) {
                                "Some saved request evidence files are missing or changed. Do not resend the SOS; recapture the missing evidence and contact dispatch if needed."
                            } else it.error,
                        )
                    }
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            error = failure.message ?: "Saved request evidence could not be restored safely.",
                        )
                    }
                }
        }
    }

    fun restoreRequesterDraft() {
        if (_state.value.draftRestoreComplete) return
        viewModelScope.launch {
            repositoryCallOrFailure { repo.requesterDraft() }
                .onSuccess { draft ->
                    _state.update { it.copy(restoredDraft = draft, draftRestoreComplete = true) }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            draftRestoreComplete = true,
                            error = error.message ?: "The saved request draft could not be restored safely.",
                        )
                    }
                }
        }
    }

    fun saveRequesterDraft(type: IncidentType?, description: String, locationNotes: String) {
        requesterDraftWritesInFlight += 1
        _state.update { it.copy(draftSaving = true, draftSaveError = null) }
        viewModelScope.launch {
            try {
                requesterDraftWriteMutex.withLock {
                    repositoryCallOrFailure { repo.saveRequesterDraft(type, description, locationNotes) }
                        .onSuccess {
                            _state.update { it.copy(draftSavedAtEpochMillis = System.currentTimeMillis()) }
                        }
                        .onFailure { failure ->
                            _state.update {
                                it.copy(draftSaveError = failure.message ?: "The request draft could not be saved.")
                            }
                        }
                }
            } finally {
                requesterDraftWritesInFlight = (requesterDraftWritesInFlight - 1).coerceAtLeast(0)
                _state.update { it.copy(draftSaving = requesterDraftWritesInFlight > 0) }
            }
        }
    }

    fun saveRequesterDraftField(field: SessionStore.RequesterDraftField, value: String) {
        requesterDraftWritesInFlight += 1
        _state.update { it.copy(draftSaving = true, draftSaveError = null) }
        viewModelScope.launch {
            try {
                requesterDraftWriteMutex.withLock {
                    repositoryCallOrFailure { repo.saveRequesterDraftField(field, value) }
                        .onSuccess {
                            _state.update {
                                it.copy(draftSavedAtEpochMillis = System.currentTimeMillis(), draftSaveError = null)
                            }
                        }
                        .onFailure { failure ->
                            _state.update {
                                it.copy(draftSaveError = failure.message ?: "The request field could not be saved on this phone.")
                            }
                        }
                }
            } finally {
                requesterDraftWritesInFlight = (requesterDraftWritesInFlight - 1).coerceAtLeast(0)
                _state.update { it.copy(draftSaving = requesterDraftWritesInFlight > 0) }
            }
        }
    }

    fun clearRequesterDraft() {
        viewModelScope.launch {
            requesterDraftWriteMutex.withLock {
                repositoryCallOrFailure { repo.clearRequesterDraft() }
                    .onFailure { failure ->
                        _state.update {
                            it.copy(error = failure.message ?: "The saved request draft could not be cleared.")
                        }
                    }
            }
        }
    }

    fun refreshPendingSos() {
        if (pendingSosCheckJob?.isActive == true) {
            // A resume can happen while the previous account-scoped check is still
            // finishing. Queue one authoritative follow-up instead of dropping it.
            pendingSosCheckRequested = true
            return
        }
        _state.update {
            it.copy(pendingSosCheckInProgress = true, pendingSosCheckError = null)
        }
        pendingSosCheckJob = viewModelScope.launch {
            try {
                val pending = repo.hasPendingIncident()
                _state.update {
                    it.copy(
                        pendingSosAvailable = pending,
                        pendingSosCanBeDiscarded = it.pendingSosCanBeDiscarded && pending,
                        pendingSosCheckInProgress = false,
                        pendingSosCheckError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        pendingSosCheckInProgress = false,
                        pendingSosCheckError = e.message?.takeIf { message -> message.isNotBlank() }
                            ?: "TACResQ couldn't verify whether an earlier SOS is still awaiting confirmation. Check again before creating another request.",
                    )
                }
            } finally {
                pendingSosCheckJob = null
                if (pendingSosCheckRequested) {
                    pendingSosCheckRequested = false
                    refreshPendingSos()
                }
            }
        }
    }

    fun retryPendingSos() {
        val current = _state.value
        if (current.sending || current.refreshInProgress) return
        _state.update { it.copy(sending = true, error = null, notice = null, pendingSosCanBeDiscarded = false) }
        viewModelScope.launch {
            try {
                repositoryCallOrFailure { repo.retryPendingIncident() }
                    .onSuccess { created ->
                        _state.update {
                            it.copy(
                                sending = false,
                                pendingSosAvailable = false,
                                notice = "The previously saved SOS was confirmed by the server. Review the request below and contact dispatch directly if the emergency is still active.",
                                incidents = listOf(created) + it.incidents.filterNot { existing -> existing.id == created.id },
                            )
                        }
                        refresh()
                    }
                    .onFailure { e ->
                        val canDiscard = (e as? ApiException)?.httpCode?.let(::isDefinitiveIncidentRejection) == true
                        _state.update {
                            it.copy(
                                sending = false,
                                pendingSosCanBeDiscarded = canDiscard,
                                error = e.message ?: "The saved SOS is still unresolved. Do not create a replacement request.",
                            )
                        }
                        refreshPendingSos()
                    }
            } finally {
                _state.update { if (it.sending) it.copy(sending = false) else it }
            }
        }
    }

    fun discardRejectedPendingSos() {
        val current = _state.value
        if (current.sending || current.refreshInProgress || !current.pendingSosCanBeDiscarded) return
        _state.update { it.copy(sending = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                repositoryCallOrFailure { repo.discardPendingIncident() }
                    .onSuccess {
                        _state.update {
                            it.copy(
                                sending = false,
                                pendingSosAvailable = false,
                                pendingSosCanBeDiscarded = false,
                                notice = "The rejected saved SOS was discarded. Review the details carefully before sending a new request.",
                            )
                        }
                    }
                    .onFailure { e ->
                        _state.update {
                            it.copy(sending = false, error = e.message ?: "The saved SOS could not be discarded.")
                        }
                    }
            } finally {
                _state.update { if (it.sending) it.copy(sending = false) else it }
            }
        }
    }

    fun isFresh(fix: GeoFix): Boolean = location.isFresh(fix)

    suspend fun checkLocationSettings() = location.checkLocationSettings()

    fun refresh() {
        if (refreshJob?.isActive == true) {
            // Keep the latest resume/manual refresh request. Repeated polling is
            // coalesced into a single follow-up instead of overlapping network reads.
            refreshRequested = true
            return
        }
        _state.update { it.copy(refreshInProgress = true) }
        refreshJob = viewModelScope.launch {
            try {
                val refreshResult = repositoryCallOrFailure { repo.myIncidents() }
                if (refreshResult.isSuccess) {
                    val list = refreshResult.getOrThrow()
                    // Cache is best-effort; the confirmed live response remains authoritative.
                    repositoryCallOrFailure { repo.cacheMyIncidents(list) }
                    _state.update {
                        it.copy(
                            incidents = list,
                            cachedIncidentStatuses = emptyList(),
                            isShowingCachedIncidentStatuses = false,
                            hasCurrentIncidentStatus = true,
                            refreshInProgress = false,
                            loading = false,
                            syncError = null,
                            lastSyncedAtEpochMs = System.currentTimeMillis(),
                        )
                    }
                } else {
                    val cacheResult = repositoryCallOrFailure { repo.cachedMyIncidents() }
                    val cached = cacheResult.getOrNull()
                    if (cached != null) {
                        _state.update {
                            it.copy(
                                incidents = emptyList(),
                                cachedIncidentStatuses = cached.first,
                                isShowingCachedIncidentStatuses = true,
                                hasCurrentIncidentStatus = false,
                                refreshInProgress = false,
                                loading = false,
                                syncError = "Showing last-confirmed statuses only. Reconnect and refresh before taking action.",
                                lastSyncedAtEpochMs = cached.second,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                incidents = emptyList(),
                                cachedIncidentStatuses = emptyList(),
                                isShowingCachedIncidentStatuses = false,
                                hasCurrentIncidentStatus = false,
                                refreshInProgress = false,
                                loading = false,
                                syncError = "Couldn't refresh current incident status. Reconnect and refresh before taking action.",
                            )
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(
                        incidents = emptyList(),
                        hasCurrentIncidentStatus = false,
                        refreshInProgress = false,
                        loading = false,
                        syncError = failure.message ?: "Couldn't refresh current incident status. Reconnect and refresh before taking action.",
                    )
                }
            } finally {
                refreshJob = null
                if (refreshRequested) {
                    refreshRequested = false
                    refresh()
                }
            }
        }
    }
    /** Called only after the user activates the Android LocationButton. */
    fun captureLocation() {
        if (_state.value.capturingLocation || _state.value.sending) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    capturingLocation = true,
                    locationError = null,
                    error = null,
                )
            }
            val result = try {
                location.currentFix()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                LocationCaptureResult.Unavailable
            }
            when (result) {
                is LocationCaptureResult.Success -> _state.update {
                    it.copy(
                        capturingLocation = false,
                        locationFix = result.fix,
                        locationError = null,
                    )
                }
                LocationCaptureResult.PermissionDenied -> showLocationError(
                    "Location wasn't shared. Retry the location button or choose the incident location on the map. A pin is required to send an SOS."
                )
                LocationCaptureResult.ServicesDisabled -> showLocationError(
                    "Device Location is turned off. Turn it on and retry, or choose the incident location on the map. A pin is required to send an SOS."
                )
                LocationCaptureResult.TimedOut -> showLocationError(
                    "A fresh device location wasn't available within 15 seconds. Move near a window and retry, or choose the incident location on the map."
                )
                LocationCaptureResult.InvalidFix -> showLocationError(
                    "The location provider returned an invalid or stale fix. No pin was attached; retry or choose the incident location on the map."
                )
                LocationCaptureResult.Unavailable -> showLocationError(
                    "Current location is temporarily unavailable. Retry or choose the incident location on the map. A landmark note cannot replace the pin."
                )
            }
        }
    }

    fun onLocationDenied() = showLocationError(
        "Location permission wasn't granted. No device location was read. Grant permission and retry, or choose the incident location on the map."
    )

    fun onLocationButtonError() = showLocationError(
        "The secure location prompt couldn't start. Retry the location button or choose the incident location on the map."
    )

    fun setManualLocation(latitude: Double, longitude: Double) {
        if (!latitude.isFinite() || latitude !in -90.0..90.0 || !longitude.isFinite() || longitude !in -180.0..180.0) {
            showLocationError("The selected map pin is invalid. Move the pin and try again.")
            return
        }
        _state.update {
            it.copy(
                locationFix = GeoFix(
                    latitude = latitude,
                    longitude = longitude,
                    accuracyM = null,
                    capturedAtEpochMillis = System.currentTimeMillis(),
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos(),
                    hasPrecisePermission = false,
                    manuallySelected = true,
                ),
                locationError = null,
                error = null,
            )
        }
    }

    fun clearLocationFix() {
        _state.update { it.copy(locationFix = null, locationError = null) }
    }

    fun expireStaleLocation() {
        val fix = _state.value.locationFix ?: return
        if (!location.isFresh(fix)) {
            _state.update {
                it.copy(
                    locationFix = null,
                    locationError = "The selected location pin is older than two minutes and will not be sent. Capture a fresh device location or choose the map pin again before reviewing.",
                )
            }
        }
    }

    private fun showLocationError(message: String) {
        _state.update { it.copy(capturingLocation = false, locationError = message) }
    }

    fun sendSos(
        type: IncidentType,
        description: String,
        locationNotes: String,
        attachments: List<PendingRequesterMedia> = emptyList(),
    ) {
        if (_state.value.sending) return
        val current = _state.value
        if (!canUseCurrentRequesterActions(current.hasCurrentIncidentStatus, current.refreshInProgress)) {
            _state.update {
                it.copy(
                    error = if (current.refreshInProgress) {
                        "Wait for the current incident status check to finish before creating a new request."
                    } else {
                        "Current incident status is unavailable. Reconnect and refresh before creating a new request."
                    },
                )
            }
            return
        }
        if (current.pendingSosCheckInProgress || current.pendingSosCheckError != null) {
            _state.update {
                it.copy(error = "TACResQ hasn't verified whether an earlier SOS is still pending. Check again before sending another request.")
            }
            return
        }
        if (current.pendingSosAvailable) {
            _state.update {
                it.copy(error = "An earlier SOS is still awaiting confirmation. Retry that saved request before creating another SOS.")
            }
            return
        }
        val existingActive = current.incidents.firstOrNull { it.status.isActive }
        if (existingActive != null) {
            _state.update {
                it.copy(error = "You already have ${requesterRequestLabel(existingActive.id, current.incidents)} active. Cancel it while waiting for dispatch or contact dispatch if a unit may be responding.")
            }
            return
        }
        if (current.locationFix != null && !location.isFresh(current.locationFix)) {
            _state.update {
                it.copy(
                    locationFix = null,
                    locationError = "The location pin expired while you were reviewing. No request was sent; capture a fresh device location or choose the map pin again.",
                )
            }
            return
        }
        val fix = current.locationFix
        if (fix == null) {
            _state.update {
                it.copy(error = requesterLocationRequirementError(hasFreshPin = false)
                    ?: "A fresh incident location pin is required before sending.")
            }
            return
        }
        if (attachments.size > 5) {
            _state.update { it.copy(error = "An SOS can include up to five photos or videos.") }
            return
        }
        // Claim the submission synchronously before launching the coroutine.
        _state.update { it.copy(sending = true, notice = null, error = null, mediaUploadProgress = null) }
        viewModelScope.launch {
            try {
                val report = description.trim().ifBlank { null }
                val landmark = locationNotes.trim().take(500).ifBlank { null }
                repositoryCallOrFailure { repo.createIncident(type, report, fix, landmark) }
                    .onSuccess { created ->
                        clearRequesterDraft()
                        val locationConfirmed = locationResponseMatches(fix, landmark, created)
                        val baseStatus = when {
                            !locationConfirmed -> "SOS request was accepted by the server, but its location response could not be verified."
                            fix?.manuallySelected == true -> "SOS sent. Dispatch confirmed the map pin you selected."
                            fix != null -> "SOS sent. Dispatch confirmed the one-time device location pin you submitted."
                            else -> "SOS sent. Dispatch confirmed the one-time device location pin you submitted."
                        }
                        val failed = mutableListOf<PendingRequesterMedia>()
                        val queueSaved = attachments.isEmpty() || repo.persistPendingRequesterMedia(
                            created.id,
                            attachments.map { media ->
                                SessionStore.PendingRequesterMediaFile(
                                    clientUploadId = media.clientUploadId,
                                    displayName = media.displayName,
                                    mimeType = media.mimeType,
                                    sizeBytes = media.sizeBytes,
                                    filePath = media.filePath,
                                )
                            },
                        ).isSuccess
                        if (!queueSaved) {
                            failed += attachments
                        } else {
                            attachments.forEachIndexed { index, media ->
                                _state.update {
                                    it.copy(mediaUploadProgress = "Uploading attachment ${index + 1} of ${attachments.size}…")
                                }
                                val result = repo.uploadIncidentMedia(
                                    created.id,
                                    media.clientUploadId,
                                    media.mimeType,
                                    media.sizeBytes,
                                    media.requestBody(),
                                )
                                if (result.isFailure) failed += media
                            }
                        }
                        val queueFinalized = when {
                            attachments.isEmpty() -> true
                            failed.isEmpty() -> repo.clearPendingRequesterMedia(created.id).isSuccess
                            queueSaved -> repo.persistPendingRequesterMedia(
                                created.id,
                                failed.map { media ->
                                    SessionStore.PendingRequesterMediaFile(
                                        clientUploadId = media.clientUploadId,
                                        displayName = media.displayName,
                                        mimeType = media.mimeType,
                                        sizeBytes = media.sizeBytes,
                                        filePath = media.filePath,
                                    )
                                },
                            ).isSuccess
                            else -> false
                        }
                        val retained = when {
                            failed.isNotEmpty() -> if (queueFinalized || !queueSaved) failed else attachments
                            !queueFinalized -> attachments
                            else -> emptyList()
                        }
                        if (queueFinalized && failed.isEmpty()) {
                            attachments.forEach { media -> runCatching { File(media.filePath).delete() } }
                        }
                        val mediaError = when {
                            !queueSaved -> "Your SOS was sent, but the private retry queue could not be saved. Evidence remains on this phone; do not resend the SOS."
                            failed.isNotEmpty() -> "Your SOS was sent, but ${failed.size} attachment(s) still need uploading. Retry the remaining evidence; do not send another SOS."
                            !queueFinalized -> "Your SOS was sent and its evidence uploaded, but local retry metadata could not be cleared. Keep the app data intact until it can be reconciled."
                            else -> null
                        }
                        val locationError = if (!locationConfirmed) {
                            "Do not resend this SOS. The server accepted the request, but the device location pin or location note did not match what you approved. Contact dispatch to verify the location."
                        } else null
                        val uploadSummary = if (attachments.isNotEmpty()) {
                            " Uploaded ${attachments.size - failed.size} of ${attachments.size} attachments."
                        } else ""
                        _state.update {
                            it.copy(
                                sending = false,
                                pendingSosAvailable = false,
                                locationFix = null,
                                locationError = null,
                                notice = baseStatus + uploadSummary,
                                error = listOfNotNull(locationError, mediaError).joinToString(" ").takeIf { it.isNotBlank() },
                                incidents = listOf(created) + it.incidents,
                                mediaUploadIncidentId = created.id.takeIf { retained.isNotEmpty() },
                                mediaUploadProgress = null,
                                failedMediaUploads = retained,
                            )
                        }
                        // Load the database-generated public number from the authorized incident list.
                        refresh()
                    }
                    .onFailure { e ->
                        val canDiscard = (e as? ApiException)?.httpCode?.let(::isDefinitiveIncidentRejection) == true
                        _state.update { it.copy(sending = false, pendingSosCanBeDiscarded = canDiscard, error = e.message) }
                        refreshPendingSos()
                    }
            } finally {
                _state.update { if (it.sending) it.copy(sending = false, mediaUploadProgress = null) else it }
            }
        }
    }

    fun retryFailedMediaUploads() {
        val current = _state.value
        val incidentId = current.mediaUploadIncidentId ?: return
        if (current.sending || current.failedMediaUploads.isEmpty()) return
        _state.update { it.copy(sending = true, error = null, mediaUploadProgress = null) }
        viewModelScope.launch {
            try {
                val failed = mutableListOf<PendingRequesterMedia>()
                val pending = _state.value.failedMediaUploads
                val queueSaved = repo.persistPendingRequesterMedia(
                    incidentId,
                    pending.map { media ->
                        SessionStore.PendingRequesterMediaFile(
                            clientUploadId = media.clientUploadId,
                            displayName = media.displayName,
                            mimeType = media.mimeType,
                            sizeBytes = media.sizeBytes,
                            filePath = media.filePath,
                        )
                    },
                ).isSuccess
                if (!queueSaved) failed += pending
                if (queueSaved) pending.forEachIndexed { index, media ->
                    _state.update {
                        it.copy(mediaUploadProgress = "Retrying attachment ${index + 1} of ${pending.size}…")
                    }
                    val result = repo.uploadIncidentMedia(
                        incidentId,
                        media.clientUploadId,
                        media.mimeType,
                        media.sizeBytes,
                        media.requestBody(),
                    )
                    if (result.isFailure) failed += media
                }
                val queueFinalized = when {
                    !queueSaved -> false
                    failed.isEmpty() -> repo.clearPendingRequesterMedia(incidentId).isSuccess
                    else -> repo.persistPendingRequesterMedia(
                        incidentId,
                        failed.map { media ->
                            SessionStore.PendingRequesterMediaFile(
                                clientUploadId = media.clientUploadId,
                                displayName = media.displayName,
                                mimeType = media.mimeType,
                                sizeBytes = media.sizeBytes,
                                filePath = media.filePath,
                            )
                        },
                    ).isSuccess
                }
                val retained = when {
                    !queueSaved || (failed.isEmpty() && !queueFinalized) -> pending
                    failed.isNotEmpty() && !queueFinalized -> pending
                    else -> failed
                }
                if (queueFinalized && failed.isEmpty()) {
                    pending.forEach { media -> runCatching { File(media.filePath).delete() } }
                }
                _state.update {
                    it.copy(
                        sending = false,
                        mediaUploadIncidentId = incidentId.takeIf { retained.isNotEmpty() },
                        failedMediaUploads = retained,
                        mediaUploadProgress = null,
                        error = when {
                            !queueSaved -> "The private retry queue could not be updated. Keep the app data intact and retry again."
                            retained.isNotEmpty() -> "${retained.size} attachment(s) still need retrying. The SOS itself remains sent."
                            !queueFinalized -> "Uploads succeeded, but the local retry record could not be cleared."
                            else -> null
                        },
                        notice = if (retained.isEmpty()) "All remaining SOS attachments were uploaded." else it.notice,
                    )
                }
            } finally {
                _state.update { if (it.sending) it.copy(sending = false, mediaUploadProgress = null) else it }
            }
        }
    }

    private fun locationResponseMatches(fix: GeoFix?, notes: String?, incident: Incident): Boolean {
        if (incident.locationNotes?.trim().orEmpty() != notes?.trim().orEmpty()) return false
        val expectedSource = when {
            fix == null -> "none"
            fix.manuallySelected -> "manual"
            else -> "gps"
        }
        if (incident.locationSource != expectedSource) return false
        if (fix == null) {
            return incident.latitude == null && incident.longitude == null &&
                incident.accuracyM == null && incident.locationRecordedAt.isNullOrBlank()
        }
        val latitude = incident.latitude ?: return false
        val longitude = incident.longitude ?: return false
        if (abs(latitude - fix.latitude) > 0.000001 || abs(longitude - fix.longitude) > 0.000001) return false
        val accuracyMatches = when {
            fix.accuracyM == null -> incident.accuracyM == null
            incident.accuracyM == null -> false
            else -> abs(incident.accuracyM.toDouble() - fix.accuracyM.toDouble()) <= 1.0
        }
        if (!accuracyMatches) return false
        val returnedAt = incident.locationRecordedAt?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: return false
        return abs(returnedAt - fix.capturedAtEpochMillis) <= 2_000L
    }

    private var editMediaLoadJob: Job? = null

    suspend fun downloadIncidentMedia(path: String): Result<ByteArray> =
        repo.downloadIncidentMedia(path)

    fun loadIncidentMediaForEdit(incidentId: Long) {
        if (incidentId <= 0) return
        editMediaLoadJob?.cancel()
        _state.update {
            it.copy(
                editMediaIncidentId = incidentId,
                editMediaAttachments = emptyList(),
                editMediaLoading = true,
                editMediaError = null,
            )
        }
        editMediaLoadJob = viewModelScope.launch {
            repo.incidentMedia(incidentId)
                .onSuccess { attachments ->
                    _state.update { current ->
                        if (current.editMediaIncidentId != incidentId) current
                        else current.copy(editMediaAttachments = attachments, editMediaLoading = false)
                    }
                }
                .onFailure { failure ->
                    _state.update { current ->
                        if (current.editMediaIncidentId != incidentId) current
                        else current.copy(
                            editMediaLoading = false,
                            editMediaError = failure.message ?: "Request attachments could not be loaded.",
                        )
                    }
                }
        }
    }

    suspend fun uploadIncidentMediaEdit(
        incidentId: Long,
        clientUploadId: String,
        mimeType: String,
        sizeBytes: Long,
        body: RequestBody,
        replacesAttachmentId: String? = null,
    ): Result<com.tacresq.app.data.remote.IncidentMediaAttachment> {
        if (!canUseCurrentRequesterActions(_state.value.hasCurrentIncidentStatus, _state.value.refreshInProgress)) {
            val message = "Refresh the current request status before editing attachments."
            _state.update { it.copy(editMediaError = message) }
            return Result.failure(IllegalStateException(message))
        }
        if (_state.value.editMediaBusy || _state.value.editMediaIncidentId != incidentId) {
            val message = "Wait for the current attachment edit to finish."
            _state.update { it.copy(editMediaError = message) }
            return Result.failure(IllegalStateException(message))
        }
        _state.update { it.copy(editMediaBusy = true, editMediaError = null) }
        try {
            val result = try {
                repo.uploadIncidentMediaEdit(
                    incidentId, clientUploadId, mimeType, sizeBytes, body, replacesAttachmentId,
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                Result.failure(failure)
            }
            result.onSuccess { attachment ->
                _state.update { current ->
                    if (current.editMediaIncidentId != incidentId) current
                    else current.copy(
                        editMediaAttachments = (current.editMediaAttachments.filterNot {
                            it.attachmentId == replacesAttachmentId || it.attachmentId == attachment.attachmentId
                        } + attachment).sortedBy { it.uploadedAt },
                    )
                }
            }.onFailure { failure ->
                _state.update { it.copy(editMediaError = failure.message ?: "The attachment could not be uploaded.") }
            }
            return result
        } finally {
            _state.update { it.copy(editMediaBusy = false) }
        }
    }

    fun removeIncidentMediaForEdit(incidentId: Long, attachmentId: String) {
        if (!canUseCurrentRequesterActions(_state.value.hasCurrentIncidentStatus, _state.value.refreshInProgress)) {
            _state.update { it.copy(editMediaError = "Refresh the current request status before editing attachments.") }
            return
        }
        if (_state.value.editMediaBusy || _state.value.editMediaIncidentId != incidentId) return
        _state.update { it.copy(editMediaBusy = true, editMediaError = null) }
        viewModelScope.launch {
            try {
                val result = try {
                    repo.removeIncidentMediaAttachment(attachmentId)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    Result.failure(failure)
                }
                result
                    .onSuccess { removed ->
                        _state.update { current ->
                            if (current.editMediaIncidentId != incidentId) current
                            else current.copy(
                                editMediaAttachments = if (removed) current.editMediaAttachments.filterNot {
                                    it.attachmentId == attachmentId
                                } else current.editMediaAttachments,
                                editMediaError = if (removed) null else "The server did not confirm attachment removal.",
                            )
                        }
                    }
                    .onFailure { failure ->
                        _state.update { it.copy(editMediaError = failure.message ?: "The attachment could not be removed.") }
                    }
            } finally {
                _state.update { it.copy(editMediaBusy = false) }
            }
        }
    }

    fun updateMyIncident(
        incident: Incident,
        type: IncidentType,
        description: String,
        locationNotes: String,
        latitude: Double?,
        longitude: Double?,
        accuracyM: Float?,
        locationRecordedAt: String?,
        locationSource: String,
        confirmReview: Boolean,
    ) {
        val current = _state.value
        if (current.sending) return
        val latest = current.incidents.firstOrNull { it.id == incident.id }
        if (!canUseCurrentRequesterActions(current.hasCurrentIncidentStatus, current.refreshInProgress) ||
            latest?.status != IncidentStatus.PENDING
        ) {
            val message = when {
                current.refreshInProgress -> "Wait for the current incident status check to finish before editing this request."
                !current.hasCurrentIncidentStatus -> "Reconnect and refresh incident status before editing this request."
                else -> "This request is no longer confirmed as pending. Refresh its status before editing."
            }
            _state.update { it.copy(error = message) }
            if (!current.refreshInProgress) refresh()
            return
        }
        _state.update { it.copy(sending = true, error = null, notice = null) }
        viewModelScope.launch {
            repo.updateMyIncident(
                incident, type, description, locationNotes, latitude, longitude,
                accuracyM, locationRecordedAt, locationSource, confirmReview,
            ).onSuccess { updated ->
                val matches = requesterEditResponseMatches(
                    updated = updated,
                    type = type,
                    description = description,
                    locationNotes = locationNotes,
                    latitude = latitude,
                    longitude = longitude,
                    locationSource = locationSource,
                )
                _state.update { current ->
                    current.copy(
                        sending = false,
                        incidents = current.incidents.map { if (it.id == updated.id) updated.withPublicReferenceFrom(it) else it },
                        notice = if (matches) requesterRequestLabel(updated.id, current.incidents) + " updated. Dispatch can see the corrected details." else null,
                        error = if (matches) null else "The server accepted the edit, but the returned details did not match what you reviewed. Contact dispatch to verify the request before making more changes.",
                    )
                }
                refresh()
            }.onFailure { e ->
                _state.update { it.copy(sending = false, error = e.message ?: "The request could not be edited. Check its current status.") }
                refresh()
            }
        }
    }

    fun cancelPendingIncident(id: Long) {
        val current = _state.value
        if (current.sending) return
        val latest = current.incidents.firstOrNull { it.id == id }
        if (!canUseCurrentRequesterActions(current.hasCurrentIncidentStatus, current.refreshInProgress) ||
            latest?.status != IncidentStatus.PENDING
        ) {
            val message = when {
                current.refreshInProgress -> "Wait for the current incident status check to finish before cancelling this request."
                !current.hasCurrentIncidentStatus -> "Reconnect and refresh incident status before cancelling this request."
                else -> "This request is no longer confirmed as pending. Refresh its status before cancelling."
            }
            _state.update { it.copy(error = message) }
            if (!current.refreshInProgress) refresh()
            return
        }
        _state.update { it.copy(sending = true, error = null, notice = null) }
        viewModelScope.launch {
            repo.cancelMyIncident(id)
                .onSuccess { cancelled ->
                    _state.update { current ->
                        current.copy(
                            sending = false,
                            incidents = current.incidents.map { if (it.id == cancelled.id) cancelled.withPublicReferenceFrom(it) else it },
                            notice = requesterRequestLabel(cancelled.id, current.incidents) + " was cancelled before dispatch assignment.",
                        )
                    }
                    refresh()
                }
                .onFailure { e ->
                    _state.update { it.copy(sending = false, error = e.message ?: "The request could not be cancelled. Check its current status.") }
                    refresh()
                }
        }
    }

    fun dismissMessages() {
        _state.update { it.copy(notice = null, error = null, locationError = null) }
    }
}

@Composable
fun RequesterScreen(
    vm: RequesterViewModel,
    user: User,
    onLogout: () -> Unit,
    onOpenChat: (Long) -> Unit,
    onOpenNotifications: () -> Unit = {},
    requestedEditIncidentId: Long? = null,
    onRequesterEditOpened: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm, user.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Reconcile the durable uncertain-SOS envelope and the live status
                // whenever the requester returns to the foreground. This never
                // submits or retries an SOS automatically.
                vm.refreshPendingSos()
                vm.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(user.id) {
        vm.restorePendingRequesterMedia()
        vm.refreshPendingSos()
        vm.restoreRequesterDraft()
    }
    val context = LocalContext.current
    LaunchedEffect(state.syncError) {
        state.syncError?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val scope = rememberCoroutineScope()
    var selectedMediaUriStrings by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var capturedEvidencePaths by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }
    val selectedMediaUris = selectedMediaUriStrings.map(Uri::parse)
    var mediaSubmissionBaseline by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    LaunchedEffect(
        state.incidents,
        state.sending,
        state.error,
        state.failedMediaUploads,
        state.mediaUploadIncidentId,
    ) {
        val baseline = mediaSubmissionBaseline?.toSet() ?: return@LaunchedEffect
        val acceptedIncident = state.incidents.firstOrNull { it.id !in baseline }
        when {
            acceptedIncident != null && !state.sending &&
                state.failedMediaUploads.isEmpty() && state.mediaUploadIncidentId == null -> {
                // Keep the original private file until every upload has succeeded.
                // Failed uploads retain their source URI so the retry action can read it.
                capturedEvidencePaths.values.forEach { path -> runCatching { File(path).delete() } }
                capturedEvidencePaths = emptyMap()
                selectedMediaUriStrings = emptyList()
                mediaSubmissionBaseline = null
            }
            !state.sending && state.error != null && state.mediaUploadIncidentId == null -> {
                // The SOS itself was not accepted; preserve staged evidence for a safe retry.
                mediaSubmissionBaseline = null
            }
        }
    }
    var preparingMedia by remember { mutableStateOf(false) }
    var mediaSelectionError by remember { mutableStateOf<String?>(null) }
    var showEvidenceSourceDialog by rememberSaveable { mutableStateOf(false) }
    var pendingCaptureUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCaptureFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    fun addCapturedEvidence(uriString: String?) {
        val captureFile = pendingCaptureFilePath?.let(::File)
        if (
            uriString == null ||
            captureFile == null ||
            !captureFile.isFile ||
            captureFile.length() <= 0L
        ) {
            captureFile?.let { file -> runCatching { file.delete() } }
            pendingCaptureUriString = null
            pendingCaptureFilePath = null
            mediaSelectionError = "The camera did not save a readable file. Please capture it again."
            return
        }
        val current = selectedMediaUriStrings
        if (current.size >= 5) {
            mediaSelectionError = "You can attach up to five files."
            pendingCaptureFilePath?.let { path -> runCatching { File(path).delete() } }
        } else {
            selectedMediaUriStrings = mergeRequesterEvidenceUris(current, listOf(uriString))
            pendingCaptureFilePath?.let { path ->
                capturedEvidencePaths = capturedEvidencePaths + (uriString to path)
            }
            mediaSelectionError = null
        }
        pendingCaptureUriString = null
        pendingCaptureFilePath = null
    }
    val photoCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { captured ->
        if (captured) addCapturedEvidence(pendingCaptureUriString)
        else {
            pendingCaptureFilePath?.let { File(it).delete() }
            pendingCaptureUriString = null
            pendingCaptureFilePath = null
            mediaSelectionError = "Photo capture was cancelled or did not complete."
        }
    }
    val videoCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CaptureVideo(),
    ) { captured ->
        if (captured) addCapturedEvidence(pendingCaptureUriString)
        else {
            pendingCaptureFilePath?.let { File(it).delete() }
            pendingCaptureUriString = null
            pendingCaptureFilePath = null
            mediaSelectionError = "Video recording was cancelled or did not complete."
        }
    }
    fun launchEvidenceCapture(video: Boolean) {
        if (selectedMediaUriStrings.size >= 5) {
            mediaSelectionError = "You can attach up to five files. Remove one before adding another."
            return
        }
        try {
            val extension = if (video) "mp4" else "jpg"
            val captureDirectory = File(context.filesDir, "requester-evidence").apply {
                check(isDirectory || mkdirs()) { "A private capture directory could not be created." }
            }
            val file = File.createTempFile("tacresq-evidence-", ".$extension", captureDirectory)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            pendingCaptureUriString = uri.toString()
            pendingCaptureFilePath = file.absolutePath
            if (video) videoCaptureLauncher.launch(uri) else photoCaptureLauncher.launch(uri)
            showEvidenceSourceDialog = false
            mediaSelectionError = null
        } catch (failure: Exception) {
            pendingCaptureFilePath?.let { File(it).delete() }
            pendingCaptureUriString = null
            pendingCaptureFilePath = null
            mediaSelectionError = failure.message ?: "The camera could not be opened on this device."
        }
    }
    var retryCaptureAfterSettings by rememberSaveable { mutableStateOf(false) }
    val locationSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            retryCaptureAfterSettings = true
        } else {
            vm.onLocationButtonError()
        }
    }
    LaunchedEffect(retryCaptureAfterSettings) {
        if (retryCaptureAfterSettings) {
            retryCaptureAfterSettings = false
            vm.captureLocation()
        }
    }
    fun requestLocationAfterPermission() {
        scope.launch {
            when (val settings = vm.checkLocationSettings()) {
                LocationSettingsCheck.Ready -> vm.captureLocation()
                is LocationSettingsCheck.NeedsResolution -> runCatching {
                    locationSettingsLauncher.launch(
                        IntentSenderRequest.Builder(settings.exception.resolution).build(),
                    )
                }.onFailure { vm.onLocationButtonError() }
                LocationSettingsCheck.Unavailable -> runCatching {
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }.onFailure { vm.onLocationButtonError() }
            }
        }
    }
    PollWhileStarted { vm.refresh() }

    var selectedType by rememberSaveable { mutableStateOf<IncidentType?>(null) }
    var emergencyTypeError by rememberSaveable { mutableStateOf(false) }
    var descriptionError by rememberSaveable { mutableStateOf(false) }
    var description by rememberSaveable { mutableStateOf("") }
    var locationNotes by rememberSaveable { mutableStateOf("") }
    var locationRequirementError by rememberSaveable { mutableStateOf<String?>(null) }
    var showDiscardConfirmation by remember { mutableStateOf(false) }
    var showPendingSosDiscardConfirmation by remember { mutableStateOf(false) }
    var incidentToCancel by rememberSaveable { mutableStateOf<Long?>(null) }
    var incidentToEdit by remember { mutableStateOf<Incident?>(null) }
    var previewingEditMedia by remember { mutableStateOf<com.tacresq.app.data.remote.IncidentMediaAttachment?>(null) }
    var previewEditMediaBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var previewEditMediaVideoPath by remember { mutableStateOf<String?>(null) }
    var previewEditMediaError by remember { mutableStateOf<String?>(null) }
    var editReplacementAttachmentId by remember { mutableStateOf<String?>(null) }
    var editMediaSelectionError by remember { mutableStateOf<String?>(null) }
    var showEditEvidenceSourceDialog by rememberSaveable { mutableStateOf(false) }
    var pendingEditCaptureUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingEditCaptureFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingEditCaptureIncidentId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingEditCaptureReplacementId by rememberSaveable { mutableStateOf<String?>(null) }
    var failedEditCaptureIncidentId by rememberSaveable { mutableStateOf<Long?>(null) }
    var failedEditCaptureUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var failedEditCaptureFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var failedEditCaptureReplacementId by rememberSaveable { mutableStateOf<String?>(null) }
    var failedEditCaptureClientUploadId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDiscardFailedEditCaptureConfirmation by rememberSaveable { mutableStateOf(false) }
    fun uploadEditMediaUris(
        picked: List<Uri>,
        replacementId: String?,
        captureFilePath: String? = null,
        targetIncidentId: Long? = incidentToEdit?.id,
    ) {
        val editing = incidentToEdit?.takeIf { it.id == targetIncidentId }
        if (editing == null) {
            // Keep a captured file if the edit screen was closed before upload began.
            if (captureFilePath != null) {
                failedEditCaptureUriString = picked.singleOrNull()?.toString()
                failedEditCaptureFilePath = captureFilePath
                failedEditCaptureReplacementId = replacementId
                failedEditCaptureIncidentId = targetIncidentId
            }
            return
        }
        val availableSlots = if (replacementId != null) 1
            else (5 - state.editMediaAttachments.size).coerceAtLeast(0)
        editMediaSelectionError = when {
            picked.isEmpty() -> null
            availableSlots == 0 -> "This request already has five attachments. Remove one before adding another."
            picked.size > availableSlots -> "Only $availableSlots additional attachment(s) fit within the five-file limit."
            else -> null
        }
        val selected = picked.take(availableSlots)
        if (selected.isEmpty()) {
            if (captureFilePath != null) {
                val reusableUploadId = if (failedEditCaptureFilePath == captureFilePath) failedEditCaptureClientUploadId else null
                failedEditCaptureUriString = picked.singleOrNull()?.toString()
                failedEditCaptureFilePath = captureFilePath
                failedEditCaptureReplacementId = replacementId
                failedEditCaptureIncidentId = targetIncidentId
                failedEditCaptureClientUploadId = reusableUploadId ?: java.util.UUID.randomUUID().toString()
                editMediaSelectionError = "The attachment limit changed while the camera was open. Remove an attachment, then retry this saved capture."
            }
            return
        }
        selected.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        val captureClientUploadId = if (captureFilePath != null && failedEditCaptureFilePath == captureFilePath) {
            failedEditCaptureClientUploadId
        } else null
        val stableCaptureClientUploadId = captureClientUploadId ?: java.util.UUID.randomUUID().toString()
        scope.launch {
            var allUploaded = true
            try {
                for (uri in selected) {
                    val mimeType = context.contentResolver.getType(uri)?.lowercase(Locale.US)
                    val sizeBytes = runCatching {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                    }.getOrNull() ?: -1L
                    val maxBytes = when (mimeType) {
                        "image/jpeg", "image/png", "image/webp" -> 10L * 1024L * 1024L
                        "video/mp4", "video/webm" -> 50L * 1024L * 1024L
                        else -> 0L
                    }
                    if (mimeType == null || maxBytes == 0L || sizeBytes !in 1..maxBytes) {
                        allUploaded = false
                        editMediaSelectionError = when {
                            mimeType == null -> "The captured file type could not be verified. Discard this capture and record it again."
                            maxBytes == 0L -> "Only JPEG, PNG, WebP, MP4, and WebM attachments are supported."
                            sizeBytes <= 0L -> "The camera did not save a readable file. Discard this capture and record it again."
                            mimeType.startsWith("image/") -> "Photos must be 10 MiB or smaller."
                            else -> "Videos must be 50 MiB or smaller."
                        }
                        break
                    }
                    val body = UriContentRequestBody(context.contentResolver, uri, mimeType, sizeBytes)
                    val result = vm.uploadIncidentMediaEdit(
                        editing.id,
                        if (captureFilePath != null) stableCaptureClientUploadId else java.util.UUID.randomUUID().toString(),
                        mimeType,
                        sizeBytes,
                        body,
                        replacementId,
                    )
                    if (result.isFailure) {
                        allUploaded = false
                        editMediaSelectionError = result.exceptionOrNull()?.message
                            ?: "The attachment upload failed. Retry without recapturing."
                        break
                    }
                }
            } catch (cancelled: CancellationException) {
                allUploaded = false
                throw cancelled
            } catch (failure: Exception) {
                allUploaded = false
                editMediaSelectionError = failure.message ?: "The attachment could not be uploaded. Retry without recapturing."
            } finally {
                if (captureFilePath != null) {
                    if (allUploaded) {
                        runCatching { File(captureFilePath).delete() }
                        failedEditCaptureUriString = null
                        failedEditCaptureFilePath = null
                        failedEditCaptureReplacementId = null
                        failedEditCaptureClientUploadId = null
                        failedEditCaptureIncidentId = null
                        editReplacementAttachmentId = null
                    } else {
                        // Keep the private source and expose an explicit retry action.
                        failedEditCaptureUriString = selected.singleOrNull()?.toString()
                        failedEditCaptureFilePath = captureFilePath
                        failedEditCaptureReplacementId = replacementId
                        failedEditCaptureClientUploadId = stableCaptureClientUploadId
                        failedEditCaptureIncidentId = targetIncidentId
                        editMediaSelectionError = editMediaSelectionError
                            ?: "Upload failed. Your captured file is saved privately; retry it without recording again."
                    }
                } else if (allUploaded) {
                    editReplacementAttachmentId = null
                }
            }
        }
    }
    val editPhotoCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { captured ->
        val uri = pendingEditCaptureUriString?.let(Uri::parse)
        if (captured && uri != null && pendingEditCaptureIncidentId != null) {
            uploadEditMediaUris(
                listOf(uri),
                pendingEditCaptureReplacementId,
                pendingEditCaptureFilePath,
                pendingEditCaptureIncidentId,
            )
        } else {
            pendingEditCaptureFilePath?.let { File(it).delete() }
            editMediaSelectionError = "Photo capture was cancelled or did not complete."
            editReplacementAttachmentId = null
        }
        pendingEditCaptureUriString = null
        pendingEditCaptureFilePath = null
        pendingEditCaptureIncidentId = null
        pendingEditCaptureReplacementId = null
    }
    val editVideoCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CaptureVideo(),
    ) { captured ->
        val uri = pendingEditCaptureUriString?.let(Uri::parse)
        if (captured && uri != null && pendingEditCaptureIncidentId != null) {
            uploadEditMediaUris(
                listOf(uri),
                pendingEditCaptureReplacementId,
                pendingEditCaptureFilePath,
                pendingEditCaptureIncidentId,
            )
        } else {
            pendingEditCaptureFilePath?.let { File(it).delete() }
            editMediaSelectionError = "Video recording was cancelled or did not complete."
            editReplacementAttachmentId = null
        }
        pendingEditCaptureUriString = null
        pendingEditCaptureFilePath = null
        pendingEditCaptureIncidentId = null
        pendingEditCaptureReplacementId = null
    }
    fun launchEditEvidenceCapture(video: Boolean) {
        val availableSlots = if (editReplacementAttachmentId != null) 1
            else (5 - state.editMediaAttachments.size).coerceAtLeast(0)
        if (availableSlots == 0) {
            editMediaSelectionError = "This request already has five attachments. Remove one before adding another."
            return
        }
        try {
            val extension = if (video) "mp4" else "jpg"
            val captureDirectory = File(context.filesDir, "requester-evidence").apply {
                check(isDirectory || mkdirs()) { "A private capture directory could not be created." }
            }
            val file = File.createTempFile("tacresq-edit-evidence-", ".$extension", captureDirectory)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            pendingEditCaptureUriString = uri.toString()
            pendingEditCaptureFilePath = file.absolutePath
            pendingEditCaptureIncidentId = incidentToEdit?.id
            pendingEditCaptureReplacementId = editReplacementAttachmentId
            if (video) editVideoCaptureLauncher.launch(uri) else editPhotoCaptureLauncher.launch(uri)
            showEditEvidenceSourceDialog = false
            editMediaSelectionError = null
        } catch (failure: Exception) {
            pendingEditCaptureFilePath?.let { File(it).delete() }
            pendingEditCaptureUriString = null
            pendingEditCaptureFilePath = null
            pendingEditCaptureIncidentId = null
            pendingEditCaptureReplacementId = null
            editMediaSelectionError = failure.message ?: "The camera could not be opened on this device."
        }
    }
    var editType by rememberSaveable { mutableStateOf(IncidentType.MEDICAL) }
    var editDescription by rememberSaveable { mutableStateOf("") }
    var editLocationNotes by rememberSaveable { mutableStateOf("") }
    var editLatitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var editLongitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var editAccuracyM by rememberSaveable { mutableStateOf<Float?>(null) }
    var editLocationRecordedAt by rememberSaveable { mutableStateOf<String?>(null) }
    var editLocationSource by rememberSaveable { mutableStateOf("none") }
    var showEditMapPicker by rememberSaveable { mutableStateOf(false) }
    var confirmingEdit by remember { mutableStateOf(false) }
    var editNowMillis by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var showManualPinPicker by rememberSaveable { mutableStateOf(false) }
    var showRequestForm by rememberSaveable { mutableStateOf(false) }
    var restoredDraftApplied by rememberSaveable { mutableStateOf(false) }
    var requestStep by rememberSaveable { mutableStateOf(1) }
    BackHandler(
        enabled = showRequestForm &&
            !showDiscardConfirmation &&
            !showPendingSosDiscardConfirmation &&
            !showEvidenceSourceDialog &&
            !showManualPinPicker &&
            !showEditMapPicker &&
            incidentToEdit == null &&
            previewingEditMedia == null,
    ) {
        if (!state.sending) {
            if (requestStep > 1) {
                requestStep -= 1
            } else {
                val hasDraft = selectedType != null ||
                    description.isNotBlank() ||
                    locationNotes.isNotBlank() ||
                    state.locationFix != null ||
                    selectedMediaUriStrings.isNotEmpty()
                if (hasDraft) showDiscardConfirmation = true
                else showRequestForm = false
            }
        }
    }
    val freshFix = state.locationFix?.takeIf(vm::isFresh)
    val activeIncidents = if (!state.hasCurrentIncidentStatus) emptyList()
        else state.incidents.filter { it.status.isActive }
    val activeIncident = activeIncidents.firstOrNull()
    val requesterActionsEnabled = canUseCurrentRequesterActions(
        state.hasCurrentIncidentStatus,
        state.refreshInProgress,
    )
    var activeEditNowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeIncident?.id, activeIncident?.requesterLastEditedAt) {
        while (activeIncident != null && activeIncident.requesterEditCount > 0) {
            activeEditNowMillis = System.currentTimeMillis()
            delay(1000)
        }
    }
    val activeEditLastAtMillis = activeIncident?.requesterLastEditedAt?.let {
        runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
    }
    val activeEditCooldownSeconds = if (
        (activeIncident?.requesterEditCount ?: 0) <= 0 || activeEditLastAtMillis == null
    ) 0L else (((activeEditLastAtMillis + 60_000L - activeEditNowMillis).coerceAtLeast(0L) + 999L) / 1000L)
    val historyIncidents = requesterHistoryIncidents(state.incidents, activeIncident?.id)
    LaunchedEffect(requestedEditIncidentId, state.incidents, requesterActionsEnabled) {
        val requestedId = requestedEditIncidentId ?: return@LaunchedEffect
        if (!requesterActionsEnabled) return@LaunchedEffect
        val editing = state.incidents.firstOrNull { it.id == requestedId }
        if (editing == null || editing.status != IncidentStatus.PENDING) {
            onRequesterEditOpened()
            return@LaunchedEffect
        }
        incidentToEdit = editing
        editType = editing.type
        editDescription = editing.description.orEmpty()
        editLocationNotes = editing.locationNotes.orEmpty()
        editLatitude = editing.latitude
        editLongitude = editing.longitude
        editAccuracyM = editing.accuracyM
        editLocationRecordedAt = editing.locationRecordedAt
        editLocationSource = editing.locationSource ?: if (editing.latitude == null) "none" else "gps"
        vm.loadIncidentMediaForEdit(editing.id)
        onRequesterEditOpened()
    }
    LaunchedEffect(state.draftRestoreComplete, state.restoredDraft) {
        val draft = state.restoredDraft ?: return@LaunchedEffect
        if (restoredDraftApplied) return@LaunchedEffect
        selectedType = draft.type?.let { stored ->
            IncidentType.entries.firstOrNull { it.name == stored }
        }
        description = draft.description
        locationNotes = draft.locationNotes
        showRequestForm = true
        restoredDraftApplied = true
    }
    val canPersistRequesterDraft = showRequestForm && state.draftRestoreComplete &&
        (state.restoredDraft == null || restoredDraftApplied)
    LaunchedEffect(canPersistRequesterDraft, selectedType) {
        if (canPersistRequesterDraft) {
            vm.saveRequesterDraftField(
                SessionStore.RequesterDraftField.INCIDENT_TYPE,
                selectedType?.name.orEmpty(),
            )
        }
    }
    LaunchedEffect(canPersistRequesterDraft, description) {
        if (canPersistRequesterDraft) {
            vm.saveRequesterDraftField(SessionStore.RequesterDraftField.DESCRIPTION, description)
        }
    }
    LaunchedEffect(canPersistRequesterDraft, locationNotes) {
        if (canPersistRequesterDraft) {
            vm.saveRequesterDraftField(SessionStore.RequesterDraftField.LOCATION_NOTES, locationNotes)
        }
    }
    LaunchedEffect(incidentToEdit?.id) {
        editMediaSelectionError = null
        editReplacementAttachmentId = null
        incidentToEdit?.id?.let(vm::loadIncidentMediaForEdit)
    }
    LaunchedEffect(previewingEditMedia?.attachmentId) {
        val attachment = previewingEditMedia ?: return@LaunchedEffect
        previewEditMediaBitmap = null
        previewEditMediaVideoPath = null
        previewEditMediaError = null
        vm.downloadIncidentMedia(attachment.storagePath)
            .onSuccess { bytes ->
                if (attachment.mediaKind == "image") {
                    previewEditMediaBitmap = withContext(Dispatchers.IO) {
                        decodeIncidentMediaBitmap(bytes)
                    }
                    if (previewEditMediaBitmap == null) {
                        previewEditMediaError = "This photo could not be decoded on this device."
                    }
                } else {
                    val file = withContext(Dispatchers.IO) {
                        val extension = attachment.storagePath.substringAfterLast('.', "mp4")
                        java.io.File.createTempFile("tacresq-edit-preview-", ".$extension", context.cacheDir)
                            .apply { writeBytes(bytes) }
                    }
                    previewEditMediaVideoPath = file.absolutePath
                }
            }
            .onFailure { failure ->
                previewEditMediaError = failure.message ?: "The attachment could not be downloaded."
            }
    }
    LaunchedEffect(incidentToEdit?.id, incidentToEdit?.requesterLastEditedAt) {
        while (incidentToEdit != null) {
            editNowMillis = System.currentTimeMillis()
            delay(1000)
        }
    }
    val editLastAtMillis = incidentToEdit?.requesterLastEditedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    val editCooldownSeconds = if ((incidentToEdit?.requesterEditCount ?: 0) <= 0 || editLastAtMillis == null) 0L
        else (((editLastAtMillis + 60_000L - editNowMillis).coerceAtLeast(0L) + 999L) / 1000L)
    val urgentLocationCorrection = incidentToEdit?.let { editing ->
        (editLatitude != editing.latitude || editLongitude != editing.longitude) &&
            editType == editing.type &&
            editDescription.trim() == editing.description.orEmpty().trim() &&
            editLocationNotes.trim() == editing.locationNotes.orEmpty().trim()
    } ?: false

    LaunchedEffect(state.notice) {
        val message = state.notice
        if (message?.startsWith("SOS sent") == true ||
            message?.startsWith("SOS request was accepted") == true ||
            message?.startsWith("The previously saved SOS was confirmed") == true
        ) {
            selectedType = null
            emergencyTypeError = false
            descriptionError = false
            description = ""
            locationNotes = ""
            requestStep = 1
            showRequestForm = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!showRequestForm) {
            item {
                ScreenHeader(
                    title = "Home",
                    subtitle = "Request help and track your current response.",
                    onOpenNotifications = onOpenNotifications,
                )
            }
        }

        if (state.isShowingCachedIncidentStatuses && state.cachedIncidentStatuses.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Last-confirmed request statuses", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Read-only snapshots from your last successful sync. Refresh before editing, cancelling, or creating a request.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.cachedIncidentStatuses, key = { it.incidentId }) { cached ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = tacResQCardStroke(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(cached.type.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Last confirmed · read only", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(cached.status.requesterLabel, cached.status)
                    }
                }
            }
        }

        if (state.pendingSosCheckInProgress) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Checking saved SOS status", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        state.pendingSosCheckError?.let { message ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Couldn't verify saved SOS status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = vm::refreshPendingSos,
                            enabled = !state.pendingSosCheckInProgress,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("Check again") }
                    }
                }
            }
        }

        if (state.pendingSosAvailable) item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("An earlier SOS needs confirmation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("TACResQ saved the original request. Retry it exactly as submitted; do not create a replacement SOS while its outcome is unknown.")
                    Button(
                        onClick = vm::retryPendingSos,
                        enabled = !state.sending && !state.refreshInProgress,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        if (state.sending) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Retrying saved SOS…")
                        } else {
                            Text("Retry saved SOS")
                        }
                    }
                    if (state.pendingSosCanBeDiscarded) {
                        TextButton(
                            onClick = { showPendingSosDiscardConfirmation = true },
                            enabled = !state.sending && !state.refreshInProgress,
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("Discard rejected SOS")
                        }
                    }
                }
            }
        }

        if (activeIncident != null) item {
            Card(
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.large,
                border = tacResQCardStroke(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(42.dp),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(requesterIncidentIcon(activeIncident.type), contentDescription = null, modifier = Modifier.size(22.dp))
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                activeIncident.type.label,
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                "Active request",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            activeIncident.status.requesterLabel,
                            activeIncident.status,
                        )
                    }
                    val activeRequestSequence = requesterSequenceNumber(activeIncident.id, state.incidents)
                    if (activeRequestSequence > 0) {
                        Text(
                            "Your request #$activeRequestSequence",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            requesterRequestLabel(activeIncident.id, state.incidents),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        val submitted = formatTime(activeIncident.createdAt)
                        if (submitted.isNotBlank()) {
                            Text(
                                "Submitted $submitted",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    val activeIncidentHasValidPin = hasValidIncidentLocationPin(activeIncident)
                    Row(
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = if (activeIncidentHasValidPin) {
                                "Emergency location pin recorded"
                            } else {
                                "Emergency location pin needs review"
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.LocationOn,
                            contentDescription = null,
                            tint = if (activeIncidentHasValidPin) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            if (activeIncidentHasValidPin) "Location pin recorded"
                            else "Location pin needs review",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activeIncidentHasValidPin) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    activeIncident.locationNotes?.trim()?.takeIf { it.isNotEmpty() }?.let { accessNote ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "LANDMARK / ACCESS NOTE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                accessNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        activeIncident.status.requesterDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (activeIncident.status == IncidentStatus.PENDING && activeIncident.requesterEditCount > 0) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            shape = MaterialTheme.shapes.small,
                            color = if (activeEditCooldownSeconds > 0) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    if (activeEditCooldownSeconds > 0) "Next edit available" else "Editing available",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    if (activeEditCooldownSeconds > 0)
                                        "%02d:%02d".format(Locale.US, activeEditCooldownSeconds / 60, activeEditCooldownSeconds % 60)
                                    else "Now",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    if (activeIncidents.size > 1) {
                        Text(
                            "Multiple active requests found. Contact dispatch before sending another SOS.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = { onOpenChat(activeIncident.id) },
                        enabled = requesterActionsEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(Icons.Filled.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Messages")
                    }
                    if (activeIncident.status == com.tacresq.app.data.model.IncidentStatus.PENDING) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    incidentToEdit = activeIncident
                                    editType = activeIncident.type
                                    editDescription = activeIncident.description.orEmpty()
                                    editLocationNotes = activeIncident.locationNotes.orEmpty()
                                    editLatitude = activeIncident.latitude
                                    editLongitude = activeIncident.longitude
                                    editAccuracyM = activeIncident.accuracyM
                                    editLocationRecordedAt = activeIncident.locationRecordedAt
                                    editLocationSource = activeIncident.locationSource ?: if (activeIncident.latitude == null) "none" else "gps"
                                },
                                enabled = !state.sending && requesterActionsEnabled,
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.primary,
                                ),
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit")
                            }
                            OutlinedButton(
                                onClick = { incidentToCancel = activeIncident.id },
                                enabled = !state.sending && requesterActionsEnabled,
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) {
                                Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel")
                            }
                        }
                    }
                }
            }
        } else if (!showRequestForm && !state.pendingSosAvailable &&
            state.pendingSosCheckError == null
        ) item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = tacResQCardStroke(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Request emergency help", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "A fresh GPS or map pin is required before sending.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { showRequestForm = true },
                        enabled = !state.sending && !state.loading && requesterActionsEnabled &&
                            !state.pendingSosCheckInProgress && state.pendingSosCheckError == null,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (state.loading || state.refreshInProgress) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Checking requests…")
                        } else {
                            Text("Start request", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (state.syncError != null) {
            item {
                SyncStatus(
                    lastSyncedAtEpochMs = state.lastSyncedAtEpochMs,
                    error = state.syncError,
                    actionLabel = "Retry",
                    actionEnabled = !state.refreshInProgress,
                    onAction = vm::refresh,
                )
            }
        } else if (state.refreshInProgress) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Refreshing current status.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (showRequestForm && (!requesterActionsEnabled || activeIncident != null || state.pendingSosAvailable)) item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Unsent draft paused", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (state.refreshInProgress) {
                            "Current incident status is being refreshed. Wait for the check to finish before continuing. Your draft is preserved."
                        } else if (!state.hasCurrentIncidentStatus) {
                            "Current incident status isn't confirmed. Reconnect and refresh before continuing this request. Your draft is preserved."
                        } else if (activeIncident != null) {
                            "An incident request is already active. Your draft is preserved but cannot be sent while this request is active."
                        } else {
                            "A previously saved SOS still needs confirmation. Your draft is preserved; retry or resolve the saved SOS before creating another request."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(
                        onClick = { showDiscardConfirmation = true },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Discard draft") }
                }
            }
        }

        if (showRequestForm) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            if (!state.sending) {
                                val hasDraft = selectedType != null || description.isNotBlank() ||
                                    locationNotes.isNotBlank() || state.locationFix != null ||
                                    selectedMediaUriStrings.isNotEmpty()
                                if (hasDraft) showDiscardConfirmation = true else showRequestForm = false
                            }
                        },
                        enabled = !state.sending,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Home")
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Create emergency request", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("Complete the details and confirm your location.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (showRequestForm && activeIncident == null && requesterActionsEnabled && !state.pendingSosAvailable &&
            !state.pendingSosCheckInProgress && state.pendingSosCheckError == null
        ) item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = tacResQCardStroke(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Emergency request", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        TextButton(
                            onClick = {
                                val hasDraft = selectedType != null ||
                                    description.isNotBlank() ||
                                    locationNotes.isNotBlank() ||
                                    requestStep != 1 ||
                                    state.locationFix != null
                                if (hasDraft) showDiscardConfirmation = true
                                else {
                                    showRequestForm = false
                                }
                            },
                            enabled = !state.sending && !state.capturingLocation,
                            ) { Text("Close") }
                        }
                        if (selectedType != null || description.isNotBlank() || locationNotes.isNotBlank()) {
                            Text(
                                when {
                                    state.draftSaveError != null -> "Couldn't save this draft: ${state.draftSaveError}"
                                    state.draftSaving -> "Saving your changes on this phone…"
                                    state.draftSavedAtEpochMillis != null -> "Draft saved on this phone. Nothing is sent to dispatch until you confirm the SOS."
                                    else -> "Changes are saved on this phone as you edit. Nothing is sent to dispatch until you confirm the SOS."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.draftSaveError != null) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "Emergency request progress, step $requestStep of 3"
                            progressBarRangeInfo = ProgressBarRangeInfo(
                                current = requestStep.toFloat(),
                                range = 1f..3f,
                                steps = 2,
                            )
                        },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("Details", "Location", "Review").forEachIndexed { stepIndex, stepLabel ->
                            val stepNumber = stepIndex + 1
                            val isCurrent = stepNumber == requestStep
                            val isComplete = stepNumber < requestStep
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(30.dp),
                                    shape = RoundedCornerShape(50),
                                    color = when {
                                        isCurrent -> MaterialTheme.colorScheme.primary
                                        isComplete -> MaterialTheme.colorScheme.secondaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    contentColor = when {
                                        isCurrent -> MaterialTheme.colorScheme.onPrimary
                                        isComplete -> MaterialTheme.colorScheme.onSecondaryContainer
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            if (isComplete) "✓" else stepNumber.toString(),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                                Text(
                                    stepLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        when (requestStep) {
                            1 -> "Details"
                            2 -> "Location"
                            else -> "Review"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when (requestStep) {
                        1 -> {
                            Text("Emergency type (required)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                            Column(
                                modifier = Modifier.fillMaxWidth().selectableGroup(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                IncidentType.entries.forEach { type ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth().selectable(
                                            selected = type == selectedType,
                                            role = Role.RadioButton,
                                            onClick = {
                                                selectedType = type
                                                emergencyTypeError = false
                                                if (type != IncidentType.OTHER) descriptionError = false
                                            },
                                        ),
                                        shape = MaterialTheme.shapes.large,
                                        border = BorderStroke(
                                            if (type == selectedType) 1.5.dp else 1.dp,
                                            if (type == selectedType) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                                        ),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (type == selectedType)
                                                MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surface,
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            RadioButton(
                                                selected = type == selectedType,
                                                onClick = null,
                                            )
                                            Text(
                                                type.label,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = if (type == selectedType) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (type == selectedType) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurface,
                                            )
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            if (emergencyTypeError) {
                                Text(
                                    "Choose the emergency type before continuing.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            OutlinedTextField(
                                value = description,
                                onValueChange = {
                                    if (it.length <= 2000) {
                                        description = it
                                        if (it.isNotBlank()) descriptionError = false
                                    }
                                },
                                label = {
                                    Text(if (selectedType == IncidentType.OTHER) "Describe the emergency (required)" else "What is happening? (optional)")
                                },
                                isError = descriptionError,
                                supportingText = {
                                    if (selectedType == IncidentType.OTHER) {
                                        Text(if (descriptionError) "Describe what happened so dispatch can identify the emergency." else "Required when the emergency type is Other.")
                                    } else {
                                        Text("Optional details help dispatch prepare a response.")
                                    }
                                },
                                minLines = 3,
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    emergencyTypeError = selectedType == null
                                    descriptionError = selectedType == IncidentType.OTHER && description.isBlank()
                                    if (selectedType != null && !(selectedType == IncidentType.OTHER && description.isBlank())) {
                                        requestStep = 2
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) { Text("Continue") }
                        }
                        2 -> {
                            Text("Confirm your location", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                            Text(
                                "Your location is not tracked continuously. Share a one-time device location pin or choose the incident location on the map. A location pin is required to send.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.capturingLocation) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp)); Text("Finding a fresh location…")
                                }
                            } else {
                                LocationButton(modifier = Modifier.fillMaxWidth().height(56.dp), textType = LocationButtonTextType.SharePreciseLocation,
                                    backgroundColor = MaterialTheme.colorScheme.primary, strokeColor = MaterialTheme.colorScheme.primary,
                                    textColor = MaterialTheme.colorScheme.onPrimary, iconTint = MaterialTheme.colorScheme.onPrimary,
                                    onPermissionResult = { granted -> if (granted) requestLocationAfterPermission() else vm.onLocationDenied() },
                                    onError = { vm.onLocationButtonError() })
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
                                Text("OR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            OutlinedButton(
                                onClick = { showManualPinPicker = true },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                enabled = !state.capturingLocation && !state.sending,
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(if (freshFix?.manuallySelected == true) "Adjust map pin" else "Choose location on map")
                            }
                            when {
                                freshFix != null -> LocationFixCard(freshFix, onClear = vm::clearLocationFix)
                                state.locationFix != null -> LocationNoticeCard(
                                    "Location pin expired",
                                    locationRequirementError ?: "This pin will not be sent. Capture a fresh device location or choose a map pin again before continuing.",
                                )
                                !state.capturingLocation -> LocationNoticeCard(
                                    "No location pin selected",
                                    locationRequirementError ?: "Capture a one-time device location or choose the incident location on the map. Landmark details are optional and cannot replace the pin.",
                                )
                            }
                            state.locationError?.let { Banner(it, isError = true, onDismiss = vm::dismissMessages) }
                            OutlinedTextField(
                                value = locationNotes,
                                onValueChange = {
                                    if (it.length <= 500) {
                                        locationNotes = it
                                    }
                                },
                                label = { Text("Landmark or access detail (optional)") },
                                supportingText = {
                                    if (freshFix != null) {
                                        Text("Optional: add a building, entrance, floor, or nearby landmark.")
                                    } else {
                                        Text("Optional reference only; it cannot replace the required location pin.")
                                    }
                                },
                                minLines = 2,
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { requestStep = 1 }, modifier = Modifier.weight(1f).height(52.dp)) {
                                    androidx.compose.material3.Icon(
                                        imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Back")
                                }
                                Button(
                                    onClick = {
                                        val hasFreshPin = state.locationFix?.let(vm::isFresh) == true
                                        val requirementError = requesterLocationRequirementError(hasFreshPin)
                                        if (requirementError != null) {
                                            locationRequirementError = requirementError
                                        } else {
                                            locationRequirementError = null
                                            vm.expireStaleLocation()
                                            requestStep = 3
                                        }
                                    },
                                    enabled = !state.capturingLocation && requesterActionsEnabled,
                                    modifier = Modifier.weight(1f).height(52.dp),
                                ) { Text("Review", maxLines = 1, softWrap = false) }
                            }
                        }
                        else -> {
                            Text("Review your SOS", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                            Text(
                                "Confirm the emergency details, location, and any evidence before sending.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("EMERGENCY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                                    Text(selectedType?.label ?: "Emergency type not selected", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Text("Additional details", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        description.trim().takeIf { it.isNotEmpty() } ?: "No additional details provided.",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            Text("INCIDENT LOCATION", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                            if (freshFix != null) LocationFixCard(freshFix, onClear = { vm.clearLocationFix(); requestStep = 2 })
                            else LocationNoticeCard("Location pin required", "Go back and capture a one-time device location or choose the incident location on the map. A landmark note is not a substitute for coordinates.")
                            if (freshFix != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text("Only this one-time pin is sent. Ongoing tracking is not.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            locationNotes.trim().takeIf { it.isNotEmpty() }?.let { accessNote ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.large,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("LANDMARK / ACCESS NOTE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                                        Text(accessNote, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("EVIDENCE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                                Text(
                                    "Optional · up to 5 files. Photos up to 10 MiB each; videos up to 50 MiB each.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = { showEvidenceSourceDialog = true },
                                enabled = !state.sending && !preparingMedia,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add evidence (${selectedMediaUris.size}/5)")
                            }
                            selectedMediaUris.forEach { uri ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        val selectedMime = context.contentResolver.getType(uri).orEmpty()
                                        RequesterMediaThumbnail(uri)
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                uri.lastPathSegment ?: "Selected attachment",
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                selectedMime.ifBlank { "File type unavailable" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        androidx.compose.material3.IconButton(
                                            onClick = {
                                                val uriString = uri.toString()
                                                capturedEvidencePaths[uriString]?.let { path ->
                                                    runCatching { File(path).delete() }
                                                }
                                                capturedEvidencePaths = capturedEvidencePaths - uriString
                                                selectedMediaUriStrings = selectedMediaUriStrings - uriString
                                            },
                                            enabled = !state.sending && !preparingMedia,
                                        ) {
                                            Icon(Icons.Filled.Cancel, contentDescription = "Remove ${uri.lastPathSegment ?: "selected evidence"}")
                                        }
                                    }
                                }
                            }
                            mediaSelectionError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            state.mediaUploadProgress?.let {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(it, modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text("Only send if help is needed now.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Button(
                                    onClick = {
                                        val type = selectedType ?: return@Button
                                        scope.launch {
                                            preparingMedia = true
                                            mediaSelectionError = null
                                            try {
                                                val stagedCapturePaths = capturedEvidencePaths
                                                val mediaUrisToStage = selectedMediaUris
                                                val payloads = withContext(Dispatchers.IO) {
                                                    mediaUrisToStage.map { uri ->
                                                        val mimeType = context.contentResolver.getType(uri)?.lowercase()
                                                            ?: throw IllegalArgumentException("A selected file type could not be identified. Remove it and select it again.")
                                                        val maxBytes = when (mimeType) {
                                                            "image/jpeg", "image/png", "image/webp" -> 10L * 1024L * 1024L
                                                            "video/mp4", "video/webm" -> 50L * 1024L * 1024L
                                                            else -> throw IllegalArgumentException("Unsupported file type: $mimeType. Choose JPEG, PNG, WebP, MP4, or WebM.")
                                                        }
                                                        val sizeBytes = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                                                            ?: -1L
                                                        require(sizeBytes in 1..maxBytes) {
                                                            if (mimeType.startsWith("image/")) "Each image must be 10 MiB or smaller."
                                                            else "Each video must be 50 MiB or smaller."
                                                        }
                                                        val extension = when (mimeType) {
                                                            "image/jpeg" -> "jpg"
                                                            "image/png" -> "png"
                                                            "image/webp" -> "webp"
                                                            "video/mp4" -> "mp4"
                                                            else -> "webm"
                                                        }
                                                        val evidenceDirectory = File(context.filesDir, "requester-evidence").apply {
                                                            if (!exists() && !mkdirs()) throw IOException("Private evidence storage could not be prepared.")
                                                        }
                                                        val existingCapture = stagedCapturePaths[uri.toString()]?.let(::File)
                                                        val stagedFile = existingCapture?.takeIf {
                                                            it.isFile && it.length() == sizeBytes &&
                                                                it.canonicalPath.startsWith(evidenceDirectory.canonicalPath + File.separator)
                                                        } ?: File.createTempFile("sos-", ".$extension", evidenceDirectory).also { target ->
                                                            try {
                                                                val input = context.contentResolver.openInputStream(uri)
                                                                    ?: throw IOException("The selected camera output is no longer readable.")
                                                                input.use { source -> target.outputStream().use { output -> source.copyTo(output) } }
                                                                if (target.length() != sizeBytes) {
                                                                    throw IOException("The saved camera evidence size changed while preparing the upload.")
                                                                }
                                                            } catch (failure: Exception) {
                                                                target.delete()
                                                                throw failure
                                                            }
                                                        }
                                                        PendingRequesterMedia(
                                                            clientUploadId = java.util.UUID.randomUUID().toString(),
                                                            displayName = uri.lastPathSegment ?: "Camera attachment",
                                                            mimeType = mimeType,
                                                            sizeBytes = sizeBytes,
                                                            filePath = stagedFile.absolutePath,
                                                        )
                                                    }
                                                }
                                                mediaSubmissionBaseline = state.incidents.map { it.id }
                                                vm.sendSos(type, description, locationNotes, payloads)
                                            } catch (failure: Exception) {
                                                mediaSelectionError = failure.message ?: "Selected media could not be prepared. Try selecting it again."
                                            } finally {
                                                preparingMedia = false
                                            }
                                        }
                                    },
                                    enabled = selectedType != null && freshFix != null && requesterActionsEnabled &&
                                        !state.sending && !preparingMedia && !state.capturingLocation &&
                                        !state.pendingSosCheckInProgress && state.pendingSosCheckError == null,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.fillMaxWidth().height(56.dp),
                                    shape = MaterialTheme.shapes.large,
                                ) {
                                    if (state.sending) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    else Text("Send SOS", fontWeight = FontWeight.Bold)
                                }
                            OutlinedButton(
                                onClick = { requestStep = 2 },
                                enabled = !state.sending,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Edit location")
                            }
                        }
                    }
                }
            }
        }

        if (!showRequestForm) {
        // Show one primary operation message. A safety-critical error takes precedence
        // over a success notice when the server accepted an SOS but its location is unverified.
        val feedbackError = state.error
        if (feedbackError != null) {
            item { Banner(feedbackError, isError = true, onDismiss = vm::dismissMessages) }
        } else {
            state.notice?.let { message ->
                item { Banner(message, isError = false, onDismiss = vm::dismissMessages, isSuccess = true) }
            }
        }

        }
        if (state.failedMediaUploads.isNotEmpty() && state.mediaUploadIncidentId != null) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = tacResQCardStroke(), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Your SOS was already sent.", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${state.failedMediaUploads.size} attachment(s) still need uploading. Retrying will reuse their original upload IDs and will not create another SOS.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = vm::retryFailedMediaUploads,
                            enabled = !state.sending,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (state.sending) "Uploading…" else "Retry failed attachments") }
                    }
                }
            }
        }

        if (!showRequestForm && (state.loading || historyIncidents.isNotEmpty())) {
            item {
                SectionHeading(if (activeIncidents.size > 1) "Other requests" else "Request history")
            }
        }
        if (!showRequestForm && state.incidents.isEmpty() &&
            state.hasCurrentIncidentStatus && !state.isShowingCachedIncidentStatuses
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = tacResQCardStroke(), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("No requests yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "When you submit a request, its status and details will appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (!showRequestForm) {
            items(historyIncidents, key = { it.id }) { incident ->
                RequesterHistoryCard(
                    incident = incident,
                    localSequence = requesterSequenceNumber(incident.id, state.incidents),
                )
            }
        }
    }

    if (showManualPinPicker) {
        val initial = freshFix
        ManualLocationPickerDialog(
            initialLatitude = initial?.latitude ?: 11.2443,
            initialLongitude = initial?.longitude ?: 125.0030,
            startsAtTaclobanDefault = initial == null,
            onDismiss = { showManualPinPicker = false },
            onConfirm = { latitude, longitude ->
                vm.setManualLocation(latitude, longitude)
                showManualPinPicker = false
            },
        )
    }

    if (incidentToEdit != null && !confirmingEdit) {
        val editing = incidentToEdit!!
        val editingStillPending = state.incidents.any {
            it.id == editing.id && it.status == IncidentStatus.PENDING
        }
        AlertDialog(
            onDismissRequest = { if (!state.sending && !state.editMediaBusy) { incidentToEdit = null; confirmingEdit = false } },
            title = { Text("Edit " + requesterRequestLabel(editing.id, state.incidents)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        if (editCooldownSeconds > 0 && urgentLocationCorrection)
                            "Correct the map pin now. Other edits remain locked until the timer ends."
                        else
                            "Before assignment, your first correction is immediate. Further changes wait 60 seconds and require review."
                    )
                    IncidentType.entries.forEach { type ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = editType == type, onClick = { editType = type })
                            Text(type.label)
                        }
                    }
                    OutlinedTextField(
                        value = editDescription,
                        onValueChange = { if (it.length <= 2000) editDescription = it },
                        label = { Text("What is happening?") },
                        supportingText = { Text("${editDescription.length}/2000") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                    )
                    OutlinedTextField(
                        value = editLocationNotes,
                        onValueChange = { if (it.length <= 500) editLocationNotes = it },
                        label = { Text("Location landmark or access note") },
                        supportingText = { Text("${editLocationNotes.length}/500") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 1,
                        maxLines = 3,
                    )
                    Text(
                        if (editLatitude != null && editLongitude != null)
                            "Current pin: %.5f, %.5f".format(Locale.US, editLatitude, editLongitude)
                        else "No map pin is attached. Add a map pin if the location needs correction.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = { showEditMapPicker = true }, modifier = Modifier.fillMaxWidth()) { Text("Correct map pin") }
                    SectionHeading("Photos and videos")
                    Text(
                        "Attachment changes save immediately. Add, replace, or remove up to five files while this request is pending and unassigned.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.editMediaLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Loading request attachments…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    state.editMediaAttachments.forEach { attachment ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (attachment.mediaKind == "video") "Video attachment" else "Photo attachment",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "${attachment.mimeType} · %.1f MiB".format(Locale.US, attachment.sizeBytes / 1_048_576.0),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                enabled = requesterActionsEnabled && editingStillPending && !state.editMediaBusy && !state.editMediaLoading,
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = { previewingEditMedia = attachment },
                            ) { Text("Preview") }
                            TextButton(
                                enabled = requesterActionsEnabled && editingStillPending && !state.editMediaBusy && !state.editMediaLoading,
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = {
                                    editMediaSelectionError = null
                                    editReplacementAttachmentId = attachment.attachmentId
                                    showEditEvidenceSourceDialog = true
                                },
                            ) { Text("Replace") }
                            TextButton(
                                enabled = requesterActionsEnabled && editingStillPending && !state.editMediaBusy && !state.editMediaLoading,
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = { vm.removeIncidentMediaForEdit(editing.id, attachment.attachmentId) },
                            ) { Text("Remove") }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            editReplacementAttachmentId = null
                            showEditEvidenceSourceDialog = true
                        },
                        enabled = requesterActionsEnabled && editingStillPending && !state.editMediaBusy && !state.editMediaLoading &&
                            state.editMediaAttachments.size < 5,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Add photos or videos (${state.editMediaAttachments.size}/5)") }
                    state.editMediaError?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(
                                enabled = !state.editMediaBusy && !state.editMediaLoading &&
                                incidentToEdit?.id == failedEditCaptureIncidentId,
                                onClick = { vm.loadIncidentMediaForEdit(editing.id) },
                            ) { Text("Reload") }
                        }
                    }
                    editMediaSelectionError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!requesterActionsEnabled || !editingStillPending) {
                        Text(
                            "Attachment changes are paused until the latest request status is confirmed and this request remains pending.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (state.editMediaBusy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Saving attachment changes…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (editing.requesterEditCount > 0 && editCooldownSeconds > 0 && !urgentLocationCorrection) {
                        Text("You can make another edit in " + editCooldownSeconds + "s.", color = MaterialTheme.colorScheme.error)
                    } else if (editing.requesterEditCount > 0 && editCooldownSeconds > 0 && urgentLocationCorrection) {
                        Text("Location correction can be reviewed now. Other changes remain locked for " + editCooldownSeconds + "s.")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = requesterActionsEnabled && editingStillPending &&
                        !state.sending && !state.editMediaBusy && !state.editMediaLoading &&
                        (editCooldownSeconds == 0L || urgentLocationCorrection),
                    onClick = {
                        if (editing.requesterEditCount == 0) {
                            incidentToEdit = null
                            vm.updateMyIncident(
                                editing, editType, editDescription, editLocationNotes,
                                editLatitude, editLongitude, editAccuracyM, editLocationRecordedAt,
                                editLocationSource, false,
                            )
                        } else {
                            confirmingEdit = true
                        }
                    },
                ) { Text(if (editing.requesterEditCount == 0) "Save correction" else "Review changes") }
            },
            dismissButton = { TextButton(enabled = !state.editMediaBusy && !state.editMediaLoading, onClick = { incidentToEdit = null; confirmingEdit = false; editReplacementAttachmentId = null }) { Text("Close editor") } },
        )
    }

    DisposableEffect(previewEditMediaVideoPath) {
        val path = previewEditMediaVideoPath
        onDispose { path?.let { java.io.File(it).delete() } }
    }

    previewingEditMedia?.let { attachment ->
        val previewIndex = state.editMediaAttachments.indexOfFirst {
            it.attachmentId == attachment.attachmentId
        }
        Dialog(
            onDismissRequest = {
                previewingEditMedia = null
                previewEditMediaBitmap = null
                previewEditMediaVideoPath = null
                previewEditMediaError = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = androidx.compose.ui.graphics.Color.Black,
                shape = androidx.compose.ui.graphics.RectangleShape,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            if (attachment.mediaKind == "video") "Video attachment" else "Photo attachment",
                            color = androidx.compose.ui.graphics.Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(
                            onClick = {
                                previewingEditMedia = null
                                previewEditMediaBitmap = null
                                previewEditMediaVideoPath = null
                                previewEditMediaError = null
                            },
                        ) { Text("Close", color = androidx.compose.ui.graphics.Color.White) }
                    }
                    when (attachment.mediaKind) {
                        "image" -> {
                            val bitmap = previewEditMediaBitmap
                            if (bitmap != null) {
                                ZoomableIncidentImage(
                                    bitmap = bitmap,
                                    contentDescription = "Requester incident photo. Pinch to zoom, drag to pan, double tap to toggle zoom.",
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                    onSwipePrevious = {
                                        if (previewIndex > 0) {
                                            previewingEditMedia = state.editMediaAttachments[previewIndex - 1]
                                        }
                                    },
                                    onSwipeNext = {
                                        if (previewIndex in 0 until state.editMediaAttachments.lastIndex) {
                                            previewingEditMedia = state.editMediaAttachments[previewIndex + 1]
                                        }
                                    },
                                )
                            } else if (previewEditMediaError == null) {
                                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                        "video" -> {
                            val path = previewEditMediaVideoPath
                            if (path != null) {
                                IncidentVideoThumbnail(
                                    videoPath = path,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 190.dp),
                                    contentDescription = "Requester video attachment preview",
                                )
                                key(attachment.attachmentId) {
                                    AndroidView(
                                        factory = { viewContext ->
                                            VideoView(viewContext).apply {
                                                val controls = MediaController(viewContext)
                                                controls.setAnchorView(this)
                                                setMediaController(controls)
                                                setVideoPath(path)
                                                setOnPreparedListener { player -> player.start() }
                                                setOnErrorListener { _, _, _ ->
                                                    previewEditMediaError = "This video format could not be played on this device."
                                                    true
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                    )
                                }
                            } else if (previewEditMediaError == null) {
                                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                    previewEditMediaError?.let {
                        Text(it, color = androidx.compose.ui.graphics.Color.White)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val currentIndex = state.editMediaAttachments.indexOfFirst {
                            it.attachmentId == attachment.attachmentId
                        }
                        TextButton(
                            enabled = currentIndex > 0,
                            onClick = {
                                previewingEditMedia = state.editMediaAttachments.getOrNull(currentIndex - 1)
                            },
                        ) { Text("Previous", color = androidx.compose.ui.graphics.Color.White) }
                        TextButton(
                            enabled = currentIndex >= 0 && currentIndex < state.editMediaAttachments.lastIndex,
                            onClick = {
                                previewingEditMedia = state.editMediaAttachments.getOrNull(currentIndex + 1)
                            },
                        ) { Text("Next", color = androidx.compose.ui.graphics.Color.White) }
                    }
                }
            }
        }
    }

    if (showEditMapPicker) {
        ManualLocationPickerDialog(
            initialLatitude = editLatitude ?: 11.2443,
            initialLongitude = editLongitude ?: 125.0030,
            startsAtTaclobanDefault = editLatitude == null || editLongitude == null,
            onDismiss = { showEditMapPicker = false },
            onConfirm = { latitude, longitude ->
                editLatitude = latitude
                editLongitude = longitude
                editAccuracyM = null
                editLocationRecordedAt = Instant.now().toString()
                editLocationSource = "manual"
                showEditMapPicker = false
            },
        )
    }

    if (confirmingEdit && incidentToEdit != null) {
        val editing = incidentToEdit!!
        AlertDialog(
            onDismissRequest = { confirmingEdit = false },
            title = { Text("Review your correction") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(requesterRequestLabel(editing.id, state.incidents) + " will be updated with these details:")
                    Text("Emergency: " + editType.label)
                    Text("Details: " + editDescription.trim().ifBlank { "None provided" })
                    Text("Location note: " + editLocationNotes.trim().ifBlank { "None provided" })
                    Text(if (editLatitude != null && editLongitude != null) "Pin: %.5f, %.5f".format(Locale.US, editLatitude, editLongitude) else "No device/map pin")
                    Text("This correction will be recorded for dispatch. Confirm only if these details are accurate.")
                    if (editCooldownSeconds > 0 && urgentLocationCorrection) {
                        Text("You are correcting only the emergency pin, so this safety-critical change can bypass the timer.")
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !state.sending && (editCooldownSeconds == 0L || urgentLocationCorrection), onClick = {
                    incidentToEdit = null
                    confirmingEdit = false
                    vm.updateMyIncident(
                        editing, editType, editDescription, editLocationNotes,
                        editLatitude, editLongitude, editAccuracyM, editLocationRecordedAt,
                        editLocationSource, true,
                    )
                }) { Text("Confirm and save") }
            },
            dismissButton = { TextButton(onClick = { confirmingEdit = false }) { Text("Go back") } },
        )
    }

    if (incidentToCancel != null) {
        AlertDialog(
            onDismissRequest = { incidentToCancel = null },
            title = { Text("Cancel emergency request?") },
            text = {
                Text("This will cancel the request only if dispatch has not assigned a unit. If a unit has already been assigned, the server will reject cancellation so you can contact dispatch instead.")
            },
            confirmButton = {
                TextButton(
                    enabled = requesterActionsEnabled && !state.sending &&
                        incidentToCancel?.let { id -> state.incidents.any { it.id == id && it.status == IncidentStatus.PENDING } } == true,
                    onClick = {
                        val id = incidentToCancel
                        incidentToCancel = null
                        if (id != null) vm.cancelPendingIncident(id)
                    },
                ) { Text("Confirm cancellation") }
            },
            dismissButton = {
                TextButton(onClick = { incidentToCancel = null }) { Text("Keep request") }
            },
        )
    }

    if (showPendingSosDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { showPendingSosDiscardConfirmation = false },
            title = { Text("Discard rejected saved SOS?") },
            text = {
                Text(
                    "The server returned a definitive rejection for this saved request. " +
                        "Discarding permanently removes its encrypted retry copy from this device. " +
                        "Do not discard if the server outcome is still uncertain."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !state.sending && !state.refreshInProgress && state.pendingSosCanBeDiscarded,
                    onClick = {
                        showPendingSosDiscardConfirmation = false
                        vm.discardRejectedPendingSos()
                    },
                ) { Text("Discard saved SOS") }
            },
            dismissButton = {
                TextButton(onClick = { showPendingSosDiscardConfirmation = false }) { Text("Keep saved SOS") }
            },
        )
    }

    if (showDiscardFailedEditCaptureConfirmation) {
        AlertDialog(
            onDismissRequest = { showDiscardFailedEditCaptureConfirmation = false },
            title = { Text("Discard saved camera capture?") },
            text = {
                Text("This permanently deletes the unuploaded private capture from this phone. The request and any already-uploaded evidence remain unchanged.")
            },
            confirmButton = {
                TextButton(
                    enabled = !state.editMediaBusy && !state.editMediaLoading,
                    onClick = {
                        showDiscardFailedEditCaptureConfirmation = false
                        failedEditCaptureFilePath?.let { path -> runCatching { File(path).delete() } }
                        failedEditCaptureUriString = null
                        failedEditCaptureFilePath = null
                        failedEditCaptureReplacementId = null
                        failedEditCaptureIncidentId = null
                        failedEditCaptureClientUploadId = null
                        editReplacementAttachmentId = null
                        editMediaSelectionError = null
                    },
                ) { Text("Delete saved capture") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardFailedEditCaptureConfirmation = false }) { Text("Keep capture") }
            },
        )
    }

    if (showEditEvidenceSourceDialog) {
        AlertDialog(
            onDismissRequest = { showEditEvidenceSourceDialog = false; editReplacementAttachmentId = null },
            title = { Text(if (editReplacementAttachmentId != null) "Replace evidence" else "Add evidence") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Capture new evidence using the camera. Gallery and existing device files are not selectable.")
                    if (failedEditCaptureUriString != null && failedEditCaptureFilePath != null) {
                        Text(
                            if (incidentToEdit?.id == failedEditCaptureIncidentId) {
                                "A previous capture is still saved on this phone and has not uploaded."
                            } else {
                                "A previous capture for request #$failedEditCaptureIncidentId is still pending. Open that request to retry before capturing more evidence."
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(
                            onClick = {
                                val retryUri = failedEditCaptureUriString?.let(Uri::parse)
                                val retryPath = failedEditCaptureFilePath
                                if (retryUri != null && retryPath != null && File(retryPath).isFile && File(retryPath).length() > 0L) {
                                    uploadEditMediaUris(
                                        listOf(retryUri),
                                        failedEditCaptureReplacementId,
                                        retryPath,
                                        failedEditCaptureIncidentId,
                                    )
                                } else {
                                    editMediaSelectionError = "The saved capture is no longer readable. Please record it again."
                                    failedEditCaptureUriString = null
                                    failedEditCaptureFilePath?.let { path -> runCatching { File(path).delete() } }
                                    failedEditCaptureFilePath = null
                                    failedEditCaptureReplacementId = null
                                    failedEditCaptureClientUploadId = null
                                    failedEditCaptureIncidentId = null
                                }
                            },
                            enabled = !state.editMediaBusy && !state.editMediaLoading,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Retry saved upload") }
                        TextButton(
                            onClick = { showDiscardFailedEditCaptureConfirmation = true },
                            enabled = !state.editMediaBusy && !state.editMediaLoading,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Discard saved capture") }
                    }
                    OutlinedButton(
                        onClick = { launchEditEvidenceCapture(video = false) },
                        enabled = failedEditCaptureFilePath == null && !state.editMediaBusy && !state.editMediaLoading &&
                            (editReplacementAttachmentId != null || state.editMediaAttachments.size < 5),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Take a photo")
                    }
                    OutlinedButton(
                        onClick = { launchEditEvidenceCapture(video = true) },
                        enabled = failedEditCaptureFilePath == null && !state.editMediaBusy && !state.editMediaLoading &&
                            (editReplacementAttachmentId != null || state.editMediaAttachments.size < 5),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Record a video")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEditEvidenceSourceDialog = false
                        editReplacementAttachmentId = null
                    },
                ) { Text("Close") }
            },
        )
    }

    if (showEvidenceSourceDialog) {
        AlertDialog(
            onDismissRequest = { showEvidenceSourceDialog = false },
            title = { Text("Add evidence") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Capture new evidence using the camera. Gallery and existing device files are not selectable.")
                    OutlinedButton(
                        onClick = { launchEvidenceCapture(video = false) },
                        enabled = selectedMediaUris.size < 5,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Take a photo")
                    }
                    OutlinedButton(
                        onClick = { launchEvidenceCapture(video = true) },
                        enabled = selectedMediaUris.size < 5,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Record a video")
                    }
                    Text(
                        "Camera opens only after you choose a capture option. Captured files are staged in private app storage until upload is confirmed. Up to five attachments total.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showEvidenceSourceDialog = false }) { Text("Close") }
            },
        )
    }

    if (showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmation = false },
            title = { Text("Discard this request draft?") },
            text = {
                Text("Your unsent details and selected location will be cleared. Nothing has been sent to dispatch yet.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardConfirmation = false
                    showManualPinPicker = false
                    capturedEvidencePaths.values.forEach { path -> runCatching { File(path).delete() } }
                    pendingCaptureFilePath?.let { path -> runCatching { File(path).delete() } }
                    capturedEvidencePaths = emptyMap()
                    selectedMediaUriStrings = emptyList()
                    pendingCaptureUriString = null
                    pendingCaptureFilePath = null
                    mediaSelectionError = null
                    mediaSubmissionBaseline = null
                    selectedType = null
                    emergencyTypeError = false
                    descriptionError = false
                    description = ""
                    locationNotes = ""
                    requestStep = 1
                    vm.clearLocationFix()
                    vm.clearRequesterDraft()
                    showRequestForm = false
                }) { Text("Discard draft") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirmation = false }) { Text("Keep editing") }
            },
        )
    }

}

@Composable
private fun LocationFixCard(fix: GeoFix, onClear: () -> Unit) {
    val accuracy = fix.accuracyM?.let { "±${ceil(it.toDouble()).toInt()} m" } ?: "not reported"
    val captured = runCatching { formatTime(Instant.ofEpochMilli(fix.capturedAtEpochMillis).toString()) }
        .getOrDefault("just now")
    Surface(
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = if (fix.manuallySelected) {
                "Manual incident location pin selected"
            } else {
                "One-time device location pin ready"
            }
        },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Filled.LocationOn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (fix.manuallySelected) "Map pin selected" else "One-time device location ready",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (fix.manuallySelected) "Coordinates chosen by you on the map · selected $captured"
                    else "Reported accuracy: $accuracy · captured $captured",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!fix.manuallySelected) Text(
                    if (fix.hasPrecisePermission) "Precise location access was granted for this action."
                    else "Approximate location access is active; the pin may be broad.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (!fix.manuallySelected && (fix.accuracyM == null || fix.accuracyM > 100f)) {
                    Text(
                        "This fix is broad or has no reported accuracy. If it does not identify the incident location, choose a map pin instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) { Text("Remove location pin") }
            }
        }
    }
}
@Composable
private fun LocationNoticeCard(title: String, text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = tacResQCardStroke(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}


@Composable
private fun ManualLocationPickerDialog(
    initialLatitude: Double,
    initialLongitude: Double,
    startsAtTaclobanDefault: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
) {
    val context = LocalContext.current
    val centerCoordinates = androidx.compose.runtime.remember {
        mutableStateOf(initialLatitude to initialLongitude)
    }
    var userAdjustedMap by androidx.compose.runtime.remember { mutableStateOf(false) }
    var mapLibreMap by remember(context) { mutableStateOf<MapLibreMap?>(null) }
    var mapStyleLoaded by remember(context) { mutableStateOf(false) }
    var mapDataLoaded by remember(context) { mutableStateOf(false) }
    var mapLoadError by remember(context) { mutableStateOf(false) }
    val mapView = remember(context) {
        MapLibre.getInstance(context)
        MapView(context).apply {
            contentDescription = "Emergency location picker. Move the map beneath the fixed center pin to select the incident location."
            onCreate(null)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(mapView, lifecycleOwner) {
        var disposed = false
        var mapIsStarted = false
        var mapIsResumed = false
        var cameraIdleListener: MapLibreMap.OnCameraIdleListener? = null
        val lifecycle = lifecycleOwner.lifecycle
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!mapIsStarted) {
                        mapView.onStart()
                        mapIsStarted = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!mapIsStarted) {
                        mapView.onStart()
                        mapIsStarted = true
                    }
                    if (!mapIsResumed) {
                        mapView.onResume()
                        mapIsResumed = true
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (mapIsResumed) {
                        mapView.onPause()
                        mapIsResumed = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (mapIsResumed) {
                        mapView.onPause()
                        mapIsResumed = false
                    }
                    if (mapIsStarted) {
                        mapView.onStop()
                        mapIsStarted = false
                    }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(lifecycleObserver)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !mapIsStarted) {
            mapView.onStart()
            mapIsStarted = true
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !mapIsResumed) {
            mapView.onResume()
            mapIsResumed = true
        }
        val failLoadingListener = MapView.OnDidFailLoadingMapListener {
            if (!disposed) {
                mapDataLoaded = false
                mapLoadError = true
            }
        }
        val finishLoadingListener = MapView.OnDidFinishLoadingMapListener {
            if (!disposed) {
                mapDataLoaded = true
                mapLoadError = false
            }
        }
        mapView.addOnDidFailLoadingMapListener(failLoadingListener)
        mapView.addOnDidFinishLoadingMapListener(finishLoadingListener)
        mapView.getMapAsync { map ->
            if (disposed) return@getMapAsync
            mapLibreMap = map
            val cameraListener = MapLibreMap.OnCameraIdleListener {
                if (!disposed) {
                    map.cameraPosition.target?.let { target ->
                        if (target.latitude.isFinite() && target.longitude.isFinite()) {
                            centerCoordinates.value = target.latitude to target.longitude
                            // A pinch-zoom or other touch is not proof that the user
                            // moved the incident pin away from the city fallback.
                            if (startsAtTaclobanDefault &&
                                (abs(target.latitude - initialLatitude) >= 0.0001 ||
                                    abs(target.longitude - initialLongitude) >= 0.0001)
                            ) {
                                userAdjustedMap = true
                            }
                        }
                    }
                }
            }
            cameraIdleListener = cameraListener
            map.addOnCameraIdleListener(cameraListener)
            map.setStyle(REQUESTER_MAP_STYLE_URL) {
                if (disposed || mapLibreMap !== map) return@setStyle
                map.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
                    .target(LatLng(initialLatitude, initialLongitude))
                    .zoom(16.5)
                    .build()
                // Style initialization restores the starting camera, so it must
                // also clear any pre-style gesture from the fallback-pin guard.
                if (startsAtTaclobanDefault) userAdjustedMap = false
                mapStyleLoaded = true
            }
        }
        onDispose {
            disposed = true
            mapView.removeOnDidFailLoadingMapListener(failLoadingListener)
            mapView.removeOnDidFinishLoadingMapListener(finishLoadingListener)
            lifecycle.removeObserver(lifecycleObserver)
            cameraIdleListener?.let { listener ->
                mapLibreMap?.removeOnCameraIdleListener(listener)
            }
            cameraIdleListener = null
            if (mapIsResumed) mapView.onPause()
            if (mapIsStarted) mapView.onStop()
            mapView.onDestroy()
            mapLibreMap = null
            mapStyleLoaded = false
            mapDataLoaded = false
        }
    }

    // Keep the map as the primary surface, with compact floating controls and a
    // persistent bottom confirmation area instead of a small AlertDialog preview.
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize().semantics { paneTitle = "Choose emergency location" },
            color = MaterialTheme.colorScheme.surface,
        ) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { mapView },
                    modifier = Modifier.fillMaxSize(),
                )
                MapLoadStatusOverlay(isLoading = !mapDataLoaded && !mapLoadError)

                // A fixed center pin makes the chosen coordinate explicit while the map moves beneath it.
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = "Selected emergency location at map center",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).offset(y = (-18).dp).size(42.dp),
                )

                Row(
                    modifier = Modifier.align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    androidx.compose.material3.FilledTonalIconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.large,
                        border = tacResQCardStroke(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                "Choose location",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (startsAtTaclobanDefault) "Starts at Tacloban, not your device location. Move the map to the emergency site."
                                else "Move the map so the center pin marks the emergency site.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (startsAtTaclobanDefault) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                androidx.compose.material3.FilledTonalIconButton(
                    onClick = {
                        // Returning to the city fallback must require a new deliberate
                        // pan; otherwise a prior drag could authorize Tacloban's default
                        // center as the incident location.
                        if (startsAtTaclobanDefault) userAdjustedMap = false
                        mapLibreMap?.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(initialLatitude, initialLongitude),
                                16.5,
                            ),
                            350,
                        )
                        centerCoordinates.value = initialLatitude to initialLongitude
                    },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(48.dp),
                ) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Default.MyLocation,
                        contentDescription = "Return to starting location",
                    )
                }

                Card(
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    shape = MaterialTheme.shapes.large,
                    border = tacResQCardStroke(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Selected location: %.5f, %.5f".format(
                                Locale.US,
                                centerCoordinates.value.first,
                                centerCoordinates.value.second,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            when {
                                mapLoadError -> "Map data is unavailable. Close the map and retry device location, or try the map again later. A landmark note cannot replace coordinates."
                                !mapStyleLoaded -> "Loading map data…"
                                startsAtTaclobanDefault && !userAdjustedMap -> "Move the map before confirming."
                                else -> "Map pin only; it does not report device-location accuracy. Confirm the center pin marks the emergency site."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (mapLoadError || (startsAtTaclobanDefault && !userAdjustedMap)) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                            ) { Text("Cancel") }
                            Button(
                                enabled = canConfirmRequesterMapLocation(
                                    mapStyleLoaded = mapStyleLoaded,
                                    mapDataLoaded = mapDataLoaded,
                                    mapLoadError = mapLoadError,
                                    startsAtTaclobanDefault = startsAtTaclobanDefault,
                                    userAdjustedMap = userAdjustedMap,
                                ),
                                onClick = {
                                    // Read the live camera target at confirmation time; the
                                    // idle listener only drives the displayed coordinate label.
                                    val target = mapLibreMap?.cameraPosition?.target
                                    val latitude = target?.latitude ?: centerCoordinates.value.first
                                    val longitude = target?.longitude ?: centerCoordinates.value.second
                                    if (latitude.isFinite() && longitude.isFinite() &&
                                        latitude in -90.0..90.0 && longitude in -180.0..180.0
                                    ) {
                                        onConfirm(latitude, longitude)
                                    }
                                },
                                modifier = Modifier.weight(1.4f).heightIn(min = 52.dp),
                            ) { Text("Use this location") }
                        }
                        Text(
                            "Map data © OpenMapTiles · © OpenStreetMap contributors",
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
private fun RequesterMediaThumbnail(uri: Uri) {
    val context = LocalContext.current
    val mimeType = remember(uri) { context.contentResolver.getType(uri)?.lowercase().orEmpty() }
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        if (mimeType.startsWith("image/")) {
            value = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val boundsStream = resolver.openInputStream(uri) ?: return@withContext null
                boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                var sample = 1
                while (bounds.outWidth / sample > 320 || bounds.outHeight / sample > 320) sample *= 2
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(
                        stream,
                        null,
                        BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.RGB_565
                        },
                    )
                }
            }
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Selected SOS photo",
            modifier = Modifier.size(64.dp),
            contentScale = ContentScale.Crop,
        )
    } else {
        Surface(
            modifier = Modifier.size(64.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (mimeType.startsWith("video/")) "VIDEO" else "PHOTO",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
