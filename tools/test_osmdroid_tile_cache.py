from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text()
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
build = (ROOT / "app/build.gradle.kts").read_text()

# The retired raster renderer must not remain in the Android dependency graph.
assert 'org.maplibre.gl:android-sdk-opengl:13.7.1' in build
assert "org.osmdroid:" not in build
assert "org.osmdroid" not in source
assert "org.osmdroid" not in requester

# OpenFreeMap Liberty is a public vector style and requires no embedded provider key.
assert 'OPENFREEMAP_LIBERTY_STYLE = "https://tiles.openfreemap.org/styles/liberty"' in source
assert "MapLibre.getInstance(context)" in source
assert "Style.Builder().fromUri(OPENFREEMAP_LIBERTY_STYLE)" in source
assert "apiKey" not in source and "accessToken" not in source

# The native map lifecycle is explicitly forwarded from the Compose destination.
for required in (
    "onCreate(null)",
    "mapView.onStart()",
    "mapView.onResume()",
    "mapView.onPause()",
    "mapView.onStop()",
    "mapView.onDestroy()",
):
    assert required in source, f"MapLibre lifecycle contract missing: {required}"

# Incident, responder, stale, and local-only device pins retain app-owned visuals.
for required in (
    "ic_map_incident_pin",
    "ic_map_responder_pin",
    "ic_map_my_location_pin",
    "alpha = 110",
    "map.addMarker(",
    "iconHeight * 2",
    "Transparent lower half keeps the geographic coordinate at the pin tip.",
    "map.clear()",
    "setOnMarkerClickListener",
    "mapSheetState.bottomSheetState.expand()",
):
    assert required in source, f"MapLibre map behavior missing: {required}"

# Map provider failure must not hide operational incident details.
assert "addOnDidFailLoadingMapListener" in source
assert "Incident details remain available." in source
assert "No requester identity or incident narrative" not in source

assert 'REQUESTER_MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"' in requester
assert "MapLibre.getInstance(context)" in requester
assert "Style.Builder().fromUri(REQUESTER_MAP_STYLE_URL)" in requester
assert "map.addOnCameraIdleListener" in requester
assert "centerCoordinates.value = target.latitude to target.longitude" in requester
assert "enabled = canConfirmRequesterMapLocation(" in requester
assert "mapDataLoaded = mapDataLoaded" in requester
assert "mapStyleLoaded && mapDataLoaded && !mapLoadError" in requester
assert "onConfirm(latitude, longitude)" in requester
assert "val target = mapLibreMap?.cameraPosition?.target" in requester
assert "Map data © OpenMapTiles · © OpenStreetMap contributors" in requester
assert "Map data is unavailable. Close the map and retry device location, or try the map again later. A landmark note cannot replace coordinates." in requester

print("MapLibre/OpenFreeMap provider, lifecycle, pin, requester-picker, and fallback contract passed.")
