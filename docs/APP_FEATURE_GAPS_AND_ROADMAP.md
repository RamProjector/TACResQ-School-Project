# TACResQ app gaps and implementation roadmap

**Reviewed:** 2026-11-13
**Scope:** Android app and its supporting backend/database behavior. This roadmap records implemented software behavior and separates CI evidence from live/device release gates.

## What already exists

TACResQ already has a useful foundation that should be extended rather than replaced. Requesters can submit an SOS and see an active-incident status card. The requester screen refreshes incident state at an eight-second interval while it is started. Status labels distinguish awaiting dispatch, responder assigned, en route, on scene, transport, resolved, and cancelled. The SOS workflow also has local pending-request reconciliation and a deliberate retry path for an uncertain submission; this is not general offline synchronization. See [`RequesterScreen.kt`](../app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt), [`AppConfig.kt`](../app/src/main/java/com/tacresq/app/AppConfig.kt), and [`Models.kt`](../app/src/main/java/com/tacresq/app/data/model/Models.kt).

The database has persistent in-app notifications. Its assignment triggers create a “Response unit assigned” notification for the requester, and later status changes create in-app alerts for incident participants. The Android inbox reads and marks these records as read, refreshing every 30 seconds while that screen is active. FCM client registration and a trusted HTTP v1 sender are now implemented, with `fcm_delivery_attempts` providing retry-safe server bookkeeping; Render worker execution and physical-device delivery remain unverified. See [`NotificationsScreen.kt`](../app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt), [`FCM_SETUP.md`](FCM_SETUP.md), and [`20261105030000_fcm_delivery_attempts.sql`](../supabase/migrations/20261105030000_fcm_delivery_attempts.sql).

The repository now implements safe offline requester recovery: encrypted local form drafts and a last-confirmed incident-status cache. This is intentionally not general offline write synchronization: an unconfirmed SOS must never be presented as received by dispatch, and a second SOS must not be created blindly. In-app route preview is opt-in in Android builds. The backend integration exists, but a successful real provider route response and end-to-end device navigation have not been established in the reviewed handoff. See [`README.md`](../README.md), [`AppConfig.kt`](../app/src/main/java/com/tacresq/app/AppConfig.kt), and [`CURRENT_TASK.md`](../CURRENT_TASK.md).

## Prioritized gaps

### 1. Validate requester and responder push alerts

**Implemented baseline.** Requesters and field responders can review persistent assignment/status notifications in the in-app inbox. Android associates FCM tokens with the signed-in account, refreshes rotated tokens, registers a replacement before removing the previous token, and revokes the association on sign-out. The trusted sender uses persisted notification events and retry-safe delivery bookkeeping. Push payloads use generic alert text and a notification ID; authorized incident details are fetched after the user opens TACResQ.

On Android 13 and later, the app now explains the optional assignment/status alerts before showing the system permission prompt, remembers that this explanation was shown, and links to Android notification settings from the inbox. The inbox remains available if push display is disabled. Token synchronization stays independent of display permission so token rotation can still reach the server while notifications are off.[2] [3]

**Remaining gate.** Render worker execution and physical-device foreground, background, closed-app, permission-denied, permission-restored, token-rotation, and sign-out behavior still need operational validation. An in-app inbox remains the durable place to review alerts; push should prompt a return to the app, not replace that record or become a second source of truth.

**Acceptance criteria before calling this complete:** an assigned requester and each intended responder receive one appropriate push when the app is backgrounded; opening the push leads to the correct incident after server-side authorization; duplicate database events do not produce repeated alerts; expired tokens are removed or disabled; sign-out stops account-specific delivery; denied notification permission leaves the inbox/status screen functional; a user who later enables permission in Android settings receives alerts after returning to the app; no credential or sensitive location appears in the client, push payload, or logs; delivery failures remain visible to operators and do not erase the persistent in-app notification.

### 2. Make requester behavior resilient to weak or missing connectivity

**Status.** Safe local recovery is implemented: requester drafts remain encrypted and owner-scoped; the separate last-confirmed status cache stores only incident ID, type, and status, expires after 24 hours, and is removed on sign-out. Cached status is shown as read-only; create, edit, cancel, and incident-message actions require a successful server refresh. General offline write synchronization remains intentionally out of scope for dispatch-critical SOS operations. It is unsafe to silently queue an SOS for later submission if the user has moved, circumstances changed, or they believe help has already been dispatched.

**Implemented baseline.** Show the last successful sync time and a distinct stale-status message; preserve uncertain SOS reconciliation and the explicit retry path; never say “SOS sent” until server confirmation; never auto-submit a stale SOS in the background. The status snapshot allowlists only its ID/type/status fields, uses encrypted storage, and has a 24-hour expiry plus sign-out deletion. Kotlin unit tests cover the allowlist mapping, cache-age boundary, and action-policy predicate; an isolated Android instrumentation test covers encrypted DataStore round-trip, owner isolation, and logout deletion. CI compiles instrumented tests but does not run them on an emulator in the current workflow; CI also runs supplemental source-contract checks.

If later research establishes a safe background-sync use case, use durable constrained work for deferrable synchronization, with idempotency keys and server reconciliation. Android recommends a local source of truth for offline-first reads and describes WorkManager as persistent work that can retry under constraints; its run time remains subject to system scheduling. Therefore WorkManager should not be represented as guaranteed immediate emergency delivery.[4] [5]

**Remaining acceptance criteria:** execute the Android DataStore/Keystore instrumentation test on an emulator and add direct persisted-cache expiry-deletion coverage; verify airplane-mode, timeout-after-server-commit, process restart, sign-out, and retry races with executable behavior tests; confirm stale location is labeled with its capture time and accuracy; distinguish backend rejection from timeout. Cached status must remain non-actionable until refreshed from the server. Automatic background submission remains a separate safety review and is not implemented.

### 3. Validate route preview and provide a safe fallback

**Status.** The responder/driver GPS map now exposes a local route-preview action when the provider disclosure confirms that a verified offline Valhalla package is installed. When the package is missing, the incident card offers a direct path to the offline map/routing package installer. The preview action uses the phone's fresh GPS fix and embedded Valhalla; it does not send route coordinates to the online provider. External Maps remains a separate, user-invoked action. The optional online routing path remains separately configured and disabled by default. A pinned offline-package build workflow and opt-in publisher are committed, but the first artifact has not yet been verified and no production package has been published. No physical-device route calculation or production package availability has yet been verified.

**Remaining validation.** Test with synthetic assigned incidents and test accounts on supported Android devices. Verify route geometry, distance, duration, malformed/empty responses, native-engine initialization, package integrity, timeouts, location permission denial, disabled GPS, stale incident destinations, cancellation during location capture, and route selection changes. Confirm that the route is drawn on MapLibre and that failed routing shows no route/ETA. Test live navigation separately because it also starts the visible location-sharing foreground service and must preserve the provider-specific disclosure. Do not present a preview as turn-by-turn guidance or a guaranteed ETA; road passability, flooding, closures, traffic, and emergency-vehicle access are not verified.

**Acceptance criteria before calling this complete:** a verified local package is installed; a synthetic assigned incident produces a usable route on a physical device; invalid or failed responses show a truthful unavailable state; stale or missing origins/destinations are rejected; route geometry is rendered correctly; external Maps remains an explicit user choice; no real responder location is used for provider smoke tests.

### 4. Establish a controlled device and release-readiness test pass

**Gap.** CI builds and source contracts are valuable but cannot establish physical GPS accuracy, permission behavior, device notification delivery, background/relaunch handling, poor-network behavior, or live-backend behavior. The project scope already warns against treating these as verified by CI alone.

**Recommended implementation.** Add a repeatable QA matrix for at least one supported Android 13+ phone and the app's minimum supported OS range. Cover fresh install, notification permission allow/deny, foreground/background/resume, location permission approximate/precise/denied, location disabled, weak/no network, token refresh, sign-out, and requester-to-dispatcher-to-responder test flow. Use synthetic accounts and locations; do not create or expose real emergency incidents. Record app version, OS/device, backend environment, expected result, observed result, and defects. Automate stable permission/state cases with instrumented tests where practical; reserve real-device runs for GPS, OEM background behavior, notification presentation, and network conditions. Android's testing guidance distinguishes local unit and device/instrumented testing, supporting a layered validation plan rather than relying on a single build check.[7]

**Acceptance criteria before release:** every critical journey has a deterministic automated regression test where feasible; a documented test record covers notification permission and background behavior on a real device; SOS success is checked against backend confirmation; route failure/fallback and GPS-unavailable cases are exercised; all unresolved high-risk findings are explicitly accepted or fixed; no test uses real operational responder data.

## Suggested implementation order

Implement and review these as separate, end-to-end changes rather than a combined app-wide refactor. Start with the push-notification delivery path because persistent in-app notification events already exist. In parallel, strengthen offline SOS draft/confirmation states without silently queueing dispatch-critical submissions. Validate routing independently before changing its build flag. Keep a device test matrix as a release gate across all three features. The app must continue to state that it assists emergency coordination and does not guarantee a response or replace local emergency services.

## References

[1]: https://firebase.google.com/docs/cloud-messaging/server-environment "Firebase Cloud Messaging server environment"
[2]: https://firebase.google.com/docs/cloud-messaging/android/get-started "Get started with Firebase Cloud Messaging in Android apps"
[3]: https://developer.android.com/develop/ui/compose/notifications/notification-permission "Android notification runtime permission"
[4]: https://developer.android.com/topic/architecture/data-layer/offline-first "Build an offline-first app"
[5]: https://developer.android.com/develop/background-work/background-tasks/persistent "Android persistent background work and task scheduling"
[6]: https://apidocs.geoapify.com/docs/routing/ "Geoapify Routing API documentation"
[7]: https://developer.android.com/training/testing "Test your app on Android"
