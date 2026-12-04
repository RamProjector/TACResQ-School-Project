# Persistent notifications — implementation and release boundary

## Current implementation

PostgreSQL `public.user_notifications` is the durable source of truth for the Android notification inbox. Notifications are created by database triggers in the same transaction as the corresponding pending request creation, assignment, status-log, requester-edit, or cancellation event where applicable.

The Android client reads the inbox through authenticated, caller-scoped RPCs. It does not query the private notification table directly. The list is bounded (1–100; Android requests 50), and supports loading, refresh, empty/error/retry states, unread/read presentation, mark-read, and role-scoped incident/conversation navigation.

## Event families

- `incident_request_created`: one generic emergency-arrival alert for every active dispatcher when a new pending request is inserted. It is emitted before any field-unit assignment.
- `incident_assigned`: assignment notifications for the requester and assigned field units.
- `incident_status_changed`: meaningful status changes for the requester and assigned team, excluding the actor.
- `incident_message`: incident conversation activity.
- `incident_request_updated`: pending requester edit/location-correction alert for dispatchers.
- `incident_cancelled`: pending requester cancellation alert for dispatchers.

Initial pending and assignment status logs are skipped where a dedicated assignment event already exists, avoiding duplicate alerts. Requester-edit and cancellation alerts are generic and do not copy coordinates, phone numbers, narrative descriptions, or edit payloads into notification text.

## Access-control design

- `user_notifications` has RLS enabled and no direct table privileges for `anon` or `authenticated`.
- Private SECURITY DEFINER trigger functions pin `search_path = pg_catalog` and use fully qualified table references.
- `api_my_notifications` derives the recipient from `auth.uid()` → `profiles.auth_user_id`; the client cannot select another recipient.
- `api_my_notification` performs caller-scoped lookup for a push tap. A notification ID is not an authorization grant.
- `api_mark_notification_read` updates only a row owned by the caller and returns the same not-found result for missing and non-owned IDs.
- The Realtime Broadcast topic is private and profile-scoped. Its payload contains only notification ID and event type. Android treats it as a refresh hint and reloads through the authenticated inbox RPC; it does not trust broadcast content as notification data.
- Android checks the intended recipient profile against the currently restored authenticated session before displaying an FCM push. Push tap routing returns through the authenticated inbox and caller-scoped notification lookup.

## Delivery and reliability boundaries

The repository contains a trusted Laravel FCM HTTP v1 sender, a server-only delivery queue/attempt ledger, bounded claims and leases, retry backoff, invalid-token handling, Android token lifecycle coordination, and an FCM receiving service. These code paths are implemented in source and covered by contracts; that is not evidence that Firebase credentials, the scheduled worker, or physical-device delivery are configured and operating in production.

Realtime is an optimization, not durable delivery. Android retains a 30-second authenticated inbox refresh fallback. The listener now accepts new-request, assignment, status, message, requester-edit, and requester-cancellation event hints. A successful initial join or reconnect also triggers an authoritative inbox refresh because events emitted while disconnected are not assumed to be replayed.

FCM is a supplemental prompt, not proof that the recipient saw, read, accepted, or acted on an emergency update. The inbox remains authoritative.

## App-wide Realtime monitoring and per-device FCM fallback

The Android primary listener is owned by `EmergencyNotificationService`, not by the Notifications screen. For authenticated dispatchers and responder/driver sessions whose duty status is not off duty, the app starts a foreground service while the authenticated activity is visible. The service owns the existing private profile-scoped Realtime channel, refreshes the caller-scoped inbox RPC after a join/reconnect hint, and runs a 30-second background reconciliation loop while active. The visible inbox also refreshes while open. The service uses a persistent shared notification-ID dedupe set to process only newly discovered unread notifications, including IDs that become visible out of commit order. On first monitor startup it avoids replaying routine inbox history but still alerts on unread `incident_request_created` events for dispatchers and unread `incident_assigned` events for field units through the shared `NotificationAlertPublisher`. The Notifications screen remains an inbox and may refresh while visible, but leaving it no longer stops the dispatcher/field-unit Realtime listener. Requesters retain screen-scoped Realtime; their notification behavior is unchanged.

The service uses Android's `specialUse` foreground-service type with a declared emergency-monitoring subtype. This is a platform declaration, not a guarantee of Google Play approval; the release owner must validate the use case against current Play foreground-service policy and test Android 14+ behavior on physical devices. The service is not started in demo/non-Supabase builds and stops when the authenticated account is no longer a dispatcher or an eligible on-duty responder/driver.

The app acknowledges a notification only after the shared publisher confirms that this installation has already displayed or successfully posted that notification. Field-unit acknowledgement RPC calls verify the authenticated profile, active account, responder/driver role, on-duty state, notification ownership, and ownership of the submitted registered FCM token. Dispatchers do not acknowledge this field-unit-only fallback gate. The database stores only a SHA-256 token hash in `notification_realtime_acknowledgements`; client roles cannot read the ledger.

The FCM claim RPC now waits at least 20 seconds after notification creation and excludes only the notification/token pairs acknowledged by Realtime. This is per installation: an acknowledgement from one device does not suppress fallback to another device. Both transports use the same notification ID for Android-side deduplication. This is at-least-once delivery with client-side duplicate suppression, not exactly-once delivery or proof that a person saw the alert.

**Operational limitation:** the repository's FCM queue sender still requires an approved automatic invocation mechanism. The existing Render Free Web Service does not run the dispatcher automatically, and the legacy `tacresq-notify` Edge Function is a separate direct-send path whose external callers must be audited before it is disabled. Therefore the fallback gate is implemented in code and migration source, but production FCM fallback execution is not established by these commits.

## Validation

CI includes source contracts for Android inbox behavior, notification Realtime authorization/fallback, FCM server delivery boundaries, token lifecycle/account switching, requester edit/cancellation notification policy, and notification action feedback. PostgreSQL migration replay includes notification RPC security and FCM delivery queue tests. These checks must be inspected on the current PR head before claiming success.

Source contracts and disposable PostgreSQL replay do not prove live Supabase Realtime authorization, Firebase credential validity, scheduled worker execution, FCM receipt, Android OEM background behavior, or visual acceptance on a physical device.

## Remaining release gates

1. Confirm Supabase migration ordering and replay against the intended project before any production migration.
2. Verify private Realtime authorization and reconnect behavior in an isolated Supabase staging project.
3. Configure and validate Firebase Android app registration and trusted server credentials without exposing secrets to the client.
4. Verify the scheduled FCM worker/cron execution, lease recovery, retry behavior, and delivery telemetry in staging.
5. Test account switching, notification permission denial, push receipt, notification tap, logout, and reconnect on supported physical Android devices.
6. Decide whether dispatcher web notifications are needed; do not expose all users' notification records to the dispatcher dashboard by default.

## Deployment boundary

No live Supabase migration, Render deployment/configuration change, Firebase credential installation, production token registration, or production notification was performed by this review. Do not apply migrations, enable scheduled delivery, or deploy until the release gates and explicit authorization are satisfied.


## Dispatcher cancellation-alert navigation review (2026-11-20)

The dispatcher notification tap path was reviewed against the actual Android and Laravel code. The current implementation already supports the normal cancellation path: a push tap is resolved through the caller-scoped notification lookup, Android routes to the dispatcher queue, and the dispatcher-only `GET /incidents` collection includes terminal statuses in its bounded snapshot. The dispatcher screen renders resolved/cancelled incidents in a separate, read-only `Closed incidents` section, while active progress and assignment controls remain in their own sections. This separation is intentional: a cancelled SOS must remain inspectable as history and must not re-enter the pending queue.

A new source contract pins the dispatcher notification focus state, inclusion of terminal records in the dispatcher snapshot, the separate closed-history rendering, the status indicator and assignment audit history, and the absence of assignment/progress/chat actions from the closed-history card. The existing CI step for `tools/test_dispatcher_active_incident_filter.py` already runs this expanded contract.

### Known bounded-history limitation

The dispatcher collection is capped at 100 incidents, while the closed-history UI shows the latest five by **request date**, not closure time. A notification older than the 100-record snapshot can still be found in the caller's notification inbox, but its incident may not be present in the currently loaded dispatcher collection. In that case the UI fails closed with an unavailable-target message. A future improvement would be an ID-scoped, dispatcher-authorized incident-detail RPC so a legitimate older notification can open its exact incident without widening the list query. Do not bypass this bound by loading an unbounded incident collection.

Research basis: OWASP recommends validating authorization for every object request and specifically testing IDs surfaced through notification links, rather than trusting the fact that a user has authenticated or can supply an identifier. See [OWASP Authorization Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html) and [OWASP REST Assessment Cheat Sheet — Broken Object Level Authorization](https://cheatsheetseries.owasp.org/cheatsheets/REST_Assessment_Cheat_Sheet.html).


## Historical dispatcher notification target review (2026-11-20)

A valid dispatcher alert may refer to an incident older than the bounded 100-record dispatcher list. Current Android focus resolution searches the loaded list; if the incident is absent, it shows an unavailable-target message rather than bypassing authorization. This is safe but can strand a legitimate historical alert. The researched follow-up is an ID-scoped, dispatcher-only, read-only incident lookup that leaves the bounded queue intact. The full authorization matrix, transport considerations, and implementation gates are documented in [RESEARCH_DISPATCHER_HISTORICAL_INCIDENT_LOOKUP.md](RESEARCH_DISPATCHER_HISTORICAL_INCIDENT_LOOKUP.md).

## Legacy direct-send Edge Function boundary (2026-11-22)

The connected Supabase project also has an active `tacresq-notify` Edge Function. Its deployed source has been recovered into `supabase/functions/tacresq-notify/index.ts` for review. It validates a Supabase bearer token, performs manual role/incident checks with a service-role client, and sends directly to FCM. It does **not** use the persistent notification delivery queue or its attempt ledger, lease, and retry workflow.

The canonical repository delivery path remains the Laravel `FcmNotificationDispatcher` plus the database-backed FCM delivery queue. Do not add new app or web callers to `tacresq-notify`, and do not enable both paths for the same event family: doing so can create duplicate pushes and bypass the canonical delivery ledger.

The Edge Function has no explicit request-body size limit, per-account/per-incident send rate limit, or idempotency key. Its caller checks do not prove that a request corresponds to a unique database event. It remains deployed only pending a production caller/scheduler audit; disabling or deleting it requires confirming that no external workflow depends on it.

The source mirror and documentation update do not deploy, disable, or reconfigure the live function. No Firebase credentials, notification records, or production delivery settings were changed.

### Repository caller audit (2026-11-22)

A repository-wide code search on the default branch found no tracked source reference to the Edge Function slug `tacresq-notify`, and no `incident_assigned` caller payload wired to that function. The tracked Android notification flow instead uses the persistent inbox/realtime refresh path, while the documented server delivery implementation is the Laravel queue dispatcher.

This is evidence that there is no obvious in-repository caller in the searched branch; it is **not** proof that the deployed function is unused. Supabase Dashboard invocations, external schedulers, manually configured webhooks, older installed clients, and third-party workflows are outside GitHub source search. Before disabling the function, inspect its invocation logs over a representative operating period and reconcile each caller with the current Android, web, and Laravel release versions. If no external caller is found, schedule retirement as a separate reviewed change rather than silently deleting the function.

### Push-delivery activation status clarification (2026-11-22)

The Laravel queue sender is the canonical **implemented code path**, but it must not be described as an active automatic delivery service yet. The current connected Supabase project does not have `pg_cron` or `pg_net` installed, and its database therefore has no configured Supabase Cron job to invoke the signed Render dispatch endpoint. The Render web service itself starts the web server; its startup command does not run the FCM worker. The signed endpoint and operator guide are implementation only until the scheduler is explicitly configured and verified.

Accordingly, the current operational guarantee is the authenticated persistent in-app inbox, subject to normal service availability. Automatic FCM queue processing, provider acceptance, and physical-device receipt remain **unverified**. Do not tell users that push notifications are reliably active, and do not use FCM as the sole emergency-alert channel. The legacy `tacresq-notify` Edge Function remains active, but no in-repository or Supabase database-Cron caller was identified in the inspected sources; external/manual callers have not been ruled out.


## Unread emergency recovery pagination

The foreground monitor uses the separate authenticated-only `api_my_unread_notifications_page` RPC. It returns only the caller's unread notification rows and uses a composite `(created_at, id)` keyset cursor with a maximum page size of 100. The existing inbox RPC and its UI contract remain unchanged.

Each monitoring sweep starts at the newest unread row and walks every page. The cursor is deliberately not persisted between sweeps: transactions can commit out of order, so a later sweep must revisit the newest page to discover late commits. Displayed notification IDs remain the deduplication source. On first install, historical unread rows are marked as existing (except the immediate dispatcher-request and field-assignment alerts); the baseline flag is written only after the complete unread scan succeeds. A failed or malformed page leaves the baseline unset and is retried on the next Realtime or 30-second reconciliation.
