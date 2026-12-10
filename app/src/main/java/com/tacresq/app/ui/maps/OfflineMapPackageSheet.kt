package com.tacresq.app.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tacresq.app.data.maps.OfflineMapPackageRepository
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapPackageSheet(
    repository: OfflineMapPackageRepository,
    onDismiss: () -> Unit,
    onInstalled: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state by repository.state.collectAsStateWithLifecycle()

    LaunchedEffect(repository) {
        repository.refresh()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Offline map", style = MaterialTheme.typography.titleLarge)
            Text(
                "Tacloban City and nearby response area",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.installedVersion?.let { version ->
                Text(
                    "Installed version: $version",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (state.isChecking) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Checking Supabase Storage…", style = MaterialTheme.typography.bodySmall)
            }

            state.manifest?.let { manifest ->
                Text(
                    "Available version: ${manifest.packageVersion}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "${formatMegabytes(manifest.packageSizeBytes + manifest.valhallaGraphSizeBytes + manifest.valhallaSupportSizeBytes)} · zoom ${manifest.minZoom}–${manifest.maxZoom} · OSM snapshot ${formatSnapshot(manifest.osmSnapshot)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.installedVersion == manifest.packageVersion) {
                    Text(
                        "The latest map package is installed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Button(
                        onClick = {
                            scope.launch {
                                val result = repository.downloadAndInstall()
                                if (result.isSuccess) {
                                    onInstalled()
                                    onDismiss()
                                }
                            }
                        },
                        enabled = !state.isDownloading && !state.isChecking,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.isDownloading) "Installing…" else "Download and install")
                    }
                }
            } ?: if (!state.isChecking && state.installedVersion == null) {
                Text(
                    if (state.error?.contains("HTTP 404") == true) {
                        "The Tacloban map package has not been published to Supabase Storage yet."
                    } else {
                        "No downloadable Tacloban map package is currently available."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (state.installedVersion != null) {
                Text(
                    "The installed map remains available. The latest package could not be checked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Unit
            }

            if (state.isDownloading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "${formatMegabytes(state.downloadedBytes)} downloaded",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            state.error?.let { error ->
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text(
                "The package includes the basemap, routing graph, and local routing support databases. Incident records, responder locations, messages, and live updates still require a connection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))

private fun formatSnapshot(value: String): String =
    runCatching {
        DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.US)
            .withZone(ZoneId.of("UTC"))
            .format(Instant.parse(value))
    }.getOrDefault(value)
