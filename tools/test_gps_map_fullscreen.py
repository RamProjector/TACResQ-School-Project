#!/usr/bin/env python3
"""Source contracts for the dedicated full-window GPS map and its safe controls."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
shell = (ROOT / "app/src/main/java/com/tacresq/app/ui/RoleShell.kt").read_text()
map_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text()

map_branch = shell.split("if (selected == AppDestination.MAP)", 1)[1].split("} else {", 1)[0]
assert "mapContent()" in map_branch
assert "TacruBottomNavigation(" not in map_branch
assert "Scaffold(" in shell and "TacruBottomNavigation(" in shell
assert "BackHandler(onBack = handleMapBack)" in map_screen
assert "mapSheetState.bottomSheetState.partialExpand()" in map_screen
assert "else {\n            onBack()" in map_screen
map_back_handler = map_screen.split("val handleMapBack", 1)[1].split("val latestDeviceFix", 1)[0]
assert "mapSheetState.bottomSheetState.currentValue == SheetValue.Expanded" in map_back_handler
assert "mapSheetState.bottomSheetState.partialExpand()" in map_back_handler
assert "BackHandler(onBack = handleMapBack)" in map_back_handler
assert "contentDescription = \"Back from GPS map\"" in map_screen
assert "onClick = handleMapBack" in map_screen
assert 'if (role == Role.REQUESTER) "Map" else "GPS Map"' in map_screen
assert "modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),\n                            maxLines = 1,\n                            softWrap = false,\n                            overflow = TextOverflow.Ellipsis," in map_screen
assert ".statusBarsPadding()" in map_screen and ".navigationBarsPadding()" in map_screen
assert "modifier = Modifier.fillMaxSize()" in map_screen
# MapLibre supplies gesture-based zoom without legacy on-map zoom widgets.
assert 'add("implementation", "org.maplibre.gl:android-sdk-opengl:13.7.1")' in (ROOT / "app/build.gradle.kts").read_text()
assert 'OPENFREEMAP_LIBERTY_STYLE = "https://tiles.openfreemap.org/styles/liberty"' in map_screen
assert "CameraUpdateFactory.newLatLngZoom" in map_screen

# The map keeps the full-window viewport, compact header, role-aware icon rail,
# native compass, and collapsible details sheet without named filter chips.
assert "GpsMapActionControls(" in map_screen
assert "heightIn(min = 60.dp)" in map_screen
assert 'contentDescription = "Center map on active incidents"' in map_screen
assert 'contentDescription = "Center map on responder field units"' in map_screen
assert 'contentDescription = "Locate me or refresh my current location"' in map_screen
assert "showFieldUnits = role == Role.DISPATCHER" in map_screen
assert ".align(Alignment.BottomEnd)" in map_screen
assert "map.uiSettings.setCompassEnabled(true)" in map_screen
assert "GpsMapFilterButtons(" not in map_screen
assert 'Text("Incidents", maxLines = 1)' not in map_screen
assert 'Text("Field units", maxLines = 1)' not in map_screen
assert "onLocate = {" in map_screen
assert "if (locationProvider.hasPermission()) locateOnce() else onLocateClick()" in map_screen
assert "if (role != Role.REQUESTER && isLocationRequestInProgress)" not in map_screen
assert "LocationButton(" in map_screen
assert "showPreciseLocationButton = mapStyleLoaded && role != Role.REQUESTER && !locationProvider.hasPrecisePermission()" in map_screen
assert "onPrecisePermissionResult = { granted ->" in map_screen
assert "fun showAllVisiblePoints()" in map_screen
assert "showNavigationActions = role != Role.REQUESTER" in map_screen
assert "MapLoadStatusOverlay(isLoading = !mapDataLoaded && !mapLoadError)" in map_screen
assert "if (isLocationRequestInProgress) return" in map_screen
assert "isLocationRequestInProgress = false" in map_screen
assert "collapsedMapSummary" in map_screen
assert "BottomSheetScaffold(" in map_screen
assert "sheetPeekHeight = 120.dp" in map_screen
assert "selectedIncidentId" in map_screen
assert "BottomSheetDefaults.DragHandle()" in map_screen

# Stale last-known responder positions remain visible but cannot dominate initial framing.
assert "val responderPointsForInitialFrame = validResponderLocations" in map_screen
assert ".filter { it.mapFreshness(mapNow) != MapLocationFreshness.STALE }" in map_screen
assert "validIncidentPoints + responderPointsForInitialFrame" in map_screen
assert "val hasRestorableCamera = savedCameraLatitude != null && savedCameraLongitude != null" in map_screen
assert "val shouldFrameInitialUnits = !hasRestorableCamera && !hasAutoFramedInitialMapPoints &&" in map_screen
assert "val shouldFrameIncidentPoints = !hasRestorableCamera && !hasAutoFramedIncidentPoints && validIncidentPoints.isNotEmpty()" in map_screen
assert "val pointsToFrame = if (shouldFrameIncidentPoints) initialMapPoints else responderPointsForInitialFrame" in map_screen
assert "onShowActiveUnits = ::showActiveUnits" in map_screen
assert "map.clear()" in map_screen and "map.addMarker(" in map_screen
assert map_screen.count("scale: Float = 0.75f") >= 2
assert map_screen.count("val safeScale = scale.takeIf { it.isFinite() && it > 0f } ?: 0.75f") == 2
assert "IconFactory.getInstance(this).fromBitmap(mapLibrePinBitmap(resourceId, alpha, scale))" in map_screen
assert "val bitmap = Bitmap.createBitmap(width, iconHeight * 2" in map_screen, "pin geographic anchor padding must remain proportional after scaling"

# Location preview is cleared if permission is revoked while the map is backgrounded.
assert "val latestDeviceFix by rememberUpdatedState(deviceFix)" in map_screen
resume_branch = map_screen.split("Lifecycle.Event.ON_RESUME ->", 1)[1].split("Lifecycle.Event.ON_PAUSE ->", 1)[0]
assert "!locationProvider.hasPermission() && latestDeviceFix != null" in resume_branch
assert "deviceFix = null" in resume_branch
assert "Previous preview cleared." in resume_branch

# Future timestamps cannot be treated as fresh locations.
assert "if (recorded.isAfter(now)) return null" in map_screen
assert "if (recordedAt.isAfter(now))" in map_screen

print("GPS map full-window, Back, map controls, and location-safety contracts passed.")
