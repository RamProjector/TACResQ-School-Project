package com.tacresq.app.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacresq.app.data.maps.OfflineMapRegionManager
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLngBounds
import java.util.Locale

/**
 * Lets a user explicitly save the visible map bounds and manage completed offline areas.
 *
 * The download is limited by the provider policy in [OfflineMapRegionManager]. Closing this sheet
 * does not stop a download; the foreground app manager continues to observe its progress.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapDownloadSheet(
    manager: OfflineMapRegionManager,
    bounds: LatLngBounds,
    cameraZoom: Double,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val progress by manager.progress.collectAsStateWithLifecycle()
    val regions by manager.regions.collectAsStateWithLifecycle()
    var isStarting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(manager) {
        manager.refreshRegions()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Offline map", style = MaterialTheme.typography.titleLarge)
            Text(
                "Save the area currently visible on the map. Each user-started download is limited to 3,000 tiles and 50 MB, with no more than four requests at once.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    scope.launch {
                        isStarting = true
                        errorMessage = null
                        val result = manager.downloadArea(bounds, cameraZoom)
                        isStarting = false
                        errorMessage = result.exceptionOrNull()?.message
                    }
                },
                enabled = !isStarting && !progress.isActive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isStarting) "Preparing…" else "Download this area")
            }

            if (progress.isActive) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "${progress.downloadedTiles} tiles · ${formatMegabytes(progress.downloadedBytes)} downloaded",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = {
                        val id = progress.regionId ?: return@TextButton
                        scope.launch { manager.deleteRegion(id) }
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("Cancel download")
                }
            } else if (progress.isComplete) {
                Text(
                    progress.message ?: "Map area saved for offline use.",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                progress.message?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodySmall)
                }
            }

            errorMessage?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider()
            Text("Saved areas", style = MaterialTheme.typography.titleMedium)
            if (regions.isEmpty()) {
                Text(
                    "No offline areas saved yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                regions.forEach { region ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(region.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${region.downloadedTiles} tiles · ${formatMegabytes(region.downloadedBytes)}" +
                                    if (region.isComplete) " · Ready offline" else " · Incomplete",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(
                            onClick = { scope.launch { manager.deleteRegion(region.id) } },
                            enabled = !region.isActive,
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete saved map area")
                        }
                    }
                }
            }
            Text(
                "Offline maps contain basemap data only. Incident records, responder locations, and live updates still require a connection.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
