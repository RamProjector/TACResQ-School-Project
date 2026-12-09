#!/usr/bin/env python3
"""Contract checks for role-aware, icon-only GPS map controls."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text()

for required in (
    "private fun GpsMapActionControls(",
    'contentDescription = "Center map on active incidents"',
    'contentDescription = "Center map on responder field units"',
    'contentDescription = "Fit all visible map locations"',
    "showFieldUnits = role == Role.DISPATCHER",
    "hasIncidents = validIncidentPoints.isNotEmpty()",
    "hasActiveUnits = validResponderLocations.isNotEmpty()",
    "onShowIncidents = ::showIncidentPins",
    "onShowActiveUnits = ::showActiveUnits",
    "onShowAll = ::showAllVisiblePoints",
    "var autoCenteredResponderKeys by remember { mutableStateOf(emptySet<Pair<Long, Long>>()) }",
    "androidx.compose.runtime.LaunchedEffect(",
    "validResponderLocations,",
    "selectedIncidentId,",
    ".filter { it.mapFreshness(mapNow) != MapLocationFreshness.STALE }",
    "(location.incidentId to location.userId) !in autoCenteredResponderKeys",
    "fitMapPoints(allEligiblePoints)",
    "autoCenteredResponderKeys = autoCenteredResponderKeys +",
    "if (role != Role.DISPATCHER || !mapStyleLoaded || selectedIncidentId != null)",
    ".align(Alignment.BottomEnd)",
    ".navigationBarsPadding()",
    "map.uiSettings.setCompassEnabled(true)",
    "map.uiSettings.setCompassGravity(Gravity.TOP or Gravity.RIGHT)",
    "map.uiSettings.setCompassMargins(",
    "BottomSheetScaffold(",
    "MapIncidentCard(",
    '"Collapse map details"',
    '"Expand map details"',
    "mapSheetState.bottomSheetState.partialExpand()",
):
    assert required in source, f"Missing map control behavior: {required}"

assert "GpsMapFilterButtons(" not in source, "Named filter chips must not appear on the map."
# Expanded details must not hide the former incident/unit focus actions. The sheet
# collapses before camera framing so fit bounds use the restored map viewport.
expanded_controls = source.split("// Keep camera actions reachable while the details sheet is expanded.", 1)[1].split("if (selectedMarkerChoices.isNotEmpty())", 1)[0]
for required in (
    'contentDescription = "Center map on active incidents"',
    'contentDescription = "Center map on responder field units"',
    'contentDescription = "Fit all visible map locations"',
    "mapSheetState.bottomSheetState.partialExpand()",
    "showIncidentPins()",
    "showActiveUnits()",
    "showAllVisiblePoints()",
    "role == Role.DISPATCHER && validResponderLocations.isNotEmpty()",
):
    assert required in expanded_controls, f"Expanded-sheet camera action missing: {required}"
assert 'Text("Incidents"' not in source, "Incident controls must be icon-only."
assert 'Text("Field units"' not in source, "Field-unit controls must be icon-only."
assert "LocationButton" in source, "The secure one-time location flow must remain available."
assert "role == Role.DISPATCHER && validResponderPoints.isNotEmpty()" in source
assert "Reset map orientation to north" not in source, (
    "Use the visible MapLibre compass, not an ambiguous duplicate button."
)
print("PASS: GPS map uses role-aware icon-only controls and retains its compass and details sheet.")
