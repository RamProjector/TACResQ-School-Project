package com.tacresq.app.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.CarCrash
import androidx.compose.material.icons.outlined.Flood
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tacresq.app.AppConfig
import com.tacresq.app.data.model.Incident
import com.tacresq.app.data.model.IncidentStatus
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.text.DateFormat
import java.util.Date
import kotlin.math.ceil

@Composable
fun ScreenHeader(title: String, subtitle: String = "", onOpenNotifications: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (title.isBlank()) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            if (onOpenNotifications != null) {
                IconButton(onClick = onOpenNotifications) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = "Open notifications",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        subtitle.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SectionHeading(title: String, supportingText: String? = null, count: Int? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            count?.takeIf { it >= 0 }?.let { total ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Text(
                        total.toString(),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        supportingText?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun Banner(text: String, isError: Boolean, onDismiss: (() -> Unit)? = null, isSuccess: Boolean = false) {
    val container = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        isSuccess -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val content = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isSuccess -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = container,
        contentColor = content,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, modifier = Modifier.weight(1f))
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Dismiss message",
                        tint = content,
                    )
                }
            }
        }
    }
}

@Composable
fun MapLoadStatusOverlay(isLoading: Boolean, modifier: Modifier = Modifier) {
    if (!isLoading) return
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                    },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Loading map data…", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private data class IncidentStatusPalette(
    val container: Color,
    val content: Color,
)

private fun IncidentStatus.statusPalette(isDark: Boolean): IncidentStatusPalette = when (this) {
    IncidentStatus.PENDING -> if (isDark) {
        IncidentStatusPalette(Color(0xFF5B3A13), Color(0xFFFFE2B7))
    } else {
        IncidentStatusPalette(Color(0xFFFFF2DE), Color(0xFF6A3B00))
    }
    IncidentStatus.ASSIGNED -> if (isDark) {
        IncidentStatusPalette(Color(0xFF173D57), Color(0xFFC2E3FA))
    } else {
        IncidentStatusPalette(Color(0xFFE3EEF8), Color(0xFF214F73))
    }
    IncidentStatus.EN_ROUTE -> if (isDark) {
        IncidentStatusPalette(Color(0xFF174B47), Color(0xFFB7E8E0))
    } else {
        IncidentStatusPalette(Color(0xFFDDF2EF), Color(0xFF145D58))
    }
    IncidentStatus.ON_SCENE -> if (isDark) {
        IncidentStatusPalette(Color(0xFF422C59), Color(0xFFE2CFF4))
    } else {
        IncidentStatusPalette(Color(0xFFEFE7F7), Color(0xFF5C3A7B))
    }
    IncidentStatus.TRANSPORTING -> if (isDark) {
        IncidentStatusPalette(Color(0xFF1D4B3A), Color(0xFFC1E8D1))
    } else {
        IncidentStatusPalette(Color(0xFFE3F1E9), Color(0xFF215B45))
    }
    IncidentStatus.RESOLVED -> if (isDark) {
        IncidentStatusPalette(Color(0xFF244B2A), Color(0xFFC9E7C9))
    } else {
        IncidentStatusPalette(Color(0xFFE7F2E7), Color(0xFF2C5F35))
    }
    IncidentStatus.CANCELLED -> if (isDark) {
        IncidentStatusPalette(Color(0xFF37434B), Color(0xFFD0D9DE))
    } else {
        IncidentStatusPalette(Color(0xFFE9ECEE), Color(0xFF4F5B63))
    }
}

@Composable
private fun IncidentStatus.statusPalette(): IncidentStatusPalette =
    statusPalette(isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f)

@Composable
fun StatusPill(status: IncidentStatus) {
    StatusPill(status.label, status)
}

@Composable
fun StatusPill(text: String, status: IncidentStatus) {
    val palette = status.statusPalette()
    Surface(
        color = palette.container,
        contentColor = palette.content,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text,
            color = palette.content,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun StatusPill(text: String, color: Color) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
fun IncidentStatus.pillColor(): Color = statusPalette().content

@Composable
fun IncidentStatus.pillContainerColor(): Color = statusPalette().container

/** Button text for moving an incident to this status. */
fun IncidentStatus.actionLabel(): String = when (this) {
    IncidentStatus.EN_ROUTE -> "I'm en route"
    IncidentStatus.ON_SCENE -> "I'm on scene"
    IncidentStatus.TRANSPORTING -> "Transporting"
    IncidentStatus.RESOLVED -> "Mark resolved"
    else -> label
}

@Composable
fun IncidentCard(
    incident: Incident,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    statusLabel: String? = null,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    val accent = incident.status.pillColor()
    val resolvedStatusLabel = statusLabel ?: incident.status.label
    val submittedAt = formatTime(incident.createdAt)
    val location = incidentLocationText(incident)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
        else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier.width(4.dp).fillMaxHeight().background(accent),
            )
            Column(
                modifier = Modifier.weight(1f).padding(top = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            incident.type.label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            incident.publicNumberLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    StatusPill(resolvedStatusLabel, incident.status)
                }
                if (submittedAt.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Submitted $submittedAt",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                incident.description?.trim()?.takeIf { it.isNotEmpty() }?.let { note ->
                    Text(
                        note,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Place,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                }
                actions()
            }
        }
    }
}


/** Compact incident overview. Full report details and role-specific actions live on its review page. */
@Composable
fun IncidentOverviewItem(incident: Incident, supportingText: String? = null, onClick: () -> Unit, selected: Boolean = false) {
    val (typeIcon, typeLabel) = when (incident.type) {
        com.tacresq.app.data.model.IncidentType.MEDICAL -> Icons.Outlined.MedicalServices to "Medical"
        com.tacresq.app.data.model.IncidentType.FIRE -> Icons.Outlined.LocalFireDepartment to "Fire"
        com.tacresq.app.data.model.IncidentType.VEHICULAR -> Icons.Outlined.CarCrash to "Vehicle accident"
        com.tacresq.app.data.model.IncidentType.DISASTER -> Icons.Outlined.Flood to "Flood or disaster"
        com.tacresq.app.data.model.IncidentType.OTHER -> Icons.Outlined.Warning to "Other incident"
    }
    val location = incident.locationNotes?.trim()?.takeIf { it.isNotEmpty() } ?: "Location details in report"
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) {
                contentDescription = "$typeLabel incident, " + incident.publicNumberLabel + ", " + incident.status.label + ". Open incident review."
            },
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Surface(Modifier.size(42.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                Box(contentAlignment = Alignment.Center) { Icon(typeIcon, contentDescription = null, modifier = Modifier.size(22.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(incident.type.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(incident.publicNumberLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    supportingText?.takeIf { it.isNotBlank() }?.let { meta ->
                        Text("·", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                Text(location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                StatusPill(incident.status)
                Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}



/** Compact, selectable row used in adaptive incident-history collections. */
@Composable
fun IncidentHistoryListItem(
    incident: Incident,
    selected: Boolean,
    onClick: () -> Unit,
    requesterSequence: Int? = null,
) {
    val statusColor = incident.status.pillColor()
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp).selectable(selected = selected, role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.width(4.dp).heightIn(min = 52.dp),
                shape = RoundedCornerShape(4.dp),
                color = statusColor,
            ) {}
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        incident.type.label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    StatusPill(incident.status)
                }
                requesterSequence?.takeIf { it > 0 }?.let { sequence ->
                    Text(
                        "Your request #$sequence",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    incident.publicNumberLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val submitted = formatTime(incident.createdAt)
                if (submitted.isNotBlank()) {
                    Text(
                        submitted,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (requesterSequence != null) {
                    incident.description?.trim()?.takeIf { it.isNotEmpty() }?.let { description ->
                        Text(
                            description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    incidentLocationText(incident),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Full incident reading surface; intentionally distinct from the compact list row. */
@Composable
fun IncidentHistoryDetail(
    incident: Incident,
    onOpenConversation: () -> Unit,
    requesterSequence: Int? = null,
    onCancelRequest: (() -> Unit)? = null,
    cancelEnabled: Boolean = false,
    onEditRequest: (() -> Unit)? = null,
    editEnabled: Boolean = false,
    statusWarning: String? = null,
    onRefreshStatus: (() -> Unit)? = null,
    onOpenMap: (() -> Unit)? = null,
) {
    if (requesterSequence != null) {
        val incidentHasValidCoordinates =
            incident.latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
                incident.longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        incident.type.label,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Your request #$requesterSequence",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        incident.publicNumberLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(incident.status.label, incident.status)
            }
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (statusWarning != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "STATUS NOT CONFIRMED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(statusWarning, style = MaterialTheme.typography.bodySmall)
                        if (onRefreshStatus != null) {
                            androidx.compose.material3.TextButton(
                                onClick = onRefreshStatus,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp).padding(end = 6.dp))
                                Text("Refresh status")
                            }
                        }
                    }
                }
            }
            HistoryDetailField(
                "SUBMITTED",
                formatTime(incident.createdAt).ifBlank { "Time unavailable" },
            )
            RequesterLocationDetails(incident)
            incident.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
                HistoryDetailField("EMERGENCY DETAILS", it)
            }
            if (onOpenMap != null && incidentHasValidCoordinates) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onOpenMap,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Place, contentDescription = null, modifier = Modifier.size(18.dp).padding(end = 6.dp))
                    Text("View location on map")
                }
            }
            if (onEditRequest != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onEditRequest,
                    enabled = editEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                    Text("Edit pending request")
                }
                if (!editEnabled) {
                    Text(
                        "Refresh the live request status before editing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            androidx.compose.material3.FilledTonalButton(
                onClick = onOpenConversation,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                Text("Open conversation")
            }
            if (onCancelRequest != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onCancelRequest,
                    enabled = cancelEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                    Text("Cancel pending request")
                }
                if (!cancelEnabled) {
                    Text(
                        "Refresh the live request status before making changes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    } else {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            incident.type.label,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            incident.publicNumberLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(incident.status.label, incident.status)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = incident.status.pillContainerColor(),
                    contentColor = incident.status.pillColor(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("CURRENT STATUS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(incident.status.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                HistoryDetailField("REPORTED", formatTime(incident.createdAt).ifBlank { "Time unavailable" })
                HistoryDetailField("LOCATION", incidentLocationText(incident))
                incident.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    HistoryDetailField("EMERGENCY DETAILS", it)
                }
                TextButton(onClick = onOpenConversation) {
                    Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                    Text("Open conversation")
                }
            }
        }
    }
}

@Composable
private fun HistoryDetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

internal fun hasValidIncidentLocationPin(incident: Incident): Boolean {
    val coordinatesValid = incident.latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
        incident.longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
    val timestampValid = incident.locationRecordedAt
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { java.time.Instant.parse(it) }.isSuccess } == true
    val sourceMetadataValid = when (incident.locationSource) {
        // GPS providers may omit accuracy; when present, it must be finite and bounded.
        "gps" -> incident.accuracyM == null ||
            incident.accuracyM.let { it.isFinite() && it in 0f..100000f }
        "manual" -> incident.accuracyM == null
        else -> false
    }
    return coordinatesValid && timestampValid && sourceMetadataValid
}

@Composable
private fun RequesterLocationDetails(incident: Incident) {
    val hasValidCoordinates = incident.latitude?.isFinite() == true &&
        incident.longitude?.isFinite() == true &&
        incident.latitude?.let { it in -90.0..90.0 } == true &&
        incident.longitude?.let { it in -180.0..180.0 } == true
    val hasValidPin = hasValidIncidentLocationPin(incident)
    val locationTitle = when {
        !hasValidCoordinates && (incident.latitude != null || incident.longitude != null) ->
            "Location pin needs verification"
        !hasValidCoordinates && (incident.locationSource == null || incident.locationSource == "none") ->
            "No location pin"
        !hasValidCoordinates -> "Location unavailable"
        !hasValidPin -> "Location pin needs verification"
        incident.locationSource == "gps" -> "Device GPS location"
        incident.locationSource == "manual" -> "Map pin selected"
        else -> "Location source unverified"
    }
    val locationContext = when {
        !hasValidCoordinates -> incidentLocationText(incident)
        incident.locationSource == "gps" -> buildList {
            add(
                incident.accuracyM
                    ?.takeIf { it.isFinite() && it in 0f..100000f }
                    ?.let { "Reported accuracy ±${ceil(it.toDouble()).toInt()} m" }
                    ?: "GPS accuracy not provided",
            )
            add(
                incident.locationRecordedAt
                    ?.takeIf { runCatching { java.time.Instant.parse(it) }.isSuccess }
                    ?.let(::formatTime)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "Captured $it" }
                    ?: "Capture time unavailable",
            )
        }.joinToString(" · ")
        incident.locationSource == "manual" -> "Selected manually on the map"
        else -> "The location source has not been verified"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                "LOCATION",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                locationTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (hasValidCoordinates) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.error,
            )
            Text(
                locationContext,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            incident.locationNotes?.trim()?.takeIf { it.isNotEmpty() && hasValidCoordinates }?.let { notes ->
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Text(
                    "LANDMARK / ACCESS NOTES",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(notes, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

internal fun incidentLocationText(incident: Incident): String {
    val latitude = incident.latitude
    val longitude = incident.longitude
    val note = incident.locationNotes?.trim()?.takeIf { it.isNotEmpty() }?.let { " · " + it }.orEmpty()

    if (latitude == null && longitude == null) {
        return if (incident.locationSource == null || incident.locationSource == "none") {
            "No location pin$note"
        } else {
            "Location needs verification$note"
        }
    }
    if (latitude == null || longitude == null) {
        return "Location coordinates incomplete — verify pin$note"
    }
    if (!latitude.isFinite() || !longitude.isFinite() ||
        latitude !in -90.0..90.0 || longitude !in -180.0..180.0
    ) {
        return "Location coordinates invalid — verify pin$note"
    }

    val source = when (incident.locationSource) {
        "gps" -> "Device location"
        "manual" -> "Map pin"
        else -> "Unverified pin"
    }
    val accuracy = if (incident.locationSource == "gps") {
        incident.accuracyM
            ?.takeIf { it.isFinite() && it in 0f..100000f }
            ?.let { " · ±" + ceil(it.toDouble()).toInt() + " m" }
            ?: " · accuracy unknown"
    } else ""
    val captured = if (incident.locationSource == "gps") {
        incident.locationRecordedAt
            ?.takeIf { runCatching { java.time.Instant.parse(it) }.isSuccess }
            ?.let { formatTime(it) }
            ?.takeIf { it.isNotBlank() }
            ?.let { " · $it" } ?: " · time unverified"
    } else ""
    return "$source$accuracy$captured$note"
}

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(ZoneId.systemDefault())

/** Formats an ISO 8601 timestamp (as sent by Laravel) in the phone's time zone. */
fun formatTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching { timeFormatter.format(Instant.parse(iso)) }.getOrDefault(iso)
}

/**
 * Shows when incident data last synchronized successfully and whether the latest refresh failed.
 * The timestamp only advances after successful refreshes.
 */
@Composable
fun SyncStatus(
    lastSyncedAtEpochMs: Long?,
    error: String?,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    val syncedTime = lastSyncedAtEpochMs?.let {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))
    }
    val statusTint = when {
        error != null -> MaterialTheme.colorScheme.error
        lastSyncedAtEpochMs != null -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outline
    }
    val message = when {
        error != null && syncedTime != null -> "Updates unavailable. Showing data last synced $syncedTime. $error"
        error != null -> "Updates unavailable. No successful sync yet. $error"
        syncedTime != null -> "Last synced $syncedTime"
        else -> "Waiting for the first successful sync…"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = when {
            error != null -> MaterialTheme.colorScheme.errorContainer
            syncedTime != null -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        contentColor = when {
            error != null -> MaterialTheme.colorScheme.onErrorContainer
            syncedTime != null -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.size(8.dp),
                shape = RoundedCornerShape(50),
                color = statusTint,
            ) {}
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = if (onAction != null) 2 else 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (onAction != null && actionLabel != null) {
                TextButton(
                    onClick = onAction,
                    enabled = actionEnabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/**
 * Runs [action] now and then every [intervalMs] while the screen is visible.
 * Stand-in for push updates until FCM is added.
 */
@Composable
fun PollWhileStarted(intervalMs: Long = AppConfig.POLL_INTERVAL_MS, action: () -> Unit) {
    val currentAction by rememberUpdatedState(action)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, intervalMs) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                currentAction()
                delay(intervalMs)
            }
        }
    }
}
