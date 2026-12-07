#!/usr/bin/env python3
"""Guard role-aware GPS map controls, concise permission recovery, and compact map chrome."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")

for label in (
    'Role.REQUESTER -> if (deviceFix != null) "Your location" else "Your map"',
    'Role.RESPONDER, Role.DRIVER -> "Response map"',
    'Role.DISPATCHER -> "Dispatch overview"',
    'Role.ADMIN -> "Map"',
):
    assert label in SOURCE, f"Missing role-specific map title: {label}"

assert "collapsedMapSummary" in SOURCE
assert "No field-unit location reports; units share locations only while en route." in SOURCE
assert "val compactMapPane = maxWidth < 360.dp" in SOURCE
assert 'showAppSettingsAction -> "Location access is off · incident pins remain visible."' in SOURCE
assert '"Location access is off"' in SOURCE
assert 'Text("Open settings")' in SOURCE
assert "private fun GpsMapActionControls(" in SOURCE
assert "FilledTonalIconButton(" in SOURCE[SOURCE.index("private fun GpsMapActionControls"):SOURCE.index("@OptIn(ExperimentalMaterial3Api::class)")]
assert "hasIncidents = validIncidentPoints.isNotEmpty()" in SOURCE
assert "hasActiveUnits = validResponderLocations.isNotEmpty()" in SOURCE
assert "showFieldUnits = role == Role.DISPATCHER" in SOURCE
assert 'Text("Incidents"' not in SOURCE
assert 'Text("Field units"' not in SOURCE
assert "GpsMapFilterButtons(" not in SOURCE
assert "emptyMapMessage" in SOURCE
assert 'Role.ADMIN -> "No incident locations are available right now."' in SOURCE
assert "© OpenStreetMap contributors" in SOURCE
assert "AndroidView(" in SOURCE
assert "showPreciseLocationButton = mapStyleLoaded && role != Role.REQUESTER && !locationProvider.hasPrecisePermission()" in SOURCE
assert "locationProvider.hasApproximatePermission()" in SOURCE
assert "LocationButtonTextType.None" in SOURCE
assert "showNavigationActions = role != Role.REQUESTER" in SOURCE
assert "MapLoadStatusOverlay(isLoading = !mapDataLoaded && !mapLoadError)" in SOURCE
print("PASS: GPS map presentation adapts by role and keeps permission recovery and map chrome compact.")
