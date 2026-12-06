# Android notifications, profile, and GPS map UI review

Date: 2026-12-07

## Source review

Reviewed the five uploaded 720 × 1608 Android screenshots and the current `main` implementations in:

- `ui/notifications/NotificationsScreen.kt`
- `ui/AppRoot.kt`
- `ui/GpsMapScreen.kt`
- `ui/RoleShell.kt`

The older `agent/shared-map-ui-and-notification-fixes` branch was inspected for context. It is substantially behind current `main` and was not merged wholesale. The HCI redesign plan was also reviewed for its principles: preserve real operational states, role permissions, accessibility, and map-first behavior.

## Changes applied

### Notifications

- Added local search across notification title, body, and incident ID.
- Added All, Unread, Incidents, and Account filters.
- Preserved selected/push-focused notification behavior and date grouping.
- Improved notification card shape, border hierarchy, and unread emphasis.
- Added last successful sync time.
- Preserved existing 30-second refresh and realtime-hint reconciliation.
- Improved manual refresh feedback.
- When refresh fails after a successful load, retain the existing inbox and explicitly identify it as the last successfully loaded data instead of presenting it as current.

Search and filters are client-side over the currently loaded page (up to the existing 50-item inbox request). They do not imply server-wide search or pagination.

### Profile

- Replaced the long single-page settings stack with dedicated Account, Security, App settings, Privacy & account, and Safety & help subpages.
- Added a back-to-profile action and system Back handling.
- Kept existing TOTP controls, system notification permission flow, theme selection, privacy/account information dialogs, safety guidance, help guide, and sign-out confirmation.
- Avoided wrapping the existing TOTP component in an extra card.

### GPS map

- Removed the duplicate locator control from the top map header.
- Made the lower-right map control the single current-location action; it requests permission when needed and obtains a fresh one-time fix when allowed.
- Retained the incident and field-unit centering controls.
- Kept map lifecycle, permission handling, coordinate validation, and camera behavior unchanged.

## Regression coverage

Extended `tools/test_android_notifications_contract.py` to assert search/filter availability, sync feedback, stale-data messaging, profile subpages/back behavior, and the single map-side locator-control arrangement.

## Verification still required

The repository CI must compile debug and release variants and run the Android source/contract tests on the resulting commit. Manual device checks are still needed for search/filter behavior, profile back navigation, notification refresh during connectivity loss, and GPS map control placement across requester, dispatcher, responder, and driver roles.

No Supabase schema, RPC, RLS, storage, Render, or production data changes were made.
