#!/usr/bin/env python3
"""Guard the requester active-emergency hierarchy and semantic action states."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
components = (ROOT / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text()

start = screen.index('if (activeIncident != null) item {')
end = screen.index('} else if (!showRequestForm && !state.pendingSosAvailable &&', start)
card = screen[start:end]

assert "surfaceContainerLow" in card
assert "StatusPill(" in card
assert "activeIncident.status.requesterLabel" in card
assert "activeIncident.status," in card
assert "activeIncident.status.requesterDescription" in card
assert "activeIncidentHasValidPin" in card
assert '"Location pin recorded"' in card
assert '"Location pin needs review"' in card
assert "hasValidIncidentLocationPin(activeIncident)" in card
assert "fun hasValidIncidentLocationPin(incident: Incident): Boolean" in components
assert "java.time.Instant.parse(it)" in components
assert '"gps" -> incident.accuracyM == null ||' in components
assert "incident.accuracyM.let { it.isFinite() && it in 0f..100000f }" in components
assert '"manual" -> incident.accuracyM == null' in components
assert '"LANDMARK / ACCESS NOTE"' in card
assert "activeIncident.locationNotes?.trim()?.takeIf { it.isNotEmpty() }" in card

request_form_start = screen.index('Text("Emergency request"')
location_step_start = screen.index('                        2 -> {', request_form_start)
location_step_end = screen.index('                        else -> {', location_step_start)
location_step = screen[location_step_start:location_step_end]
assert "enabled = !state.capturingLocation && requesterActionsEnabled" in location_step
assert "requesterLocationRequirementError(hasFreshPin)" in location_step
assert "requesterLocationRequirementError(hasFreshPin)" in location_step
assert 'Text("OR", style = MaterialTheme.typography.labelSmall' in location_step
assert "HorizontalDivider(modifier = Modifier.weight(1f)" in location_step

location_card_start = screen.index("private fun LocationFixCard(")
location_card_end = screen.index(chr(10) + "@Composable", location_card_start)
location_card = screen[location_card_start:location_card_end]
assert "Surface(" in location_card
assert "contentColor = MaterialTheme.colorScheme.onPrimaryContainer" in location_card
assert "Icons.Filled.LocationOn" in location_card
assert 'Text("Remove location pin")' in location_card
assert "Modifier.heightIn(min = 48.dp)" in location_card

review_start = screen.index('                        else -> {', request_form_start)
review_end = screen.index("// Show one primary operation message.", review_start)
review_step = screen[review_start:review_end]
assert 'Text("Review your SOS"' in review_step
assert '"EMERGENCY"' in review_step
assert "shape = MaterialTheme.shapes.large" in review_step
assert "cardElevation(defaultElevation = 0.dp)" in review_step
assert '"INCIDENT LOCATION"' in review_step
assert '"LANDMARK / ACCESS NOTE"' in review_step
assert '"EVIDENCE"' in review_step
assert "selectedMediaUris.forEach { uri ->" in review_step
assert "colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)" in review_step
assert "border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f))" in review_step
assert "containerColor = MaterialTheme.colorScheme.surfaceContainerLow" in review_step
assert "modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)" in review_step
assert 'Text("Send SOS", fontWeight = FontWeight.Bold)' in review_step
assert "modifier = Modifier.fillMaxWidth().height(56.dp)" in review_step
assert 'Text("Edit location")' in review_step
assert 'contentDescription = "Remove ${uri.lastPathSegment ?: "selected evidence"}"' in review_step
assert "Icons.Filled.Cancel" in review_step
assert "Modifier.weight(1f).height(52.dp)" not in review_step
assert "surfaceContainerLow" in review_step
assert "outlineVariant" in review_step
assert '"Only this one-time pin is sent. Ongoing tracking is not."' in review_step
assert "maxLines = 2" in card
assert "ButtonDefaults.buttonColors(" in card
assert "containerColor = MaterialTheme.colorScheme.primary" in card
assert "contentColor = MaterialTheme.colorScheme.onPrimary" in card
assert "tacResQCardStroke()" in card
assert "BorderStroke(1.dp, MaterialTheme.colorScheme.error)" in card
assert "contentColor = MaterialTheme.colorScheme.primary" in card
assert "contentColor = MaterialTheme.colorScheme.error" in card
assert card.count("heightIn(min = 52.dp)") == 3
assert "defaultElevation = 0.dp" in card
assert "Couldn't refresh current incident status. Reconnect and refresh before taking action." in screen
assert "SyncStatus(" in screen
assert "!showRequestForm && state.incidents.isEmpty() &&" in screen
assert "state.hasCurrentIncidentStatus && !state.isShowingCachedIncidentStatuses" in screen
assert "REQUEST ASSISTANCE" not in screen
assert "MaterialTheme.colorScheme.inverseSurface" not in screen
assert "MaterialTheme.colorScheme.inverseOnSurface" not in screen
hero_start = screen.index("if (activeIncident != null) item {")
routine_status_start = screen.index("if (state.syncError != null)", hero_start)
assert hero_start < routine_status_start, "Routine sync feedback must not push the primary emergency action down the screen."

history_start = screen.index("@Composable" + chr(10) + "private fun RequesterHistoryCard(")
history_end = screen.index(chr(10) + "class RequesterViewModel(", history_start)
history_card = screen[history_start:history_end]
assert "RequesterHistoryCard(" in screen
assert "localSequence = requesterSequenceNumber(incident.id, state.incidents)" in screen
assert '"Your request #$localSequence"' in history_card
assert "incident.publicNumberLabel" in history_card
assert "StatusPill(incident.status.requesterLabel, incident.status)" in history_card
assert "rememberSaveable(incident.id)" in history_card
assert 'Text(if (expanded) "Hide details" else "View details")' in history_card
assert "Text(description, style = MaterialTheme.typography.bodyMedium)" in history_card
assert "Text(locationNotes, style = MaterialTheme.typography.bodyMedium)" in history_card
assert "Location pin recorded" in history_card and "No location pin on record" in history_card
assert "Card(" in history_card and "BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f))" in history_card
assert "CardDefaults.cardElevation(defaultElevation = 0.dp)" in history_card
assert "Modifier.size(42.dp)" in history_card and "secondaryContainer" in history_card
assert "requesterIncidentIcon(incident.type)" in history_card
assert "IncidentType.MEDICAL -> Icons.Outlined.MedicalServices" in screen
assert "IncidentType.FIRE -> Icons.Outlined.LocalFireDepartment" in screen
assert "IncidentType.VEHICULAR -> Icons.Outlined.CarCrash" in screen
assert "IncidentType.DISASTER -> Icons.Outlined.Flood" in screen
assert "IncidentType.OTHER -> Icons.Outlined.Warning" in screen
assert "MaterialTheme.colorScheme.surfaceContainerLow" in history_card
assert "HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)" in history_card
assert history_card.count("Card(") == 1, "Requester history must use one outlined card container without nested cards."
assert "Surface(" in history_card and "Modifier.size(42.dp)" in history_card, "The incident icon may use a compact surface inside the card."
assert "requesterIncidentIcon(activeIncident.type)" in card, "The active requester incident card must share the same incident icon treatment."
assert "style = MaterialTheme.typography.titleSmall" in card, "Active requester incident title hierarchy must match responder cards."
assert "IncidentCard(incident, statusLabel = incident.status.requesterLabel)" not in screen

status_start = components.index("private fun IncidentStatus.statusPalette(isDark: Boolean)")
status_end = components.index("\n@Composable", status_start)
status_palette = components[status_start:status_end]
for status in (
    "IncidentStatus.PENDING", "IncidentStatus.ASSIGNED", "IncidentStatus.EN_ROUTE",
    "IncidentStatus.ON_SCENE", "IncidentStatus.TRANSPORTING", "IncidentStatus.RESOLVED",
    "IncidentStatus.CANCELLED",
):
    assert status in status_palette, f"Missing theme-aware palette for {status}"
assert "background.luminance() < 0.5f" in components

assert "Banner(message, isError = false, onDismiss = vm::dismissMessages, isSuccess = true)" in screen

theme = (ROOT / "app/src/main/java/com/tacresq/app/ui/theme/Theme.kt").read_text()
def scheme_colors(scheme_name: str) -> dict[str, str]:
    start = theme.index(f"private val {scheme_name} =")
    end = theme.index("\n)", start)
    block = theme[start:end]
    colors = {}
    for role, value in re.findall(r"(\w+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)", block):
        colors[role] = value.upper()
    colors["onPrimary"] = "FFFFFF" if "onPrimary = Color.White" in block else colors.get("onPrimary", "")
    colors["surface"] = "FFFFFF" if "surface = Color.White" in block else colors.get("surface", "")
    return colors

def luminance(value: str) -> float:
    channels = [int(value[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    linear = [channel / 12.92 if channel <= 0.04045 else ((channel + 0.055) / 1.055) ** 2.4 for channel in channels]
    return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]

def contrast(first: str, second: str) -> float:
    lighter, darker = sorted((luminance(first), luminance(second)), reverse=True)
    return (lighter + 0.05) / (darker + 0.05)

for scheme_name in ("TacruLightColors", "TacruDarkColors"):
    palette = scheme_colors(scheme_name)
    for foreground, background in (
        ("onPrimary", "primary"),
        ("onPrimaryContainer", "primaryContainer"),
        ("onSecondaryContainer", "secondaryContainer"),
        ("onTertiaryContainer", "tertiaryContainer"),
    ):
        assert contrast(palette[foreground], palette[background]) >= 4.5, (
            f"{scheme_name}: {foreground} on {background} fails 4.5:1"
        )
    assert contrast(palette["error"], palette["surface"]) >= 4.5, (
        f"{scheme_name}: destructive Cancel text fails 4.5:1"
    )
    assert contrast(palette["error"], palette["primaryContainer"]) >= 4.5, (
        f"{scheme_name}: location accuracy warning fails 4.5:1 on the location surface"
    )
request_form_start = screen.index('Text("Emergency request"')
request_form_end = screen.index("// Show one primary operation message.", request_form_start)
request_form = screen[request_form_start:request_form_end]
assert 'listOf("Details", "Location", "Review").forEachIndexed' in request_form
assert 'contentDescription = "Emergency request progress, step $requestStep of 3"' in request_form
assert "progressBarRangeInfo = ProgressBarRangeInfo(" in request_form
assert "isCurrent -> MaterialTheme.colorScheme.primary" in request_form
assert "isComplete -> MaterialTheme.colorScheme.secondaryContainer" in request_form
assert 'if (isComplete) "✓" else stepNumber.toString()' in request_form
assert 'stepLabel' in request_form
assert 'Text("Step $requestStep of 3' not in request_form, "The new labeled stepper should replace the old unlabeled progress strip."

print("PASS: active emergency uses clear semantic status colors and visibly enabled actions.")
