package com.tacresq.app.ui.dispatcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.User
import com.tacresq.app.data.remote.IncidentMediaAttachment
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun IncidentReviewScreen(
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
    var selectedImage by remember { mutableStateOf<Bitmap?>(null) }
    var selectedVideo by remember { mutableStateOf<File?>(null) }
    var videoLoading by remember { mutableStateOf(false) }
    var videoError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = onBack) { Text("Back to queue") }
                Spacer(Modifier.weight(1f))
                Text("Incident review", style = MaterialTheme.typography.titleMedium)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Incident #${incident.id}", style = MaterialTheme.typography.headlineSmall)
                Text(incident.type.name.replace('_', ' '), style = MaterialTheme.typography.titleMedium)
                Text(
                    incident.description?.takeIf { it.isNotBlank() } ?: "No additional description was provided.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Submitted: ${incident.createdAt ?: "Time unavailable"}", style = MaterialTheme.typography.bodySmall)
                Text("Status: ${incident.status.name.replace('_', ' ')}", style = MaterialTheme.typography.bodySmall)
                Text(
                    incident.locationNotes?.takeIf { it.isNotBlank() }?.let { "Landmark / access: $it" }
                        ?: "No landmark or access note was provided.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val lat = incident.latitude
                val lon = incident.longitude
                val hasCoordinates = lat != null && lon != null &&
                    lat.isFinite() && lat in -90.0..90.0 &&
                    lon.isFinite() && lon in -180.0..180.0
                if (hasCoordinates) {
                    Text("Coordinates: ${"%.6f".format(lat)}, ${"%.6f".format(lon)}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { onShowLocation(incident.id) }) { Text("Show on GPS map") }
                } else {
                    Text("No confirmed coordinates are available for this incident.", style = MaterialTheme.typography.bodySmall)
                }
                val teamIds = incident.assignedUserIds.ifEmpty { listOfNotNull(incident.assignedTo) }.distinct()
                val teamNames = units.filter { it.id in teamIds }.joinToString(", ") { it.name }
                Text(
                    if (teamIds.isEmpty()) "Response team: not assigned"
                    else "Response team: ${teamIds.size} assigned · ${teamNames.ifBlank { "Member details unavailable" }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            Text("Photos and videos", style = MaterialTheme.typography.titleLarge)
        }
        when {
            loading -> item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("Loading incident attachments…", modifier = Modifier.padding(start = 10.dp))
                }
            }
            error != null -> item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = onRetry) { Text("Retry attachments") }
                }
            }
            attachments.isEmpty() -> item {
                Text(
                    "No photos or videos were submitted with this SOS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> items(attachments, key = { it.attachmentId }) { attachment ->
                IncidentMediaItem(
                    attachment = attachment,
                    onDownload = onDownload,
                    onOpenImage = { selectedImage = it },
                    onOpenVideo = { file ->
                        videoError = null
                        selectedVideo = file
                    },
                )
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }

    selectedImage?.let { bitmap ->
        Dialog(onDismissRequest = { selectedImage = null }) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Expanded incident attachment",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp),
                        contentScale = ContentScale.Fit,
                    )
                    TextButton(onClick = { selectedImage = null }, modifier = Modifier.align(Alignment.End)) {
                        Text("Close")
                    }
                }
            }
        }
    }

    selectedVideo?.let { file ->
        Dialog(onDismissRequest = {
            selectedVideo = null
            file.delete()
        }) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Incident video", style = MaterialTheme.typography.titleMedium)
                    val videoView = remember(file) { VideoView(context) }
                    var playbackFailed by remember(file) { mutableStateOf(false) }
                    AndroidView(
                        factory = {
                            videoView.apply {
                                setMediaController(MediaController(context).also { it.setAnchorView(this) })
                                setVideoURI(Uri.fromFile(file))
                                setOnPreparedListener { player -> player.isLooping = false; start() }
                                setOnErrorListener { _, _, _ -> playbackFailed = true; true }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                    )
                    DisposableEffect(videoView) {
                        onDispose { videoView.stopPlayback() }
                    }
                    if (playbackFailed) {
                        Text("This video could not be played on this device.", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(
                        onClick = { selectedVideo = null; file.delete() },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Close video") }
                }
            }
        }
    }
}

@Composable
private fun IncidentMediaItem(
    attachment: IncidentMediaAttachment,
    onDownload: suspend (String) -> Result<ByteArray>,
    onOpenImage: (Bitmap) -> Unit,
    onOpenVideo: (File) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isImage = attachment.mimeType.startsWith("image/")
    var image by remember(attachment.attachmentId) { mutableStateOf<Bitmap?>(null) }
    var imageError by remember(attachment.attachmentId) { mutableStateOf<String?>(null) }
    var retryVersion by remember(attachment.attachmentId) { mutableIntStateOf(0) }
    var videoLoading by remember(attachment.attachmentId) { mutableStateOf(false) }
    var videoError by remember(attachment.attachmentId) { mutableStateOf<String?>(null) }

    LaunchedEffect(attachment.attachmentId, retryVersion) {
        if (isImage && image == null) {
            imageError = null
            onDownload(attachment.storagePath)
                .onSuccess { bytes ->
                    image = decodeIncidentPreview(bytes)
                    if (image == null) imageError = "This image format could not be previewed."
                }
                .onFailure { imageError = it.message ?: "Image download failed." }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (isImage) "Photo · ${attachment.mimeType}" else "Video · ${attachment.mimeType}",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(formatMediaSize(attachment.sizeBytes), style = MaterialTheme.typography.bodySmall)
            if (isImage) {
                when {
                    image != null -> Image(
                        bitmap = image!!.asImageBitmap(),
                        contentDescription = "Incident photo attachment",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        contentScale = ContentScale.Crop,
                    )
                    imageError != null -> Text(imageError!!, color = MaterialTheme.colorScheme.error)
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Loading photo preview…", modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { image?.let(onOpenImage) },
                        enabled = image != null,
                    ) { Text("Enlarge") }
                    if (imageError != null) {
                        TextButton(onClick = { retryVersion += 1 }) { Text("Retry") }
                    }
                }
            } else {
                OutlinedButton(
                    enabled = !videoLoading,
                    onClick = {
                        videoLoading = true
                        videoError = null
                        scope.launch {
                            onDownload(attachment.storagePath)
                                .onSuccess { bytes ->
                                    runCatching {
                                        val extension = if (attachment.mimeType == "video/mp4") "mp4" else "webm"
                                        File.createTempFile("tacresq-media-", ".$extension", context.cacheDir).apply {
                                            writeBytes(bytes)
                                        }
                                    }.onSuccess(onOpenVideo)
                                        .onFailure { videoError = it.message ?: "Video could not be prepared for playback." }
                                }
                                .onFailure { videoError = it.message ?: "Video download failed." }
                            videoLoading = false
                        }
                    },
                ) {
                    if (videoLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Play video")
                }
                videoError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun decodeIncidentPreview(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 },
    )
}

private fun formatMediaSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MiB"
    bytes >= 1024L -> "${bytes / 1024L} KiB"
    else -> "$bytes bytes"
}
