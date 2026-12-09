#!/usr/bin/env python3
"""Validate TACResQ Android sources and, when present, its Gradle build setup."""
from __future__ import annotations

import hashlib
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REQUIRED_SOURCES = (
    "app/src/main/AndroidManifest.xml",
    "app/src/main/java/com/tacresq/app/MainActivity.kt",
    "app/src/main/java/com/tacresq/app/ui/AppRoot.kt",
    "app/src/main/java/com/tacresq/app/data/remote/FakeTacApi.kt",
    "app/src/debug/AndroidManifest.xml",
)

missing_sources = [path for path in REQUIRED_SOURCES if not (ROOT / path).is_file()]
if missing_sources:
    raise SystemExit(
        "Android source check failed; missing required files:\n"
        + "\n".join(missing_sources)
    )

kotlin_files = list((ROOT / "app/src/main").rglob("*.kt"))
if not kotlin_files:
    raise SystemExit("Android source check failed; no Kotlin source files found")

bad_packages = []
for path in kotlin_files:
    source = path.read_text(encoding="utf-8")
    if "package com.tacresq.app" not in source:
        bad_packages.append(str(path.relative_to(ROOT)))
if bad_packages:
    raise SystemExit("Unexpected Kotlin package declaration in:\n" + "\n".join(bad_packages))

map_contract = {
    "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt": (
        "private fun Incident.hasValidMapCoordinates(): Boolean",
        "lat.isFinite() && lng.isFinite()",
        "lat in -90.0..90.0 && lng in -180.0..180.0",
        "visibleIncidents.any { it.hasValidMapCoordinates() }",
        "if (incident.hasValidMapCoordinates() && lat != null && lng != null)",
        "LatLngBounds.Builder()",
        "CameraUpdateFactory.newLatLngBounds(",
        "insets.left,",
        "insets.top,",
        "insets.right,",
        "insets.bottom,",
        "private fun GpsMapActionControls(",
        'contentDescription = "Center map on active incidents"',
        'contentDescription = "Center map on responder field units"',
        'contentDescription = "Fit all visible map locations"',
        "showFieldUnits = role == Role.DISPATCHER",
        "GpsMapActionControls(",
        ".align(Alignment.BottomEnd)",
        "FilledTonalIconButton(",
        "There are no valid incident coordinates to center on yet.",
        "var hasAutoFramedInitialMapPoints by remember { mutableStateOf(false) }",
        "var hasAutoFramedIncidentPoints by remember { mutableStateOf(false) }",
        "val shouldFrameInitialUnits = !hasRestorableCamera && !hasAutoFramedInitialMapPoints &&",
        "val shouldFrameIncidentPoints = !hasRestorableCamera && !hasAutoFramedIncidentPoints && validIncidentPoints.isNotEmpty()",
        "if (deviceFix == null && (shouldFrameInitialUnits || shouldFrameIncidentPoints))",
        "if (shouldFrameIncidentPoints) hasAutoFramedIncidentPoints = true",
        "mapView.post {",
        "fitMapPoints(validIncidentPoints)",
        "lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)",
        "if (!mapIsResumed)",
        "if (mapIsResumed)",
        "mapView.onDestroy()",
        "private fun ResponderLocation.mapAgeSeconds",
        "Duration.between(recorded, now).seconds",
        "validResponderLocations.forEach",
        "Last known location · ${formatLocationAge(age)} ago · not live",
        "role == Role.DISPATCHER && validResponderLocations.isNotEmpty()",
        "age < 30L -> MapLocationFreshness.FRESH",
        "age <= 120L -> MapLocationFreshness.AGING",
        "else -> MapLocationFreshness.STALE",
        "Last known position, not live",

        "Role.REQUESTER -> if (deviceFix != null) \"Your location\" else \"Your map\"",
        "Role.RESPONDER, Role.DRIVER -> \"Response map\"",
        "Role.DISPATCHER -> \"Dispatch overview\"",
        "Role.ADMIN -> \"Map\"",

        "sheetPeekHeight = 120.dp",
        "Location access is off",
        "contentDescription = \"Back from GPS map\"",
        'contentDescription = "Locate me or refresh my current location"',
        ".statusBarsPadding()",
        ".navigationBarsPadding()",
    ),
}
for relative_path, required_text in map_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(f"GPS map coordinate contract failed for {relative_path}: missing " + ", ".join(missing))
source = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
for forbidden in ('GpsMapFilterButtons(', 'Text("Incidents"', 'Text("Field units"'):
    if forbidden in source:
        raise SystemExit(f"GPS map icon-only controller contract failed: unexpected {forbidden}")
print("GPS map coordinate contract OK: marker rendering and pin status share geographic validation.")

demo_mode_contract = {
    "app/build.gradle.kts": (
        'buildConfig = true',
        'buildConfigField("boolean", "USE_FAKE_API", (!useSupabaseInDebug).toString())',
        'buildConfigField("boolean", "USE_FAKE_API", "false")',
        'providers.gradleProperty("useSupabase").orNull == "true"',
    ),
    "app/src/main/java/com/tacresq/app/AppConfig.kt": (
        "val USE_FAKE_API = BuildConfig.USE_FAKE_API",
        "val USE_SUPABASE_API = !USE_FAKE_API",
    ),
    "app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt": (
        "BuildConfig.USE_FAKE_API && !registering",
        'email = "requester@demo.com"; password = "demo123"',
        'email = "responder@demo.com"; password = "demo123"',
        'email = "driver@demo.com"; password = "demo123"',
        'email = "dispatcher@demo.com"; password = "demo123"',
    ),
    "app/src/main/java/com/tacresq/app/AppContainer.kt": (
        "persistSessions = !AppConfig.USE_FAKE_API",
    ),
    "app/src/main/java/com/tacresq/app/data/local/SessionStore.kt": (
        "private val persistSessions: Boolean = true",
        "if (!persistSessions) {",
        "inMemorySession.value = session",
    ),
}
for relative_path, required_text in demo_mode_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(
            f"Android demo-mode contract failed for {relative_path}: missing "
            + ", ".join(missing)
        )
print("Android demo-mode contract OK: debug shortcuts use the fake API; release selects Supabase.")

auth_submit_source = (
    ROOT / "app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt"
).read_text(encoding="utf-8")
auth_submit_body = auth_submit_source.split("private fun submit", 1)[1].split("\n    }\n}", 1)[0]
loading_guard = auth_submit_body.find("if (_state.value.loading) return")
loading_claim = auth_submit_body.find("_state.value = AuthUiState(loading = true)")
coroutine_start = auth_submit_body.find("viewModelScope.launch {")
if not (0 <= loading_guard < loading_claim < coroutine_start):
    raise SystemExit(
        "Authentication duplicate-submit contract failed: the loading guard and "
        "synchronous loading claim must occur before launching the coroutine."
    )
print("Authentication submit contract OK: login/signup claim the loading state before coroutine scheduling.")

session_loading_source = (
    ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt"
).read_text(encoding="utf-8")
session_loading_branch = session_loading_source.split(
    "SessionState.Loading ->", 1
)[1].split("SessionState.LoggedOut ->", 1)[0]
for required in (
    '"TACResQ"',
    '"Restoring your session…"',
    "CircularProgressIndicator()",
    "Alignment.Center",
):
    if required not in session_loading_branch:
        raise SystemExit(
            f"Session loading screen contract failed: missing {required}"
        )
print("Session loading screen contract OK: branded, labeled, and progress-indicated.")

gps_map_location_contract = {
    "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt": (
        "ActivityResultContracts.RequestPermission()",
        "Manifest.permission.ACCESS_COARSE_LOCATION",
        "locationProvider.currentFix()",
        "animateToPoint(LatLng(fix.latitude, fix.longitude), gpsMapPreviewZoom(fix.accuracyM))",
        "Your location · this device only",
        "Not uploaded or continuously tracked",
        "LocationCaptureResult.ServicesDisabled",
        "LocationCaptureResult.TimedOut",
        "LocationCaptureResult.InvalidFix",
        "deviceFix == null",
        "import androidx.compose.ui.semantics.LiveRegionMode",
        "liveRegion = LiveRegionMode.Polite",
        "if (locationStatus != null || showAppSettingsAction) liveRegion = LiveRegionMode.Polite",
        "var isLocationRequestInProgress by remember { mutableStateOf(false) }",
        "if (isLocationRequestInProgress) return",
        "isLocationRequestInProgress = false",
        "onLocate = {",
        "if (locationProvider.hasPermission()) locateOnce() else onLocateClick()",
        "showPreciseLocationButton = mapStyleLoaded && role != Role.REQUESTER && !locationProvider.hasPrecisePermission()",
        "isLocationRequestInProgress = isLocationRequestInProgress",
        "LocationButtonTextType.None",
        "onPermissionResult = onPrecisePermissionResult",
        'contentDescription = "Locate me or refresh my current location"',
        "val latestDeviceFix by rememberUpdatedState(deviceFix)",
        "!locationProvider.hasPermission() && latestDeviceFix != null",
        "Previous preview cleared.",
    ),
    "app/src/main/java/com/tacresq/app/ui/AppRoot.kt": (
        "locationProvider = locationProvider",
        "container.locationProvider",
        "responderLocations = vmState.responderLocations",
        "onMapRefresh = vm::refresh",
    ),
    "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt": (
        "api_active_responder_locations",
        "activeResponderLocations(EmptyRpcBody())",
    ),
    "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt": (
        "val responderLocations: List<ResponderLocation> = emptyList()",
        "repo.activeResponderLocations()",
        "responderLocations = responderLocations.getOrNull() ?: current.responderLocations",
    ),
}
for relative_path, required_text in gps_map_location_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(
            f"GPS map local-location contract failed for {relative_path}: missing "
            + ", ".join(missing)
        )

gps_map_source = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
if "if (role != Role.REQUESTER && isLocationRequestInProgress)" in gps_map_source:
    raise SystemExit("GPS map local-location contract failed: duplicate top-header locator remains.")
if "LocationButton(" not in gps_map_source:
    raise SystemExit("GPS map local-location contract failed: secure precise-location control is missing.")
if "fun showAllVisiblePoints()" not in gps_map_source:
    raise SystemExit("GPS map local-location contract failed: fit-all-visible-locations action is missing.")
app_root_source = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text(encoding="utf-8")
role_app_calls_are_wired = (
    app_root_source.count("RoleApp(user.role, vmState.incidents, user, container.locationProvider, logout, routingProvider = container.routingProvider, notificationTap = notificationTap, onNotificationTapConsumed = consumePushNotificationTap)") == 1
    and app_root_source.count("RoleApp(user.role, vmState.incidents, user, container.locationProvider, responderLogout, routingProvider = container.routingProvider, trackingController = container.responderLocationTracking, notificationTap = notificationTap, onNotificationTapConsumed = consumePushNotificationTap)") == 1
    and app_root_source.count("onNotificationTapConsumed = consumePushNotificationTap") == 3
    and "val consumePushNotificationTap: () -> Unit" in app_root_source
    and "notificationsVm.focusNotification(" in app_root_source
    and "onOpenMap = openMapIncident" in app_root_source
    and "initialSelectedIncidentId = selectedIncidentId" in app_root_source
    and "locationProvider = container.locationProvider" in app_root_source
    and "responderLocations = vmState.responderLocations" in app_root_source
    and "onMapRefresh = vm::refresh" in app_root_source
    and "notificationTap = notificationTap" in app_root_source
)
if not role_app_calls_are_wired:
    raise SystemExit("GPS map local-location contract failed: requester, responder/driver, and dispatcher map wiring must remain intact.")

map_source = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
if "recordResponderLocation" in map_source or "createIncident(" in map_source:
    raise SystemExit("GPS map local-location contract failed: map preview must not upload location or create an incident")
print("GPS map local-location contract OK: one-time, permission-gated, device-only preview.")

gps_auto_recenter_contract = (
    "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt",
    "Auto-frame newly shared responder identities",
    "autoCenteredResponderKeys = autoCenteredResponderKeys.intersect(eligibleKeys)",
    "A field unit started sharing its location.",
)
gps_source = (ROOT / gps_auto_recenter_contract[0]).read_text(encoding="utf-8")
missing = [snippet for snippet in gps_auto_recenter_contract[1:] if snippet not in gps_source]
if missing:
    raise SystemExit("GPS auto-recenter contract failed: missing " + ", ".join(missing))
print("GPS auto-recenter contract OK: new and resumed field-unit sharing is framed once per fresh availability period.")


unit_location_contract = {
    "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt": ("activeResponderLocations(): List<ResponderLocation>",),
    "app/src/main/java/com/tacresq/app/data/remote/FakeTacApi.kt": ("Only dispatchers can view responder locations.", "emptyList()"),
    "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt": ("rest/v1/rpc/api_active_responder_locations",),
    "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt": ("age <= 120L", "Consent-based foreground report; see the highlighted field-unit entry for age and accuracy.", "Stale pins are not live."),
}
for relative_path, required_text in unit_location_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(f"Dispatcher unit-location contract failed for {relative_path}: missing " + ", ".join(missing))
print("Dispatcher unit-location contract OK: role-gated fetch, fake backend never fabricates GPS, and Android labels old reports as stale rather than live.")

sync_contract = {
    "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt": (
        "lastSyncedAtEpochMs = state.lastSyncedAtEpochMs",
        "error = null",
        'actionLabel = "Retry"',
        "actionEnabled = !state.refreshInProgress",
        "onAction = vm::refresh",
        "lastSyncedAtEpochMs = System.currentTimeMillis()",
        'syncError = "Showing last-confirmed statuses only. Reconnect and refresh before taking action."',
        "syncError = \"Couldn't refresh current incident status. Reconnect and refresh before taking action.\"",
    ),
    "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt": (
        "SyncStatus(state.lastSyncedAtEpochMs, state.syncError)",
        "lastSyncedAtEpochMs = if (refreshError == null) System.currentTimeMillis()",
        "syncError = refreshError?.message",
    ),
    "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt": (
        "SyncStatus(",
        "lastSyncedAtEpochMs = state.lastSyncedAtEpochMs",
        'actionLabel = if (state.loading) "Refreshing…" else "Refresh"',
        "actionEnabled = !state.busy && !state.loading",
        "onAction = vm::refresh",
        "lastSyncedAtEpochMs = if (refreshError == null) System.currentTimeMillis()",
        "syncError = refreshError?.message",
    ),
}
for relative_path, required_text in sync_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(f"Sync health contract failed for {relative_path}: missing " + ", ".join(missing))
print("Incident sync-health contract OK: requester, responder, and dispatcher status is observable.")

incident_card_contract = {
    "app/src/main/java/com/tacresq/app/ui/common/Components.kt": (
        "fun IncidentCard(",
        "incident.publicNumberLabel",
        "StatusPill(resolvedStatusLabel, incident.status)",
        "Icons.Outlined.Schedule",
        "Icons.Outlined.Place",
        "MaterialTheme.colorScheme.surfaceContainerLow",
        "MaterialTheme.colorScheme.outlineVariant",
    ),
}
for relative_path, required_text in incident_card_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    start = source.index("fun IncidentCard(")
    end = source.index("/** Compact incident overview", start)
    card_source = source[start:end]
    missing = [snippet for snippet in required_text if snippet not in card_source]
    if missing:
        raise SystemExit(
            f"Material 3 incident-card contract failed for {relative_path}: missing "
            + ", ".join(missing)
        )
    if card_source.count("StatusPill(") != 1:
        raise SystemExit("Material 3 incident-card contract failed: each incident card must expose exactly one primary status pill.")
print("Material 3 incident-card contract OK: one status pill, clear incident identity, timestamp/location metadata, and tonal surface.")

section_count_contract = {
    "app/src/main/java/com/tacresq/app/ui/common/Components.kt": (
        "fun SectionHeading(title: String, supportingText: String? = null, count: Int? = null)",
        "MaterialTheme.colorScheme.surfaceContainerHighest",
        "total.toString()",
    ),
    "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt": (
        'count = pending.size',
        'count = activeIncidents.size',
        'count = recentClosedIncidents.size',
        'count = filteredUnits.size',
    ),
}
for relative_path, required_text in section_count_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(
            f"Dispatcher section-count contract failed for {relative_path}: missing "
            + ", ".join(missing)
        )
print("Dispatcher section-count contract OK: pending, active, closed, and field-unit totals are visible.")

dispatcher_availability_notice_contract = (
    "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt",
    "if (pending.isNotEmpty() && availableUnits.isEmpty())",
    "Banner(",
    "No responders or drivers are currently available.",
    "Current availability is unconfirmed; refresh before relying on it.",
)
dispatcher_source = (ROOT / dispatcher_availability_notice_contract[0]).read_text(encoding="utf-8")
availability_block_start = dispatcher_source.index(dispatcher_availability_notice_contract[1])
availability_block_end = dispatcher_source.index("\n        }", availability_block_start)
availability_block = dispatcher_source[availability_block_start:availability_block_end]
missing = [snippet for snippet in dispatcher_availability_notice_contract[2:] if snippet not in availability_block]
if missing:
    raise SystemExit("Dispatcher availability notice contract failed: missing " + ", ".join(missing))
print("Dispatcher availability notice contract OK: unavailable and unconfirmed unit states use an accessible tonal banner.")




password_breach_contract = {
    "app/src/main/java/com/tacresq/app/security/PasswordBreachChecker.kt": (
        "https://api.pwnedpasswords.com/range/",
        'header("Add-Padding", "true")',
        "hash.substring(0, PREFIX_LENGTH)",
        "hash.substring(PREFIX_LENGTH)",
        "PasswordCheckUnavailableException()",
        "callTimeout(9, TimeUnit.SECONDS)",
        "RANGE_LINE.matchEntire(line) ?: throw PasswordCheckUnavailableException()",
        "if (lines.isEmpty()) throw PasswordCheckUnavailableException()",
        "toLongOrNull() ?: throw PasswordCheckUnavailableException()",
    ),
    "app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt": (
        "PasswordBreachChecker.isCompromised(password)",
        "if (!BuildConfig.USE_FAKE_API",
        "This password appears in known data breaches. Choose a different password.",
    ),
}
for relative_path, required_text in password_breach_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(
            f"Password breach-check contract failed for {relative_path}: missing "
            + ", ".join(missing)
        )
print("Password breach-check contract OK: live signup uses HIBP k-anonymity range checks, demo signup is unchanged, and network failures block signup.")

navigation_contract = {
    "app/src/main/java/com/tacresq/app/ui/RoleShell.kt": (
        'Role.REQUESTER -> listOf("Home", "Requests", "Messages", "Profile")',
        'Role.RESPONDER, Role.DRIVER -> listOf("Call", "History", "Messages", "Profile")',
        'Role.DISPATCHER -> listOf("Queue", "Units", "Messages", "Profile")',
        "GpsMapNavigationItem(selected, onDestinationSelected)",
    ),
    "app/src/main/java/com/tacresq/app/ui/AppRoot.kt": (
        'AppDestination.PROFILE -> "Profile"',
    ),
    "docs/NAVIGATION_REVIEW.md": (
        "Do not add a sixth tab",
        "Notifications: top-app-bar bell/action",
        "Dispatcher Profile previously displayed an Activity label",
    ),
}
for relative_path, required_text in navigation_contract.items():
    source = (ROOT / relative_path).read_text(encoding="utf-8")
    missing = [snippet for snippet in required_text if snippet not in source]
    if missing:
        raise SystemExit(
            f"Navigation information-architecture contract failed for {relative_path}: missing "
            + ", ".join(missing)
        )
print("Navigation contract OK: five destinations remain, GPS Map stays central, and dispatcher Profile label matches its content.")

requester_feedback_contract = (
    "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt",
    "error = null",
    'actionLabel = "Retry"',
    "LaunchedEffect(state.syncError)",
    "Toast.makeText(context, message, Toast.LENGTH_LONG).show()",
)
requester_feedback_source = (ROOT / requester_feedback_contract[0]).read_text(encoding="utf-8")
missing = [snippet for snippet in requester_feedback_contract[1:] if snippet not in requester_feedback_source]
if missing:
    raise SystemExit("Requester feedback hierarchy contract failed: missing " + ", ".join(missing))
print("Requester feedback contract OK: sync retry is explicit and transient errors use a one-shot toast.")


if (ROOT / "gradlew").is_file():
    required_build_files = (
        "gradlew",
        "gradlew.bat",
        "settings.gradle.kts",
        "build.gradle.kts",
        "gradle.properties",
        "app/build.gradle.kts",
        "gradle/wrapper/gradle-wrapper.jar",
        "gradle/wrapper/gradle-wrapper.properties",
        "gradle/wrapper/gradle-wrapper.jar.sha256",
    )
    missing_build_files = [
        path for path in required_build_files if not (ROOT / path).is_file()
    ]
    if missing_build_files:
        raise SystemExit(
            "Android Gradle setup is incomplete; missing:\n"
            + "\n".join(missing_build_files)
        )

    checksum_path = ROOT / "gradle/wrapper/gradle-wrapper.jar.sha256"
    expected_checksum = checksum_path.read_text(encoding="utf-8").split()[0]
    actual_checksum = hashlib.sha256(
        (ROOT / "gradle/wrapper/gradle-wrapper.jar").read_bytes()
    ).hexdigest()
    if actual_checksum != expected_checksum:
        raise SystemExit(
            "Gradle wrapper JAR checksum mismatch: "
            f"expected {expected_checksum}, got {actual_checksum}"
        )

    properties = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text(
        encoding="utf-8"
    )
    distribution_match = re.search(
        r"^distributionUrl=.*?/gradle-([0-9]+\.[0-9]+(?:\.[0-9]+)?)-bin\.zip$",
        properties,
        re.MULTILINE,
    )
    if not distribution_match:
        raise SystemExit(
            "Unexpected Gradle distribution; expected a versioned official binary distribution."
        )
    distribution_version = distribution_match.group(1)
    if tuple(int(part) for part in distribution_version.split(".")) < (9, 9, 0):
        raise SystemExit(
            f"Gradle {distribution_version} is older than the repository minimum 9.9.0."
        )
    print(
        f"Android Gradle project OK: {len(kotlin_files)} Kotlin files; "
        "wrapper files present and JAR checksum matches."
    )
else:
    print(
        f"Android source pack OK: {len(kotlin_files)} Kotlin files and required manifests present. "
        "No Gradle wrapper found, so compilation was not checked."
    )
