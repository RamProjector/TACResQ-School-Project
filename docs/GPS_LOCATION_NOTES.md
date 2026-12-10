# TACResQ device location: implementation basis

This note records the platform requirements and source references behind TACResQ's requester, map-preview, and responder location flows. It is not a substitute for a production privacy review or Play Console declaration.

## Location source semantics and unsupported values

The current persisted/API `location_source` contract is `gps`, `manual`, or `none`:

- `gps` is a **legacy wire-category name** for a coordinate returned by Android's device-location service. In the current Android client that service is Google's Fused Location Provider. It does not prove that the coordinate came exclusively from satellite GNSS; fused positioning may use multiple available signals, and approximate permission may produce a broad result.
- `manual` means the requester selected a map pin. It must not carry device-reported accuracy.
- `none` means no coordinates were supplied and all coordinate-specific metadata is absent.

Values outside that contract (for example, `network_provider`) are unsupported and must be rejected rather than guessed or silently remapped. The contract is enforced by the Supabase create/edit RPCs and database constraint, with matching validation in the Laravel REST route. The Android app deliberately sends the existing `gps` value for a non-manual device fix to remain compatible with deployed schema and RPC signatures.

Do not add a `location_provider` field or claim a named provider from a Fused Location Provider result: the app does not receive a reliable, exclusive underlying-provider identity. If the contract is ever renamed to `device`, treat it as a versioned, backward-compatible integration change across the incidents constraint, create and edit RPCs, Laravel validation, Android request/model mapping, admin display, and regression tests. Existing `gps` rows and older clients must remain readable during the transition. Do not apply that migration until all consumers are reviewed and the deployment sequence is approved.

## Product behavior

- A requester initiates location access by tapping Android's system Location Button; TACResQ does not start location collection at screen-open or in the background.
- The app requests a single current fix with a bounded wait and rejects invalid/stale results. It does not fall back to `lastLocation`.
- The fix is previewed with its reported accuracy and capture time, then sent only with the requester's explicit SOS confirmation.
- If location permission is denied, system Location is disabled, or no current fix arrives, the SOS can still be sent without coordinates. Any landmark note is explicit. The server never substitutes `0,0`, a cached point, or an assumed location.
- The location is attached to the incident and visible only to the requester, dispatcher, and assigned unit under the existing incident authorization. No continuous requester track is created.

The wireframe street map deliberately keeps its fixed sample/demo marker; it does not read device GPS or follow the requester. The live device fix is used only by the separate SOS submission flow. Also, a client-reported coordinate is not tamper-proof proof of physical presence: device settings, poor signal, mock-location tools, or a modified client can make it inaccurate. Dispatch should treat its age/accuracy as supporting information and verify critical details with the requester; this school prototype is not suitable as the sole basis for real emergency response.

## Platform implementation

The AndroidX Compose entry point is `androidx.core.locationbutton.compose.LocationButton`, with the `SharePreciseLocation` preset. The manifest declares coarse location, fine location with `android:usesPermissionFlags="onlyForLocationButton"`, and `android.permission.USE_LOCATION_BUTTON`. The current AndroidX artifact is `1.0.0-alpha01`; it automatically falls back to a standard permission prompt on Android 16 and lower. Because the artifact is alpha, verify the latest release/API before a production build.

After the user grants access through the button, the app calls Google Play services `FusedLocationProviderClient.getCurrentLocation(CurrentLocationRequest, CancellationToken)`. The request uses high accuracy, permission-level granularity, `setMaxUpdateAgeMillis(0)`, and a 15-second duration. The app adds an 18-second cancellation deadline and a monotonic-age check; `null`, stale, invalid, or unavailable results are handled explicitly.

Google Play's policy preview says apps targeting Android 17 / API 37+ that need precise location only for one-time user-initiated actions must use the Android Location Button, with `onlyForLocationButton`. The policy page states an effective date of January 27, 2027. Check the live policy and library release before release because both the policy preview and the library may change.

## GPS Map one-time location preview

The GPS Map offers a user-initiated **Locate me** action for any signed-in role. It requests approximate location permission if needed, obtains one fresh fix, centers the map, and shows a device-only marker with the available accuracy estimate. The fix is held only in screen memory and is never uploaded by this map action. The user must tap again to refresh; opening the map does not trigger location collection, and no continuous tracking is started. Denial, disabled location services, timeout, invalid fix, and unavailable results are shown without hiding confirmed incident pins.

This map preview is separate from the requester's Location Button flow and the responder's explicitly consented foreground sharing workflow. The dispatcher GPS Map requests the existing dispatcher-only `api_active_responder_locations` RPC while the map is open and refreshes it every 15 seconds. The server limits the response to points received within the previous two minutes using server-generated `received_at` (legacy rows with no receipt timestamp fall back to `recorded_at`). Android separately evaluates the device capture timestamp `recorded_at`: under 30 seconds is Fresh, up to two minutes is Aging, and older captures are Stale. A point accepted recently by the server is therefore not automatically presented as a fresh device fix; a delayed or clock-skewed capture remains visibly old. Dispatchers can use **Show active units** to frame those reports. The fake/debug backend intentionally returns no unit GPS points, so it never invents locations. This is still foreground/consent-based reporting, not background or guaranteed real-time tracking. Physical-device and live-backend behavior remain unverified.

## Responder foreground sharing (separate from requester one-time GPS)

When an assigned responder chooses **Share location & start**, the app explains that approximate device location is shared with authorized dispatch for that incident. Android asks for `ACCESS_COARSE_LOCATION` at that action; the tracking request explicitly uses coarse granularity and balanced-power priority, with a nominal 12-second interval and 20-meter minimum movement. It does not use the fine permission reserved for the one-time Location Button flow. Dispatch receives fixes through the direct Supabase `api_record_location_v3` RPC; each write carries a stable client event UUID, and the server checks that the caller has an active responder/driver profile under a profile lock, verifies the incident assignment and both `en_route` states, validates coordinate/timestamp bounds, and enforces the 8-second minimum interval. Duplicate retries return the original location row. Render is not on the responder GPS write path. A responder may start without sharing.

When the responder starts sharing from the visible Android app after consent, the foreground service owns the fused-location callback and persistent notification. The service is designed to continue its explicit, user-visible sharing session when the app screen is no longer visible or the task is removed; it is not an always-on or silently started background tracker. The service periodically rechecks the signed-in user and that user's own assignment, and stops on a terminal/non-en-route assignment, authorization loss, withdrawn location/notification permission, disabled location settings, explicit stop, or unexpected service failure. Callback collection is unregistered when the service session ends. A no-fix is surfaced without sending a stale position. On transient network failure, the app stores one encrypted latest-fix record in the Keystore-backed session DataStore; each newer fresh fix replaces the older unsent one. The foreground service keeps attempting fresh fixes, so connectivity recovery sends the next fresh point rather than replaying a historical GPS trail. The cache is cleared after an accepted write, explicit stop, assignment completion, or sign-out. Returning to the app does not silently restart a stopped session: the responder must explicitly resume sharing. This source-pack implementation has not yet been built or tested on a device; verify platform behavior, battery impact, Android lifecycle/OEM behavior, and current Play policy before any operational or production use.


### Foreground-service launch and notification-permission boundary

The Android manifest declares the `location` foreground-service type and its normal permission, and the service calls `ServiceCompat.startForeground()` with `FOREGROUND_SERVICE_TYPE_LOCATION` on Android 10+. The app starts this service from the responder's visible, user-initiated action after coarse location permission has been granted. This visible-activity launch matters on Android 14+ because location is a while-in-use permission; a background-start attempt can fail even when a permission check reports it granted.

**TACResQ currently applies a stricter notification-permission gate than Android requires.** `ResponderLocationTrackingService.hasRequiredPermissions()` requires both coarse location and `POST_NOTIFICATIONS` on Android 13+, and the service stops if either is missing or later withdrawn. Android's notification-permission guidance explicitly says that an app does not need `POST_NOTIFICATIONS` to launch a foreground service; it must still supply the foreground notification. If notification permission is denied, the foreground-service notification is not shown in the notification drawer, but Android still exposes the running foreground service in its system Task Manager.

This is a deliberate product-policy choice in the current source, not a platform prerequisite. It favors a visible notification-drawer indicator and its Stop action over allowing location sharing when notification permission is denied. Do not remove this gate casually: if the product later chooses to allow sharing without notification permission, first provide an equally clear in-app active-sharing indicator and an accessible stop action, explain the reduced notification visibility before consent, and verify behavior on supported Android versions. The foreground notification itself must still be supplied to the system.

The service is non-sticky and the app does not request `ACCESS_BACKGROUND_LOCATION`. Keep service start tied to the visible responder action; do not add boot-time or silent restart behavior as a workaround. A device/OEM may still terminate the process or service, so the app's resume flow and explicit status messaging remain necessary.


## Official sources

- Android Developers, [Notification runtime permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission) — confirms `POST_NOTIFICATIONS` is not required to launch a foreground service and explains where its notification appears when denied.
- Android Developers, [Foreground service types are required](https://developer.android.com/about/versions/14/changes/fgs-types-required) — location foreground-service manifest and runtime prerequisites.
- Android Developers, [Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) — visible-activity and while-in-use location restrictions.
- Android Developers, [Request session-based location access with the location button](https://developer.android.com/guide/topics/permissions/private-alternatives/location-button) — use cases, manifest permissions, Compose example, and Android 16-and-lower fallback.
- Android Developers, [Core Locationbutton release notes](https://developer.android.com/jetpack/androidx/releases/core-locationbutton) — artifact coordinates and `1.0.0-alpha01` status.
- Android Developers, [Compose `LocationButton` API reference](https://developer.android.com/reference/kotlin/androidx/core/locationbutton/compose/LocationButton.composable) — `onPermissionResult`, `onError`, `onRequestPermissions`, preset text, and remote/local rendering behavior.
- Google Play services, [CurrentLocationRequest.Builder](https://developers.google.com/android/reference/com/google/android/gms/location/CurrentLocationRequest.Builder) — duration, maximum update age, granularity, and priority.
- Google Play services, [FusedLocationProviderClient](https://developers.google.com/android/reference/com/google/android/gms/location/FusedLocationProviderClient) — one-shot `getCurrentLocation`, cancellation, null-on-timeout, and permission behavior.
- Google Play, [Permissions and APIs that Access Sensitive Information — location permissions](https://support.google.com/googleplay/android-developer/answer/16909972) — minimum-scope rules, Android 17 location-button policy, and stated effective date.
