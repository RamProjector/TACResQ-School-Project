package com.tacresq.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tacresq.app.data.remote.MyDeviceEvent
import com.tacresq.app.data.remote.MyDeviceRecord
import com.tacresq.app.data.repo.TacRepository
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun deviceDate(value: String?): String {
    if (value.isNullOrBlank()) return "Not recorded"
    return runCatching {
        DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a")
            .withZone(ZoneId.of("Asia/Manila"))
            .format(Instant.parse(value))
    }.getOrDefault("Time unavailable")
}

private fun validDevicePage(
    devices: List<MyDeviceRecord>,
    totalCount: Int,
    offset: Int,
    expectedTotal: Int? = null,
    previous: List<MyDeviceRecord> = emptyList(),
): Boolean {
    if (totalCount < 0 || offset < 0 || (expectedTotal != null && totalCount != expectedTotal)) return false
    val expectedSize = minOf(25, (totalCount - offset).coerceAtLeast(0))
    if (devices.size != expectedSize) return false
    val ids = HashSet<String>()
    for (device in previous + devices) {
        if (!device.deviceId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"))) return false
        if (!ids.add(device.deviceId.lowercase())) return false
        if (runCatching { Instant.parse(device.registeredAt) }.isFailure) return false
    }
    return (previous + devices).zipWithNext().all { (newer, older) ->
        val timeOrder = Instant.parse(newer.registeredAt).compareTo(Instant.parse(older.registeredAt))
        timeOrder > 0 || (timeOrder == 0 && newer.deviceId.compareTo(older.deviceId, ignoreCase = true) >= 0)
    }
}

private fun validDeviceEventPage(
    events: List<MyDeviceEvent>,
    totalCount: Int,
    offset: Int,
    expectedTotal: Int? = null,
    previous: List<MyDeviceEvent> = emptyList(),
): Boolean {
    if (totalCount < 0 || offset < 0 || (expectedTotal != null && totalCount != expectedTotal)) return false
    if (events.size != minOf(25, (totalCount - offset).coerceAtLeast(0))) return false
    val combined = previous + events
    val seenIds = HashSet<Long>()
    val timestamps = combined.map { event ->
        if (event.eventId <= 0L || !seenIds.add(event.eventId)) return false
        runCatching { Instant.parse(event.createdAt) }.getOrNull() ?: return false
    }
    return combined.zipWithNext().indices.all { index ->
        val timeOrder = timestamps[index].compareTo(timestamps[index + 1])
        timeOrder > 0 || (timeOrder == 0 && combined[index].eventId > combined[index + 1].eventId)
    }
}

@Composable
fun MyDevicesPanel(repository: TacRepository, userId: Long) {
    val scope = rememberCoroutineScope()
    val deviceRequestGeneration = remember(userId) { AtomicLong(0L) }
    val historyRequestGeneration = remember(userId) { AtomicLong(0L) }
    val deviceMoreRequestInFlight = remember(userId) { AtomicBoolean(false) }
    val historyMoreRequestInFlight = remember(userId) { AtomicBoolean(false) }
    // Compose state is asynchronous; serialize self-service revocation and
    // lost-device recovery before a second tap can issue another RPC.
    val deviceActionInFlight = remember(userId) { AtomicBoolean(false) }
    var devices by remember(userId) { mutableStateOf<List<MyDeviceRecord>>(emptyList()) }
    var totalDevices by remember(userId) { mutableStateOf(0) }
    var loadingMoreDevices by remember(userId) { mutableStateOf(false) }
    var devicesMoreError by remember(userId) { mutableStateOf<String?>(null) }
    var loading by remember(userId) { mutableStateOf(true) }
    var busy by remember(userId) { mutableStateOf(false) }
    var error by remember(userId) { mutableStateOf<String?>(null) }
    var notice by remember(userId) { mutableStateOf<String?>(null) }
    var selected by remember(userId) { mutableStateOf<MyDeviceRecord?>(null) }
    var reason by remember(userId) { mutableStateOf("") }
    var recoveryOpen by remember(userId) { mutableStateOf(false) }
    var recoveryReason by remember(userId) { mutableStateOf("") }
    var historyDevice by remember(userId) { mutableStateOf<MyDeviceRecord?>(null) }
    var history by remember(userId) { mutableStateOf<List<MyDeviceEvent>>(emptyList()) }
    var historyTotal by remember(userId) { mutableStateOf(0) }
    var historyLoadingMore by remember(userId) { mutableStateOf(false) }
    var historyMoreError by remember(userId) { mutableStateOf<String?>(null) }
    var historyLoading by remember(userId) { mutableStateOf(false) }
    var historyError by remember(userId) { mutableStateOf<String?>(null) }
    var actionError by remember(userId) { mutableStateOf<String?>(null) }

    fun refresh() {
        val requestId = deviceRequestGeneration.incrementAndGet()
        loading = true
        deviceMoreRequestInFlight.set(false)
        loadingMoreDevices = false
        devicesMoreError = null
        error = null
        scope.launch {
            val result = repository.myDevices()
            if (requestId != deviceRequestGeneration.get()) return@launch
            result.onSuccess { page ->
                if (page.source != "owned_device_registry" || !validDevicePage(page.devices, page.totalCount, 0)) {
                    error = "The device inventory returned an inconsistent page. Refresh and retry."
                    devices = emptyList()
                    totalDevices = 0
                } else {
                    devices = page.devices
                    totalDevices = page.totalCount
                }
            }.onFailure {
                error = "Your device inventory could not be loaded. Check your connection and retry."
                devices = emptyList()
                totalDevices = 0
            }
            loading = false
        }
    }

    fun closeHistory() {
        historyRequestGeneration.incrementAndGet()
        historyMoreRequestInFlight.set(false)
        historyDevice = null
        history = emptyList()
        historyTotal = 0
        historyLoading = false
        historyLoadingMore = false
        historyMoreError = null
        historyError = null
    }

    fun loadHistory(device: MyDeviceRecord) {
        val requestId = historyRequestGeneration.incrementAndGet()
        historyMoreRequestInFlight.set(false)
        historyDevice = device
        history = emptyList()
        historyTotal = 0
        historyLoadingMore = false
        historyMoreError = null
        historyLoading = true
        historyError = null
        scope.launch {
            val result = repository.myDeviceEvents(device.deviceId)
            if (requestId != historyRequestGeneration.get()) return@launch
            result.onSuccess { page ->
                if (page.source != "owned_device_events" || !validDeviceEventPage(page.events, page.totalCount, 0)) {
                    historyError = "Device history returned an inconsistent page. Refresh and retry."
                    history = emptyList()
                    historyTotal = 0
                } else {
                    history = page.events
                    historyTotal = page.totalCount
                }
            }.onFailure { historyError = "Device history could not be loaded. Check your connection and retry." }
            historyLoading = false
        }
    }

    DisposableEffect(userId) {
        val deviceGeneration = deviceRequestGeneration
        val historyGeneration = historyRequestGeneration
        val deviceMoreLock = deviceMoreRequestInFlight
        val historyMoreLock = historyMoreRequestInFlight
        onDispose {
            // A coroutine from the previous signed-in account must never update
            // the next account's device inventory or security history.
            deviceGeneration.incrementAndGet()
            historyGeneration.incrementAndGet()
            deviceMoreLock.set(false)
            historyMoreLock.set(false)
        }
    }

    LaunchedEffect(userId) { refresh() }

    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("My Devices", style = MaterialTheme.typography.titleMedium)
            Text(
                "Review device registrations linked to your account. A device name is descriptive; TACResQ does not display private keys, hardware serials, or session tokens.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
            if (notice != null) Text(notice!!, color = MaterialTheme.colorScheme.primary)
            if (loading) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Loading your devices…")
                }
            } else if (error != null) {
                Text("Device inventory unavailable. Use Refresh devices below to try again.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (devices.isEmpty()) {
                Text("No device registrations are recorded for this account.")
            } else {
                devices.forEach { device ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(device.deviceName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Text(device.trustStatus.replaceFirstChar { it.uppercase() }, color = MaterialTheme.colorScheme.primary)
                            }
                            Text("${device.platform} · ${device.deviceModel ?: "Model not recorded"}")
                            Text("App ${device.appVersion ?: "unknown"} · Registered ${deviceDate(device.registeredAt)}", style = MaterialTheme.typography.bodySmall)
                            Text("Last seen ${deviceDate(device.lastSeenAt)} · Last verified ${deviceDate(device.lastVerifiedAt)}", style = MaterialTheme.typography.bodySmall)
                            Text("${device.activeSessionBindings} active registry session binding(s)", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { loadHistory(device) }) {
                                    Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                                    Text("View history")
                                }
                                if (device.trustStatus != "revoked") {
                                    OutlinedButton(onClick = { selected = device; reason = ""; actionError = null }, enabled = !busy) {
                                        Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                                        Text("Revoke")
                                    }
                                }
                            }
                            if (device.revokedAt != null) {
                                Text("Revoked ${deviceDate(device.revokedAt)} · ${device.revokedReason ?: "No reason recorded"}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (devices.size < totalDevices) {
                    devicesMoreError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedButton(
                        onClick = {
                            if (!deviceMoreRequestInFlight.compareAndSet(false, true)) return@OutlinedButton
                            val requestId = deviceRequestGeneration.get()
                            val expectedOffset = devices.size
                            loadingMoreDevices = true
                            devicesMoreError = null
                            scope.launch {
                                try {
                                    val result = repository.myDevices(limit = 25, offset = expectedOffset)
                                    if (requestId == deviceRequestGeneration.get() && devices.size == expectedOffset) {
                                        result.onSuccess { page ->
                                            if (page.source != "owned_device_registry" ||
                                                !validDevicePage(page.devices, page.totalCount, expectedOffset, totalDevices, devices)) {
                                                devicesMoreError = "The device inventory changed or returned an inconsistent page. Refresh before continuing."
                                            } else {
                                                devices = devices + page.devices
                                                devicesMoreError = null
                                            }
                                        }.onFailure { devicesMoreError = "More devices could not be loaded. Retry to continue." }
                                    }
                                } finally {
                                    if (requestId == deviceRequestGeneration.get()) {
                                        deviceMoreRequestInFlight.set(false)
                                        loadingMoreDevices = false
                                    }
                                }
                            }
                        },
                        enabled = !loadingMoreDevices && !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (loadingMoreDevices) "Loading…" else "Load more devices") }
                }
            }

            if (historyDevice != null) {
                Text("Security history · ${historyDevice!!.deviceName}", style = MaterialTheme.typography.titleSmall)
                if (historyLoading) Text("Loading history…")
                else if (historyError != null) {
                    Text(historyError!!, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { historyDevice?.let { loadHistory(it) } }) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                        Text("Retry history")
                    }
                } else if (history.isEmpty()) Text("No device security events are recorded.")
                else history.forEach { event ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(event.eventType.replace('_', ' ').replaceFirstChar { it.uppercase() })
                        Text("${event.severity} · ${deviceDate(event.createdAt)}", style = MaterialTheme.typography.bodySmall)
                        event.reason?.takeIf { it.isNotBlank() }?.let { Text("Reason: $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
                if (history.size < historyTotal && !historyLoading) {
                    historyMoreError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    TextButton(
                        onClick = {
                            val device = historyDevice ?: return@TextButton
                            if (!historyMoreRequestInFlight.compareAndSet(false, true)) return@TextButton
                            val requestId = historyRequestGeneration.get()
                            val expectedOffset = history.size
                            historyLoadingMore = true
                            historyMoreError = null
                            scope.launch {
                                try {
                                    val result = repository.myDeviceEvents(device.deviceId, limit = 25, offset = expectedOffset)
                                    if (requestId == historyRequestGeneration.get()
                                        && historyDevice?.deviceId == device.deviceId
                                        && history.size == expectedOffset) {
                                        result.onSuccess { page ->
                                            if (page.source != "owned_device_events" ||
                                                !validDeviceEventPage(page.events, page.totalCount, expectedOffset, historyTotal, history)) {
                                                historyMoreError = "Device history changed or returned an inconsistent page. Refresh the history before continuing."
                                            } else {
                                                history = history + page.events
                                                historyMoreError = null
                                            }
                                        }.onFailure { historyMoreError = "Older device events could not be loaded. Retry to continue." }
                                    }
                                } finally {
                                    if (requestId == historyRequestGeneration.get()) {
                                        historyMoreRequestInFlight.set(false)
                                        historyLoadingMore = false
                                    }
                                }
                            }
                        },
                        enabled = !historyLoadingMore,
                    ) { Text(if (historyLoadingMore) "Loading…" else "Load older events") }
                }
                TextButton(onClick = { closeHistory() }) { Text("Close history") }
            }

            if (devices.isNotEmpty() || error != null) {
                OutlinedButton(
                    onClick = { recoveryReason = ""; recoveryOpen = true; actionError = null },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Lost a device? Revoke all devices") }
            }
            Text(
                "New device registration is currently paused while the server verifier trust boundary is reviewed. This does not affect SOS or emergency dispatch.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { refresh() },
                enabled = !loading && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                androidx.compose.material3.Icon(
                    imageVector = androidx.compose.material.icons.Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text("Refresh devices")
            }
        }
    }

    if (selected != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) { selected = null; actionError = null } },
            title = { Text("Revoke ${selected!!.deviceName}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This revokes the device registration and its registry session bindings. Sign in again within the last five minutes before confirming. It does not terminate Supabase Auth sessions.")
                    actionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(500) },
                        label = { Text("Reason (10–500 characters)") },
                        minLines = 3,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = reason.trim().length in 10..500 && !busy,
                    onClick = {
                        val device = selected ?: return@Button
                        if (!deviceActionInFlight.compareAndSet(false, true)) return@Button
                        busy = true
                        scope.launch {
                            try {
                                repository.revokeMyDevice(device.deviceId, reason).onSuccess {
                                    notice = "Device registration revoked. Existing Auth sessions were not terminated."
                                    actionError = null
                                    selected = null
                                    refresh()
                                }.onFailure { actionError = "Device revocation could not be confirmed. If you have not signed in again within five minutes, sign out and back in, then retry." }
                            } finally {
                                deviceActionInFlight.set(false)
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) "Revoking…" else "Confirm revocation") }
            },
            dismissButton = { TextButton(onClick = { selected = null; actionError = null }, enabled = !busy) { Text("Cancel") } },
        )
    }

    if (recoveryOpen) {
        AlertDialog(
            onDismissRequest = { if (!busy) { recoveryOpen = false; actionError = null } },
            title = { Text("Lost-device recovery") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Use this from a device you currently control after signing in again within the last five minutes. All registered devices and their registry bindings will be revoked. Your account remains signed in; requester SOS and emergency access remain available.")
                    actionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedTextField(
                        value = recoveryReason,
                        onValueChange = { recoveryReason = it.take(500) },
                        label = { Text("Recovery reason (10–500 characters)") },
                        minLines = 3,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = recoveryReason.trim().length in 10..500 && !busy,
                    onClick = {
                        if (!deviceActionInFlight.compareAndSet(false, true)) return@Button
                        busy = true
                        scope.launch {
                            try {
                                repository.recoverLostDevices(recoveryReason).onSuccess { result ->
                                    notice = "${result.revokedDevices} device(s) revoked. Supabase Auth sessions were not terminated; emergency access remains available."
                                    actionError = null
                                    recoveryOpen = false
                                    refresh()
                                }.onFailure { actionError = "Lost-device recovery could not be confirmed. If you have not signed in again within five minutes, sign out and back in, then retry." }
                            } finally {
                                deviceActionInFlight.set(false)
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) "Recovering…" else "Revoke all devices") }
            },
            dismissButton = { TextButton(onClick = { recoveryOpen = false; actionError = null }, enabled = !busy) { Text("Cancel") } },
        )
    }
}
