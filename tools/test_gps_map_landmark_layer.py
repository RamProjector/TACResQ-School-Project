"""Guard the GPS map's OSM landmark guidance layer and deterministic APK packaging."""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
map_source = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text()
workflow = (ROOT / ".github/workflows/ci.yml").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()
builder = (ROOT / "tools/landmarks/build_tacloban_landmarks.py").read_text()

required_map_contract = (
    'private const val LANDMARK_SOURCE_ID = "tacresq-landmark-guidance-source"',
    'private const val LANDMARK_POINT_LAYER_ID = "tacresq-landmark-guidance-points"',
    'private const val LANDMARK_LABEL_LAYER_ID = "tacresq-landmark-guidance-labels"',
    'private const val LANDMARK_ASSET_NAME = "tacloban_landmarks.geojson"',
    "assets.open(LANDMARK_ASSET_NAME)",
    "FeatureCollection.fromJson(json)",
    "installGpsMapLandmarkLayers(context)",
    "CircleLayer(LANDMARK_POINT_LAYER_ID, LANDMARK_SOURCE_ID)",
    "SymbolLayer(LANDMARK_LABEL_LAYER_ID, LANDMARK_SOURCE_ID)",
    'PropertyFactory.textField(Expression.get("name"))',
    "setMinZoom(13.5f)",
    "setMinZoom(14.5f)",
    "GpsMapLandmarkSelection(",
    "named landmark reference to inspect it",
    "map.queryRenderedFeatures(hitArea, LANDMARK_POINT_LAYER_ID)",
    "selectedLandmark?.let { landmark ->",
    "Zoom in to reveal named place references.",
    "Orientation aid only.",
    "facility availability is not verified.",
    "$landmarkFeatureCount named place references",
    "Landmark guidance unavailable · incident map remains usable",
    "getOrNull()",

)
missing = [item for item in required_map_contract if item not in map_source]
if missing:
    raise SystemExit("GPS map landmark layer contract missing: " + ", ".join(missing))

if map_source.count("landmarkFeatureCount = style.installGpsMapLandmarkLayers(context)") != 2:
    raise SystemExit("Landmark guidance must be reinstalled on initial style load and map retry.")

if "val landmarkMapAsset = file(\"src/main/assets/tacloban_landmarks.geojson\")" not in gradle:
    raise SystemExit("Android Gradle build must resolve the GPS landmark asset.")
if 'check(landmarkMapAsset.isFile && landmarkMapAsset.length() > 0L)' not in gradle:
    raise SystemExit("Debug and release builds must not silently omit GPS map landmarks.")

if '"map_role": "gps_map_reference"' not in builder:
    raise SystemExit("OSM extractor must explicitly mark records as GPS map references.")
if "not math.isfinite(lat)" not in builder or "not math.isfinite(lon)" not in builder:
    raise SystemExit("OSM extractor must reject non-finite coordinates.")
if "isinstance(lat, bool)" not in builder or "isinstance(lon, bool)" not in builder:
    raise SystemExit("OSM extractor must not accept booleans as numeric coordinates.")

generation_step = workflow.find("Generate Tacloban OSM GPS-map guidance asset")
build_step = workflow.find("Build demo APK and run debug verification tasks")
if generation_step < 0 or build_step < 0 or generation_step > build_step:
    raise SystemExit("The OSM guidance asset must be generated before Android APK builds.")
for item in (
    "tools/landmarks/build_tacloban_landmarks.py",
    "app/src/main/assets/tacloban_landmarks.geojson",
    'feature.get("properties", {}).get("map_role") != "gps_map_reference"',
):
    if item not in workflow:
        raise SystemExit("Android build does not package and validate the GPS guidance asset: " + item)

landmark_state_index = map_source.find("var selectedLandmark by remember")
initial_selection_effect_index = map_source.find("LaunchedEffect(initialSelectedIncidentId)")
if landmark_state_index < 0 or initial_selection_effect_index < 0 or landmark_state_index > initial_selection_effect_index:
    raise SystemExit("Landmark selection state must be declared before effects that clear it.")
if map_source.count("GpsMapIconActionButton(") < 8:
    raise SystemExit("GPS map floating and sheet actions must use the shared icon-button treatment.")
if "shape = MaterialTheme.shapes.medium" not in map_source:
    raise SystemExit("GPS map choice rows and title backing must use shared Material 3 medium shapes.")
if "RoundedCornerShape(12.dp)" in map_source:
    raise SystemExit("GPS map choice rows must not hardcode card corner radii.")
if "GPS map references © OpenStreetMap contributors (ODbL 1.0)" not in map_source:
    raise SystemExit("GPS map footer must retain ODbL attribution for the bundled reference layer.")
if "$landmarkFeatureCount map references · © OpenStreetMap contributors · ODbL 1.0" in map_source:
    raise SystemExit("GPS map attribution must not compete with the collapsed sheet heading.")

if "shape = MaterialTheme.shapes.large" not in map_source:
    raise SystemExit("GPS map action buttons must use the shared Material 3 shape token.")

if "Icons.Default.Info" in map_source:
    raise SystemExit("GPS map landmark details must use an icon available in the configured icon set.")

security_workflow = (ROOT / ".github/workflows/security.yml").read_text()
security_asset_step = security_workflow.find("Generate Tacloban GPS-map guidance asset for Android extraction")
security_build_step = security_workflow.find("Build Android source for CodeQL")
if security_asset_step < 0 or security_build_step < 0 or security_asset_step > security_build_step:
    raise SystemExit("Android CodeQL must generate its required GPS map asset before Gradle extraction.")
if 'feature.get("properties", {}).get("map_role") != "gps_map_reference"' not in security_workflow:
    raise SystemExit("Android CodeQL must validate the generated GPS map asset.")

if workflow.count("--attempts 3") < 1:
    raise SystemExit("Android CI must retry transient Overpass service failures.")
if "--attempts 3" not in security_workflow:
    raise SystemExit("Android CodeQL must retry transient Overpass service failures.")

print("GPS map landmark guidance contract passed.")
