## 2026-12-12 — Correct offline OSM source provenance (PR #422)

- Continued review while the long-running package build was in progress and found a provenance defect: build metadata always named the input PBF hash as a Geofabrik Philippines extract, even when the Geofabrik endpoint failed and the Eastern Visayas (PH-08) fallback was actually used.
- Corrected the build script to record the actual OSM source name, source URL, PBF SHA-256, and source snapshot. The source URL is explicitly initialized to Geofabrik and replaced only when the fallback is selected. Removed the misleading Geofabrik-specific hash key.
- Added a regression contract that prevents reintroducing the inaccurate source label. Commits: `e3019973b342915d14ef6ab4eb046c35566b2315` and `7e96deed6a239e7473e1ca3fc59fb8d3b799d4af`.
- This changes the branch head and will retrigger the package build and CI; results from the earlier head cannot validate these latest changes. The earlier head had all application CI, Android debug/release, migration replay, CodeQL, QA, RPC, profile, and frontend checks passing. The offline package job had reached its artifact-build step but had not yet completed.
- No production publishing, migration application, deployment, or live data change was performed. Wait for exact latest-head checks and inspect the actual PMTiles, Valhalla graph, route smoke-test, manifest, and uploaded artifacts before treating the package as ready.

---

## 2026-12-12 — Add Maven rate-limit recovery to offline package build (PR #422)

- The Microsoft APT feed workaround succeeded: package dependencies installed. The primary Geofabrik Philippines extract endpoint was unreachable, but the existing Eastern Visayas regional extract fallback downloaded successfully and supplied the Tacloban source data.
- The package build then stopped while Maven Central returned HTTP 429 resolving the pinned Protomaps Spotless plugin. No PMTiles/Valhalla artifacts were produced by that attempt.
- Added bounded Maven retry/backoff (up to five attempts, with the Wagon retry handler enabled) to `tools/build_tacloban_offline_package.sh`, plus a source contract verifying the retry bound and delay. This preserves the pinned dependency/build; it does not skip Maven or any package validation.
- Commits: `2a5bd4f0bbb47b172ea37943181ca0bb6a1aa482` (retry implementation) and `dae964045644367c3798977e6384e82a1f4b4c9b` (regression test). The prior APT feed repair and z3–z15 contracts remain in the same PR.
- The previous exact-head TACResQ CI, Android debug/release, clean migration replay, Laravel integration, Admin browser acceptance, web/Android CodeQL, repository guardrails, QA, RPC grants, and profile verification all passed. The offline package build failed only at Maven dependency resolution.
- Next action: inspect the new exact-head CI and offline package workflow. Confirm that the Maven retry resolves the 429, then continue through PMTiles verification, Valhalla graph build, synthetic route smoke test, and artifact upload. No production publish/migration or device-routing success is claimed.

---

## 2026-12-12 — Repair offline package workflow dependency setup (PR #422)

- The exact-head offline package build failed before compilation during `apt-get update`: the hosted Ubuntu runner's third-party `packages.microsoft.com` feed returned HTTP 403, which caused apt to abort even though the required Ubuntu package indexes were available.
- Updated `.github/workflows/build-tacloban-offline-package.yml` to temporarily disable only source-list files that reference the failing Microsoft feed before updating/installing Ubuntu dependencies. Added a static regression contract for this behavior.
- Retained the z3–z15 build-script regression contract added earlier. Changes are on the existing PR #422 branch; no duplicate PR was created.
- Fix commits: `e62be8ff9da5ff26f036b637ca4a4186dd55c52e` (workflow) and `77cf5ced92da2182934328ad2b7b5d61e64c8e7d` (regression test). Exact-head workflows have been retriggered and must be checked before merge.
- No production migration, Supabase bucket creation, artifact publication, deployment, or live data/configuration change was performed. Physical-device routing remains unverified.
- Next action: inspect the retried package-build log first, then exact-head TACResQ CI, security, QA, RPC, frontend, and profile-contract results. Fix any real failures; do not merge while required checks are pending or failing.

---

## 2026-12-12 — Continue offline routing package integrity work (PR #422)

- Continued on the existing coherent PR [#422](https://github.com/RamProjector/TACResQ-School-Project/pull/422), branch `fix/offline-package-pmtiles-zoom`; do not create a duplicate routing/package PR.
- Reviewed the package build workflow, package builder, manifest validation, Android installation/checksum logic, Valhalla engine fingerprinting, incident-scoped provider disclosure, and GPS map installation/navigation guards.
- Added a regression contract to `tools/test_offline_map_package_builder.py` requiring the actual build script to generate PMTiles and the MapLibre style with the verified clipped zoom range z3–z15. This protects against the earlier mismatch where the build configuration could advertise z0 while the clipped tile set begins at z3.
- Latest change commit: `2a83b0517b0e594103ad653eef6f4de7b29725fb`. PR head is mergeable and targets `main`.
- Exact-head GitHub Actions runs were queued after this change: offline package build, TACResQ CI, frontend review, quality assurance, security, RPC grant contract, and read-only profile verification. No result for this exact head is claimed yet.
- Earlier head checks had Android debug/release, frontend review, QA, security, RPC grants, and TACResQ CI passing; the separate offline package build was still running. Re-check every required workflow on the latest head before merge.
- No production Supabase migration, bucket creation, artifact publication, live data/configuration change, or deployment was performed. The offline storage migration remains pending explicit production approval. Physical-device package installation and routing remain unverified.
- Next action: wait for the exact-head package build and CI, diagnose and repair any failures, then re-check mergeability and required checks. Do not publish to production or merge while required checks are pending or failing.

---

## 2026-12-10 — Enable phone-local Valhalla route preview

- Restored TACResQ's intended routing architecture: Android phone GPS supplies the origin, embedded Valhalla calculates the road route locally, and MapLibre renders the route. Render/Laravel OSRM or Geoapify is an optional, separately disclosed online fallback only; it is not the primary engine.
- Commit `f652c9c648cab95ba3e0503bbd083295ede5611a` removed the GPS screen's routing UI gate, exposed the offline route-preview action, added the offline package installer action, and corrected the live-navigation disclosure for local versus external routing.
- Commit `452ad5c9ae7216d68f959941f694d1b4957f4bc9` restricts route preview to a responder/driver with an active assigned incident and a valid destination. External Maps remains a separate user-invoked action.
- The Android provider still requires a verified installed offline package before it exposes local route preview. A missing package opens the installer; this does not mean the route graph is already available.
- Production Supabase project `kttguamhznoflzagfutr` currently has no `tacresq-map-packages` bucket or offline map objects. Migration `20261210120000_tacresq_offline_map_package_storage.sql` is repository-only and absent from the hosted migration ledger; it remains pending explicit production approval.
- A pinned package-build workflow (`.github/workflows/build-tacloban-offline-package.yml`) and manifest validator/publisher are now committed. The first artifact build is running; no generated package has yet been verified or published. Production `tacresq-map-packages` and `tacloban/manifest.json` remain absent; the non-destructive storage migration is still pending explicit production approval.
- `ROUTE_PREVIEW_ENABLED=false` controls only the optional Laravel online fallback; it does not disable the local Valhalla provider. Do not provision OCI or expose an OSRM endpoint for the primary route path.
- Physical-device route calculation, package installation, route progression, and production package availability remain unverified. Do not call routing operational until these checks pass.

---

## 2026-12-10 — Responder location delivery/recovery and Admin Settings verification

### Implemented on `main`

- Added private Supabase Realtime responder-location broadcasts through `location_logs`. Events contain incident/responder/log metadata only; coordinates remain available only through the existing authorized active-location RPC.
- Added Android location-hint handling on the existing notification Realtime transport. Dispatcher screens coalesce hints, re-fetch the protected active-responder-location RPC, and retain the existing polling fallback.
- Added an idempotent responder-location v3 RPC path with a client event UUID, authenticated responder ownership checks, active assignment/en-route validation, coordinate/timestamp bounds, and the existing server-side write throttle. The v2 writer remains for compatibility.
- Added an encrypted latest-fix cache. Newer fresh fixes replace older unsent fixes; stale GPS history is not replayed. Cache clearing remains tied to accepted writes, explicit stop, assignment completion, and sign-out.
- Added validated-network recovery to the foreground tracking flow. When Android's default network regains validated internet, it requests a new coarse fix with a zero-age cache limit, including for a stationary responder. The network callback is unregistered when the tracking flow is cancelled.
- A server 422 throttle response whose message indicates the 8-second limit is retried once after 8.5 seconds using the same event UUID.
- Added CI steps for both responder-location Realtime and offline-recovery contract tests.
- Added an on-device route progress tracker and wired its snapshots into the active responder navigation session. It reports along-route/remaining distance and next maneuver, rejects stale or inaccurate fixes, flags off-route fixes without advancing progress, and prevents backward progress from GPS jitter. A replacement route or destination resets the tracker. Unit and source-contract coverage were added; exact-head CI is still required.
- The Admin Settings refinement from commit `8877872` remains in place. The Settings navigation/composition regression contract now checks the flattened workspace structure and runs in CI.

### Validation on current `main`

- TACResQ CI run `48463843368`: all jobs passed, including source checks, Android debug/release builds, Admin frontend build and real-browser acceptance, Laravel/dashboard integration, and clean PostgreSQL migration replay.
- RPC grant contract run `48463843349`: passed.
- Quality assurance run `48463843488`: prototype screen/activity capture and local-stack stress smoke test passed.
- Security run `48463843321`: CodeQL Web/GitHub Actions, CodeQL Android, and repository security guardrails passed.
- The responder-location Realtime and offline-recovery contract tests passed in source checks.

### Production and device-test boundary

- Migrations `20261210022300_responder_location_realtime_broadcast.sql` and `20261210060000_responder_location_idempotency_outbox.sql` are committed and replay successfully on clean PostgreSQL, but have **not** been applied to the production Supabase project. Do not deploy them without explicit approval.
- Physical-device verification is still required for network loss/recovery while stationary, GPS disabled/enabled transitions, app foreground/background transitions, multiple assigned responders, dispatcher freshness, and actual route progression.
- The latest-fix cache is not a historical breadcrumb queue. It intentionally requests a fresh current fix after network recovery rather than replaying old coordinates.
- Embedded Android Valhalla, local-first provider selection, package verification/installation, MapLibre route rendering, and the responder/driver route-preview UI are implemented in source. The UI requires a verified local package and directs users to the installer when none is installed. A pinned package-build workflow and opt-in publisher are committed; the first artifact build is being validated. Production Storage still has no offline-package bucket or published artifacts, and the migration remains pending explicit approval; device routing remains unverified.

### Next implementation sequence

1. Run the responder network-recovery and location-sharing paths on physical Android devices; verify fresh location reports after network recovery and confirm stop/revocation behavior.
2. Build a pinned Tacloban OSM extract and deterministic package pipeline that produces the PMTiles map archive, Valhalla tile graph, required support data, license/attribution files, and versioned manifest with SHA-256 and size metadata. Validate the Android repository's 50 MiB object limit before publishing; do not silently split or omit graph data.
3. Add a reviewed package publisher that uploads immutable versioned artifacts and updates the manifest last, using a server-side secret only. The Android client remains read-only and must never receive upload credentials.
4. After explicit production approval, apply migration `20261210120000_tacresq_offline_map_package_storage.sql`, verify the private GET-only path-scoped policy and bucket inventory, then publish the package and confirm downloads with active mobile roles while listing and client writes remain denied.
5. Install the package on supported devices and validate Valhalla initialization, route geometry, MapLibre rendering, live rerouting, app lifecycle, cancellation, GPS/permission failures, and external-provider disclosure. Keep the optional online fallback disabled unless separately approved and tested.

---

## 2026-12-08 — Replace deletion requests with retained-data soft deletion

- Supersedes the requester-submitted account-deletion request/review workflow described in the earlier 2026-12-08 entries below. TACResQ no longer exposes a requester submission, withdrawal, approval/rejection queue, or public deletion-request portal.
- The intended operation is a terminal soft-delete status on `profiles.account_status`. An authorized Admin performs the action through the existing account-lifecycle controls, with reason validation, typed `DELETE` confirmation, current-status compare-and-set, active-assignment protection, and the existing AAL2/TOTP plus recent WebAuthn step-up boundary.
- The transition records `deleted_at`, `deleted_by`, and `deletion_reason`, and appends an immutable lifecycle audit event. It does not delete the Auth identity, profile, incidents, assignments, chat, location history, media, notifications, FCM/SOS records, or audit history.
- Deleted accounts are terminal in this workflow. Existing current-account-active guards deny normal protected TACResQ reads and writes for every non-active account status. The Auth identity itself is retained; the implementation does not claim provider-level Auth deletion or immediate token revocation. The separate legacy Laravel Sanctum user store has no cross-provider identity mapping and is not changed by this Supabase profile transition.
- Removed the request migration, public request portal, Admin request queue, Android submission/status/withdrawal API, request-specific tests, and obsolete callable inventory entries. Replaced them with a forward soft-delete migration, Admin directory controls, retained-data security documentation, and source/browser contracts.
- Migration remains repository-only. No production migration, live account status change, Auth identity deletion, production data cleanup, or deployment was performed. Exact-head CI and clean migration replay are still required before this PR can be considered validated.

---

## 2026-12-07 — Android Profile Security Material 3 refinement

- Base: latest `main`; branch: `agent/android-profile-security-workspace`; PR #416 targets `main`.
- Refined Profile → Security with Material 3 theme shape tokens, tonal color roles, and clearer backend capability labels. “Available” means the configured backend supports the operation; it does not claim a password or authenticator is already configured.
- Password form now uses theme shape tokens and persistent inline guidance for the eight-character minimum and confirmation field.
- Authenticator enabled, disabled, and incomplete-setup states use distinct Material 3 tonal status chips. The temporary setup key is presented on a dedicated tonal surface.
- Existing password session/MFA checks and TOTP enrollment, verified-factor, pending-factor cancellation, and disable safeguards remain unchanged.
- Device-security inventory and device-management controls remain intentionally excluded. Notification settings remain under Profile → App settings.
- The prior exact head `6af2adf404609282cadb91ba6cfb4a1cd8079a4b` passed its Android debug/release builds, JVM tests, lint, CodeQL, source contracts, local migration replay, integration, and QA checks. The Material 3 follow-up commits require a fresh CI run; emulator/physical-device acceptance remains unverified.
- No production migration, Auth configuration, Edge Function, secret, Render configuration, or live data was changed.

---
## 2026-12-07 — Correlate Android password sign-in with trusted Auth session

- Base revision: current `main` at `b247f02172f33b5b6ee08109924f2c4c29550978`.
- Review branch: `agent/android-login-session-correlation`.
- Implementation: `SupabaseBridge::signInWithPassword()` now attaches `actor_auth_user_id` and `auth_session_id` to the successful Android password-grant audit row only when the Supabase Auth response includes a valid user UUID and the returned token's `sub` matches that user with a valid `session_id`. The existing metadata-only logger persists the request-scoped references. No extra Auth request, email lookup, token persistence, or client-supplied identity is introduced.
- Rejected attempts, malformed/missing session claims, and mismatched token subjects remain unattributed. Historical API-operation rows are not backfilled. This applies only to new Android password sign-ins through Render; Admin web direct Supabase Auth and other direct Auth operations remain separate sources.
- Regression coverage: successful actor/session attribution, mismatched-subject non-attribution, static ordering/source contracts, and metadata-only field restrictions.
- Updated `docs/security/authentication-event-collection-boundaries.md`, `docs/admin-portal-technical-status.md`, Section 183 of the master plan, and the Admin IPS skill reference.
- Live read-only evidence on 2026-12-07: 45 API-operation rows (41 successful and 4 rejected sign-ins), all with trace IDs but no actor/session IDs; 76 app-action rows all with actor/session/trace; 64 incident-status rows (62 with session/trace); 14 assignment rows all with session/trace; zero device-security events, zero Auth Postgres mirror rows, zero FCM delivery attempts, and 112 incident-only notification records. Only `tacresq-notify` and `tacresq-incident-chat-download` are deployed; no device verifier.
- Last-24-hour Supabase unified logs: 2,081 Edge requests, zero HTTP 5xx, 19 HTTP 403 `bad_jwt` responses on `/auth/v1/user`, and 8 HTTP 401 responses on notification/FCM RPC paths. Four PostgREST 42501 permission denials target authenticated-only functions; live ACL checks confirm authenticated EXECUTE is granted and anon EXECUTE is not. Do not widen grants for invalid/missing-token calls. Two management-API SQL errors were outside the PostgREST app path.
- No production schema, migration, Auth setting, Edge Function, secret, Render configuration, or live data changed.
- PR #414 is open: https://github.com/RamProjector/TACResQ-School-Project/pull/414. The first exact-head Source checks run caught one static-contract wording mismatch (the source says “Never use the submitted email”); the contract was corrected in commit `836b4d5`. CI has restarted for that exact head. Admin frontend build, Frontend Review, and read-only profile verification have passed on the preceding head; final merge readiness is still pending.
- Next action: complete all exact-head CI and review PR #414; fix any further failures before considering merge. Then continue the backend design for normalized IDS/IPS records and security-alert fan-out. Do not implement role-discrepancy detection until the role-eligibility policy is explicitly defined.

---

## 2026-12-07 — Restore the dedicated Admin Security workspace

- Restored **Security** as a top-level Admin route on the existing Admin feature PR. It now owns the signed-in administrator's password, TOTP on/off, current MFA/factor status, backup-authenticator, WebAuthn passkey, and read-only Auth-session controls.
- Moved those account-protection components out of Settings; Settings now contains only browser-local workspace and accessibility preferences. Legacy `adminPage=settings&adminSettings=security` links resolve to Security.
- Added a Security workspace composition and regression coverage for route resolution, navigation, account-protection placement, current-account session inventory, and the browser flow. Preserved the separate Device Security registry retirement; System Logs remains the scoped investigation surface.
- Existing Supabase MFA/AAL2 enforcement, sole-factor protection, factor-inventory checks, global sign-out, and protected session RPC are reused without changing backend authorization or database schema. No production Auth settings, sessions, data, migrations, Render configuration, or deployment were changed.
- Validation status on PR #401 head `b0ffac3b562207bbf6c897dff9db316ec0d1a9ea`: Admin frontend type-check and production build passed; the real Playwright Admin portal smoke test passed, including Security page controls, read-only session inventory, TOTP-off/AAL1 access, and Settings separation; Admin-specific source contracts (workspace alignment, directory pagination, Settings navigation, auth recovery, TOTP, session inventory, navigation focus) passed; repository security guardrails and web CodeQL passed. The broad Source checks job still has unrelated pre-existing app-contract failures (requester active/edit/cancel, responder-location SQL, GPS accessibility/fullscreen/detail sheet/role presentation, notification lifecycle, public incident reference, website visual foundation). Android debug/release validation also fails its GPS map local-location source contract. These are not Security-page failures. Migration replay, RPC grant contract, stress smoke test, and remaining CodeQL checks were still running at last inspection. PR remains open and must not be merged until required checks are green. Live production Auth-factor/session behavior and a real administrator login remain unverified.

---

## 2026-12-07 — Settings and account-security follow-up (PR #401)

- Continued only on PR [#401](https://github.com/RamProjector/TACResQ-School-Project/pull/401), branch `feat/authentication-ui-hardening-uiverse`; all implementation commits remain consolidated there.
- Added opt-in show/hide controls to all three Settings → Sign-in & security password-change fields. Each control has a field-specific accessible name, pressed state, and keyboard focus styling; visibility returns to hidden after a successful password update. Password length checks, current-password verification, and the direct Supabase Auth update call are unchanged.
- Associated the new-password policy hint with both new-password fields and disabled capitalization, autocorrection, and spellcheck transformations on all password inputs, including while revealed.
- Hardened TOTP retry behavior: a failed enrollment or disable verification clears the one-time code and returns focus to the code field. The TOTP enrollment/disable flow, pending-factor safeguards, AAL2 confirmation, and global sign-out behavior remain unchanged.
- Applied the same retry handling to backup-authenticator enrollment and factor removal: failed verification clears the one-time code and restores focus to the relevant field, without weakening the verified-factor retention guard.
- Distinguished a failed backup-code challenge from a successful factor verification followed by an AAL2-read failure; the latter now refreshes the factor inventory and reports the true partial-success state instead of claiming the code was invalid.
- Hardened passkey removal retries: failed TOTP verification clears the one-time code and restores focus to the still-open confirmation field; stale factor-inventory branches close the obsolete prompt without attempting to focus an unmounted field. The code field now references its instructions, and long passkey labels wrap safely on narrow screens.
- Corrected responsive sidebar focus handling: opening the mobile drawer focuses its visible close button; resizing to desktop restores focus to the visible desktop sidebar control; desktop navigation no longer returns focus to the hidden mobile trigger; and browser history changes focus the main workspace instead of a hidden control. Added regression assertions for each breakpoint/navigation path.
- Continued through the Admin sign-in and recovery screens: credential fields and password-visibility/recovery controls are now locked while Supabase Auth requests are in flight, preventing the displayed values from changing while an earlier snapshot is being submitted. Password inputs disable capitalization/autocorrection/spellcheck, and both recovery password fields reference the visible 12–72 character policy hint. Enumeration-safe recovery responses and Auth calls are unchanged.
- Corrected WebAuthn configuration error recognition to include Supabase's documented `mfa_web_authn_enroll_not_enabled` and `mfa_web_authn_verify_not_enabled` codes while retaining the previous aliases. Added contract assertions. Source: Supabase Auth error-code reference (WebAuthn disabled codes).
- Reviewed the Backup & recovery evidence register and prevented its six draft fields from changing while an append-only evidence submission is in flight, avoiding accidental loss of edits entered after the submitted snapshot. Added visible keyboard focus and disabled-state styling plus a dedicated regression contract. Evidence recording rules, validation, pagination, and CSV export behavior are unchanged.
- Reviewed the Incident attachments inventory and gave its upload, deletion, and download pagination controls semantic navigation landmarks; the warning breakdown is now a named group, and the inventory exposes combined loading state to assistive technology. Added a dedicated accessibility regression contract. Data queries and read-only behavior are unchanged.
- Updated static regression contracts for the password visibility controls and failed-TOTP retry behavior.
- Corrected the cross-tab preference conflict guidance: it now directs an operator to reload to consume another tab's saved preferences, rather than promising a discard action that the current UI does not provide. Added a regression assertion for the recovery instruction.
- The current task explicitly defers full CI/build/browser/security check review until the implementation pass is further along. These latest commits have not yet been validated by those checks; do not describe them as passing.
- No Supabase schema/data, Auth project settings, migrations, Render configuration, Edge Functions, or production deployment were changed. No merge was performed.

---

## 2026-12-07 — Consolidate Admin reporting into Overview (PR #401)

- Removed Analytics & reports as a separate Admin navigation section and removed its standalone page rendering. Legacy `adminPage=analytics` URLs resolve to Overview.
- Moved the existing 7/30/90-day reporting selector and CSV export into Overview. The same protected `api_admin_analytics_summary` RPC remains the data source; no database objects, migrations, grants, or production settings changed.
- Added three different visualizations from returned aggregate data: daily area/line trend, current request-status doughnut (including any unclassified remainder), and average-versus-median first-assignment comparison bars. Retained a daily-values table alternative.
- Updated browser coverage and source contracts for the new Overview chart experience and removed stale assertions that required the separate Analytics page. Exact-head browser/build/CI validation is still required.
- Uiverse research used its Analytics overview and Revenue chart originals plus chart-type guidance as layout references; TACResQ's charcoal/sage/coral tokens remain authoritative, and no seeded Uiverse data is reused. References: https://www.uiverse.tech/screen/o-analytics-overview, https://www.uiverse.tech/component/o-revenue-chart, and https://uiverse.io/blog/animating-data-visualizations-an-expert-guide.
- No merge, production migration, Render configuration change, or deployment was performed.

---

## 2026-12-07 — Continue Admin screen-by-screen refinements (PR #401)

- Continue only on PR [#401](https://github.com/RamProjector/TACResQ-School-Project/pull/401), branch `feat/authentication-ui-hardening-uiverse`. Do not create a parallel PR or merge without explicit instruction.
- The Device Security page is retired. The current primary navigation is Overview, Users & roles, System logs, and Settings; period-scoped request charts are consolidated into Overview. Personal account protection remains under Settings → Sign-in & security.
- Settings regression coverage and the operator guide now match the current navigation. Overview uses a separate unfiltered total-account count, refreshes its snapshot and reporting data, displays the period-scoped request charts, and provides direct shortcuts to Users and System Logs. Workspace/accessibility preferences are browser-local; password/MFA/WebAuthn controls use Supabase Auth.
- Keep IDS/IPS source coverage truthful: do not fabricate seven-field audit records, role-eligibility decisions, security alerts, or notification delivery. Backend writers/policies remain separate reviewed scope.
- Exact-head workflow status before this follow-up: read-only profile verification, Frontend Review, QA, Security, and RPC grant contract succeeded; TACResQ CI was still in progress. Recheck all workflows on the newest commit.
- No production database changes, migrations, Auth settings, Edge Function deployments, Render configuration, or deployments are authorized by this UI follow-up.

---

## 2026-12-07 — Retire the separate Device Security page (PR #401)

- Removed Device Security from the Admin primary navigation, route allowlist, and rendered page. A stale `?adminPage=security` route now falls back to Overview.
- Deleted the unused `AdminDeviceSecurity.tsx` page component and its page-specific stylesheet; removed the obsolete page styles from `AdminConsole.css`.
- Kept personal account protection (TOTP, backup authenticators, WebAuthn, and current-account session controls) in Settings → Sign-in & security.
- Kept System Logs as the event-investigation surface. Device-security source records may still appear there when present; no separate device inventory/feed or device-security telemetry feature is required for this UI scope.
- Retained underlying database sources, migrations, RPCs, and native verifier code unchanged. No production schema/data, Auth settings, Edge Functions, Render configuration, or deployments were changed.
- Updated navigation, browser, account-security, and workspace regression contracts; updated the Admin technical status, master plan, and PR description.
- Latest implementation commit at this checkpoint: `be7970a1df3c32496ee9c00f7b8819bf996ee458`. Recheck exact-head CI; no merge performed.

---

## 2026-12-06 — Latest PR #401 follow-up: screen-by-screen UI refinements

- Continue only on PR [#401](https://github.com/RamProjector/TACResQ-School-Project/pull/401), branch `feat/authentication-ui-hardening-uiverse`. Keep all related work in this PR; do not create a parallel PR.
- Admin browser password sign-in remains direct Supabase Auth `signInWithPassword`. Supabase provider 429 responses receive clear wait-and-retry guidance; do not add a Laravel proxy, custom account lockout, browser countdown, or new Auth table. The Render login proxy remains Android-specific.
- Preserve the existing show/hide password controls, credential clearing after successful sign-in, account-enumeration-safe recovery, TOTP enrollment/disable flow, WebAuthn, and AAL2 checks.
- Completed screen refinements in this PR:
  - Login: accessible password visibility and provider rate-limit feedback without a client-side timer.
  - Overview: administrative snapshot wording, meaningful matching-account/log metrics, concise empty state, and custom SVG icons.
  - Analytics & reports: restore the separate, URL-addressable reporting workspace beside Overview, with period-scoped aggregates, status mix, first-assignment timing, daily trend, and CSV export.
  - Users & Roles: flattened nested activity results, shorter per-user activity controls, and removal of redundant session labels while retaining per-user logs and session drill-down.
  - System Logs: source-scoped Laravel request correlation IDs and a visible source-coverage disclosure.
  - Device Security: separate page retired; System Logs remains the investigation surface for source records when present.
  - Settings: compact navigation and flatter sections, with the promotional overview markup removed.
  - Notifications: use precise inbox empty states (“No unread items” / “No notifications recorded”) without implying security-alert coverage.
- Uiverse login-form and toggle-switch collections are interaction-pattern references only. Keep TACResQ's existing charcoal/sage/coral design tokens and accessible behavior; do not copy third-party components wholesale.
- The CodeRabbit review was COMMENTED, not formally CHANGES_REQUESTED. Its nine actionable findings were rechecked against current code; all seven inline review threads are resolved. Preserve the fixes for password-toggle semantics, MFA contrast/factor locking/focus restoration, and TOTP switch contrast/progress/accessibility.
- The Activity Log correlation correction remains: only `api_operation_logs` exposes its request-scoped Laravel correlation ID; row-local UUIDs from other sources are not cross-source links. Events missing Auth-session and W3C trace references say so explicitly.
- The Activity Log coverage note states that direct Supabase Auth and uninstrumented client activity may be absent; an empty result is not proof that no suspicious activity occurred.
- Read-only live checks during this review show `device_security_events = 0`, `user_devices = 0`, `auth.audit_log_entries = 0`, and `auth.sessions = 45`. Only `tacresq-notify` and `tacresq-incident-chat-download` are deployed; `tacresq-device-verifier` is absent. `user_notifications` contains incident event types only, with no role-discrepancy or device-security alert type. The empty security feed is therefore a missing trusted event/notification source, not just a correlation-link problem. FCM delivery attempts were also zero in the earlier snapshot recorded below.
- Read-only live DB review confirms the PDF's seven fields are not yet a normalized record: the investigation RPC exposes `event_id`/`event_type`/`occurred_at`/`auth_session_id`; raw audit sources do not all carry IP/device fields; `auth.sessions` has 45 rows with IP/user-agent while `auth.audit_log_entries` has 0; app action values are domain events, not normalized ADD/EDIT/DELETE. The Activity Log now discloses source-dependent IP/device coverage; no schema or writer was changed.
- Role-discrepancy detection is blocked by missing applicability rules: `profiles` has one role column and no eligibility marker or separate responder/driver/dispatcher profile table. The admin role RPC allowlists the existing roles, requires its privileged flow, blocks changes during active assignments, and audits successful changes, but does not define which account is eligible for each operational role. Do not invent that rule.
- No production database writes, migrations, Edge Function deployments, hosted Auth changes, Render environment changes, or production deployments were made.
- Recheck all required workflows on the newest PR head before any merge decision. Do not merge with pending, cancelled, or failing checks.
- Next tasks: finish exact-head CI; complete Settings validation and review Analytics & reports on the captured screen; then define role applicability before implementing discrepancy alerts, and design the trusted writer for the exact seven-field IDS/IPS log contract. Keep production changes gated by explicit approval.


---

## 2026-12-06 — Continue Admin IPS work in the existing latest PR #401 (baseline)

- Continue only on PR [#401](https://github.com/RamProjector/TACResQ-School-Project/pull/401), branch `feat/authentication-ui-hardening-uiverse`, based on `main`. Do not create another PR or move these changes to a different feature branch.
- The branch was compared with `main`: zero commits behind; GitHub reported it mergeable at the latest check. Existing review threads were resolved. Recheck exact-head status before any merge decision.
- Admin login/recovery/MFA/TOTP and navigation improvements remain in this PR. Uiverse login-form and toggle-switch collections are interaction references only; keep TACResQ's charcoal/sage/coral design tokens and accessible behavior.
- Admin web password sign-in remains direct Supabase Auth `signInWithPassword`; provider 429 responses receive clear retry guidance without a browser timer or custom per-account lockout. The Render `POST /api/supabase/auth/login` proxy remains Android-specific. Recovery email, refresh, sign-out, password update, and MFA/factor operations remain direct Supabase Auth.
- Activity Log correlation semantics were corrected: only `api_operation_logs` exposes its request-scoped Laravel `correlation_id`; row-local UUIDs from other sources are no longer presented as cross-source links. Event details now state when Auth-session and W3C trace references are both absent.
- Updated the Admin auth contract, Android-only Render proxy contract, direct-Supabase browser smoke tests, auth boundary documentation, technical status, and Admin IPS master plan. Corrected the Admin IPS skill's stale Section 74 reference: the current plan numbering jumps from Section 73 to Section 75; the relevant current context is now linked to Sections 76–84, 98–105, 117, 127, and 162–167.
- Read-only connected Supabase snapshot at 2026-12-06 15:29 UTC:
  - `api_operation_logs`: 43 rows; all have trace IDs, none have Auth-session or actor references.
  - `app_action_audit_logs`: 75 rows; all have actor, Auth-session, and trace references. Current action strings are `duty_status_changed` (39), `incident_message_sent` (14), and `notification_marked_read` (22).
  - `incident_status_logs`: 64 rows; 62 have Auth-session/trace references and all have actor references.
  - `incident_assignment_events`: 14 rows; all have actor/session/trace references.
  - `device_security_events`, device registry/session/challenge/integrity tables, Postgres `auth.audit_log_entries`, and `fcm_delivery_attempts`: zero rows.
  - Supabase log explorer showed 49 `auth_audit_logs` in its current query window; these are not mirrored into Postgres `auth.audit_log_entries`.
  - Persistent notifications contain incident workflow event types only; no security-discrepancy/intrusion alert type was found.
  - The deployed Edge Function inventory did not include the device-verifier function.
  - The inspected audit-source tables do not yet satisfy the exact coursework field contract `session_id, log_id, actions, description, ip_address, timestamp, device_used`; IP/device fields and normalized ADD/EDIT/DELETE action values were not established.
- No production migrations, Auth settings, Edge Functions, Render configuration, or database data were changed. No production deployment was performed.
- Latest exact-head validation snapshot: Frontend Review passed; Admin frontend TypeScript/Vite build passed; migration replay and read-only profile verification passed. Source checks, Android debug/release builds, CodeQL, RPC grant checks, and QA stress/browser capture were still running at the last observation. Do not merge while any required check is pending or failing.
- Next task order:
  1. Finish exact-head CI and resolve any failures without regressing main.
  2. Continue screen-by-screen UI and logic review in this same PR, starting with Overview and Users & Roles, then System Logs and Settings. Do not restore the separate Device Security page unless a documented requirement changes.
  3. Close the IDS/IPS coursework data-contract gap: exact seven fields, per-user/session records, and ADD/EDIT/DELETE normalization must be supported by trusted writers, not UI-only labels.
  4. Keep device-verifier telemetry and device-security alerting deferred; they are not prerequisites for the Admin UI and must not be presented as required page work without a documented criterion.
  5. Investigate FCM delivery coverage separately; zero delivery-attempt rows do not prove push delivery.
- Preserve the user's existing constraints: no unnecessary role expansion, keep the single role-per-profile model unless a reviewed requirement requires otherwise, no destructive production changes, and no merge with pending/failing checks.

---

## 2026-12-03 — Protect the Activity Log workflow and repair Admin stylesheet artifact

- Added an Activity Log regression contract covering search, category/source filters, Manila date presets, actor/target/incident filters, active-filter clearing, refresh, pagination, bounded complete CSV export, event detail expansion, sensitive-field redaction, and technical correlation searches.
- Added the contract to the existing Admin CI source-check job so it will run with the other Admin contracts.
- Removed a literal escaped-newline artifact from the end of `AdminConsole.css` that had been introduced alongside notification-center styles.
- This update does not alter Activity Log query semantics, audit data, export limits, authorization, Supabase behavior, or production services.
- Validation performed: inspected the current Activity Log implementation and confirmed the protected behaviors are present in source; verified the malformed CSS artifact existed and was removed. The Python contract has not yet been executed, and the frontend build/browser QA remain unverified until CI/runtime results are available.

---

## 2026-12-03 — Expand Admin workspace refactor and frontend CI

- Extracted the Settings workspace from `AdminConsole.tsx` into `AdminSettingsWorkspace.tsx` and moved its shared settings/page-size types into `adminSettingsTypes.ts`.
- Kept route changes, unsaved-change confirmation, browser-local persistence, page-size synchronization, reset, and save behavior in the parent console. The extracted component is presentation-only and receives controlled values and callbacks; it does not call Supabase or access browser storage.
- The extraction removes roughly 73 net lines of Settings markup from the 2,062-line console and gives the Settings page a separate component boundary without changing its existing privacy, notification, accessibility, or general-settings content.
- Added a regression contract for the component boundary, controlled callbacks, navigation semantics, and preservation of the Settings subpages.
- Added a dedicated CI job that installs the exact locked frontend dependencies with pnpm 10.18.0 and runs `pnpm build`, which includes TypeScript checking and the Vite production build.
- Source inspection confirms the new component is imported and rendered once, parent callbacks remain connected, presentation code has no Supabase/localStorage dependency, and the frontend build job is present.
- No TypeScript build or Python test execution has yet been observed for the latest head. Browser visual QA and interactive accessibility checks remain outstanding. No production deployment or database changes were made.

---

## 2026-12-03 — Make Admin regression contracts execute in CI

- Corrected both Admin workspace alignment and directory pagination contract scripts: direct Python execution now discovers and runs every `test_*` function, prints each passing check, and fails on assertion errors or an empty test set.
- The CI workflow already invokes these scripts directly, so no additional dependency or workflow change is required.
- This fixes a false-green risk where the scripts previously defined assertions but did not execute them when called with `python3`.
- Current PR #381 head at the start of this update: `191f8d2403723b71ff4b6f09f80601db9adb4159`. GitHub reported the PR open and mergeable, but no workflow runs or commit statuses were available for that head. This update has not yet been validated by a new CI run; frontend build/type-check and browser visual/accessibility QA remain unverified.

---

## 2026-12-03 — Help workspace alignment follow-up

- Extended the divider-led treatment to Help cards and normalized the Help grid spacing so it follows the same page-content rhythm.
- Added Help-card coverage to the Admin workspace alignment regression contract.
- Static source review confirms all targeted selectors are present and the updated CSS braces remain balanced. This does not replace execution of the Python tests, TypeScript build, or browser QA.
- PR #381 remains open and unmerged; current head is `b6bfa7444e9e1f08bcacdd7630ac7eab54ef600e`, 15 commits ahead and 0 behind main. GitHub currently reports `mergeable=false`; no workflow runs or status checks are available for this head.

---

## 2026-12-03 — Follow-up Admin alignment review

- Extended the shared frame to the nested Overview grid and settings subpages; Overview now has a two-column desktop layout and a single-column layout below 900px.
- Added narrow-screen wrapping for settings status values to prevent long state labels from forcing horizontal overflow.
- Added regression assertions for nested workspace layout and responsive reflow.
- Added the new workspace contract and existing directory pagination contract to the GitHub Actions CI workflow.
- Validation performed: inspected the updated source and workflow, verified the CSS brace balance, and checked the new source-contract conditions against the branch contents. GitHub still reports no workflow runs or commit statuses for the PR head; frontend build, Python execution, and browser visual QA remain unverified.
- PR #381 remains open and unmerged. Branch is 12 commits ahead of main and 0 behind at the latest comparison. No production data or deployment changes were made.

---

## 2026-12-03 — Align Admin workspaces to the Activity Log layout

- Added one responsive workspace frame shared by Overview, User Management, Security, Analytics, Activity Log, Settings, and Data & Continuity. It standardizes outer gutters, vertical rhythm, page controls, table spacing, panel edges, and keyboard-focus treatment.
- Flattened nested Settings, Analytics, Recovery, Attachment, and dependency-health content cards into simple divider-led groups while preserving their existing data and actions.
- Removed the Overview's duplicate destination shortcuts because the primary sidebar already provides the same navigation.
- Renamed repeated inner page titles to distinct section labels: Account directory and Account protection.
- Added a dedicated alignment regression contract and updated the existing navigation/security source contracts.
- Branch: `agent/admin-workspace-alignment`; PR #381.
- Validation: source changes and PR diff reviewed; GitHub reports the PR mergeable. No workflow runs or commit statuses were returned for the PR head, so automated tests, frontend build, live browser visual QA, and deployment remain unverified. No production database or service configuration was changed.

---

## 2026-12-02 — Normalize Admin panel edge spacing

- Added a shared panel inset for headings, labels, filter/search rows, settings navigation, action buttons, footnotes, and content grids.
- Replaced inconsistent fixed 14/22px edge offsets with the responsive `--admin-panel-inset` token so controls do not sit flush against panel edges at desktop or mobile widths.
- Preserved intentional button alignment within action groups and existing responsive stacking.
- Extended the Admin HCI layout contract to guard the shared inset rules.
- Validation: source and contract changes are recorded on `main`; runtime browser visual QA and local test execution are still required.

---

## 2026-12-02 — Trim redundant Admin Overview card copy

- Tightened the two Overview metric-card notes and removed the duplicate scope paragraph beneath the cards.
- Shortened the count disclosure while retaining the exact Manila-day total semantics, active directory-filter scope, integrated-source limitation, and incomplete-audit warning.
- Removed the repeated dependency-status caveat from the summary; the expandable probe-coverage section remains the detailed source of limitations.
- Removed the now-unused scope CSS and the orphaned summary-span styling.
- Added source-contract assertions for the concise copy and retained disclosure.
- Main commits: UI `9578e607ff689e1a6c599e4e5756adac637682bf`; CSS `9bd767f6ca55aec9d8cec96f0fff39038f423045` and `94c8f1f1dd30c8a57dffad5954d806df53f00b37`; regression contract `a86b78be9cd63ba47cd72f2b01954c63d5c294a9`; task record `3bc22b6081a5a1afcf5e6acb5158c73648292526`.
- Validation: GitHub source checks confirmed the duplicate copy is absent and all critical disclosures remain. The combined commit-status query returned no status entries. Local tests, web build, and browser visual QA were not run in this session.

---

## 2026-12-01 — Clarify Admin session inventory privacy guidance

- Corrected the session inventory footnote punctuation so the protected Audit History correlation guidance is a separate sentence and does not imply the visible session identifier is exposed.
- Reviewed the PR's session-metadata observation against the implementation: the MFA-gated SQL RPC uses an explicit six-column Auth-session projection and returns only session ID, created/updated/refreshed timestamps, AAL, and not-after metadata plus pagination/status semantics. It excludes IP, user-agent, factor/OAuth metadata, token counters/HMAC material, scopes, and raw Auth fields; the UI exposes only the final eight session-ID characters and links to the protected full-ID activity filter.
- Reviewed the request-ID spoofing observation: provider request IDs are taken from upstream response headers only (never the inbound caller header), syntax-validated, and malformed values rejected. Existing regression tests cover valid `sb-request-id`, valid fallback `x-request-id`, malformed upstream header rejection, and caller-supplied `X-Request-Id` not being persisted as provider correlation. No additional code change was needed for that observation.
- UI copy commit: `e1e0b51bb11eadaf67572f93fb8e71724c13f5af`.
- Exact-head workflow results are being refreshed after this commit. No production data, Supabase configuration, or Render deployment was changed.

---

## 2026-12-01 — Normalize audit detail keys before redaction

- Extended Audit History defense-in-depth redaction to normalize camelCase/PascalCase and punctuation before matching sensitive field names. This closes serializer naming variants such as `accessToken`, `refreshToken`, `privateKey`, `deviceToken`, `messageBody`, and `preciseLocation` that a snake_case-only matcher could miss.
- The renderer still omits values and reports only the count of omitted sensitive fields. It does not log or display the original key names or values.
- Updated the audit source-contract test to require normalization and the normalized filter call.
- Commits: UI `ecb9cd87ca9b535442210178175a30583477107d`; contract correction `879620aaeb16ca1917de45c8732a650e25491530` (includes earlier test update `9bd0c029fc0c0afbbf53d5e809dfdceef6ca6025`).
- Validation on the final head is pending; earlier in-flight workflow runs predate this final update and are not evidence for it.
- No production records, Supabase configuration, Edge Functions, or Render deployments were changed.

---

## 2026-12-01 — Redact sensitive fields in Admin investigation details

- Added defense-in-depth filtering to the Audit History detail renderer. Even if an upstream event source accidentally includes credential, OTP, cookie, device-token, message-body, attachment-byte, raw-payload, or precise-location keys in its JSON details, the Admin UI omits those values before rendering.
- The renderer reports only the number of omitted sensitive fields; it does not echo their names or values. Existing depth, item-count, and text-length bounds remain in place.
- Added source-contract assertions for the sensitive-key denylist and safe-entry filtering.
- Commits: UI `14d4af25a54c0db0cebc3ec9d7cd343bf2c886c7`; regression contract `8719115742ccc8402ae7b122b1016d981fcfe196`.
- Exact-head workflows have been triggered; their results are pending. No test pass is claimed for this latest change.
- No production data, audit records, Supabase configuration, or deployments were changed.

---

## 2026-12-01 — Serialize recovery evidence writes with full-history export

- The recovery evidence CSV export reads up to 2,000 rows across multiple protected pages and intentionally aborts if the reported total changes. The Add Evidence form could previously be submitted while that export was in flight, creating an avoidable concurrent append that would invalidate the export.
- The submit handler now rejects submissions while an export lock is held, and the Record Evidence button is disabled during export. The export handler also refuses to start while a submission is already in flight; the Refresh button is disabled during export so the visible register cannot be refreshed concurrently with the export.
- Added source-contract assertions for both synchronous handler guards and both disabled controls. Existing fail-closed export behavior remains in place; no partial CSV is produced.
- Commits: UI `1f462ed7d74e2e4d190c474bdd1906adcd0b8aa2`; regression contract `dd71515a46c9106382561ef87f2d2b3991725bd6`.
- Exact-head CI, Frontend Review, Security, RPC grant, QA, Render smoke, and profile verification were triggered on the latest head. Their results are pending; no passing result is claimed yet.
- No production Supabase/Render state, evidence records, backup objects, or deployments were changed.

---

## 2026-12-01 — Validate PostgreSQL backup runner behavioral coverage

- Exact code head `a43a1e729985e2ffead8ce10e8a063773773f8b3` passed all seven PR workflow groups: TACResQ CI, TACResQ Security (Android and Web/Actions CodeQL plus repository guardrails), QA, RPC grant contract, Frontend Review, read-only profile verification, and Render live smoke.
- Required Source checks passed, including the PostgreSQL runner's isolated fake-provider integration suite, both backup archive verifiers, manifest tests, static contracts, shell syntax checks, Admin portal build, and full Playwright Admin browser exercise.
- Android JVM tests, Android Lint, instrumentation-test compilation, demo-mode and Supabase-mode debug APKs, and release APK build passed. Instrumentation tests were compiled but not run on a device/emulator; release-signature verification was skipped because signing credentials were not configured.
- Clean PostgreSQL migration replay, local Supabase migration replay, Laravel/dashboard integration, Android and Web/Actions CodeQL, RPC grant contract, QA stress/prototype capture, Frontend Review, profile verification, and Render live smoke all passed.
- Android artifact `15488226676` (114,311,634 bytes; SHA-256 `2e34001f6d0263b534b0b122b0f979c24822f89273a0bcd056e95ead5d987f81`); lint report artifact `15488206379` (44,827 bytes; SHA-256 `9ee83e68a3fae010b7edaf7191000ebcf41ac3ee0db3d71b411be9f595a40199`).
- The fake age utility copies bytes and is not cryptography; no real backup, database dump, encryption, off-site upload, decryption, or restore drill occurred. No production Supabase/Render state changed.
- PR #370 remains open and unmerged. The only recorded human review remains COMMENTED (not APPROVED), with no inline review threads. Independent human security/maintainer review and hosted/device/recovery gates remain.

---
## 2026-12-01 — Fix generated provider executable shebangs in PostgreSQL runner harness

- The first behavioral CI execution exposed a fixture-construction defect: the three generated fake provider scripts had two backslashes before the first newline in their triple-quoted source, leaving a blank first line before `#!/usr/bin/env python3`. Direct execution therefore failed with `Exec format error`; the runner's intentionally suppressed version-command stderr surfaced only as an unexpected CLI version.
- Added a direct fake-Supabase CLI version smoke test and corrected all three generated fake executable prefixes so their shebang is byte zero. The Supabase stub's embedded newline/SQL literals remain escaped for the generated script.
- The previous run's other 14 failures were cascading from that one fixture defect; the offline manifest and archive verifier tests and static backup contract passed. The corrected exact-head workflow is required before considering the integration harness validated.
- Commits: direct CLI smoke test `c133f367f5b6575e4162c95a67e1a76f842f024b`; contract marker `6288180d45e08ed371dc812fa1667d0a56b7dc82`; shebang fix `11101e28e5155f1faa2ff33b88005a84f7dc3ec9`.
- No live database, encryption, S3 destination, or production data was accessed.

---
## 2026-12-01 — Expand PostgreSQL backup negative-path and archive tests

- Added database-backup harness cases for Docker daemon failure before any dump, invalid source commit before dump, and remote object metadata corruption. Standardized the role-dump failure message so every dump stage uses the same explicit diagnostic-redaction wording.
- Expanded offline PostgreSQL archive-verifier coverage for hard links, FIFOs, device members, and zero-byte dump components; each malformed archive must leave the recovery directory empty.
- The first run's static-contract failure was fixed before the expanded harness was executed. A later exact-head CI run is now queued for the expanded changes; no passing result is claimed yet.
- Commits: runner redaction `ba52a912bd4567fd7c4471e9dca84e7b4ab07ff3`; expanded archive tests `6caf2f1a4ed10460bcf54fb5f42e2bdc1c7f5769`; harness additions and static assertions are recorded in the preceding entries.
- No live database connection, dump, encryption, remote upload, or production restore occurred.

---

## 2026-12-01 — Extend PostgreSQL backup runner failure-path coverage

- Expanded the isolated database-backup harness with remote metadata corruption detection and Docker-daemon-unavailable preflight coverage. Added malformed source-commit metadata to the pre-dump rejection cases.
- The first CI run executed the existing database archive tests successfully, then caught a brittle static contract that expected a long docstring sentence without accounting for its line wrap. Corrected the contract to assert stable phrases rather than a wrapped full sentence.
- The new behavioral harness had not yet run in that failed workflow because Source checks stopped at the earlier static-contract failure. A fresh exact-head CI run is required to validate it.
- Commits: extended harness `347e0fed451877ee51d90c0c3913fabc7416cc70`; Docker fake newline correction `7680d8560312fd1cf63434225589041b40003668`; contract expansion `c290b5d31660b03b4fe1414a86ed7e83162a3e85`; static assertion correction `302bd83d23c75015c26ed4a7585fa1178e67288b`.
- No production database connection, SQL export, encryption, S3 upload, or configuration change occurred.

---

## 2026-12-01 — Add behavioral integration coverage for encrypted PostgreSQL backups

- Added `tools/test_backup_supabase_postgres_runner.py`, a subprocess harness that invokes the real database backup runner with isolated synthetic Supabase CLI, Docker, age, and S3-compatible executables.
- The harness covers all three explicit Session-pooler dump calls (roles, schema, and row data), expected COPY and managed-table exclusion flags, real manifest generation/verification, archive membership and SQL component presence, encrypted-object metadata/size/hash read-back, each dump-stage failure with connection-string redaction, invalid pooler/TLS/recipient/endpoint/prefix settings failing before database export, unexpected CLI version, failed upload, remote ciphertext tampering, and private workspace cleanup.
- The fake age utility copies bytes and is not cryptography; this validates runner orchestration and failure behavior, not real encryption or provider connectivity.
- Added the harness to required CI Source checks and extended the static backup contract to require the test, disabled-by-default workflow inputs, and source-commit validation before the first dump.
- Moved `GITHUB_SHA` format validation ahead of all database exports so invalid run metadata cannot trigger expensive plaintext dumps.
- Updated `docs/security/postgres-logical-backup-procedure.md` to explain the behavioral coverage and its limits.
- Commits: harness `8ec54e3ef2c39a8a65d14e55d560b87e3e02d10f`; CI `e02d95f0334785ecc076882add60a58f0fbc0e3f`; runner preflight `258db49691956677b28d053b2441bbd183fcb142`; static contract `7db047171b77b87a067179b360a8a6ac4ab69937`; procedure `ff1faec85e61bf9e37b4ba443638a32e5782e03e`.
- Exact-head CI must validate the new harness before calling it passing. No database connection, SQL dump, encryption, S3 upload, or production data access occurred.

---

## 2026-12-01 — Correct database backup prefix guard placement and contract matchers

- The first exact-head CI run caught that the PostgreSQL backup runner's new prefix/run metadata assignments had been removed from the early validation block while the guards remained, and that the static test searched for a substring not matching the quoted Bash variable syntax.
- Repositioned the initialization and validation together before the first `supabase db dump`, removed the later duplicate initialization, and corrected both Storage/PostgreSQL contract matchers to assert the actual quoted segment comparisons.
- The failed run was not treated as passing; the exact assertion log was inspected and the source was re-fetched before correction.
- Commits: PostgreSQL runner placement `45e1caa024818a7e3057dbe03b5db01c2fc124b9`, follow-up placement cleanup `8d680527c728bfe2ac97937d8e9b21c10fc510f5`, duplicate guard cleanup `7c82e5b6b0e630058f2afa0e02f9cda22db289f2`, run metadata cleanup `3c98c82d6e8ae3194a3c8bf537a110b8f666fca7`, Storage contract matcher `4c0ac2eb5cf49b5d1e0580e0122b54ce78f1bf8b`, PostgreSQL contract matcher `a0a60e1ec0b481aca91e002486874ef435a53fcc`.
- A fresh exact-head CI run is required. No database dump, production data, Storage copy, or remote upload occurred.

---

## 2026-12-01 — Reject empty S3 object-key segments in both backup runners

- Tightened both encrypted Storage and PostgreSQL backup runners to reject repeated separators and trailing empty path segments in configured S3 prefixes, in addition to traversal segments and unsupported characters.
- Expanded the Storage runner behavioral harness to exercise dot-dot traversal, repeated separators, and repeated trailing separators; each case must fail before Supabase Storage access or remote upload and clean up its private workspace.
- Extended both backup runner static contracts to require the empty-segment guard.
- Commits: Storage runner `25eaed25c002c19e40a1541296c51a5461c1012f`; PostgreSQL runner `75f3eeb9d117dcefb2608f948207a08c1d6f6895`; Storage behavioral tests `f7987b9c85de1cfb74d0475945957f38f719de39`; Storage contract `5d7572a22c370ccb09cf6596fdcdb91e74225b6c`; PostgreSQL contract `5e2fcc5b3d7ed481989b1d2f9c97239b6eb4d8bc`.
- Exact-head CI is required. No production backups or uploads were performed.

---

## 2026-12-01 — Apply destination namespace validation to PostgreSQL backups

- Applied the same bounded S3 object-key prefix and workflow run metadata validation to `tools/backup_supabase_postgres.sh`, before any database dump begins.
- Rejected empty, dot, dot-dot, empty, oversized, or unsupported path segments and malformed workflow run/attempt identifiers.
- Extended `tools/test_backup_runner_contract.py` so the database backup's namespace validation must precede the first `supabase db dump` call.
- Commits: database runner `4d80808009e3e64c8ed67a814e1a64e120a2a8f5`; contract `6608cde45e6981d3cd514289c0d3c623d1fb4974`.
- Exact-head CI is required. No database export, off-site upload, production DB operation, or credential use was performed.

---

## 2026-12-01 — Validate Storage backup destination namespace before export

- Hardened `tools/backup_supabase_storage.sh` so the configurable S3 object-key prefix is normalized and checked before any private Storage download. It is bounded to 128 characters, uses a conservative allowlist, and rejects empty, dot, dot-dot, and empty path segments.
- Validated the GitHub run ID and attempt before including them in the remote object key, preventing malformed workflow metadata from altering the key namespace.
- Added behavioral regression coverage for traversal-like prefixes and a static contract requiring validation to precede the Storage download.
- The behavioral test confirms unsafe prefixes fail before Storage access, remote upload, or retention of temporary workspace data.
- Commits: runner `d4231fc5e62a9627b6cd02acd58470317d4a81ce`; behavioral test `0c1af13f93177cbf909f1a8eb639bc5303c7bef2`; static contract `3469daa3ded5b7e33b47e9556454a24d121f69d5`; procedure `838121558b72b6050e88ebbc5e938388152e9652`.
- Exact-head CI is required before reporting validation. No production Storage, S3 destination, Supabase, Render, or secret configuration was accessed or changed.

---

## 2026-12-01 — Exercise the encrypted Storage backup runner with isolated provider fakes

- Added `tools/test_backup_supabase_storage_runner.py`, a subprocess integration harness that runs the real backup shell runner against isolated fake Supabase CLI, age, and AWS-compatible executables plus a temporary local object-store directory.
- The harness covers successful Storage copy/manifest/encryption-command/upload/metadata/size/hash orchestration, secret-bearing Supabase CLI failure redaction and no partial upload, tampered remote download detection, unexpected CLI version rejection, and private temporary workspace cleanup.
- Wired the behavioral harness into the required Source checks job and strengthened the existing static runner contract to require the integration test in CI.
- Documented the boundary: the fake age executable copies bytes and is not cryptography; the harness validates orchestration and failure handling only. It does not prove real provider credentials, cryptographic encryption, S3 compatibility, retention, alerting, or restore.
- Commits: harness `9171cb9476a1ba2c4f72e4a26008fa8a77aeba59`; CI `6c2772fcb39c291f3e43f01dad509147c90761ae`; static CI requirement `392b5c6ffc0125d04ce3b495bc25603cdb4f9f26`; fake provider fixture corrections `b3f7693409c599c36ac9bc73d8578cc3cb12f19a`; procedure `ff3467cea71473113455ea423af1fd351ad24389`.
- Exact-head CI is required before calling the harness validated. No production Supabase, Storage, Render, encryption, or off-site destination was accessed or changed.

---

## 2026-12-01 — Add safe offline Supabase Storage archive verification

- Added `tools/verify_storage_backup_archive.py` to complement the encrypted Storage backup runner. It accepts only the TACResQ attachment bucket, a decrypted archive, a new/empty private destination, one manifest, and regular object files under `objects/`. It rejects traversal/noncanonical paths, duplicate members, links, special files, unexpected members, insufficient disk space, and manifest/object hash mismatches; it cleans partial extraction on failure.
- Added `tools/test_verify_storage_backup_archive.py` covering valid extraction (including zero-byte objects), wrong bucket, traversal, duplicate members, symlink members, tampered object bytes, symlink archive, and non-empty destination.
- Wired the test into TACResQ CI and updated the restore procedure to require offline decryption followed by the safe verifier before copying objects into an isolated recovery bucket.
- Follow-up hardening counts the manifest in required free space, rejects noncanonical trailing-slash paths, requires empty directory entries, and rejects sparse manifest files.
- Commits: verifier `b9e180e5f9112442f71b9a4578fb7e55fbc90919`; tests `ea72d8d2be0acc6e8f4b8e44d0dfc174fb0d7b32`; CI `89044a1f0db5b2a39c50ca828fcec92dfd0674e2`; restore docs `3ba7e2a66294323bf9125b6a3593c6d8970c7b08`; archive hardening `b1277c091a1290f710025903fea17087d7e878ed`.
- Exact-head CI has not yet completed. No production data or Storage objects were downloaded, changed, or restored.

---

## 2026-12-01 — Add disabled-by-default encrypted Supabase Storage backup

- Added `.github/workflows/supabase-storage-backup.yml`, scheduled daily at 02:30 Philippines time with manual dispatch. The job is gated on `STORAGE_BACKUP_ENABLED == 'true'` and therefore remains inactive until repository secrets, destination variables, encryption-key recovery, retention, and alert ownership are configured and reviewed.
- Added `tools/backup_supabase_storage.sh`: pins Supabase CLI 3.3.0, explicitly targets project `kttguamhznoflzagfutr` and private bucket `incident-chat-attachments`, downloads recursively, creates and verifies the existing Storage object manifest, encrypts with age before off-site transfer, validates S3 metadata/size, and downloads the remote ciphertext for byte-for-byte SHA-256 verification. CLI diagnostics are redirected to a private temporary log and are not printed.
- Added `tools/test_storage_backup_runner_contract.py`; wired it into TACResQ CI along with Bash syntax validation and ShellCheck. Updated the Storage backup procedure with setup requirements, activation gates, and the Supabase CLI PAT privilege warning.
- Important limitation: the workflow uses `SUPABASE_ACCESS_TOKEN`, which is not bucket-scoped and may grant broad account access. It must remain disabled unless a dedicated, tightly controlled service identity and approved credential boundary are established. The workflow does not configure retention, verify private-key recovery, back up Auth/configuration/policies, or perform a restore drill.
- Commits: runner `5f718c1119364caccfd61317433f5bcc35a24225`; workflow `508e7eb026a7aa3077d8dbf699648d2612865dda`; runner contract `dee4ebbf49baa4c7a1064fc75d095377050debb0`; subsequent shell/workflow interpolation and metadata query fixes `e2b86d5d908c0398cc9e79ab50dfe494cd8d78bf`, `e269274cc3719bd12be1373582e70693d6237dbf`, `8661dda4269499c7ac63d0d7845bd5520a106dda`; CI integration `7ea59cedbc1b93b5b19c001142ee3063f3df2974`, `934755b31e0c776096a0484c5a1064d7ce15715e`; documentation and regression updates `14506ad0cb41f47e07a421149730eb0762937ea3`, `13b17357024cabe400303d0335b9cc2bb193002a`, `bd8862c2ba772e1ea084196059c7e8fc6cef8911`, `82baed8c1e736d363c9264993ef8555d37d845dd`.
- Exact-head CI validation is pending. No production Supabase, Storage, Render, or off-site destination was accessed or changed; no backup was run.

---

## 2026-12-01 — Close attachment telemetry and provider-ID review gaps

- Tightened the upload telemetry parser to reject blank, padded, or overlong actor names, matching the deletion and download readers. The three attachment telemetry readers also require the exact expected page length for the requested limit/offset and reported total; a short non-final page fails closed rather than risking skipped history rows.
- Added a Laravel bridge feature test proving a caller-supplied incoming `X-Request-Id` is not used as the provider request ID. Provider IDs are read only from upstream response headers and validated against the bounded identifier format. Existing Auth-session RPC projection and SQL regression checks confirm the response is restricted to the explicit session metadata allowlist.
- Implementation commits: attachment page validation `c01b0489275ad49ca863d30e8af51e9a7a82ce40`; attachment actor validation `7aa653175bf7883c499fbbddbd0872000f59a3c7`; provider-ID regression `82c0d92e96275b8a013355fd3596aa72552889d1`. Attachment source-contract additions are in `9574f681a4a3a154380d013d0ffcbd03b9a19017` and `9ef5452355ff4251c572b099e6ec15b2d4ee5545`.
- **Exact implementation/test head `82c0d92e96275b8a013355fd3596aa72552889d1`: all 9 workflow groups completed successfully.** TACResQ CI, Security, QA, RPC grant contract, Frontend Review, read-only profile verification, Render live smoke, automated code review, and Gradle dependency submission passed. The source checks, Admin browser exercise, Laravel feature tests, clean PostgreSQL migration replay, local Supabase migration replay, RPC privilege tests, Android JVM tests, Android Lint, debug APK builds, and release APK build passed.
- Validation limits: Android instrumentation tests were compiled but not executed on a physical device/emulator; release-signature verification was skipped because signing configuration was not supplied. Aggregate CodeQL was neutral while both Android and Web/GitHub Actions CodeQL analyses passed. CodeRabbit was skipped by repository policy and is not a human approval.
- No production Supabase migration, Auth setting, Edge Function, Storage operation, Render configuration, or deployment was changed. PR #370 remains open and unmerged pending independent maintainer/security review and the previously documented hosted/device rollout gates.

---

## 2026-12-01 — Reject incomplete attachment telemetry pages

- The Admin attachment workspace's three paginated telemetry readers (upload, deletion, and verified-download receipts) previously accepted a short non-final page as valid. Because the UI advances by a fixed offset, silently accepting such a page could skip rows in the next page while still displaying the reported total.
- The typed Supabase client now requires each page to contain exactly `min(limit, max(0, total_count - offset))` rows. A count/page mismatch fails closed through the existing bounded retry/error UI rather than rendering an incomplete timeline.
- Extended the existing attachment workspace source-contract test to require the exact-page-length guard and assert that all three telemetry readers (upload, deletion, download) contain it.
- Commits: client `c01b0489275ad49ca863d30e8af51e9a7a82ce40`; regression contract `9574f681a4a3a154380d013d0ffcbd03b9a19017`.
- Exact-head CI has not yet completed for these commits. No hosted Supabase migration, data, Storage object, Render setting, or production deployment was changed.

---

## 2026-12-01 — Correct and guard exact attachment byte formatting

- Follow-up inspection caught an escaped-regex typo in the new decimal-string guard: the first implementation matched a literal backslash plus `d`, not decimal digits. That caused valid byte totals to fall back to the raw `bytes` label instead of being formatted.
- Corrected the matcher to accept decimal integer strings, while retaining `BigInt` parsing and integer-only unit rounding.
- Extended the existing Admin attachment storage workspace source-contract check (already part of the repository Source checks workflow) to require the digit matcher, `BigInt`, integer rounding, and absence of floating-point `Number(value)` conversion.
- Commits: `15108e1c0c5512b5b56db75536c898ad1aa983c2` (matcher fix), `9c8a9a29be0c42eb7875239e697eb5422324caae` (contract addition), `6dceef990ef0b384fd8138515954d4eac60db166` (contract assertion correction).
- The source-contract workflow has been triggered by these commits; no test result is claimed until the exact current head completes CI. No production data, migrations, Edge Functions, or deployment settings were changed.

---

## 2026-12-01 — Preserve exact precision in Admin attachment byte totals

- Corrected the Admin incident-chat Storage workspace formatter to retain PostgreSQL bigint byte totals as decimal strings and parse them with JavaScript `BigInt`, rather than converting them to floating-point `Number`.
- Unit selection and one-decimal rounding now use integer arithmetic, including promotion at rounded unit boundaries. Values outside the supported decimal-integer format remain visibly unformatted instead of being silently coerced.
- This preserves exact source values for very large storage inventories. It does not change database serialization, Storage objects, or production configuration.
- Implementation commit: `ba676c5eb4dbe7f9183d03f353cd5083d7bb406a`. No tests/builds/lint/CI were run, per the current implementation-only direction.

---

## 2026-12-01 — Clear passkey-removal TOTP input after failed attempts

- The WebAuthn factor-removal flow now clears the one-time TOTP code after any failed removal attempt and disables the code input while that factor's removal request is in flight.
- A retry therefore requires the operator to enter a fresh code instead of leaving a potentially expired or already-used value in component state.
- The pending confirmation remains available when appropriate, and the existing bounded provider error messages are unchanged. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.

---

## 2026-12-01 — Validate WebAuthn proof response tokens

- Tightened passkey registration and step-up success handling: the Supabase Auth response must contain a non-empty string access token before the UI reports the WebAuthn ceremony as successful.
- This avoids treating a truthy but malformed provider response as verified enrollment or step-up proof. The token remains internal and is never displayed or written to audit metadata.
- No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.

---

## 2026-12-01 — Validate passkey inventory responses before enabling actions

- Added runtime validation for WebAuthn factor inventory returned by Supabase Auth before it is displayed or made actionable.
- The reader now requires an array response, valid UUID factor IDs, unique IDs, supported verified/unverified states, parseable creation/update/challenge timestamps, and valid optional friendly names.
- Malformed or ambiguous passkey inventory fails closed into the existing bounded load-error state rather than presenting potentially stale or malformed factor controls.
- This complements the before/after inventory re-reads in the removal flow. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.

---

## 2026-12-01 — Revalidate WebAuthn factor identity around removal challenge

- Hardened passkey removal to re-read Supabase Auth factor inventory before the fresh TOTP challenge and again after it succeeds.
- The selected factor must still exist as a WebAuthn factor in both reads. If it disappeared or the list changed during verification, the action stops and asks the operator to refresh instead of blindly unenrolling a stale factor ID.
- The fresh TOTP challenge remains mandatory, and this flow never targets or removes a TOTP factor.
- No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.

---

## 2026-12-01 — Clean up backup-factor enrollments that finish after navigation

- Added a mounted-state guard to the Admin MFA status component. If the Supabase TOTP enrollment request resolves after the operator has navigated away, the newly created pending factor is immediately passed to best-effort `unenroll` rather than being stored in an already-unmounted component with no teardown opportunity.
- The normal pending-factor cleanup remains in place for enrollments that completed while the view was mounted. Failed cleanup is not represented as success; the next factor inventory remains authoritative.
- This closes the race where unmount cleanup could run before the enrollment RPC returned its new factor ID. No hosted Auth settings or factor records were changed.
- No tests/builds/lint/CI were run.

---

## 2026-12-01 — Require fresh TOTP challenge before removing an Admin authenticator

- Corrected the Admin MFA factor-removal flow: it now requires a six-digit Google Authenticator code and calls Supabase `challengeAndVerify` against a currently verified TOTP factor before unenrolling the selected factor.
- The handler re-reads the TOTP factor inventory both before and after the challenge. It confirms that the target still exists, the challenge factor remains verified, and removing the target will not leave the account without a verified TOTP factor.
- When removing a verified factor while another verified factor exists, the challenge is performed against the other factor where possible. The UI clears the entered code on cancel, failure, or completion.
- The existing AAL2/TOTP session gate and last-verified-factor protection remain in place. No hosted Auth settings or factor records were changed.
- No tests/builds/lint/CI were run.

---

## 2026-12-01 — Serialize Admin TOTP factor mutations

- Added a synchronous in-flight ref guard to Admin MFA backup-factor enrollment, verification, removal, cancellation, and global sign-out. Each operation claims the guard before its first await and releases it in `finally`.
- This closes the double-submit window where React's asynchronous `busy` state update could allow two rapid clicks to start overlapping Supabase Auth mutations before the disabled UI re-rendered.
- Existing fresh AAL2/TOTP checks, factor re-reads, verified-primary protection, and provider error sanitization remain unchanged. Successful global sign-out continues to leave the current view busy while the Auth session is cleared.
- No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.

---

## 2026-12-01 — Preserve a verified backup authenticator after assurance-read failure

- Fixed the Admin MFA backup-enrollment flow so a successful `challengeAndVerify` immediately clears the pending-enrollment cleanup marker and removes the enrollment secret from component state before the follow-up assurance-level read.
- Previously, if that later read failed (or the component unmounted during it), teardown cleanup could treat an already-verified factor as pending and attempt to unenroll it. The verified factor now survives that failure path; the next explicit status refresh remains authoritative.
- The flow still requires TOTP verification and AAL2. No factor is removed by this correction, and no Supabase Auth setting or hosted project state changed.
- No tests/builds/lint/CI were run, as requested.

---

## 2026-11-27 — Advisory full local Supabase migration replay added

- Added job local-supabase-migration-compatibility to the existing .github/workflows/ci.yml rather than a new workflow file, so the PR can execute it immediately without waiting for the workflow definition to reach main.
- The job is advisory (continue-on-error), path-scoped to Supabase migrations/functions/config-plan/CI changes, and manually dispatchable. It installs Supabase CLI 3.4.0 through the SHA-pinned supabase/setup-cli action, creates/validates the local config on a fresh runner, starts the local Supabase stack, runs supabase db reset --local, and always stops the stack with --no-backup.
- It receives no Supabase secrets, never links a project, uses no remote commands, disables CLI telemetry, and redacts generated local JWT/key output from startup logs. Existing PostgreSQL 16/17 replay and required CI gates remain intact.
- Removed the standalone workflow prototype and folded its job into existing CI; the PR's existing CI definition now owns execution.
- Documentation: extended docs/QA_LOCAL_SUPABASE_CLI_COMPATIBILITY_SPIKE.md with the implementation and trigger rationale.
- **Validation status:** PR #370 head was 5bb0116ea22454d45076dd125cef43309d3237d1 at the last check; all six existing workflow groups were queued/in progress. The new advisory job result is not yet known. No successful local-stack replay is claimed.
- **Next:** inspect the exact-head workflow jobs and local Supabase startup/migration logs; fix configuration or migration incompatibilities without weakening existing checks. Then add the isolated two-user JWT auth.uid()/session_id probe only after Stage A passes.
- **Safety:** no hosted Supabase command, production migration, Edge Function deployment, Auth setting, secret, Render configuration, production data, deployment, session revocation, account suspension, or merge occurred.

---

## 2026-11-27 — Local Supabase CLI compatibility spike and exact-head CI recheck

- **Exact-head CI:** At 4ebe120bfa7bb02a7655f7f686bfe3c5aeabaa3e, all six PR workflow groups completed successfully: TACResQ CI (source, Android debug/release, clean PostgreSQL migration replay, Laravel/dashboard integration), RPC grant contract, Security (repository guardrails and CodeQL Android/Web/Actions), QA, Frontend Review, and read-only profile verification. The combined-status endpoint had no legacy status entries; workflow-run/job records are the evidence. This does not prove hosted migration state, manual Admin UI acceptance, or device-verifier JWT propagation.
- **CLI research:** Official Supabase release notes show CLI 3.4.0 (released 2026-11-24) as a GA release supporting JSONC config and supabase config validate; current visible v3.5 and v4 releases are prereleases. Proposed reproducible initial pin is exactly 3.4.0 with supabase/setup-cli@v3 and explicit version: 3.4.0; do not float to latest/beta/next.
- **Config:** Repository has no supabase/config.toml or supabase/config.jsonc. Use a single canonical CLI-generated/validated config.jsonc; no guessed ports, remote mappings, project link, hosted URL, or production secrets. CLI v3 local-by-default behavior does not replace loopback/project-ref guards.
- **Documentation:** Added docs/QA_LOCAL_SUPABASE_CLI_COMPATIBILITY_SPIKE.md with release evidence, pin decision, safety rules, Stage A sequence, and official references.
- **No runtime proof yet:** No local Supabase CLI/Docker runtime is exposed through the repository connector, and the full migration set has not been tested against the actual local Supabase stack. No config/workflow or temporary probe was added in this documentation-only step.
- **Next:** Implement isolated Stage A config/CI spike on PR #370 using CLI 3.4.0; run full local stack/migration reset; capture sanitized failures; only then add the two-user JWT auth.uid()/session_id propagation proof. Keep the lane advisory initially and do not implement trusted device challenge writes until the proof passes.
- **Safety:** No hosted Supabase command, SQL, migration, Edge Function deployment, Auth setting, secret, Render configuration, production data, deployment, session revocation, account suspension, or merge occurred.

---

## Admin protected session inventory — 2026-11-27

- **Research/spec:** `docs/security/admin-session-inventory-and-event-correlation-implementation-spec.md` (commit `0dadf6b`). It records live schema/ACL evidence, Supabase session timeout semantics, the active Admin MFA guard, identifier boundaries, and the supported session-revocation limits.
- **Implementation:** added `supabase/migrations/20261127020000_admin_session_inventory_read_rpc.sql` (commit `da8cc5a`) with a read-only SECURITY DEFINER, keyset-paginated session reader. It calls `private.tacresq_require_admin_mfa()`, resolves the target Auth UUID from `profiles.auth_user_id`, and returns only session ID, created/updated/refreshed timestamps, AAL, and not-after metadata. It does not return IP, user-agent, factor ID, OAuth metadata, token counters, refresh-token HMAC, scopes, or raw Auth records. Rows are labeled `record_present` / `not_evaluated`, not active.
- **Web client:** added typed RPC contract and response validation in `backend/web/src/lib/supabase.ts` (commit `a6ac32e`, UUID validation refinement `c52cf6c`).
- **UI:** added `AdminAccountSessions.tsx` and responsive CSS; exposed the read-only inventory in expanded Admin account details (commits `a058964`, `600d28f`, `960eaab`). Added stale-request cancellation on unmount (`f940e0d`).
- **Tests:** added `tools/test_admin_session_inventory_contract.py` and `tools/test_admin_session_inventory_ui_contract.py` (commits `3cd9e05`, `5ec27d7`, `bc51ea5`, `1715547`).
- **Design limits:** no selective session revocation is exposed. Supabase Admin sign-out requires a valid target-user JWT; an Auth session row ID is not that JWT. Do not delete `auth.sessions` rows or substitute account-wide global sign-out for a selected session. The UI explicitly remains read-only.
- **Deployment:** no live migration, Auth setting, RLS/grant, data, Render config, or deployment changed. The SQL migration is staged in the PR branch only.
- **Validation:** exact-head workflow runs were queued at earlier intermediate commits. Recheck the latest branch head after this task update; clean PostgreSQL replay, web build, and static contract results are not yet confirmed.

---

## Admin session and security-event correlation investigation — 2026-11-27

- **User-reported issue:** Admin Sessions and Security Alerts do not correlate and appear nonfunctional; requested error-log inspection.
- **Source trace:** `backend/web/src/pages/AdminConsole.tsx` loads a five-event authentication preview through `getAdminInvestigationEventsPage`; `public.api_admin_list_investigation_events` reads `auth.audit_log_entries` but does not query `auth.sessions`, `public.device_sessions`, `public.device_security_events`, or `public.api_operation_logs`. The source allowlist also excludes the latter two relations.
- **Correlation defect:** `app_action_audit_logs.correlation_id` is a row-local `gen_random_uuid()` default. The trigger does not propagate a trusted request identifier, so it cannot correlate a committed action with Auth, API, device, or session events.
- **Read-only live Supabase snapshot (2026-11-27):** `auth.sessions` 15 rows; `auth.audit_log_entries` 0; `user_devices` 0; `device_sessions` 0; `device_security_events` 0; `device_integrity_checks` 0; `api_operation_logs` 0; `app_action_audit_logs` 0. Counts are point-in-time only.
- **Provider log evidence:** The 24-hour unified Auth log stream contained 12 audit entries (six `token_refreshed`, six `token_revoked`) grouped into six provider request IDs. The current Admin RPC reads the empty database relation rather than the external/unified log stream. This is consistent with Auth Audit Log Postgres persistence being disabled, but the Dashboard setting has not been inspected and must not be changed without approval.
- **Error-log inspection:** No Postgres error/fatal/warning, Auth error/fatal/warning, or matching Edge Function error entries were returned in the inspected 24-hour Supabase window. Render returned no TACResQ app logs, HTTP 5xx request logs, or matching service failure/deploy events in the inspected eight-hour window. This is bounded evidence, not a system-wide no-error claim.
- **Documentation:** Added canonical master-plan Section 74, covering evidence, identifier semantics, root causes, privacy boundaries, implementation gates, and validation. Commit: `327c33aa3461f1ddecbc8b9ad2dc9bde5a6ff9ee`.
- **Safety boundary:** No application runtime, schema, migration, RLS/grant, Auth setting, provider secret, Render configuration, production data, or deployment was changed.
- **Next:** Verify the Supabase Auth Audit Logs database-persistence setting in the Dashboard; separately trace whether a trusted device-registration/proof writer is implemented and deployed. Then implement a protected session inventory and source-specific correlation contract before changing the Admin investigation RPC or alert UI. Do not treat row-local UUIDs as end-to-end correlation IDs.

---

## Authenticated profile INSERT grant — 2026-11-27

- **Exact-head CI:** At `db0958bc357b172cc0612c4fce16bcf7483430be`, main CI, QA, Security, Frontend Review, and read-only profile verification passed. The RPC grant contract failed at `Verify core table destructive privilege boundaries`.
- **Failure evidence:** The clean PostgreSQL replay reported `authenticated must not directly INSERT into public.profiles`. The test already expects no direct INSERT on either core table. The profile Auth trigger is SECURITY DEFINER and remains the supported profile-creation path; Admin role/account operations update existing rows through guarded RPCs.
- **Root cause from source trace:** The core migration grants SELECT and limited duty-status UPDATE on profiles, but the later hardening migration `20261122050843_restrict_core_table_destructive_privileges.sql` revoked only DELETE/TRUNCATE, not INSERT. No explicit source grant was found; the effective clean-replay privilege is therefore being neutralized with an explicit forward revoke rather than assuming the source's historical ACL baseline.
- **Fix committed:** Added `supabase/migrations/20261126190000_restrict_profile_insert_privilege.sql` in commit `3baaab6c8ac8bf3429a639ef67cbf0d0b616fe0f`. It revokes table-level INSERT from PUBLIC/anon/authenticated and dynamically revokes any column-level INSERT ACLs. It does not change SELECT, duty-status UPDATE, Auth trigger behavior, or hosted Supabase.
- **Validation boundary:** The migration is committed to the PR branch. A new exact-head CI/replay is required; no hosted migration was applied and no account or production data was changed.
- **Next:** Confirm the profile INSERT assertion passes, then inspect the remaining RPC grant contract stages for backend-only device-registry and GPS RPC boundaries.

---

## PostgreSQL 17 privilege replay harness correction — 2026-11-27

- **Exact-head finding:** The PR #370 exact-head runs at `7437a07f96c5d1d7f36c863a5cedde228fe64c73` passed Source checks, Android debug/release builds, Laravel/dashboard integration, advisory prototype checks, QA, Frontend Review, Security, and read-only profile verification. The main migration replay and dedicated RPC grant contract both failed at the same SQL test-harness parse error.
- **Root cause:** The new `FOREACH privilege_name IN ARRAY ARRAY['USAGE', 'SELECT']` loop in `tools/test_supabase_migration_replay.sh` used `privilege_name` without declaring it in the enclosing PL/pgSQL `DO` block. PostgreSQL reported: `loop variable of FOREACH must be a known variable or list of variables`. The failure occurred in the replay assertion, not in application migrations or a hosted database.
- **Correction:** Added `privilege_name text;` to the block's DECLARE section.
- **Commit:** `4b3dcd59b65dbe19e17cbbdb9308c09e374ae44e` on `docs/admin-ips-ui-master-plan`.
- **Validation boundary:** The failing run logs were inspected and the exact source declaration was re-fetched before the correction. The corrected replay and RPC grant contract still require a new exact-head run. No hosted Supabase migration, grant change, production data change, Render change, or deployment occurred.
- **Next:** Verify the new exact-head CI; if replay proceeds, inspect the next substantive PostgreSQL 17 privilege result. Keep the PG16 main replay and PG17 dedicated grant contract distinct.

---

## Admin IPS account governance and lifecycle UX research — 2026-11-26

- Added Section 41 to `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md`: the Admin portal should retain its single `admin` privilege role; requester/responder/driver/dispatcher remain operational application roles, not Admin sub-roles.
- Audited the current Admin source in `backend/web/src/pages/AdminConsole.tsx` and confirmed the directory's server-side search/role filters, separate role/account/duty states, operator-managed Admin accounts, reasoned role and lifecycle changes, expected-state revalidation, stale-result clearing, and bounded account-activity preview.
- Added explicit UX and security acceptance requirements for safe account transitions, concurrent changes, provisioning/bootstrap boundaries, privacy-safe directory details, and truthful activity-history coverage.
- Research references: NIST SP 800-53 Rev. 5 AC-2/AC-6 (including NIST's Release 5.2.0 notice) and OWASP Authorization / Authorization Patterns Cheat Sheets.
- Updated `.agents/skills/tacresq-admin-ips/SKILL.md` so the reusable skill applies Sections 39–41 and prohibits unjustified Admin sub-roles or conflating account/duty states.
- **Commits:** `6cb3927f8143b7843e99c9ce88b44e58c36a71a1` (blueprint); `03e3c2daae1aef2c2c4b5a054140fce24f44956a` (skill).
- **Validation boundary:** Source was re-fetched and reviewed; the documentation and skill were updated on the existing PR branch. No application code, role grants, database, production configuration, or deployment changed. Exact-head CI for the new documentation/skill commits must be checked before any merge decision. No formal NIST compliance claim is made.
- **Next:** Continue the next evidence-backed Admin IPS research gap on the same PR #370; do not create another PR.

---

## TACResQ Admin IPS reusable skill — 2026-11-26

- Created repository skill `.agents/skills/tacresq-admin-ips/SKILL.md` to operationalize the canonical Admin IPS redesign blueprint.
- The skill links to `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md` rather than duplicating its detailed evidence. It defines activation triggers, repository-first workflow, Admin IPS product boundaries, theme preservation, existing collapsible sidebar correction, page-specific layouts, adaptive design, SVG icon conventions, accessibility, IDS/IPS/security invariants, validation, and completion checklist.
- Repository convention check: no existing `SKILL.md` or skill directory was present; `AGENTS.md` and `docs/AGENT_WORKFLOW.md` remain governing instructions. Skill is placed under `.agents/skills/tacresq-admin-ips/`.
- **Commit:** `aadee9d7e1f18a28552c1921cd06ece0a64a733f`.
- **Validation:** Skill file created on existing branch; fetch it back and verify content/links. No application code, backend, database, or deployment changed. No skill runtime/tool invocation test was run.
- **Next:** Verify skill file and PR head/CI, then continue the next requested Admin IPS task under this skill.

---

## Laravel root-route test syntax follow-up — 2026-11-18

- The first rerun reached PHPUnit and exposed a PHP parse error in the newly added `ExampleTest.php`: the namespace separators had been written as doubled literal backslashes.
- Corrected the namespace and import declarations to standard PHP namespace syntax in commit `c539f0b`.
- This was a test-file syntax defect, not an application routing failure. The earlier RPC allowlist correction remains in place.
- **Validation:** awaiting a fresh CI run on the corrected head. Do not treat the Laravel integration job as passing until that run completes.

---

## Laravel backend feature-test corrections — 2026-11-18

- **Exact-head CI finding:** The Laravel/dashboard integration job had 75 passing tests and two failures. The root-route test expected HTTP 200 although `backend/src/routes/web.php` intentionally redirects `/` to `/admin/`. The RPC inventory test still expected `api_update_my_assignment_status`.
- **Root-route research:** The backend Dockerfile creates a conventional Laravel 13 application before overlaying tracked `backend/src/` files. Because the repository did not include an overriding feature test, Laravel's generated default `ExampleTest` remained in the image and asserted a generic 200 response. Laravel's HTTP testing API provides `assertRedirect('/admin/')` for the actual route contract. Added a tracked `backend/src/tests/Feature/ExampleTest.php` to replace the generated default test with an explicit admin-portal redirect assertion.
- **RPC security verification:** The migration `20261122050825_dispatch_managed_incident_progress.sql` explicitly revokes execute on both `public.api_update_my_assignment_status(bigint,text)` and its private implementation from PUBLIC, anon, and authenticated. The function is intentionally retired because incident progress is dispatcher-owned. The Laravel bridge allowlist already excludes it; updated the inventory test to match the current reviewed allowlist. Did not restore the retired RPC or widen grants.
- **Changes:** `815c49b` updates the allowlist contract test; `9aa8cd1` replaces Laravel's generated root smoke test with the actual redirect contract.
- **Research source:** Laravel HTTP Tests documentation: https://laravel.com/docs/13.x/http-tests (redirect assertions); Laravel response redirect documentation: https://laravel.com/docs/13.x/responses.
- **Validation:** The original two failures were confirmed in the exact-head GitHub Actions log. The corrections are committed but have not yet been rerun by CI. No local PHP test suite, production deployment, production migration, or merge was performed.

---

## Chat image retry contract correction — 2026-11-18

- **Finding:** Exact-head CI on `c78bfb8` failed `tools/test_incident_chat_attachments_contract.py` because the source contract still required the removed `pendingImageClientMessageId` identifier.
- **Source verification:** The current image retry implementation stores one `SessionStore.PendingChatImage` as `pendingImageRecord`; the stable idempotency key is read from `restored?.clientMessageId` and reused for retry. The same record binds incident, original caption, MIME type, SHA-256 fingerprint, and account owner. The production flow therefore has a stronger single-record contract than the stale variable-name assertion represented.
- **Change:** Updated the static contract to assert the current pending record and its restored client-message ID. No production Kotlin or backend behavior changed.
- **Commit:** `9f2d272`.
- **Validation:** Confirmed the exact assertion failure from the GitHub Actions log and inspected the current ViewModel retry path. The corrected contract has not yet rerun. Android build, CodeQL, and RPC migration replay were still running when this correction was committed. No local build/test, emulator/device validation, production migration, deployment, or merge was performed.

---

## Responder lifecycle contract boundary correction — 2026-11-18

- **Finding:** Exact-head CI passed the Android debug/release builds, Android JVM unit tests, instrumentation-test compilation, Android Lint, and APK artifact collection. The Source checks job then failed in `tools/test_activity_lifecycle_failure_safety.py` before its responder tracking assertions because it searched for a retired `fun advance(` method as the end boundary of `resumeTracking`. Dispatcher-owned incident progress intentionally removed responder-owned milestone advancement.
- **Change:** Updated the source contract to delimit `resumeTracking` at the current `stopTracking` method. This preserves the assertions for synchronous busy-state claiming and guaranteed busy-state release without reintroducing the retired responder status API. No production Kotlin code changed.
- **Validation:** Confirmed the exact failure from CI logs and inspected the current responder ViewModel implementation. The Android build and JVM unit tests passed on the preceding exact head; the corrected source contract still needs a new CI run. No production migration, deployment, or merge was performed.

---

## Incident chat lifecycle source-contract correction — 2026-11-18

- **Finding:** Exact-head CI failed because `tools/test_activity_lifecycle_failure_safety.py` required exactly nine generation-token checks. The current `IncidentChatScreen.kt` has ten guarded checks: one additional guard protects an asynchronous completion from updating a conversation that has since been closed or reopened. The implementation is stricter than the stale test count.
- **Change:** Changed the contract to require at least nine generation-scoped completion checks, allowing additional guards while still preventing accidental removal of the lifecycle protection. No production Kotlin code changed.
- **Commit:** `e496ebe`.
- **Validation:** Confirmed the failure from the exact-head CI log and counted the ten actual checks in `IncidentChatScreen.kt`. The revised contract has not yet rerun. No local tests/builds, emulator/device checks, production changes, or deployment were performed.

---

## Adaptive incident-history selection source-contract correction — 2026-11-18

- **Finding:** Exact-head TACResQ CI failed `tools/test_adaptive_multi_pane_scaffolds.py` because it expected an older selected-card border expression with an outline-variant fallback. The current `IncidentHistoryListItem` intentionally renders a primary 1.5dp border only when selected, uses secondary-container versus surface fill, and uses 2dp versus 0dp elevation.
- **Change:** Updated the source contract to assert the current selected/unselected card treatment rather than a removed expression. No production UI code changed.
- **Commit:** `9928683`.
- **Validation:** Failure confirmed from the exact-head CI log and compared against `Components.kt` lines implementing `IncidentHistoryListItem`. The revised contract has not yet rerun. No local tests/builds, emulator/device checks, production changes, or deployment were performed.

---

## OpenStreetMap attribution source-contract correction — 2026-11-18

- **Finding:** Exact-head TACResQ CI failed `tools/test_osm_map_attribution.py` because it required two literal copies of the attribution label, one for each sheet state. The map uses one persistent `BottomSheetScaffold.sheetContent` subtree in both collapsed and expanded states, so duplicating attribution text would be unnecessary and could create inconsistent UI.
- **Change:** Updated the source contract to require exactly one attribution link inside the shared sheet content, retain its 48dp minimum touch target, and retain its OpenFreeMap destination. No production map UI code changed.
- **Commit:** `d29b011`.
- **Validation:** Failure confirmed from the exact-head CI log and compared against the current GPS map sheet implementation. The revised source contract has not yet rerun on this head. No local tests/builds, emulator/device checks, production changes, or deployment were performed.

---

## Shared dispatcher assignment-history renderer — 2026-11-18

- **Finding:** Active-incident cards and the recent-closed list both exposed assignment history, but each independently duplicated the entire timeline UI. Their loading, empty, error, retry, event-label, actor-label, and timestamp behavior could drift.
- **Change:** Extracted a single `AssignmentHistoryPanel` composable and reused it from both active and closed incident cards. It preserves the existing bounded event query, chronological rendering, read-only behavior, and generic actor privacy labels. No database or dispatch workflow behavior changed.
- **Regression guard:** Updated `tools/test_assignment_history_api_contract.py` to require one shared renderer, both call sites, and a single chronological event renderer.
- **Documentation:** Updated `docs/OPERATIONAL_IMPROVEMENT_REVIEW.md` to reflect that recent closed incidents already expose history; clarified the five-incident display bound and remaining migration/RLS validation.
- **Commits:** `4524a66` shared renderer; `ec327de` regression contract; `9cbb9e7` implementation review update.
- **Validation:** Re-fetched the dispatcher source, verified both call sites and the shared component, and confirmed the user model uses a Long ID. The static contract and Android build have not run on this head. No local tests/builds, emulator/device checks, production migration, or deployment were performed.

---

## GPS pin-scale wrapper contract follow-up — 2026-11-18

- **Finding:** The next CI run showed the corrected scale assertion was still too exact: the source has three default-scale declarations because the two bitmap helpers are joined by a small annotation-icon wrapper. The wrapper correctly forwards the same scale and does not define a separate bitmap fallback.
- **Change:** Relaxed the declaration-count assertion to require at least the two bitmap helper defaults while retaining the exact two finite/positive fallback checks. No Kotlin map code changed.
- **Commit:** `3b6a715`.
- **Validation:** Confirmed the third declaration from the current `GpsMapScreen.kt` source and the exact-head CI failure. The revised contract has not yet rerun. No local test/build/emulator/device checks or production changes were performed.

---

## Profile theme preference repair — 2026-11-18

- **Finding:** The Profile theme chips were rendered in `RoleSectionScreen`, but none of the three role call sites forwarded the root `themeMode` or `onThemeModeChanged` values. The selector therefore used the screen's default SYSTEM value and no-op callback. In addition, `MainActivity` held the chosen mode only in `rememberSaveable`, so a fresh app launch did not have a durable user preference.
- **Change:** Forwarded the actual theme state and callback for requester, responder/driver, and dispatcher Profile screens. Added an app-local Preferences DataStore key for the theme mode, safely defaulting to SYSTEM for absent/unknown values and read I/O failures. MainActivity now observes the stored mode and persists Profile selections. No account/server data or production service is involved.
- **Regression guard:** Added `tools/test_theme_preferences_contract.py` and wired it into TACResQ CI.
- **Commits:** `d8f9a7c` theme-state propagation; `756c810` DataStore preference; `084161c` MainActivity persistence; `1deda93` regression contract; `6e26be0` CI step.
- **Validation:** Re-fetched and inspected all three role call sites, MainActivity, the preference implementation, and CI wiring. The new source contract and Android build have not yet run on this final head. No local build/test, emulator/device validation, backend change, migration, or deployment was performed.

---

## GPS pin-scale source-contract alignment — 2026-11-18

- **Finding:** The exact-head CI source check failed because `tools/test_gps_map_fullscreen.py` expected a local `val scale = 0.75f`. The production helper actually declares `scale: Float = 0.75f` as a parameter and sanitizes it into `safeScale`, in both annotation-pin and style-pin bitmap helpers.
- **Change:** Updated the contract to assert both helper defaults and both finite/positive fallback guards. No production Kotlin map rendering code was changed.
- **Commits:** `7b68e80` source contract; `c3d1a32` task documentation.
- **Validation:** Failure confirmed from the exact GitHub Actions log and compared with the current Kotlin helper implementations. The updated source was committed; the static test has not yet rerun on this head. No local test/build/emulator/device checks or production changes were performed.

---

## GPS full-screen source-contract alignment — 2026-11-18

- **Finding:** The latest PR #334 source-check workflow reached `tools/test_gps_map_fullscreen.py` and failed one assertion that expected `maxLines` to be immediately followed by `softWrap`. The actual GPS map toolbar correctly places its `Modifier.padding(...)` argument before those text properties. This was a stale, over-specific source assertion, not a missing UI behavior.
- **Change:** Updated the contract to assert the actual toolbar call structure, including its padding modifier, single-line constraint, disabled soft wrapping, and ellipsis overflow. No production Kotlin UI code was changed.
- **Validation:** Failure was confirmed from the exact GitHub Actions source-check log and the current `GpsMapScreen.kt` source. The updated contract was re-fetched for inspection; it was not executed locally. CI must rerun on the new head. No builds, emulator/device checks, or production changes were performed.

---

## CI compile and migration-history contract repair — 2026-11-18

- **Finding:** The latest PR #334 CI run failed Android Kotlin compilation because `TacRepository.kt` referenced `ReleaseIncidentAssignmentRpc` without importing its model, and `ResponderScreen.kt` used `CardDefaults` without importing the Material 3 symbol. The CodeQL Android build failed on the same compilation errors.
- **Change:** Added the two missing imports without changing assignment behavior or UI behavior.
- **Migration contract:** CI also rejected three newly committed migration files as untracked by the static history guard. Added the request-edit notification, assignment-event history, and dispatcher-release migrations to the pending allowlist only. This does not mark them applied or alter the live Supabase ledger.
- **Commits:** `767ee5f` repository RPC import; `d24570c` Material 3 import; `3fa4118` pending migration allowlist.
- **Validation:** Failure causes were read from the exact PR-head GitHub Actions logs. Updated source and contract files were re-fetched for inspection. No local tests/builds/emulator/device checks or production database changes were run; a new CI run for the repaired head is still required.

---

## Mutually exclusive chat retry recovery — 2026-11-18

- **Finding:** Text sends already refuse to start while an image retry is unresolved, but the image-send path did not symmetrically block an unresolved text retry. A restored state containing both retry records was also not identified explicitly. This could allow overlapping uncertain sends and ambiguous retry recovery.
- **Change:** Image sends now wait for pending-state restoration and refuse to start while a text retry identity exists. Restoring both a text and image retry record now leaves sending blocked with an explicit recovery message instead of silently choosing one.
- **Regression guard:** Added `tools/test_chat_retry_mutual_exclusion_contract.py` and wired it into the Android source-check workflow.
- **Validation:** Source and workflow files were re-fetched from the PR branch and inspected. The new contract was not executed; no Gradle build, tests, emulator, device checks, or production changes were performed.

---

## Android dispatcher assignment-history timeline — 2026-11-18

- Connected the Supabase-only `TacAssignmentHistoryApi` through `TacRepository` with positive incident-ID and 1–100 page-size validation. The optional capability remains unavailable on the Render bridge/fake backend rather than silently falling back to an unreviewed route.
- Added a read-only timeline to each active dispatcher incident card. It loads newest-first assignment, release, and incident-closure events; shows the affected field unit, actor, and formatted timestamp; and includes loading, empty, error, and retry states.
- Field-unit names resolve from the dispatcher's current units snapshot. The current dispatcher is labelled “You”; other actor IDs remain explicitly labelled as dispatcher account IDs because the event query intentionally does not join profile PII.
- RLS on `incident_assignment_events` remains the authorization boundary. No client-side role check is treated as security. No event writes or status controls were added.
- **Known limitation:** The timeline is currently exposed from active-incident cards. Closed incidents are not yet given a dedicated history-list entry, and actor names for other dispatchers are not resolved. The database migration remains unapplied to production, so the feature will report a recoverable read error until the migration exists in the target environment.
- Added UI assertions to `tools/test_assignment_history_api_contract.py` for repository capability use, event labels, timestamps, and retry/loading/error states.
- **Validation:** Source changes and static assertions reviewed only. The static test was not executed; no Gradle build, unit tests, emulator/device test, live PostgREST request, or production database change was performed.

---

## Assignment event history security contract — 2026-11-18

- **Review:** The migration records assignment, release, and incident-closure events through database triggers. Authenticated clients receive SELECT only; row-level security restricts reads to dispatcher/admin profiles. Trigger writers are private SECURITY DEFINER functions with a fixed `pg_catalog` search path and no client EXECUTE grant.
- **Change:** Added `tools/test_assignment_event_history_contract.py` to guard the event types, trigger coverage, actor attribution, and dispatcher/admin read boundary against accidental regression.
- **Scope:** This adds a static source contract only. Android retrieval/display is still not implemented; the event ledger migration remains unapplied to production.
- **Validation:** Test source was added but not executed in this continuation. No database replay, Android build, emulator/device test, or production mutation was performed.

---

## Web dispatch retirement — 2026-11-18

- **Decision:** Dispatch operations are centralized in the TACResQ Android app to avoid competing web and mobile dispatch surfaces.
- **Implemented on PR #334:** Removed the web incident queue, field-unit board, and assignment controls. The web frontend is now an administrator-only portal for user management and administrative audit review. Dispatcher accounts receive a clear message directing them to Android.
- **Routing:** The portal is served at `/admin/`; the service root redirects there. The former `/dispatch/` static dashboard path is no longer built or served.
- **Preserved:** Supabase dispatcher authorization, assignment/status RPCs, backend APIs, and Android dispatcher workflows remain unchanged. This is a web UI scope change, not a removal of the dispatcher role or backend capabilities.
- **Validation:** Updated Docker build path, frontend base path, runtime-config alias, CI smoke-test path, and deployment documentation. No CI run, web build, Render deployment, or production Supabase change has been performed in this continuation.

---

## Dispatcher-managed incident progress — 2026-11-17

- Reframed status ownership: the dispatcher advances shared incident milestones; responders no longer tap through per-person Assigned → En route → On scene → Transporting → Resolved steps.
- Dispatcher active-incident cards now show the assigned roster summary and meaningful incident-level actions. The per-member progress count and expandable member status list were removed.
- Responder cards retain assignment visibility and optional GPS sharing, but no longer ask field personnel to update progress. GPS is not treated as proof of arrival or completion.
- Repository status updates now call the dispatcher status API. Added migration `20261122050825_dispatch_managed_incident_progress.sql` to authorize dispatcher-only incident transitions, mirror the milestone to legacy assignment fields for GPS/older-client compatibility, and synchronize assigned personnel duty status.
- Supabase production schema was inspected read-only. The migration is committed to the PR branch but has **not** been applied to the production database; applying it before the Android release would make old responder status clients incompatible.
- Research basis: Supabase database-function guidance recommends explicit execution grants and secure search paths; the new RPC checks the authenticated profile role and validates allowed transitions. Existing incident status audit trigger remains in place.
- Validation: source inspection and live schema/function inspection only. No Gradle build, automated tests, emulator, or device validation run.

---

## Latest UI review — 2026-11-17

- Dispatcher field-unit availability is now explicitly marked as unconfirmed during refresh or after refresh failure. The ready-unit overview metric and no-available-unit guidance no longer present retained cached data as current fact. Assignment behavior is unchanged. Commit: `96a9e29652d282be495f8e72cceeabf71448ab29`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Dispatcher pending empty state now distinguishes a confirmed empty queue, an in-progress check, and a failed refresh with a retained cached snapshot. It no longer presents an unverified cached empty subset as current fact. No queue or assignment behavior changed. Commit: `876f5f4850338346082f3c2f2e7376371e33d65b`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Dispatcher overview now shows only actionable counts (Pending, Active, Ready units); removed the ambiguous all-record “Incidents” metric that could include completed/cancelled records. The queue and assignment filters are unchanged. Commit: `a981104419eb2a098c7b79d8837a755b7f5428e9`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Dispatcher field-unit cards now separate role metadata from a clearly labelled contact number. Blank phone values are omitted; no data access or dispatch behavior changed. Commit: `0a3ed42bcd989b5747c41fa2c8136d7aa0d034c0`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Dispatcher active-team summary now presents one precise progress count (“moved beyond Assigned”) instead of a count plus its redundant complement. Expanded member statuses remain unchanged. No assignment/status behavior changed. Commit: `2ce421ba208d6b2b3591731503bc35df4b24a42c`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Responder location-sharing status now distinguishes startup from attention-required messages and only shows tracking status on the incident actually being shared. Direct start/resume verification failures use the existing error banner. No tracking or assignment behavior changed. Commit: `4bd7a664a7c15e687a0be70f010bb60566875d40`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Responder duty-status chips are now disabled when already selected, preventing no-op duty updates and unnecessary refreshes. The existing busy and active-assignment/freshness guards remain unchanged. Commit: `4479382f7c58faa56adbec367591dbabe209b04c`.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Responder active-incident cards now separate requester name and phone under a clear “Requester contact” label. Contact remains visible to the assigned responder; no dialer or authorization behavior changed. Commit: pending in this handoff.
- No build, tests, emulator, or device validation performed.

---

## Latest UI review — 2026-11-17

- Dispatcher field-unit list now displays AVAILABLE units first to reduce scan effort; all other statuses remain visible and preserve their relative order. Assignment eligibility still uses the existing fresh snapshot filter. Commit: pending in this handoff.
- No build, tests, emulator, or device validation performed.

---

## Dispatcher queue-age urgency cue — 2026-11-17

- **Finding:** Waiting age switched to the error color at 15 minutes, but no dispatch policy or service-level target in the reviewed screen defines 15 minutes as an escalation threshold.
- **Change:** Kept the elapsed waiting-time label but removed the unsupported error-color threshold. Oldest-first ordering and timestamp handling remain unchanged.
- **Safety:** No queue ordering, incident priority, dispatch assignment, or status behavior changed. Add a semantic urgency cue only after an authorized policy defines its threshold and meaning.
- **Validation:** Source review only. No Gradle build, tests, emulator, or device validation run.

## Dispatcher pending-action hierarchy — 2026-11-17

- **Finding:** Each pending incident card showed team selection and field-claiming configuration as equally prominent outlined buttons, although team assignment is the main dispatch action and claimability is a secondary configuration toggle.
- **Change:** Kept “Select response team” as the primary outlined action and changed the claimability toggle to a full-width text action. The conversation action remains secondary.
- **Safety:** Existing busy and assignment-freshness guards are unchanged. No dispatch, team assignment, claimability, or messaging behavior changed.
- **Validation:** Source review only. No Gradle build, tests, emulator, or device validation run.

## Dispatcher summary metric labels — 2026-11-17

- **Finding:** The summary mixed incident counts and available-unit counts, but labels “Total” and “Available” did not name their subjects. “Live overview” also overstated freshness when the retained snapshot could be stale.
- **Change:** Renamed the labels to “Incidents” and “Ready units”, and the heading to “Dispatch overview”. Count calculations and sync/freshness indicators are unchanged.
- **Validation:** Source review only. No Gradle build, tests, emulator, or device validation run.

## Dispatcher sync-warning consolidation — 2026-11-17

- **Finding:** Dispatcher refresh failure could render the shared sync-status surface and a second “Assignment paused” error card. Both repeated that the retained incident/unit snapshot might be stale.
- **Change:** Removed the duplicate card and incorporated the assignment-safety consequence into the existing sync message whenever the incident/unit snapshot is not fresh. The sync panel remains the single place to see freshness and invoke Refresh.
- **Safety:** Assignment and field-claim controls remain gated by the existing `assignmentDataFresh` state. No dispatch, assignment, claimability, refresh, or backend behavior changed.
- **Validation:** Source review only. No Gradle build, tests, emulator, or device validation run.

## Responder route guidance consolidation — 2026-11-17

- Removed repeated routing-provider/fallback paragraphs from each active incident card.
- Added one shared explanation below the active-response heading when at least one active incident has a valid map pin.
- Kept each card's route-preview action and invalid/missing-pin warning intact.
- No routing provider, coordinate, location-sharing, or status logic changed.
- Source review only; no build, tests, emulator, or device validation run.

## Requester emergency form selection cleanup — 2026-11-17

- Removed the repeated “Selected” label from the selected emergency-type option. The radio state and highlighted card already communicate selection, while the selectable row retains its accessibility selected semantics.
- No request validation, emergency type, location, SOS, or server behavior changed.
- Source review only; no build, tests, emulator, or device validation run.

## Incident chat follow and composer polish — 2026-11-17

- Added conditional auto-follow for incoming messages: new messages scroll into view only when the reader is already at/near the bottom. The screen no longer stays pinned to the first loaded position after polling, and users reviewing older messages are not forcibly repositioned.
- Disabled the composer while pending-message restoration is unresolved.
- Hid the draft character counter until the user reaches 1,800 of the 2,000-character limit.
- Targeted UI-only behavior; message persistence, server delivery, authorization, and image upload logic are unchanged.
- Source review only; no build, tests, emulator, or device validation run.

## Notifications refresh race and redundant retry control — 2026-11-17

- Guarded notification refresh success, failure, and exception publication with the active refresh generation. A superseded request can no longer overwrite the latest inbox snapshot if its underlying operation completes after cancellation.
- Removed the duplicate “Try again” button from the empty-error card; the status panel's Refresh action remains the single retry control.
- No notification authorization, read-state, deep-link, realtime, or backend behavior changed.
- Same PR #334. Source review only; no build, tests, emulator, or device validation run.

## Adaptive history recovery affordance — 2026-11-17

- Added an explicit Refresh history action to stale/unavailable history states in both the adaptive list and detail panes, so a warning is actionable without navigating away.
- Same PR #334. No build/tests/device validation run.

## Adaptive history stale-state handling — 2026-11-17

- The adaptive requester/responder/dispatcher history pane now receives role-specific loading and freshness context from its ViewModel.
- It distinguishes initial loading, confirmed empty history, and stale/unavailable history. It no longer labels a failed or cached-only request/response list as “Nothing here yet.”
- A stale-snapshot warning is shown in both list and detail panes while preserving read access to the last-loaded details.
- No backend, assignment, status, or incident visibility behavior changed. Same PR #334; source review only, no build/tests/device validation.

## Requester and dispatcher stale-state clarity — 2026-11-17

- Requester “No requests yet” and the My requests heading now require a successful live status check (or initial loading). Cached-only and unknown states no longer appear as a confirmed empty request history.
- Dispatcher refresh failures retain the last loaded lists; the warning now explicitly says those lists may be out of date. An empty active list during sync failure is described as an unconfirmed last-loaded snapshot, not a current empty queue.
- No request, assignment, cancellation, status-transition, or backend logic changed.
- Same PR #334. Source review only; no build/tests/device validation run.

## Authentication honesty follow-up — 2026-11-17

- Found that the password-reset UI claimed a link was sent, while the repository implementation only validated the email and returned success without contacting an auth recovery endpoint.
- Removed the fake send flow and unused repository stub. The Forgot password dialog now explicitly says no email was sent and directs the user to the organization's official support channel.
- Real password recovery remains a follow-up requiring Supabase Auth recovery endpoint integration and app deep-link/redirect handling.
- Same PR #334. No backend/auth provider change, build, tests, or device validation run.

## Profile, messages, and notifications continuation — 2026-11-17

- Removed the local-only Step-Up Security / OTP switch; it did not enforce verification or call a security service.
- Removed duplicate name/email/role rows already present in the Profile identity header.
- Corrected Profile location-sharing copy to acknowledge background updates during an active en-route response when sharing is enabled.
- Replaced the false account-deletion success message with an explicit information-only dialog; it now says in-app submission is not connected and does not claim a request was received.
- Reduced chat header height by removing the persistent reminder card and redundant subtitle; the subtitle now identifies the authorized-participant visibility scope.
- Simplified the Notifications header subtitle without removing push/inbox guidance.
- Added `docs/ANDROID_SCREEN_REVIEW.md` with implemented findings and outstanding workflow/device/legal-review items.
- Same PR #334. Source review only; no build/tests/device validation or backend deletion implementation.

## Role-screen continuation — 2026-11-17

- Simplified responder and dispatcher information hierarchy: shared operational guidance is now shown once at section level rather than repeated in every incident card.
- Responder arrival-vs-GPS-sharing reminder appears once only when an en-route response exists.
- Dispatcher no-available-units explanation appears once above the pending queue; team assignment action remains absent unless at least one unit is available.
- No operational/business logic changed. Same PR #334 branch. No build/tests/device validation run.

## Latest GPS continuation — 2026-11-17

- Map-load failure feedback now distinguishes a known offline condition from a generic map-data load failure using the latest validated connectivity state.
- Successful load clears the transient error. Offline badge remains independent. Did not label individual tile/style failures because current callback does not provide reliable per-tile diagnosis.
- Same PR #334; no validation checks run.

## Latest GPS continuation — 2026-11-17

- Improved selection invalidation: expired/removed field-unit reports and incidents now produce explicit feedback rather than silently dropping the selected detail.
- When a selected incident leaves the visible active set, pending route work is cancelled and late results invalidated; the obsolete route preview is cleared.
- Same PR #334 branch. No build/tests/device validation run.

## Latest GPS continuation — 2026-11-17

- Fixed an explicit map-retry omission: stale responder clusters now reconnect to the newly recreated style source alongside incident and fresh/aging responder clusters.
- Same PR #334 branch; no validation checks run. Next inspect selected-location persistence and map load/error recovery without changing emergency location-sharing semantics.

## Dense-cluster feature lookup optimization — 2026-11-17

- Built remembered indexes for visible incidents and valid responder reports, keyed by incident ID and the incident/user pair respectively.
- Cluster leaf resolution, page loading, point-hit selection, and selection revalidation now use keyed lookups instead of repeatedly scanning the full Compose lists for every map feature. This changes the per-leaf record lookup from linear to constant-time after each source-list refresh; index construction remains linear.
- Kept the indexes tied to the current visible lists and exposed their latest versions to the long-lived MapLibre click listener, so refreshed records are still revalidated at interaction time.
- No map behavior, role visibility, freshness policy, or backend contract changed.
- No build, tests, emulator, device validation, or profiling run.

## Cluster chooser consistency and pagination follow-up — 2026-11-17

- Updated the older annotation-overlap chooser to initialize the same count and pagination state as the new style-layer chooser, preventing a misleading “0 of N” count.
- Gave nested page iteration an explicit leaf label so invalid records skip only the current leaf, not the enclosing source page.
- Cluster chooser copy now distinguishes a dense cluster from ordinary overlapping pins and gives a concise next action.
- No build, tests, emulator, device validation, or profiling run.

## Dense cluster pagination — 2026-11-17

- Added paged cluster-leaf retrieval for dense incident and responder clusters. The chooser initially loads up to 50 leaves per source and now exposes a clear “Load more locations” action while more leaves remain.
- Pagination tracks each overlapping cluster source independently, so a mixed incident/responder overlap can page both without merging their source semantics. The displayed count reflects the underlying cluster counts.
- Every loaded page is resolved against the latest visible incident and valid responder records; stale responder details remain labelled as last known. Expired cluster IDs are caught and the chooser asks the user to tap the refreshed cluster again.
- Selecting or dismissing a choice clears paging cursors so stale cluster references are not reused.
- No build, tests, emulator, device validation, or profiling run.

## Cluster style retry and pin anchor correction — 2026-11-17

- Corrected the explicit map-retry style callback to pass the required Android context when rebuilding cluster sources and style images. This keeps retry behavior aligned with initial style installation.
- Separated legacy annotation bitmap padding from GeoJSON style-symbol bitmaps. Style symbols are now created at the drawable's actual bounds, so `icon-anchor=bottom` anchors the rendered pin tip to its geographic coordinate rather than to an invisible padded region.
- Retained the existing padded bitmap helper for legacy device-location and annotation markers to avoid changing their established anchor behavior.
- MapLibre's style specification defines bottom anchoring as placing the image's bottom edge at the feature anchor; see the official Android/style API documentation.
- No build, tests, emulator, device validation, or visual pin-alignment check run.

## Cross-category GPS overlap handling — 2026-11-17

- Fixed an interaction gap where an incident cluster could consume taps intended for a responder cluster at the same screen position. When incident, fresh/aging responder, and stale responder clusters overlap, the map now builds one explicitly typed chooser from the current validated leaves rather than prioritizing one category.
- Individual incident and responder pins now share the same 48dp hit-area chooser. A responder marker can no longer become inaccessible merely because an incident pin occupies the same touch area (or vice versa).
- Cluster leaves and point features are revalidated against the latest visible incident and responder collections before presentation. Stale units remain labelled as last known.
- No build/tests/device checks run.

## Restore emergency pin artwork on clustered points — 2026-11-17

- Reused the app's existing incident, selected-incident, responder, and stale-responder drawable artwork as MapLibre style images, instead of leaving individual points as generic circles after clustering was introduced.
- Individual incident pins now have a distinct selected state; responder pins retain their own artwork, and stale responder artwork is faded to reinforce last-known status. Cluster bubbles remain count-based and category-colored.
- The shared bitmap helper now supplies both legacy device-preview annotation icons and style-backed symbol images, keeping pin-tip anchoring consistent.
- No build/tests/device checks run. Verify sprite registration, pin anchor, symbol scaling, selected state, and style recreation on supported screen densities.

## Separate stale responder clustering — 2026-11-17

- Split responder map data into independent fresh/aging and stale GeoJSON cluster sources. Stale last-known reports now form grey clusters with their own counts instead of being mixed into the teal live/aging cluster count.
- Individual stale points remain grey and are only queried from the stale point layer. Fresh/aging responder points retain their separate layer and cluster source.
- Cluster tap handling supports both responder sources and still resolves individual leaves against the latest validated responder list before opening details.
- This avoids a potentially misleading cluster that visually implied all grouped responder locations were current. No build/tests/device checks run.

## Cluster point hit-target and overlap disambiguation — 2026-11-17

- Individual clustered-source points now use a 48dp screen-space query area instead of requiring taps to land inside the small painted circle.
- When multiple incident points or responder points occupy that touch area, the map presents the existing nearest-first location chooser rather than silently selecting whichever feature is returned first.
- Chooser targets are revalidated against the latest visible incidents and valid responder reports. Stale responder locations retain their last-known warning.
- Incident and responder point queries remain separate so a mixed set cannot be mistaken for a single type of cluster.
- No build, tests, emulator, device validation, or performance profiling run.

## Cluster source invalidation correction — 2026-11-17

- Added both GeoJSON source references to the annotation/source update effect keys. This ensures the first render and a style reload publish current features after the asynchronous style callback creates the sources; previously a source becoming available alone would not retrigger that effect.
- Explicit map retry now clears old source references and recreates both cluster sources/layers on the replacement style, matching initial style setup.
- This is an important lifecycle correction for the new clustering path. No tests/build/device checks run.

## Cluster interaction and lifecycle follow-up — 2026-11-17

- Moved the map click listener effect below MapView and cluster-source state declarations so it is owned only after its dependencies exist; listener registration remains paired with removal.
- Cluster taps now zoom to MapLibre's expansion level when that level is available. At maximum expansion, the tap retrieves up to 50 leaves and builds a chooser from only currently visible incidents and still-valid responder reports. Stale responder entries remain explicitly marked last-known.
- Expired cluster features and reports are handled as recoverable refresh states rather than selecting stale records. Native cluster API runtime errors are caught because cluster IDs can expire during source replacement.
- The chooser is bounded to 50 records to avoid unbounded synchronous work on the UI thread; when records have expired, the user is told that only currently available reports are shown.
- No build, tests, emulator, device validation, or performance profiling run.

## Native GeoJSON clustering — 2026-11-17

- **Implemented on PR #334:** Replaced independent incident and responder marker annotations with two native MapLibre GeoJSON cluster sources. Each source has its own cluster circles, count labels, and unclustered point layer. Fresh/aging responder points and stale last-known points have separate visual treatments; device preview and route rendering remain outside the clusters.
- **Interaction:** Tapping a cluster requests MapLibre's expansion zoom. Tapping an individual point resolves its stable domain ID against the latest Compose data and opens the existing incident/field-unit selection flow. Cluster lookups catch runtime failures caused by stale cluster features during source refresh.
- **Refresh/style lifecycle:** Cluster source data is updated from the current validated visible incident and responder sets. Both sources and layers are recreated after initial style load and explicit style retry.
- **Research:** MapLibre Android's official example uses `GeoJsonSource` with `GeoJsonOptions.withCluster(true)`, `point_count` filters, and `SymbolLayer` count labels. Android clustering is supported from MapLibre Native 4.2.0; this app uses 13.7.1. References: https://maplibre.org/maplibre-native/android/examples/styling/circle-layer/ ; https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.style.sources/-geo-json-source/get-cluster-expansion-zoom.html ; https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.maps/-map-libre-map/query-rendered-features.html.
- **Known limitations:** Native cluster bubbles currently use category-specific colors and counts; individual pin artwork is replaced by colored circles. A bounded leaf chooser for clusters that cannot expand further is outstanding. Verify density, tap targeting, style reload, and source-update races on devices before calling this complete.
- **Validation:** No Gradle build, JVM tests, emulator/device run, or profiling performed, in accordance with the instruction not to run checks after each commit.

## GPS camera restoration and route failure follow-up — 2026-11-17

- Prevented initial-data auto-framing from immediately overriding a restored camera after screen recreation.
- Tightened the route exception path to require both request and selection generations before publishing a failure message. A route failure from a previously selected incident can no longer overwrite the current selection's status.
- The request-generation-only `finally` guard remains intentional: it clears loading only for the latest route request, while selection changes invalidate results through the separate selection generation.
- No tests/build/device checks run.

## GPS route identity, camera restoration, and memory pressure — 2026-11-17

- **Route ABA race:** A route for incident A could pass the old ID check after the user selected B and then A again. Added a monotonic selection generation captured by each route request; every incident-selection transition invalidates prior generations. Checks now cover location-settings completion, fresh-fix completion, provider completion, result/error publication, and the posted camera move.
- **Camera restoration:** Persisted validated camera target, zoom, bearing, and tilt with saveable Compose state. A MapLibre camera-idle listener records settled camera state and is removed on disposal. Recreated map screens restore the user's last camera rather than always resetting to Tacloban; invalid saved coordinates fall back safely.
- **Memory pressure:** Registered application-level ComponentCallbacks2 for the lifetime of the MapView effect and forwarded low-memory / running-low trim callbacks to MapView.onLowMemory on the main thread. The callback is unregistered during teardown and ignores events after disposal.
- **Validation:** No tests/build/device checks run. Verify A→B→A with delayed providers, rotate/recreate while zoomed/panned, and background/foreground under memory pressure on physical devices.

## GPS marker callback freshness — 2026-11-17

- **Finding:** The MapLibre marker click listener is installed once when the map becomes ready, but it called a selection function that closed over the then-current Compose lists and freshness clock. After data refreshes, a tap could validate a responder/incident against stale screen data.
- **Fix on PR #334:** Wrapped marker selection in `rememberUpdatedState` and have the long-lived MapLibre listener dispatch through the latest callback. Current visible incidents, responder reports, device fix, and freshness are therefore checked at tap time.
- **Validation:** No tests/build/device checks run. Verify marker taps after incident refresh, responder-location refresh, expiry, and permission changes.

## Unified MapView lifecycle ownership — 2026-11-17

- **Finding:** MapView destruction and lifecycle pause/stop were split across two independent Compose effects. Their disposal ordering was not explicit, so teardown could destroy the native map before its pause/stop callbacks.
- **Fix on PR #334:** Consolidated map load listeners, asynchronous map-ready callback, lifecycle observer, and native MapView destruction under one `DisposableEffect`. Teardown now removes listeners, unregisters the observer, pauses/stops only if active, then destroys the view exactly once.
- **Validation:** No tests/build/device checks run. Verify screen exit while resumed, while paused, and during map initialization; also verify returning from background.

## MapView listener and disposal cleanup — 2026-11-17

- **Finding:** The MapView registered map-load success/failure listeners without removing them on composable disposal. Its asynchronous `getMapAsync` callback also had no disposed-screen guard.
- **Fix on PR #334:** Retain both listener instances, guard their state updates, unregister both listeners in `onDispose`, mark the effect disposed before teardown, and ignore a late map-ready callback after disposal.
- **Why:** MapLibre 13.x exposes matching `removeOnDidFailLoadingMapListener` and `removeOnDidFinishLoadingMapListener` APIs. This prevents stale callbacks and avoids retaining disposed screen state unnecessarily.
- **Validation:** No build/test/device checks run. Verify repeated navigation into/out of GPS and delayed map initialization on device.

## GPS route-request stale-result protection — 2026-11-17

- **Finding:** Route cancellation alone did not protect against a provider that returns after cancellation or a user changing the selected incident while location capture/routing is suspended. A late result could update route state/status or post a camera move for an incident no longer selected.
- **Fix on PR #334:** Validate both request generation and selected incident before sending the route request, after the provider returns, before publishing route state, inside the posted camera callback, and before publishing exception status. Late results are discarded.
- **Safety:** A changed selection prevents the old incident destination from being sent to the routing provider after the fresh-location step. No provider, permission, routing mode, or backend behavior changed.
- **Validation:** No tests/build/device checks run, per instruction. Verify rapid incident switching with delayed/non-cooperative routing responses on device.

## GPS marker signature correctness — 2026-11-17

- **Finding:** Incremental marker reconciliation stored signatures as delimiter-joined strings. Incident notes and other display text can contain the delimiter, making state comparison ambiguous.
- **Fix on PR #334:** Replaced string signatures with a typed immutable data class containing exact coordinates, explicit icon variant, title, and snippet. Incident selection and responder freshness are represented explicitly; device preview uses the same signature shape.
- **Scope:** Marker keys, selection behavior, freshness rules, and displayed text are unchanged. This is correctness hardening, not a measured performance claim. No tests/build/device checks run.

## GPS style reload and route invalidation correction — 2026-11-17

- **Finding:** The renderer's internal route comparison used exact coordinates, but the Compose effect that triggers reconciliation still depended on `geometry.hashCode()`. A collision could prevent the exact comparison from running. Style replacement/retry also left the remembered annotation owner unchanged, risking stale marker/polyline references after a style reload.
- **Fix on PR #334:** The effect now keys on ordered latitude/longitude coordinate pairs. Initial style completion and explicit retry invalidate the renderer owner so the next reconciliation clears stale annotation references and rebuilds visible markers and route on the loaded style.
- **Scope:** No map provider, routing, incident data, permissions, tracking, or backend behavior changed. No tests/build/device checks run, per instruction.

# GPS marker identity and dispatcher selection linkage

- Replaced marker click behavior based on parsing the visible title with a registry keyed by MapLibre's stable annotation ID. Incident, field-unit, and device-preview marker behavior now resolves from typed metadata kept separately from display text.
- Tapping a dispatcher field-unit marker highlights its matching field-unit row in the expanded map sheet; tapping a row also selects/highlights it. The highlight clears when that location report is no longer available or another marker type is selected.
- Routine incident-list refreshes no longer clear map action/marker status text. Incident selection still clears if its incident is no longer visible.
- Preserved marker titles/snippets for user-facing map metadata, stale-location warnings, coordinate data, camera behavior, route rendering, permissions, location sharing, and backend contracts.
- Research: MapLibre's current Android API exposes marker annotation IDs, while its legacy Marker/MarkerOptions/Annotation APIs are deprecated from 7.0. This change uses the existing dependency's marker ID rather than attempting a renderer migration in the same patch. The Annotation Plugin migration remains a separate, coordinated task.
- Validation: not run per the requested commit cadence. Review marker taps, row highlighting, report refresh/removal, and screen-reader announcements on-device.

# GPS marker summary readability

- Shortened the status text shown after tapping field-unit and device-location markers so it fits the map sheet's compact two-line summary instead of concatenating the full marker snippet and risking truncation.
- Stale field-unit selections prioritize the safety-critical “last known only; confirm with dispatch” warning. Fresh/aging selections direct dispatchers to the field-unit detail list for exact age and accuracy; the one-time device preview retains its not-uploaded/not-tracked disclosure.
- Full age, accuracy, and freshness details remain in the existing field-unit list and marker metadata. No location data, permissions, sharing, routing, or backend behavior changed.
- Validation: not run per the requested commit cadence; verify summary readability with long incident IDs and stale/fresh markers on-device.

# GPS map marker interaction consistency

- Unified marker taps with the existing in-app bottom sheet. Incident pins continue to select the incident and expand its details; dispatcher field-unit pins and the one-time device-location preview now show their title and explanatory snippet in the map status area and expand the same sheet.
- Prevented MapLibre's default InfoWindow from appearing for responder/device markers, avoiding a second, inconsistent detail surface. Stale responder text remains explicit that the coordinate is last known and must be confirmed with dispatch.
- Unknown marker types remain unhandled rather than being assigned invented behavior. Marker data, freshness thresholds, location permissions/sharing, camera behavior, routing, and backend contracts are unchanged.
- Validation: not run per the requested commit cadence. Review marker taps, stale warnings, and screen-reader announcements on-device before merge.

# GPS map header — remove remaining search-field silhouette

- **Review finding:** After removing the full-width header container, the title still sat inside a weighted, elongated rounded Surface. On a narrow map header it continued to resemble an inactive search field, recreating the same misleading visual affordance at a smaller scale.
- **Change:** Made the title backing content-sized with a maximum width, reduced its padding and corner radius, and retained a high-contrast local surface for legibility over both light and dark map tiles. The back, retry/offline, and locate actions remain separate controls with their existing touch targets.
- **Layout behavior:** The title no longer expands to consume all remaining row width; actual header height continues to drive native compass placement, so the compass follows the compacted layout.
- **Preserved:** GPS capture, permissions, marker rendering, map gestures, route previews, attribution, role visibility, and backend contracts.
- **Validation:** Not run per the requested commit cadence. Verify the header at 320 dp width, with/without Retry map, and over light/dark tiles on-device before merge.

# GPS map research and rendering refinement

- **Compass placement:** Replaced the fixed 180–224 dp guess with placement derived from the measured bottom edge of the actual Compose header plus a small gap. This adapts automatically when filter chips appear/disappear, the device rotates, or available window height changes. A safe initial fallback is retained until the first layout measurement; style retry reuses the latest measured position.
- **Marker refresh behavior:** Removed the 15-second freshness tick as a direct trigger for full MapLibre annotation teardown/recreation. Marker snippets now use minute-granularity age text (with an explicit under-one-minute label) and a refresh key that changes only when displayed age or the Fresh/Aging/Stale classification changes. Sheet freshness counts still refresh on the existing 15-second cadence; changed incident/responder data, selection, device preview, and route changes still redraw the map.
- **Why:** MapLibre exposes compass placement through pixel margins and supports positioning its native controls independently; Android Compose layout measurement provides the actual rendered dimensions. Android accessibility guidance recommends at least 48 dp interactive targets; the existing map controls retain their current sizing.
- **Research sources:** [MapLibre Android UiSettings](https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.maps/-ui-settings/index.html) documents compass gravity/margins and attribution/logo placement; [MapLibre Android configuration](https://maplibre.org/maplibre-native/android/examples/configuration/) documents native map controls; [Android Compose insets guidance](https://developer.android.com/develop/ui/compose/system/material-insets) explains that custom layout/inset handling must be based on actual component placement; [Android touch-target guidance](https://support.google.com/accessibility/android/answer/7101858) recommends 48 dp targets.
- **Preserved:** Map provider/style, native MapLibre attribution and logo, gestures, map camera rules, GPS permissions/capture, location sharing, responder freshness thresholds, routing, incident visibility, and backend contracts.
- **Validation:** Not run, per the requested commit cadence. Review compass position on short/tall layouts and confirm markers do not flicker during idle 15-second refreshes on a device before merging.

# GPS map overlay contrast and compass clearance

- **Review finding:** Removing the faux-search container also removed the only backing surface behind the back affordance and map title. Those controls were left directly on variable map imagery, making their contrast dependent on whichever tile happened to sit underneath. The native MapLibre compass also used a top margin that could intrude into the two-row header/filter area on shorter map windows.
- **Implementation:** Kept the full-width faux-search bar removed. Restored contrast only where needed: a compact tonal back button, a small title surface, and a tonal retry action. Existing location action and contextual filter chips retain their own compact surfaces. Moved the native compass lower and made its responsive bounds account for the header and filter row.
- **Scope:** GPS map overlay presentation and compass placement only. Map content, map gestures, camera behavior, attribution, GPS capture, permissions, routing, and incident data are unchanged.
- **Validation:** Not run per the requested incremental-commit cadence; inspect contrast, compass clearance, and overlap on short and tall devices before merging.

# Remove GPS map faux-search header container

- Removed the full-width rounded, elevated Surface surrounding the GPS map title and controls. It looked like a search field despite having no search function and visually competed with the map.
- Kept the back action, map title, offline/retry state, location action, and contextual incident/field-unit filter chips. The controls now sit directly over the map rather than inside a large faux-search bar.
- Validation: not run per the requested incremental-commit cadence; verify text/control contrast over varied map tiles on-device.

# GPS map filter touch targets

- Increased the Incidents and Field units map filter chips to a 48 dp minimum height, aligning their tap area with the other primary map actions and improving reachability on touch devices.
- Scope: filter control sizing only. Filter behavior, map camera actions, incident visibility, and responder data are unchanged.
- Validation: not run per the requested incremental-commit cadence; device review remains outstanding.

# GPS field-unit list touch targets

- Raised each actionable dispatcher field-unit location row to a minimum 48 dp height so its map-centering action is reliably reachable on compact screens and easier to tap without changing the freshness details or interaction.
- Scope: GPS map sheet presentation only. Responder location data, freshness rules, camera behavior, permissions, routing, and backend contracts are unchanged.
- Validation: not run per the requested incremental-commit cadence; device and accessibility review remain outstanding.

# GPS camera actions wait for map readiness

- Added a shared readiness guard for camera-focused actions from the Incidents and Field units controls and incident detail cards.
- When map data/style is still initializing or recovering, the action now announces that state instead of silently issuing a camera animation against an unavailable map.
- Empty-list feedback and selection behavior remain unchanged; map loading, retry, permissions, location sharing, routing, and backend behavior are untouched.
- Validation: not run per the incremental-commit cadence; build and device review remain outstanding.

# GPS dispatcher field-unit list interaction

- Made each dispatcher field-unit location entry a clearly accessible map-centering action. Selecting an entry now centers the map on that responder's reported coordinate and updates the live sheet status.
- Preserved freshness age, accuracy, and stale-position warnings; stale entries explicitly state that the centered position is last known and must be confirmed with dispatch.
- If the map/style is not ready, the action reports that state rather than silently appearing to work.
- Scope: dispatcher GPS presentation and map camera focus only. Location collection, polling, permissions, responder sharing, freshness thresholds, and backend behavior are unchanged.
- Validation: not run per the incremental-commit cadence; device and accessibility review remain outstanding.

# GPS dispatcher empty-state accuracy

- Corrected the dispatcher map sheet's no-incident message when field-unit location reports are still available. It now directs dispatchers to review field-unit freshness below instead of incorrectly saying there are no incident or field-unit locations.
- Scope: empty-state copy only. Field-unit visibility, freshness classification, map pins, camera framing, permissions, location sharing, and backend behavior are unchanged.
- Validation: not run per the incremental-commit cadence.

# GPS map accessibility description accuracy

- Updated the MapLibre view's screen-reader description so it no longer claims the map is centered on Tacloban City after users pan, zoom, or the app frames other incident locations.
- Kept the role-specific instructions for selecting incident pins and reviewing the bottom sheet, including dispatcher responder-freshness context.
- Scope: accessibility wording only. Initial camera target, map gestures, GPS capture, marker data, permissions, routing, and location sharing are unchanged.
- Validation: not run per the incremental-commit cadence; screen-reader/device review remains outstanding.

# GPS map selection and expanded-sheet controls

- Selected incident markers now use a larger pin asset variant. The annotation renderer observes selectedIncidentId, so selection changes redraw the marker immediately and the active pin is easier to distinguish when several incidents are nearby.
- The floating fit-all control is hidden while the details sheet is expanded, avoiding a control that would otherwise sit beneath the sheet. An equivalent accessible fit-all action is placed in the expanded sheet header, where it remains reachable.
- Marker tap behavior, incident selection, map framing, sheet navigation, permissions, location sharing, stale-location handling, routing, and backend contracts remain unchanged.
- Validation: not run per the requested commit cadence; visual/device review is still needed for overlapping markers and narrow sheet headers.

# GPS map research implementation — camera, compass, recovery

- Camera framing: Replaced the uniform bounds inset with asymmetric, density-aware pixel insets. The top reserves room for the header/filter controls; the bottom reserves the measured bottom-sheet obstruction plus breathing room. Insets are capped to preserve a usable viewport on short windows and expanded sheets. If sheet measurement is not ready, the calculation falls back to the existing 120 dp collapsed-sheet height.
- Compass: Extracted compass positioning into a shared helper and made its top margin respond to rendered map height, bounded between 144 dp and 196 dp, rather than always using a fixed 176 dp.
- Map recovery: Added a user-triggered “Retry map” action when MapLibre reports a style/data loading failure. It reuses the existing OpenFreeMap style, resets existing loading/error flags, and restores compass setup after style reload. It does not change providers or network policy.
- Regression coverage added: Pure unit tests cover normal camera insets, expanded-sheet capping, fallback sheet geometry, and invalid dimensions/density.
- Research basis: MapLibre documents asymmetric newLatLngBounds padding and states that bounds padding does not persist to later camera transformations; Android documents that bottom-sheet offsets are pixel values initialized after layout; Android adaptive guidance recommends adapting layouts to available window dimensions. Sources: https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.camera/-camera-update-factory/new-lat-lng-bounds.html ; https://developer.android.com/reference/kotlin/androidx/compose/material3/SheetState.html ; https://developer.android.com/develop/adaptive-apps/guides/use-window-size-classes
- Scope: No incident data, GPS permission, consent, location-sharing, routing, backend, role visibility, or marker freshness rules changed.
- Validation: Not run per the incremental-commit workflow. Device review remains necessary for actual overlay geometry and retry behavior.

# GPS map control icon refinement

- The single fit-all control now uses the map-location pin icon rather than the device “my location” reticle. This better communicates that it frames all currently visible map points, not just the user's device position.
- No camera behavior or GPS capture behavior changed. Validation not run per the incremental-commit workflow.

# GPS map follow-up — visible tile-load failure state

- **Finding:** A MapLibre style/tile load failure updated the bottom-sheet status, but the full-screen map header only showed an error chip when Android reported no validated internet. A provider/style failure while the device remained online could therefore leave a blank map without a visible explanation.
- **Change:** The header now also displays a compact “Map unavailable” error chip whenever the existing MapLibre load-failure state is active. Its accessibility description explains that incident details remain available. The existing “Offline” chip remains for connectivity loss.
- **Scope:** Reuses the existing map-load listener state; no retry loop, provider switch, tile-source change, pin behavior, or network policy was introduced.
- **Validation:** Not run per the incremental-commit workflow.

# Current handoff — 2026-11-17: GPS map interaction simplification

- **Finding:** The full-screen map exposed separate zoom-in and zoom-out buttons alongside a fit-locations action. This added three stacked controls and duplicated gestures already available directly on the map; the zoom buttons were also a previously identified UI distraction.
- **Change:** Replaced the stack with one 56 dp floating fit-locations control using the familiar location-target icon. It remains disabled until the map style is ready and continues to frame the same role-appropriate visible locations. Removed the now-unused explicit zoom handlers.
- **Scope:** Presentation and map-camera affordance only. Pin rendering, map gestures, GPS capture, route previews, incident selection, and location permissions are unchanged.
- **Validation:** Not run per the incremental-commit workflow; verify on a device that the single control is reachable above the sheet and frames the expected pins for each role.

# Current handoff — 2026-11-17: remove duplicate full-screen map attribution overlay

- **Finding:** The GPS map manually overlaid a second `© OpenMapTiles · © OpenStreetMap contributors` label while the map drawer already provided a detailed attribution link. The map uses MapLibre with OpenFreeMap; OpenFreeMap documents that MapLibre automatically displays the required attribution control.
- **Implementation:** Removed only the app-authored bottom-right duplicate text overlay. Kept the drawer's detailed attribution link and left MapLibre's native attribution control enabled. This preserves map-data credit without stacking a redundant app-level label over the emergency map.
- **Scope:** Removed duplicate presentation only. No map style, provider, tile source, attribution settings, navigation, or GPS behavior changed.
- **Validation:** Not run per incremental-commit instruction; no build, emulator, or device behavior is claimed.
- **References:** OpenFreeMap attribution guidance; OpenMapTiles attribution guidance.
- **Next action:** Continue focused client UI refinements on PR #334; consolidate validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: preserve GPS map status context in collapsed sheet

- **Finding:** The collapsed map sheet forced its status/supporting message onto one line. Longer operational messages (such as location-permission guidance and dispatcher field-unit freshness) were routinely ellipsized.
- **Implementation:** Allow the collapsed map summary up to two lines while retaining ellipsis for narrow windows and unusually long messages.
- **Scope:** Summary text layout only. Map state, GPS permissions, incident visibility, routing, and sheet expansion behavior are unchanged.
- **Validation:** Not run per incremental-commit instruction; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused client UI refinements on PR #334; consolidate validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: accessible GPS map loading feedback

- **Objective:** Ensure assistive-technology users receive the same map-loading feedback that sighted users see.
- **Finding:** The centered map loading indicator displayed a message visually, but did not expose the loading message as a polite live-region announcement.
- **Implementation:** Merge the loading indicator and its text into one polite live region so the loading state is announced without repeatedly interrupting higher-priority speech.
- **Scope:** Loading-overlay semantics only. Map loading lifecycle, error handling, map interaction, and GPS behavior are unchanged.
- **Validation:** Not run by request for incremental commits; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused client UI refinements on PR #334; perform consolidated validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: GPS map camera control loading state

- **Objective:** Prevent map camera actions from appearing interactive before the map style is ready to receive them.
- **Finding:** Zoom and fit-visible-locations controls remained enabled while MapLibre was loading; tapping them only produced a transient “map is still loading” message.
- **Implementation:** Tie all three camera buttons to the existing `mapStyleLoaded` state. They remain visible in their stable map positions but are disabled until camera operations are available.
- **Scope:** Camera-control interaction state only. Map rendering, GPS capture, incident pins, camera framing, routing, and sheet navigation are unchanged.
- **Validation:** Not run by request for incremental commits; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused client UI refinements on PR #334; perform consolidated validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: authentication form wide-screen readability

- **Objective:** Keep sign-in and requester registration fields comfortably readable on tablets and desktop-sized Android windows.
- **Finding:** The authentication card expanded to the full available width on large windows, creating unnecessarily long form fields and scan lines.
- **Implementation:** Constrain the centered authentication card to a 520 dp maximum while retaining full available width on narrower phones.
- **Scope:** Authentication layout only. Validation, account roles, password handling, session state, and repository behavior are unchanged.
- **Validation:** Not run by request for incremental commits; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused client UI refinements on PR #334; perform consolidated validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: chat attachment preview responsiveness

- **Objective:** Keep image selection responsive by avoiding bitmap decoding on the Compose UI thread.
- **Finding:** The selected chat attachment preview decoded up to the accepted 5 MB image payload synchronously inside composition, which could cause a visible pause on slower devices.
- **Implementation:** Move preview bitmap decoding into a keyed `produceState` coroutine on `Dispatchers.Default`; changing or clearing the attachment cancels/restarts the keyed work and updates the preview state.
- **Scope:** Local attachment-preview rendering only. Image validation, upload, message identity/retry behavior, and conversation permissions are unchanged.
- **Validation:** Not run by request for incremental commits; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused client UI refinements on PR #334; perform consolidated validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: notification refresh timestamp readability

- **Objective:** Keep notification synchronization information readable and consistent with the inbox's localized date formatting.
- **Finding:** When realtime was connected, the status panel displayed the raw ISO-8601 server-refresh timestamp, unlike the human-readable timestamps used on notification cards.
- **Implementation:** Format the last successful server refresh through the existing locale- and device-time-zone-aware notification time formatter; retain the existing fallback when no refresh has succeeded.
- **Scope:** Notification status presentation only. No realtime lifecycle, refresh cadence, notification read state, navigation, or backend behavior changed.
- **Validation:** Not run by request for incremental commits; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused client UI improvements on PR #334; perform consolidated validation after implementation changes are complete.

---

# Current handoff — 2026-11-17: dispatcher active-queue accuracy

- **Objective:** Make the dispatcher's “Active incidents” section match the actual active-incident count and provide a useful empty state.
- **Finding:** The overview counted only statuses marked active, but the list displayed every non-pending incident, which could place completed or cancelled records under an “Active incidents” heading.
- **Implementation:** Derive one active-incident collection from the model's existing `isActive` status rule, use it for both the overview count and active list, clarify the section subtitle, and show a calm empty-state explanation when no active incidents exist.
- **Scope:** Dispatcher presentation/filtering only, reusing the existing status classification. No incident status transitions, assignment, claiming, API, database, or dispatch permissions changed.
- **Validation:** Not run by request for incremental commits; no build, emulator, or device behavior is claimed.
- **Next action:** Continue focused role-screen UI refinements on PR #334; run a consolidated validation cycle after the implementation set is frozen.

---

# Current handoff — 2026-11-17: responder active-response hierarchy

- **Objective:** Make the responder's active incident workload easier to scan without changing assignment or response workflows.
- **Implementation:** Add a distinct section heading before the active response cards, with concise supporting text that explains what the section contains.
- **Scope:** Presentation-only change in the responder screen. No claiming, status transitions, location sharing, routing, permissions, API, or database behavior changed.
- **Validation:** Not run by request for incremental commits; no emulator/device review is claimed.
- **Next action:** Continue refining role-specific client screens and preserve emergency-critical details.

---

# Current handoff — 2026-11-17: requester active-emergency accessibility

- **Objective:** Make the requester's current emergency state easier to navigate with assistive technology without changing incident actions or status rules.
- **Implementation:** Expose the active-emergency card as a polite live region so status/description changes can be announced, and mark its title as a semantic heading for screen-reader navigation.
- **Scope:** Requester presentation semantics only. No SOS submission, editing/cancellation, messaging, status polling, GPS, API, or database behavior changed.
- **Validation:** Not run by request for incremental commits; no emulator/device accessibility review is claimed.
- **Next action:** Continue requester form and role-specific screen refinements on this dedicated PR branch while preserving emergency-critical information.

---

# Current handoff — 2026-11-17: shared client UI polish

- **Objective:** Establish a more consistent, readable visual and accessibility baseline across requester, responder/driver, and dispatcher screens through shared Compose components.
- **Branch:** `agent/client-ui-polish-2026-11-17`.
- **Implementation:** Refine shared screen-header hierarchy and allow two-line supporting text; expose screen and section titles as accessibility headings; increase section and banner spacing; remove persistent neutral borders from unselected incident cards while retaining a clear selected state; use theme-aware incident status pills in cards and history rows; add subtle resting card elevation; constrain long incident-type titles without truncating emergency descriptions or location/access notes.
- **Scope:** Shared Android UI components only. No role permissions, incident workflow, GPS behavior, API, database, routing provider, or production configuration changed.
- **Validation:** Not run by request; this incremental UI task is being committed without running checks. No emulator/device visual review is claimed.
- **Next action:** Continue screen-specific requester, responder/driver, dispatcher, and adaptive-pane refinements on this dedicated PR branch. Keep GPS map full-screen and preserve all emergency-critical content.

---

# Current handoff — 2026-11-17: constrain wide-screen role content

- **Objective:** Improve Android large-window readability across requester, responder/driver, and dispatcher screens without changing compact phone layouts or the full-screen map.
- **Branch:** `agent/constrain-wide-screen-content`.
- **Finding:** The navigation rail now adapts to medium/expanded windows, but role content still fills all remaining horizontal space. Long descriptions and operational cards can stretch excessively on large tablets or resizable desktop windows.
- **Implementation:** Constrain non-map role content to a centered maximum width of 960dp in both rail and bottom-navigation layouts. This also covers wide, short-height/resizable windows that retain the bottom bar. The content remains fluid below that width; the dedicated GPS Map branch remains full-window and unconstrained.
- **Regression coverage:** Extended `tools/test_adaptive_multi_pane_scaffolds.py` to require the centered max-width container and verify that the map branch remains full-screen.
- **Research basis:** Android's current adaptive-layout guidance explicitly recommends setting a maximum width on content/components to prevent stretching, using containment/panes, and adapting based on window size. Material guidance also warns that overly long lines become difficult to read. Sources: https://developer.android.com/design/ui/mobile/guides/layout-and-content/adapt-layout ; https://developer.android.com/develop/adaptive-apps/guides/adaptive-dos-and-donts ; https://developer.android.com/codelabs/adaptive-material-guidance
- **Commits:** `3820c09709e2164ef202c0f1b6f5195c257272a4` (centered max-width content); `5e22b278f5cf296c6d9e24926a85773b0ade4957` (initial adaptive layout regression coverage); `43f8c676049eb03a1433c5fbe7a1e778e3bcfc4d` and `dec67eeb961fb1fb9e0e841388dc18b24f86f575` (cover short-wide bottom-navigation layouts too).
- **Validation:** Pending exact-head CI and Android build. No emulator/device visual review has been run.
- **Scope boundary:** No role navigation behavior, map viewport, backend, database, or production/deployment behavior changed.
- **Next action:** Validate the exact PR head, then continue with screen-specific tablet/landscape improvements.

---

# Current handoff — 2026-11-17: responder status transition confirmations

- **Objective:** Align the native responder/driver status UI with the repository's role-based wireframe specification.
- **Branch:** `agent/responder-status-confirmations`.
- **Finding:** The current UI required a confirmation before starting an en-route response (which also handles location-sharing permission), but advanced later statuses directly through `vm.advance`.
- **Implementation:** Every later transition now opens a confirmation dialog before calling `vm.advance`. The resolved transition has a distinct “Confirm response completion?” title and explicit instruction to mark resolved only when the responder's assigned response is complete. The dialog explains that per-unit status is shared with dispatch and the requester, while the overall request reflects team progress. Before allowing confirmation, it re-reads the latest incident and verifies that the captured per-unit status is unchanged and the requested transition is still valid; stale dialogs are disabled and explain that the responder must refresh. The specialized en-route/location-sharing dialog remains unchanged.
- **Regression coverage:** Added `tools/test_responder_status_confirmation.py` and wired it into `.github/workflows/ci.yml`.
- **Research basis:** The repository's `docs/wireframes/DESIGN_SPEC.md` requires deliberate confirmation for responder status progression and stronger confirmation for resolution. ITU-T F.760.2 (2024) recommends clear feedback, role/task-contextualized information, and reduced cognitive workload for emergency-response systems: https://www.itu.int/epublications/fr/publication/itu-t-f-760-2-2024-04-guidelines-for-user-interface-in-emergency-response-support-systems
- **Commits:** `61d75bf18eeae97aea29f085d3a5d248e18e76dc` (status confirmation UI); `c51f35396c78c6dfb2b74f1e6594d26e0946257f` (regression contract); `a9fde3b4048405de2155dba4c9be8c2d69a41f38` (CI integration); `8bf6465df81ca547ef3af9e3b82b28ec1bc52437` and `1a8349ea84a84ae341cbccdeb432ecd6207ab67b` (clarify that the resolution action applies to the individual responder, not the whole incident); `24e55be33d21f1aba7ce0568cfb909e4aeb86967` and `9c84ed72174b4ffe73d85de007cd4670f8c3bfaa` (revalidate current status and next-step legality before confirmation); `afbb630322c2dfdb59b8465c44f328d8bfa5484f` and `54bcbc5a7f800b0b8dd9bbe1ac6f78be8f91fa55` (align the regression contract with the stale-state dialog and conditional close label); `c49077f7be9488efa1cbc52e8e5433a283fcd94b` (merge already-validated main changes without force-pushing).
- **Validation:** Pending exact-head CI and Android build. No emulator/device UX test has been run.
- **Scope boundary:** No backend status rules, assignment permissions, location sharing, database, production, or deployment behavior changed.
- **Next action:** Validate exact PR head, then inspect dispatcher and remaining role-specific wireframe gaps.

---

# Current handoff — 2026-11-17: requester SOS review simplification

- **Objective:** Improve the actual Android requester emergency-reporting UI against the repository's own wireframe specification.
- **Branch:** `agent/requester-sos-single-review-action`.
- **Finding:** The review stage already displayed the emergency type, details, location source/freshness, and landmark. Its `Confirm SOS` button then opened a second modal that repeated those same details before `Send SOS`.
- **Implementation:** The review screen now contains the single explicit `Send SOS` action. The redundant second confirmation dialog was removed; the safety warning “Only send if help is needed now” remains on the review screen. The one-time-location disclosure was retained on the review page. The location step now requires an explicit acknowledgement that the one-time pin or landmark will be shared with dispatch and the assigned response team; the acknowledgement resets after a confirmed SOS or discarded draft and is not restored from draft data. Sending remains disabled unless an emergency type is selected, current incident status is confirmed, no refresh is running, location capture is inactive, and pending-SOS verification is complete without error.
- **Regression coverage:** Added `tools/test_requester_sos_single_review_action.py` and wired it into `.github/workflows/ci.yml`.
- **Research basis:** The repository's `docs/wireframes/DESIGN_SPEC.md` defines a review-and-confirmation stage with a separate deliberate send action. ITU-T F.760.2 (2024) recommends simplified information presentation and reduced cognitive workload in emergency-response interfaces. Material Design confirmation guidance supports meaningful confirmations but says not all actions warrant another confirmation; this screen already provides a complete final review. Sources: https://www.itu.int/epublications/fr/publication/itu-t-f-760-2-2024-04-guidelines-for-user-interface-in-emergency-response-support-systems ; https://m1.material.io/patterns/confirmation-acknowledgement.html
- **Commits:** `32a2d4342b011b5f031a08a2683df3fed04482c6` (single review action); `db73b611f4e13d72170ee9967308df3a482ad8e4` (keep safety warning); `13d2b9b6892fcd7ed2924ee46618d9d7ffab57e4` (initial regression contract); `8c93642d9a73b0f85726703bdbcc3c47a76ec894` (CI integration); `83e01e84e6df4c038d5b3080c5a3c0ad6f788082` (retain one-time location disclosure and current-status gating); `dd39197c84f7ade543704441e3d0b9f3fd15d0a3` (extend regression assertions); `18ca920a2061a672f1060a4bd43b923521e2aae1` (location-sharing acknowledgement); `4efaa427ec4fdf77355cb85b460a343da7d98c6c` (acknowledgement regression assertions); `17118cfd89e060eb04bdf50a683021cfbe3b65e0` and `ef97e1405de2b4864b0d227727f63c959dfec5bb` (preserve the existing canonical location-disclosure wording required by the provenance regression contract).
- **Validation:** Pending exact-head CI and Android build. No emulator/device UX test has been run.
- **Scope boundary:** No backend, database, production, permissions, or deployment changes.
- **Next action:** Inspect exact-head checks and review, then continue role-screen improvements using the in-repository wireframes.

---

# Current handoff — 2026-11-17: adaptive navigation and role-shell UI refinement

- **Objective:** Improve the actual Android application UI using the existing Kotlin/Jetpack Compose source and the uploaded TACResQ wireframe design references.
- **Branch:** `agent/adaptive-navigation-medium-window`.
- **Implementation:** `RoleShell.kt` now switches from bottom navigation to a navigation rail at medium-width windows (600dp+) when height is at least 480dp. Compact and short-height windows retain bottom navigation. This aligns the breakpoint with Android's current adaptive guidance rather than reserving the rail only for expanded-width (840dp+) windows.
- **Regression coverage:** Added `AdaptiveNavigationPolicyTest.kt` for compact, medium, expanded, and short-wide window cases. Updated `NavigationInstrumentedTest.kt` to expect the actual Messages destination instead of the obsolete Alerts label.
- **Research:** Android Developers adaptive-app guidance recommends bottom navigation for compact windows and navigation rail for medium/expanded windows; adaptive layouts should respond to app-window dimensions. Compose accessibility guidance recommends minimum 48dp touch targets. References: https://developer.android.com/develop/adaptive-apps/guides/adaptive-dos-and-donts ; https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation ; https://developer.android.com/guide/topics/ui/accessibility/apps
- **Commits:** `2b08cb497a791b4c0bd80704d0efba5a1d7bda5f` (adaptive breakpoint); `713aa5668ef573029fce5a11ba66753540361f70` (unit tests); `3638a04cac1a4e2290d4101b3b0d0f830b1ec945` (instrumented navigation test label).
- **Validation:** Not yet run; PR CI will provide exact-head validation. Physical-device/emulator visual review is not run.
- **Scope boundary:** No backend behavior, permissions, live Supabase state, or deployment configuration changed.
- **Next action:** Inspect the exact PR head and CI, then continue with the next high-impact screen-level improvement using the requester/responder/dispatcher wireframes.

---

# Current handoff — 2026-11-16: comprehensive review + durable chat outbox tests

- **Active PR:** [#312 Persist incident chat text retries across app restarts](https://github.com/RamProjector/TACResQ-School-Project/pull/312).
- **Current branch:** `agent/durable-chat-text-outbox`; latest commit after review follow-up: `f88c41c01c9684cd4f92e922ca5e34f427e8ffd9`.
- **Review follow-up:** added `SessionStorePendingChatPersistenceTest.kt` covering encrypted outbox restoration after store recreation/logout, account isolation, rejection of replacement content, and matching-ID-only clearing. Extended `test_android_chat_contract.py` to require these tests. These instrumentation tests compile in CI but are not executed on an emulator by the current workflow.
- **Prior exact-head CI evidence (before the two test commits):** at `e4e37d5431f6013a2cd030d024bb7df7ba3a995e`, source checks, clean PostgreSQL migration replay, Laravel/dashboard integration, RPC grant contract, static UI/UX review, repository security guardrails, CodeQL Web/Actions, and CodeQL Android passed. Android debug/Supabase debug builds, JVM unit tests, instrumentation-test compilation, and lint passed; release APK build was still running at last inspection. CodeQL aggregate was neutral because the `quality-assurance.yml:security` configuration was not found. CodeRabbit skipped due manual review being required for this zero-star OSS repo. All checks must be re-read on the new exact head before merge.
- **PR review notes:** server idempotency is already enforced by `(sender_id, client_message_id)`; the new local record is encrypted and account-bound. No backend migration is needed. Image attachment bytes/retry persistence remains deliberately separate. Do not merge until exact-head checks finish and the new instrumentation test compiles.
- **Read-only live Supabase audit (project `kttguamhznoflzagfutr`; no writes):** checked migrations, table metadata, function grants/search paths, RLS policies, storage bucket, extensions, and advisors. Live migration versions match checked-in main migration files through `20261116042927_responder_incident_claiming`. Chat attachment bucket is private with a 5 MiB limit and JPEG/PNG/WebP allowlist; storage policies bind paths to the authenticated profile and incident-chat access. `pg_cron` and `pg_net` are absent; only Vault was present among the queried dispatch extensions, so production Cron FCM dispatch remains inactive.
- **Supabase advisor findings:** leaked-password protection is disabled (warning); 18 public SECURITY DEFINER functions are callable by authenticated users, but sampled function bodies enforce `auth.uid()`/role/ownership and none of these RPCs is executable by anon. Five no-policy tables have direct grants revoked from anon/authenticated and are accessed through guarded functions. `api_units` is the one exposed SECURITY DEFINER function whose configured search path still includes `public, auth`; harden to a minimal search path in a separate migration after reviewing the complete definition. Performance advisor reports four unindexed foreign keys, six RLS initplan warnings, and nine unused indexes; do not drop unused indexes based on a low-traffic prototype alone.
- **System-wide review findings:** `PROJECT_ANALYSIS.md` is stale and contradicts current README/roadmap capabilities and live metadata. `backend/README.md` describes OSRM-only routing while `backend/src/config/tacru.php` and routing docs set Geoapify as default. GPS provenance stores only `gps/manual/none`; the Android `GeoFix` and incident schema do not retain the actual location provider name/version. Route preview remains disabled by default; FCM delivery is best-effort and not operationally activated. Physical-device QA issue #24 remains open.
- **No production side effects:** no Supabase migration, data mutation, extension activation, Vault secret, Render setting, Cron job, FCM send, or deployment was performed.
- **Next action:** verify CI on the new exact head, then continue the highest-risk system review/fix in a separate focused PR. Preserve the no-paid-services and no-production-change boundaries.

---



# Current handoff — 2026-11-16: Android FCM permission reconciliation

- **PR #311:** [Reconcile Android FCM registration with notification permission](https://github.com/RamProjector/TACResQ-School-Project/pull/311) — merged by squash at `ef28bf21d311a480b144c0c39163500282edef58`.
- **Implementation:** FCM token registration now requires Android runtime notification permission (Android 13+), app-wide notification availability, and an enabled TACResQ alert channel. If alerts are unavailable, the app unregisters the server-side token and retains local retry state if cleanup fails. Registration is reconciled on app resume and immediately after permission is granted.
- **Validation:** Exact-head TACResQ CI passed Android debug/release builds, source checks, clean PostgreSQL migration replay, and Laravel/dashboard integration. Security guardrails, Android and Web/Actions CodeQL, static UI/UX review, and RPC grant contract all passed. Manual code review found no reason to change the existing data-only payload or recipient-profile guard.
- **Safety boundary:** No FCM priority increase, auto-rendered notification payload, live notification send, Supabase mutation, production Cron activation, or Render environment change was made. The in-app inbox remains authoritative.
- **Remaining device gate:** Manually test permission grant, revoke from Android Settings while signed in, app resume/token cleanup, sign-in again after regrant, channel disabled, app-wide notifications disabled, account switching, and Doze on a physical Android device. CI builds do not prove these OS-level behaviors.
- **Next implementation candidate:** After device validation, assess high-priority data-only FCM for urgent user-visible alerts. Preserve the client-side recipient-profile check; do not use system-rendered notifications unless account-isolation and permission behavior are redesigned and validated first.
- **Production dispatch remains inactive:** PR #310's endpoint is deployed but fail-closed until the operator explicitly authorizes configuring Render/Vault secrets and enabling conditional Supabase Cron. No production configuration was applied.

# Current handoff — 2026-11-16: FCM queue dispatch trigger

- **Objective completed in code:** add a private, payload-free HMAC-authenticated endpoint at `POST /internal/fcm/dispatch` that invokes the existing FCM delivery-ledger dispatcher with a fixed batch size of three.
- **PR #310:** [Add signed Supabase Cron FCM dispatch trigger](https://github.com/RamProjector/TACResQ-School-Project/pull/310) — merged by squash at `c13dfbb3c3798a84aacdbc732a20aa6985212647`.
- **Render deployment:** `dep-dbt8pl49v7es73cnk1o0` is live on commit `c13dfbb3c3798a84aacdbc732a20aa6985212647`. Render build and deployment both succeeded.
- **Security:** the endpoint requires HMAC-SHA256 over a five-minute timestamp, UUID request ID, and exact empty JSON body; rejects caller-supplied query/body parameters and replays; uses a five-per-minute throttle and a single-instance file-cache lock; never accepts notification IDs, recipients, tokens, or message content.
- **Validation:** exact-head TACResQ CI passed, including Laravel feature tests, dashboard integration, Android debug/release builds and lint, source checks, and clean PostgreSQL migration replay. Security workflow (CodeQL Web/Actions and Android, repository guardrails), RPC grant contract, Render smoke, frontend review, and deterministic automated code review all passed. Automated review reported 0 findings. CodeRabbit did not complete a substantive incremental review.
- **Free-tier design:** [FCM Supabase Cron trigger guide](docs/FCM_SUPABASE_CRON_TRIGGER.md) documents Supabase Vault + pg_cron + pg_net. Cron checks the delivery ledger every minute but contacts Render only when new, retry-due, or expired-lease work exists, so it does not keep the free Render service awake while idle.
- **Production configuration intentionally NOT applied:** read-only verification found `pgcrypto` installed but `pg_cron` and `pg_net` absent. No Vault secrets, `FCM_DISPATCH_WEBHOOK_SECRET` Render variable, Cron job, live notification, or database migration was created/applied. The live due-delivery-pair query currently returns 0.
- **Next gate:** after operator authorization and test-device readiness, add the same high-entropy HMAC secret to Render and Supabase Vault, enable pg_cron/pg_net, create the conditional job, then verify real FCM delivery with a dedicated test account/device. Keep the in-app inbox authoritative; FCM is best-effort only.
- **Additional Android delivery limitation:** the sender currently uses data-only FCM messages with default normal priority; Firebase notes these may be delayed during Doze. Do not switch to auto-rendered notifications because the Android client validates the recipient profile before display. Review [FCM_SETUP.md](docs/FCM_SETUP.md) before changing priority; notification-permission/token reconciliation and real Doze/device testing are required first.

---

# Current handoff — 2026-11-15: responder incident claiming & security settings completion

- **Objective:** Complete the responder incident claiming workflow, password recovery, theme switcher, privacy notice (RA 10173), step-up security toggle, and emergency help guide across the TACResQ app.
- **Branch:** `main` (commit `27ac1312`).
- **Implementations Completed & Verified:**
  - **Responder Incident Claiming:** `20261115120000_responder_incident_claiming.sql`, `api_claim_incident` atomic FOR UPDATE locking, `api_set_incident_claimable`, `api_claimable_incidents`, `Models.kt`, `TacApi.kt`, `SupabaseTacApi.kt`, `FakeTacApi.kt`, `TacRepository.kt`, `ResponderScreen.kt`, and `DispatcherScreen.kt`.
  - **Password Recovery Request:** Provider-backed password recovery request dialog in `AuthScreen.kt` with non-enumerating feedback.
  - **App Appearance & Theme Switcher:** `ThemeMode` selector (`SYSTEM`, `LIGHT`, `DARK`) in `Theme.kt` and `AppRoot.kt` with live theme toggling.
  - **Privacy Policy Notice (RA 10173 & TACRU Standards):** In-app modal privacy notice in `AppRoot.kt` detailing controller identity, data collection scope, lawful bases, and data subject rights under RA 10173 / RA 10121.
  - **Step-Up Security & Account Deletion:** Historical prototype controls only; the local step-up toggle and requester deletion-request dialog are not current functionality. The current branch uses server-enforced MFA/WebAuthn for Admin lifecycle actions and no requester deletion request.
  - **Emergency Help & Operation Guide:** Interactive emergency help and system usage guide dialog.
- **Actual Validation Results (100% passing):**
  - Android Gradle build: `:app:assembleDebug` and `:app:assembleRelease` passed cleanly.
  - Android JVM unit tests: `:app:testDebugUnitTest` passed with 110 passing tests (0 failures).
  - Android debug lint: `:app:lintDebug` passed with 0 errors.
  - Python test suite: All 82 contract test scripts passed (including `check_android_source.py`, `test_responder_incident_claiming.py`, `test_workflow_security.py`).
- **Next Concrete Implementation Task:** Conduct physical-device QA verification on hardware/emulators for notification delivery, GPS accuracy, and background location tracking.

---

# Current handoff — 2026-11-13: live notification lookup and migration-history reconciliation

- **Live Supabase migration ledger:** Read-only verification confirms 30 applied migrations. The newer applied versions now include `20261105235009_persistent_in_app_notifications`, `20261105235016_fcm_delivery_attempts`, `20261107234752_notification_realtime_broadcast`, `20261108092044_incident_scoped_chat`, `20261108092648_incident_message_rate_limit_index`, `20261108092703_incident_chat_image_attachments`, and `20261112170112_add_my_notification_lookup`.
- **Repository alignment:** The corresponding seven migration files are renamed in this branch to those exact database version keys. SQL content is preserved; only filenames and the alignment contract are changed. The migration-history test now classifies 30 applied files and 9 unapplied files.
- **Notification lookup RPC:** `public.api_my_notification(bigint)` exists in the live database. Its body requires a signed-in profile and filters by both notification ID and recipient profile. Live ACL verification: `anon` cannot execute; `authenticated` can execute; direct `SELECT` on `public.user_notifications` is denied to both `anon` and `authenticated`. Function search_path is fixed to `pg_catalog`. The disposable PostgreSQL regression test verifies owner access, cross-profile non-disclosure, and no direct table access.
- **Advisor review after migration:** Health advisor returned no findings. Security advisor still reports 5 RLS-enabled/no-policy tables, 11 authenticated-callable SECURITY DEFINER RPCs (including this intentionally caller-scoped lookup), and leaked-password protection disabled. The five no-policy tables explicitly deny SELECT to `anon` and `authenticated`; their ACLs are limited to `postgres` and `service_role`. Performance advisor reports 4 unindexed foreign keys, 6 RLS init-plan warnings, and 9 unused-index candidates. No unrelated grants, policies, indexes, password settings, or paid-plan features were changed.
- **Still pending:** `20261108120000_allow_requester_pending_cancellation` is not in the live migration ledger. Do not apply it until separately reviewed and authorized. The remaining local pending migration files also remain unapplied.
- **PR #294:** `fix/notification-tap-identity-and-routing` remains a draft. The prior tested head `654c8e1c74eb5d21ba41752b113ceffc349cd019` had Android debug/release, clean PostgreSQL replay, Laravel/dashboard integration, source, RPC grant, and security checks passing; CodeQL summary was neutral because one workflow configuration was missing. Instrumentation tests were compiled but not run on a physical device/emulator. The new merge/reconciliation commit requires a fresh exact-head CI run. No device-verified crash fix is claimed.
- **Operational boundary:** No FCM delivery worker, live FCM send, Render configuration, deployment, or user/incident-row mutation was performed. The applied database change is DDL for the protected lookup RPC only.


## Verification refresh — 2026-11-13 (PR #294 head `249202d9073dfc663e5734e12825a92c6ad4353a`)

All automated checks on this exact head completed successfully:
- Source checks; Android debug and release APK builds; Android JVM unit tests; Android debug lint.
- Clean PostgreSQL replay of the Supabase migrations; Laravel/dashboard integration; RPC-grant contract.
- Repository security guardrails; CodeQL Android; CodeQL Web/GitHub Actions; static UI/workflow review; static security/correctness review; automated code review.

The Android workflow **compiled** instrumentation tests but did not execute them on an emulator or physical device. No notification tap/session-lifecycle device validation is claimed. The PR remains a draft and is not merged. Keep it open until the notification tap flow is manually verified on an Android emulator or physical device, including session isolation and process recreation; then mark ready for review and re-check the exact head before merge.

Artifacts were generated and uploaded by CI: demo-mode debug APK, Supabase-mode debug APK, and release APK. Release signing verification was skipped because signing was not configured; do not describe that APK as signed or production-ready.

---

# Current handoff — 2026-11-11: cross-layer error/fix history

- **Consolidated error/fix history:** [`docs/APP_BACKEND_SUPABASE_ERROR_FIX_HISTORY.md`](docs/APP_BACKEND_SUPABASE_ERROR_FIX_HISTORY.md) combines the requester recording/report with documented Android, Render/Laravel bridge, dashboard, Supabase, notifications/Realtime/FCM, offline, and relevant CI/build fixes. It distinguishes confirmed vs inferred causes, merged code from live deployment, and verified checks from device/live gaps. README links to it. This is comprehensive across the audited records, not a claim to capture every undocumented runtime error or every repo change.
- **Baseline:** PRs #279 (requester-local numbering/edit-coordinate tolerance and map controls), #291 (synthetic realtime reliability coverage), and this follow-up PR #292 are merged.
- **Verified cancellation root cause (read-only):** The live RPC `api_cancel_my_incident` exists, but its `UPDATE incidents SET status='cancelled'` passes through `tacresq_guard_incident_update`, whose live guard rejects requester pending-to-cancelled changes and raises the misleading “Incident is not assigned to this field unit” text. PR #292 adds a follow-up migration narrowly permitting only the owner requester, pending/unassigned incident, no assignment rows, and unchanged report/assignment fields; responder/driver status protections remain intact. Its isolated PostgreSQL replay regression exercised the cancel RPC.
- **Additional hardening:** Notification card title/body/event fields are normalized for missing/null JSON before Compose renders/routes them. Map pin artwork is reduced to 75% with its anchor padding preserved. The notification crash itself remains unconfirmed without a stack trace.
- **Chat blocker:** Read-only live schema inspection confirms `api_my_incident_messages` / `api_send_incident_message` are absent and `20261026200000_incident_scoped_chat`, `20261030130000_incident_message_rate_limit_index`, and `20261031130000_incident_chat_image_attachments` are not applied. This explains chat connection failures. No live schema or user/incident records were changed; the prior approval covered only the notification Realtime migration, not these changes.
- **PR:** [#292 — fix requester cancellation and polish emergency flow](https://github.com/RamProjector/TACResQ-School-Project/pull/292), merged at `88f63f89462b71bab617635f21f68c07c9dddd98` from exact PR head `2eb8b13baa835c947ddd3222b6e8c8706d12e2cd`.
- **Validation:** Exact-head TACResQ CI passed source checks, Android debug/release builds and JVM tests, clean PostgreSQL migration replay, and Laravel/dashboard integration; security (CodeQL and repository guardrails), frontend review, RPC grant contract, and automated code review passed. Aggregated PR status: 11 successful, 2 skipped (CodeQL neutral and CodeRabbit skipped), 0 failed, 0 pending. Focused local requester-cancellation/notification/map/edit/chat contracts, migration-history alignment, Python byte-compilation, and `git diff --check` also passed. No emulator/device test or live DB migration was performed.
- **Next:** Ask the user whether to apply the exact requester-cancellation migration and the three missing incident-chat migrations to the only TACResQ Supabase project, which may be production. Do not run them without explicit approval; no separate staging project exists. The notification crash still needs a sanitized stack trace for a definitive root-cause diagnosis.
- **Render FastAPI found:** Render lists `LifeLink-API` from `RamProjector/LifeLink` (`lifelink_fastapi/`, Python/Uvicorn, `https://lifelink-api-uzje.onrender.com`) separately from TACResQ’s Laravel/PHP service. TACResQ source points its optional bridge to `tacresq-school-project.onrender.com`; no LifeLink URL/reference was found. Release builds use direct Supabase. The services’ intended relationship is not established; no health probe or configuration changes were made.
- **Documentation update:** PR #293 (`agent/handoff-requester-cancellation`) contains the consolidated cross-layer history, README index link, and this handoff. Commit `acf771f17fd0ffad564108350af15ef79f00b111` adds the deeper notification-tap audit to `docs/APP_BACKEND_SUPABASE_ERROR_FIX_HISTORY.md`: FCM payload field loss, PendingIntent identity, `NEW_TASK | CLEAR_TOP` with default `standard` Activity behavior, missing MainActivity→Compose handoff, session/authorization requirements, test gaps, and acceptance criteria. This is a documentation-only commit; it does not claim the crash is fixed or alter app behavior.
- **Next implementation task:** Create a separate focused notification-tap reliability PR from the latest `main` after reviewing PR #293's final merge state. Implement stable notification identity and a lifecycle-safe, one-shot Activity-to-Compose event handoff; gate routing on session restoration and protected incident authorization; add PendingIntent/Activity/process-death/navigation regression coverage. Preserve default launch mode until task/back-stack tests justify any change. Do not mix app code into PR #293's documentation-only scope. Obtain sanitized Logcat/build/device details if the reported crash recurs. No live FCM send, Supabase mutation, deployment, or device test is authorized by this task.


# Phase-3 follow-up — 2026-11-10: synthetic realtime reliability coverage

- **Objective:** Complete the phase-3 notification realtime reliability slice while preserving the protected notification RPC and 30-second polling fallback.
- **Implementation:** PR #277 merged an OkHttp Supabase Realtime v1 client with private profile topics, authenticated `phx_join`, heartbeat, reconnect backoff, explicit connection states, and an allowlisted hint flow. Hints trigger `api_my_notifications` reconciliation; they never carry notification title/body, incident details, coordinates, or authorization decisions.
- **Synthetic coverage:** PR #291 adds JVM tests for duplicate/out-of-order hints and authoritative removal after membership revocation, plus corrected phase-3 evidence.
- **Validation:** Static phase-3, notification, FCM, and server contracts pass locally. Exact-head CI for PR #291 passed; the branch is being rebased onto newer mainline changes before merge.
- **Remaining gates:** No live Supabase migration, staging connection, or physical-device foreground/background FCM/realtime test has been run. These are the only remaining phase-3 gates. Do not add responder-location streaming in this PR.

---

# Previous handoff — 2026-11-07: implement authenticated notification realtime

- **Objective:** Add a profile-scoped Supabase Realtime broadcast signal for notification hints while keeping the protected notification RPC and 30-second polling fallback authoritative.
- **Implementation:** Added an OkHttp Supabase Realtime v1 client with authenticated private-topic joins, heartbeat, reconnect backoff, lifecycle states, and an allowlisted hint flow. Hints reconcile through `api_my_notifications`; they do not carry notification content or incident/location data. Demo mode uses a no-op transport.
- **Backend migration:** Added `20261107160000_notification_realtime_broadcast.sql` for a profile-scoped private topic and minimized payload. It was not applied to live Supabase in that task.
- **Branch/status:** `agent/phase3-notification-realtime`; exact CI and staging/device verification were pending at task handoff.
- **Validation:** Local Android JVM/build could not run because the sandbox lacked an Android SDK. Follow-up validation is recorded in this current task as read-only checks only.

---

# Previous handoff — 2026-11-07: make requester offline status recovery privacy-safe

- **Objective:** Continue PR #273's requester offline-recovery work, fix review findings without changing SOS dispatch semantics, and preserve the prototype boundary.
- **PR/branch baseline:** PR [#273](https://github.com/RamProjector/TACResQ-School-Project/pull/273), `feat/requester-offline-confirmed-cache`, base commit `4c8ec21a9e9e8ce3c3fd9618d361ce6125868270`; open and clean at task start.
- **Implemented locally:** Replace full incident cache payloads with an allowlisted ID/type/status snapshot; enforce a 24-hour freshness window and remove expired/legacy cache entries on read; clear status snapshots on sign-out while preserving unresolved SOS envelopes; await cache write before publishing a successful refresh; separate stale cache from current incidents and require successful live status before create/edit/cancel/message actions; show an explicit unavailable state when neither current nor cached status can be used. Existing pending-SOS retry behavior is unchanged.
- **Regression coverage added:** JVM tests for snapshot minimization, age policy, and current-status action gating; Android instrumentation tests for encrypted DataStore round-trip, owner isolation, and logout deletion; CI source contract plus an update to the active-emergency visual contract.
- **Validation passed locally:** `test_requester_active_incident.py`, `test_requester_active_emergency_visual_contract.py`, `test_requester_feedback_hierarchy.py`, `test_durable_sos_idempotency.py`, `test_pending_sos_verification_state.py`, and `test_requester_offline_cache.py`; CI YAML parsed; Python checks compiled; `git diff --check` clean.
- **Validation not run:** Android JVM tests, debug lint, and instrumentation execution cannot run locally because this sandbox has no Android SDK (`SDK location not found`). The existing CI workflow builds Android and runs JVM tests and compiles the instrumentation APK; exact-head results must be checked after push. No emulator or physical-device test was run.
- **Next:** Review the full patch, commit and push to PR #273, inspect the exact new head's CI and review threads, fix any failures, then merge only if GitHub reports it eligible and no critical finding remains.
---

# Previous handoff — 2026-11-06: remove Admin-specific Android UI

- **Objective:** Remove Admin UI and operational functions from Android only; preserve the web Admin console and protected server-side Admin authorization/tools.
- **Verified baseline:** `agent/remove-admin-mobile-ui` was created from latest `origin/main` at `676179290d2a5c6b5c4f3ce9d6a259a70e161813` (PR #266 merged); no open PRs were listed before this follow-up.
- **Prior result:** PR #266 removed the Android Admin console and Admin RPC/repository APIs but retained an Admin-specific blocked screen. User clarified the scope is Android only and asked that Admin UI/functions be removed from the app.
- **Follow-up implementation:** Removed the dedicated blocked screen and remaining Admin-specific UI copy, including signup and map text. Admin-role sessions are automatically signed out using generic sign-out/sign-in messaging before operational ViewModels or push registration can run. Role decoding and fail-closed guards remain for safe denial.
- **Preserved:** Protected Supabase Admin RPCs/grants, web Admin console, and server role model. No backend, web, live-data, or production-configuration changes.
- **Validation passed locally:** Admin role-safety (12 checks), Admin mobile/server/web preservation (8 checks), FCM, navigation, GPS map role presentation/coordinates, requester/provisioning, Android source integrity, build-mode, Render bridge contracts, and `git diff HEAD --check`.
- **Build/device status:** Android Gradle compilation is not available in this sandbox because its Android SDK is missing (previous `SDK location not found`). Current follow-up CI must run Android debug/release builds and unit tests. No device/emulator test has been run.
- **Branch/PR:** `agent/remove-admin-mobile-ui`; implementation commit `767f44511ff34c1b03c2ea975f52477ab3ec5a94`; PR [#267](https://github.com/RamProjector/TACResQ-School-Project/pull/267) is open.
- **Next:** Refresh PR #267, inspect every workflow on its current exact head, and merge only if required checks pass and GitHub reports it mergeable.
---

# Previous handoff — 2026-11-05: failed one-off Geoapify Routing API test and cleanup

- **Authorization:** User explicitly approved one live regular-Routing API call with fixed synthetic coordinates and temporary diagnostic deployment, followed by cleanup. No real responder/incident coordinates were used; no second Geoapify request is authorized or made.
- **Diagnostic:** PR #261 passed exact-head CI (12 passed, 2 skipped) and merged as `c838789bae48480f4fd41c2019debd8d04c2b224`. Render deployed it. The gate used a fresh temporary `GEOAPIFY_SMOKE_TEST_TOKEN`, no caller data, fixed waypoints, and the regular EU `GET /v1/routing` endpoint.
- **Live result:** Exactly one bodyless POST was made. Render returned sanitized HTTP 502: `Geoapify rejected the Routing API request or configured key.` This means the upstream response was in the 400/401/403 class; it does not prove whether the key itself is invalid or some request parameter was rejected. No raw response, key, or URL was inspected. No retry was made.
- **Cleanup in progress:** `GEOAPIFY_SMOKE_TEST_TOKEN` was set to empty only (the existing `GEOAPIFY_API_KEY` was neither read nor changed). Token-clear deploy `dep-dblmi7oae00c73cbtkq0` was in progress at last status check. Local temporary token/curl config were deleted. Branch `agent/cleanup-geoapify-routing-smoke` reverts the temporary diagnostic changes; next: verify token-clear deploy is live and endpoint returns 404, open cleanup PR, pass CI, merge, and confirm Render auto-deploy removed the temporary Routing API diagnostic. No Render deploy after cleanup will test Geoapify.
- **Operational status:** PR #260 remains merged and Render's regular-route provider integration is live, but Geoapify Routing API success is unverified. Do not enable Android routing or claim working route calculation until a separately approved and corrected test succeeds. Do not inspect or change `GEOAPIFY_API_KEY`.

---

# Previous handoff — 2026-11-03: Geoapify provider selection

---

# Previous handoff — 2026-11-04: Route Planner smoke-test result

- **Objective and outcome:** Correct the gated Geoapify diagnostic to exercise the Route Planner API, then make exactly one approved synthetic request (maximum 4 credits). PR #258, [Fix Geoapify Route Planner smoke test](https://github.com/RamProjector/TACResQ-School-Project/pull/258), merged at `5cb4385f7f01ce2328bce9ed69c0b2ae92fe511d`; feature head was `08b1897100e9d911802f8faa1858dc70b40e5967`.
- **Implementation:** The smoke endpoint now sends `POST https://api.geoapify.com/v1/routeplanner` with a fixed JSON plan containing one synthetic agent start and one synthetic job location in GeoJSON `[longitude, latitude]` order. It accepts no caller data, requires a separate temporary token, suppresses upstream details, and returns only sanitized status/counts. Operational `/api/route-preview` remains private-OSRM-only.
- **Validation:** PR #258 exact-head CI completed with 12 checks passed, 2 skipped, 0 failed, and 0 pending; the Laravel/database integration check passed. Local `python3 tools/test_location_contract.py`, `python3 tools/check_android_source.py`, and `git diff --check` passed. Local PHP, Composer, and Docker were unavailable, so Laravel tests ran in CI rather than this sandbox.
- **Live test:** Render deployed merged commit `5cb4385` (`dep-dblkpabbc2fs739sam8g`). After verifying the gate returned 404, one bodyless request to the live gated endpoint used only the fixed two-location synthetic plan. It returned sanitized HTTP 502: `Geoapify returned an invalid Route Planner result.` This code path means the upstream response was success-class HTTP, but the validator did not find a valid nonempty `FeatureCollection` with a `type=job` action; the precise raw response was intentionally not retained or exposed. This is evidence of an HTTP-level response, not confirmation that the requested job was routable or that the complete production plan works. No retry was made. Actual account credit deduction was not independently read.
- **Cleanup/security:** Only the temporary `GEOAPIFY_SMOKE_TEST_TOKEN` was added, then cleared; cleanup deploy `dep-dblkr26tlv9c73c1kvl0` reached live. A no-token POST returned 404 afterward. The local token file is absent. The `GEOAPIFY_API_KEY` value was never read or changed.
- **Next concrete task:** Diagnose why this minimal Route Planner result did not satisfy the expected assigned-job schema. Review the request/response contract and, if needed, improve sanitized diagnostics without exposing geometry or credentials. Do not make another Geoapify request until the user explicitly authorizes an additional test (up to 4 credits). No operational Geoapify routing or Android integration is enabled.

---

# Previous handoff — 2026-11-01: in-app route preview and responder GPS continuity

---

# Active handoff — 2026-10-31: clarify dispatch team assignment versus field leadership

- **Objective:** Implement the safe portion of the proposed team-based workflow without inventing TACRU command authority.
- **Verified existing capabilities:** The repository already supports atomic multi-responder assignment (up to five eligible responders/drivers), independent per-assignment status transitions with timestamps, a conservative incident-level aggregate, dispatcher member-detail disclosure, and incident chat. These are existing capabilities, not new work in this branch.
- **Implementation:** The dispatcher assignment dialog now explicitly says that selecting responders assigns them to one incident response group and does not appoint a team leader. Product scope now defines that a dispatch team is currently an incident-level grouping, not a standing roster; the legacy `assigned_to` field must not be treated as proof of leadership; individual status RPCs remain authoritative; chat is not the status source of truth.
- **Leadership boundary:** No new account role, leader flag, leader-specific permission, or dispatcher appointment feature was added. TACRU's authorized SOP and qualification/appointment rules are not present in the repository; adding a leader designation before confirming them would invent chain-of-command authority.
- **Regression coverage:** Extended `tools/test_dispatch_team_assignment.py` to require the no-leader-appointment explanation.
- **Branch:** `agent/clarify-dispatch-team-leadership`, based on main commit `c78d6adc226e854cbc20ea2eca41cda8342aaed1`.
- **Commits:** `413147b7a47b25fbe758023f229577539f3a4107` (dispatcher copy), `cdbcb6991e3f07bda8dba917e61e1c4be3661eaf` (contract), `30cbb06e7ce04b5c9d8a51472c23b36bdcf86cc1` (scope).
- **Validation:** Not yet run; PR CI must validate the exact head. No local checkout/build, emulator, live Supabase migration, live data mutation, or deployment was performed.
- **Research update (2026-10-31):** Tacloban CDRRM Plan 2016–2022 says CDRRMO exercises direction/control over city-to-barangay emergency operations and lists revision of TACRU emergency-response guidelines as an action, but does not expose the leader appointment rule. RA 10121 assigns LDRRMOs responsibility to organize, train, and directly supervise local emergency response teams. Philippine ICS FOG recognizes defined Task Force/Strike Team Leader and Single Resource Boss roles, with reporting through chain of command. Tacloban 2023 Annual Report confirms CDRRMO monitoring/response activity but no TACRU appointment policy. Sources and implementation guardrails are recorded in `docs/PRODUCT_SCOPE.md`.
- **Conclusion:** Strong basis for a scoped field-lead designation, but no public source found establishes TACRU-specific appointing authority, qualification criteria, or leader permissions. Keep unrestricted leader assignment out until the current approved TACRU guidelines / CDRRMO Manual of Operations are obtained.
- **Next:** Open a focused PR, inspect exact-head required checks and review findings, fix failures, and merge only if all required checks pass and GitHub confirms mergeability. Formal team-leader functionality remains blocked on an authoritative TACRU SOP.

---

# Active handoff — 2026-10-31: dispatcher status clarity and PR #215 CI repair

- **PR:** #215, branch `fix/map-fullscreen-ui-consistency`; still open and unmerged.
- **Status summary wording:** changed the dispatcher count to “members with a status update.” The count is based on each assigned member's status being different from `ASSIGNED`; it must not be described as a live count of people currently travelling or physically present.
- **Individual status freshness:** expanded member details now show each assignment's `status_updated_at` in the device's local time zone using the existing `formatTime` helper. Missing timestamps are explicitly labeled “Update time unavailable”; no arbitrary stale threshold or automatic status transition was introduced.
- **PR #215 compile repair:** inspected the failing Android build log and fixed missing Compose Material3 `Icon`/`IconButton` and Material `Icons.Filled.Notifications` imports in `Components.kt`.
- **Regression contract repairs:** updated the GPS source check to recognize the responder/driver logout wrapper while still requiring requester, responder/driver, and dispatcher map wiring; updated the notifications contract for the notification-aware `ScreenHeader` signature; extended per-responder status contract for the timestamp UI.
- **Commits:** `e31c1e37c3b8298da8fc6854fa28f78959b42d31`, `92d82c39832670a88cd479ca67bff5604e65ad34`, `202812cfefd33a172f1abf190eca04ca7c789e1e`, `a7d6beb38434aea35001141e842a2008448d8a76`, `65336d4cbe51fb31dfab27eb35b0a25da3dad4bc`, `b3265fcaffd374d8b8995502a2eec2427aa0ad95`, `007bebac9c076988df73654362e1db9079df4fd9`, `6eb05e619009a03453230f426d8273c6e8825865`, `d8615892fb772d6ff3ff2775bcb0113b09eea394`.
- **Validation:** inspected previous CI failure logs; Android compilation failed because of the missing notification icon imports. The GPS emulator job also logged an SDK command-line-tools discovery failure, but the shown Android build failure was specifically Kotlin unresolved references. Latest head is `d8615892fb772d6ff3ff2775bcb0113b09eea394`; workflow/status APIs returned no fresh runs/statuses at handoff time. Do not claim latest-head CI passes, do not merge, and do not publish an APK until the exact head builds.
- **Workflow note:** the NIMS-informed team view remains an overview of individual resource records. Do not invent a team-leader role or change server-side status authority without reviewing authorization, transition logic, and auditability first.

---

# Active handoff — 2026-10-31: responder sign-out safety and dispatcher team summary

- **PR:** #215, branch `fix/map-fullscreen-ui-consistency`; remains open and unmerged.
- **Responder sign-out regression fix:** the responder/driver role now wraps the Profile/chat sign-out callback to stop that user's foreground location flow before calling repository logout. Updated `tools/test_location_contract.py` to assert the actual AppRoot wiring rather than expecting a now-removed header callback inside ResponderScreen.
- **Dispatcher team-status UX:** active incident cards now show an overall team status and a compact count of assigned members who have started responding. Individual member status rows are collapsed behind an explicit “View member details” action and can be hidden again. This preserves individual accountability while reducing the five-row status wall in the default queue view.
- **Regression coverage:** extended `tools/test_per_responder_assignment_status.py` for the collapsed-by-default team summary and detail disclosure.
- **Commits:** `f471ee01576c406d092d05cd584904b6c8248237` (sign-out safety); `bf3544b03af0a10fd391cdc6001b338c083d179f` (sign-out contract); `70654357b2c7ecf791d1b04ed5d1b8003d71d0ea` (team summary UI); `dd545995daa597ed08d347962e75c19e5772fa22` (team summary contract).
- **Validation:** changes were committed through GitHub; no local Android build or emulator run was performed. Previous exact-head CI on `8a9b42f4...` failed in Android build/source checks and CodeQL Android. The new commits trigger fresh CI; do not claim success until the latest head's checks finish.
- **Next:** inspect exact-head CI failures, resolve them without weakening checks, then continue with a focused responder/dispatcher workflow review. Do not merge until all required checks pass.

---

# Active handoff — 2026-10-30: GPS permission-denial recovery

- **Verified main at task start:** `b6fa737230f7e69de8273ba4652088026e2e9f7a` (PR #206 merged; external map intent recovery).
- **Current branch:** `agent/gps-permission-settings-recovery`.
- **Implementation:** `GpsMapScreen.kt` now exposes an explicit “Open TACResQ app settings” action after location permission denial or a permission failure. It opens this app's Android details settings page, provides manual navigation instructions if Android cannot open it, and hides the recovery action after permission is granted. The incident map remains usable; this does not request background location or broaden manifest permissions.
- **Regression coverage:** added `tools/test_gps_permission_settings_recovery.py` and wired it into `TACResQ CI` source checks.
- **Commits on branch:** UI fix `5deef1e81f552dc3f44bcc0496a7f3d48eb06e5a`; test `7d4a4718c8fca59760fa737af552a9a9bc32884e`; CI `085dff5374be186532960335b4b134ab4833a2b4`.
- **Validation:** not yet run locally; PR CI must execute the new contract and full required builds/integration checks. No emulator or physical-device verification was performed.
- **PR:** #207 — https://github.com/RamProjector/TACResQ-School-Project/pull/207 (open; head `63a4292c2707d654ef8794018fed3a8ceb242a1a`). Initial combined commit status had no reported statuses yet; CI is pending/not yet visible. Do not merge until required checks appear and pass. **Next action:** monitor exact-head CI, fix failures, and merge only when all required checks pass and GitHub confirms mergeability. Then continue GPS reliability work (permission revocation/resume and location freshness), followed by the auth-authority blocker for Admin.
- **Limitations:** no live backend, deployment, device permission flow, or production data was touched.

---

# Active handoff — 2026-10-29: external map intent recovery

- **Latest verified main:** `8046540f70e05886938fb08577d69d96f53a3d14`. PR #205 documentation handoff was merged at this commit after all PR checks passed.
- **Fresh main CI:** TACResQ CI and RPC grant contract both passed for merged GPS hardening/icon commit `12cd2894a85aa7c93b05eac8582e47576c7e18c7`. PR #205 source checks, Android debug/release builds, emulator smoke tests, prototype navigation/function tests, backend integration, RPC grant contract, and static review all passed. Automated reviewer reported zero configured pattern findings; CodeRabbit automatic review was skipped due repository eligibility.
- **Completed:** PR #201 GPS RPC security hardening and PR #202 emergency GPS launcher icon are merged. No live Supabase migration or deployment was performed.
- **Current implementation:** PR #206 `fix(android): recover from unavailable external map handlers`, branch `agent/maps-intent-fallback-recovery`, head `d5352da41b7d057ea8cfecb9902e369bf22850ba`. It treats both ActivityNotFoundException and SecurityException as recoverable when launching turn-by-turn navigation, tries the generic geo intent after Google Maps explicit launch fails, and displays an error only if both handlers fail. Adds a source regression test wired into CI. **PR checks pending at handoff.**
- **Known automation issue:** OpenCode run `40905524704` failed during GitHub App token exchange with HTTP 502 before model execution. A later comment-triggered run was skipped (not an agent execution). Do not claim OpenCode completed a code task until a run actually reaches model execution and opens a PR.
- **Next action:** verify PR #206 exact-head CI and automated review; fix any failures, merge only after required checks pass. Then resume the highest-priority verified GPS/map/backend reliability issue. Admin role implementation remains gated on resolving the separate Supabase-vs-Laravel identity authority design; do not implement a frontend-only admin route.
- **Limitations:** device-specific Android intent resolution and live backend behavior remain unverified. TACResQ is an emergency-response coordination project, not an emergency service or production-ready dispatch system.

---

# Active handoff — 2026-10-29: GPS security and emergency launcher identity

- **Latest verified main before this handoff:** `12cd2894a85aa7c93b05eac8582e47576c7e18c7` (PR #201 merged as `446e71586c5ffbedeabae4bfb97f8aa8fc912832`; PR #202 merged as `12cd2894a85aa7c93b05eac8582e47576c7e18c7`).
- **Completed:** PR #201 isolates responder GPS writes behind a private, narrowly scoped helper, removes direct authenticated INSERT to `public.location_logs`, validates assignment/incident state and coordinates/timestamps, rate-limits by server receipt time, and restricts active GPS reads to dispatchers for en-route assigned units. Added isolated PostgreSQL runtime privilege/authorization tests and migration replay coverage.
- **Completed:** PR #202 updates the launcher identity to a distinctive emergency GPS pin/beacon/route vector icon. No blood-donation imagery or blood-matching behavior was introduced.
- **Validation evidence:** PR #201 head `8ff403ba885aaa57db69ff3d1f004cc6eebf1ff4` had successful check-runs for Android debug/release builds, source checks, emulator smoke tests, prototype navigation/screenshots, Laravel/dashboard integration, migration replay, RPC grant contract, and static security/correctness review. PR #202 head `14b9ca7642ed2b179f3d1f8ba742f0a2f94080e7` had the same set successful. CodeRabbit was skipped. These were pre-merge branch results; **fresh main CI after the merges was still queued/in progress at handoff time** (runs `40907186698`, `40907186533`, `40907233500`, `40907233536`).
- **OpenCode blocker:** workflow run `40905524704` failed at GitHub App token exchange with HTTP 502. Checkout and OpenCode installation succeeded; no model response or code task ran. This is not evidence of an invalid `OPENCODE_API_KEY`. Retry once; if repeated, investigate the action/App token exchange path before altering repository permissions or credentials.
- **Important limitation:** these merges do not mean the live Supabase project was migrated or the app is production-ready. Migrations were validated in disposable CI PostgreSQL only; live deployment/device behavior remains unverified.
- **Next concrete action:** verify fresh main CI for `12cd2894a85aa7c93b05eac8582e47576c7e18c7`; then inspect remaining open PRs against latest main and choose the next highest-priority non-duplicate security/reliability task. Keep TACResQ scoped to emergency response and GPS.

---

# Active handoff — 2026-10-28: In-app routing foundation

- **Scope:** safely add the provider-neutral route model, Valhalla polyline6 decoder, unit tests, and design/operations note to current main.
- **Explicit limit:** this is a foundation only. No live routing provider is configured, no public demo endpoint is hard-coded, no provider secret is added to the APK, and the app continues to use external turn-by-turn navigation.
- **Safety contract:** reject invalid coordinates, malformed/oversized encoded geometry, non-positive/non-finite metrics, future timestamps, and stale route results. Route estimates are guidance, not confirmation of passable roads, traffic conditions, flooding, or emergency-vehicle access.
- **Validation:** Android JVM tests and all required current-head CI jobs must pass. No emulator/manual UI review is required per user directive; device route behavior remains unverified because no provider is enabled.
- **Next action:** open PR against current main; merge only after required automated checks pass and the branch is mergeable.

---

# Active handoff — 2026-10-28: UI cleanup and non-blocking screenshot diffs

- **User directive:** Skip emulator/manual UI review as a merge gate, while retaining automated functional, build, backend, and security checks.
- **Branch:** `agent/ui-cleanup-report-only-regression`, based on current main after PRs #188 and #189 merged.
- **UI implementation:** apply the existing UI hierarchy/action-visibility CSS refinement from former PR #180. It improves contrast, typography, card density, button touch target, emergency-action visibility, map-hero scale, and bottom-navigation spacing in the HTML prototype.
- **Validation policy adjustment:** visual screenshot diffs are captured and uploaded but report-only, because intentional redesign differences were the sole failure in #180. This does not suppress script errors or replace the separate prototype navigation/function smoke test, multi-viewport checks, Android builds/JVM tests, migration replay, or Laravel/dashboard integration.
- **Safety:** do not update baselines automatically or hide screenshot results; the report and diff artifacts remain available. No live backend/data changes.
- **Next action:** fresh CI must pass on the exact PR head. Merge only after all required blocking checks pass; note screenshot diff review was waived per user directive.

---

# Active handoff — 2026-10-28: Android Supabase auth redirect contract

- **Purpose:** retain the Android email-confirmation redirect contract and a repeatable regression test after the consolidated emergency-workflow merge.
- **Implementation:** adds `docs/ANDROID_SUPABASE_AUTH_REDIRECTS.md`, `tools/test_android_auth_redirect_contract.py`, the CI step that runs the nine contract checks, and a README link.
- **Security boundary:** app callback input is untrusted and does not establish a session from arbitrary URL tokens. This documents expected QA configuration only; it does not modify live Supabase Auth settings, email templates, or credentials.
- **Validation:** source contract test must run in CI along with Android debug/release builds and JVM tests. Emulator/device callback behavior and live email delivery remain unverified and are not merge gates under the user's directive.
- **Next action:** open a PR against current `main`, inspect all required automated checks on the exact head SHA, and merge only if checks pass and GitHub reports the PR mergeable.

---

# Active handoff — 2026-10-28: Consolidated emergency workflow implementation

- **User directive:** Implement the major TACResQ feature work in one comprehensive PR; do not block on emulator/manual UI review, but keep automated CI and security checks.
- **Branch:** `agent/consolidated-emergency-workflows`, based on the validated notification/chat feature stack.
- **Included work:** persistent recipient-scoped in-app notifications and inbox; secure incident-scoped chat backend and Android conversation UI; responder assignment/duty controls that remain fail-closed until assignment verification succeeds; canonical TACResQ product-scope documentation and README link.
- **Source:** notification/chat stack from validated PRs #174–#178; responder safety from #185; product scope from #186. Consolidating related work avoids merging overlapping older PRs separately.
- **Safety:** no live migration, production data changes, credentials, account provisioning, deployment, or repository security-setting changes. Use synthetic incidents only. Do not describe TACResQ as operationally ready.
- **Validation:** source PR heads had successful TACResQ CI; #174/#175 also passed RPC grant and frontend-review workflows, and #185/#186 passed all three workflows. Consolidated branch CI is still required and must be checked on its exact head SHA. Emulator, physical-device, and manual UI review are skipped/not run per user directive.
- **Next action:** open the consolidated PR, inspect CI on its exact head SHA, fix any failures, and merge only after required automated checks pass and GitHub confirms mergeability. Close superseded PRs only after confirming the consolidated implementation is merged.

---

# Active handoff — 2026-10-28: Autonomous implementation, skip manual UI/emulator gates

- **User directive:** Rewrite agent instructions so manual UI review and emulator checks do not block progress, and eligible PRs are merged after automated checks pass.
- **Branch:** `agent/streamline-agent-validation-merge`.
- **Files changed:** `AGENTS.md` and `docs/AGENT_WORKFLOW.md`. This handoff entry is also being added.
- **Policy update:** Agents should autonomously inspect, implement, test, open PRs, and merge eligible PRs once required automated checks pass and the branch is mergeable. Manual UI sign-off, screenshots, emulator, and physical-device review are skipped/not-run when waived; they must never be reported as passed. Existing automated tests/builds and security/authorization checks still run. No force-merges, no merging with failed/unverified required checks, no deployment/live database/data changes without separate explicit authorization.
- **Validation status:** Documentation-only policy change. CI results for this branch are pending. No local checkout, emulator, physical device, or live backend was used.
- **Next action:** Confirm this PR's automated checks. Merge only if the required checks pass and GitHub reports the branch mergeable; then resume the requested consolidated feature implementation using the refreshed handoff and open-PR inventory.

---

## Active continuation — 2026-10-24: Repair bridge rate-limit cache dependency

- **Finding:** PR #131's new `throttle:120,1` middleware failed integration CI because Laravel's configured database cache store had no `cache` table. This is not just a test-only problem: the public Render bridge could error when rate limiting tries to access that missing table.
- **Fix proposed:** Add the standard Laravel `cache` and `cache_locks` tables in a new migration so database-backed rate limiting has the required persistence. Re-run the full Laravel feature suite and clean migration replay before merge. No live Render/Supabase database has been modified.
- **Branch:** `agent/fix-bridge-rate-limit-cache-table`; review PR pending.

## Active continuation — 2026-10-24: GPS map lifecycle polling

- **Finding:** `GpsMapScreen.kt` used unbounded `LaunchedEffect` loops for its 15-second freshness ticker and dispatcher responder-location polling. Those loops could continue while the app is backgrounded, unnecessarily waking work and making lifecycle behavior harder to reason about.
- **Change:** Both loops now run inside `lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED)`. Dispatcher refresh happens immediately when entering STARTED and then every 15 seconds while started. `rememberUpdatedState` keeps the latest callback without restarting the polling effect on ordinary recomposition. Existing osmdroid resume/pause/detach handling remains intact.
- **Validation added:** `tools/test_gps_map_lifecycle_polling.py` checks lifecycle gating, immediate refresh ordering, current callback usage, and preservation of MapView lifecycle handling. CI now runs this contract test.
- **Branch:** `agent/tacresq-map-lifecycle-polling`; open a reviewable PR after tests pass. Do not merge on source checks alone; confirm Android builds and the existing map/navigation/visual checks.
- **Limitations:** The new source contract test is not an emulator lifecycle test. A device/emulator check should background and resume the app, switch roles/screens, and confirm polling pauses/resumes without duplicate refresh loops.

## Active continuation — 2026-10-24: Frontend reviewer

- **Objective:** Add a separate TACResQ frontend/UI reviewer alongside the automated code/security reviewer. Scope includes general HCI/accessibility/responsive/lifecycle/error-state heuristics and project-specific GPS/map, requester, responder, dispatcher, navigation, and real-backend checks.
- **Branch:** `agent/tacresq-frontend-reviewer`, created from `main`. Changes are in a reviewable PR; do not merge or deploy without explicit authorization.
- **Implementation:** Added a standard-library Python static reviewer that analyzes changed frontend files and writes findings plus a manual sign-off checklist to the GitHub Actions job summary. Added a pull-request workflow, unit tests, and a documented review standard. The workflow has read-only repository permissions and does not execute PR code with write permissions.
- **Files:** `.github/workflows/frontend-review.yml`, `tools/tacresq_frontend_reviewer.py`, `tools/test_tacresq_frontend_reviewer.py`, `docs/FRONTEND_REVIEW.md`, `CURRENT_TASK.md`.
- **Validation status:** Unit tests are included in the new workflow; results are pending until the PR workflow runs. No emulator, screenshot, accessibility scanner, physical-device, or live backend end-to-end test is claimed.
- **Limitations:** Static patterns can miss semantic UX defects and raise false positives. It cannot judge visual quality directly. Each report includes manual checks; GPS/device and backend integration require separate evidence.
- **Next actions:** Run and inspect the PR workflow, tune heuristics against real TACResQ UI diffs, and add screenshot/emulator evidence where feasible. Review PR #123 and its CI separately; it is a distinct code-security reviewer task.

# Current task handoff

## Product intent and deployment boundary

- **Intended product:** TACResQ is being developed as a real emergency-response service requested by TACRU, not merely as a school-project demo. The engineering target is a polished, reliable Android client backed by Supabase, with dispatch operations centralized in Android and a separate administrator-only web portal.
- **Do not misrepresent readiness:** A working build or passing CI does not establish operational readiness. Before real emergency use, TACRU must validate workflows and staffing, and the team must complete security/privacy review, field/device testing, reliability checks, deployment and incident-response procedures. Until those gates are verified, do not claim the service is production-ready or encourage real emergency reports during QA.
- **Testing discipline:** Use clearly labeled synthetic incidents and test accounts while validating. Never substitute mock behavior for live backend behavior without labeling it clearly.

## Active continuation — 2026-10-24: HCI screen-by-screen UI pass

- **Priority:** Improve the Android UI one screen at a time using human-computer interaction principles and Android activity/composition lifecycle behavior. Preserve the role-specific workflows, Supabase-backed behavior, and GPS map as a core destination. Prefer clear hierarchy, visible system status, accessible touch targets, meaningful empty/loading/error states, and lifecycle-bound work over decorative redesign.
- **Latest merged:** [PR #113](https://github.com/RamProjector/TACResQ-School-Project/pull/113) merged as `bc57e5cafbee45259fbfdcdb393a34f7da8f9009`. Responder assignment list now distinguishes initial loading from a genuine empty list and gives available/off-duty responders clear next-step guidance. All six required checks passed on commit `23718ef38db8f96d4ccca7d01d13e3bd658a9a0b`; no physical-device test was performed.
- **Current focused change:** Dispatcher queue loading and empty states. While the first queue fetch is in progress, show a compact progress card rather than implying the queue is empty. When the initial fetch fails and no cached incidents/units exist, show recovery guidance; show a true empty state only after a successful fetch. Assignment and polling behavior remain unchanged.
- **Current branch:** `agent/hci-dispatcher-loading-state`. CI required before merge; no emulator or physical-device test has been performed.
- **Verified base:** `main` at `1e955bb947156a8c829cad8c9758e258091c2355` when branch `agent/hci-requester-home` was created.
- **Current focused change:** Requester Home and request-draft safety, branch `agent/hci-requester-home`. Updated the Home header with a task-oriented subtitle and made My requests distinguish initial loading from a true empty state. Transient SOS/edit confirmation flags use non-saveable Compose state, and SOS confirmation is disabled while sending or capturing a location. Closing a request form now asks before clearing entered details, notes, step progress, or a selected location; users can keep editing or explicitly discard the draft. Empty forms close directly, and Close is disabled during location capture/submission. Existing `PollWhileStarted` refresh behavior and backend duplicate-submission guard remain unchanged.
- **Files changed:** `app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt`, this handoff.
- **Validation:** Before the latest draft-discard change, all six checks passed on commit `e99b8e52c6f5e0ffe657e4c6d475b778280d88d2`: clean PostgreSQL migration replay, Laravel/dashboard integration, RPC grant contract, Android debug/release builds, source checks, and prototype navigation/functions/visual checks. The new draft-discard change is commit `f849634720dff5b2015f03dd85ba6d4a6b4de513`; its checks must finish before merge. No emulator or physical-device test was performed.
- **Next screen-by-screen sequence:** review and improve requester request/review flow; then responder current call and consent/lifecycle states; then dispatcher queue and assignment flow; then GPS Map and profile/safety/auth screens. Keep each screen-focused change reviewable and verify lifecycle-bound polling, map disposal, permission return, process recreation, and system Back as relevant.
- **Operational boundary:** The intended destination is TACRU's real emergency-response service. This branch does not change Supabase data, accounts, migrations, or deployment. Operational use still requires TACRU acceptance and documented end-to-end/device validation.


## Active continuation — 2026-10-23

- **Priority:** TACResQ Android app for TACRU's intended real emergency-response service. Keep changes scoped, reviewable, and evidence-backed. Preserve the existing five-button navigation and GPS/map as a primary feature; do not redesign or replace it without an explicit request.
- **Current main:** `62104bc4bf99d4348a1fcae023e2ef52bdf39995` (PR #106 merged; handoff-only).
- **Recent merged work:**
  - [PR #102](https://github.com/RamProjector/TACResQ-School-Project/pull/102): independent per-responder status, server-side transition authorization, conservative incident-level status, and per-unit GPS eligibility.
  - [PR #103](https://github.com/RamProjector/TACResQ-School-Project/pull/103): oldest-first dispatcher queue and honest wait-age labels.
  - [PR #104](https://github.com/RamProjector/TACResQ-School-Project/pull/104): align the responder-status migration filename with live Supabase ledger version `20261023103737`; filename/test references only, no SQL behavior change.
  - [PR #105](https://github.com/RamProjector/TACResQ-School-Project/pull/105): refresh this handoff after PR #104. Documentation-only; no app or database changes.
- **Verification:** PR #104's pre-merge [CI run #514](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39940562411) passed source contracts, Android demo/Supabase debug and release builds, prototype navigation/function and visual checks across viewports, clean PostgreSQL migration replay, and Laravel/dashboard integration. The separate [RPC-grant contract run #261](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39940562380) passed. This is CI evidence, not physical-device or live end-to-end proof.
- **Latest handoff verification:** PR #105's [CI run #515](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39942121312) and separate RPC-grant contract run [#262](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39942121158) passed before merge. The PR was merged as `236bbc54acb21bc117a78a4397962785ec452bad`.
- **Stale PR cleanup:** outdated handoff-only PRs #43, #62, and #72 were closed unmerged because their notes were superseded by the current handoff. Draft design-research PR #68 remains open and unmerged; it does not change app behavior.
- **APK artifact:** [Download from CI run #514](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39940562411), artifact `tacresq-android-apks`. It contains `tacresq-demo-debug.apk`, `tacresq-supabase-debug.apk`, and `tacresq-release.apk`. Use the Supabase debug APK for real Auth/RPC testing. Release APK may be unsigned. The two debug APKs share an application ID, so installing one replaces the other.
- **Migration boundary:** PR #104's description states that the migration version and RPC grants were checked against live Supabase; this continuation did not independently repeat those live checks. Do not reapply the migration merely because its filename changed. Never claim a new live migration, data mutation, account seeding, or deployment unless independently performed and verified.
- **Still blocked on physical-device QA:** [Issue #24](https://github.com/RamProjector/TACResQ-School-Project/issues/24) tracks requester SOS confirmation/idempotent retry, permission denied/revoked/location services off, GPS fix and manual pin fallback, responder consent and foreground-only location, assignment-specific stop/resume, stale location state, dispatcher-only visibility, sign-out, and sanitized evidence. Use synthetic accounts/incidents and test locations only; TACResQ is an educational prototype, not an operational emergency service.
- **Latest focused improvement in progress:** branch `agent/auth-submit-double-tap` synchronously claims the auth loading state before launching its coroutine, preventing rapid repeated login/signup taps from starting duplicate requests; a source-contract assertion covers the ordering. This is a small race-condition fix, not a substitute for auth/device testing. PR will be opened after validation.
- **Next steps:** finish auth submit duplicate-tap fix CI, then install the Supabase-backed APK on a test phone; record app commit and Android version; run the issue #24 checklist; capture exact errors and sanitized screenshots. No physical device was available to this workflow, so these tests remain pending.

## Historical handoff notes

The following earlier entries are retained as project history; current repository state and the active continuation above take precedence.
**Last updated:** 2026-10-21  
**Repository:** `RamProjector/TACResQ-School-Project`  
**Base branch:** `main` at `a5b2aea5c6f2b2e3041ef28153682c678ec8613c`  
**Current task:** add a free independent breached-password check to live Android registration; physical-device QA remains pending.  
**Do not create a duplicate requester account:** the user's original verified requester profile remains present.

## Completed in the latest work

- [PR #58](https://github.com/RamProjector/TACResQ-School-Project/pull/58) merged; its anonymous table/sequence privilege migration was applied to Supabase project `kttguamhznoflzagfutr`.
- Live catalog checks verified `anon` has no SELECT/INSERT/UPDATE/DELETE privileges on `profiles`, `incidents`, `incident_status_logs`, `location_logs`, or `fcm_tokens`; no USAGE/SELECT/UPDATE on the five matching identity sequences; and no EXECUTE on the audited public application RPCs. Expected authenticated table access and active RPC grants remain.
- The live migration ledger records the migration as version `20261021113046`, name `revoke_anon_table_privileges` (the source migration is `supabase/migrations/20261021120000_revoke_anon_table_privileges.sql`; the remote migration tool assigned its own version timestamp).
- Four profile roles exist: one `requester`, one `dispatcher`, one `responder`, and one `driver`. Responder and driver are `off_duty`. The user's original verified requester account remains unchanged.
- [PR #59](https://github.com/RamProjector/TACResQ-School-Project/pull/59) refreshed the previous handoff documentation.
- [PR #60](https://github.com/RamProjector/TACResQ-School-Project/pull/60) expanded `tools/test_rpc_grants.py` to cover all active client RPCs across checked-in migrations, including unit lookup, v2 incident creation, and responder-location functions. It is merged as `1f114b5d9f047eba37d6946c32a387981481b14a`.
- CI run [39606428275](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39606428275) passed all four jobs: source checks (including the expanded RPC-grant contract), Android debug/release builds, prototype/navigation/visual checks, and Laravel/dashboard integration.
- Android APK artifacts are available from the successful [CI run](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/39606428275), including `tacresq-demo-debug.apk`, `tacresq-supabase-debug.apk`, and `tacresq-release.apk`. The release APK is unsigned unless release-signing secrets are configured. The debug APKs share the same application ID, so installing one replaces the other.

## Password security implementation merged

- Added `app/src/main/java/com/tacresq/app/security/PasswordBreachChecker.kt`, which uses the free Have I Been Pwned Pwned Passwords range endpoint with k-anonymity: only the first five hexadecimal characters of the SHA-1 hash are sent; the password and full hash are not transmitted.
- Live Supabase-backed requester registration checks the password before submitting signup. Known-compromised passwords produce an inline password-field error. If the endpoint is unreachable, times out, or returns an unexpected response, live signup fails closed with a retry message; it does not claim the password passed.
- Fake/demo registration bypasses the external check so offline demos remain usable. Login behavior is unchanged.
- Added static source-contract assertions to `tools/check_android_source.py`. CI/build validation is pending; the API integration has not yet been physically device-tested.
- Proposed change is on branch `agent/free-breached-password-check`; do not merge until CI passes and the PR is reviewed.

## Current live security finding

Supabase Security Advisor still reports `auth_leaked_password_protection`: leaked-password protection is disabled. Enable it manually in the Supabase Dashboard under **Authentication → Settings → Password Security**. Available tools do not expose a safe direct toggle for this Auth setting. Recheck the advisor after enabling it.

## Remaining verification gaps

- Real sign-in and the full requester → dispatcher assignment → responder/driver status flow have not been tested on a physical phone against the live project.
- Physical GPS fix acquisition, OpenStreetMap tile loading on the user's network, current responder location reporting, and sign-out have not been device-verified.
- CI builds and offline contract tests do not prove live end-to-end behavior.
- This is an educational prototype, not an emergency-services provider. Use only clearly labeled synthetic incidents and test locations during QA; never use real emergency reports or another person's location/contact data.

## Next actions

1. Recheck Supabase Security Advisor. The native Supabase leaked-password feature remains unavailable on the current plan; the Android client now uses the independent free check, so do not describe native protection as enabled.
2. Install `tacresq-supabase-debug.apk` from the latest successful CI artifact.
3. Test with existing requester credentials and the separately provisioned QA role accounts. Do not request or store passwords in chat.
4. Create one clearly labeled synthetic incident; test dispatcher assignment and responder/driver status progression; verify updates across roles.
5. Test GPS permission denial, successful current fix, map tile loading, consent-gated foreground sharing, stale/unavailable states, and sign-out on a physical device.
6. Record observed results and any exact error messages before making further code changes.

## Safety and repository rules

- Never commit secrets, service-role keys, passwords, tokens, real emergency details, or precise personal location data.
- Keep privileged roles administrator-provisioned; public signup must only create requester profiles.
- Preserve RLS, least-privilege grants, role/status checks, explicit location consent, and truthful GPS states.
- Before further implementation, inspect the latest `main`, this handoff, and relevant code. Work on a task-scoped branch and validate changes before opening a focused PR. Do not merge or deploy by default unless the user explicitly authorizes it.


---

## Active continuation — 2026-10-28: Notification exception safety and GPS recovery

- **Notification PR:** #193, branch `fix/notification-refresh-exception-safety`, latest implementation commit `4cddc8e5aa2ee3fdb8f5d6285eed16665a2e33fc`.
- **Notification implementation:** refresh and mark-read now use a narrow `NotificationRepository` contract, catch unexpected exceptions with generic user-facing messages, preserve `CancellationException`, and clear loading/refreshing/busy state in `finally` so cancelled operations can recover.
- **Notification tests:** added JVM behavior tests for thrown exceptions, repository `Result.failure`, and cancellation on both refresh and mark-read; tests assert error messages, operation-state cleanup, and cancelled jobs. Added `kotlinx-coroutines-test` to Android unit-test dependencies.
- **Review response:** CodeRabbit flagged raw exception-message exposure and insufficient behavior coverage. Both are being addressed; its feedback is treated as actionable, not as a substitute for CI.
- **GPS PR:** #194, branch `fix/gps-location-exception-recovery`, merged by squash as `627a054bde374ced3f389e01acf18aa67cec6d19`. Unexpected location/settings API exceptions now preserve the incident map, show a retryable message, rethrow cancellation, and clear the in-progress guard in `finally`. Added `tools/test_gps_map_location_exception_recovery.py`.
- **GPS validation:** all three workflows passed on PR #194 head `4e7c0bd4edbcb2c8bbb18cb7978d133da2e69834`; emulator/physical-device checks were not run per the documented workflow.
- **Notification validation:** source review and RPC grant workflow passed on the current PR #193 head; TACResQ CI was still running at handoff update time. Recheck the exact latest head before merge.
- **Safety:** no credentials, live data, live migrations, production configuration, or Render deployment changes.
- **Next action:** finish PR #193 CI, resolve any compile/test failures, inspect the final CodeRabbit review, and merge only if the exact head passes required workflows and is mergeable. Continue with another high-impact source-backed improvement afterward.


## Handoff amendment — 2026-10-28: CodeRabbit findings and behavior-test follow-up

- **PR #193:** addressed CodeRabbit's finding that unexpected exception text could leak into the UI. Thrown exceptions now use fixed, safe fallback messages; repository-returned `Result.failure` messages remain visible through their existing path.
- **Cancellation cleanup:** refresh clears `loading` and `refreshing` in `finally`; mark-read clears the notification ID from `busyIds` in `finally`. Both still rethrow `CancellationException`.
- **Testability:** extracted `NotificationRepository` as a narrow interface implemented by `TacRepository`, allowing JVM tests to exercise `NotificationsViewModel` using a fake without networking or Android context.
- **Focused tests:** six JVM tests cover thrown exception, returned failure, and cancellation for both refresh and mark-read. They assert generic versus repository error messages, state cleanup, and cancelled-job propagation. Added `kotlinx-coroutines-test` to test dependencies.
- **CI evidence before this amendment:** source checks passed after correcting the interface contract assertion; Android JVM unit tests passed on run 969. Release build and final workflow status were still running when inspected. The amendment commit will trigger another run; use that new exact head for final merge decision.
- **Next action:** verify the new run's complete status, inspect the final diff for unintended changes, and merge PR #193 only when all required checks pass and GitHub confirms mergeability. Emulator/device review remains not run per repository policy.


## Handoff — 2026-10-29: OpenCode GitHub Actions agent setup

- **Objective:** Add an owner-triggered OpenCode GitHub Actions workflow after the user confirmed adding the `OPENCODE_API_KEY` repository secret.
- **Branch:** `agent/opencode-github-actions`.
- **Change:** Added `.github/workflows/opencode.yml` using the official `anomalyco/opencode/github@latest` action and `opencode/big-pickle`, which the current OpenCode Console model documentation lists as free.
- **Invocation:** The repository owner `RamProjector` can trigger the workflow by commenting `/oc` or `/opencode` on an issue/PR or PR review comment. Other actors are filtered out to reduce abuse and model usage.
- **Credential handling:** Workflow reads `secrets.OPENCODE_API_KEY`; no credential value is stored in repository files or logs intentionally.
- **Required external setup:** The OpenCode GitHub App must also be installed for this repository. This workflow file alone cannot install the app or verify the secret's existence/value.
- **Validation:** Workflow syntax and a real model invocation have not yet been run in GitHub Actions. Verify the first manually triggered run and inspect the resulting PR/checks before relying on the agent.
- **Safety/limits:** The selected model is documented as free, but availability and rate limits may change. Workflow only allows the repository owner to invoke it and has a 20-minute timeout. No automatic merge or production changes are enabled.
- **Next action:** Open a PR for this workflow, then verify required checks and the first real invocation after confirming the OpenCode GitHub App installation.


## Handoff — 2026-10-31: requester incident-message discoverability

- **Objective:** Make requester messaging visible at the active-emergency point without introducing a standalone requester Chats tab.
- **Implementation:** Requester Home's active-emergency card now receives the existing incident-chat navigation callback and displays a full-width `Open incident messages` action for the active incident. The action passes that incident's ID into the existing chat route; existing request-list and notification entry points remain.
- **Research basis:** Android navigation guidance reserves bottom navigation for top-level destinations; child/detail actions should be reached contextually. Android recommends 3–5 primary destinations. See https://developer.android.com/design/ui/mobile/guides/layout-and-content/layout-and-nav-patterns.
- **Security:** No chat RPC, RLS, database schema, sender identity, message content, or notification behavior changed. Existing server-side incident authorization remains authoritative.
- **Validation:** Added source-contract assertions for requester callback wiring and active incident ID routing. CI results must be checked on the final PR head before merge. Emulator/device and live Supabase account checks are not run by this source edit.
- **Branch/PR:** `fix/map-fullscreen-ui-consistency`, PR #215. Keep PR open until exact-head required checks pass; do not claim merge.
- **Next task:** Inspect requester Notifications/Alerts placement and profile/sign-out behavior, then address the next discrete UI task without changing unrelated role workflows.


## Handoff — 2026-10-31: sign-out placement

- **Objective:** Prevent accidental logout by removing Sign out from shared screen headers and moving it to Profile.
- **Implementation:** Shared ScreenHeader no longer renders Sign out. The Profile section now presents a full-width secondary Sign out action and asks for confirmation. Confirmation explicitly states that signing out does not cancel active emergency requests.
- **Affected UI:** Shared components, requester/responder/dispatcher/chat headers, notifications header, role profile section, static notification/navigation contract test.
- **Scope guard:** Existing Alerts navigation remains in place for now. The top-right notification button is the next separate task; do not remove Alerts until notification routing and unread indication are proven.
- **Admin caveat:** AdminAccessScreen is currently a dedicated screen outside RoleShell/Profile. A role-appropriate admin account/session exit destination remains to be designed; do not silently remove admin sign-out access.
- **Validation:** Static contract assertions added. Exact-head Android CI and security checks must pass before merge. No emulator/device session-flow test or live backend operation was performed.
- **Next task:** Add a discoverable top-right notification action that routes to the existing notification inbox, then assess whether the Alerts bottom-navigation destination should be retained or retired.


## Handoff — 2026-10-31: top-right notification entry point

- **Research basis:** Android's Jetpack Compose app-bar guidance describes top app bars as the place for core actions, with actions placed at the trailing/right side; icon actions should use IconButton and a meaningful content description. https://developer.android.com/develop/ui/compose/components/app-bars
- **Implementation:** Shared ScreenHeader now accepts an optional notification callback and displays a trailing bell IconButton labelled **Open notifications**. RoleApp routes that action to the existing Alerts & safety destination. Requester, responder, driver, dispatcher, and incident-chat headers are wired to the route.
- **Validation added:** Static notification contract checks verify callback propagation; Compose instrumented test checks the action is displayed with its accessibility description and invokes the callback.
- **Compatibility:** Existing Alerts bottom-navigation entry remains temporarily as a duplicate route to the same inbox. Do not remove it until device testing confirms the header action is discoverable and the navigation change does not strand notification access.
- **Admin caveat:** AdminAccessScreen is separate from RoleShell and does not yet expose this shared header action.
- **No backend changes:** Notification RPCs, polling, read state, RLS, push delivery, and notification content are unchanged.
- **Next:** Run exact-head CI, then inspect the admin role's profile/session UX and consider badge/unread count only after verifying refresh cadence and performance.


# Active handoff — 2026-10-31: compact requester review action

- **Task:** Prevent the requester location-step primary action from wrapping/clipping on narrow displays.
- **Research basis:** Android navigation/layout guidance supports keeping actions concise and accessible; Android touch-target guidance recommends at least 48dp. Official sources: https://developer.android.com/design/ui/mobile/guides/layout-and-content/layout-and-nav-patterns and https://developer.android.com/guide/topics/ui/accessibility/views/apps-views.
- **Implementation:** Shortened the step action label from `Review request` to `Review`, forced a single line, and preserved the existing 52dp button height, weighted layout, validation behavior, and step transition.
- **Regression coverage:** Added source contract assertions for the one-line label and prevention of the old wrapping label.
- **Scope:** No request payload, validation, SOS submission, location handling, or backend behavior changed.
- **Validation:** CI must verify this exact PR head. Emulator/narrow-device visual check not run.


# Active handoff — 2026-10-31: notification access from every incident-chat role

- **Finding:** Requester incident-chat headers already exposed the notification bell, but responder/driver and dispatcher chat routes did not pass the shared navigation callback.
- **Implementation:** Wired the existing notification destination callback into both remaining role-specific incident-chat routes. No new screen or notification behavior was introduced.
- **Research basis:** Android top app bars host core contextual actions, and notification taps/actions should take users to the directly relevant destination. Official guidance: https://developer.android.com/develop/ui/compose/components/app-bars and https://developer.android.com/design/ui/mobile/guides/home-screen/notifications.
- **Regression coverage:** Static notification contract now requires all three incident-chat route groups to provide the callback.
- **Validation:** Await exact-head CI. No device visual validation or live notification delivery test performed.

# Active handoff — 2026-11-05: FCM client registration foundation
- **Objective:** Connect the existing authenticated Supabase FCM-token RPCs to Android system-notification plumbing without committing Firebase credentials or sensitive notification content.
- **Implementation:** Added the Firebase Messaging dependency, `TacPushApi`/Supabase RPC calls, repository registration methods, `PushTokenCoordinator`, token-refresh service, Android notification channel, `POST_NOTIFICATIONS` guard, manifest service registration, and explicit sign-out token removal.
- **Privacy/security:** Tokens remain in app-private preferences and are never logged. Push alerts are generic; incident details are fetched only after the user opens the authenticated app. Existing RLS/authenticated RPC ownership remains authoritative.
- **Configuration:** Added `docs/FCM_SETUP.md`. Firebase project configuration and a trusted server-side FCM sender are intentionally deployment work; no service account or production credential is in source.
- **Validation:** `python3 tools/test_fcm_registration_contract.py` is the offline source contract. Android compilation was attempted but this sandbox has no Android SDK (`ANDROID_HOME`/`sdk.dir` unavailable); no device or end-to-end FCM delivery test was performed.
- **Next action:** CI/device-test registration, Android 13 permission grant/denial, token rotation, and sign-out removal. Then implement the server-side sender against the existing notification event path with minimal, non-sensitive data payloads.

# Active handoff — 2026-11-05: FCM research-backed CI and permission follow-up
- **Research findings:** Firebase's Android guidance requires a runtime `POST_NOTIFICATIONS` grant on Android 13+ and recommends handling token changes because tokens can rotate after restore, reinstall, app-data clearing, or security events. Firebase HTTP v1 delivery requires trusted server-side credentials/application-default credentials and the `firebase.messaging` scope; these must never be placed in the Android app.
- **Implementation follow-up:** AppRoot now requests notification permission once after an authenticated session is available. The FCM service has a narrowly scoped lint suppression after its explicit permission check. The pre-existing incident-chat source contract was made robust to the new `TacPushApi` interface instead of relying on a contiguous interface-string assertion.
- **Validation:** All local source, FCM, Android-source, RPC-grant, and diff checks pass. PR #264's first run had only the brittle chat assertion and notification lint failure; fixes are pushed in `e39916354915e18bd5b1f615a9caa511dd704f23`.
- **Next:** Verify the new exact-head PR checks. Do not merge until source/build checks pass. After merge, the next implementation slice is the trusted server-side sender, contingent on an approved Firebase project credential/ADC deployment path; no live push test is authorized from this sandbox.

# Active handoff — 2026-11-06: trusted server-side FCM sender foundation
- **Objective:** Start Firebase HTTP v1 delivery using ADC without placing credentials in the repository or Android app.
- **Implementation:** Added `App\\FcmHttpV1Client` using `google/auth` `ApplicationDefaultCredentials` and the Firebase Messaging OAuth scope; added `FcmNotificationDispatcher` and `php artisan tacresq:dispatch-fcm`; reads unread Supabase inbox events and registered tokens with a server-only service-role key, sends minimal data-only messages, records an idempotent per-notification/token ledger, retries stale claims after 10 minutes, and removes invalid tokens reported by FCM. Added the pending `fcm_delivery_attempts` migration, private config examples, Docker dependency, CI contract, and deployment documentation.
- **Security boundaries:** No public dispatch route, no service-account file, token, privileged key, incident narrative, coordinate, or phone data added. The sender prints aggregate counts only. Delivery remains disabled until deployment supplies `SUPABASE_SECRET_KEY`, `FCM_PROJECT_ID`, and ADC securely.
- **Validation:** `test_fcm_server_contract.py`, `test_fcm_registration_contract.py`, migration-history alignment, Render startup/bridge contracts, Android chat contract, RPC-grant contract, and `git diff --check` pass. PHP syntax, Docker image build, live Supabase migration, ADC authentication, and live Firebase delivery were not run because PHP/Docker/credentials are unavailable in the sandbox.
- **Next:** Review exact-head CI, then merge only after required checks pass. Separately authorize and configure the pending Supabase migration plus a private scheduler/worker; do not claim live delivery until a synthetic non-sensitive device test passes.


# Active handoff — 2026-11-07: FCM operational hardening and documentation alignment
- **Objective:** Reduce rollout risk after merging the FCM client and trusted server sender.
- **Implementation:** Added `php artisan tacresq:dispatch-fcm --check-config`, which validates Supabase/Firebase configuration and ADC token minting without reading notifications or sending a push. It never prints credentials or OAuth tokens.
- **Documentation:** Updated `README.md`, `backend/README.md`, `docs/COMPLETION_TRACKER.md`, `docs/PRODUCT_SCOPE.md`, `docs/SUPABASE_BACKEND.md`, `docs/FCM_SETUP.md`, `docs/FCM_PUSH_DELIVERY_SECURITY_GATE.md`, and `docs/APP_FEATURE_GAPS_AND_ROADMAP.md` so FCM is described as implemented but not live/device-validated.
- **Validation:** `test_fcm_server_contract.py`, `test_fcm_registration_contract.py`, `test_migration_history_alignment.py`, `check_android_source.py`, stale-claim scan, and `git diff --check` pass. PHP/Android compilation and live Render execution remain unavailable in this sandbox.
- **Security:** No credentials, tokens, provider responses, incident narratives, or coordinates were added. The configuration check is not a public HTTP route.
- **Next:** Open a focused PR; after merge, run `php artisan tacresq:dispatch-fcm --check-config` on the private Render worker, then perform one synthetic physical-device delivery test. Do not claim push delivery from the configuration check alone.


# Active handoff — 2026-11-13: live Supabase migrations and end-to-end validation
- **Target:** TACResQ-School-Project / Supabase project `kttguamhznoflzagfutr`; branch `fix/notification-tap-identity-and-routing`; PR #294 remains draft.
- **Database:** Applied all nine previously pending migrations. Supabase ledger now contains 39 versions. Repository migration filenames and `tools/test_migration_history_alignment.py` align to those exact versions; no unapplied migration files remain.
- **Deployment detail:** The location receipt/rate-limit index is intentionally concurrent. Supabase's migration tool wraps submitted migrations in a transaction and rejected `CREATE INDEX CONCURRENTLY`; the index was created via direct SQL and verified, then the corresponding ledger row was recorded using a no-op `CREATE INDEX IF NOT EXISTS`. The repository's clean replay script executes it outside an enclosing transaction.
- **Runtime checks:** Rollback-only PostgreSQL test passed synthetic signup/requester-only role enforcement, invalid signup rejection, requester pending cancellation, responder GPS write and eight-second rate limit, dispatcher-only fresh location read, Admin page/role-change/audit path, non-admin denial, and emergency location fallback validation. Test rows/users were rolled back.
- **Live state:** Role/duty violations = 0; invalid/missing SOS location rows = 0. Four pre-existing profiles have incomplete name/phone values and remain unchanged.
- **Review:** Security advisor reports five RLS-on/no-policy tables (these intentionally block direct client table access), 14 authenticated-callable SECURITY DEFINER RPCs with auth checks/grants, and leaked-password protection disabled. Performance advisor reports four unindexed FK constraints, six RLS auth-initplan opportunities, and eight currently unused indexes; do not drop/add indexes without validating query workload.
- **CI:** After renaming migration files, stale hard-coded migration paths were updated in `test_required_request_and_admin_feedback.py`, `test_android_admin_rpc_contract.py`, `test_location_rpc_search_path.py`, `test_location_contract.py`, and `test_requester_active_incident.py`. The current exact-head CI run still needs to complete, including clean PostgreSQL replay and Laravel/dashboard integration.
- **Device/operations:** Android JVM tests and build pass on the preceding head; instrumentation tests were compiled but not executed on a device. Real FCM delivery, notification tap/process recreation, physical device/OEM tests, Render worker configuration, and signed release artifact remain rollout checks. No production Auth user, incident, or location row was changed by the synthetic test.
- **Do not merge PR #294 until all exact-head required checks pass and manual device/FCM acceptance is separately completed.**


# Active handoff — 2026-11-13: consolidated notification PRs

- **Objective:** Resolve overlapping PR #295 and #296 notification stability changes and address the review findings before merge.
- **Branch/PR:** `fix/notifications-screen-stable-lifelink-pattern`, PR #296. The combined application-code head validated below is `f15f2c51c2be0a21563b32776a58a72a6ab146f6`, based on `main` at `e1cc01d6aa14e7d4255dc3fd9e4015985a54d90b`.
- **Implementation:** Removed the unsupported `wss` assignment from OkHttp's `HttpUrl.Builder`; OkHttp keeps the supported HTTP(S) URL and upgrades it for WebSocket. Realtime startup/teardown failures are contained while coroutine cancellation propagates. A caller-verified focused notification is moved to the top and de-duplicated. PR #295's startup regression test and ViewModel fallback behavior are included, with focused-alert and URL regression checks.
- **Review response:** Addressed the PR #296 review findings about the invalid URL scheme and a focused notification remaining below the fold. The source contract was corrected to assert the cancellation-safe lifecycle wrapper.
- **Validation on application-code head `f15f2c51c2be0a21563b32776a58a72a6ab146f6`:** Source checks, Android debug/release APK builds, Android JVM unit tests and debug lint, clean PostgreSQL migration replay, Laravel/dashboard integration, repository security guardrails, CodeQL Android, CodeQL Web/GitHub Actions, static UI/workflow review, static security/correctness review, RPC-grant contract, and advisory prototype checks all passed. The top-level CodeQL summary is neutral because two scan configurations are not found on `main`; both configured language/security jobs passed. CodeRabbit was skipped because manual review is required for this OSS repository. Instrumentation tests were compiled but no physical-device execution or Logcat crash trace is available.
- **PR cleanup:** PR #295 is the overlapping fallback-only change and should be closed as superseded after PR #296's final exact-head checks pass.
- **Deployment boundary:** The TACResQ Render service auto-deploys from `main`. Merging PR #296 will deploy; wait for the user's explicit approval before merge. No live config or database changes are included.


---

# Current handoff — 2026-11-16: activity and incident lifecycle failure safety

- **Objective:** Harden the TACResQ Android activity/incident lifecycle so unexpected repository exceptions do not crash high-value workflows or strand loading/busy/freshness state.
- **Research:** Reviewed current MainActivity notification handoff, AppRoot role routing, SessionStore persistence, requester/responder/dispatcher/chat ViewModels, lifecycle-aware state collection and polling, incident state model, and existing regression contracts. Official Android guidance recommends lifecycle-aware collection/effects and catching likely exceptions inside ViewModel coroutines while rethrowing CancellationException; Kotlin documents uncaught launch exceptions as unhandled failures.
- **Changes on branch:** `agent/activity-lifecycle-failure-safety`, based on main `088e7415e8108693f8b79ca1db0b7130edc6119a`.
  - Added `RepositoryCall.kt` to normalize unexpected exceptions from Result-returning repository calls while preserving cancellation.
  - Hardened dispatcher refresh: coalesces overlapping refresh requests, releases its job slot in finally, fails assignment freshness closed, and surfaces unexpected failures.
  - Hardened dispatcher assignment: synchronously claims busy state to prevent rapid duplicate requests and safely reports unexpected repository exceptions; failed assignment confirmation invalidates local freshness.
  - Hardened requester incident refresh: safely handles unexpected network/cache failures, clears refresh job state, and marks live incident state unavailable on unexpected exceptions.
  - Hardened chat refresh, pagination, text sends, and image sends with the same cancellation-safe repository boundary.
  - Added JVM tests for exception conversion/cancellation preservation, a source regression contract, and `docs/ACTIVITY_AND_INCIDENT_LIFECYCLE_RELIABILITY.md` describing role workflows, lifecycle scenarios, and unverified behavior.
- **Validation:** Not yet run on the branch. GitHub Actions must validate the exact PR head before merge. Emulator/physical-device execution is not planned as a blocker; report as not run.
- **Production boundary:** No Supabase migrations/data, Render settings, credentials, real incident records, or FCM sends were changed. Merging to main may trigger the repository's automatic Render deployment even though these changes are Android/source/docs only. Do not merge until the user explicitly authorizes that deployment side effect.
- **Next:** Run the new Python source contract and Android JVM/build CI on the PR head; inspect the complete diff for Kotlin/test failures; then present the PR and wait for explicit approval before merge/automatic Render deploy.


---

# Follow-up hardening — 2026-11-16: chat conversation instance isolation

- **Finding:** The chat ViewModel checked only `activeIncidentId` before applying async results. If a user closed and reopened the same incident while a read/send was still in flight, the old response could pass the incident-ID check and mutate the new conversation state.
- **Fix:** Added a monotonically increasing conversation-generation token. Refresh, pagination, text-send, and image-send results now require both the incident ID and the generation captured when the operation began. Opening a different conversation and closing the current one invalidate older work. Close now cancels refresh, pagination, and send jobs and clears their references.
- **Regression contract:** Extended `tools/test_activity_lifecycle_failure_safety.py` to require four generation captures, all eight guarded result handlers, generation invalidation, and cancellation/clearing of chat jobs.
- **Documentation:** Updated `docs/ACTIVITY_AND_INCIDENT_LIFECYCLE_RELIABILITY.md` with the same-incident reopen race and required close-during-send scenarios.
- **Validation:** This changes PR #307's head. All prior CI results apply only to the previous commit; the updated exact head must complete a fresh full workflow run before it is considered validated. No merge, Render deployment, Supabase change, or FCM send was performed.


---

# Follow-up hardening — 2026-11-16: responder action serialization

- **Finding:** Responder duty/status actions and location-sharing resume checked `busy`, but published `busy = true` only after the launched coroutine began. Rapid taps could race into multiple operations. The resume path also lacked a guaranteed busy reset if a repository or tracking call threw.
- **Fix:** Responder actions now claim the busy state synchronously before launching. The shared action runner clears busy in `finally`, including cancellation and unexpected failures. Location resume verifies the current incident assignment and responder identity through the cancellation-safe repository boundary, leaves sharing off on verification failure, and always releases busy.
- **Regression contract:** Extended `tools/test_activity_lifecycle_failure_safety.py` to assert synchronous busy claims, exception-safe identity/assignment checks, and finally-based cleanup.
- **Validation:** PR #307's exact head changed again; all previous CI results are stale for this commit. A new full exact-head workflow run is required. No production deploy, Supabase mutation, Render configuration change, or FCM send was performed.


---

# Follow-up hardening — 2026-11-16: requester submission and draft recovery

- **Finding:** Requester SOS creation and pending-SOS retry/discard handled normal repository `Result` failures but could leave `sending` set if a repository call threw unexpectedly. Draft restore/save/clear and the post-submit draft clear also lacked a uniform exception boundary.
- **Fix:** Applied the cancellation-safe repository wrapper to SOS creation, pending retry/discard, and draft persistence. SOS and pending-recovery operations now release transient sending state in `finally`. The original pending-submission identity and existing no-replacement-SOS rules remain unchanged; an accepted-but-unverified SOS still explicitly tells the user not to resend it.
- **Regression contract:** Extended the source contract to cover requester create/retry/discard, draft restore/save/clear, and finally-based sending-state cleanup.
- **Validation:** Exact-head CI must run after this commit. Previous checks are not evidence for the latest head. No Supabase or Render change, live SOS, FCM send, or production deployment was performed.


---

# Validation correction — 2026-11-16: chat source-contract update

- The first CI run after the lifecycle follow-ups failed in `tools/test_android_chat_contract.py`, which still required the previous incident-ID-only callback guard.
- Updated that existing chat contract to require the new incident-ID + conversation-generation guard. The failure was a stale test expectation, not a Kotlin compiler result; Android build jobs were still running at the time.
- The latest commit is `ea6eeb5146949494f1fbe20af06eb2ccd1153cf3`. All workflows must be checked again against this exact head. Do not count earlier successful workflows or the failed source-check run as validation for the new head.


- **CI integration:** Added `tools/test_activity_lifecycle_failure_safety.py` to the Android source-check workflow so the new dispatcher/requester/responder/chat lifecycle regression contract runs on every PR, rather than existing only as an uninvoked test file.


---

# Research and audit continuation — 2026-11-17

- **Documentation:** Added [Security and Reliability Control Matrix](docs/project-memory/SECURITY_RELIABILITY_CONTROL_MATRIX.md) and indexed it in project memory. It maps OWASP API Security Top 10/ASVS/MASVS, Android location, Supabase/PostgreSQL, and FCM guidance to TACResQ source paths, confirmed gaps, acceptance tests, and limitations.
- **Exact PR refresh:** PRs #316–#321 were open, unmerged, and reported mergeable. Exact heads checked: #316 `21e8c5eb3c5013256aa9063ae3736c15c20d057e`; #317 `5ba1727f760aeb2a22f79198e2048db727af69b7`; #318 `1276b6b22473982c7781dbcfac654ff541e6f917`; #319 `02c1e7bb05b6965adae01b811b708a457264f63f`; #320 `21495bfbe7d93c87850ab9151b6cf156c1081d8f`; #321 `f44af2d88a8c822ab911612352a9cf65a114137a`. Returned TACResQ CI, Security, RPC grant contract, and Frontend Review workflows completed successfully for each exact head. PR #316's Render live smoke also completed successfully. These results do not prove live migration application or device behavior.
- **Live Supabase read-only finding:** migration ledger ends at `20261116042927_responder_incident_claiming`. It does not include the already-committed repository migration `20261122050807_pin_api_units_search_path.sql`. Live `public.api_units()` remains SECURITY DEFINER with `search_path=pg_catalog, public, auth`; repository migration narrows it to `pg_catalog`. This is a pending deployment drift issue. No live migration was applied.
- **Location trace:** `LocationProvider.kt` uses FusedLocationProviderClient; `Models.kt` GeoFix retains coordinates, accuracy, capture/elapsed timestamps, permission precision, and manual selection. The incident RPC payload sends `location_source` (gps/manual/none), not a provider identifier. Do not add a provider column until the full edit/responder-write path and source semantics are verified.
- **No production side effects:** no live schema/data/configuration change, deployment, notification send, or PR merge was performed.
- **Next action:** review PR #316–#321 for unresolved comments and current exact-head checks; then add isolated two-session concurrency coverage where missing. Keep live migrations pending absent explicit approval.


## PR #322 follow-up — 2026-11-17

- Opened [PR #322 — Document TACResQ security and reliability control matrix](https://github.com/RamProjector/TACResQ-School-Project/pull/322).
- Branch: `agent/security-reliability-control-matrix`; latest observed head before this handoff update: `6e2eefbe3f18b0a3570f2abf45326dc3dea2ab90`.
- Documentation-only scope: standards-to-source control matrix, project-memory index, and this handoff. README index line-break formatting was corrected after diff inspection.
- PR #322 workflows were observed running at the initial head `74463939626d463c0abdd50d09b011b29caec655`; they must be rechecked for the latest head.
- No local checkout/content-link validation was run. No live DB migration, deployment, or merge was performed.


## Concurrency validation update — 2026-11-17

- PR #317 now has a true two-session PostgreSQL 16 race test for one responder claiming two incidents. Latest-head clean migration replay passed and emitted both expected PASS assertions (one `claimed`, one `UNIT_BUSY`, final one assignment/one assigned incident).
- PR #319 now has a true two-session race between dispatcher claimability enable and requester cancellation. Latest-head migration replay is still running; verify the final log before marking it passed.
- Both tests run only against disposable CI PostgreSQL using synthetic accounts. No live Supabase changes.


## Latest exact-head validation — 2026-11-17

- PR #317: `84a95488872d4808a837bd7d03646b1290de8ab2`. TACResQ CI passed, including clean PostgreSQL migration replay and the cross-incident two-session race; RPC grant contract and Frontend Review passed. Security/CodeQL was still in progress at last poll.
- PR #319: `b21f8cd7d9697b7c358a25e09e342d3470950248`. Clean PostgreSQL migration replay passed, including the two-session dispatcher-toggle/requester-cancellation race; RPC grant contract and Frontend Review passed. TACResQ CI and Security were still in progress at last poll.
- Both PRs remain open/unmerged. No live Supabase migrations were applied.


## TACResQ audit continuation — 2026-11-17 (latest)

- PR #317 exact head `84a95488872d4808a837bd7d03646b1290de8ab2`: TACResQ CI, TACResQ Security, RPC grant contract, and Frontend Review passed. Open/unmerged.
- PR #319 exact head `b21f8cd7d9697b7c358a25e09e342d3470950248`: TACResQ CI, TACResQ Security, RPC grant contract, and Frontend Review passed. Open/unmerged. Runtime authenticated DML-denial/RPC-success integration check remains pending.
- PR #322 latest documentation head `d701f9f9164c8fc3056b89dee3ebaa41304c9e8f`: audit matrix refreshed with live advisor, function ACL/search-path, and RLS no-policy table grant evidence. Exact-head workflows are pending/not yet returned at the latest poll. Compare reports 12 commits ahead and 0 behind main; PR currently reports mergeable.
- Live Supabase read-only advisor recheck: health 0; security 5 RLS-enabled/no-policy tables, 18 authenticated-callable public SECURITY DEFINER functions, leaked-password protection disabled; performance 4 missing FK indexes, 6 RLS initplan warnings, 8 unused-index candidates.
- Direct privilege checks show all five RLS/no-policy tables have zero policies and no anon/authenticated table privileges. Do not add policies merely to silence the advisor.
- SECURITY DEFINER catalog/ACL review found no EXECUTE grants to PUBLIC among inspected public/private functions. `private.tacresq_is_incident_assignee(bigint)` has an unnecessary `public` search_path entry; schema-qualified body references and no confirmed exploit. `public.api_units()` remains the known live search_path drift.
- No live migration, data mutation, deployment, FCM send, or merge was performed. Continue function-by-function authorization review and plan any search_path hardening as a forward-only migration after checking repository history and dependencies.


## Authenticated RPC review continuation — 2026-11-17

- Reviewed all 18 public SECURITY DEFINER RPC definitions currently executable by `authenticated`, plus the private incident-chat authorization helper.
- Reviewed access controls include admin-role checks, requester ownership checks, recipient-scoped notification operations, chat participant authorization, bounded message/notification/admin-page inputs, message idempotency, and image MIME/path/size/object verification.
- Confirmed the current live legacy `api_admin_list_users()` still returns all profile PII without pagination to admin callers. PR #321 removes client EXECUTE and stale dashboard typing; its exact-head four workflows passed. Its clean migration replay now checks that authenticated cannot execute the legacy RPC while the bounded paginated RPC continues to work. A live PostgREST authenticated-session test remains unrun.
- Live claim RPCs still predate #317 and #319 until those migrations are applied. Do not treat passing CI as production deployment.
- `api_claimable_incidents()` is currently unpaginated; this is an operational scale concern, not a confirmed exposure, because access is restricted to authenticated on-duty responders/drivers. Add bounded paging only with queue completeness and emergency workflow tests.
- No confirmed cross-account disclosure or privilege escalation was established by static review.
- PR #317, #319, #321, and #322 remain open/unmerged; no live database migration or deployment performed.


## Location provider provenance trace — 2026-11-17

- Traced Android requester/responder location capture through `LocationProvider.kt`, `GeoFix`, Supabase RPC request DTOs, and live PostgreSQL columns.
- No provider name is currently captured or stored. `location_source` means GPS/manual/none; it is not the provider identity.
- Requester capture uses Google Play services `FusedLocationProviderClient.getCurrentLocation`; responder sharing uses fused `requestLocationUpdates`. `GeoFix`, `CreateIncidentV4Rpc`, `RecordLocationRpc`, and the database schemas omit provider metadata.
- Live `location_logs.received_at` already records server receipt time; incident `created_at` provides server row creation time.
- Recommendation: if operationally needed, store a constrained `capture_provider` diagnostic value such as `google_fused_location` or `manual_map_selection`, distinct from existing `location_source`; keep `map_data_provider` separate and only set it when that provider actually supplies a selected coordinate/address. Treat client values as untrusted diagnostics, never proof of physical presence.
- No payload or schema changes made pending confirmation of which provider distinction is required.


---

# Implementation phase closeout — 2026-11-17 12:27 PHT

## Scope and execution boundary

- The active implementation set remains PRs #316–#322. Do not add UI redesign scope, unrelated features, or replacement PRs during this closeout.
- The seven-PR integration candidate is recorded as `cef63fa713dc3488b76952791742d91ebd0cf4bf`, assembled from the reviewed PR snapshots with the shared CI workflow, migration replay harness, migration-history inventory, and project-memory index reconciled.
- The candidate record reports successful combined TACResQ CI, TACResQ Security, and RPC grant-contract workflows. It includes the six timestamp-ordered migrations, authenticated-role SQL checks, concurrency suites, Android builds/JVM checks/lint, dashboard build/type checks, and Laravel integration (77 tests / 229 assertions).
- This evidence is historical candidate evidence, not proof that a later PR head or production environment has been validated. Preserve exact-head checks after any subsequent source change and do not describe CI as device or production acceptance.

## Implementation disposition

- Review-thread refresh found no outstanding inline review threads on PRs #316–#322.
- The recorded combined candidate resolves the known cross-PR replay/CI/history-file integration concern for the snapshots it contains. Do not make speculative changes to already-integrated migrations or tests merely to create more commits.
- Keep the existing PR scopes and merge order: #316 → #317 → #318 → #319 → #320 → #321, then #322 documentation. This is a sequencing recommendation only, not merge authorization.
- Remaining items are acceptance/operational gates rather than reasons to expand the current implementation set: isolated live PostgREST verification, physical-device GPS and OEM behavior, notification/FCM delivery behavior, live routing-provider behavior, production migration planning, and operator review of leaked-password protection.
- The live `api_units()` search_path drift remains a deployment-history issue: the repository hardening migration exists, but the live migration ledger had not recorded it at the last read-only inspection. Do not apply migrations or mutate live data as part of this PR work.

## Validation sequencing instruction

- Finish and record any justified source/documentation commits across the active PRs before starting a new validation cycle.
- No tests or CI were started for this closeout commit. The next validation cycle must target the final exact heads after the implementation commit set is frozen.
- No PR merge, live Supabase migration, Render change/deployment, secret change, FCM send, or production data mutation was performed.


## GPS map collision handling — 2026-11-17

- **Finding:** Incident and dispatcher field-unit pins can render inside the same tap area. Selecting the top marker alone can make the other emergency location difficult to reach.
- **Implementation on PR #334:** Added screen-projection collision detection using MapLibre `Projection.toScreenLocation`, scaled to a 48 dp radius. When multiple marker anchors overlap the tap area, the bottom sheet presents explicit choices for each nearby incident, field unit, or device location. The tapped marker is listed first. Choosing an entry then uses the existing typed marker-ID behavior.
- **Safety/UI:** No coordinate merging or synthetic cluster count; no location sharing, permission, freshness threshold, routing, backend, or database changes. Stale field-unit choices explicitly say last-known/not-live. Chooser rows have full-width 52 dp minimum touch targets and button semantics.
- **Test additions:** Added pure JVM coverage for screen-radius boundaries and invalid points/radii. Tests were not run, per the current no-checks-after-commit instruction.
- **Research note:** MapLibre 13.x Projection returns screen-space PointF coordinates relative to the MapView; the threshold is converted from dp using display density. See `docs/GPS_MAP_INTERACTION_REVIEW.md`.
- **Remaining:** Device validation across zoom/pitch/compact layouts, marker icon footprint review, annotation redraw profiling, and a separately researched renderer/GeoJSON clustering migration. No build, tests, emulator, device, or performance checks run.

- **Follow-up safety guard:** Chooser selections are checked against the latest visible incident, current validated responder reports, or current one-time device fix before opening details. Expired/replaced entries show a refresh/retry message rather than selecting stale marker metadata.


## GPS annotation redraw invalidation — 2026-11-17

- **Finding:** The MapLibre annotation effect watched raw incident/responder collections and route result objects. Routine refreshes could clear and recreate all markers and route lines even when visible marker content was unchanged.
- **Implementation on PR #334:** Replaced raw collection/object dependencies with a render signature for incident coordinates/type/status/location source/accuracy/notes/age; responder coordinates/accuracy/freshness/age; device coordinates; and displayed route geometry. Map instance/style, selected incident, and live-navigation state remain explicit dependencies.
- **Scope:** No renderer migration, data-model change, tracking behavior change, or freshness-threshold change. No profiling or tests run; improvement is an invalidation reduction by code inspection, not a measured performance result.


## GPS renderer incremental reconciliation — 2026-11-17

- Researched MapLibre Native Android 13.7.1 marker APIs. Existing markers expose mutable position/icon/title/snippet and MapLibreMap.updateMarker; individual markers and polylines can be removed without clearing the whole map. Official references: https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.annotations/-marker/index.html and https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.maps/-map-libre-map/index.html.
- PR #334 now reconciles incident, field-unit, and device markers by stable domain keys. Unchanged markers retain their annotation objects/IDs; changed markers update in place; removed records remove only their own marker.
- Route rendering is tracked independently and only replaced when the displayed route geometry hash changes. A full clear remains for a changed MapLibre map instance.
- This reduces work by code-path inspection; no runtime profiling or device evidence is claimed. Route hash collision risk remains theoretical and should be eliminated by exact geometry signatures if this optimization is extended.
- No clustering migration, API/provider change, database change, location-sharing change, or backend change was made. No tests/build/emulator/device checks run per user instruction.


## MapLibre clustering research — 2026-11-17

- Confirmed the current MapLibre Android 13.7.1 SDK supports native GeoJSON clustering; core Android support dates to 4.2.0. APIs include cluster enablement/radius/max zoom/min points, cluster expansion zoom, child retrieval, and leaf retrieval.
- Corrected cluster-radius interpretation: `withClusterRadius` is measured in 1/512ths of a tile in the Android API documentation, not Android dp. Do not reuse a numeric default as a dp/screen-pixel specification.
- Architecture decision: separate incident and field-unit sources; keep device preview and routes outside clusters; keep stale responder locations distinguishable from fresh/aging reports; use stable domain IDs and revalidate tapped leaves against current state.
- Cluster taps should expand by native expansion zoom, falling back to a bounded leaf chooser only when expansion cannot separate points. Preserve selected-feature state through data/style updates.
- Keep renderer clustering and legacy Annotation Plugin migration as separate changes. Current PR source change only reduces redraw churn; this research does not claim clustering is implemented.
- References: https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.style.sources/-geo-json-options/index.html ; https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.style.sources/-geo-json-source/get-cluster-expansion-zoom.html ; https://maplibre.org/maplibre-native/android/examples/styling/circle-layer/.


## Exact renderer invalidation signatures — 2026-11-17

- Replaced route geometry hash with exact ordered coordinate pairs to avoid hash-collision false equality and stale route display.
- Removed responder icon hash from marker signatures; freshness state already fully determines the current stale/normal icon class.
- Confirmed MapLibre 13.7.1 API documentation supports the marker mutation/update and individual removal methods used by the incremental reconciler. These are legacy deprecated APIs; no claim of migration made.
- References: https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.annotations/-marker/index.html ; https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.maps/-map-libre-map/index.html.
- No tests/build/device checks run.


## PR #334 — Dispatcher incident-list freshness cues (2026-11-17)

- Updated pending and active incident section subtitles to identify the displayed queue as the last loaded, unconfirmed snapshot while refresh is in progress or incident/unit data is stale.
- Cached incident cards remain visible. No queue, assignment, or dispatch behavior changed.
- Commit: pending at handoff; source review only. No build/tests/emulator/device validation performed.


## PR #334 — Dispatcher team progress completeness (2026-11-17)

- Team progress now uses the assigned-user roster as its denominator and counts only distinct per-member status rows belonging to that roster.
- Missing per-member status rows are identified as unavailable; no assignment or status behavior changed.
- Commit: pending at handoff; source review only. No build/tests/emulator/device validation performed.


## PR #334 CI stabilization — 2026-11-18

- Re-inspected the exact PR head and its recorded GitHub Actions results before editing. PR #334 remains open and mergeable; no production migration was applied.
- Corrected the suspicious indentation reported by Android Lint in `IncidentChatScreen.kt` around the pending image retry flag. Commit: `b19cc2a653459f9e17a4ee622277b343f9d1e820`.
- Updated the GPS empty-state source contract to match the accuracy-label prefixes actually used by the current MapLibre screen. This was a stale assertion, not a missing runtime accuracy label. Commit: `eb57c49ad7c82c5d0b2e7dbec77f5521f238f37f`.
- These are source corrections based on the recorded CI logs. No builds, tests, emulator, or device checks were run after the commits, per the existing execution constraint. The new exact-head CI result is still pending and must be inspected before calling the failures resolved.
- Next: inspect the existing duty-status and assignment schema before proposing a duty-session migration. Do not equate login or online presence with on-duty availability. Preserve dispatcher-owned incident milestones and the current active-assignment locks.

## 2026-11-18 — CI blocker repairs
- Corrected the shared assignment-release API contract: FakeTacApi and SupabaseTacApi now accept the same ReleaseIncidentAssignmentRpc body declared by TacApi; the repository sends that typed request body.
- Fixed the Compose delegated-state smart-cast error by rendering the nullable assignment-history error with a safe fallback.
- Updated the dispatcher wait-time source contract to match the intended neutral elapsed-wait display; it no longer expects the removed 15-minute escalation warning.
- Commits: e4bee7a, 342ec65, 4fbf3a3, f971a43, b903eb5.
- Validation pending: GitHub Actions must rebuild the latest branch head. No local Gradle build, emulator/device test, migration deployment, or production Supabase mutation was performed.

## 2026-11-18 — Location contract CI follow-up
- Fixed the failing responder-location source contract: the test still expected freshness/missing-marker copy in the retired web dispatcher dashboard.
- The web dashboard is intentionally admin-only; dispatch operations and responder-location freshness UI remain in the Android app. The updated contract now asserts the web role boundary rather than obsolete dispatcher-dashboard markup.
- Commit: e5823ff.
- Validation: confirmed the updated assertion matches the current Home.tsx role gate and dispatcher retirement copy. Full source-check job and Android builds must be rerun on the new head; no local Gradle build, device test, or production change was performed.

## 2026-11-18 — Closed incident assignment history
- Added a compact “Recently closed” section to the existing Android dispatcher screen, showing at most five resolved or cancelled incidents from the loaded authorized queue.
- Each closed incident exposes the existing bounded, read-only assignment-history query with loading, empty, error, and retry states. No new tab, route, assignment action, or status mutation was added.
- Extended `tools/test_assignment_history_api_contract.py` to guard the closed-incident access and five-item bound.
- Commits: a0a107d (UI), c4eeab2 (source contract).
- Validation: source-level review only; the static test and Android build have not been executed locally. The latest GitHub Actions run must confirm compilation and test results. No production migration or Supabase mutation was performed.

## 2026-11-18 — Closed-incident ordering clarity
- Corrected the dispatcher section label: the five displayed resolved/cancelled incidents are ordered by `created_at` (request time), not by closure time. The UI now calls them “Closed incidents” and explicitly says “Latest 5 by request date”.
- Updated `tools/test_assignment_history_api_contract.py` to guard the accurate label. No incident timestamps, API fields, database schema, ordering logic, or history access behavior changed.
- Commits: `df8c4c4` (UI copy), `8f84a49` (source contract).
- Validation: source review only; the static contract test and Android build have not been executed. No production Supabase or Render changes were made.

## 2026-11-18 — Assignment-history panel state
- Fixed a dispatcher UI state mismatch: the screen stores one assignment-history result in the ViewModel, but each incident card previously kept an independent expanded flag. Expanding multiple cards could leave earlier cards showing a permanent loading state while the shared result belonged to the most recently opened incident.
- Active and closed incident cards now share one expanded incident ID, so opening another timeline closes the previous panel and the visible panel always matches the single loaded history result. History remains read-only.
- Updated the source contract to guard the single-panel behavior and removed an obsolete assertion left behind by the prior closed-incident heading clarification.
- Commits: `0a169fb` (UI), `98783bd` (source contract).
- Validation: source-level review only; no test execution, Gradle build, emulator/device check, or production backend change performed.


## 2026-11-18 — Assignment history chronology
- The assignment-history endpoint intentionally fetches the newest bounded event window first. The dispatcher now reverses that retained window before rendering, so both active and closed incident timelines read chronologically from the earliest retained event to the latest.
- This changes presentation only; the incident filter, descending server query, 50-event repository bound, audit records, and authorization remain unchanged.
- Updated the source contract to guard chronological rendering in both panels.
- Validation: source-level review only; static test and Android build were not executed. No production backend or migration changes.


## 2026-11-18 — Assignment history actor labels
- Replaced raw numeric account-ID labels for other audit actors with “Another dispatcher/admin” in both active and closed incident timelines. The current operator remains “You” and system-generated events remain “System”.
- This is a presentation/privacy improvement only; the immutable event still retains actor_user_id for authorized audit retrieval. No schema, API, or authorization changes.
- Added a source contract to prevent raw actor account IDs from reappearing in the UI.
- Validation: source-level review only; contract test and Android build were not executed. No production backend changes.


## 2026-11-18 — Accurate GPS cluster totals
- Corrected the cluster chooser's total when different map sources overlap: its count now sums every hit cluster's point_count, including a smaller cluster that does not need pagination.
- Single-source cluster choosers now use the source feature's point_count directly. Paging still applies only to sources with more than 50 leaves.
- Added a source contract and CI step to guard mixed-source aggregation and single-cluster counts.
- Validation: source review only; the new contract test, Android build, and device map interaction were not run. No production backend changes.


## 2026-11-18 — GPS camera-restoration contract follow-up
- The exact-head source-check run exposed a second stale assertion in `tools/test_gps_map_fullscreen.py`: it expected incident auto-framing to ignore saved-camera state, while the current map correctly suppresses initial auto-framing when a restorable camera position exists.
- Updated the contract to require the saved-camera guard for both initial field-unit and incident framing, and to verify the selected point set. Production map behavior was not changed.
- Commit: `2da1668`.
- Validation: confirmed the failing assertion from the GitHub Actions log and compared it with the current Kotlin framing branch. The revised test and this note were re-fetched for source inspection; no local test/build/emulator/device checks were run. CI must rerun on the new head.

## 2026-11-18 — PR #334 pre-merge review follow-up

- Reconciled the notification inbox with the newer main-branch behavior: a persistent notification-load error now includes its own clearly labeled **Try again** action while retaining the single shared Refresh control. Updated tools/test_notification_action_feedback.py to require both paths and preserve transient action-error banner behavior.
- Added tools/test_dispatcher_release_assignment.sql as runtime PostgreSQL coverage for dispatcher-only release authorization, primary-member handoff, last-member protection, post-arrival release rejection, restoration of availability when no other active reservation exists, preservation of a legacy active incidents.assigned_to reservation, and actor-attributed release/closure audit events.
- Wired the runtime SQL test into tools/test_supabase_migration_replay.sh after the existing migration and authorization checks.
- Commits: 1c8e034 (notification retry UI), 6aa815b (notification retry contract), 627704e (release runtime test), f15cac4 (qualified PL/pgSQL test variable references), 4ab402f (CI wiring).
- Validation status: source was re-fetched after writes. The new PostgreSQL test has not yet run; it must be validated by the exact-head CI migration replay job. No local database execution, production Supabase migration, Render deployment, emulator, or device validation was performed.
- The PR branch remains based on the same merge-base as main; the four commits on main are being reconciled by preserving the relevant notification behavior rather than blindly merging unrelated history.

## 2026-11-18 — Release-test execution correction

- The first PostgreSQL execution of the new release runtime test caught an ambiguous PL/pgSQL reference where an unqualified incident_id column conflicted with the block variable. Qualified the assignment and audit table references with aliases; no production SQL migration was changed.
- Expanded the runtime test to invoke the public release wrapper as the authenticated database role, verify dispatcher and requester/admin assignment-history visibility under RLS, and assert that a responder is denied by the dispatcher-only function guard.
- The rerun on the corrected test source is in progress. The earlier ambiguous-reference failure is not counted as a pass; inspect the exact latest-head PostgreSQL job before treating release behavior as validated.
- Follow-up commits: e11f566 (authenticated RPC/RLS test), 99f46d0 (role-denial test independent of incident visibility), aad0861 (clarify lifecycle assertion), 80ad7cf (qualify assignment-history SQL references), 94ade35 (correct event-table aliases).


## Dispatcher release legacy-reservation regression — 2026-11-18

- **Exact-head CI finding:** The clean PostgreSQL migration replay and RPC grant workflow both failed in `tools/test_dispatcher_release_assignment.sql`: after releasing a member from the current team, the test observed `duty_status='available'` even though another active legacy incident was intended to reserve that member through `incidents.assigned_to`.
- **Trace:** The release function evaluated the legacy `assigned_to` reservation after deleting current team membership and after the primary-member handoff. The test did not independently assert that its legacy fixture still contained the expected active status and assignee before invoking release.
- **Change:** The release migration now captures whether another active legacy incident reserves the member before changing current membership, and uses that result when deciding whether to restore availability. The runtime test now asserts that the legacy fixture persisted with the intended `assigned_to` and `assigned` state before exercising release.
- **Commits:** `6d47e79` implementation; `51667ce` fixture assertion.
- **Validation:** The failure was confirmed from exact-head GitHub Actions logs. The correction has not yet been validated by a fresh CI run. The fixture assertion will distinguish a bad test setup from a release-path regression if the failure persists. No production migration, Supabase data change, Render deployment, local test, or merge was performed.


## Account recovery research trace — 2026-11-18

- Confirmed Android password recovery is intentionally unavailable today: `AuthScreen.kt` states no email is sent; `SupabaseAuthWire` has no recovery request or password-update endpoint; `AuthCallbackMessage` deliberately ignores URI query/fragment values and only displays a confirmation-return message.
- The existing `tacresq://auth/callback` intent filter provides a starting point, but a secure recovery flow must distinguish recovery from email confirmation, validate/exchange the recovery credential with Supabase Auth, handle cold-start and warm intents, avoid persisting/logging tokens, and provide a real set-new-password screen.
- Added the detailed end-to-end design and validation requirements to `docs/OPERATIONAL_IMPROVEMENT_REVIEW.md`. Do not ship a partial “email sent” state or change production Supabase Auth redirect/template settings without explicit approval.
- Admin portal review found its separate admin-only shell already has brand, admin identity, refresh, and sign-out. No real admin notification stream is currently defined, so do not add a decorative notification control. Audit actor/target fallback behavior is documented; no profile read permissions were broadened.
- Commit: `ec22ead`.
- No application behavior changed in this documentation commit. Exact-head CI was still running at the time of review; check fresh workflows before further source changes. No production configuration, deployment, local build, or device test was performed.


## Password recovery protocol decision — 2026-11-18

- Supabase Auth supports PKCE recovery and a token_hash + verifyOtp pattern, but this repository currently uses Retrofit directly and has no PKCE verifier lifecycle or recovery callback exchange.
- The existing tacresq://auth/callback is a custom scheme, not a verified Android App Link. Do not trust access_token values from arbitrary custom-scheme intents.
- Documented the required choices and security requirements in docs/OPERATIONAL_IMPROVEMENT_REVIEW.md: verified HTTPS App Link + PKCE and secure short-lived verifier persistence, or a deliberately configured/tested token_hash email template + verifyOtp flow.
- Keep the current honest unavailable message until redirect domain and Supabase email-template strategy are confirmed. No recovery code, auth configuration, or production settings were changed.
- Commit: a552e66. Documentation-only; no application behavior changed.

## GPS map async-disposal guard — 2026-11-18

- Traced the MapLibre lifecycle in GpsMapScreen.kt. Lifecycle events and camera/map-load listeners already guarded disposal, but the asynchronous setStyle callback and its nested getStyle callback could still run after the composable was disposed.
- Added disposed checks at both callback boundaries before installing cluster sources or mutating Compose/map state. This is a targeted lifecycle-race fix; no map behavior, permissions, location sharing, or routing policy was changed.
- Commit: 3039ed2. Validation pending exact-head GitHub CI; no device lifecycle test was run, so repeated navigation/background-resume behavior remains a manual verification item.

## Responder location service thread visibility — 2026-11-18

- Reviewed the explicit foreground-service start/stop path, tracking coroutine, assignment monitor, and destruction cleanup. The service already cancels both jobs and its service scope in `onDestroy()`; no duplicate cleanup or restart-policy change was needed.
- Found that `activeIncidentId` is written by service lifecycle callbacks and read by the I/O-dispatched tracking/monitor coroutines without a cross-thread visibility guarantee. Marked the nullable incident ID field `@Volatile`, matching the service's existing treatment of other cross-thread state flags/references. This ensures background loops observe start/stop changes promptly; it does not alter assignment authorization, foreground-service restart policy, or user consent.
- Commit: `85c52c1bbeac39895e30c2460e0c9af716c9f700`.
- Validation: source inspection only. No local Gradle build, unit test, emulator/device lifecycle test, production backend change, or merge was performed. Exact-head GitHub Actions must validate the updated branch.


## Responder tracking ownership guard — 2026-11-18

- Commit: `d18563d2676d18209cbf99c43bfac6bbf2f08c02` — `Guard responder tracking stops by assignment ownership`.
- A late result or exception from a cancelled tracking/assignment-monitor coroutine could call the shared stop routine after a replacement assignment had started. The stop routine now accepts an optional expected incident ID; asynchronous tracking paths supply their owning ID, and stale jobs return without clearing the newer session or its foreground notification.
- Explicit user/service stop and invalid start-command paths retain the unscoped stop behavior.
- Existing `activeIncidentId` volatility and `serviceScope.cancel()` teardown were inspected and are already present; no duplicate changes were made.
- Validation: source-level inspection of all stop call sites and the updated guard. No Gradle build, automated test run, or Android device lifecycle test has been performed for this commit. Verify rapid stop/restart across two assignments and late network failures on-device before release.


## Responder tracking session-generation guard — 2026-11-18

- Commits: `7e4c9c763efa6f09a4623d414df2a9aa31f8e873` and `5562828ce886f9c0d9ef0b1959789a71a183a2e5`.
- Extended the earlier assignment-ID ownership guard with a monotonically increasing tracking-session ID. This handles the important same-assignment stop/restart case, where incident IDs alone cannot distinguish a stale coroutine from the new session.
- Tracking and assignment-monitor jobs capture their session ID; asynchronous stop paths pass both incident and session IDs. The stop routine ignores obsolete sessions, and stale jobs cannot call `stopSelf()` while a replacement session is active.
- Explicit notification stop, invalid command handling, and service teardown retain their service-owned stop behavior. Service destruction also invalidates the current session before cancelling the service scope.
- Validation: inspected all tracking/monitor stop call sites, session checks, and service teardown in the updated source. No Gradle build, automated test run, or Android stop/restart lifecycle test has been performed. Device validation should include stopping and immediately restarting sharing for the same incident, then forcing a delayed network failure from the old request.


## Exact-head CI follow-up — responder tracking and dispatcher release fixtures — 2026-11-18

- **Responder source-contract failure:** The session-generation hardening changed both tracking coroutines to receive `sessionId`, but the static source contract still searched for the old one-argument launch and monitor calls. Updated the contract to require the session-aware launch/monitor signatures and the active-session guard while retaining HTTP failure classification checks. No tracking-service behavior changed in this correction.
- **Dispatcher release SQL fixture failure:** Exact-head migration replay failed because the legacy-reservation test inserted an active `incidents.assigned_to` row but left the profile's stored `duty_status` at its original `available` value. The older single-assignment model's effective status is derived from the incident row; it does not automatically seed the stored profile status. Updated the isolated CI fixture to explicitly seed `duty_status = 'assigned'` with the request identity cleared, then restore the dispatcher identity before exercising the release RPC. This makes the fixture accurately represent a pre-existing legacy reservation and does not change the production migration or live database.
- **Commits:** `fa1c7a0`, `1af6a6f`, `a7cb343`.
- **Validation:** The failures were traced to the exact-head GitHub Actions logs. Both test/contract corrections are committed; they still require a fresh exact-head run. The preceding head's Android debug/release builds, JVM tests, instrumentation compilation, and Android Lint passed. No local Gradle/PostgreSQL test, emulator/device test, production migration, deployment, or merge was performed.


## Responder route and write completion generation guard — 2026-11-18

- **Finding:** The unique tracking-session token already protected the collection loop and stop paths, but two asynchronous side-effect boundaries still compared only the incident ID. A delayed location-write response could update the replacement session's UI state, and an older route request for the same incident/destination could publish its result after the user stopped and restarted sharing.
- **Change:** Re-check the exact incident/session generation after the location RPC returns and before publishing send status. Pass the generation into destination refresh and route recalculation, reject stale work before starting, and re-check it after the routing provider returns. The assignment monitor loop now also uses the exact active-session predicate after each suspend point.
- **Regression guard:** Expanded the responder-location source contract to assert the session-aware helper signatures, monitor loop, and post-write guard.
- **Commits:** `b4987ac`, `881fc26`, `e669097`.
- **Validation:** Inspected every call site for the session-aware route helpers and verified the stale-response guard is immediately after the location RPC. No Gradle build, JVM test, PostgreSQL replay, or Android lifecycle/device test has run for these commits yet. The exact-head CI result is pending.


## Stale assignment-verification completion guard — 2026-11-18

- **Finding:** The tracking and assignment-monitor coroutines checked their generation before starting repository calls, but a cancelled old session could still complete `repository.me()` or `repository.myIncidents()` after a same-incident restart. In that case, the old coroutine could publish a misleading status message or process stale assignment data. The monitor's broad exception handler also compared only the incident ID.
- **Change:** Both coroutines now re-check the exact incident/session generation immediately after each repository suspension and before interpreting its result. The monitor exception handler now uses the same exact-session predicate. This complements the post-location-write and post-route guards added immediately before this change.
- **Regression guard:** Added a source-contract assertion that both repository calls in both coroutines are followed by the generation check, and that the monitor error path is session-scoped.
- **Commits:** `6ac39e7`, `a22a5e5`, `bf98a69`, `fe4f006`.
- **Validation:** Inspected the two `me()` and two `myIncidents()` call sites and confirmed each has an immediate generation check. No Gradle build, JVM test, PostgreSQL replay, or Android lifecycle/device test has run for this update. Exact-head CI is pending.


## MapLibre retry callback generation guard — 2026-11-18

- **Finding:** The initial MapLibre style load had a disposal guard, but the user-triggered `retryMapLoad()` style callbacks did not. A retry completing after screen disposal could still install style sources and mutate Compose state. Repeated retries could also allow an older style callback on the same map instance to overwrite the newest style's source references.
- **Change:** Added a monotonically increasing style-request generation scoped to the map screen. Both initial style loading and retry now capture the generation and verify both the active `MapLibreMap` instance and generation before processing the style and again inside the nested `getStyle` callback. Stale callbacks return without changing UI state or installing cluster sources.
- **Regression guard:** Added a lifecycle contract test requiring generation checks at all four asynchronous callback boundaries.
- **Commits:** `d2865ca` (implementation), `d7e7a9d` (contract test), and this documentation commit.
- **Validation:** Reviewed the initial and retry callback paths and verified that disposal clears `mapLibreMap`, while a newer retry increments the generation. No Android build, JVM test, or device navigation/retry test has run for this update. Exact-head CI is pending.


## Route preview selection-generation guard — 2026-11-18

- **Finding:** The route preview already captured both a request generation and a selection generation. It checked both while acquiring device settings/location, but after the routing provider returned it checked only request generation plus the selected incident ID. If the user moved away from an incident and back to the same incident while an uncooperative provider call was completing, the old response could pass the weaker check and publish a stale route.
- **Change:** Reused the complete `isCurrentRequest()` predicate after the provider call and immediately before publishing the route. The predicate requires the request generation, selection generation, and selected incident ID all to match.
- **Regression guard:** Added `tools/test_gps_route_selection_generation.py` to assert that both generations are checked before parsing and publishing a provider result.
- **Commits:** `16930d7` (implementation), `ed6d1bc` (contract test), and this documentation commit.
- **Validation:** Inspected the full route request coroutine and its selection-generation lifecycle. The new Python source-contract test has not been executed here; no Android build, JVM test, or device route-navigation test has run for this update. Exact-head CI is pending.


## Responder status-controller session isolation — 2026-11-18

- **Finding:** The foreground service's tracking and routing coroutines already used a monotonically increasing session ID to reject stale work, but the app-scoped `ResponderLocationTrackingController` still accepted status updates based only on incident ID. Stopping and restarting sharing for the same incident could therefore let a delayed callback from the old session overwrite the new session's UI status, even when the service itself correctly rejected stale writes.
- **Change:** The controller now records the active tracking-session ID. Location-send, navigation, and service-message updates require both the incident ID and session ID to match. Service-stop updates can be scoped to the ending session; explicit user stop clears the controller token immediately. Navigation enablement receives the active session ID, and service destruction preserves the pre-invalidation ID when clearing controller state.
- **Regression guard:** Extended `tools/test_location_contract.py` to require session-scoped controller updates, stop-token checks, teardown identity preservation, and session-aware navigation enablement.
- **Commits:** `31686e4` (controller token), `f1b8cc0` (propagate identity), `da13acd` (navigation/teardown correction), `527c44a` (scope error status), `d817ac8` (source contract).
- **Validation:** Re-fetched the latest source and traced all controller update call sites; each asynchronous update now carries its captured session ID. The Python source contract has not been executed here, and the Android build/JVM tests have not run for this change. Await exact-head CI. No device lifecycle validation, production migration, deployment, or merge was performed.


## Final merge-readiness gate — 2026-11-18

- **Exact-head CI finding:** At head `f96f71b`, the Source checks job failed only at `tools/test_continuous_navigation_contract.py`: its route-forwarding assertion still searched for the pre-session signature `maybeRecalculateRoute(incidentId, capture.fix)`. The implementation now correctly passes `sessionId`; the same job's preceding responder-location contract passed all 37 checks.
- **Correction:** Updated the continuous-navigation contract to assert the session-aware call `maybeRecalculateRoute(incidentId, sessionId, capture.fix)` in commit `878e828`. This is a test expectation correction, not a production behavior change. Exact-head rerun is pending.
- **Other observed checks at the prior head:** Frontend review and Render live smoke passed; repository security guardrails and CodeQL web/workflow analysis passed. Android demo-mode debug APK build completed, but Android JVM tests were still running and UI instrumentation compilation, Android Lint, Supabase-mode debug build, release build, and artifact upload were pending. Android CodeQL was still building. RPC grant contract was still replaying migrations; its anonymous RPC grant step had passed. The PostgreSQL migration replay and Laravel/dashboard integration jobs were skipped because the source-check dependency failed.
- **Merge gate still required:** All required checks must pass on one exact final head, especially source checks, Android JVM tests, instrumentation compilation, lint, both debug variants, release APK build, Android CodeQL, RPC grants, and clean PostgreSQL migration replay. Resolve any subsequent failures rather than relying on older run results.
- **APK gate:** CI artifact upload must complete and artifacts must be downloaded/inspected. A release APK built without configured signing is not equivalent to a distributable signed release. Preserve the demo-mode debug APK separately from the Supabase-mode debug APK. Do not claim a release is installable/updatable without verifying signing configuration and package/version details.
- **Operational rollout gate:** Dispatcher-progress, assignment-history, profile-guard, and other new Supabase migrations remain unapplied in production. Review the ordered migration set and backup/rollback plan before any production application; do not apply without explicit approval. Confirm required Render environment values and routing rollout flag before deployment; route preview remains fail-closed unless enabled. No deployment or production database change is authorized by this review.
- **Manual acceptance still outstanding:** Install the candidate APK on a real Android device and test requester SOS creation/cancellation/location correction, dispatcher multi-member assignment/progress/release, responder/driver duty and foreground GPS stop/restart, GPS map empty/loading/offline/stale states, chat text/image retry after process death, notifications, sign-out/account switching, adaptive layouts, and admin portal access separation. CI source contracts do not replace these checks.



## Dispatcher release fixture duty-state correction — 2026-11-18

- **Finding:** The clean PostgreSQL migration replay and RPC grant contract both failed in `tools/test_dispatcher_release_assignment.sql` because the legacy-reservation fixture wrote `profiles.duty_status = 'assigned'`. The core profile check constraint intentionally permits only `off_duty`, `available`, `en_route`, `on_scene`, and `transporting`. Assignment is represented separately by `incidents.assigned_to` and `incident_assignments`; expanding the profile constraint would conflate two different state models.
- **Correction:** The fixture now uses the valid `en_route` duty status while retaining the separate active legacy reservation through `incidents.assigned_to`. After releasing the member from the newer team, it asserts that the profile retains `en_route` and that the unrelated legacy incident still reserves the member. Production schema and release-function behavior were not changed.
- **Commit:** `a0526460324504ed474f6915d7e4197e89d0ea82` — `Use valid duty state in legacy release fixture`.
- **Validation:** The patch was applied to the PR branch after verifying the exact old fixture block and assertion. Clean migration replay, RPC grant contract, and all other CI checks must be rerun against the new exact head; no passing result is claimed yet. No production database changes, deployment, APK distribution, or merge were performed.


## 2026-11-18 — Isolate assignment-history RLS test identity

- Investigated the clean PostgreSQL replay failure reported as `Admin should be able to read assignment history under RLS`.
- The authenticated-role RLS assertions looked up the fixture incident ID through `public.incidents`. That makes the history assertion depend on the caller's separate incident-read policy; an invisible incident produces a NULL filter and a misleading zero-row result even when assignment-history RLS is correct.
- Updated `tools/test_dispatcher_release_assignment.sql` to save the fixture incident ID in a transaction-session setting while running as the trusted test operator, then use that retained ID for dispatcher, requester, and admin history assertions. This keeps the history-policy test independent of incident-table visibility and avoids widening production access.
- Commit: `cea59b0a72b23f7de21dfe823380261e61d27215` — `Make assignment history RLS tests independent of incident visibility`.
- Validation is pending on the exact updated PR head. This is a test correction, not a production RLS-policy change. No production database changes, deployment, APK distribution, or merge performed.


## 2026-11-18 — Isolate GPS RPC runtime fixture identities

- Exact-head RPC grant contract run `44247460864` passed anonymous RPC grant checks and clean PostgreSQL migration replay, then failed before GPS runtime authorization assertions because `tools/test_location_rpc_security.sql` inserted auth user UUIDs `150–153`, already used by `tools/test_dispatcher_release_assignment.sql` in the same disposable database.
- Updated the GPS runtime fixture to use UUIDs `250–253` and matching unique test phone/email values. No production GPS RPC, grant, RLS policy, or schema behavior changed.
- Commit: `b6c641557d31211d67e8d6a60bce16e5696cc9ef` — `Isolate GPS RPC test fixture identities`.
- Validation: fetched the committed test file and confirmed all four new UUIDs are present and none of the conflicting UUIDs remain. Exact-head CI must still prove the runtime authorization cases pass. No production database changes, deployment, APK distribution, or merge performed.



## 2026-11-23 — PR #342 Storage test-project drift investigation

- Re-verified PR #342 is open, mergeable, and not merged. Current branch head before this note: `25c7973d65a02c9f653623a7152997d00942c67a`.
- Re-checked the isolated Supabase project `TACResQ-Storage-Test` (`kyomsyprjdseaghdxhdr`) using read-only queries. The live `private.incident_chat_upload_policy` still has only `singleton`, `reservation_ttl_seconds`, `uploads_per_minute`, and `updated_at`; it is missing `reservation_enforcement_enabled`. The read-only schema contract therefore correctly fails closed.
- Supabase migration history reports the reservation migration as version `20261122145444` and also reports a later entry named `test_pr342_storage_policy_review_fixes` (version `20261122145856`). The checked PR branch's `supabase/migrations/` directory contains the tracked reservation migration but no migration with that test-only name. This establishes a migration-history/repository discrepancy alongside the schema mismatch; it does **not** establish exactly which operation caused the missing column.
- The project's Storage logs currently expose `appVersion=1.96.4` for a tenant-management PUT request, not a binary object upload. This is not sufficient evidence of the Storage binary upload implementation or deployed release behavior.
- No remote schema, migration history, bucket, object, or data was modified. No credentials or tokens were requested or exposed.
- **Disposition:** Keep PR #342 open. Clean PostgreSQL replay passes on the PR head, but it cannot repair or prove the state of this separate remote project. Do not apply ad-hoc SQL or reset the project. Before HTTP acceptance, reconcile the test project's migration history and actual schema using a reviewed, forward-only migration process, then use a dedicated synthetic test account/incident to test binary POST, finalization, authenticated download, duplicate/retry behavior, and size mismatch rejection.
- **Validation:** Read-only Supabase schema and migration-history queries; GitHub branch directory inspection; Storage log inspection. No HTTP upload/download acceptance, authenticated Android session, emulator UI workflow, production migration, deployment, or merge was performed.
- **Next action:** Prepare a reviewed, non-destructive test-project reconciliation plan that identifies the expected schema delta and migration-history discrepancy before any remote write is considered.



## 2026-11-23 — PR #342 authenticated Storage HTTP acceptance harness

- Added `tools/test_incident_chat_storage_http_acceptance.py`, a standard-library Python harness for the real Supabase HTTP flow used by Android: reserve RPC, authenticated binary Storage POST with `x-upsert: false`, image-message finalization, idempotent finalization retry, and authenticated binary GET with exact-byte comparison.
- The harness is hard-restricted to the dedicated non-production project ref `kyomsyprjdseaghdxhdr` and its default Supabase URL, requires the explicit `TACRESQ_ALLOW_REMOTE_STORAGE_TEST=1` opt-in, and accepts only a publishable/anon key plus a normal authenticated test-user access token. It does not use or accept a service-role key.
- It uploads a generated 1x1 synthetic PNG and writes one synthetic incident message/object. It intentionally does not delete either. An optional unrelated-account access token checks participant-only download denial.
- Added `docs/PR342_STORAGE_HTTP_ACCEPTANCE.md` with prerequisites, local-only environment setup, safety boundaries, expected coverage, and limitations. The remote schema/history mismatch must be reconciled first; a dedicated synthetic incident and account are required.
- Commits: `0c2998b6da3ec83f06ea9a04cd2b86dcd48a3bf2` (HTTP harness) and `9d6cb2402baf64976ff4a4b357ace7757ab74ac8` (acceptance guide). Earlier reconciliation plan: `138b5b80100d13417376267cd0db0ba9b672bd2a`.
- **Validation boundary:** Static source inspection confirms the harness uses the same authenticated Storage object endpoint and RPC parameter names as Android. It has not been run; no synthetic account/incident credentials were supplied. The test project remains unmodified. Exact-head RPC contract, frontend review, and TACResQ CI workflows were queued/in progress at time of note; do not claim them green until polled on the final head.
- **Disposition:** Keep PR #342 open and unmerged. The harness is a preparation step, not evidence that HTTP acceptance has passed. No remote schema, migration history, bucket, object, user data, production deployment, or strict-enforcement setting was changed.

## Admin portal usability and synchronization follow-up — 2026-11-23

- Simplified administrator-facing sign-in and workspace wording; replaced internal terminology with task-oriented labels (Security, Reports, Activity log) without changing authentication, MFA, or authorization behavior.
- Commits: `1760a8db6d0c29bf53a755b4650319560163ee40` and `2f05899021438c3e3933bef583222c57e910b574`.
- Re-synchronizing PR #344 against the latest `main` while preserving PR #342's newer CI and task-handoff changes. The website visual-foundation contract is retained in CI.
- Automated validation and browser/device acceptance must pass before merge; no production deployment or database changes are included.


## 2026-11-26 — Admin IPS security investigation lifecycle research (Section 44)

- **Scope:** Continued the Admin IPS blueprint on the existing docs/admin-ips-ui-master-plan branch and PR #370. Reviewed the current security-event coverage, trusted-denied-action evidence, authentication collection boundaries, Admin Security status component, Activity Log page, Laravel operation audit writer, and existing correlation/detection research (Sections 42–43).
- **Finding:** The repository supports protected browsing of a bounded set of event sources, but it does not establish a persistent security-investigation case registry, evidence vault, case assignment workflow, formal forensic chain of custody, or staffed escalation process. A source event or rule match must not be described as a confirmed security incident.
- **Change:** Added Section 44 to docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md, specifying the distinction between source events, detections, security investigation records, and TACResQ emergency incidents; proposed human triage dispositions and lifecycle; source-qualified evidence provenance; append-only decision history; explicit human authority/containment boundaries; investigation workspace composition; and closure/lessons learned.
- **Design invariants:** Keep one Admin portal role; preserve existing theme, eight-section information architecture, collapsible sidebar, current backend authorization and emergency workflows. No automated account/session/device/network enforcement, no new top-level navigation, and no case-management controls until persistence and authorization contracts exist.
- **Research basis:** NIST SP 800-61 Rev. 3 (2025), NIST Incident Response project, ACSC incident response planning guidance, and OWASP Logging Cheat Sheet.
- **Commits:** To be recorded after the sequential documentation updates complete.
- **Validation boundary:** Repository source and documentation review plus external standards research. No application code, database schema, RPC, grants, provider settings, notifications, production deployment, or merge changed. Exact-head CI must be rechecked after the documentation commits; existing workflow results are not transferable to a new head.
- **Next:** Verify the three updated documentation files and exact PR head/checks. Keep PR #370 open and unmerged until all required checks pass on one exact head and outstanding review/acceptance requirements are satisfied.


## 2026-11-26 — Admin IPS monitoring assurance and telemetry freshness research (Section 45)

- **Scope:** Continued on the existing docs/admin-ips-ui-master-plan branch and PR #370. Inspected the Admin Overview dependency-probe implementation and display, the data-free Supabase health RPC, Laravel dependency-health CLI tests, and existing security-event coverage and dependency-monitoring research.
- **Verified current implementation:** Admin Overview runs three bounded on-demand probes: Laravel /up, Supabase Auth /auth/v1/health, and the fixed data-free api_dependency_health() RPC using the current Admin session. The browser probes have a five-second bound and distinguish healthy, slow, and unavailable. The UI scopes its summary to those three checks and lists FCM, routing, Storage, end-to-end workflow, and persistent monitoring as outside coverage. The Laravel CLI separately supports configuration-only and explicit live read-only diagnostics.
- **Remaining evidence gap:** No reviewed repository evidence establishes durable probe history, scheduled monitoring, telemetry source heartbeats, ingestion/evaluation pipeline health, independent audit-sink failure monitoring, alert delivery monitoring, or complete emergency readiness. A quiet event stream cannot prove source health or absence of suspicious activity.
- **Change:** Added Section 45 to docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md. It defines four separate dimensions (dependency reachability, telemetry-source health, detection-pipeline health, and coverage/confidence), explicit freshness states and timestamps, source inventory requirements, independent monitor-of-monitor paths, liveness/readiness separation, sustained alert thresholds, operator UI semantics, and acceptance tests.
- **Design invariants:** Keep the current three-probe scope honest; do not introduce a global all-clear score, claim continuous monitoring, add a paid provider/credential/scheduler, or block SOS/dispatch on optional dependencies. Preserve the existing theme, eight-section IA, and collapsible sidebar.
- **Research basis:** NIST SP 800-137, NIST RMF Monitor step, ASD ACSC/CISA/FBI/NSA Best Practices for Event Logging and Threat Detection, and CISA LOTL joint guidance.
- **Validation boundary:** Repository source inspection, tests/source-contract inspection, and external standards research. No application code, database schema, RPC, grants, provider configuration, recurring job, notification destination, production deployment, or merge changed. CI must be checked on the final PR head; no prior-head result is transferable.
- **Next:** Verify all three documentation updates, comment on PR #370, and inspect exact-head CI. Keep the PR open and unmerged until required checks and review conditions are satisfied.


## 2026-11-26 — Admin IPS backup/recovery assurance and Data & Continuity UX research (Section 46)

- **Scope:** Continued on docs/admin-ips-ui-master-plan and PR #370. Inspected AdminConsole Data & Continuity and Security status UI, backup/restore research plan, PostgreSQL and Storage operator procedures, isolated restore checklist, local manifest tools, and Storage bucket inventory SQL.
- **Verified repository UI:** Data & Continuity already has Backup & recovery and Attachment safeguards views. The recovery view correctly states no live backup schedule, off-site copy, freshness record, or completed restore drill is connected. The attachment view correctly says live object inventory, byte-integrity scan, retention, upload/download telemetry, and current provider policy checks are not connected. Preserve this honest boundary; do not add duplicate navigation or a raw media browser.
- **Read-only connected infrastructure check (2026-11-26):** Supabase TACResQ-School-Project ref kttguamhznoflzagfutr is ACTIVE_HEALTHY on PostgreSQL 17.11 in ap-southeast-1. Project detail does not expose billing plan or backup/PITR entitlement. Render TACResQ service srv-db8s5kfavr4c73c5dft0 is a Free Docker web service in Singapore, one instance, branch main, auto-deploy on commit; returned service configuration has no persistent disk. No TACResQ Render Postgres service appeared in the workspace service inventory. No settings or data were changed.
- **Important new provider research:** Supabase docs updated 2026-11-23 describe beta Restore to a new project. For eligible paid-plan projects with physical backups enabled, it can transfer DB schema/data/roles and Auth user data/encryption root key. It does not transfer Storage object bytes/settings, Edge Functions, Auth settings/API keys, Realtime/database settings, integrations, or project add-ons. TACResQ eligibility remains unverified. This qualifies (but does not contradict) the CLI dump exclusion of managed auth/storage schemas: beta provider clone is a separate recovery path.
- **Change:** Added Section 46 to the canonical blueprint. It defines progressive recovery evidence levels, independent component tracking, measured RPO/RTO, isolated restore safety, existing two-view Admin UX contract, append-only trusted evidence feed, and Render recovery boundary. It records that manifests prove local integrity, not recoverability.
- **Design invariants:** Keep existing Data & Continuity two-view IA, current theme, one Admin portal role, and safe evidence-only UI. No backup job, off-site destination, new provider, paid plan, project clone, restore, persistent disk, credential, database/schema, or production setting is added or changed.
- **Research basis:** NIST SP 800-34 Rev. 1 contingency planning; current Supabase Database Backups and Restore to a new project beta docs; current Render Persistent Disks docs.
- **Validation boundary:** Source inspection, read-only Supabase/Render configuration inspection, and external provider documentation review. No actual backup/export, download, manifest creation, restore drill, Auth recovery, Storage copy, or production action was performed. PR remains open/unmerged pending exact-head CI and reviews.
- **Next:** Verify the documentation updates, add a PR #370 evidence note, and inspect checks on the final head.


## 2026-11-26 — Emergency-service continuity and graceful degradation research (Section 47)

- **Scope:** Continued on the existing Admin IPS research branch and PR #370. Inspected Android offline SOS resilience and read-sync research, end-to-end workflow review, encrypted SessionStore/TacRepository behavior, OfflineSyncPolicy and WorkManager scheduler, LocationProvider, FCM Android receiver, Laravel FCM dispatcher, FCM attempt-ledger migrations, and relevant tests.
- **Current safeguards verified in source:** pending SOS is encrypted, owner-bound, retains original request ID/payload through ambiguous failures, and clears only after confirmed success; requester status cache is owner-scoped/read-only with 24-hour expiry; automatic worker is constrained to authenticated read reconciliation and rejects emergency/other mutations; one-time GPS fix does not fall back to lastLocation and exposes permission/service/timeout/invalid/unavailable states; FCM worker has lease/backoff/attempt ledger and Android checks recipient identity before display; Realtime is documented as a refresh hint with inbox reads as source of truth.
- **Critical operational gap:** Existing end-to-end review says the canonical Render FCM dispatch command is not continuously run by service startup and the free-compatible Supabase Cron + pg_net trigger is not enabled in the connected project. Push scheduling is therefore not verified/active. FCM provider acceptance is not proof of device receipt/display; notification read is not responder acknowledgement or dispatch action.
- **Change:** Added Section 47 to the canonical blueprint. It defines dependency-specific failure domains, role-specific requester/responder/dispatcher/Admin degraded behavior, SOS submission state machine and truthful copy, FCM evidence distinctions, retry/idempotency classification, Admin monitoring scope, UI status semantics, and a detailed regression matrix.
- **Design/safety invariants:** No global online/all-clear score; no false empty states; no silent background SOS submission or replay of stale GPS; no blind retries for status/assignment/chat/location writes; no inference of help-on-the-way from a notification; no hotline invention; no production synthetic writes; preserve existing theme, IA, Admin-only portal role, Supabase/Render boundaries, and educational-prototype limitation.
- **External research:** Android offline-first architecture and location lifecycle guidance; Supabase session refresh/token behavior; Firebase Cloud Messaging delivery semantics and message lifespan; OWASP REST error handling. FCM acceptance is explicitly distinguished from delivery.
- **Validation boundary:** Repository source/docs/tests inspection and official documentation review only. No application code, database, RPC, scheduler/trigger, FCM destination, provider setting, live data, or deployment changed. Physical-device outage tests and actual provider delivery remain unverified.
- **PR/CI:** PR #370 remains open and unmerged. At initial check, branch head advanced independently to 51d0c18955f6b1bd21ea7b7ab972df55e03788b4; QA, RPC contract, CI, and security workflows were still in progress, while frontend review, read-only profile verification, automated code review, and Gradle dependency submission had completed successfully. Recheck exact head after documentation updates.
- **Next:** Verify Section 47, skill, and handoff updates; add a PR #370 comment; inspect final-head CI and continue with the next verified safety/reliability gap.


## 2026-11-26 — End-to-end workflow assurance and interaction correlation research (Section 49)

- **Branch/PR:** Continued on `docs/admin-ips-ui-master-plan`, PR #370. At start of this task the exact PR head was `76d1232a4b817aa87f708fd2031264966bed8845`; base/main was `b877cb3819484755145834f528252d13c04fb01b`. The branch already contained Section 48 (security verification strategy), so this work was numbered Section 49.
- **Repository evidence inspected:** Laravel `RequestCorrelationId` middleware, `SupabaseBridge`, `ApiOperationAuditLogger`, `api_operation_logs` migration, incident status trigger, assignment event history, app action audit migration and Admin investigation RPC, security event coverage review, and end-to-end emergency workflow review.
- **Verified correlation behavior:** Laravel generates a fresh server UUID per request, ignores caller-supplied `X-Request-ID`, returns its own header, and uses it in selected `api_operation_logs` rows. SupabaseBridge currently passes null provider request IDs for Auth/RPC and does not forward W3C `traceparent`. Domain incident-status and assignment events do not store this common request correlation ID. `app_action_audit_logs` defaults to its own random UUID, not proven to be propagated from the originating interaction. Direct Android/Admin-web Supabase calls bypass the Laravel logger. Admin investigation RPC does not currently include `api_operation_logs`.
- **External discovery:** Supabase Query Logs docs (updated 2026-11-18) document `sb-request-id` on API Gateway responses and W3C `traceparent` extraction into `trace_id`/`span_id` in project logs. Supabase Correlated Logs entered beta on 2026-11-10 and can connect log items by requestId, traceId, and userId. W3C Trace Context is a Recommendation; OWASP recommends interaction identifiers in event context. Beta availability and project-specific behavior remain to be verified.
- **Change:** Added Section 49 to canonical blueprint and Section 49 reference to the Admin IPS skill. It defines five distinct identifiers, a staged correlation contract, workflow proof chain, correlation confidence, Admin investigation UX, phased implementation, and tests. It explicitly avoids assuming full traces or a production-grade emergency workflow.
- **No code/config change:** No instrumentation SDK, logger, schema, RPC, migration, provider setting, paid service, production write, or UI integration changed. This is documentation/research only.
- **Evidence boundary:** No live trace/log query, synthetic SOS lifecycle, or cross-provider trace was executed. No direct-client trace header behavior or Supabase correlated log availability was confirmed for every API surface. Current exact-head CI must be checked after docs updates; PR remains unmerged.
- **Next:** Verify the four documentation files, post a PR #370 research note, and inspect CI for the final exact head.


## 2026-11-26 — Synthetic SOS lifecycle verification specification (Section 50)

- **Branch/PR:** Continued on `docs/admin-ips-ui-master-plan`, existing PR #370. PR head before this documentation update: `a2ac05ae3cd7a27f8b7448a540584e034066c999`.
- **Source audit:** Reviewed `docs/architecture/END_TO_END_EMERGENCY_WORKFLOW_REVIEW.md`, offline SOS resilience, FCM operations/runbook, incident/chat/notification docs, SOS idempotency migration, dispatcher team assignment and per-responder status migrations, field-unit claim migration, assignment event history, FCM delivery queue, chat, location writer, and related existing Python/PHP/SQL/Android tests.
- **Important correction:** There is no universal responder-acceptance event in the dispatcher-managed team path. Dispatcher team assignment and dispatcher-enabled field-unit claiming are distinct paths and must be tested on separate fixtures. Shared incident progress is dispatcher-managed; GPS sharing is a separate explicit action.
- **Added:** `docs/QA_SYNTHETIC_SOS_LIFECYCLE_VERIFICATION.md`, with synthetic identities, primary team-assignment workflow, separate claimable workflow, source-backed expected evidence, negative side-effect assertions, failure-injection matrix, existing test coverage/limitations, layered execution strategy, acceptance gate, and official references.
- **Blueprint and skill:** Added Section 50 to canonical master plan and corresponding skill summary.
- **Existing suite limitation:** `tools/test_workflow.py` defaults to a local deterministic prototype model; optional HTTP mode does not represent Android direct-Supabase E2E. Existing Python source-contract scripts and Laravel fake FCM tests are component evidence, not a full distributed execution.
- **Deployment blocker:** FCM dispatcher automatic execution is not configured in current Render Free web-service startup; reviewed Supabase project lacks the required cron/net trigger. Push stage remains Blocked/Not configured; no activation or production changes authorized.
- **No runtime changes:** No code, migration, RPC, schema, credentials, FCM send, worker, cron, Render plan, production data or service setting changed. No test workflow was executed; this is a test specification only.
- **Next:** Re-fetch and verify all four documentation files, post the PR #370 note, inspect checks on the exact final head. Do not merge until required checks and reviews are complete.


## 2026-11-26 — CI coverage audit against synthetic SOS lifecycle (Section 52)

- **Branch/PR:** Continued on `docs/admin-ips-ui-master-plan`, existing PR #370. The PR was open and mergeable at audit start; base `main` was `b877cb3819484755145834f528252d13c04fb01b`. The audited pre-repair head was `4db98b3a457ac5488033947913cc5ab377f48f05`.
- **Repository instructions re-read:** `AGENTS.md`, `docs/AGENT_WORKFLOW.md`, current workflow inventory, the synthetic SOS test specification, and existing CI/test files.
- **CI coverage finding:** CI is not build-only. It runs extensive deterministic Python source/migration contracts; an isolated PostgreSQL migration replay/SQL authorization suite; Android JVM unit tests, instrumentation APK compilation, lint and APK builds; Laravel/PostgreSQL feature tests; a bounded local Laravel GET stress smoke; browser prototype capture; CodeQL/security and read-only profile contracts.
- **Important distinction:** The PostgreSQL service runs migration replay and SQL contracts, but the workflows do not invoke the full Supabase local stack with `supabase start` / `supabase test db`; no pgTAP suite was identified. Android PR CI runs `testDebugUnitTest` and `assembleDebugAndroidTest`, but not `connectedDebugAndroidTest`; a separate manual emulator workflow exists. Laravel feature tests are configured but are downstream of Source checks and were skipped on the audited failing head. Render live/authenticated bridge checks are manual or path-filtered. FCM is tested through fakes/SQL queue contracts, not a real provider-to-device test.
- **Exact-head evidence at SHA `4db98b3a457ac5488033947913cc5ab377f48f05`:** RPC grant/migration replay passed (run 45841649093); read-only profile passed (45841649063); QA local-stack stress and prototype capture passed (45841649111); Android debug/release build job passed, including JVM tests, instrumentation compilation and lint (run 45841649046); frontend review and automated code review passed (45841649185 / 45841648743). Security run 45841649065 had web/Actions CodeQL and security guardrails passed, Android CodeQL still running at initial inspection, and dependency review skipped because `DEPENDENCY_GRAPH_ENABLED` was not enabled.
- **CI failure diagnosis:** TACResQ CI run 45841649046 failed in `tools/test_admin_overview_analytics_separation_contract.py` because one expected Overview sentence was stale. Current UI copy says “Today's activity is the exact count returned by the protected investigation feed since Manila midnight”; the contract expected the older “an exact count from…” phrase. Subsequent source checks and downstream migration-replay/Laravel integration jobs were skipped.
- **Repair:** Updated only the stale expected string in `tools/test_admin_overview_analytics_separation_contract.py`, commit `23d6815a0d2c55b30469e526ac1fbe23a8801fa5`. No application behavior changed. The corrected test and all downstream jobs require a fresh exact-head run; no pass is claimed yet.
- **Documentation:** Added `docs/QA_CI_COVERAGE_MATRIX.md`; added Section 52 to `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md`; updated the Admin IPS skill reference map. The matrix classifies lifecycle coverage and lists exact workflow/run IDs, known skipped/conditional layers, and safe improvement priorities.
- **External standards checked:** Supabase current testing guidance for pgTAP and CI, and Android guidance distinguishing JVM tests from instrumented device/emulator tests. These standards support future test design; they do not imply that TACResQ already implements those paths.
- **No operational side effects:** No live Supabase schema/data, Render configuration, worker schedule, FCM provider, credentials, paid service, production account, or real incident changed or exercised. No complete synthetic SOS was run.
- **Next:** Re-fetch the three updated documents and matrix; inspect the new exact PR head and all workflow results after the source-contract correction. Fix any subsequent genuine/stale contract failure, then verify that downstream Laravel integration and any CI database job actually execute. Do not merge until all required exact-head checks pass.


## 2026-11-26 — Follow-up CI contract correction: Admin recovery navigation

- **Latest audited head before repair:** `cca2ab1a32bd2184d3cbd0e10ce04d055b792665`; PR #370 remained open.
- **Run:** TACResQ CI `45842444081`.
- **Finding:** The corrected Admin Overview assertion passed. Source checks advanced to `tools/test_admin_recovery_workspace_contract.py` and failed because one assertion expected `Data &amp; continuity</strong>`, but the actual navigation markup is `<span>Data &amp; continuity</span>`. The route, section and navigation item are present; only the expected wrapper was stale.
- **Repair:** Updated that single test-only assertion to match the current semantic span markup. Commit: `b2c28dc80dc85ccaeacbaa3f8279e88d09a2028c`. No application UI or behavior changed.
- **Documentation:** Added this second failure/repair to `docs/QA_CI_COVERAGE_MATRIX.md` and Section 52 of the master plan.
- **Run state at diagnosis:** Source checks failed at the recovery contract; later steps and downstream Laravel/migration jobs were skipped. Android and RPC workflow results were still in progress at the last check. The latest source repair and documentation commits need another full exact-head CI run.
- **Next:** Inspect checks for the latest branch SHA; verify the two corrected contracts pass, then address any further stale assertions one at a time. Confirm Laravel integration and migration replay actually execute. Do not merge until all required exact-head checks are green.


## 2026-11-26 — Disposable local Supabase integration test design (Section 53)

- **Repository / PR:** Continued on `docs/admin-ips-ui-master-plan`, existing PR #370. Pre-documentation audit head was `0b36cf19fcee21368e522897541b3e9295150137`; latest docs commit is recorded by subsequent branch history.
- **Exact-head CI at pre-documentation head:** Source checks passed; Android debug/release build job passed including JVM unit tests, instrumentation APK compilation and lint; QA local stack stress and prototype capture passed; independent RPC grant contract passed; repository security guardrails and web/Actions CodeQL passed. Laravel/PostgreSQL integration and main CI migration replay had started but had not completed.
- **Important cancellation qualification:** The local Supabase design documentation then created new commits and changed the branch head. The previous run's Laravel feature-test step was cancelled as the old run was superseded; dashboard checks were skipped and the main migration replay had not completed. Do not carry those in-progress results forward as passes. Recheck fresh runs on the latest exact head.
- **CI graph finding:** Both Laravel/PostgreSQL integration and the main clean-PostgreSQL migration replay depend on `source-checks`. GitHub Actions skips dependent jobs if a prerequisite fails/skips unless explicitly overridden. This fail-fast gate is appropriate; do not add `always()` to force them to run after failed source contracts.
- **Local Supabase feasibility:** No `supabase/config.toml` or `supabase/config.jsonc` exists in the repo. Existing migration replay builds minimal stand-in Auth/Storage schemas; it is not the full Supabase stack. Android `AppConfig.kt` hard-codes the hosted Supabase URL/key, so a dedicated local integration build needs a release-safe endpoint override.
- **Documentation:** Added `docs/QA_LOCAL_SUPABASE_INTEGRATION_PLAN.md`; added Section 53 to `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md`; extended `docs/QA_CI_COVERAGE_MATRIX.md`; updated the Admin IPS skill reference.
- **Recommended implementation order:** First pin the Supabase CLI and add one canonical local config; verify `supabase db reset --local` on clean actual Supabase services; preserve existing PostgreSQL replay; add focused pgTAP tests; then synthetic local Auth/JWT/RPC/Storage/Realtime harness; only then a separate debug/test-only Android endpoint override and optional emulator lane.
- **Safety:** No CLI config/dependency, migration, pgTAP suite, workflow, Android endpoint override, credential, hosted Supabase project, Render production service, FCM provider, real user or production incident changed or exercised. This turn was research/documentation only.
- **Next:** Inspect new exact-head runs after documentation commits. Verify CI Source, Android, Security, QA and RPC jobs; then ensure Laravel integration and migration replay both finish successfully. Do not merge until required checks pass on the latest SHA. After that, begin Stage A as a separately scoped implementation only if all migration/config assumptions are confirmed.


## 2026-11-26 — RPC authorization regression follow-up (Sections 54–55)

- **Concurrent branch update observed:** PR branch advanced to `2f6b940fe2b60a02e333c8683eaa4958918e59c3` with commit `docs(security): reconcile live public RPC authorization` (Section 54). Preserved this commit and built the next test-design work on top of it.
- **Section 54 findings reviewed:** 24 public SECURITY DEFINER API entry points, 14 public SECURITY INVOKER API entry points, 13 authenticated-callable private SECURITY DEFINER helpers; all eight Admin wrappers call the shared active Admin + AAL2/TOTP helper; one narrow active-account inconsistency remains in live `api_mark_notification_read(bigint)`; `api_unregister_fcm_token(text)` intentionally allows suspended users to remove only their own exact token; `api_admin_list_audit_logs(integer)` remains a compatibility surface requiring caller trace; trigger-only location function must not be directly callable while its trigger remains operational.
- **Source/migration cross-check:** `20261105235009_persistent_in_app_notifications.sql` contains the caller profile lookup and caller-owned recipient predicate for mark-read without an active-status check. `20261125020846_account_lifecycle_fcm_token_guards.sql` explicitly implements the suspended self-unregister exception and active-only token SELECT/INSERT/UPDATE policies.
- **New documentation:** Added `docs/QA_RPC_AUTHORIZATION_RUNTIME_MATRIX.md`; added Section 55 to the master plan; extended `docs/QA_LOCAL_SUPABASE_INTEGRATION_PLAN.md` with same-valid-JWT suspension, notification ownership, FCM cleanup, trigger-only grant and Admin MFA cases; updated the Admin IPS skill reference.
- **Important test semantics:** Suspend a synthetic local profile while retaining the same valid JWT, then replay that token against PostgREST. Sign-out or a fresh JWT does not prove suspended-session enforcement. Test FCM unregister as a deliberate narrow exception, not a failure of the active-profile guard.
- **Cross-reference correction:** Section 54.7's trigger-only location reference now points to the Section 30 finding rather than Section 53, because Section 53 is the new local Supabase plan.
- **Safety:** No mark-read migration, grant change, policy, hosted RPC, live Auth user, token, notification, production database, Render service or FCM provider was changed or exercised. This is test design only.
- **Next:** Recheck the latest PR head after the Section 54/55 docs commits. Confirm current CI/CodeQL/QA/RPC runs, then add the proposed mark-read migration and runtime tests only as a separate, explicitly reviewed implementation after the local Supabase Stage A is proven. Do not deploy live changes without explicit approval.

## 2026-11-27 — Legacy requester-create RPC grant review (PR #370)

- **Live catalog finding (read-only):** `authenticated` and `service_role` had EXECUTE on `api_create_incident`, `api_create_incident_v2`, and `api_create_incident_v3`; authenticated had no direct INSERT on `public.incidents`. These SECURITY INVOKER grants therefore did not form a working authenticated create path.
- **Current caller trace:** Android `SupabaseTacApi.kt` and Laravel `backend/src/config/tacru.php` call `api_create_incident_v4` only. The v4 SECURITY DEFINER implementation calls v3 internally; v3 must remain present and owner-callable.
- **Change:** Added `supabase/migrations/20261127010000_revoke_legacy_incident_create_rpc_execute.sql`, revoking PUBLIC/anon/authenticated/service_role EXECUTE on v1/v2/v3 without dropping or rewriting them. v4 is unchanged. Added `tools/test_legacy_incident_create_rpc_privileges.sql` to verify retained signatures, denied API-role execution, owner EXECUTE on v3, and the v4 -> v3 definer call.
- **Contracts/docs:** Removed v1/v2/v3 from the active client RPC inventory; added source checks for Android/Laravel v4-only use; added the migration to the pending/unapplied-forward inventory and PostgreSQL replay; updated backend API docs, legacy compatibility note, callable crosswalk target counts, and Section 72 in the master plan.
- **Compatibility boundary:** The source review does not reveal every historical APK distributed or the exact minimum supported APK version. The old invoker functions already lacked authenticated table INSERT; this change removes misleading callable grants and preserves all signatures. No hosted ACL/migration, production data, Render config, or deployment changed.
- **Commits:** migration `e2649a860f8552076390a5db4aa4d06d6734f771`; runtime test `2afd49be82af1b4b44bbe249db7094128bdbe130`; source/migration/docs follow-ups are on the same PR branch.
- **Next:** Validate the exact new head with source contracts, PostgreSQL 16 replay, PostgreSQL 17 RPC grant replay, Android builds, Security, QA and Laravel integration. Do not merge or apply hosted migrations without approval.

## 2026-11-27 — Service-role default ACL inventory (research only)

- Read-only live catalog query found broad schema-scoped default ACLs for both `postgres/public` and `supabase_admin/public`: anon, authenticated and service_role inherit table DML/MAINTAIN, sequence USAGE/SELECT/UPDATE, and function EXECUTE on future objects. No schema-unspecified/global defaults were returned for the inspected object classes.
- Effective service_role DML was present on 20 public tables in the pre-migration snapshot. This is a server-only privilege layer separate from RLS; service_role bypasses RLS.
- Source/catalog traces identified the Laravel operation logger (`api_operation_logs`), legacy service-role `api_record_location` writer (`location_logs`), legacy incident v1/v2/v3 writers (now revoked in Section 72), and current SECURITY DEFINER v4/private location paths.
- Added Section 73 to the Admin IPS master plan. No blanket service_role revoke or hosted ACL/default-privilege change was made. Next safe step is a table-by-table inventory of Laravel, Edge Functions, FCM, Storage, backup, and external consumers before any further DML reduction.

## 2026-11-27 — Service-role table writer matrix

- Traced current Laravel and Edge Function paths. `SupabaseBridge` forwards the caller JWT; `ApiOperationAuditLogger` directly inserts metadata into `api_operation_logs`; `FcmNotificationDispatcher` uses service-role FCM claim/unregister SECURITY DEFINER RPCs and directly PATCHes `fcm_delivery_attempts`; `tacresq-notify` uses service-role to read profiles/incidents/fcm_tokens and delete invalid FCM tokens.
- Live catalog confirms `api_claim_fcm_delivery_batch` and `api_unregister_fcm_token_for_delivery` are SECURITY DEFINER, service_role-only RPCs. Legacy `api_record_location` is service_role-callable SECURITY INVOKER and inserts into `location_logs`.
- Added Section 73.6 with candidate least-privilege table/column grants. No service_role DML grants were changed. Column-level PostgREST PATCH/DELETE behavior requires a real local PostgREST integration test before implementation.


## 2026-11-27 — Admin session inventory and API-operation correlation validated (PR #370)

- **Exact implementation head:** `13f0d7636d9dad59b35c9d2864e5b6a16f2fae4b`; PR #370 remains open and unmerged.
- **Session inventory:** Added the MFA-protected, read-only, keyset-paginated Auth session RPC and account-detail UI. Session rows explicitly mean record present / validity not evaluated; no revocation or sensitive token/IP/user-agent projection.
- **Correlation:** Laravel bridge now captures trusted Supabase `sb-request-id`, falling back to `x-request-id` when the primary header is absent or blank. The protected Admin investigation feed includes minimized `api_operation_logs` metadata under the API operations category and supports shared Laravel correlation-ID search.
- **CI failure analysis and repair:** The first exact-head run exposed (1) a synthetic Auth test fixture missing required requester phone metadata, causing both PostgreSQL replay and RPC grant-contract failure, and (2) a Laravel fallback-header test where the primary header was blank. Added only a synthetic phone number to the disposable fixture and corrected fallback handling to use `x-request-id` when `sb-request-id` is blank. No production data was involved.
- **Exact-head validation:** All six workflow runs passed: TACResQ CI (source checks, Android debug/release builds, PostgreSQL 16 clean replay, Laravel/dashboard integration); PostgreSQL 17 RPC grant contract; Security (repository guardrails and CodeQL Android/Web/Actions); QA (local-stack stress and prototype capture); Frontend Review; and read-only profile verification.
- **Limitations:** API-operation feed covers Laravel-mediated bridge/worker traffic only. Direct Android/browser Supabase calls bypass this bridge. External Supabase Auth audit persistence remains owner-configurable and unverified. Device security events remain untrusted/empty until challenge-verification writers exist. Prototype capture is not manual Admin UI acceptance.
- **Documentation:** Updated `docs/security/admin-session-inventory-and-event-correlation-implementation-spec.md` with the implemented state and coverage boundaries.
- **Safety:** Both SQL migrations remain unapplied to hosted Supabase. No Auth setting, live schema/data, RLS/grant, secret, Render configuration, or production deployment changed. No session revocation, account suspension, or merge occurred.
- **Next:** Map direct Android/browser privileged event paths and identify trusted event-writer boundaries. Keep provider request IDs, Auth session IDs, Laravel correlation IDs, device IDs, and row event IDs distinct. Perform manual Admin UI acceptance before considering the UI slice complete.


## 2026-11-27 — Admin operations category validation and direct-client trace research

- **Exact implementation head validated:** `7ef7201e40880a099c42dbed8aa15200b14a02f1`; PR #370 remains open and unmerged.
- **Additional defect found during direct client review:** the Admin investigation client type and filter UI included the new `operations` category, but its response validator's category allowlist did not. The RPC could return API-operation events that the client then rejected as invalid.
- **Fix:** Added `operations` to the response validator's accepted category set and added a source-contract assertion that locks the complete category set. Source checks passed on the exact head.
- **Exact-head CI:** all six workflow groups passed again: TACResQ CI (source, Android debug/release, PostgreSQL 16 replay, Laravel/dashboard integration); PostgreSQL 17 RPC grant contract; Security (guardrails and CodeQL Android/Web/Actions); QA (stress and prototype capture); Frontend Review; and read-only profile verification.
- **Direct client map:** current Android release uses direct Retrofit/OkHttp Supabase requests; the Render bridge is opt-in for debug only and has a 13-RPC allowlist. The Admin browser uses direct Supabase Auth/MFA/RPC calls. Neither path is comprehensively captured by Laravel's `api_operation_logs` writer.
- **Research finding:** Supabase's current docs confirm W3C `traceparent` can flow through the API Gateway into `trace_id` log fields, while PostgREST exposes incoming request headers through `current_setting('request.headers', true)::jsonb`. The gateway's `sb-request-id` maps to its log `request_id`; it is not a Postgres request header. The web dependency `@supabase/supabase-js ^2.119.2` is compatible with the documented SDK feature, but tracing is not configured; Android's custom OkHttp path has no trace propagation.
- **Design boundary:** Treat `trace_id` as a tracing hint only, separate from server-generated Laravel `correlation_id`, provider `sb-request-id`, event-row ID, and verified Auth session ID. Never use a client trace ID for actor identity or authorization.
- **Documentation:** Added `docs/security/direct-supabase-request-correlation-plan.md` and updated the session/correlation implementation spec with the direct-client coverage gap and test gates.
- **Safety:** No hosted migration, trace propagation, credentials, Supabase setting, Render configuration, or production data was changed. No session revocation, account suspension, or merge occurred.
- **Next:** Implement and test the private Postgres traceparent parser plus event-source trace_id columns only after disposable PostgREST proves header delivery; then add client propagation and Admin feed search. Manual Admin UI acceptance remains outstanding.


## 2026-11-27 — Direct-client request correlation research (PR #370)

- **Exact-head implementation validation:** `7ef7201e40880a099c42dbed8aa15200b14a02f1`; all six workflow groups passed after adding `operations` to the Admin investigation response validator and locking the full category set in the source contract.
- **Coverage map:** Android release uses direct Retrofit/OkHttp Supabase requests; Render bridge is debug opt-in only and limited to 13 RPCs. Admin web directly calls Supabase Auth/MFA and Admin RPCs. Laravel's `api_operation_logs` does not capture these direct calls.
- **New provider research:** Supabase docs now document W3C `traceparent` propagation into API Gateway/Edge Function `trace_id` logs, and PostgREST exposes request headers through `current_setting('request.headers', true)::jsonb`. The gateway's `sb-request-id` maps to provider `request_id`, not a Postgres request header.
- **SDK readiness:** web `@supabase/supabase-js ^2.119.2` is compatible with current trace propagation but does not configure it; the repository has no tracing runtime or direct `@opentelemetry/api` dependency. Android custom OkHttp transport has no trace header injection.
- **Architecture:** Keep W3C `trace_id` separate from server Laravel `correlation_id`, provider `sb-request-id`, Auth `session_id`, and event row ID. Trace context is client-influenced and must never establish identity, authorization, device trust, or compromise evidence.
- **Documentation:** Added `docs/security/direct-supabase-request-correlation-plan.md`; updated the implementation spec with direct-client coverage and exact PostgREST integration gates.
- **Safety:** No trace propagation, schema migration, hosted settings, secrets, Render configuration, or production data changed.
- **Next:** Prove actual PostgREST traceparent header delivery in a disposable integration environment; only then add the private parser, nullable trace columns, trusted event-writer propagation, and Admin trace search. Manual Admin UI acceptance remains outstanding.


## 2026-11-27 — Follow-up live log correlation and Render investigation

- **Workspace/service identity:** Confirmed Render workspace `My Workspace` and service `TACResQ-School-Project` (`srv-db8s5kfavr4c73c5dft0`), connected to `RamProjector/TACResQ-School-Project`, branch `main`, Singapore region. The PR branch is not the Render service's deployed branch.
- **Render read-only window:** Queried 2026-11-26 03:00 UTC through 2026-11-27 03:00 UTC. No Render app logs at error/fatal level and no HTTP 5xx request logs were returned. The unfiltered app-log page contained routine PHP worker socket/preconnection messages at info level and was paginated; this is not evidence that all application behavior is error-free. No deploy, service, environment, or configuration action was taken.
- **Supabase unified log sources:** In the same 24-hour window, the stream exposed 144 `edge_logs`, 72 `pgbouncer_logs`, 35 `postgres_logs`, 26 `auth_logs`, and 10 `auth_audit_logs` rows. Auth and Auth-audit rows were info-level. No `function_edge_logs` rows were present in this window.
- **Auth audit correlation:** The 10 unified `auth_audit_logs` rows were five pairs of `token_refreshed` and `token_revoked`, each pair sharing one Auth provider `request_id`. This confirms the provider audit events are present in the unified log stream and can be correlated there by provider request ID. It does not make them available to the Admin RPC, which reads Postgres `auth.audit_log_entries`.
- **Fresh read-only database counts:** `auth.sessions` 15; `auth.audit_log_entries` 0; `public.api_operation_logs` 0; `public.device_security_events` 0; `public.device_sessions` 0; `public.app_action_audit_logs` 0. These are point-in-time counts.
- **Postgres error scan:** No rows matched error/fatal/warning text in `postgres_logs` during the inspected window. This scan is bounded by log retention, source coverage, and query filters; it is not a universal no-error assertion.
- **Corrected interpretation:** Do not state that Auth audit logging itself is disabled. The unified provider audit stream is demonstrably populated; only the database relation queried by the current Admin feed is empty. The Supabase Dashboard Auth Audit Logs Postgres-persistence setting remains unverified because the available connector exposes no read-only setting-inspection action. Do not change it without explicit approval.
- **PR status:** PR #370 remains open and unmerged. Exact head checked: `938705a88ea0f5124c68bc931c15bc749816558b`; all six associated workflow runs completed successfully (CI, RPC grant contract, Security, QA, Frontend Review, and read-only profile verification). Render production remains on `main`; no deployment of this PR was attempted.
- **Next:** Design a trusted ingestion/read adapter for Supabase Auth audit events that preserves provider request IDs and source provenance, distinguishes unified-log availability from Postgres persistence, and avoids copying IP/user-agent into the Admin UI by default. Separately implement trusted device challenge/proof writers before surfacing device security events. Keep direct Android/browser Supabase operations explicitly marked as uncovered until a verified server-side trace/event path exists.
- **Safety:** All work in this follow-up was read-only until this task note; no hosted migration, Auth setting, database write, secret, Render configuration, deployment, or merge was changed.


## 2026-11-27 — PR #370 exact-head CI and device-verifier boundary recheck

- **Latest PR state before this documentation update:** PR #370 was open, unmerged, and mergeable. The previous head `dca18d6c9e943df1cfb2219a1c538556bdeb5ea4` had six associated workflow runs, all completed successfully: TACResQ CI, RPC grant contract, TACResQ Security, TACResQ QA, Frontend Review, and read-only profile verification.
- **Job-level verification:** Android debug/release builds, Android JVM tests, Android lint, PostgreSQL migration replay/RPC grant contracts, Laravel/dashboard integration, repository security guardrails, CodeQL Android and Web/Actions, local-stack stress smoke test, prototype screen capture, frontend review, and profile-read-only contract all completed successfully. Optional release signing and dependency-review steps were skipped by their configured conditions. Prototype capture is not manual Admin UI acceptance.
- **Device-registry source review:** The registry tables remain backend-only with direct client privileges revoked. The repository has no trusted challenge issuance/verification endpoint, no P-256 signing-key client implementation, no atomic challenge-consumption writer, no verified device-to-Supabase-session binding, and no sensitive-operation enforcement. The zero-row live device event/session tables therefore remain expected until a trusted writer exists; the Admin UI must not manufacture alerts from client-submitted identifiers.
- **Identity boundary reconfirmed:** `backend/src/routes/api.php` uses Laravel `auth:sanctum` and Laravel `User` records. Those personal-access tokens are not Supabase Auth sessions and must never be stored as `device_sessions.auth_session_id`. The optional bridge validates Supabase users but does not currently expose verified JWT `session_id` claims or provide the PostgreSQL transaction needed for atomic challenge consumption. Normal Android and Admin web clients also call Supabase directly, bypassing Laravel route middleware.
- **Recovered Edge Function documentation correction:** The repository now contains the recovered `supabase/functions/tacresq-notify/index.ts` source mirror. Older Sections 14–15 in the device-security plan incorrectly said no Edge Function source tree or `Deno.serve` implementation existed. Updated those statements and the plan status. The recovered notification function is not a device verifier, no `supabase/config.toml` is present, and its service-role database calls do not preserve caller `auth.uid()`/`auth.jwt()` context.
- **Safe implementation decision:** Do not add a Laravel Sanctum device-verifier route, do not trust caller-supplied profile/session/device IDs, and do not copy the notification function's service-role pattern. The first verifier must preserve the original verified Supabase user context and atomically consume a purpose-bound one-time challenge, verify a single selected public-key algorithm, bind the actual Supabase `session_id`, and append a trusted event in one transaction. Keep device proof supplementary for Admin (TOTP AAL2 remains authoritative) and never block requester SOS creation.
- **Documentation commit:** Updated `docs/security/device-security-research-and-implementation-plan.md` to reconcile the recovered notification-function source and remove stale implementation-status claims. Commit: `59cb5b2266f0563d7330b82bd26fa4f0f6df1296`.
- **Safety:** This continuation performed repository reads and a documentation-only branch update. No hosted Supabase migration, Auth setting, database write, secret, Render configuration, production deployment, session revocation, account suspension, or merge was performed. New checks for the documentation commit must be evaluated separately; the six successful runs above apply to the prior exact head only.
- **Next:** Inspect the new documentation commit's checks. Then, before device-verifier implementation, establish a disposable authenticated Supabase/PostgREST integration path that proves the original JWT's `auth.uid()` and `session_id` claims reach the database; confirm the approved local function/config workflow and crypto verifier support. Keep the registry unused until the replay, concurrency, ownership, wrong-session, revocation, and event-rollback tests pass.


## 2026-11-27 — Live Supabase verifier prerequisites rechecked (read-only)

- **Project health/runtime:** Connected TACResQ project `kttguamhznoflzagfutr` is `ACTIVE_HEALTHY`, region `ap-southeast-1`, PostgreSQL 17.11.
- **Function inventory:** The live project exposes exactly one active Edge Function, `tacresq-notify`, version 2, with `verify_jwt = true`. Its source digest matches the recovered repository mirror. No device challenge verifier exists in the live function inventory.
- **Crypto extension inventory:** `pgcrypto` 1.3 is installed in schema `extensions`; `pgsodium` appears in the available extension catalog but has no installed version. This confirms database hashing/random-byte support through pgcrypto, not a verified P-256/ES256 signature-verification implementation. Do not build custom ECDSA verification in SQL.
- **Live migration history:** The connected project has the device registry foundation and bound-metadata migrations recorded, as well as the Admin TOTP and investigation foundations. Its latest recorded migration is `20261125030354`; the PR #370 session-inventory and API-operation-correlation migrations dated 2026-11-27 are not in the live migration history and remain unapplied. The documentation-only commits in this continuation did not apply them.
- **Implementation consequence:** The deployed notification function is not a safe device-verifier template because its service-role database client runs outside the caller's `auth.uid()`/`auth.jwt()` context. A new verifier still requires a verified original-user JWT-to-PostgREST integration proof and atomic database transaction design. Keep the device registry unused by clients until that is demonstrated.
- **Safety:** These project/function/extension/migration inspections were read-only. No SQL, extension, Edge Function, Auth configuration, secret, or production service was changed.



## 2026-11-27 — Supabase JWT propagation path researched against current docs

- **Official caller-context pattern verified:** Supabase's current Edge Function documentation explicitly supports creating a publishable-key Supabase client with the incoming request's Authorization header forwarded. PostgREST then receives the original user JWT and evaluates SQL under that user's auth context/RLS. The newer `@supabase/server` `withSupabase({ auth: 'user' })` pattern also provides a caller-scoped `ctx.supabase` and verified `ctx.jwtClaims`; no dependency/runtime migration is assumed for TACResQ.
- **Session claim verified in docs:** Supabase's JWT Claims Reference lists `sub` and `session_id` as required signed claims. The database must still derive the authoritative values using `auth.uid()` and `auth.jwt()->>'session_id'`, and check session validity before binding.
- **Test convention verified:** Supabase recommends Deno's built-in test runner for Edge Functions and the local CLI stack for local function serving. The current repository's PostgreSQL-only workflow does not start Auth, PostgREST, or Edge Runtime, so it cannot establish JWT propagation.
- **Documentation updates:** Appended Section 18 to `docs/security/device-security-research-and-implementation-plan.md` describing an isolated local JWT-context proof, positive/negative cases, test-only SQL probe requirements, and subsequent device challenge acceptance criteria. Added official documentation links and clarified that the proof has not yet been executed. Commits: `1ed96bb62894257b48a3a6abffcd1111fb90fcac` and `9f55a142a0333707347f33d41dc4f23b9343f0e1`.
- **No implementation/deployment:** No device-verifier function, migration, local Supabase config, or CI workflow was added in this continuation. This is intentional: the repository has no established local Supabase CLI/config workflow, and the first test must prove the local Auth → Edge Runtime → caller-scoped PostgREST chain before any trust-writing code is introduced.
- **Safety:** No hosted Supabase SQL, function deployment, Auth setting, secret, Render configuration, production data, or merge was changed.
- **Next:** Build a separately isolated advisory CI lane for the local Supabase stack, synthetic Auth users, temporary claim-probe SQL, and temporary Edge Function. Fail closed on non-local URLs; prove `auth.uid()` and `session_id` under two users plus invalid/forged-token cases; always tear down the local stack. Only after that passes should the trusted device challenge verifier be implemented.


## 2026-11-27 — Local PostgREST traceparent delivery proven

- **Disposable integration proof:** Extended `tools/test_supabase_jwt_context.py` so its temporary SECURITY INVOKER RPC reads the actual `traceparent` request header from PostgREST's transaction-scoped `request.headers` setting. A valid version-00 traceparent sent through the local Supabase API gateway was returned exactly by PostgreSQL.
- **Isolation proof:** Extended the existing 24-request concurrent two-user test so each request carries a distinct traceparent. All 24 requests retained the correct caller `auth.uid()`, JWT `session_id`, and matching traceparent value; no cross-request header leakage was observed.
- **Exact-head evidence:** On commit `e37393440637ed65b25b197cb2cbb8b763568842`, the local Supabase integration job (run `45960382942`, job `140376727302`) emitted PASS for JWT context, traceparent delivery, 24-request isolation, forged identity rejection, cross-user session rejection, anonymous/anon/malformed/expired JWT denial, sign-out row deletion, stale access-token database denial, and revoked refresh-token rejection. The job was completing disposable container cleanup at the time of inspection.
- **Official behavior:** PostgREST documents that request headers are exposed as transaction-scoped JSON in `request.headers` and header names are lowercased. The test now proves this on the repository's pinned local Supabase stack rather than relying only on documentation.
- **Trust boundary:** This proves header delivery only. `traceparent` remains client-influenced context; it must never determine actor identity, session ownership, authorization, device trust, compromise status, or automatic account enforcement. Hosted-project behavior and current Android/web client emission remain unproven.
- **Documentation:** Updated `docs/security/direct-supabase-request-correlation-plan.md` and `docs/security/admin-session-inventory-and-event-correlation-implementation-spec.md` with the evidence and limits.
- **Other exact-head results at the time:** Source checks, advisory prototype checks, QA screenshot capture/stress, RPC grant contract, Frontend Review, read-only profile verification, repository security guardrails, and CodeQL web/Actions passed. Android debug/release builds, Android CodeQL, clean PostgreSQL 16/17 migration replay, and Laravel/dashboard integration were still running.
- **Safety:** Only the disposable local CI stack was started and then stopped with its volumes deleted. No hosted Supabase migration, Auth setting, production data, Render configuration, deployment, session revocation, or merge occurred. PR #370 remains open and unmerged.
- **Next:** Inspect all checks on the new exact head after these documentation commits. Then continue with the private version-00 traceparent parser and nullable event trace IDs only if the full clean replay and current branch checks remain green; keep telemetry fail-open and preserve all existing event/session/correlation identifiers.


## 2026-11-27 — Session-to-event correlation coverage gap identified

- **Finding:** The Admin session inventory's `Find activity` action searches the unified investigation RPC by `auth_session_id`, but the current union projects that key only for `app_action_audit_logs`, `device_security_events`, and `api_operation_logs`. The actual populated paths today are selected app-action triggers and Laravel bridge requests after successful Auth `/user` validation.
- **Missing source joins:** `incident_status_logs`, `incident_claimability_logs`, `incident_request_edit_logs`, `incident_assignment_events`, `admin_audit_logs`, and `account_lifecycle_audit_logs` do not currently store the verified Supabase Auth `session_id`. The account-lifecycle ledger also uses a separate protected reader and is not in the unified investigation feed. Consequently, searching one session does not yet return all incident, assignment, requester-edit, role-change, or suspension/reactivation events performed by that session.
- **Identity boundary:** The Laravel `local_account_lifecycle_events` ledger belongs to Laravel Sanctum and must not be joined to Supabase Auth session IDs. Supabase Auth audit payloads must not be assumed to contain a session ID without source-specific evidence. Device security has an `auth_session_id` column but no trusted writer.
- **Documentation:** Updated `docs/security/direct-supabase-request-correlation-plan.md` with the exact writer inventory and source-by-source session-join status. This is a genuine coverage gap, not a defect in the search input or navigation callback.
- **Next implementation slice:** After the latest exact-head CI is green, add nullable `auth_session_id` to the trusted PostgREST event tables, populate only from `auth.jwt()->>'session_id'` inside their existing RPC/trigger transaction, include the key in minimized investigation details, and add account lifecycle audit rows to a session-searchable protected feed. Test direct SQL spoofing, missing claims, system/service actions, same-session multi-source search, and revoked-session historical retention. Keep all audit rows historical after `auth.sessions` deletion; do not FK the session identifier to the live session table.
- **Safety:** No hosted migration, Auth setting, data write, deployment, or merge was performed.


## 2026-11-27 — Session event correlation implemented and validated

- **Migration `20261127060000_admin_event_session_context.sql`:** Adds nullable `auth_session_id` to incident status, claimability, requester-edit, assignment, Admin role-audit, and account-lifecycle audit events, and attaches a private BEFORE INSERT capture trigger. The trigger uses the signed PostgREST JWT session claim. Historical event values are not FK-linked to live `auth.sessions` rows, so they survive sign-out/deletion. Existing app-action, device-security, and API-operation sources retain their session fields/capture behavior.
- **Migration `20261127070000_admin_session_activity_feed.sql`:** Extends the TOTP/AAL2-protected investigation feed to include session IDs in minimized details for the newly covered sources and adds `account_lifecycle_audit_logs` as a searchable source. The dedicated lifecycle reader remains available.
- **Admin web:** Adds the account-lifecycle source to `AdminInvestigationSource` and the Audit Logs source filter.
- **Runtime test:** Expanded `tools/test_admin_api_operation_investigation.sql` with two independent synthetic Auth sessions. The Admin session search must find role, lifecycle, claimability, and assignment events; the requester session search must find incident-status and requester-edit events. The RPC grant contract passed with these assertions.
- **Static contracts:** Updated `tools/test_admin_investigation_events_contract.py`, `tools/test_admin_session_inventory_contract.py`, and `tools/test_migration_history_alignment.py` for the new migrations, feed projection, source label, and unapplied-forward migration inventory.
- **CI Mailpit fix:** The local Supabase JWT test does not send email. CI now starts Supabase with `--exclude mailpit` to avoid the fixed host-port 54324 collision on the runner. The local migration replay and JWT/traceparent integration then passed.
- **Exact code-head verification:** Commit `94abb9f5251eabfd2f7f722557c6007b6c14671d` passed source checks, Android builds/lint/JVM/instrumentation compilation, PostgreSQL 17 RPC contract, clean PostgreSQL migration replay, local Supabase migration/JWT/traceparent test, Laravel/dashboard integration, QA, Frontend Review, read-only profile verification, security guardrails, CodeQL, and automated review.
- **Limitations retained:** The session value is a signed JWT claim used as a historical attribution key, not proof that the Auth session row is currently present. `device_security_events` still has no trusted event writer; Supabase Auth audit payloads are not assumed to expose session IDs; direct Android/browser calls bypassing Laravel are not present in `api_operation_logs`. W3C trace parsing and trace-ID persistence are still separate follow-up work.
- **Safety:** No hosted Supabase migration, production data change, Auth setting change, Render change, deployment, or merge was performed. PR #370 remains open and unmerged. Documentation-only follow-ups are now being checked on the updated head.


## 2026-11-27 — Supabase Auth audit source research and read-adapter validation

- **Objective:** Continue the Admin session/security correlation plan by researching how Supabase Auth audit events can be safely represented in the protected Admin investigation feed, then implement the repository-side adapter validation without changing hosted Auth settings.
- **Research result:** Supabase captures Auth audit events in external log storage and offers an optional Postgres mirror in `auth.audit_log_entries`. The mirror is controlled in Authentication → Audit Logs → Configuration → “Write audit logs to the database”; enabling it affects future events and does not backfill prior external logs. Auth Hooks customize selected Auth-flow stages and are not a general all-event audit webhook, so no custom Auth Hook was introduced.
- **Live read-only evidence:** The connected TACResQ project is ACTIVE_HEALTHY on PostgreSQL 17.11. The Postgres mirror exists and currently contains 0 rows. A read-only query of the latest 24-hour `auth_audit_logs` stream returned 12 INFO events: 6 `token_refreshed` and 6 `token_revoked`; all 12 had structured provider actor and request-ID fields. This proves external provider events exist independently of the empty database mirror. The project’s Auth Postgres-persistence setting is not exposed by the available read-only project metadata and remains unverified.
- **Architecture decision:** Keep the native `auth.audit_log_entries` adapter read-only behind the existing Admin AAL2/TOTP investigation RPC. Do not create a duplicate application ledger, Auth-table trigger, custom hook, Management API poller, or external log-drain dependency. Do not infer session IDs or W3C trace IDs from provider request IDs or actor/time proximity. Do not expose raw payload, IP, or user-agent in the Admin feed.
- **Implementation:** Added a synthetic provider-owned Auth audit row to `tools/test_admin_api_operation_investigation.sql` and assertions that the protected RPC preserves source/category/action/actor mapping while omitting session ID, trace ID, IP, user-agent, and raw payload. Updated `tools/test_admin_investigation_events_contract.py` to require those runtime assertions. Updated `backend/web/src/pages/AuditLogsPage.tsx` to distinguish the external provider stream from the optional Postgres mirror and clarify the unverified setting. Added `docs/security/supabase-auth-audit-source-adapter.md` and updated the session-correlation implementation specification.
- **Commits on this PR branch:** `36a9451706736e9783f2b6e8b9449d3b44870f37` (SQL runtime fixture); `860efa28f9061bf9ca9ed5aa9c98f8060513af33` (Admin coverage wording); `afdac2ac9b29e222ddcd652d1537df01ecb8e842` (static contract); `4325257d45f647ca33de81ff203a7719f043edf0` (research decision); `b7a9cbd1009a50ff418205dbfa78c7d987d7c444` (implementation specification).
- **Validation status:** Source edits and commit creation succeeded. Exact-head CI and the PostgreSQL runtime contract have not yet been rechecked on the final documentation commit; do not treat the test as passed until those workflows complete. The synthetic fixture is inside the disposable test transaction and is rolled back.
- **Safety:** No hosted migration, database write, Auth persistence toggle, log drain, hook, secret, Render setting, deployment, session revocation, or merge was performed. PR #370 remains the existing open PR; no duplicate PR was created.
- **Next:** Inspect CI on the final exact PR head and fix any failures in the new Auth audit fixture/contract. If checks pass, leave PR #370 open pending manual Admin UI acceptance and project-owner confirmation of the optional Auth Postgres persistence setting. Do not deploy or merge without the existing release gates.


- **Additional hardening:** Extended the disposable SQL privilege contract to assert that neither `authenticated` nor `anon` can SELECT directly from `auth.audit_log_entries`. The static Python contract now requires these privilege assertions. This keeps provider-owned audit rows behind the protected Admin RPC.
- **Final test-source adjustment:** Corrected the static UI-copy assertion to match the page's typographic apostrophe. CI is being evaluated against the latest branch head, not the earlier in-progress head.


- **CI defect found and corrected:** The first final-head source-check run exposed a stale assertion in `tools/test_admin_totp_contract.py` that still required the previous Auth audit copy. Updated it to assert the new optional-Postgres-mirror/external-stream wording. A separate RPC-grant run then exposed a provider-schema mismatch in the new SQL fixture: the connected hosted Auth audit table uses a UUID `id`, while the pinned clean migration-replay Auth schema uses BIGINT. The protected reader already treats the source row ID as text; the disposable fixture now inspects the local column type and inserts a matching UUID or BIGINT value. Added a static contract for both branches and documented the observed schema difference. These are test/contract fixes; no hosted Auth table was changed.
- **New commits:** `233596337136b4699e2c19f025129fc81ef15a27` and `9c0507df77c3f495276b251a8a5367cbac76effb` (TOTP assertion alignment); `7d9bc977e539a2cce4c414080cbae7eb0b7f23a2` (type-adaptive disposable fixture); `62dbd4c36b8e2460b9f7b36b443dd117580c23d7` (static type-adaptive fixture contract); `8817fb7da4da9dd71c49a73ffb7b46f19604e0a9` (provider ID compatibility documentation).


- **Fixture refinement:** The repository's clean migration-replay schema defines its BIGINT Auth audit primary key as `GENERATED ALWAYS AS IDENTITY`. The BIGINT branch now omits the ID and lets PostgreSQL generate it; the hosted UUID branch still supplies a UUID. The fixture remains isolated and adapts to both observed shapes without changing the provider table.


- **Second static-copy assertion correction:** The Admin TOTP contract was still failing because its new assertion used a curly apostrophe while the footnote uses a straight apostrophe. Corrected the assertion to match the exact rendered copy. The separate investigation-source contract already passed on the previous run; the final exact-head source checks must still complete successfully.


## 2026-11-27 — Supabase Auth audit adapter validation completed

- **Implementation head validated:** `ea7b0b7a264d51da136c6814a3fd55f1cbff476d` (PR #370, still open and unmerged).
- **Auth audit runtime proof:** The PostgreSQL 17.12 RPC grant contract passed. It ran the disposable Auth audit fixture through `api_admin_list_investigation_events`, checked provider source/category/action and actor mapping, verified no fabricated Auth session or W3C trace reference, excluded IP/user-agent/raw payload, and asserted neither `anon` nor `authenticated` can directly SELECT `auth.audit_log_entries`. The SQL transaction rolled back.
- **Static contracts:** `tools/test_admin_investigation_events_contract.py` passed, including the new Auth source/runtime assertions. `tools/test_admin_totp_contract.py` passed with the corrected source-coverage wording.
- **Exact-head workflows all passed:** TACResQ CI (source checks, Android debug/release build job, full local Supabase migration replay, Laravel/dashboard integration, clean PostgreSQL migration replay, advisory prototype checks); RPC grant contract; TACResQ Security (repository guardrails and CodeQL Web/Actions and Android); TACResQ quality assurance (browser capture and local stack stress); TACResQ Frontend Review; and read-only profile verification.
- **Android artifacts:** CI uploaded `tacresq-android-apks` and `tacresq-android-lint-report` to [run 45997992988](https://github.com/RamProjector/TACResQ-School-Project/actions/runs/45997992988). Demo debug, Supabase debug, and release APK collection succeeded. Release signing was not configured, so the signed-release verification step was skipped; do not describe the release APK as signed.
- **Remaining external prerequisite:** The hosted project's optional Auth Audit Logs Postgres-persistence setting is still unverified. External `auth_audit_logs` events were observed, but the hosted `auth.audit_log_entries` mirror had zero rows. No Auth setting was enabled or changed. Owner confirmation/approval is required before enabling it; enabling is expected to apply only to future events, not historical backfill.
- **PR status:** #370 remains open, mergeable, and unmerged. No human review or review threads were present at the last check. No production migration, hosted data write, deployment, Render change, session revocation, or merge was performed.
- **Next:** Treat the repository-side Auth audit source adapter slice as complete. Keep the mirror's live status explicitly unverified until an operator checks the dashboard setting and, if approved, validates a controlled future event. Continue the separate trusted device-security event-writer work only as its own reviewed task; do not infer device security from empty event rows.

---

## TACResQ trace-correlation validation follow-up — 2026-11-28

- **Objective:** strengthen direct Android Supabase request trace propagation without changing authentication, authorization, SOS, dispatch, or emergency behavior.
- **Source review:** PR #370 already contains the shared Android OkHttp TraceparentInterceptor, browser Supabase fetch wrapper, Laravel trace validation/forwarding, PostgreSQL trace parser/stamping triggers, and protected Admin trace search. The direct Supabase correlation plan's source inventory had stale rows that still described those implemented trace writers as absent.
- **Implementation commit:** 0900b6f12d2bcfca2cff8b5335eec1ef3504ceeb adds a MockWebServer HTTP integration test for the Android interceptor. It checks valid non-zero version-00 traceparent values, overwriting caller-provided trace context, and unique values across separate HTTP requests.
- **Research/documentation commit:** f81349c6a791bf99f35b16a2f346b3d2daedbf76 updates the direct Supabase request-correlation inventory to match the existing trace-stamping implementation and records the new Android HTTP integration test.
- **PR:** #370, branch docs/admin-ips-ui-master-plan, base main. PR remains open and mergeable; no review approval exists.
- **Validation:** GitHub Actions were triggered on the latest head f81349c6a791bf99f35b16a2f346b3d2daedbf76. At the time of this entry, TACResQ CI was pending; TACResQ Security, QA, and RPC grant contract were in progress; Frontend Review and read-only profile verification had passed. Do not claim the new test passed until the exact-head CI result completes.
- **Remaining external gates:** execute Android Keystore instrumentation tests on a supported physical device/emulator; validate hosted Supabase transaction-pooler session_user identity/TLS; implement and independently review Android-to-verifier integration, sensitive-operation enforcement, and device revocation/recovery; perform manual Admin UI acceptance; obtain independent security/maintainer review; deploy only after approval. No production database, Auth, Edge Function, Render, or user data was changed.
- **Next action:** inspect exact-head CI logs after all six workflow groups finish; repair any failure without weakening contracts. Keep the device registry dormant and preserve requester SOS/emergency availability.


## 2026-11-28 — PR #370 latest-head validation and next gates

- Inspected exact head `6ae1b2aea0481276a13951ae7ae9f29a455aac8d` on `docs/admin-ips-ui-master-plan`.
- Latest workflows all completed successfully: TACResQ CI `46103650222`, TACResQ Security `46103650209`, RPC grant contract `46103650173`, QA `46103650193`, Frontend Review `46103650181`, and read-only profile verification `46103650220`.
- Android JVM tests, lint, demo/Supabase debug builds, release build, and APK artifact upload passed. Release signature verification skipped because signing credentials are not configured. Android Keystore instrumentation tests compiled but were not executed on a physical device/emulator.
- Local Supabase verifier integration, migration replay, Laravel/dashboard integration, browser suite, CodeQL, repository security guardrails, RPC grants, and QA stress smoke test passed on this exact head.
- Re-reviewed the device verifier Edge Function, private SQL verifier routines, P-256 crypto helper, Android Keystore manager, and instrumentation tests. The verifier foundation is implemented and locally tested; operational client integration and enforcement remain intentionally dormant pending hosted transaction-pooler identity/TLS validation, real device/emulator testing, independent security review, and recovery/revocation design.
- No production Supabase/Auth/Render/Edge Function changes, deployment, user-data changes, or merge occurred. PR #370 remains open; no human review/review threads were recorded.
- Next: complete device/emulator and hosted-pooler validation with authorized environment access, obtain independent maintainer/security review, then implement the separately reviewed client integration/revocation UX without blocking requester SOS. Manual Admin UI acceptance and owner confirmation of hosted Auth audit persistence remain open.


## 2026-11-28 — Manual Android instrumentation diagnostics

- Latest validated PR head before this follow-up: `bde453193e2351f3462a3f2105a091b9ac46c665`; all six PR workflow groups passed.
- Preserved the existing manual-only emulator policy. Updated `.github/workflows/android-emulator-manual.yml` to capture adb logcat and device properties on failure and always upload connected Android instrumentation XML/HTML reports under `tacresq-android-instrumentation-results` with seven-day retention.
- Updated `tools/test_android_emulator_kvm.py` to enforce KVM setup ordering, failure diagnostics, always-run artifact upload, and expected result paths.
- Commits: `cd29120c7fac0a3a8bc7a90527f686863a5388ff`, `f31aa21b1619800466157933763c1bbfa26318ca`.
- This is instrumentation observability, not proof of test execution. The available GitHub integration does not expose workflow dispatch. Device-level Keystore tests remain pending until the manual workflow is actually run. Hosted pooler identity/TLS, independent security review, operational client integration/revocation/recovery, manual Admin acceptance, and owner-approved deployment remain open. No production changes or merge.

## 2026-11-28 — Hosted Supabase read-only baseline assessment

- Inspected TACResQ-School-Project (kttguamhznoflzagfutr) read-only: ACTIVE_HEALTHY, PostgreSQL 17.11.0.003, ap-southeast-1.
- Hosted migration history ends at 20261125030354; PR #370 migrations from 20261126/27 are not deployed.
- Hosted registry tables exist, but dedicated tacresq_device_verifier role and private verifier routines are absent. Only tacresq-notify v2 appears in deployed Edge Function inventory.
- Hosted service_role still has INSERT/SELECT/UPDATE grants on device registry tables; no anon or authenticated grants were returned. This is the legacy boundary before the PR migration that revokes service_role access.
- Supabase SQL MCP connection reports session_user=postgres; it is not the transaction pooler and cannot validate dedicated role identity/TLS.
- Security Advisor snapshot: 16 informational RLS-enabled/no-policy findings, 24 authenticated SECURITY DEFINER warnings, one leaked-password-protection-disabled warning. These require contextual review; no automatic grant/policy changes were made.
- No production SQL writes, migrations, Auth setting changes, Edge Function deploys, or user-data changes. Device verifier rollout remains blocked pending a coordinated approved deployment and pooler validation.
- Research plan entry committed as dbe27eabd5466e659aa48ed3585aea82e5e98bde.


## 2026-11-28 — Exact-head validation, emulator diagnostics, and hosted advisor gates

- **Task:** Continue the TACResQ Admin IPS/security research and implementation on the existing PR #370 branch; preserve one-PR consolidation, current authorization boundaries, and requester emergency availability.
- **Current branch/PR:** `docs/admin-ips-ui-master-plan`, PR [#370](https://github.com/RamProjector/TACResQ-School-Project/pull/370). Before this task update, exact head was `a9d6c67d3f145ebe45920a9450704e34b6ee7d57`; branch was 0 commits behind `main` and 750 commits ahead. PR remained open, mergeable, and unmerged. No human reviews or review threads were recorded.
- **Exact-head CI:** all six workflow groups passed on `a9d6c67d3f145ebe45920a9450704e34b6ee7d57`: TACResQ CI, TACResQ Security, QA, RPC grant contract, Frontend Review, and read-only profile verification. TACResQ CI includes Android debug/release builds, Android JVM tests, instrumentation-test compilation, Android Lint, local Supabase verifier integration, clean PostgreSQL migration replay, and Laravel/dashboard integration. Security includes repository guardrails and CodeQL. The manual emulator workflow itself was not dispatched.
- **Manual emulator workflow hardening:** commit `cd29120c7fac0a3a8bc7a90527f686863a5388ff` adds failure-only emulator logcat/device-property capture and instrumentation XML/HTML artifact upload; commits `f31aa21b1619800466157933763c1bbfa26318ca` and `a9d6c67d3f145ebe45920a9450704e34b6ee7d57` add static assertions for manual-only execution, KVM setup, connected instrumentation, and full-SHA-pinned emulator/artifact actions. This is diagnostic readiness, not proof of an emulator test run.
- **Hosted Supabase baseline:** project remains ACTIVE_HEALTHY on PostgreSQL 17.11.0.003, but migration history ends at `20261125030354`; PR verifier migrations are not deployed. The dedicated `tacresq_device_verifier` role, private verifier routines, and `tacresq-device-verifier` Edge Function are absent. Legacy `service_role` device-registry grants remain in hosted state until an approved coordinated rollout.
- **Advisor findings:** Security Advisor: 16 informational RLS-enabled/no-policy findings, 24 SECURITY DEFINER executable warnings, and leaked-password protection disabled. Performance Advisor: 10 unindexed foreign keys, one RLS initialization-plan warning on `incident_assignment_events_dispatch_read`, and 34 unused-index notices. Do not blindly add policies, revoke functions, or drop unused indexes; review effective grants, function-level AAL2 checks, query plans, and workload before proposing changes. Leaked-password protection is a hosted Auth setting and requires owner approval and login-flow testing.
- **Research-plan update committed:** `a65f504c8e59f859c1d5fb3ad9c2023700f444d9` updates `docs/security/device-security-research-and-implementation-plan.md` with the exact-head validation, manual emulator evidence boundary, advisor findings, and remaining release gates.
- **Safety:** no production migration, database role/password, Auth setting, Edge Function, Render configuration, deployment, or user data was changed. No tests were weakened. No merge was performed.
- **Remaining blockers:** actual manual emulator/device execution; hosted transaction-pooler `session_user` and TLS validation; Android verifier integration and separately reviewed sensitive-operation enforcement; device revocation/recovery UX; manual Admin UI acceptance; independent security/maintainer review; explicit owner approval for a coordinated deployment.
- **Next:** validate the documentation commit's exact-head CI, refresh the PR description to reflect the latest validation head if needed, and keep PR #370 open until all required human and hosted-environment gates are satisfied.


## 2026-11-28 — Exact-head check-run closeout

- **Validated commit:** `a2e2b7ec4f0abe059398de39e3c77d2b529b1225`.
- **Check-run inventory:** all 18 check runs completed; 16 success, one neutral aggregate CodeQL check, and CodeRabbit skipped. The Android (Java/Kotlin) and Web/GitHub Actions CodeQL jobs both succeeded; repository security guardrails also succeeded. CodeRabbit is not available as a review approval because repository eligibility requirements are not met.
- **Successful exact-head checks:** Android debug/release builds; source checks; clean PostgreSQL migration replay; full local Supabase migration replay; Laravel/dashboard integration; RPC grant contract; QA local-stack stress smoke test; QA prototype screen/activity capture; Frontend Review; read-only profile verification; static security/correctness review; Gradle dependency submission; and the remaining listed CI contracts.
- **Branch state at closeout:** PR #370 remains open, unmerged, mergeable, and 0 commits behind `main`. No human review submissions or inline review threads were present.
- **Research-plan update:** commit `106bf6b6f331a1dc3d6b29aecebb883fa1dd6089` records the exact-head check-run inventory and evidence limits in `docs/security/device-security-research-and-implementation-plan.md`.
- **Validation limits:** no actual manual emulator/device execution, manual Admin UI acceptance, hosted transaction-pooler identity/TLS test, hosted verifier deployment, or independent human security review has occurred. CI and prototype capture do not replace those gates.
- **Safety:** no production Supabase migration, DB role/password, Auth setting, Edge Function, Render configuration, deployment, or user data was changed. No security check was weakened and PR was not merged.
- **Next release decision:** keep the device registry dormant and PR #370 open until hosted pooler verification, manual Android device testing, device API/enforcement and recovery design, manual Admin UI acceptance, independent review, and explicit owner approval are complete.


## 2026-11-28 — Android device-proof signature DER validation

- **Objective:** harden the isolated Android verifier transport so malformed signatures are rejected before HTTP transmission and the client wire contract matches the trusted Edge Function parser.
- **Research finding:** the shared Edge Function crypto module already decodes canonical Base64URL and strictly parses P-256 DER signatures, rejecting malformed sequence lengths, trailing data, non-minimal/negative/zero scalars, and out-of-range P-256 values. The Android transport previously checked only the encoded character set and length, allowing malformed DER/P1363 data to reach the verifier request boundary.
- **Implementation:** added canonical unpadded Base64URL decoding and strict DER SEQUENCE/INTEGER parsing to DeviceProofVerifierApi; enforces 8–72 DER bytes, exact sequence boundaries, two positive minimally encoded P-256 scalars and the P-256 group order. Server-side verification remains authoritative.
- **Regression tests:** valid minimal DER fixture plus malformed 64-byte P1363, zero scalar, negative scalar and padded Base64URL rejection before any MockWebServer request.
- **Preserved boundary:** verifier transport and key manager remain dormant; no login/SOS/dispatch/chat/notification/Admin integration, role change, production Supabase/Render change, or deployment.
- **Branch/PR:** docs/admin-ips-ui-master-plan, PR [#370](https://github.com/RamProjector/TACResQ-School-Project/pull/370). Parent head before this implementation: 2d85ab466034ae1c962fba8f7bd8ed975bef6cc1.
- **Validation:** exact-head CI pending; no tests or workflow results are claimed as passed for this implementation yet. Device emulator execution and hosted pooler/deployment validation remain separate and not run.
- **Next:** inspect the new exact-head workflow jobs; fix any genuine Kotlin/test failures without weakening contracts, then record exact check-run outcomes and refresh the PR description.


## 2026-11-28 — Android DER transport implementation exact-head CI closeout

- **Implementation commit:** c0822ef66e6df0a04df82cd3348aef7ec545f20f on the existing docs/admin-ips-ui-master-plan branch / PR #370.
- **Exact-head result:** all six major workflow groups completed successfully on c0822ef66e6df0a04df82cd3348aef7ec545f20f: TACResQ CI (46115636286), TACResQ Security (46115636318), TACResQ QA (46115636343), RPC grant contract (46115636258), TACResQ Frontend Review (46115636271), and read-only profile verification (46115636341). Additional static security/correctness review (46115634900) and Gradle dependency submission (46115632267) also succeeded.
- **Check-run inventory:** 18 completed checks: 16 success, aggregate CodeQL neutral, CodeRabbit skipped. The Android Java/Kotlin and Web/GitHub Actions CodeQL analysis jobs both succeeded; repository security guardrails succeeded. CodeRabbit skipped because the repository does not meet its review eligibility policy and is not a human review.
- **Android evidence:** demo-mode debug APK, Supabase-mode debug APK, release APK, Android JVM unit tests (including DeviceProofVerifierApiTest and DeviceProofMessageTest), Android Lint, and instrumentation-test compilation all passed. Actual Android instrumentation execution on an emulator/physical device was not performed. Release-signature verification was skipped because signing credentials were not configured; the release APK is not claimed to be signed.
- **Database/backend evidence:** full disposable local Supabase migration replay, clean PostgreSQL migration replay, Laravel/dashboard integration, and RPC grant contract all passed. Local verifier integration used disposable services/credentials and cleaned them up; this does not prove hosted pooler identity/TLS or production deployment.
- **QA evidence:** local-stack stress smoke test, prototype capture, advisory prototype checks, and static UI/workflow review passed. Prototype capture is not manual Admin UI acceptance.
- **Artifacts from TACResQ CI run 46115636286:** Android APK archive artifact 15251956274 (113,994,119 bytes; SHA-256 184857378301d011cbcfa7c53ea2a2e998ee4325000b8704d14b8ac599444938); Android Lint report artifact 15252315088 (44,438 bytes; SHA-256 9c6305cdb9944722fa474f5d1c277928b2ad528aefca33267e1b5068f355f9a8). Artifacts expire 2026-12-12 and 2026-12-05 respectively.
- **PR state at closeout:** PR #370 open, unmerged, mergeable; no human reviews or inline review threads. The PR still has 106 changed files and 772 commits. No merge or production deployment occurred.
- **Remaining gates:** manual Android device execution; hosted transaction-pooler identity/TLS validation; hosted verifier role/routines/Edge Function deployment under explicit approval; separately reviewed client integration, sensitive-operation enforcement and revocation/recovery; manual Admin UI acceptance; independent human security/maintainer review. Keep device registry and verifier dormant; requester SOS and emergency workflows must remain available from new/unverified devices.
- **Safety:** no production Supabase migration, DB role/password, Auth setting, Edge Function, Render configuration, deployment, or user data was changed.
- **Next:** continue with the next independently testable repository-side security or Admin IPS improvement. Do not activate hosted/device functionality or merge solely on automated CI.


## 2026-11-28 — Canonical device UUID input hardening

- **Finding:** Java UUID.fromString accepts abbreviated UUID group forms and silently normalizes them. The Android verifier transport previously normalized a caller-provided device ID before sending it, which could turn malformed input into a different valid identifier.
- **Implementation:** require the same canonical UUID pattern used by the verifier before UUID.fromString normalization in session-proof challenge issuance.
- **Regression:** added a MockWebServer test proving abbreviated input 1-1-1-1-1 is rejected before any network request.
- **Safety:** server ownership/session checks remain authoritative; verifier transport stays dormant; no operational Android, SOS, dispatch, chat, notification, Admin, production Supabase, or Render behavior changed.
- **Branch/PR:** docs/admin-ips-ui-master-plan, PR #370; parent head c83b9f0ec8c03032159aecf6211444844a2686d6.
- **Validation:** exact-head workflows pending; no result claimed.


## 2026-11-28 — Canonical device UUID hardening exact-head closeout

- **Source commit:** 708779f1a076d28e7303fe010fa2c3810aadb108 on PR #370.
- **Validation:** all six major workflow groups passed. 18 check runs completed: 16 success, aggregate CodeQL neutral, CodeRabbit skipped. Both Android and Web/Actions CodeQL analyses passed; repository security guardrails passed.
- **Android:** JVM tests including abbreviated UUID rejection-before-network, Android Lint, instrumentation-test compilation, demo/Supabase debug APKs, and release APK build passed. Release-signature verification skipped because signing credentials were not configured. No emulator/physical-device test was run.
- **Backend and QA:** full local Supabase migration replay, clean PostgreSQL migration replay, Laravel/dashboard integration, RPC grant contract, local stack stress smoke, prototype capture, Frontend Review, and read-only profile verification passed.
- **Artifacts:** APK archive 15251693882 (SHA-256 0fff96d8a74143980c94742ff1f788a023d6edb1e8945dcd57741cf21551948b); Lint report 15251866888 (SHA-256 b8d29787f1ce3b4f3664cfef38db53ff4321994130a2dfca2d6b3040b691f31f).
- **Remaining:** physical device execution, hosted transaction-pooler identity/TLS, hosted verifier deployment, operational registration/enforcement/revocation/recovery, manual Admin UI acceptance, and independent human security review remain outstanding. No production state changed.


## 2026-11-28 — Exact-head validation and continuation checkpoint

- **Objective:** Continue TACResQ Admin IPS/security implementation on the existing PR #370 branch; preserve one-PR scope and avoid unapproved production changes.
- **Branch/PR:** `docs/admin-ips-ui-master-plan`, [PR #370](https://github.com/RamProjector/TACResQ-School-Project/pull/370). Before this checkpoint commit, exact source head was `af9a819bdffb451b3803e6cec629b54d149dd76b`; PR was open, unmerged, and GitHub reported mergeable.
- **Current exact-head CI:** all six primary workflow groups completed successfully for that head: TACResQ CI (including source checks, Android debug/release build job, clean PostgreSQL replay, local Supabase replay, and Laravel/dashboard integration), TACResQ Security (repository guardrails and Android/Web+Actions CodeQL jobs), TACResQ QA, RPC grant contract, Frontend Review, and read-only profile verification.
- **Android job evidence:** demo-mode debug APK, Supabase-mode debug APK, release APK build, JVM tests, Android Lint, and instrumentation-test compilation passed. Signed APK verification was skipped because signing configuration was absent. Instrumentation tests were compiled but not executed on an emulator or physical device.
- **PR review state:** no submitted human reviews or inline review threads were present at inspection. Automated Frontend Review is not a human security review.
- **Repository scope:** PR diff currently reports 106 changed files. GitHub compare reports 775 commits ahead of main and zero behind; this unusually large history difference requires explicit maintainer review of the commit range before merge. Do not infer that the large commit count means 775 new feature changes.
- **Research/design source:** the Admin IPS operating skill remains in `.agents/skills/tacresq-admin-ips/SKILL.md`; the canonical UI functionality plan is `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md`. Preserve existing theme, Admin-only web boundary, role separation, truthful telemetry coverage, and current responsive navigation behavior.
- **Outstanding release gates:** manual Admin UI acceptance; Android Keystore instrumentation execution on a device/emulator; independent human security/maintainer review; hosted Supabase verifier role/routines/Edge Function deployment and transaction-pooler identity/TLS validation; separately approved rollout and rollback plan. The device verifier remains dormant and must not gate requester SOS or emergency workflows.
- **Production safety:** no live Supabase migration, Auth setting, role/credential, Edge Function, Render configuration, deployment, or production data was changed.
- **Next action:** inspect and address the next source-backed defect in the Admin IPS/security slice on this same branch; keep PR #370 open until human review and all applicable rollout gates are satisfied. Revalidate every subsequent source commit on its exact head SHA.


## 2026-11-28 — Admin audit source inventory correction and exact-head validation

- **Objective:** Continue the TACResQ Admin IPS implementation on the existing PR #370 branch; fix source-backed coverage defects and add regression protection without changing production state.
- **Implementation:** Corrected `backend/web/src/pages/AuditLogsPage.tsx`. The Included sources list previously repeated Device security events, omitted Account lifecycle, and the coverage summary said nine readers. It now lists all ten source labels exactly once, adds the dedicated Account lifecycle reader/source description, and states ten source readers. Device-security writer limitations remain explicit; no event writer or alert capability is claimed.
- **Regression coverage:** Updated `tools/test_admin_investigation_events_contract.py` to assert the exact ten expected source labels, uniqueness, row count, and coverage-summary count. Updated two legacy string assertions to match the canonical device-source wording after removing the duplicate row.
- **Commits:** `e935f0cca18326ac062dbb042fcf85144d45c9b0` introduced the UI/source-inventory correction and initial regression test; `903f7bb96948f78f2c8884a2ef341bccc900a798` aligned the first stale device-source assertion; `bc5fa33fd4bf1cd00cac583cdf4739c1f523bc5d` aligned the remaining stale assertion and is the validated source head before this task-log update.
- **Exact-head CI for `bc5fa33fd4bf1cd00cac583cdf4739c1f523bc5d`:** 16 checks succeeded; aggregate CodeQL was neutral; CodeRabbit was skipped by repository policy; zero failures and zero checks remained in progress. Successful checks include source contracts, Admin browser build and Playwright browser exercise, frontend review, repository guardrails, Web/Actions CodeQL, Android CodeQL, RPC grant contract, clean PostgreSQL migration replay, local Supabase migration replay, Laravel/dashboard integration, local-stack stress, prototype capture, and read-only profile verification.
- **Android validation:** Demo debug APK, Supabase debug APK, release APK build, JVM unit tests, Android Lint, and instrumentation-test compilation passed. Signed-release verification was skipped because release signing configuration was absent. Instrumentation tests were not executed on an emulator or physical device.
- **PR state:** PR #370 remains open and unmerged; GitHub reported mergeable. No human reviews or inline review threads were present at the latest inspection. Do not treat automated Frontend Review as a human security review.
- **Production safety:** No hosted Supabase migration, Auth audit persistence setting, credentials, role grants, Edge Function, Render configuration, deployment, or production data was changed.
- **Remaining gates:** Verify the Supabase Auth Audit Logs Postgres-persistence setting with the project owner before any change; trusted device-security event writer and operational verifier rollout remain unimplemented/deferred; hosted transaction-pooler identity/TLS and verifier deployment remain unverified; manual device execution and independent human review remain outstanding. Keep the device verifier out of SOS/emergency critical paths until approved and validated.
- **Next action:** Continue the next highest-priority source-backed Admin IPS/security gap on this same branch. Revalidate the exact head after the following task-log commit; do not merge while human review and rollout gates remain outstanding.

## 2026-11-28 — Admin session inventory loading cancellation

- **Finding:** The account-detail session inventory already implements safe collapse semantics: `toggleInventory()` increments the request generation, clears the pending view, and resets loading state. However, the View/Hide sessions button was disabled while loading, making the collapse path unreachable until the Supabase RPC returned. A slow or stalled read therefore trapped the expanded panel in its loading state.
- **Implementation:** Removed the loading-based disabled state from the inventory toggle. Administrators can now close the panel immediately while the read is pending; the existing request-generation guard ignores any late response and prevents stale content from being applied after collapse.
- **Regression coverage:** Extended `tools/test_admin_session_inventory_ui_contract.py` to assert that the toggle remains actionable while loading and that the collapse path invalidates the pending request and resets the local loading state. Pagination and retry controls remain disabled/guarded as appropriate while their own reads are pending.
- **Commit:** `ac66ea8f8d5c3f1f1b788bc59f24e9d4c8d15475` on `docs/admin-ips-ui-master-plan`, PR #370.
- **Validation:** Exact-head CI was triggered for this implementation. At the documentation checkpoint, Android, source checks, local Supabase replay, RPC grant contract, CodeQL, QA, and UI review jobs were still running; repository security guardrails and read-only profile verification had passed. Final exact-head outcomes must be recorded after all runs complete.
- **Safety:** Read-only session inventory, AAL2/TOTP authorization, server-side session checks, role boundaries, SOS/emergency flows, and production Supabase/Render state are unchanged. No production migration, deployment, or merge occurred.
- **Next:** Finish exact-head CI inspection, then retain the PR open pending manual Admin UI acceptance, physical-device testing, hosted verifier/pooler validation, and independent human security/maintainer review.

## 2026-11-28 — Admin session inventory loading cancellation exact-head closeout

- **Implementation:** Commit `ac66ea8f8d5c3f1f1b788bc59f24e9d4c8d15475` removes the `disabled={loading}` restriction from the Authentication sessions disclosure button. The existing request-generation guard now lets the Admin close the inventory while a Supabase read is pending and ignores late results after collapse.
- **Regression contract:** `tools/test_admin_session_inventory_ui_contract.py` checks that the disclosure remains actionable during loading and that collapse invalidates the pending request and resets the local loading state.
- **Research documentation:** Commit `51643d7742c8db000186551c5d0241e25af447df` restored the evidence-backed Section 73 service-role default ACL/trusted-writer inventory and recorded the applied migration source gap for `20261125030354_make_actor_role_lookup_read_only_safe`; Section 75 records the session-inventory loading/cancellation decision. Commit `92f76f12b353592408f54a7ee15e72ef37329b79` added the missing explicit volatility/source-gap statement required by migration-history alignment.
- **Validation correction:** An intermediate documentation head failed Source checks because the Section 73 evidence and applied migration source gap were not present in the previously empty master-plan file. The research record was restored from the checked-in test contracts and PR evidence; no tests were removed or weakened. The corrected exact head below passed Source checks.
- **Exact-head CI:** `92f76f12b353592408f54a7ee15e72ef37329b79` completed all 18 check runs: 16 success, aggregate CodeQL neutral, and CodeRabbit skipped by repository policy; zero failures and zero checks in progress. Individual CodeQL Android and Web/GitHub Actions analyses both passed.
- **Successful validation:** TACResQ CI (Source checks, Admin portal build/Playwright exercise, Android demo/Supabase debug and release APK builds, JVM tests, Android Lint, instrumentation-test compilation, clean PostgreSQL migration replay, Laravel/dashboard integration); RPC grant contract; full disposable local Supabase migration replay; TACResQ Security; QA; Frontend Review; read-only profile verification; static security/correctness review; Gradle dependency submission.
- **Validation limits:** Android instrumentation tests were compiled but not executed on a physical device/emulator. Release-signature verification was skipped because signing credentials were not configured. QA prototype capture is not manual Admin UI acceptance. CodeRabbit skipped is not a human review.
- **PR / safety:** PR #370 remains open and unmerged. No hosted Supabase migration, role/password, Auth setting, Edge Function, Render configuration, production deployment, or user data changed. The session inventory remains read-only; Admin AAL2/TOTP and server-side session checks are unchanged; no SOS/emergency flow was changed.
- **Remaining gates:** manual Admin UI acceptance; physical/emulator instrumentation execution; hosted Supabase transaction-pooler identity/TLS and verifier rollout under explicit owner approval; independent human security/maintainer review; controlled deployment/rollback approval. Keep the device verifier dormant and never make it a requester SOS prerequisite.
- **Next:** Continue with the next source-backed Admin IPS/security gap on this same PR branch. Do not merge until the broad PR history, human review, and applicable hosted/manual release gates are accepted.

 
## 2026-11-29 — PR #370 deferred device-security implementation checkpoint

- Implemented and committed the owner-facing My Devices inventory/details/event history, self-service revocation, and lost-device recovery; protected Admin device inventory/search/filter/event history/reason-required revocation and audit events; bound-session checks at the shared Admin AAL2/TOTP authorization checkpoint; and dormant Android registration/proof/recovery primitives.
- Device registry revocation does not terminate Supabase Auth sessions. Device-bound Admin sessions are denied at reviewed Admin checkpoints after revocation/expiry. Requester SOS and dispatch remain independent of device attestation.
- The Android registration coordinator remains disabled by default and is not wired into login, SOS, dispatch, chat, or notification flows.
- Exact implementation source commit `8a1cbb05a9f823834e06867cd961c393254eef0e` passed TACResQ CI, full local Supabase verifier integration, clean PostgreSQL replay, Laravel/dashboard integration, RPC grant contract, TACResQ Security/CodeQL, QA, Frontend Review, and read-only profile verification. Android JVM tests, Lint, instrumentation-test compilation, demo/Supabase debug builds, and release APK build passed.
- Release-signature verification was skipped because signing credentials are not configured. Physical-device/emulator execution, hosted transaction-pooler identity/TLS, manual Admin UI acceptance, and independent human security/maintainer review remain pending.
- No production migration, Auth setting, verifier Edge Function, database credential, Render configuration, deployment, or production data was changed. PR #370 remains open and unmerged pending external acceptance and owner approval.


## 2026-11-29 — Admin device-security request-race correction

- **Branch:** `docs/admin-ips-ui-master-plan`, existing PR #370 only.
- **Finding:** Admin device inventory and event-history RPCs could complete out of order after search/filter/page changes, device switching, or closing the history view. Older results could replace the current view and stale requests could clear a newer request's loading state.
- **Implementation:** Added inventory and event-history generation guards, invalidated inventory reads on effect cleanup/unmount, invalidated event-history reads on device change/close, and constrained history pagination to the current request generation and expected offset.
- **Regression test:** Extended `tools/test_admin_device_security_contract.py` with source-contract assertions for the stale-response guards and invalidation paths.
- **Commits:** `1d4008c065789956ada42d00519deb9e006ade9d` (Admin UI); `41d691ebdf3402a6e01e0e213b97b8a21021f614` (regression contract).
- **Validation:** File writes were confirmed by GitHub. The exact-head CI and browser tests have not yet been checked for the new head; do not claim them passed until verified. No local test/build was executed in this chat.
- **Safety:** No database/RPC changes, production Supabase/Render changes, deployment, or merge. Device registration remains disabled by default; requester SOS and emergency dispatch remain independent of device attestation.

- **Follow-up edge case:** switching to a different device while an older history-page request was pending could leave the shared "load older" busy flag set after the stale request was correctly ignored. The device-switch path now resets that flag; the source contract asserts the reset.
- **Follow-up commits:** `3a84241e312c62b65479163298aacf7556724f07` (reset pagination state on device switch); `109609437a544585943ae37c63082f151925d8c6` (regression assertion).


## 2026-11-29 — Admin device-security RPC payload validation

- **Finding:** The Admin device inventory and event-history client helpers checked only top-level JSON shapes. They cast nested RPC values directly to TypeScript interfaces, allowing malformed UUIDs, invalid timestamps, unsafe/fractional counts, duplicate identifiers, and malformed event fields to reach UI rendering. The revocation helper also did not verify that the RPC response referred to the requested device or included a valid binding count/idempotency flag.
- **Implementation:** Added runtime guards for device/event records, canonical UUID shape, timestamps, bounded nullable text, enum values, safe integer counts, page-size/offset consistency, duplicate identifiers, and revocation response identity/semantics. Invalid responses now fail closed with a controlled contract error instead of being treated as typed data.
- **Regression contract:** Extended tools/test_admin_device_security_contract.py to require the validators and response invariants.
- **Commits:** f7a85e8692079d0b6ad6c2f1624eefbae986e327 (runtime validation); 1dd55a56d69e40cd274fb1a38f961b91887712d9 (regression contract).
- **Validation:** GitHub source writes were confirmed. No local TypeScript build or Python contract test was executed in this chat. Exact-head CI has not yet returned a run for the latest commit; do not claim the changes passed CI until checked.
- **Safety:** No SQL/RPC semantics, production Supabase/Render settings, user data, deployments, or merge state changed. Device revocation continues to report auth_sessions_terminated=false; no false session-termination guarantee was introduced.

- **Strict timestamp follow-up:** device/event timestamps now require an ISO-8601 date-time with an explicit UTC marker or numeric offset before Date.parse is accepted; the regression contract checks for the strict timestamp pattern. Commits: c08cb0994748de2445c4ccf0d37d45af05a78771 and 055379bb4f17a24c503b236b85d057e3a4fedf1b.

- **Input-boundary follow-up:** Admin device inventory, event-history, and revocation helpers now reject invalid page sizes/offsets, oversized queries, malformed device UUIDs, and invalid reason lengths before issuing RPCs; the inventory query is trimmed before transmission. Regression contract assertions cover these bounds. Commits: 9a48384191c557babae5b57d5cfc032ed24f7cb9 and 696aab8b277cc5fe043b65f79c0e07a92b6a18fc.


## 2026-11-29 — Deterministic device event-history pagination

- **Finding:** Owner and Admin device-event queries selected pages with a stable timestamp-plus-event-ID order, but their JSON aggregation reordered rows by timestamp only. Events sharing the same timestamp could therefore be returned in an unstable order across refreshes, undermining reliable history pagination.
- **Implementation:** Both owner and Admin event-history JSON aggregates now preserve the deterministic descending timestamp and event-ID order. The Admin subquery carries the event ID solely as an ordering key; it is not added to the exposed event payload.
- **Regression contract:** Extended tools/test_admin_device_security_contract.py to assert both the stable SQL ordering and aggregate order.
- **Commits:** 994c3945fa122118fa77504b256104e39e832bef (migration); 296ef97f41e27ec2a15e169abd8735b0a6238f3e (regression contract).
- **Validation:** Source writes confirmed; no local SQL replay or contract execution in this chat. No hosted migration was applied.
- **Safety:** No event fields or authorization semantics changed. No production Supabase/Render state was changed; requester SOS and dispatch remain unaffected.


## 2026-11-29 — Android My Devices stale-response protection

- **Finding:** The Compose My Devices panel allowed overlapping inventory refresh/page requests and event-history requests. A late response from a previously selected device could replace the current history, repopulate a closed history panel, append older events to the wrong device, or leave pagination state stale.
- **Implementation:** Added per-account inventory and history request generations. Refresh invalidates older inventory/page reads; pagination appends only when the generation and expected offset still match; opening another device and closing history invalidate older history requests; loading flags reset on the current view transition.
- **Regression contract:** Extended tools/test_admin_device_security_contract.py to require generation guards, device identity checks, offset checks, and close/reset behavior.
- **Commits:** 7ddbec1c25f686cafa177668d607d7691985aeab (Android UI); a7930fe1233284d67a19cdb920eac028201734b2 (regression contract).
- **Validation:** GitHub source writes confirmed. No local Android build, JVM test, or instrumentation execution was run in this chat. Exact-head TACResQ CI will validate source contracts and Android builds; physical-device/emulator testing remains a separate gate.
- **Safety:** No Android admin role was added, no device verifier was activated, and SOS/dispatch workflows were not changed.


## 2026-11-29 — Exact-head validation and My Devices ordering follow-up

- **Timestamp validator correction:** The first source-check run exposed an over-escaped digit class in the ISO-8601 timestamp regex. Corrected the TypeScript regex so it matches numeric date/time components; the existing Python source contract now passes on the corrected source.
- **Stable owner inventory pagination:** Found that My Devices selected a page in timestamp-plus-device-ID order but JSON aggregation sorted only by timestamp. The owner inventory now carries the device ID as an internal ordering key and aggregates by registered timestamp descending plus device ID descending. The ID is already part of the public device record and no additional sensitive field was exposed.
- **Regression contract:** Extended tools/test_admin_device_security_contract.py to assert the stable owner inventory order.
- **Commits:** b1aa2af386c600034a835b22f1fd5faa9f58a86d (timestamp regex correction); 092d7f03fa55a3ddb5438047f118304a185ac6c8 (inventory ordering); 74a0f65c9e8b193d3c52d7d181124d88ca98092a (ordering regression assertion).
- **Exact-head validation before the ordering follow-up:** On head b1aa2af386c600034a835b22f1fd5faa9f58a86d, all six primary workflow groups completed successfully: TACResQ CI, TACResQ Security (both CodeQL analyses and repository guardrails), TACResQ QA, RPC grant contract, Frontend Review, and read-only profile verification. Source checks and the Admin browser exercise passed; Android JVM tests, instrumentation-test compilation, Lint, demo/Supabase debug APKs, release APK build, clean PostgreSQL replay, local Supabase replay, and Laravel/dashboard integration passed. Release signature verification was skipped because signing credentials were not configured; instrumentation tests were compiled, not executed on a physical device/emulator.
- **Validation boundary:** The new owner inventory ordering change and its regression assertion are committed after that successful head and require a fresh exact-head CI run. No local tests were executed in this chat.
- **Safety:** No hosted Supabase migration, Render configuration, deployment, user data, or merge state changed. PR #370 remains open and unmerged.


## 2026-11-29 — Admin device snapshot failure-state correctness

- **Finding:** When a protected Admin device-inventory RPC failed after a previous successful read, the component cleared the visible device rows and count but retained the previous `observed_at` timestamp and session-semantics text. This could make a failed refresh look as though the stale snapshot metadata described the current empty result.
- **Implementation:** The latest-request error branch now clears both snapshot metadata fields alongside the failed inventory rows/count. Stale-response generation guards remain in place, so an obsolete request cannot clear metadata belonging to a newer successful request.
- **Regression contract:** Extended `tools/test_admin_device_security_contract.py` to assert that the failure branch clears `observed_at` and session semantics.
- **Commits:** `37aa25d3ae0afeeeb43a6686826bbc15873b54e6` (Admin UI fix); `40fdad0f3c48fdd18dc2bcf4a4c1efdccccb540f` (regression contract).
- **Validation boundary:** All six workflow groups passed on the immediately preceding exact head `6440d744ef87bbb9c0a98afb4f91a069e0840543`. This UI fix and its source-contract assertion are newer and require their own exact-head workflow run. No local tests were executed in this chat.
- **Safety:** No database/RPC semantics, production Supabase/Render configuration, user data, deployments, or PR merge state changed. PR #370 remains open and unmerged.

- **Browser regression coverage:** Extended `tools/test_admin_portal_browser.py` with a deterministic two-request fixture: the first Admin device inventory read succeeds and the next refresh returns a synthetic HTTP 500. The real Chromium Admin portal test now asserts the alert is visible and stale retrieval/session-semantics metadata is cleared. Commit: `060b09e1c586690359b318c6238914a25be80370`.

- **Browser fixture follow-up:** Kept the Python `nonlocal` counter declaration at the top of the route-handler function so the stateful failure fixture remains syntactically valid and explicit. Commit: `f1c07261397ed9dd3f3c3b5908a182349927a6f6`.


## 2026-11-29 — Serialize owner device actions against account suspension

- **Finding:** The My Devices inventory, event-history, and single-device self-revocation RPCs checked `profiles.account_status='active'` but did not lock the owner profile row. A concurrent account suspension could therefore commit between the active-account check and later statements in the same RPC, allowing a read or registry mutation to continue after the account had become suspended.
- **Implementation:** Added `FOR SHARE` to the owner-profile lookup in all three RPCs. The lost-device recovery RPC already used this lock. This makes the active-account authorization check stable for the duration of each device operation and serializes it with profile status updates.
- **Regression coverage:** The disposable SQL runtime contract now requires `FOR SHARE` in the inventory, history, and single-device revoke function definitions. The Python source contract asserts all four owner device RPCs use the lock.
- **Commits:** `195be39fb5fbfdbb55b6ab9b7b3eb67af22ab721` (SQL authorization fix); `a3d21eff3528678a438dd7879b278fa169d5f708` (runtime SQL contract); `98d0998192d5b0cde5946cc1b32726c4b1bf7bc6` (source contract).
- **Validation boundary:** The migration and runtime SQL test must pass fresh clean PostgreSQL/Supabase replay on the new head. No hosted migration or production profile change was performed.
- **Safety:** This only serializes device self-service authorization against account-status changes. It does not alter SOS/dispatch RPCs, Auth-session termination semantics, device-verifier activation, production data, Render configuration, or PR merge state.


## 2026-11-29 — Isolate Android My Devices state when accounts change

- **Finding:** `MyDevicesPanel` keyed its inventory lists and request-generation counters by `userId`, but several sensitive UI states were remembered without that key. If an account changed while the composable remained mounted, the previous account's selected-device revocation dialog, device-history selection/events, recovery reason/dialog, notices, errors, or busy/loading state could remain visible in the new account's panel.
- **Implementation:** Keyed every account-scoped My Devices state holder by `userId`, including selected device, history device/events/count/loading flags, recovery dialog/reason, revocation reason/selection, notices/errors, and pagination/busy state. Existing request generations remain account-keyed, so stale requests from the previous account cannot populate the new account's UI state.
- **Regression contract:** Extended `tools/test_admin_device_security_contract.py` to assert the account key on all sensitive state holders.
- **Commits:** `2e5ee6d87a9d44d1983d9b4adc7963ef59439b61` (Android state isolation); `f5f789ad72417df6a35eb9354b5554f719df68e6` (source contract).
- **Validation boundary:** Android JVM/Compose compilation and source contracts must run on the latest exact head; no local Android build or physical-device test was executed in this chat.
- **Safety:** This is client-state isolation only. It does not change authentication, roles, database permissions, device registration activation, SOS/dispatch behavior, production configuration, or PR merge state.

- **StrictMode test determinism:** The Admin portal mounts under React `StrictMode`, which intentionally replays mount effects in development. The synthetic inventory outage fixture now allows both initial effect requests and fails the explicit subsequent refresh, ensuring the browser regression tests the intended failure path rather than StrictMode's development replay. Commit: `6f7559edd0f915bc748faad2b96f0b6dcfc3af2c`.

- **Browser test correction from CI evidence:** The first failure-state browser run correctly exercised the outage but the Admin RPC error sanitizer intentionally replaced the raw provider message with a safe generic `PGRST000` message. Updated the browser assertion to require the sanitized message and explicitly reject leakage of the synthetic provider detail. Commit: `ffd956123c65d832e7ecce34930629212b209dd3`.


## 2026-11-29 — Exact-head validation after device-security correctness fixes

**Validated code head:** `1da477ee57ece5b254e1af3d81c6746a68055ff5` on the existing `docs/admin-ips-ui-master-plan` branch / PR #370. All six workflow groups completed successfully:

- **TACResQ CI** (`46232930006`) — success. All 161 Source checks passed, including the real Chromium Admin portal browser test for failed device-inventory refresh and sanitized error handling; advisory prototype checks passed; Android demo-debug and Supabase-debug APK builds passed; Android JVM unit tests passed; Android instrumentation tests compiled; Android Lint passed; release APK build passed; clean PostgreSQL migration replay passed; local Supabase migration/verifier integration passed; Laravel/dashboard integration passed.
- **RPC grant contract** (`46232930035`) — success, including Admin device inventory/revocation, device self-service, owner-profile row-lock assertions, and database privilege/runtime contracts.
- **TACResQ Security** (`46232930033`) — success. Repository security guardrails and CodeQL Android + Web/GitHub Actions passed.
- **TACResQ QA** (`46232930060`) — success. Prototype screen capture and local-stack stress smoke test passed; neither is manual Admin acceptance.
- **TACResQ Frontend Review** (`46232930068`) — success.
- **Read-only profile verification** (`46232930056`) — success.

**Release/test limitations:** Android instrumentation tests were compiled, not executed on a physical device/emulator. Release signing verification was skipped because signing credentials were not configured; the release APK build is not claimed to be signed. Hosted Supabase transaction-pooler `session_user` identity/TLS, hosted verifier provisioning/deployment, manual Admin UI acceptance, independent human security/maintainer review, and approved rollout/rollback remain external release gates.

**Disposition:** The repository-side device-security implementation and automated validation pass on the exact code head above. Keep the verifier disabled and device enrollment paused until hosted trust-boundary and human approvals are completed. PR #370 remains open and unmerged. No production Supabase schema/data/Auth setting, Render configuration, Edge Function, secret, or deployment was changed.

## 2026-11-29 — My Devices failure and empty-state separation

- **Finding:** The Android My Devices screen showed the empty-inventory message after a failed inventory request because the error branch and empty branch rendered independently. Device-history request failures also left an empty event list that was rendered as “No device security events are recorded.” These states could mislead an account owner into treating an unavailable source as a verified empty result.
- **Implementation:** Inventory failures now render a dedicated retry action before the empty state. Device-history loading now uses a separate account-keyed error state, clears it when switching/closing devices, and offers a retry for the selected device. A failed history request no longer renders the successful empty-history message.
- **Regression contract:** Extended `tools/test_admin_device_security_contract.py` to assert error-state precedence, separate account-keyed history error state, and both retry affordances.
- **Commits:** `bfda65e9f744dc104ae07c823565c100f2f1cf2d` (Android UI); `874be26ce51de9947941f023b6a598965f66c018` (regression contract).
- **Validation:** GitHub source writes and a subsequent source fetch confirmed the new UI and contract content. Exact-head CI has not yet been observed for this change; no local Android build or test execution is claimed.
- **Safety:** No device registration policy, Auth session behavior, server authorization, Supabase migration, Render configuration, production data, SOS/dispatch flow, or deployment was changed.
## 2026-11-29 — Preserve lost-device recovery during inventory outage

- **Finding:** The owner recovery action was only rendered when the device inventory contained at least one row. If the inventory read failed and the UI correctly cleared stale rows, the user lost access to the all-device recovery operation precisely when the inventory was unavailable.
- **Implementation:** The lost-device recovery action now remains available when inventory loading has failed, while remaining hidden for a successfully loaded empty inventory. The server-side recovery RPC remains the authority and still records its result; no client-side device count is trusted.
- **Regression contract:** Added a source assertion requiring the recovery action to remain visible when inventory state is an error.
- **Commits:** `e79a90a6a86666db156ac327330630c1ead8b7a8` (Android UI); `8a1475d68ff945680e32e1b069454c3993c2705f` (regression contract).
- **Validation:** Source updates were accepted by GitHub. Exact-head CI is pending; no local build/test execution is claimed.
- **Safety:** No recovery RPC semantics, Auth-session termination behavior, emergency access, verifier activation, production database, or deployment was changed.
## 2026-11-29 — Prevent remote device revocation from deleting the local Keystore key

- **Finding:** The staged coordinator's key-recovery helper could delete this installation's Keystore key after revoking any supplied device ID. The app does not yet persist an authoritative mapping between the local key and its server device UUID; comparing two caller-supplied IDs would not establish that mapping.
- **Implementation:** Replaced the ambiguous key-recovery helper with `revokeDeviceBinding`, which validates the canonical device ID, requires a reason, and verifies the server returns the same revoked device with `auth_sessions_terminated=false`. It never deletes local Keystore material. The internal Keystore deletion hook remains unused until a trusted local device-ID mapping is persisted.
- **Regression coverage:** JVM tests assert that revoking another device and receiving a mismatched server result do not delete the local key. Updated the Python source contract to enforce the no-delete boundary.
- **Commits:** `4685590de85a9590aa704a0e83e77c4d04128153`, `7ab5b81e9c9e8ba6c2ec62193a9a2eca29d07980`, `10dcf2b8ebe9f9fee65bee977a351e1c99c04f63`, `db6c89d07318a2d5e1dd7559ba6e92a4e3cfe2c8`, `c4dec14ac42e60027d528a3afa7c5cec87ecbb23`, `54c214faa33e8590a4f6e151849cde79330397cf`, and `31c318a38b18c7bf6d13993b18c725b3a063a878`.
- **Validation:** GitHub source fetch confirmed the coordinator, JVM test, and source-contract changes. Exact-head CI has not yet completed; no local Android build/test execution is claimed.
- **Safety:** The default-false registration policy remains unchanged. No hosted verifier, production database, Auth session, Render configuration, SOS/dispatch flow, or deployment was changed.
## 2026-11-29 — Sanitize Android My Devices operation errors

- **Finding:** My Devices rendered exception messages from repository failures directly. Even though the repository has general error normalization, device-management UI should not rely on provider/PostgREST error text remaining free of internal details.
- **Implementation:** Replaced raw exception-message rendering for inventory, history, pagination, revocation, and lost-device recovery with bounded user-safe messages. Revocation/recovery errors explicitly say the outcome could not be confirmed and instruct the user to refresh before retrying, avoiding a false claim that the server-side mutation definitely failed.
- **Regression coverage:** The device-security source contract now rejects `.message` access in MyDevicesPanel and requires the sanitized failure messages.
- **Commits:** `31f44c43d04073cb8f8cefe31e69da746b648058`, `6940b871570048f8c5600841c4c7b55a6cf432e1`, `897ef50cfdadfb76068b3ec08b3066cb81cb0a8d`, and `201ac3b5728696f161bef4961d07eae320554ade`.
- **Validation:** Source fetch confirmed the UI and contract updates. Exact-head CI remains pending; no local Android build/test execution is claimed.
- **Safety:** No RPC semantics, authentication, device trust policy, production database, Auth session, SOS/dispatch flow, or deployment was changed.
## 2026-11-29 — Keep revocation and recovery failures visible in their dialogs

- **Finding:** Device revocation and lost-device recovery failures were stored in the page-level error state behind an open modal. The user could miss the outcome message while the confirmation dialog remained in front.
- **Implementation:** Added account-keyed action error state rendered inside both confirmation dialogs. Failures now explain that the result could not be confirmed and direct the user to close the dialog and refresh before retrying; errors clear when a new action begins, succeeds, or is dismissed.
- **Regression coverage:** Extended the device-security source contract to require the account-keyed action-error state, both in-dialog render locations, and the unconfirmed-outcome copy.
- **Commits:** `a2de52883e9f22ae33b305555965f8427204154c` (Android UI); `8cd65be5cea1ed40b81d6167a213d8d8234954d8` (regression contract).
- **Validation:** GitHub source updates accepted; exact-head CI pending. No local Android build/test execution is claimed.
- **Safety:** No RPC, auth/session, device trust, emergency workflow, production database, or deployment behavior changed.
## 2026-11-29 — Separate My Devices pagination errors from inventory and history state

- **Finding:** Failed “Load more devices” and “Load older events” requests reused the page-level error state. A successful retry could leave the stale error visible, and one list's retry could clear or obscure the other list's failure.
- **Implementation:** Added independent account-keyed pagination error states for device inventory and event history. Each state clears on its own retry/success and on the corresponding refresh/close/device-switch transition; errors render beside the relevant pagination action.
- **Regression coverage:** Extended the source contract to require both account-keyed states, their local render locations, and safe error messages.
- **Commits:** `620c762afedf401b2e2de297cd8cf4d002dad57a` (Android UI); `b34fe763cc2e379864135733d9554e90fa7fef4f` (regression contract).
- **Validation:** Source fetch confirmed the state and contract additions. Exact-head CI remains pending; no local Android build/test execution is claimed.
- **Safety:** No backend pagination, ownership, authorization, device trust, production database, Auth session, or emergency flow changed.
## 2026-11-29 — Repair pagination-contract Python quoting

- **Validation finding:** Exact-head TACResQ CI source checks reached the Admin device-security contract and failed with a Python `SyntaxError` in the two new pagination-message assertions. The Android build had not failed; the source contract could not parse.
- **Correction:** Rewrote the assertions with single-quoted Python literals around the embedded double-quoted Kotlin strings. Also normalized the history-error assertion to the same quoting form.
- **Commit:** `fc695587ddcb2ed0a73ef96ea665682cf3e60053`.
- **Validation:** The failing log was inspected and the source file re-fetched after correction. A new exact-head CI run is required; no pass is claimed yet.
## 2026-11-29 — Bound failed device-proof attempts per challenge

- **Finding:** The verifier enforced issuance limits, challenge expiry, and single-use success, but a caller with a valid session could repeatedly submit malformed or incorrect signatures against one unconsumed challenge. Failed cryptographic proofs were not counted, so the same challenge could be used as an unlimited verification oracle until expiry.
- **Implementation:** Added `device_challenges.failed_attempts` with a database CHECK bound of 0–3 and a private `device_verifier_record_failure` SECURITY DEFINER routine executable only by `tacresq_device_verifier`. It locks the challenge/profile, validates the active Auth session, increments the counter atomically, appends a metadata-only `proof_rejected` event, and consumes only that challenge on the third failure. It never locks the user account or device.
- **Verifier behavior:** Malformed signatures, incorrect signatures, and cryptographically valid signatures over a caller-substituted challenge that fails the stored challenge-hash check are counted. The verifier returns HTTP 429 when the third attempt consumes the challenge. Concurrent success/failure is serialized by the challenge row lock; transactional failures remain fail-closed.
- **Regression coverage:** Extended the disposable local verifier integration test for wrong-key and altered-challenge retries, three-attempt challenge lockout, and narrow private-function grants. Extended the SQL privilege contract for the new function and the failed-attempt CHECK expression.
- **Files:** `supabase/migrations/20261129100000_device_verifier_failed_proof_attempt_limits.sql`, `supabase/functions/tacresq-device-verifier/index.ts`, `tools/test_device_verifier_local.mjs`, and `tools/test_device_security_privileges.sql`.
- **Commits:** `853f3636c3f87aea47dc84eb1d405eafcc757cb5`, `ad85cad4048280efd7832bb1835e21918b3285b9`, `0f8c8d43f5675c12088bca38207b48e5b7e26c13`, `4a162a9ecb7244b2ddb0d433d63bd39b8f90bba0`, `78802860b62c79241fbece393efc3cb8aa4613bf`, and `da6450c285505867285e4177c5a782f47ac8b3c7`.
- **Validation:** Source and test files re-fetched after writes. Exact-head CI and disposable local Supabase verifier integration are pending; no test pass is claimed yet.
- **Safety:** Migration is committed to PR #370 only. No hosted Supabase migration, role password, Edge Function deployment, secrets, Render configuration, production data, or enrollment activation was changed.

## 2026-11-29 — Device-security and authentication-audit implementation closeout

**Validated code head:** `2bb1d0c780208aa8e044479e9a0faeb889402e86` on the existing `docs/admin-ips-ui-master-plan` branch / PR #370.

### Additional implementation in this continuation

- Laravel's suspended-account middleware now emits a metadata-only `laravel_auth / auth.suspended_account_access` rejection event through the existing bounded, server-only, fail-open audit writer.
- Added Laravel feature coverage for the suspended-access event payload and for preserving the actual 403 suspension denial when audit delivery returns HTTP 503.
- Added source-contract coverage for the new middleware event and regression tests.
- Android's staged device session-proof coordinator now rejects a verifier response whose returned device ID or installation UUID does not match the device requested and the UUID in the server-issued challenge.
- Added JVM regression tests for mismatched device IDs and mismatched installation UUIDs. Device registration remains disabled by default and is not wired into login, SOS, dispatch, chat, notifications, or Admin workflows.

### Exact-head validation

All seven major workflow groups completed successfully on the exact code head above:

- TACResQ CI — success. Source checks and real Chromium Admin portal exercise passed; Android JVM tests passed; Android instrumentation tests compiled; Android Lint passed; demo-mode and Supabase-mode debug APKs and the release APK built successfully; clean PostgreSQL migration replay and Laravel/dashboard integration passed.
- RPC grant contract — success.
- TACResQ Security — success. Repository security guardrails and CodeQL Android + Web/GitHub Actions passed.
- TACResQ QA — success. Prototype capture and local-stack stress smoke passed; neither is manual Admin UI acceptance.
- TACResQ Frontend Review — success.
- Read-only profile verification — success.
- TACResQ Render live smoke — success.

Release-signature verification was skipped because signing credentials were not configured. Android instrumentation tests were compiled, not executed on a physical device/emulator.

### Remaining release gates

- Verify the dedicated verifier database login's `session_user` identity and TLS through the hosted Supabase transaction pooler.
- Provision the hosted verifier login/routines and deploy the Edge Function only after explicit owner approval and a verified rollback plan.
- Perform physical-device/emulator Keystore and server-verifier execution; do not infer this from JVM tests or instrumentation compilation.
- Keep device registration paused until hosted trust-boundary verification and independent security review are complete.
- Complete manual Admin UI acceptance and independent human security/maintainer review.
- Preserve the emergency invariant: requester SOS and dispatch must remain usable without device enrollment or attestation.

**Disposition:** PR #370 remains open, unmerged, and mergeable. No human review submissions or inline review threads were recorded at this checkpoint. No hosted Supabase migration, Auth setting, verifier secret/deployment, Render configuration, production data, or production service was changed.


## 2026-11-29 — Device-security implementation closeout and exact-head validation

- Completed the remaining repository-side device-security scope in the existing PR #370 branch: owner My Devices inventory/details/history, reason-required self-revocation, lost-device recovery, Admin inventory/history/revocation, bound-session checks at the shared Admin MFA checkpoint, failed-proof attempt throttling, and recent-authentication protection for destructive owner recovery.
- Failed proof accounting is challenge-scoped and atomic. Three invalid proofs consume only that challenge and return a bounded rejection; they do not suspend or lock the user/device.
- Device self-revocation and lost-device recovery require the provider-owned Auth session to have been created within five minutes (30 seconds of clock-skew tolerance). JWT refresh does not extend this window.
- Owner RPCs derive the profile from `auth.uid()`, enforce active-account ownership, and append server-generated events. Lost-device recovery preserves the underlying Supabase Auth session and emergency access. Admin device actions remain behind active Admin + AAL2 + TOTP checks.
- Android My Devices now has account-scoped state, stale-response protection, independent inventory/history/pagination failure states, privacy-safe error copy, and confirmation-dialog failure feedback. Admin device inventory/history has request-generation protection, runtime RPC payload validation, deterministic pagination, and stale snapshot clearing.
- **Exact-head validation:** PR head `88566654d524556dfa9e1ec9c4b53d316fe2b528` passed TACResQ CI, RPC grant contract, TACResQ Security (repository guardrails and both CodeQL analyses), TACResQ QA, Frontend Review, read-only profile verification, and Render live smoke. CI passed all source checks, Admin Chromium browser tests, Android JVM tests, instrumentation-test compilation, Android Lint, demo/Supabase debug APKs, release APK build/artifact collection, full local Supabase migration/verifier integration, clean PostgreSQL replay, and Laravel/dashboard integration.
- **Limitations:** Android instrumentation was compiled but not executed on a physical device/emulator. Release-signature verification was skipped without signing credentials. Hosted Supabase transaction-pooler identity/TLS, hosted verifier deployment, manual Admin UI acceptance, and independent human security/maintainer review remain outstanding.
- **Safety:** Device registration/proof remains disabled by default. No production Supabase migration, Auth setting, verifier credential/Edge Function, Render configuration, deployment, or production data was changed. Requester SOS and emergency dispatch remain independent of device enrollment/attestation. PR #370 remains open and unmerged pending external gates.


## 2026-11-29 — Admin device investigation completeness

- Closed a concrete Admin Device Security acceptance gap: account roles were present in the validated RPC record but were not visible in the device inventory card. The Admin card now shows the account role beside the account name/email.
- Added a source-contract assertion and a Chromium Admin portal browser assertion for the visible role label. No new privileged fields or RPC permissions were introduced.


## 2026-11-29 — Admin WebAuthn MFA step-up

- **Correction:** The earlier passwordless-passkey-only conclusion was incomplete. The installed @supabase/supabase-js 2.119.2 client source exposes auth.mfa.webauthn as a separate experimental MFA API, with the signed AMR method mfa/webauthn. The general JavaScript MFA guide still lists TOTP and phone as stable factors; do not treat WebAuthn MFA as a stable hosted capability until the owner confirms support and completes a real ceremony. The implementation uses the MFA API, not auth.passkey.
- **Admin UI:** Added WebAuthn factor registration, inventory, step-up verification, and safe removal to the Admin Security workspace. It checks browser secure-context support, verified TOTP and AAL2 prerequisites, 120-character factor names, and requires a fresh Google Authenticator TOTP challenge before removing a WebAuthn factor so a lost passkey can be recovered without removing the TOTP factor.
- **Server enforcement:** Added supabase/migrations/20261129140000_admin_webauthn_step_up.sql. The private guard calls the existing active-Admin/current-Auth-session/AAL2/TOTP helper, then requires a mfa/webauthn AMR timestamp within five minutes (30 seconds future skew). Applied to role changes, account suspension/reactivation, and Admin device revocation. Original lifecycle/revocation implementations are preserved behind private functions; the step-up helper has no client grants.
- **Tests:** Migration replay now asserts TOTP-only and stale WebAuthn proofs are denied, while a fresh WebAuthn proof authorizes role changes, account lifecycle transitions, and device revocation. Added helper-grant, migration-history, Admin UI, and browser panel contracts.
- **Hosted prerequisite:** Supabase Auth defaults WebAuthn MFA enrollment/verification to disabled. The owner must enable GOTRUE_MFA_WEBAUTHN_ENROLL_ENABLED and GOTRUE_MFA_WEBAUTHN_VERIFY_ENABLED and set GOTRUE_WEBAUTHN_RP_ID, GOTRUE_WEBAUTHN_RP_DISPLAY_NAME, and GOTRUE_WEBAUTHN_RP_ORIGINS for the stable production origin. Set the non-secret frontend VITE_TACRESQ_WEBAUTHN_RP_ID to the same stable RP ID when it differs from the portal hostname. No hosted Auth configuration, production secrets, or migration deployment was changed.
- **Status:** Code is staged on PR #370. Exact-head CI/migration replay/browser smoke are pending; real platform-authenticator/hardware-key ceremonies and independent human security review remain outstanding. Do not claim the entire device-security plan complete or enable registration until those gates pass.


## 2026-11-29 — Admin WebAuthn integration fixture correction

- **Current branch/PR:** `docs/admin-ips-ui-master-plan`, PR #370. Fix commit: `f3e47b49c3d4fea417e26fd1698a854f1e6a656d`.
- **Failure investigated:** the exact-head local Supabase advisory integration job at prior head `de13a245ae3719a4c2165e2d6656158c323852e5` successfully started the disposable Supabase stack, replayed all migrations, and passed the local Auth JWT/session-context probe. Its verifier integration failed in `assertAdminRevokeReasonRejected`: the synthetic Admin JWT contained AAL2/TOTP only, but the newly introduced Admin device-revocation wrapper correctly requires a recent signed `mfa/webauthn` AMR assertion as well.
- **Correction:** the local integration fixture now builds a recent WebAuthn AMR timestamp for positive Admin device-revocation calls. A new negative contract explicitly attempts the same protected mutation with TOTP-only AAL2 claims and asserts denial plus unchanged device trust status. The invalid-reason test now reaches the intended reason validator using a valid synthetic step-up context.
- **Validation status:** the fix commit triggered new exact-head CI workflows (TACResQ CI, Security, QA, RPC grant contract, Frontend Review, read-only profile verification, and Render live smoke). At the latest inspection they were queued/in progress; no result is claimed yet. The earlier advisory local Supabase job failed as described above; its root cause is now addressed in the test fixture, pending rerun.
- **Safety:** test-only fixture update; no production Supabase/Render configuration, secrets, migrations, Auth settings, user data, or deployments changed. Admin role/lifecycle/device-revocation mutations continue to require the database-enforced WebAuthn step-up. SOS/dispatch remain outside device-attestation enforcement.
- **Next:** inspect the exact-head rerun, fix any remaining integration regressions, then continue the device-security plan's next independently implementable gap. Keep PR #370 open/unmerged until the documented hosted trust-boundary and review gates are met.


## 2026-11-29 — Admin WebAuthn fixture, telemetry inventory, and exact-head validation closeout

- **Validated source head:** `c3879e9b7da0c1059c430616d48ae5252cbdb496`, existing branch `docs/admin-ips-ui-master-plan`, PR #370. PR remains open, unmerged, and GitHub reports it mergeable.
- **WebAuthn integration failure correction:** the prior local verifier integration used a TOTP-only synthetic Admin JWT for a mutation now guarded by the five-minute WebAuthn AMR requirement. The test fixture now supplies a recent `mfa/webauthn` AMR entry for positive Admin device revocation, and explicitly asserts that TOTP-only AAL2 is denied without changing device trust state. The invalid-reason case then verifies the original reason guard using a valid step-up context. Commit: `f3e47b49c3d4fea417e26fd1698a854f1e6a656d`.
- **WebAuthn UI hardening:** Admin passkey enrollment/step-up now checks the current session's authentication-method list for an actual TOTP AMR entry as well as AAL2 and a verified TOTP factor. A merely enrolled TOTP factor or AAL2 obtained through another method is not presented as a TOTP-verified session. Contract assertions cover this. Commit: `95a0d1b250e433598d3b8c48525b673e458844b0`.
- **Telemetry inventory correction:** the Admin Security status panel no longer claims that no trusted device-event writer exists. It now describes the branch's minimized verifier/Play Integrity and owner/Admin revocation event writers while explicitly retaining hosted deployment, physical-device, and full client-path coverage as unverified. The Admin authentication preview help text truthfully distinguishes branch implementation from deployment. Static source contracts were aligned with the current wording. Commits: `75b606130b9864f7523ae62776b2ac289481855f`, `60a3a94735096b2750f36baed9a0ec2871b74ced`, and `c3879e9b7da0c1059c430616d48ae5252cbdb496`.
- **Exact-head automation on `c3879e9`: all 9 workflow groups completed successfully.**
  - TACResQ CI (`46265068686`) — success: source checks, Admin Vite build, Chromium Admin portal browser suite, Android debug and Supabase-mode debug builds, Android JVM unit tests, Android instrumentation-test compilation, Android Lint, release APK build/artifact collection, local Supabase CLI migration replay and JWT/session-context probe, full disposable local verifier integration, Laravel/dashboard integration, and clean PostgreSQL migration replay.
  - Full local Supabase verifier integration explicitly passed: dedicated verifier login privilege isolation; cross-user/session challenge rejection; P-256 registration/replay/attempt throttling; Play Integrity challenge binding, atomic consumption, replay rejection, and minimal verdict audit; rollback behavior; owner isolation; recent-auth recovery; Admin AAL2/TOTP and reason validation; and the requester SOS/dispatch independence invariant.
  - RPC grant contract (`46265068725`) — success.
  - TACResQ Security (`46265068680`) — success: repository security guardrails and CodeQL Android + Web/GitHub Actions.
  - TACResQ QA (`46265068708`) — success: prototype capture and local-stack stress smoke.
  - Frontend Review (`46265068691`), read-only profile verification (`46265068681`), Render live smoke (`46265068682`), automated static security/correctness review (`46265066298`), and Gradle dependency submission (`46265063380`) — all success.
- **Skipped/not run:** release-signature verification was skipped because signing credentials are absent; no signed-release claim is made. Android instrumentation tests compiled but were not run on a physical device/emulator. A real hosted WebAuthn ceremony remains unverified because hosted Auth feature flags/RP/origins are not configured or approved.
- **Remaining external/security gates:** hosted Supabase transaction-pooler verifier identity/TLS validation; owner-approved verifier login/secret and migration/Edge Function deployment; hosted WebAuthn MFA enablement and stable RP/origin configuration; real platform-authenticator/security-key ceremony; separately reviewed sensitive-operation device-binding policy and recovery; independent human security/maintainer review; and explicit rollout approval. Keep device registration disabled and preserve requester SOS/dispatch availability.
- **Safety:** no hosted Supabase migration, Auth setting, secret, verifier deployment, Render configuration, production data, or deployment was changed. PR #370 remains open and unmerged.
- **Next:** continue only with independently implementable, non-production work from the device-security plan. Do not enable registration or deploy hosted changes until the documented external trust-boundary and approval gates are met.

## 2026-11-29 — Admin IPS global device-security event view

- **Objective:** Complete a missing Security Center capability using the existing backend: global browsing of device-security events, not only per-device history.
- **Finding:** `device_security_admin_list_events` already supports `p_device_id IS NULL` and returns a bounded, newest-first projection with account label, severity, reason, source, timestamp, and Auth-session-termination semantics. The UI previously called it only with a selected device ID.
- **Implementation:** Added a global Security events & alerts stream to `backend/web/src/components/AdminDeviceSecurity.tsx`. It uses the existing protected RPC with null device ID, independent 25-row pagination, observed-at metadata, loading/empty/error/retry states, and its own request-generation guard. It remains separate from device inventory and selected-device history.
- **Regression coverage:** Updated `tools/test_admin_portal_browser.py` with a synthetic global suspicious-activity event and assertions for event type, severity, reason, and count. Extended `tools/test_admin_device_security_contract.py` for the null-device call, pagination, and independent state contract. Existing per-device history failure/retry fixture remains intact.
- **Documentation:** Updated `docs/admin-portal-operator-guide.md` and Section 76 of `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md`.
- **Commits:** `21ee0a093e4bce0852bc18bf833a2fb8cb112c4c` (UI); `191b4b552d21a44f9c4dfddfd9fd7dcc370f78bd` (styles); `24ea15f7919b2af7a44ec57efa0e1524a5f8a627` and `58dae5a1550a57bd6028e17e496378ca6c7cae83` (browser coverage); `19b2370628693a774792b78ebf7c26f6e12fe78c` (source contract). Documentation commits follow.
- **Interpretation:** This is a global view of the existing device-security event source, not a new detection engine or complete system-wide IDS/IPS alert stream. Severity is a writer classification, not a confirmed compromise verdict. Empty results are not proof of no threats. No automated account/device restrictions were added.
- **Validation:** Source files were re-fetched and inspected. Exact-head CI was triggered for `19b2370628693a774792b78ebf7c26f6e12fe78c`; TACResQ CI, Security, QA, and RPC grant contract were still running at the last poll, while Render smoke, Frontend Review, and read-only profile verification had completed successfully. Documentation commits require a fresh exact-head validation. No local execution of Playwright or TypeScript build is claimed.
- **Safety:** No backend RPC/schema/grant/RLS changes, production database writes, Supabase/Render settings, deployments, or user-data changes.
- **Next:** Inspect exact-head CI and repair any regression before proceeding to the next IPS UI slice. Keep PR #370 open and unmerged pending manual acceptance and independent review.

## 2026-11-29 — Admin IPS API error investigation quick views

- **Objective:** Add an Errors investigation entry point without creating a parallel telemetry system.
- **Finding:** The existing protected `api_admin_list_investigation_events` feed supports `category=operations`, `source=api_operation_logs`, and text matching against the minimized JSON details. The API-operation projection includes `outcome`, HTTP status, duration, provider, operation, error code, and correlation references. The source is Laravel bridge/worker telemetry only.
- **Implementation:** Added Activity Log quick views for API failures (`outcome=failure`) and API rejections (`outcome=rejected`). Both reuse the existing RPC and existing pagination/date/identity filters. The operator can return to All activity. No backend schema, RPC, grant, or writer changed.
- **Regression coverage:** Updated `tools/test_admin_portal_browser.py` with intercepted failure/rejection fixtures and assertions for event summaries, error codes, active quick-view state, and return to All activity. Extended `tools/test_admin_audit_filter_contract.py` for the exact source/category/query filters and coverage warning.
- **Documentation:** Updated the Admin operator guide and Section 77 of `docs/TACRESQ_UI_FUNCTIONALITY_MASTER_PLAN.md`.
- **Commits:** `16730b4270501ef506316b9dcc3c69e685b5d299` (view); `f0e997b002da01985556ee52a056f198217c241d` (styles); `0d7e27984608911dd091ce634c8e8615b19ef870` (browser coverage); `f1e324df2bbaa725594e029ff76a6f8fa7b99de6` (source contract). Documentation commits follow.
- **Interpretation:** These quick views are not a complete Errors console or real-time alerting service. They cover Laravel operation telemetry only. Direct Android/browser Supabase and Storage calls, external Auth logs, and generic application exceptions remain outside this source. An empty result does not prove that no errors occurred.
- **Validation:** Source files were re-fetched and inspected. The new exact-head workflows must be checked after documentation commits; no local TypeScript/Playwright execution is claimed.
- **Safety:** No backend schema/RPC/grant/RLS changes, production database writes, provider settings, secrets, or deployments.
- **Next:** Validate the combined global security-event and API error views on the final exact PR head, then continue with remaining Admin IPS UI coverage gaps. Keep PR #370 open and unmerged until checks and human acceptance/review gates pass.


## 2026-11-30 — Hosted denied-action telemetry feasibility checkpoint

- **Repository baseline:** PR #370 (docs/admin-ips-ui-master-plan) was open, unmerged, and mergeable at source head 4daaf996463a62876cf4e6090c29680f95a1d2b3. All seven PR-triggered workflow groups associated with that exact head completed successfully: TACResQ CI, Security, QA, RPC grant contract, Frontend Review, read-only profile verification, and Render live smoke.
- **Read-only hosted log inspection:** the connected TACResQ Supabase project exposed 57 edge-log, 72 PgBouncer-log, and 12 Postgres-log records in the inspected window. Postgres records included two client-backend ERROR entries with SQLSTATE 42501 and one 42883; the remaining records were checkpointer LOG entries and one connection LOG.
- **Attribution boundary:** structured Postgres logs expose a server backend session_id, SQLSTATE, severity, backend type, query ID, and timestamp. This does not establish the Supabase Auth session claim, TACResQ profile actor, or that either permission-denied event was an Admin RPC. No raw query text or bound values were retrieved. Do not ingest or label these events as Admin denials.
- **Audit sink state:** read-only SQL confirmed public.api_operation_logs contains zero rows total and zero rows in the preceding seven days; latest event timestamp is null. The integrated API-operation feed therefore has no persisted live rows to display at this snapshot. This is a telemetry delivery/configuration gap, not proof that the table or UI is broken.
- **Migration boundary:** hosted migration ledger latest version is 20261125030354. PR #370 contains later migrations through 20261129140000; those migrations remain branch-only and are not hosted. No migration was applied.
- **Documentation:** docs/security/trusted-denied-action-evidence-review.md now records the live log-source feasibility findings and explicitly rejects classifying unattributed SQLSTATE records as privileged Admin denials. Commit: c709add7b3a9441ec5c8350c04a62bec9f2278b9.
- **Safety:** all Supabase queries were read-only. No database writes, migration applications, Auth setting changes, secrets, Render configuration, or deployments were performed.
- **Next action:** inspect Render application logs for audit-writer configuration/transport warnings without reading or exposing environment-variable values. Determine whether the server-only audit sink is configured and whether writes are being skipped or failing. Only then plan the safe operational correction; keep SOS/dispatch fail-open and do not add client-reported denial logging.
- **Validation:** the seven successful workflow groups above validate source head 4daaf996, not the new documentation commit. Recheck CI on the latest branch head before reporting the documentation checkpoint as validated.


## 2026-11-30 — Render audit-writer log check

- Queried TACResQ Render application logs read-only for 2026-11-29 01:45 UTC through 2026-11-30 01:53 UTC. No log entries matched the text `audit`; no application records were labelled warning or error. The visible stream was mainly PHP development-server connection lifecycle messages.
- This does not establish whether the server-only Supabase secret is configured: Render service metadata does not expose environment-variable presence/value, and the absence of warnings may also mean the logger was not invoked. No environment-variable values or secrets were read.
- Updated docs/security/trusted-denied-action-evidence-review.md with this evidence. Commit: ac0e0fa6c30dbb573339d86242d21a62d52ef5cf.
- No production configuration or deployment was changed. Next safe step is a boolean-only configuration check or controlled synthetic server-side audit write, subject to an explicitly approved operational path; do not expose secret values or alter the service configuration implicitly.
- CI validation is pending for the documentation commits after source head 4daaf996.


## 2026-11-30 — Audit-writer configuration visibility implementation

- Updated `ApiOperationAuditLogger` so a missing Supabase URL or server-only key emits one sanitized warning per PHP process/worker. The warning includes only boolean configuration-presence flags; it never logs the key, URL, request body, or provider response. The logger remains fail-open and still returns without blocking the business operation.
- Extended `tacru:dependency-health`: configuration-only mode now reports whether the audit sink URL/server-key configuration is present. Explicit `--live` mode performs one bounded read-only GET against `api_operation_logs?select=id&limit=0` using `SupabaseServerHeaders`. This checks endpoint reachability and SELECT permission only; it does not write a synthetic event or claim INSERT delivery is verified.
- Added a regression test for the read-only probe, server-key header handling, and sanitized output. Existing no-secret live probe test now verifies the audit sink is reported as not configured.
- This is a diagnostic/observability improvement, not proof that production Render has the key configured or that audit INSERTs succeed. A controlled INSERT verification remains intentionally unperformed because it would mutate the live audit table.
- Files changed: `backend/src/app/ApiOperationAuditLogger.php`, `backend/src/routes/console.php`, and `backend/src/tests/Feature/DependencyHealthCommandTest.php`.
- Validation status: source changes committed to PR #370; exact-head CI has not yet been returned. Do not treat the change as validated until the relevant workflow runs complete.
- No production environment variables, database rows, schema, migrations, or deployments were changed.


## 2026-11-30 — WebAuthn factor inventory stale-response protection

- The Admin passkey factor reader now uses a monotonically increasing request generation. Only the newest listFactors response may update factor rows, errors, or loading state; cleanup invalidates pending reads when the component unmounts.
- This prevents an older refresh from overwriting a newer factor inventory and prevents a late Supabase Auth response from updating an abandoned Admin Security view. No factor enrollment, verification, removal, or authorization semantics changed.
- Added source-contract assertions for request-generation checks and unmount invalidation.
- Validation is pending on the new exact PR head; no local TypeScript or browser test is claimed.
- No hosted Supabase Auth settings, factors, secrets, migrations, Render settings, or production data were changed.


## 2026-11-30 — Admin Security provider-error sanitization

- The Admin Security status, authenticator enrollment/verification, factor removal, pending-enrollment cancellation, and global sign-out handlers now route caught Supabase Auth failures through a safe message mapper.
- Only a small allowlist of application-authored guard messages and explicitly mapped provider error codes are rendered. Unknown provider messages fall back to action-specific guidance rather than exposing raw Auth response details in the Admin UI.
- Added source-contract assertions covering every affected error surface and preventing direct `cause.message` rendering from those handlers.
- No authentication behavior, MFA factor state, authorization policy, hosted Auth setting, migration, production data, or deployment changed. Exact-head automated validation is pending.


## 2026-11-30 — Device inventory search request control

- Admin Device Security now separates the typed search text from the applied server query and waits 300 ms after the last keystroke before issuing the protected inventory read. Search changes reset pagination to the first page and the search input has an explicit accessible name.
- Added source-contract coverage for the debounce timer, cleanup, applied query, page reset, and accessible input.
- This is request-volume control only; authorization, RPC filters, device state, and event coverage are unchanged. No production service or data was changed. Exact-head CI is pending.


## 2026-11-30 — Global device-security event feed refresh semantics

- The Security events & alerts panel now returns to the newest page when an operator refreshes from an older page. When already on page one, refresh performs a fresh protected read directly; retry uses the same behavior.
- Added source-contract coverage for both refresh paths. This prevents a successful refresh from leaving the operator looking at an older offset while newer events remain on page one.
- No event data, RPC, database, authorization, or production configuration changed. Exact-head CI is pending.


## 2026-11-30 — Admin device-history pagination serialization

- Added a synchronous in-flight guard around the Security Center's per-device "load older" history request. This closes the short interval before React commits its loading-state update, preventing rapid repeated activation from launching duplicate requests for the same page.
- Closing the history view releases the guard and invalidates the prior request generation, so a late response cannot affect a subsequently opened device history.
- Added source-contract assertions for the guard, request-generation check, and close behavior. Exact-head CI is pending; no local test run is claimed.
- No event records, RPC definitions, authorization rules, migrations, hosted Supabase settings, or production data were changed.


## 2026-11-30 — Device-history switch while pagination is pending

- Follow-up review found that opening a different device's history while the previous device's older-page request was still pending could leave the synchronous pagination lock held: the old request correctly became stale, so its finally block would not release the lock, but the new history view had not reset it.
- Device selection now releases the prior pagination lock while incrementing the history request generation. The old response remains invalidated and the newly selected device can load older events normally.
- Added a regression source-contract assertion for lock reset ordering on device switch. Automated validation is pending on the current branch head.
- No database/event state, RPC, authorization rule, or hosted environment changed.


## 2026-11-30 — Admin Auth session inventory error privacy

- The read-only Auth session inventory previously rendered arbitrary exception messages from Supabase Auth/PostgREST directly in the Admin account details view. Provider errors can expose internal schema, policy, or service details and are not suitable user-facing diagnostics.
- Replaced raw exception rendering with a stable, actionable access/connection/retry message. Request-generation handling remains unchanged, and the UI still distinguishes an error from a verified empty result.
- Added a source-contract assertion that the safe message is present and raw exception-message rendering is absent.
- This is UI error-surface hardening only; no RPC, migration, session validity semantics, or production configuration changed. Exact-head CI is pending.


## 2026-11-30 — Admin Auth session pagination serialization

- Added a synchronous in-flight guard to the read-only Auth session inventory. Rapid Next/Previous clicks can no longer enqueue duplicate cursor requests during the render interval before React updates `loading`.
- The guard is released only by the current request generation; collapsing the inventory invalidates the outstanding request and releases the guard so reopening can start cleanly.
- Added source-contract assertions for the lock, navigation guards, and collapse reset. No session records are modified and no revocation action is introduced.
- Together with the safe error-message change above, this is frontend hardening only. Exact-head CI remains pending; no hosted configuration or database changes were made.

## 2026-11-30 — Distinct local Laravel actor attribution for API audit events

- Authenticated Laravel/Sanctum API operations now capture the verified request user's numeric local `users.id` into the dedicated `actor_local_user_id` field on `api_operation_logs`.
- Added a Supabase migration and index for this distinct identity. The value is deliberately not written into `actor_auth_user_id` (a Supabase Auth UUID) or `auth_session_id` (a verified Supabase Auth session UUID). Local Sanctum token IDs are not misrepresented as Auth session IDs.
- Extended the Laravel feature contract and SQL migration contract to verify actor attribution for logout, logout-all, and password-change events while public login/registration events remain unattributed.
- This improves actor correlation for the Laravel/Sanctum provider only. It does not solve identity correlation for browser Supabase operations, direct PostgREST denials, or Supabase Auth session IDs. Migration is branch-only and has not been applied to hosted Supabase. Exact-head CI and clean replay are pending.
- No production data, secrets, deployment, or account state changed.

### Admin investigation feed projection

- The MFA-protected investigation RPC now projects the local Laravel account as a distinct actor label (for example, `Laravel local account #701`) and includes `actor_local_user_id` in the event's bounded technical details. It does not place that number in the Supabase profile actor filter or Auth UUID fields.
- Added a source-contract assertion for the new protected projection. The migration is branch-only; the existing feed reader's MFA/AAL2 gate and grants are retained.


## 2026-11-30 — WebAuthn inventory refresh fail-closed behavior

- Review found that the Admin passkey factor loader retained its previous successful factor array while a new read was in flight and after the new read failed. The UI displayed an error, but the stale factor rows could still be rendered as if they were current and leave factor actions available.
- The loader now clears the prior factor snapshot and any pending factor-removal confirmation/code before each provider refresh. If the current read fails, the factor list and removal confirmation remain empty; the operator must obtain a fresh successful inventory before acting on a factor.
- The existing request-generation guard still ensures only the latest response can update the view and that post-unmount responses are ignored.
- Added source-contract assertions for clearing the inventory and pending removal state before the request and on failure.
- This is fail-closed UI behavior only. It does not change Supabase Auth factor state, TOTP/WebAuthn policy, hosted settings, database schema, secrets, or deployments. Exact-head CI and the Admin browser suite must validate the change.

## 2026-11-30 — WebAuthn action serialization

- Follow-up review found that the WebAuthn registration, step-up, and factor-removal handlers relied on React state (registering / busyId) to prevent duplicate actions. Those updates are asynchronous, leaving a short interval where rapid repeated activation could enter the same security operation twice.
- Added a shared synchronous in-flight ref. Registration, step-up authentication, and factor removal acquire it before awaiting provider operations and release it in finally; the removal prompt also refuses to open while another factor action is active.
- Added source-contract assertions for acquisition/release and all three action paths.
- This prevents duplicate client-side ceremonies but does not replace server-side MFA/WebAuthn checks or make experimental hosted WebAuthn available. Exact-head CI and browser tests remain required. No Auth factor, hosted setting, database, secret, or deployment was changed.

## 2026-11-30 — Preserve authenticated local actor during Auth audit writes

- The exact-head Laravel/dashboard integration run exposed two failures in `LaravelAuthOperationAuditTest`: logout and password-change audit payloads did not carry the expected local actor ID after the route's credential/token mutation sequence.
- The audit logger now accepts an explicit, validated local actor ID override. Authenticated logout, logout-all, and password-change routes capture the local account ID from the authenticated request and pass it into the writer; the numeric ID remains in `actor_local_user_id`, never in Supabase Auth UUID/session fields.
- The fix is covered by the existing feature assertions for logout, logout-all, successful and rejected password changes, and malformed authenticated password-change requests. The first failing run had 219 passing tests and 2 failures; the new commit's full CI is running and must confirm the correction.
- No schema, hosted migration, account, token, secret, production data, or deployment was changed.

## 2026-11-30 — Attribute suspended-account denial events to local actor

- The Laravel `account.active` middleware already emitted a metadata-only denial event when a valid Sanctum token belonged to a suspended local account, but it omitted the actor identifier even though the middleware had the authenticated local user.
- The middleware now passes that verified numeric `users.id` to the audit writer's dedicated `actor_local_user_id` field. The feature test asserts the expected local actor while continuing to require null Supabase Auth UUID/session fields and omission of email, password, token, and raw user-id payload fields.
- The denial remains enforced independently of telemetry delivery; no emergency path is made dependent on the audit sink.
- No schema, hosted migration, production data, secret, token state, or deployment changed.

## 2026-11-30 — Assert local actor attribution for Admin step-up events

- Expanded the Laravel Admin reauthentication feature contract to assert that successful, malformed, invalid-TOTP, and rate-limited step-up events carry the authenticated local Admin ID in `actor_local_user_id` while keeping Supabase Auth UUID and session fields null.
- This verifies the logger's existing request-authenticated local actor extraction for the step-up middleware; no client-supplied identity is accepted and no new identity mapping is introduced.
- No runtime behavior, schema, hosted configuration, production data, or deployment changed.

## 2026-11-30 — Admin device revocation request serialization

- Review found that the device-revocation confirmation handler relied on React's `busyId` state to prevent repeated activation. Because state updates are asynchronous, rapid clicks could enter the same privileged RPC more than once before the disabled state rendered.
- Added a synchronous `useRef` lock acquired before the revocation RPC and released in `finally` for both success and failure paths. Existing reason validation, server-side authorization, audit reason, and explicit session-termination limitation are unchanged.
- Added a source-contract assertion that the lock is acquired before the RPC and always released after the attempt.
- This prevents duplicate client requests; it does not replace database-side authorization or make the RPC idempotent. Exact-head CI remains the validation gate. No production database, hosted settings, secrets, or deployment changed.


## 2026-11-30 — Render audit-writer follow-up (read-only)

- Queried the TACResQ Render web service application logs for 2026-11-29 00:00 UTC through 2026-11-30 11:30 UTC. The `audit` text filter returned zero records; the warning/error severity filter also returned zero records.
- Confirmed service metadata still points to `main` with automatic deployment on commit. PR #370 is not deployed to this service.
- Render service metadata does not expose environment-variable presence or values. The empty filtered logs do not prove the audit secret is missing, present, or that writes are delivered.
- Recorded the bounded evidence and safe next step in `docs/security/trusted-denied-action-evidence-review.md`: use an approved boolean-only configuration check or a separately approved controlled synthetic write; do not alter production settings or deploy as a diagnostic shortcut.
- No production configuration, secret, database, data, or deployment was changed.


## 2026-11-30 — API operation audit sink diagnostic regression test

- Added a focused Laravel feature test proving that missing Supabase server-key configuration emits exactly one sanitized process-local warning (boolean presence flags only) and performs no HTTP write.
- The test resets the logger's process-local warning guard before/after execution to avoid order-dependent test behavior.
- This verifies the fail-open missing-configuration diagnostic in code; it does not establish Render secret presence or live audit delivery.
- No production configuration, secret, database, or deployment changed.


## 2026-11-30 — audit sink configuration edge-case coverage

- Added a second Laravel feature test for the complementary missing-URL case (server key present), asserting one warning with boolean-only fields and zero HTTP requests.
- Corrected and rechecked the fully qualified ReflectionProperty reference in both tests.
- CI for the preceding head was still running when this extension was made; the new test is awaiting exact-head CI validation.


## 2026-11-30 — Audit-sink read-denial regression coverage

- Added `DependencyHealthCommandTest::test_live_mode_reports_audit_sink_read_denial_without_leaking_provider_details_or_writing`.
- Synthetic Auth and fixed-result database health probes return healthy while the audit-table GET returns HTTP 403. The test asserts the audit sink is `unavailable`, the scope remains explicit that INSERT delivery is unverified, and provider response details plus both publishable/server keys are absent from output.
- The test verifies the only audit-table operation is the bounded read-only GET and rejects POST/PATCH/PUT/DELETE requests.
- Commit: `66eb9dd548cb253590010cc8762148c55924c7af`.
- **Validation:** source and test added; execution is pending exact-head CI. No local Laravel test runner was available through the GitHub connector. No hosted Supabase, Render, secret, grant, migration, or deployment was changed.


## 2026-11-30 — Admin device-revocation dialog keyboard accessibility

- The privileged device-revocation confirmation previously exposed an ARIA modal role but did not manage keyboard focus. Keyboard users could tab into controls behind the modal, and Escape did not close a pending confirmation.
- The dialog now moves focus into its first available control, traps Tab/Shift+Tab within its focusable controls, closes on Escape only while no revocation RPC is in flight, and restores focus to the device action that opened it.
- Added an accessible description association and regression assertions in the Admin device-security source contract.
- Extended the real Chromium Admin browser exercise to verify initial focus, Escape dismissal and focus restoration, and both ends of the modal's keyboard focus loop before confirming the mocked protected revocation.
- Implementation commit: `b04ce6d349811c115a1caeb6ca4bed8ba0cacb32`; source-contract commit: `08796e36a7f8ee2919254e652aeadcd67f5ca23b`; browser regression commit: `dc387c97531ed8d4b52af4a3a411db1aad559651`.
- **Validation:** source and browser tests are committed but have not yet run on the exact current head. Do not claim keyboard acceptance until the Playwright Chromium check passes.
- No RPC, migration, authorization rule, database, Auth factor, device/session state, production secret, hosted setting, Render deployment, or Android operational flow changed. Requester SOS and emergency dispatch remain unaffected.


## 2026-11-30 — Exact-head CI fixes for Admin dialog and Supabase CLI 3.4

- The first validation of the keyboard-accessibility change found a TypeScript narrowing error inside the dialog's document-level key handler. The effect now captures an explicitly non-null `activeDialog` element and uses it consistently; the source contract was updated to assert the narrowed reference.
- The same run exposed a CI compatibility issue: pinned Supabase CLI 3.4.0 creates `supabase/config.jsonc`, while the disposable local-stack setup assumed `config.toml`. CI now converts only the generated disposable config to TOML using the documented CLI conversion command before applying its isolated database-port override.
- The migration replay failure was therefore a config-format assumption, not evidence of a production migration defect. The failed run stopped before local stack startup or migration replay.
- The stress-smoke failure was a consequence of the Admin portal TypeScript build error; its Docker build did not reach application startup.
- Commits: `30e333788dc57ac2ae65b70034df5ad4b5fd1c82` (TypeScript narrowing), `f107fe9f3a2b4a920dca9d37feee64792971baa0` (CLI JSONC compatibility), and `9e6299529be1f4099699150cd0612663b5690487` (source-contract alignment).
- **Validation:** the fixes are committed; new exact-head CI is required before these checks can be called passed.
- No hosted Supabase config, database, migration ledger, secret, Render setting, production deployment, or data was changed.


## 2026-11-30 — Admin device-event trace correlation

- Added a follow-up migration that extends the existing AAL2/TOTP- and bound-session-protected device-event reader with a nullable, format-validated W3C trace ID.
- The Admin Security Center now displays the request trace beside each global device-security event so operators can search the same trace in the protected investigation feed. Missing trace context is shown as unavailable rather than fabricated.
- The web response validator rejects malformed trace identifiers. Browser fixtures and source contracts cover the valid trace rendering and the migration's authorization boundary.
- Trace IDs remain request-correlation metadata only; they are not identity, session proof, authorization, or evidence of compromise.
- The browser test's keyboard focus-loop assertion was also corrected to send keys through the page keyboard rather than re-focusing the dialog locator before each keypress.
- This migration is staged in PR #370 only. No hosted Supabase schema/data, Render configuration, or production deployment was changed. Exact-head CI must pass before this change is considered validated.


## 2026-11-30 — Migration inventory regression repaired

- Exact-head CI caught that the new Admin device trace-correlation migration had not yet been classified in the repository's explicit pending/unapplied migration inventory.
- Added `20261130120000_admin_device_security_trace_correlation.sql` to both the reviewed pending set and the forward-migration set in `tools/test_migration_history_alignment.py`.
- This is a repository classification only. It does not assert that the migration is applied to hosted Supabase and does not authorize deployment.
- Fix committed as `c9f0aaff4b88122690df903deb2840e5a5e0ee0f`. The failed source-check run belongs to the previous PR head; a fresh exact-head run is required.


- Follow-up exact-head source checks found a test assertion targeting the Admin React component text instead of the Supabase client file where the response type and runtime validator are declared. Corrected the assertion target to `supabase`; this is a test-only fix, not a production-code change. Commit: `8163d9a6bbe0e56cf529349ded1c7a76a6f30ebf`. Fresh CI is required.


## 2026-11-30 — Admin FCM delivery investigation implementation

- Added repository-only migration `20261130150000_admin_fcm_delivery_investigation.sql`, extending the existing TOTP/AAL2-protected, bounded Admin investigation reader with a minimized `fcm_delivery_attempts` projection.
- Added the FCM delivery source to the web investigation type contract and source selector; added a **Push delivery** quick view.
- Exposed recipient profile and notification reference, attempt count, status, last-attempt/update timestamp, next retry time, and sanitized error code. Added separate **Push delivery** and **Push failures** quick views; failed, permanently failed, and invalid-token ledger rows normalize to a searchable failure event while preserving the exact status in details. Device tokens and provider payloads remain server-only.
- Updated the Admin Security coverage inventory, Admin page implementation plan, and operator guide. Explicitly distinguishes provider acceptance from handset receipt/display/acknowledgement and does not claim Render worker scheduling or physical-device delivery is verified.
- Classified the new migration in both the pending and unapplied-forward migration inventories.
- Commits: `b5a16932804c55f8fc07c0648913ede2396eaca6` (migration), `3a88f6d37bf55e0d8c89e8b527c5ddcc94dbaafa` (migration inventory), `aa9bdb3493b5913b6d3be13026ac7674680533f6` (web types), `91b7eb760286a40fc62752c27d83be3fcf8be2c5` (Activity Log UI), `083e197e82367d9c098ea91fa3a4888a9f5caead` (category label), `3d8da4bed6139ddef3238e56cd1dbae489747a30` (Security status), `a3c3329e7c0aef342756fc2d24f63d7fd3cbe764` (feature plan), and `fcf228ff5bdca379d0ed842552bdd4412ab57cda` (operator guide).
- **Testing intentionally not run**, per user request. Migration replay, frontend type/build, and runtime behavior remain unverified. The migration is staged in PR #370 only; no production Supabase or Render change was made.

- Follow-up quick-view commits: `db334f4c2e0f2fc39c4dd6299085626ad78bdf42` (normalized delivery failure event projection) and `630d4b67a02bf3ebbc8af9e485c87a564eeae341` (Push failures UI filter).


## 2026-11-30 — Trusted Laravel role-denial capture

- Updated the shared Laravel API role-gate helper to write `authorization.role_denied` through the existing server-side `ApiOperationAuditLogger` before returning 403. The event carries the authenticated local Laravel account ID through the distinct `actor_local_user_id` field; it does not accept browser-supplied denial reports or log request bodies/secrets.
- Added Activity Log → **Role denials** quick view scoped to the Laravel API-operation source.
- Updated the Security coverage inventory and denied-action evidence review to distinguish this implemented Laravel slice from incomplete direct Supabase/PostgREST and privileged-RPC denial coverage.
- Existing Laravel re-authentication and suspended-account rejection events remain part of the same best-effort feed. Audit-sink live delivery is still not verified.
- Commits: `f31983ba4d646da811b8fc30de09afd32d7cef5e` (role-gate capture), `e18778917dadcd80fafe026345c87e85d16911d8` (logger class reference correction), `bd82b7c524f6c32c52af6e8289f25cdc6af0a05d` (Activity Log filter), `6540dbd53df7eb24e743b2e14e801963fb5bdb87` (Security coverage), and the documentation commits recorded in Git history.
- **Testing intentionally not run**, per user request. PHP syntax, API behavior, audit delivery, and exact-head CI remain unverified. No production Supabase/Render change was made.


## 2026-11-30 — Corrected Activity Log coverage disclosures

- Corrected `backend/web/src/pages/AuditLogsPage.tsx`: the page had eleven source labels but its coverage panel still claimed ten readers and incorrectly said FCM attempts were excluded. It now reports eleven readers, describes the server-side FCM delivery ledger, and distinguishes Laravel role-gate denials from still-incomplete direct Supabase/PostgREST permission-denial coverage.
- Updated the Activity Log's “Not yet covered” section so it no longer implies Laravel role denials are missing; it explicitly scopes the remaining gap to direct Supabase/PostgREST RPC/table/Storage denials and incomplete direct-client activity coverage.
- Updated `docs/admin-portal-operator-guide.md` to match the current implementation: eleven readers, best-effort Laravel role/re-auth/suspension rejection events, FCM attempt visibility, and the remaining hosted/direct-client coverage limits.
- Commits: `350d225bb60acf46cc1bedbf54a53ffa5012826e` (Activity Log coverage correction) and `6a092641c8b025e06de97c90f5f01fe8492801eb` (operator guide).
- **Testing intentionally not run**, per user request. These are source/documentation corrections only; runtime behavior and audit sink delivery remain unverified. No production Supabase or Render state was changed.


## 2026-11-30 — Activity Log filtered-page CSV export

- Added **Export this page** to the Admin Activity Log. It exports the currently loaded, filter-scoped page (maximum 25 events) with event reference, UTC timestamp, source, category, event type, actor, target, incident reference, and summary.
- Export deliberately omits expanded technical-detail payloads and the separately paginated account-lifecycle list. The UI states the page-only boundary; operators can use filters and pagination to export additional pages. This is not represented as a complete audit archive or legal data-subject export.
- CSV cells are quoted and spreadsheet formula-prefixed text is neutralized. The export is generated locally from the already-authorized visible page; it adds no backend endpoint, privilege, or database access.
- Commits: `646672838f535f387dce409ddcb7816f4725c86b` (export action), `2232cfcdca8425f20c5fe80df18ad22dac7bfc06` and `f43fb85c6ce11db2fdfe723de1c161fff7a5d10b` (escaping/markup corrections), and `cccf8a23a8888eaebaf7c0e86aceae9c312a9a8a` (operator guidance).
- **Testing intentionally not run**, per user request. Browser download behavior and frontend compilation remain unverified. No production Supabase or Render state was changed.


## 2026-11-30 — Full filtered Activity Log CSV export

- Extended the Activity Log with **Export all matches**, using the existing TOTP/AAL2-protected investigation RPC and the exact current search/category/source/date/actor/target/incident filters.
- Export retrieves all matching pages up to 2,000 events. It refuses larger result sets rather than silently truncating; checks the reported total on every page; and cancels if the total changes or the collected row count is incomplete. The existing page-only export remains available.
- CSV output remains limited to the allowlisted event columns and excludes expanded technical details and the separate account-lifecycle list. The export is explicitly documented as best-effort pagination, not an immutable audit archive or personal-data export; concurrent record changes can still affect offset pagination even if the count remains unchanged.
- Updated `docs/admin-portal-operator-guide.md` with the export boundaries and operator guidance.
- Commits: `307494418d2b381591c236ef7b6323940a73713f` (filtered all-matches export) and `9ba459eb9384183d10bbf9d97316cd7637fdd51e` (operator guide).
- **Testing intentionally not run**, per user request. Frontend compilation, RPC page behavior, and browser download remain unverified. No production Supabase or Render state was changed.


- Follow-up refinement: renamed the shared CSV output to a neutral `tacresq-activity-log-YYYY-MM-DD.csv` filename so both page-only and all-matches exports are accurately named. Commit: `071bfb544ad9fdff993d510c99459247b6f42f29`.


## 2026-11-30 — Protected operator recovery evidence register

- Implemented repository-only migration `supabase/migrations/20261130170000_admin_recovery_evidence_register.sql`: append-only `admin_recovery_evidence` table, strict event/provider allowlists, optional SHA-256 validation (required for checksum-verified events), actor identity derived from `auth.uid()`, TOTP/AAL2 guard, bounded read RPC, and no direct table grants or update/delete API.
- Added typed Admin RPC client and validation in `backend/web/src/lib/supabase.ts`; added `AdminRecoveryEvidence.tsx` and responsive CSS; mounted it in Data & continuity → Backup & recovery.
- Admin can record backup-created, checksum-verified, restore-drill-passed/failed, and recovery-configuration-reviewed events, then browse a provider-filtered paginated history. Evidence references and notes warn against credentials, signed URLs, personal data, and incident details.
- Updated AdminConsole status copy, operator guide, Admin feature implementation plan, and master functionality plan. The UI and docs explicitly distinguish operator attestations from provider-verified backup existence, artifact integrity, backup freshness, off-site copies, and restore success.
- Commits: `406bc0c85d371ca5ce7a72d0af82260b4d88a07c` (migration), `7d3ba0cb3360efd4c810650870bf33c4c2aacf0a` (migration inventory), `24f4ab2de5a4ceead6139cbac0243bbe6ec9f97a` (typed RPC client), `1f65484a48128d1225ef1136af340bb92437424c` (UI), `089d8774684e949a7d6d23ffc2dc319ad3c45fa9` (styles), `8a4999bf2111ddea4ccb3dd7594f658f94d67325` (integration), `caa2e8272b42ad01ffd721374f663f410b7e19ad` (operator guide), `d3fa4fb3d81b4a33efcfc493047153f56af68448` (feature plan), `8f14cb9889b65cb0bc6f9af4f2f368118f5abfeb` (UI wording), `a0fa1f7d75f7f569552b51974b12baf258965690` (form state), and `77cf1d276afb0f9e19fe156fb0bb426bf60d7db3` (master plan).
- **Testing intentionally not run**, per user request. Migration application, RLS/role behavior, RPC schema-cache visibility, UI compilation, and browser workflow remain unverified. No production Supabase or Render state was changed.

- Follow-up hardening: the typed RPC client now validates the server-returned inserted evidence ID, event type, provider, reference, digest, actor profile, and creation timestamp before reporting a successful save. Commit: `e2edb605e6d24f815478033b5b4edd9619a43526`.


## 2026-11-30 — Recovery evidence immutability hardening

- Updated the staged recovery-evidence migration so actor-profile deletion is RESTRICTed instead of silently nulling the actor reference in historical evidence.
- Added a table-level BEFORE UPDATE OR DELETE trigger that rejects mutations with SQLSTATE 55000. Direct table grants remain revoked; the existing Admin MFA/TOTP-protected insert/read RPC contract is unchanged.
- Added the implementation rationale and limitations to master-plan Section 85. This is database-enforced append-only behavior while the trigger is enabled, not cryptographic tamper evidence against a database owner capable of altering schema/trigger state.
- Migration is staged in PR #370 only. No tests/CI were run per user request; no production Supabase or Render state was changed.
- Commits: `8ad415314f552ac3fa18141c99a647b5dea859d3` (migration), `c1d4cf5978e3121fb551fcc304e3c28ff3007fd2` (master plan).


## 2026-11-30 — Recovery evidence secret-bearing URL guard

- Added database CHECK constraints and RPC validation to reject HTTP(S) URLs in recovery evidence references and notes.
- Added matching browser-form validation. Operators must enter approved non-secret references rather than signed links or URLs that may contain credentials.
- Existing evidence rows are not modified. Migration is staged in PR #370 only; no tests/CI or production changes.
- Commits: `f6f1add993cbd5f4986da8a9c9875b9bbdbb2e73` (database), `29965c0deb7ffe8a1b12e129b695d6382c64e401` (form).


## 2026-11-30 — Recovery evidence response validation

- Hardened `getAdminRecoveryEvidencePage` to reject duplicate evidence IDs, malformed/oversized references, control characters, HTTP(S) links in references or notes, invalid event/provider values, malformed SHA-256 values, checksum-verified records without a digest, oversized operator notes/actor labels, and timestamps outside the server-observation window.
- This is defense-in-depth at the Admin client boundary; the protected RPC and staged database constraints remain authoritative. It does not prove provider backup existence, artifact-byte integrity, or successful restore.
- Commit: `db53567d60612f4ce36781e3f4d401d30884650e` (client validation), `9b703e40ad88202ce31c52e32c500334cb1c663c` (master plan).
- **Testing intentionally not run**, per user request. TypeScript compilation, browser behavior, and live RPC compatibility remain unverified. No hosted Supabase or Render state was changed.

- Follow-up: the insert client now verifies the returned note and observation timestamp against the submitted values and requires a positive actor profile ID before treating the RPC response as a confirmed save. Commit: `76e0be7a5279b875647f78b62da3bcccb56d68c8`. This remains untested; no production state was changed.

- Follow-up recovery-history hardening: the Admin client now rejects pages that violate the RPC's descending creation-time/ID ordering contract, as well as non-normalized notes/actor labels and pre-2000 timestamps. Commit: `90d9f474c6afd0547f737a2839e11e3ee5db41e5`. No tests/builds were run and no production state changed.


## 2026-11-30 — Device-security timeline consistency

- Hardened the Admin device inventory RPC response validator to enforce newest-first registration ordering, deterministic UUID tie-breaks, and the server observation-time boundary.
- Hardened device-security event history validation to enforce newest-first event ordering with descending event-ID tie-breaks, reject future-dated rows, and enforce the selected device filter.
- Hardened older-history pagination to reject cross-page overlap/reversal and inconsistent counts rather than silently merging a discontinuous timeline.
- Commits: `be943ca80efefb25c860c17ef2a810885c344d6f` (typed response validation), `3bc8136460a8acebf59d0f2eaba1b1746a5bcafd` (pagination boundary).
- **Testing intentionally not run**, per request. TypeScript compilation, RPC compatibility, and browser behavior remain unverified. No production Supabase or Render state was changed.


## 2026-11-30 — Recovery evidence input hygiene

- Corrected the evidence-reference control-character guard to reject ASCII control bytes and DEL.
- Added the same control-character rejection to operator notes, in addition to the existing length and HTTP(S)-URL restrictions.
- Commit: `89803235e6da07b7c6b10b0dbf01f7da998017d9`.
- **Testing intentionally not run**, per request. Browser validation and database compatibility remain unverified; no production state changed.


## 2026-11-30 — Role-change stale lifecycle guard

- User Management now revalidates both the target account role and account status immediately before a role change.
- If the target account's lifecycle status changed while the confirmation dialog was open, the pending role mutation is abandoned, its reason is cleared, and the directory is refreshed for explicit review.
- Commit: `ff9a30bab41db39df2d64dc7158fd472abf9dbe1`.
- **Testing intentionally not run**, per request. UI and RPC behavior remain unverified; no production state changed.


## 2026-11-30 — Attachment inventory and recovery evidence safeguards

- Updated the read-only incident-chat attachment inventory to emit a row when the bucket is missing, with an explicit `bucket_exists` indicator; an absent bucket is no longer confused with an empty bucket.
- Added staged migration `20261130220000_admin_recovery_evidence_note_controls.sql`: a `NOT VALID` CHECK constraint rejects control characters in new/updated evidence notes without rewriting historical attestations.
- Commits: `225f94bdd816b60e7849fe0bfbee88b221d0cea5` (inventory output) and `048841143f5163cbe3abde5283296d3b2347ca97` (database constraint).
- **Testing intentionally not run**, per request. SQL execution and hosted Storage state remain unverified. No production migration or Storage operation was performed.


## 2026-11-30 — Recovery evidence response validator correction

- Corrected the response-side printable-character guard to reject ASCII controls and DEL without treating ordinary letters/digits as control escapes.
- Corrected HTTP(S) URL regex escaping in the recovery evidence response validator.
- Applied the same control-character guard to returned administrator labels, in addition to references and notes.
- Commits: `57866b8fe83560a1918997a55d89d08c4f264e2e`, `18398030012316fd97da49bd3b4d3e01a3c5ba76`, and `352164edb55f8ab761c860ee21b2921ce42cc8cc`.
- **Testing intentionally not run**, per request. No runtime verification is claimed.


## 2026-11-30 — Activity Log export overlap protection

- Full matching-event CSV export now rejects duplicate event IDs across page boundaries before downloading, in addition to its existing stable-count and completeness checks.
- This detects common offset-page shifts but does not claim snapshot isolation under concurrent writes.
- Commit: `aa344b8993ac776fb10320d8db5573ff37bdc3f3`.
- **Testing intentionally not run**, per request.


## 2026-11-30 — Recovery evidence actor validation

- The recovery evidence reader now validates `actor_profile_id` as null or a positive safe integer and requires a nonempty, trimmed, bounded, control-free actor label.
- Commit: `de85046365cd975847691989d02e1cced64cf224`.
- **Testing intentionally not run**, per request.


## 2026-11-30 — Protected live attachment inventory

- Added the AAL2/TOTP-protected, read-only aggregate Storage inventory RPC. It returns only bucket settings and aggregate counts; object paths, IDs, signed URLs, message contents, coordinates, and bytes remain private.
- Added strict web response validation and a responsive Admin Attachment safeguards inventory panel with refresh, observation time, bucket visibility, object/reference/reservation metrics, and explicit metadata-only limitations.
- The panel distinguishes a missing bucket from an empty bucket. Upload/download telemetry, byte hashing, backup freshness, and restore verification remain separate unfinished work.
- Staged migration: `20261130230000_admin_attachment_inventory_rpc.sql`.
- **Testing intentionally not run**, per request. Migration compatibility and browser rendering are unverified; no production migration or Storage action was performed.


## 2026-11-30 — Live attachment inventory refinements

- Serialized aggregate byte totals as decimal strings to preserve exact values across the PostgreSQL/JSON/JavaScript boundary.
- Added visible warning-signal breakdowns for path ownership, message/reservation metadata, path shape, size/MIME metadata, and reservation/object inconsistencies.
- Updated Admin help and operator copy to distinguish live aggregate metadata from unqueried RLS policy definitions, upload/download outcomes, byte integrity, backup freshness, and restore verification.
- Commits: `92db9f6d91ed1c1ec3a60b1a6a18d9f2dff4e7d8`, `5152d52ab194b21ce1b522cd87138aa1e4157695`, `c61054d7658371b61d7f614f32e018bc6ecc1262`, `e7eee7700020d5588f21423f8c5c95386b1e4125`.
- **Testing intentionally not run**, per request. No hosted migration was applied.


## 2026-11-30 — Live Storage policy contract visibility

- Extended the protected live attachment inventory to check the reviewed authenticated INSERT/SELECT policy definitions, required active-profile and incident-membership predicates, unexpected permissive client policies, additional buckets, and expected bucket privacy/size/MIME configuration.
- The Admin panel displays the policy-contract result and warning counts without exposing raw policy expressions or object paths.
- This is a catalog-level contract check, not per-object runtime authorization proof.
- Commits: `6e3f123befa2c6fc5e1e9984e3106f0eb953e57d`, `ea9552fac836938497dbe2623890c7b9b1c0df08`, `4f8f01c4ad35eaad134829b72b0c694c8824e3e9`, `20fd3ef90f746ceba97f4b6d81ea772a88d3455b`.
- **Testing intentionally not run**, per request. The migration remains staged and unapplied to production.


## 2026-11-30 — Admin workspace and device-event consistency

- Admin display preferences now synchronize between open Admin tabs. A receiving tab applies another tab's saved density, accessibility, and account-page-size settings only when it has no unsaved edits; otherwise it preserves the local edits and explains the conflict.
- Device-security global and per-device event readers now reject malformed timestamps, duplicate IDs, invalid totals, non-descending event order, and cross-page overlap/reversal. Global pagination retains the prior page boundary so adjacent pages are checked as one continuous newest-first timeline.
- Commits: `5f18dfb2b7ef83bab94f60e820869ddd0d261cb7`, `e7c11097b68285a215ac65bb6d325e1d90710b18`, `4bc701e6b1b60dda9cbba0e5bd3b9d20f1c8ad45`.
- **Testing intentionally not run**, per request. TypeScript compilation, SQL compatibility, and browser behavior remain unverified; no production Supabase or Render state was changed.


## 2026-11-30 — Device timeline and Auth session pagination corrections

- Corrected the device-security event timeline guard to match the database contract: event IDs are positive integers, not strings. The guard now checks numeric IDs and descending numeric tie-breaks.
- Corrected the global device-event pagination continuity check to use the security-event offset rather than the unrelated device-inventory offset.
- Strengthened the Supabase Auth session inventory reader to enforce newest-first ordering across nullable creation timestamps, deterministic descending UUID tie-breaks, and exact agreement between the final row and the server's keyset cursor.
- Commits: `907737354dcf7cc76db19afac8a8de7905e07688`, `15756053aea17fde748fb5b8f149eaefa69b6ba4`, `eec4648c1dbe4402bafa26a5c2a6e2b7e8026639`.
- **Testing intentionally not run**, per request. Runtime compatibility, TypeScript compilation, and hosted RPC behavior remain unverified. No production Supabase or Render state was changed.


---

## 2026-11-30 — Admin device-security event export

- Added full CSV export for the global device-security event stream and per-device verification history.
- Export uses the protected paginated event RPC, a 2,000-row cap, stable count and complete-page checks, cross-page newest-first chronology validation, duplicate-ID rejection, and all-or-nothing file creation.
- CSV cells are quoted and spreadsheet formula prefixes are neutralized. Account email addresses are intentionally excluded.
- The UI states that offset pagination is not a transactionally frozen snapshot; same-count concurrent replacements can still evade client-side detection.
- Changes committed to the existing PR #370. No tests, builds, lint, or CI were run. No production Supabase/Render changes were made.


The export control wiring was subsequently corrected, and a synchronous in-flight guard now prevents rapid double activation from starting duplicate privileged export reads. Follow-up implementation commits: `059d7f9542f74ee22843d9825d08a37a4861448c`, `be6894b9f35a4a60a56ecdcf690cbf418d4dc95d`, `bfd114a5986fc08298638d92310af0b541d9aaef`, and `47ced718d0ea0ff638755f3bbe1ef94a441ed199`. No tests/builds were run.

---

## 2026-11-30 — Trusted Laravel bridge denial-code telemetry

- Extended Supabase bridge audit records for failed Auth `/user` and allowlisted PostgREST RPC responses with a strictly validated machine error code.
- Only provider machine codes are persisted; response messages/details/hints, SQL text, and payloads are not recorded.
- Added a database constraint requiring any local Laravel actor ID stored in `api_operation_logs` to be positive. The Auth session and local actor columns already exist in earlier migrations and were not duplicated.
- Coverage remains Laravel-bridge-only. Direct browser/Android PostgREST authorization denials remain outside this writer.
- No tests, builds, lint, or CI were run; no production migration was applied.


---

## 2026-11-30 — Trusted incident-chat upload telemetry

- Added immutable metadata-only upload event ledger populated by an AFTER INSERT trigger on `storage.objects`, restricted to `incident-chat-attachments`.
- Added protected bounded Admin/TOTP/AAL2 reader and latest-ten event timeline in Attachment safeguards.
- Captures server-side object-row creation, actor UUID when available, metadata size/MIME, bucket, and timestamp. Does not store paths, filenames, message content, coordinates, URLs, or bytes.
- Telemetry begins only after migration deployment; no historical backfill. It does not prove downloads, recipient opens, byte integrity, or backup/restore.
- Migration is staged in PR #370 only; not applied to production. No tests/builds/lint/CI were run.


The Storage trigger is deliberately fail-open: if telemetry persistence fails, the attachment insert continues and a sanitized SQLSTATE warning is emitted. Consequently the event stream is best-effort and cannot be treated as complete without monitoring database warnings. This preserves the emergency chat upload path over telemetry completeness. Commit: `6a20b5d823085fb7a88264ef86738096c2ed6f4a`.

---

## 2026-11-30 — Activity Log Storage upload source

- Added `incident_chat_upload_events` to the protected Admin investigation feed and Activity Log source filter.
- Source details remain minimized: profile label when linked, bucket, declared size/MIME, timestamp; no object paths or bytes.
- Upload telemetry is prospective and fail-open. Download/open telemetry and cryptographic byte integrity remain unfinished.
- Migration staged in PR #370 only; no production changes or tests/builds.


Upload events now also retain the verified JWT `session_id` claim when present, with a dedicated partial index and Admin Activity Log technical-reference correlation. The claim is captured from the Storage request JWT context, never supplied as object metadata. The upload inventory reader validates the session UUID before exposing it. Commits: `9ce0de32192dfc10bacfca26230ef4c8966f3c56`, `9ac9faeb4a7b2e7c8fb3b50c111a2c1db41e3d0b`, `87da0e0b568cd06e7cd0f861f7388a414c8f0cd5`, `05dced0fd3a4cdba49203fcdb9eb7cdf796b0072`, and `4c08bd7f957eb017f16788bfd74d88850234be63`.

## 2026-11-30 — Device registry enforcement disclosure correction

- Corrected the Admin Device Security page to state that registry entries and revocation are administrative records only until Android Keystore enrollment and separately reviewed server-side enforcement are approved and connected to operational client flows.
- Removed wording that could imply bound-session rejection is already active across selected checkpoints. Revoking a registry entry does not terminate Supabase Auth sessions or guarantee rejection of an existing token.
- Explicitly preserves the boundary that device proof must not gate requester SOS or emergency dispatch without a separately reviewed fail-safe recovery design.
- No device enforcement, Auth revocation, production configuration, or emergency workflow was changed. No tests or builds were run, as requested.

## 2026-11-30 — Refreshable Admin Auth-session inventory

- Added a Refresh control to expanded account authentication-session details. It reloads the currently selected keyset page and disables duplicate refresh requests while loading.
- Kept the inventory read-only: no session validity inference, session termination, or device identity claim was added.
- Added responsive action-group styling and documented the point-in-time snapshot semantics in master-plan Section 103.
- Tests/builds/lint/CI were not run, per instruction.

## 2026-11-30 — Align device-security audit coverage disclosures

- Updated all Activity Log coverage descriptions to distinguish repository code paths from deployed and end-to-end device enforcement.
- Explicitly documents that Android Keystore enrollment, hosted deployment, physical-device execution, and complete client-path enforcement remain unverified.
- Clarifies that device registry revocation does not terminate Supabase Auth sessions or guarantee rejection of already-issued tokens. A recorded device-security event is not proof that access was blocked.
- Updated master-plan Section 104. No production controls or emergency workflows were changed. No tests/builds/lint/CI were run.


## 2026-11-30 — Admin account governance history pagination

- Added bounded “Load older events” pagination to the User Management suspension/reactivation history, using the protected lifecycle RPC's existing limit/offset and exact total count.
- Appends only unseen event IDs and invalidates stale history requests when a fresh directory load begins. Offset pagination is still not a transactionally frozen snapshot when new lifecycle events arrive concurrently.
- Expanded the per-account recent-activity merge to fetch ten actor-side and ten target-side candidates before deduplication and selecting the ten newest unique events; this avoids returning fewer than ten when the two result sets overlap.
- No production changes. No tests, builds, lint, or CI were run, as requested.


## 2026-11-30 — Per-account activity timeline pagination

- Added a protected “Load older events” path to expanded account details. Actor-side and target-side investigation queries maintain independent offsets, merge by event ID, and sort the combined timeline newest-first.
- The timeline now reports the number of retrieved events and can continue beyond the initial ten-event preview while the underlying source has more records.
- The UI continues to disclose that the investigation feed is not a complete account history. Its source coverage and offset pagination are not a transactionally frozen snapshot; records can change while pages are being read.
- No production changes. No tests, builds, lint, or CI were run, as requested.


The account timeline also exposes a manual Refresh action while expanded. The initial page retains all unique candidates from both ten-row query pages (rather than discarding candidates after the first ten), so subsequent offset reads do not skip events that were fetched but hidden. Older pages append and deduplicate by event ID.

## 2026-12-01 — Account activity pagination no-progress guard

- Added a no-progress guard to per-account activity pagination. If both independent actor/target pages return zero rows while stale source totals still suggest more history, the UI now stops offering the older-events action and explains that the operator should refresh the timeline.
- Non-empty pages continue advancing their own independent offsets, even when the other source has no rows. This avoids prematurely stopping one source while the other still has results.
- This handles concurrent source changes without pretending offset pagination is a frozen snapshot. No tests, builds, lint, or CI were run, as requested.

## 2026-12-01 — Account lifecycle history pagination correctness

- Separated the lifecycle history source offset from the number of unique event rows displayed. The next offset now advances by the number of rows actually returned, so deduplicating overlapping pages cannot cause the same offset to be requested repeatedly.
- Added a no-progress stop when the source returns an empty page while its total still reports older records, including the initial page. The UI now asks the operator to refresh instead of exposing a non-working pagination control.
- The displayed unique-event count remains distinct from the source offset and total. Concurrent writes can still shift offset pages; no frozen snapshot is claimed.
- No tests, builds, lint, or CI were run, as requested.

## 2026-12-01 — Device-security history pagination safety

- Device-specific verification history now tracks the source offset independently from the number of unique events rendered.
- A source page that returns no rows or overlaps already displayed event IDs stops older-page navigation and tells the operator to reopen the history for a fresh paging position.
- Failed or inconsistent subsequent pages no longer leave a permanently retryable control targeting the same unsafe offset. Reopening the history obtains a new first page.
- Offset pagination remains sensitive to concurrent writes and is not represented as a frozen snapshot. No tests, builds, lint, or CI were run.

## 2026-12-01 — Trusted incident attachment deletion telemetry

- Added staged migration `20261201010000_admin_incident_chat_deletion_telemetry.sql` with an immutable metadata-only ledger for DELETEs from the private `incident-chat-attachments` Storage bucket.
- The Storage trigger records actor Auth UUID and verified session UUID when available, bucket, metadata-declared size/MIME, and server timestamp. It deliberately stores no object path, filename, message content, signed URL, or bytes.
- The trigger is fail-open so telemetry failure does not block emergency attachment cleanup; missing events remain possible and must be monitored from database warnings.
- Added a bounded Admin + AAL2/TOTP RPC and strict frontend response validation. The attachment safeguards panel now displays recent deletion events independently of inventory and upload telemetry.
- This is object-row deletion evidence only. It does not capture downloads, prove byte erasure, establish cryptographic integrity, or provide backup/restore proof. Migration is staged in this PR and has not been applied to production. No tests/builds/lint/CI were run.

## 2026-12-01 — Global device-security event paging guard

- The global device-security event stream now offers a next page only when the current 25-row source page is full and the reported total indicates more rows.
- A short or empty page with a larger total pauses further offset paging and explains that the operator should refresh the stream. This avoids skipping unknown rows or repeatedly requesting a stale offset after concurrent source changes.
- The source remains offset-based and does not provide a transactionally frozen snapshot. No tests, builds, lint, or CI were run.

## 2026-12-01 — Restore-drill evidence quality gate

- Recovery evidence entries for passed or failed restore drills now require a substantive operator note (at least 40 characters) identifying an isolated restore target and the review performed. The submit control reflects the same rule before submission.
- This improves the quality of operator-attested evidence; it does not independently verify the target, artifact, reviewer identity, or restore result.
- Live Supabase organization metadata reports the TACResQ project is currently on the Free plan. Supabase's current backup documentation states that automatic daily database backups are provided on Pro, Team, and Enterprise, while Free projects should regularly export with the CLI and maintain off-site backups. The repo does not yet have an approved encrypted off-site destination or configured Management API access token, so no automated backup workflow is claimed.
- No production changes. No tests, builds, lint, or CI were run.
- Added staged migration `20261201020000_admin_recovery_restore_drill_note_guard.sql` with a database CHECK constraint requiring at least 40 characters plus isolated-target and review context for new passed/failed restore-drill evidence. The constraint is `NOT VALID` to avoid retroactively rejecting historical evidence while still enforcing new writes.

## 2026-12-01 — Activity Log export disclosure and recovery evidence paging

- Corrected the Activity Log export footnote to distinguish the current-page CSV action from the all-matching-events export (capped at 2,000), and removed literal escaped newline characters that were leaking into the rendered page. The cap now renders as a live value.
- Recovery evidence pagination now pauses when a short source page conflicts with its reported total, disables the Next action, and tells the operator to refresh rather than continuing through potentially missing records.
- These are client-side correctness safeguards for offset-based reads; they do not create a frozen snapshot. No tests, builds, lint, or CI were run.

## 2026-12-01 — PostgreSQL-only encrypted backup automation

- Added `.github/workflows/postgres-database-backup.yml`: daily at 02:00 Philippines time plus manual dispatch; no pull-request trigger; GitHub-hosted Ubuntu 24.04 runner; Supabase CLI 3.3.0 pinned; read-only repository permission.
- Added `tools/backup_supabase_postgres.sh`: validates the TACResQ Session pooler URL/project identity, exports schema, row data, and custom roles, creates the existing SHA-256 manifest, archives and age-encrypts the result, uploads it to a private S3-compatible destination, then downloads the ciphertext and verifies its byte count and SHA-256.
- Added a database-only runbook and updated the Admin Recovery & Continuity database card to show the actual staged/setup-required state.
- The workflow requires GitHub Actions secrets `SUPABASE_DB_URL`, `BACKUP_AGE_RECIPIENT`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY`, and variables `S3_ENDPOINT_URL`, `S3_BUCKET`, `S3_REGION` (optional `S3_PREFIX`). These are not configured by this repository edit. The first successful workflow run has not occurred; do not claim active backups yet.
- Supabase CLI excludes managed `auth`, `storage`, and extension schemas. This job covers user-managed PostgreSQL schema, rows, and custom roles only; it does not export Auth identities/MFA, Storage metadata/object bytes, Render files, or attachments.
- The job never deletes old objects. Destination retention/lifecycle remains an owner-controlled bucket setting. No backup was run and no secrets were read or configured. No tests/builds/lint/CI were run.

## 2026-12-01 — PostgreSQL backup runner hardening

- Tightened `tools/backup_supabase_postgres.sh`: the runner now preflights Docker (required by the Supabase CLI's containerized `db dump`), requires the TACResQ Session pooler URL to explicitly use TLS (`sslmode=require`, `verify-ca`, or `verify-full`), and rejects an empty encrypted archive before upload.
- Updated the database-only runbook with the Docker and TLS prerequisites.
- Supabase's current CLI documentation confirms `db dump --remote=<connection URL>`, schema/data/role exports, and Docker-backed pg_dump behavior. See [CLI reference](https://supabase.com/docs/reference/cli/global-flags) and [backup/restore guide](https://supabase.com/docs/guides/platform/migrating-within-supabase/backup-restore).
- Still staged/setup-required: GitHub Actions secrets and S3-compatible destination variables are not configured, no workflow execution or restore drill has occurred. No production database was touched. No tests/builds/lint/CI were run.

## 2026-12-01 — Admin directory email minimization

- Added staged migration `supabase/migrations/20261201030000_admin_directory_email_masking.sql`. The protected private directory reader still supports exact/substring matching against stored email addresses, but its JSON response now returns only a masked hint (`a***@***`) rather than the raw address.
- Existing Admin directory rows and role-change/account-status confirmations display the returned hint, so the UI does not receive or render the full contact address. Phone was already removed from this Admin directory reader and search by migration `20261123045605_20261122200000_admin_directory_contact_minimization.sql`.
- Kept the public `api_admin_list_users_page` AAL2/TOTP wrapper intact and preserved private implementation EXECUTE revocation from client roles.
- Added source-contract assertions in `tools/test_web_admin_only_contract.py`; they were not executed per the current no-tests instruction.
- Updated the privacy review with the staged implementation boundary. This does not remove email from profiles or non-Admin workflows, and no reveal action was added.
- Migration remains un-deployed; no production Supabase changes were made. No tests/builds/lint/CI were run.

## 2026-12-01 — Activity Log export tooltip correction

- Fixed the all-matching export button tooltip in `backend/web/src/pages/AuditLogsPage.tsx`: the configured 2,000-event cap now renders as a JavaScript template interpolation rather than literal brace text.
- Added a source-contract assertion in `tools/test_admin_investigation_events_contract.py` for the rendered cap and rejection of the stale literal placeholder. Not executed under the current no-tests instruction.
- No data/query/export semantics changed. No tests/builds/lint/CI were run.

## 2026-12-01 — Activity Log source inventory contract alignment

- Updated `tools/test_admin_investigation_events_contract.py` to expect all twelve currently integrated readers, including FCM delivery attempts and incident-chat upload events. The visible source list already contained these entries and correctly stated twelve readers; the source-contract expectation had remained at ten.
- Kept incident-chat deletion events out of the Activity Log inventory: deletion telemetry is shown separately in Attachment safeguards and is not currently a reader in the investigation feed.
- Updated source contract only; not executed. No tests/builds/lint/CI were run.


## 2026-12-01 — Safe PostgreSQL backup archive restore verification

- Added `tools/verify_database_backup_archive.py` for the database-only recovery path. It accepts only the four expected archive members (`schema.sql`, `data.sql`, `roles.sql`, and `manifest.json`), each exactly once and as a regular file.
- Rejects nested/absolute paths, path separators, duplicate names, symbolic/hard links, devices, FIFOs, unsupported member types, and empty components. It writes files only into a new or empty recovery directory with restrictive permissions and verifies every SQL component against the embedded SHA-256 manifest before reporting success.
- Updated `docs/security/postgres-logical-backup-procedure.md` to use the safe verifier instead of direct `tar -x` extraction.
- This protects the local archive-unpack stage; it does not validate SQL restore semantics or prove a successful isolated database restore. No backup was run. No tests, builds, lint, or CI were run.


## 2026-12-01 — Prevent unconfigured scheduled backup failures

- Added an explicit GitHub Actions variable gate: the database backup job runs only when `POSTGRES_BACKUP_ENABLED=true`. Until the off-site destination, credentials, and offline age-key custody are configured, scheduled and manual invocations skip the backup job rather than producing repeated expected failures.
- Updated the database-only runbook with the activation variable and exact enablement sequence. Setting the variable is an owner-controlled activation step; it does not itself prove a successful backup.
- No credentials were read or configured, no backup was run, and no production database was touched. No tests/builds/lint/CI were run.


## 2026-12-01 — Attachment safeguards refresh race and error privacy

- Added a monotonically increasing request generation to the Attachment safeguards refresh. If operators trigger overlapping refreshes, only the newest completed request may update the inventory, upload telemetry, deletion telemetry, and loading states; unmount invalidates in-flight results.
- Replaced raw PostgREST/provider exception text in upload/deletion/inventory error surfaces with actionable generic messages, preventing schema/provider internals from being reflected into the privileged UI.
- The three readers remain independently loaded through `Promise.allSettled`; one source failure does not hide successful results from the others. No tests/builds/lint/CI were run.


## 2026-12-01 — Recovery evidence RPC error disclosure hardening

- Sanitized the recovery evidence reader and writer failure messages. Supabase/PostgREST exception text is no longer reflected into the Admin UI, avoiding disclosure of internal schema/provider details through the evidence register.
- Kept operator-correctable validation messages specific and actionable; only unexpected backend failures use the generic Admin access/connection message.
- No database behavior, evidence semantics, or production configuration changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Admin Console error disclosure hardening

- Replaced raw provider/PostgREST exception text across Admin authentication activity, overview activity, account timelines, lifecycle history, analytics, directory loading, and role/account-status action feedback with bounded operator guidance.
- Preserved the specific concurrent account-status update case: when another administrator wins the compare-and-set race, the UI refreshes and explains that the account was changed elsewhere without reflecting arbitrary backend exception text.
- No RPC semantics, authorization, database state, or production configuration changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Activity Log backend error disclosure hardening

- The investigation feed, account lifecycle history, and all-matching CSV export now show bounded retry guidance instead of raw Supabase/PostgREST exception messages.
- Export failure feedback remains actionable without reflecting backend exception details or schema/provider text into the Admin page.
- No query, export cap, pagination, authorization, or audit-source semantics changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Authentication session cursor progression guard

- Hardened `getAdminAuthSessionsPage` to validate caller-supplied cursors before making the protected RPC call: session ID must be a UUID and the optional creation timestamp must parse as a finite date.
- For subsequent pages, the returned continuation cursor must advance strictly beyond the incoming cursor in the declared newest-first order (timestamp descending, then session UUID descending, with null timestamps last). Repeated or backwards cursors are rejected with refresh guidance instead of allowing a Next-page loop to repeat the same records indefinitely.
- Existing checks still require the returned cursor to match the final row exactly and reject duplicate session IDs within each page. No session validity or revocation is inferred. No tests/builds/lint/CI were run.


## 2026-12-01 — Device verification history offset-pagination consistency

- Per-device verification history now advertises another page only when the first page is full (50 rows) and the source reports more rows. A short first page with a larger total pauses navigation and asks the operator to refresh rather than advancing an unsafe offset.
- Every older page must report the same total count captured by the first page and contain exactly the expected number of rows for that offset. Count drift, short pages, empty pages, overlapping IDs, and chronology reversals stop further paging and require reopening the history.
- This reduces skipped/duplicated event risk under concurrent source changes; offset pagination still is not a transactionally frozen snapshot. No tests/builds/lint/CI were run.


## 2026-12-01 — Device revocation outcome contract

- The device-revocation reader now validates the two distinct RPC outcomes: an already-revoked device must report zero newly revoked registry bindings and omit a new revocation timestamp; a newly revoked device must include a valid server timestamp. Both outcomes must explicitly report that Supabase Auth sessions were not terminated.
- The reader returns the verified outcome to the UI. The confirmation notice now distinguishes an already-revoked registration from a new revocation and reports the exact number of associated device-registry session bindings changed, without implying Auth session termination.
- Review correction: the SQL device inventory's timestamp-descending/UUID-ascending order already matched the frontend comparator; no ordering defect was present. The source now documents that existing ordering contract. No tests/builds/lint/CI were run.


## 2026-12-01 — Admin MFA gate error disclosure

- The administrator login MFA gate no longer displays arbitrary Supabase Auth exception messages after TOTP verification failures. It maps known invalid-code and insufficient-assurance codes to bounded operator guidance and uses a generic fallback for all other provider failures.
- The gate's own local assurance-verification failure remains actionable. Factor enrollment/cancellation and sign-out behavior were not changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Reject malformed MFA inventory entries

- The Admin passkey inventory parser now rejects malformed entries anywhere in Supabase Auth's combined MFA factor list before filtering it down to WebAuthn factors. Previously, null/non-object entries or records without a usable `factor_type` could be silently skipped, making an incomplete provider response look like a valid passkey inventory.
- Valid non-WebAuthn factor types remain outside the passkey list; WebAuthn-specific UUID, uniqueness, status, timestamp, and optional-name checks remain in force. Invalid inventory fails closed through the existing bounded load-error state.
- No Auth factors, hosted settings, migrations, or production data changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Android self-service device pagination consistency

- The Android My Devices panel now validates the first device/history page and every continuation page before displaying/appending it. It checks the expected bounded page length, stable reported total, source identifier, valid device UUIDs/timestamps, duplicate device IDs, and newest-first ordering where the returned fields permit verification.
- Device-page count drift, duplicate IDs, malformed timestamps, ordering reversals, short pages, and inconsistent history totals pause pagination and require a fresh inventory/history read instead of silently appending potentially skipped or duplicated rows. The history API does not expose event IDs, so equal-timestamp event identity cannot be independently deduplicated at this client layer.
- No device enrollment policy, server authorization, production data, or emergency workflow changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Stable event identity for Android device history

- Added forward migration `20261201040000_device_history_event_ids.sql` to include the immutable `device_security_events.id` in the owner-only device-history RPC projection. The existing active-session check, ownership check, bounded pagination, ordering, SECURITY DEFINER/search-path boundary, and authenticated-only grant are preserved.
- Android's `MyDeviceEvent` model now requires the event ID. The self-service history pager validates positive unique IDs and the full `created_at DESC, event_id DESC` order across page boundaries, so same-timestamp events can be distinguished and overlapping offset pages are rejected.
- Migration is staged only; apply it before distributing a client that requires the new field. No hosted schema/data or emergency workflow changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Serialize Android self-service device mutations

- The My Devices panel now acquires a synchronous in-flight guard before starting either single-device revocation or lost-device recovery. This closes the rapid-double-tap window before Compose recomposes and disables the buttons.
- Both mutation paths release the guard and clear busy state in `finally`, including cancellation/error exits. Existing server-side ownership, five-minute recent-authentication checks, reason validation, and explicit non-termination of Supabase Auth sessions remain unchanged.
- No hosted state or emergency workflow changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Preserve the required TOTP factor during passkey removal

- Admin passkey removal now validates the full MFA factor-list envelope before the fresh TOTP challenge and again afterward. It confirms the selected WebAuthn factor remains present and that the exact verified TOTP factor used for the challenge is still enrolled before unenrolling the passkey.
- A concurrent factor-list change now stops removal and requires refresh rather than proceeding on a stale snapshot. The existing fresh six-digit TOTP challenge, WebAuthn-only removal, and one-time-code clearing remain in place.
- This narrows a race across separate browser sessions; it cannot make Supabase's separate factor-list read and unenroll calls one atomic provider transaction. No hosted Auth configuration/factors changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Sanitize Admin MFA preparation errors

- The Admin login MFA gate no longer renders arbitrary Supabase Auth exception messages when factor inventory, assurance-level reads, or TOTP enrollment preparation fails. Known factor-limit/name-conflict/enrollment-disabled codes receive bounded operator guidance; all other provider failures use a generic retry/owner-contact message.
- The existing verification-specific safe error mapping and explicit locally generated AAL2/TOTP failure message remain unchanged. No MFA enrollment, sign-in, or cancellation semantics changed. No hosted Auth configuration/factors changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Validate Admin TOTP factor inventories

- Admin Security Status now validates the complete Supabase MFA factor-list envelope before presenting or using TOTP factors. It rejects malformed entries, empty/invalid factor types, malformed or duplicate TOTP UUIDs, unsupported TOTP statuses, and invalid optional friendly names.
- The same parser is used for initial status refresh and the fresh factor inventories used before/after backup enrollment and factor removal, so malformed provider data cannot be silently filtered into an incomplete-looking security snapshot.
- Provider calls, TOTP/AAL2 requirements, factor removal challenge, and hosted Auth state are unchanged. No tests/builds/lint/CI were run.


## 2026-12-01 — Canonicalize MFA factor IDs during duplicate detection

- WebAuthn and TOTP inventory parsers now normalize UUIDs to lowercase for duplicate detection. UUID strings that differ only by letter casing can no longer be accepted as separate factor records.
- Displayed/provider IDs remain unchanged for subsequent Supabase calls; only the local duplicate-detection key is canonicalized. No hosted Auth state changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Validate MFA gate TOTP inventory

- Admin login MFA preparation now validates the complete factor-list envelope before selecting verified TOTP factors. It rejects malformed entries, invalid/empty factor types, malformed or case-duplicate TOTP UUIDs, unsupported TOTP statuses, and invalid optional friendly names rather than silently filtering malformed provider records.
- Only verified TOTP factors are offered for the login challenge. Existing sign-in, enrollment, AAL2 confirmation, and sign-out behavior is unchanged. No hosted Auth state changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Validate exact TOTP identity across passkey operations

- Admin passkey management now validates the complete MFA inventory when resolving the verified TOTP factor used for step-up and removal. It rejects malformed factor records, invalid UUIDs, duplicate IDs across factor types, and unsupported statuses instead of trusting the provider's filtered `totp` convenience list.
- Before and after passkey removal's fresh TOTP challenge, the exact TOTP factor ID must still be present and verified; the selected WebAuthn factor is matched using canonical UUID identity. A changed or malformed inventory stops removal.
- This supplements the existing WebAuthn-factor parser and cross-session revalidation. Supabase inventory reads and unenrollment remain separate calls, not an atomic transaction. No hosted Auth state changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Validate MFA inventory before accepting an existing AAL2 session

- Admin login MFA preparation now parses the complete factor inventory before any early return for an already-AAL2 session. The gate enters the portal only when the session reports TOTP authentication and the validated inventory still contains at least one verified TOTP factor.
- If the session claims AAL2/TOTP but the factor inventory is malformed or contains no verified TOTP factor, the gate fails closed or follows the existing verified-factor/enrollment path rather than accepting the session solely from its assurance claim.
- No sign-in, challenge, enrollment, or cancellation provider behavior changed. No hosted Auth state changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Enforce the MFA factor cap across factor types

- Admin backup-authenticator enrollment now checks the size of the freshly validated complete Supabase factor inventory, not just the TOTP subset. Existing WebAuthn and other factor types therefore count toward the account-wide factor limit before a new TOTP factor is created.
- The current page snapshot remains only an early UI guard; the authoritative cap decision is made from the fresh provider inventory immediately before enrollment. No existing factors are removed and no hosted Auth state changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Validate identity and status across the complete MFA factor inventory

- Admin login MFA, Security Status, and passkey management now validate every factor record returned by Supabase, not only the factor type currently displayed. Every record must have a non-empty factor type, valid UUID, supported verified/unverified status, and correctly typed optional friendly name; UUID uniqueness is enforced across factor types after lowercase normalization.
- TOTP and WebAuthn-specific validation still applies after the shared envelope checks. Malformed non-target factors can no longer be silently skipped while the portal treats the remaining inventory as complete.
- No Auth provider settings/factors changed. No tests/builds/lint/CI were run.


## 2026-12-01 — Synchronize PR #370 with main and restore mergeability

- PR #370 was one commit behind `main`. The missing main commit only added `backend/web/src/components/AdminRecoveryEvidence.css`; that exact tracked file was incorporated into the feature branch through a two-parent merge commit, preserving both histories without force-pushing or rewriting existing work.
- The branch now has zero commits behind `main`. GitHub's PR API reports `mergeable: true`; `mergeable_state: unstable` is retained as a separate status/check/review gate and is not treated as approval to merge.
- PR remains open and unmerged. No checks were run, no production changes were made, and no merge was attempted.


## 2026-12-01 — Validate TOTP enrollment responses before exposing setup material

- Admin login MFA enrollment and backup-authenticator enrollment now validate the Supabase response before storing or displaying it. The factor ID must be a UUID, the QR code must be a bounded image data URL, and the shared secret must be a non-empty bounded string.
- The backup-authenticator teardown marker is set only from the validated factor ID; late-navigation cleanup and normal verification use that same validated identity. Malformed responses fail closed rather than rendering unusable setup material or passing an unvalidated factor ID to unenrollment.
- Existing factor enrollment/challenge semantics and hosted Auth state are unchanged. No tests/builds/lint/CI were run.


## 2026-12-01 — Prevent Admin login MFA enrollment beyond the account factor cap

- When no verified TOTP factor is available, the Admin login gate now checks the complete validated Supabase factor inventory before attempting enrollment. At the ten-factor account limit it stops with bounded owner-contact guidance rather than issuing a doomed enrollment request.
- Existing verified-factor challenge, pending-factor preservation, and provider-side enforcement remain unchanged. No Auth provider state changed. No tests/builds/lint/CI were run.

---

## 2026-12-01 — Repair exact-head CI failures in attachment telemetry

- Inspected failed exact-head workflow logs on PR #370. The PostgreSQL 17 migration replay and RPC grant contract failed because `20261130235000_admin_incident_chat_upload_telemetry.sql` contained a stray duplicated PL/pgSQL fragment after its first `COMMIT`, causing a top-level `THEN` syntax error.
- Removed the duplicate tail while preserving the complete migration transaction and immutable metadata-only upload event reader.
- The QA local-stack stress job exposed Admin web TypeScript build failures: the attachment inventory RPC was missing from the typed Supabase function map, and nested response objects remained `unknown` after envelope validation. Added the missing typed RPC contract and explicit post-validation object records.
- Addressed the PR security review's provider-request-ID hardening recommendation: upstream `sb-request-id` / `x-request-id` values are now strictly validated against a bounded visible-ASCII identifier grammar and rejected (not rewritten) if malformed. Added a feature test proving a CR/LF-injected fallback value is persisted as null.
- Commits: migration/type corrections `b33cef4` / `7461519`; provider-ID validation and regression test `b9e87b5` / `8c60a82`.
- Validation boundary: fixes were committed to the existing PR branch. New exact-head workflows must complete before these fixes are considered validated. No production Supabase/Render state, data, secrets, or deployments were changed. No PR merge attempted.
- Next: inspect all exact-head CI, RPC grant, QA, Security, frontend, profile-verification, and Render smoke results; fix any remaining source-backed failures before considering the PR ready for independent review.


## 2026-12-01 — Repair investigation label contract and expand protected RPC inventory

- The next exact-head Source checks exposed a stale source-contract assertion: the investigation category badge correctly uses the broader label `Operations` (covering API, device, and FCM operation events), while the category filter option remains `API operations`. Updated the assertion to match the rendered category badge without changing the user-facing filter label.
- PostgreSQL 17 replay then exposed three new authenticated-callable SECURITY DEFINER readers absent from the account-suspension review inventory: the protected attachment metadata inventory, upload-event reader, and deletion-event reader.
- Added all three exact signatures to the explicit callable inventory, raised the reviewed definer/API callable counts by three, and added a direct guard/search-path assertion requiring the shared active-Admin/AAL2/TOTP helper.
- Validation boundary: the source assertion and SQL contract changes are committed on PR #370; rerun exact-head source checks, PostgreSQL 17 RPC grants, and clean PostgreSQL migration replay. No production Supabase/Render state changed.


## 2026-12-01 — Extend the callable inventory to recovery evidence RPCs

- The next PostgreSQL 17 account-suspension contract run advanced past the attachment telemetry functions and identified the protected recovery-evidence reader as another authenticated-callable SECURITY DEFINER entry point that had not been explicitly classified.
- Added both append-only recovery-evidence RPC signatures (record and list) to the reviewed inventory, expanded the exact callable totals, and included both in the direct pinned-search-path/Admin-MFA guard assertion.
- The record RPC is an intentional append-only operator attestation, not proof of provider backup/restore state; its actor remains derived from `auth.uid()` and its writes remain subject to AAL2/TOTP.
- Validation boundary: correction committed to PR #370; exact-head PostgreSQL 17 RPC grant replay must be rerun. No production database or provider state was changed.


## 2026-12-01 — Reconcile suspended-account write guards for late-created tables

- Exact-head PostgreSQL replay found that the account-lifecycle foundation contract failed because the upload/deletion telemetry tables were created after the original one-time public-table trigger installer. The installer correctly covered tables existing at its migration timestamp, but these later tables lacked the suspended-account write guard.
- Added idempotent migration `20261201050000_reconcile_suspended_account_write_guards.sql` to reapply the existing private trigger function across the complete current `public` table inventory. It does not change the guard's security semantics or function privileges; it closes the migration-order gap for all tables created before this reconciliation migration.
- Commit: `bc98121e32325992d811517f5e32e2d1e3cf5b55`.
- Validation boundary: exact-head PostgreSQL 17 replay and account-lifecycle/RPC contracts must rerun. No production database changes.


## 2026-12-01 — Synchronize privacy and callable-inventory regression contracts

- The next exact-head replay advanced past the new late-table write-guard reconciliation and exposed a stale Admin directory assertion: the paginated user-list RPC intentionally masks email addresses after the directory privacy migration, but the SQL regression still expected the full address. Updated the assertion to require the observed masked representation (`a***@***`) while retaining the literal case-insensitive search/count check.
- The source-only callable inventory contract still expected the pre-attachment/recovery RPC baseline of 38 public API functions (27 definers + 11 invokers). Updated it and the current security crosswalk to the reviewed 43-function baseline (32 definers + 11 invokers), including the 5 new protected attachment/recovery readers/writer.
- Commits: `1987b72e` (masked directory assertion), `43b1d951` (callable source contract), `6f773192` (crosswalk counts).
- Validation boundary: exact-head RPC grant contract, QA source checks, clean PostgreSQL replay, and security checks must complete again. No production Supabase/Render state changed.


## 2026-12-01 — Align investigation UI rollout contract with truthful device-verifier disclosure

- The next QA source pass reached the Admin investigation contract and found a stale copy assertion that expected a previous summary claiming the trusted verifier, Play Integrity, and revocation writers were already included in the feed. The current UI correctly discloses the narrower deployment boundary: the trusted device-verifier writer exists in this branch but is not deployed in the connected project, and device events appear only after coordinated deployment.
- Updated the source contract to assert the actual user-visible deployment disclosure rather than reintroducing an overclaim.
- Commit: `b0db49327d8141a9af078b54f93c7c2e1b5457f6`.
- Validation boundary: exact-head QA source checks and the complete Admin browser review must rerun.


## 2026-12-01 — Correct investigation contract source ownership

- A subsequent source-contract run showed that the rollout statement belongs to `AuditLogsPage.tsx`, not `AdminConsole.tsx`. The prior replacement used wording from the separate Admin security preview, so the assertion still failed against the actual investigation page.
- Replaced it with the investigation page's exact and more complete disclosure: repository device-verifier, Play Integrity, and owner/Admin revocation paths exist, while hosted deployment, Android Keystore enrollment, physical-device execution, and end-to-end client enforcement remain unverified.
- Commit: `f09464d30373aba5629a439860898961f3a454c7`.
- Validation boundary: rerun the complete source checks and browser review on the new exact head.


## 2026-12-01 — Complete device-alert to Auth-session correlation path

- Found the concrete gap behind the Admin Security Center's incomplete correlations: `device_security_events` already stores the signed Auth `session_id`, and the unified investigation feed already searches it in event details, but `device_security_admin_list_events` omitted that field from its protected response.
- Added migration `20261201060000_admin_device_security_session_correlation.sql` to expose the existing UUID through the same AAL2/TOTP and bound-device protected reader. It remains a historical attribution key, not a live-session validity claim or authorization input.
- Admin device-event response validation now requires a valid UUID or NULL; global security alerts expose a **Find session activity** action that opens Activity Log with that exact session ID. CSV export now includes the session correlation key. Existing trace and device correlations remain intact.
- Updated the browser fixture and source contracts to verify the session ID is returned, validated, visible, and actionable.
- Commits: migration `895d878e`; typed response validation `ea3fd595`; Admin correlation UI `ce1b4a5d`; source contract `ed817aa2`; browser acceptance fixture `67fd4fa2`.
- Validation boundary: clean PostgreSQL replay, RPC grant checks, Admin browser acceptance, TypeScript build, and security CI must pass on the exact resulting head. No production migration or deployment was performed.

- Additional PostgreSQL runtime-source contract: `tools/test_admin_device_security.sql` now fails if the protected Admin device-event reader stops projecting the stored Auth session attribution key. Commit: `93f75e18`.


## 2026-12-01 — Refuse PostgreSQL backup packages without remote-target proof

- Hardened the database-only backup runner: after each role, schema, and row-data dump, it now parses the private Supabase CLI diagnostic log and requires a `Target:` line containing the exact hostname from `SUPABASE_DB_URL`. If the CLI resolves the local stack or fails to identify the expected remote host, packaging/encryption/upload stop.
- This directly addresses Supabase CLI v3's local-by-default database command behavior; `--remote=<database-url>` is explicit and the CLI reports its resolved target. The backup workflow remains opt-in and was not enabled because destination credentials/configuration are not confirmed.
- Commit: `6578bd47`. No database connection or backup was attempted; no production state changed.


## 2026-12-01 — Repair stale FCM delivery disclosure assertion

- Exact-head Source checks for the device-session correlation work exposed an unrelated stale Admin investigation assertion. The UI correctly distinguishes provider acceptance, device delivery, and user receipt, while the source contract still required the previous sentence about device receipt and acknowledgement.
- Updated the assertion to match the current visible disclosure; no product behavior or event semantics changed.
- Commit: `ecc0ff9f`. Re-run all exact-head workflows; no production state changed.

- Follow-up source-test inspection clarified the FCM disclosure assertion belongs to `AuditLogsPage.tsx` (the unified Activity Log), not the Admin Console preview. The contract now matches the exact Activity Log wording about provider acceptance versus handset receipt/acknowledgement. Commit: `91242719`.


## 2026-12-01 — Repair migration-history inventory after security migrations

- Exact-head CI found that the repository migration-history contract had not classified ten recently added forward migrations. The files are already represented as pending/repository-only in the branch's migration evidence; the static inventory omitted their names from both `PENDING` and `UNAPPLIED_FORWARD_MIGRATIONS`.
- Added the ten migration filenames to both reviewed sets so the contract continues to distinguish applied-source baseline, version aliases, unapplied draft, and unapplied forward migrations. No migration was applied to hosted Supabase and no live ledger was modified.
- Commit: `56911379`. CI has been restarted by the source update and must be checked at the new exact head.


## 2026-12-01 — Close the remaining per-device session-correlation UI gap

- Follow-up inspection found that the global Security Center event stream exposed **Find session activity**, but the selected-device verification-history timeline still showed only trace and device links. This left a partial correlation experience even though the protected reader now returned the session ID.
- Added the Auth-session link to per-device history rows, expanded the browser fixture with a synthetic session-revocation event, and asserted the session action appears in both global and selected-device views.
- Commits: `73f849ef` (UI), `39edbde0` (browser acceptance), `356a6f56` (source contract). No production changes.


## 2026-12-01 — Align TOTP source contract with validated provider inventory

- Exact-head CI found a stale assertion expecting the old inline expression `factor.status === "verified"`. The current Admin MFA gate uses a dedicated `parseVerifiedTotpFactors` validator that rejects malformed/duplicate factors, filters to TOTP, and includes only `candidate.status === "verified"`.
- Updated the contract to assert the actual validator and its TOTP-only filter. This is a test correction; MFA behavior is unchanged.
- Commit: `5b522d7e`. Re-run Source checks and all other exact-head workflows.


## 2026-12-01 — Add executable regression coverage for database backup target guard

- Extracted the Supabase CLI `Target:` diagnostic check from the backup runner into `tools/verify_supabase_dump_target.py`. The backup process now uses the same tested helper after role, schema, and row-data exports.
- Added six regression cases: exact remote pooler host accepted; local stack rejected; wrong remote host rejected; missing target diagnostic rejected; missing log rejected; invalid URL rejected.
- Wired the regression suite into TACResQ CI immediately after the PostgreSQL backup manifest test. This validates the guard's behavior without connecting to production or requiring backup credentials.
- Commits: helper `18adf5e1`; tests `7a7cdabb`; runner refactor `0bbdcc77`; CI wiring `6aa42328`. The workflow remains disabled pending owner-supplied destination configuration.

- Hardened the backup target verifier to parse the CLI's resolved endpoint and compare the hostname exactly (not substring-match). Added a regression case for a hostile hostname that merely contains the expected host as a suffix. The test fixture uses no password-shaped value. Follow-up commits: `25250836`, `636a3bfd`, `5285fcf3`, `760e6069`.

- The database backup runner now re-verifies the freshly generated manifest against all three dump components and the expected project reference before creating the archive. A mismatch fails closed before encryption/upload. Commit: `eaba5d0b`.

- Further reduced secret exposure in the backup guard: the helper now reads the database URL from the already-exported environment variable instead of receiving the credential-bearing URL again as a process argument. Its test harness supplies the fixture through an isolated subprocess environment. Commits: `77bd3b88`, `3c5d3608`, `64703979`.

- Added a CI `bash -n` syntax check for `tools/backup_supabase_postgres.sh` alongside the new remote-target guard regression suite. Commit: `fb1c8d9c`.

- Follow-up read-only log query for SQLSTATE `42501` and messages containing `permission denied`, `row-level security`, or `not authorized` also returned zero records in the available 24-hour window. This does not establish that no denials occurred because the unified stream exposed only PostgreSQL and PgBouncer sources. Recorded in `docs/security/trusted-denied-action-evidence-review.md`.

- Expanded the real-browser acceptance test beyond checking that correlation buttons render: it now downloads selected-device history and verifies the CSV contains the Auth-session column/value, then activates the global alert's session action and verifies Activity Log opens with the exact session UUID as its search query. Commit: `c9df16e1`.


## 2026-12-01 — Tighten device verifier JWT project binding

- Reviewed Supabase's current `auth.getClaims(jwt)` guidance: it verifies the JWT signature against the project's JWKS (or Auth server for symmetric keys), but the server must still validate the claims it relies on. The device verifier previously checked subject, session ID, role, and expiry but did not explicitly bind issuer and audience to this Supabase project.
- The Edge Function now requires exact `iss === new URL("/auth/v1", SUPABASE_URL)` and an `aud` value containing exactly the authenticated audience (string or supported array form), in addition to its existing subject/session/role/expiry checks.
- Added a source contract and wired it into CI. Commits: function `ded154c7`; test `c4fb6a8c`; CI `1bd48e0e`.
- The function remains source-only until the hosted verifier database role/connection secret and Play Integrity service account are configured and deployment is explicitly approved.

- Extracted the project/issuer/audience/role/expiry/subject/session checks into `supabase/functions/_shared/device_verifier_jwt.mjs`, used directly by the Edge Function, and added Node unit cases for valid string/array audiences, cross-project issuer, anonymous/wrong audience, expiry, malformed UUIDs, role mismatch, and invalid project URL. CI now runs both the source-wiring contract and runtime unit tests. Commits: helper `d055ac52`; tests `d8fdc8c4`; function wiring `f917aa3b`; source contract `a5ce41a1`; CI `b34a8f9a`.

- Exact-head CI ran the new backup guard tests and found a test-only mismatch: the assertion expected `tar -czf`, while the runner correctly uses `tar -C "$WORK_DIR" -czf`. Updated the assertion to match the actual command while retaining the ordering check that manifest verification precedes archiving. Commit: `b0fac979`.

- Backup upload verification now checks S3-compatible object metadata (encrypted SHA-256, expected project ref, and backup-format version) in addition to ContentLength and a full remote download/hash comparison. The offline backup-runner contract asserts these metadata checks exist. Commits: runner `5a122e04`; test `8de8841d`.

- Corrected the S3 JMESPath selectors for hyphenated metadata keys to use quoted identifiers (`Metadata."project-ref"` and `Metadata."backup-format"`), and aligned the backup regression assertion. Commits: runner `cdfae508`; test `74d0408e`.

- Updated `docs/security/postgres-logical-backup-procedure.md` to distinguish implemented runner safeguards and offline CI tests from still-unperformed provider export, encryption, upload, decryption, and isolated restore operations. It explicitly records the DB-only scope and Auth/Storage exclusions. Commit: `85cb3e0e`.

- Exact-head CI caught a Python syntax error in the backup metadata test: embedded quotes for hyphenated JMESPath selectors were escaped incorrectly in the test source. Changed those assertions to single-quoted Python literals; backup runner code was unaffected. Commit: `bd78bd9d`.


## 2026-12-01 — Replace undocumented backup target output parsing

- Revisited the backup runner against Supabase CLI v3's documented behavior: database dump defaults to the local stack, while `--remote=<postgres-url>` explicitly selects the supplied remote database URL. A `Target:` diagnostic is not a documented contract, so relying on that output could make a correct backup fail or silently depend on CLI version formatting.
- Removed the output parser and its tests. The runner instead validates the TACResQ project-specific Session-pooler URL (username/project ref, pooler host, port 5432, database name, TLS mode) and passes that exact URL with `--remote` to all three dumps. CI now asserts all three commands use the explicit validated URL and checks the non-destructive DB-only workflow, manifest-before-archive ordering, and remote object metadata/byte verification.
- Commits: runner `85338cb0`; replacement test `9a3a05a8`; CI `f064078c`; removed parser/tests `ae4c0258`, `aa29ef80`; test cleanup `8507c060`.
- No production export or remote database connection was attempted.

- Updated the PostgreSQL backup procedure to describe the explicit validated `--remote=<postgres-url>` target instead of the removed undocumented diagnostic parser. Commit: `3413712a`.


## 2026-12-01 — Review live Supabase Security Advisor

- Read-only Security Advisor returned 16 RLS-enabled/no-policy table notices (intentionally private fail-closed telemetry tables), 24 authenticated SECURITY DEFINER RPC notices (intended callable API surfaces requiring exact grant/runtime authorization gates), and one real Auth hardening gap: leaked-password protection disabled.
- Supabase documents leaked-password protection as Pro+; this connected organization is Free, so the setting cannot be enabled without an owner-approved plan change. No plan, Auth setting, or database state was changed. Keep AAL2/TOTP and current server-side checks; do not misclassify the 24 intended RPCs as vulnerabilities or blanket-revoke them.
- Recorded the dated provider snapshot and required disposition in `docs/security/hosted-security-advisor-snapshot-2026-12-01.md`. Commit: `fd599bef`.

- Browser-test review caught that the new Activity Log correlation assertion navigated away from Security before later revocation checks. The acceptance test now returns to the Security section after confirming the session filter, preserving subsequent device-revocation and stale-inventory checks. Commit: `845d30b1`.

- Exact-head CI's second TOTP contract failure revealed two additional stale assertions in `tools/test_admin_totp_contract.py`: AdminSecurityStatus now calls `parseTotpFactorInventory`, and both security components filter using `candidate.factor_type !== "totp"` rather than the removed inline `.filter(...)` expression. Updated the contracts to assert the actual strict parser and both call sites. Commit: `b1a5c265`.


## 2026-12-01 — Repair stale session-inventory cursor contract

- Exact-head Source checks exposed a stale assertion in `tools/test_admin_session_inventory_ui_contract.py`: it expected the session cursor to validate only `session_id`, while the client now correctly validates both `session_id` and `created_at` against the final row.
- Updated the contract to assert both cursor fields, matching the implemented anti-loop and keyset-pagination validation rather than weakening the client check.
- Implementation code and the protected read-only RPC were not changed. No production Supabase/Render state was changed.
- Commit: `66f1c62b8894fd8a26e4e40b66fcd7d81379d8bc`. Re-run exact-head CI; the prior Source checks failure is not considered cleared until the new head passes.


## 2026-12-01 — Align attachment workspace acceptance with live inventory

- Latest-head CI exposed a stale contract that still required the retired static `Live inventory not connected` copy and old SQL-report-only view.
- Replaced it with assertions against the actual `AdminAttachmentInventory` component, typed Supabase RPC clients, protected aggregate inventory migration, append-only upload/deletion metadata telemetry, bounded AAL2/TOTP reader RPCs, privacy boundaries, and responsive layout.
- Kept the release caveats explicit: metadata telemetry is not byte integrity or download confirmation; trigger failures may omit events; no cleanup/retention automation or binary verification is implied.
- No production Storage, Supabase, or Render state was changed. The fix is on PR #370 and awaits exact-head CI/security/QA results.
- Commit: `89813ca2e99ccd75f77bd7b715ad81891f52e1b3`.


## 2026-12-01 — Align Activity Log quick-view regression contract

- Exact-head Source checks passed the new live attachment-storage contract, then exposed an outdated Activity Log test that expected an older, narrower API-failure/rejection disclaimer.
- Updated `tools/test_admin_audit_filter_contract.py` to assert the current source-bounded coverage statement and the existing role-denial, FCM delivery, and FCM failure quick-view filters. The test now reflects the implemented controls without implying direct Supabase/PostgREST denial coverage or handset receipt.
- This is a test-contract correction only; no Activity Log UI, event source, RPC, telemetry writer, database grant, or production setting changed.
- Commit: `abc10ffbc75cc649f2eaff94a95c9c460a9b0af3`. Exact-head CI must rerun after this correction.


## 2026-12-01 — Add safe offline PostgreSQL archive verification

- Added `tools/verify_database_backup_archive.py` to unpack a previously decrypted DB-only archive into a new/empty private recovery directory. It accepts only the four expected regular files, rejects duplicate/extra/nested/link/device/sparse members, checks available disk space, writes files with owner-only permissions, pins the manifest to the TACResQ project reference, verifies all three component hashes, and removes extracted files on verification failure.
- Added eight offline regression scenarios covering valid archives, wrong-project manifests, path traversal, duplicate members, symlinks, unsafe destinations, tampered component hashes, and CLI rejection of a non-TACResQ project reference. CI now runs this suite without needing age identities, S3 credentials, or a database.
- This is an offline archive-integrity preflight only; it does not decrypt, connect to a database, execute SQL, restore Auth/Storage, or constitute an isolated restore drill. No provider backup was run.
- Commits: tests `0af8056f`; CI `104e0bd6`. The verifier source is included on this PR branch.

- Documented the offline archive verification command and its boundary in `docs/security/postgres-logical-backup-procedure.md`: it is a preflight after operator decryption, not a database restore or proof of Auth/Storage recovery. Commit: `df7fbf0a`.

- Exact-head Source checks passed backup archive, TOTP, session inventory, attachment workspace, directory pagination, and recovery workspace contracts, then found the Admin device-security contract still expected shorter history error strings. Updated it to the current privacy-safe retry messages, including the explicit stale-page recovery guidance. UI behavior is unchanged. Commit: `d3f9241f`.

## 2026-12-01 — Close public client sequence ACL replay gap

- PostgreSQL 17 RPC-grant replay exposed remaining effective USAGE/SELECT/UPDATE sequence access for anon or authenticated on at least one public sequence. The existing replay assertion correctly failed closed; it was not weakened.
- Added 20261201090000_restrict_public_client_sequence_privileges.sql to revoke all privileges on existing public sequences from PUBLIC, anon, and authenticated, while leaving trusted service_role and owner grants unchanged. The migration also removes those client grants from the postgres/public default sequence ACL so future application sequences do not reintroduce the exposure.
- Extended tools/test_supabase_migration_replay.sh to assert the postgres/public sequence default-ACL boundary in addition to checking effective access on every existing public sequence.
- The next replay exposed a migration-order gap: the Admin incident-chat download telemetry table was created after the previous suspended-account trigger reconciliation. Extended the same forward migration to idempotently reinstall the existing active-account write guard across all public tables, so the new service-role telemetry table is covered without changing the guard's trusted no-user-JWT behavior.
- Commits: migration 51f60d8d44e0b86f967eb169e2310a8b318fabf6; replay contract f59e56dd68881aa689f46907fe5c0e076f52ead2.
- Validation is running in the PostgreSQL 17 RPC-grant workflow. No hosted Supabase migration, live ACL change, Render deployment, or production data change was performed.

## 2026-12-01 — Trusted incident-chat attachment download integrity

- Added `supabase/functions/tacresq-incident-chat-download/index.ts`. It verifies the JWT using Supabase Auth claims, binds issuer/audience/role/subject/session/expiry to the project, validates the deterministic attachment path, and fetches the object using the caller's Authorization token and publishable key. It does not use service role to read Storage, so existing Storage RLS remains the access boundary.
- The Edge Function enforces the 5 MiB and JPEG/PNG/WebP response bounds, computes SHA-256, and returns `X-TACResQ-Content-SHA256`. A service-role-only append writes a metadata receipt with JWT-derived user/session IDs, size, MIME type, and digest; no object path or bytes are retained. Telemetry failure is disclosed in a response header but does not block emergency image delivery.
- Added migration `20261201070000_admin_incident_chat_download_telemetry.sql` with RLS, service-role INSERT-only grant, immutable rows, and bounded TOTP/AAL2 Admin reader.
- Android now routes downloads through the Edge Function and rejects missing, malformed, mismatched, or oversized SHA-256 payloads. JVM tests cover matching digest, tampering, malformed/missing digest, and size limit.
- Admin Data & continuity attachment workspace now shows bounded verified download receipts, digest prefix, and Auth-session reference, with explicit semantics that a server response receipt does not prove client receipt/opening.
- Added `tools/test_incident_chat_download_integrity_contract.py` and wired it into CI. The attachment lifecycle review documents the design and deployment boundary.
- Commits: migration `451225e2`; Edge Function `d0b48981`, `19034bd6`; Android helper/test `a305967c`, `4aaa0c33`, `30cfcd75`, `d700556b`; Android transport `a5860a61`; Admin client `1df93845`; Admin UI `6c382ae3`; source contract `95a9a0d5`; CI `57afd2de`; lifecycle docs `740012eb`.
- **Not deployed:** migration and Edge Function remain in PR #370. No production data, Storage policy, hosted secret, or Render setting was changed. Real Supabase RLS acceptance, Android device execution, and hosted Edge Function behavior remain required before release.

- Added a clean-replay SQL privilege fixture for the new download receipt table. It proves service_role has INSERT and sequence USAGE only (no SELECT/UPDATE/DELETE), client roles have no table/sequence access, and only authenticated can execute the MFA-gated Admin reader. Wired into `tools/test_supabase_migration_replay.sh`. Commits: `c7b7210e`, `5de65877`.

- Extended the database-only backup runner's remote-object verification after upload: it now checks remote content length, SHA-256 metadata, expected project-ref metadata, and backup-format metadata before downloading the encrypted object and comparing the downloaded bytes' SHA-256. The existing `tools/test_backup_runner_contract.py` covers the metadata checks and CI shell syntax validation. No backup was run and no production backup destination was contacted.

- Follow-up hardening: extracted attachment-download JWT claim and deterministic-path validation into `supabase/functions/_shared/attachment_download_security.mjs`; the Edge Function now calls this shared validator. Added Node tests for valid string/array audience, wrong-project issuer, anonymous/wrong role, expiry, malformed user/session UUIDs, and allowed/rejected object paths. CI runs the unit suite. Commits: helper `535f7775`, tests `c69cc111`, function wiring `63fbaf85`, CI `29914df3`, source contract `1d87444e`.
- Updated the public callable inventory to include the new protected download reader: 44 authenticated-callable public API functions (33 SECURITY DEFINER + 11 SECURITY INVOKER), plus five separately inventoried device-security private SECURITY DEFINER entry points. The clean-replay privilege fixture independently checks service_role INSERT-only receipt access and the MFA reader's grants.

- Security-order correction: because the new download receipt table is created after the repository's global suspended-account trigger reconciliation, its migration now attaches the same `private.tacresq_reject_suspended_account_write()` trigger explicitly. Both the Python source contract and clean-replay SQL privilege fixture assert the guard is present. Commits: `63b9a6f7`, `e3ca76cb`, `d3719125`.

- Tightened the attachment download path validator to require a canonical RFC-4122-style UUID (including version and variant bits) instead of accepting any 36-character hex/hyphen string. Android applies the same path constraint before invoking the Edge Function. Added a malformed-UUID rejection case to the Node security test. Commits: `608e6abb`, `7b9780d6`, `702fa45f`.

- CI exposed a migration-inventory bookkeeping omission: the new download telemetry migration had to be added to both the overall pending set and the explicit unapplied-forward set in `tools/test_migration_history_alignment.py`. Corrected both inventories; the prior exact-head source-check failure was only this classification assertion, not a SQL replay failure. Commits: `c18cc9c5`, `4d684bdb`.


- CI closeout on 2026-12-01: the exact head `51c79784ad8dc0deda23c81bc7783f6884d0ff31` exposed one source-contract failure in `tools/test_admin_session_inventory_ui_contract.py`. The component's privacy footnote had already been corrected to “Use Find activity to open Audit history filtered to this session.”, but the source contract still expected the previous wording (“the Audit history”). Updated the assertion to match the intentional UI copy; no runtime behavior or authorization was changed. Follow-up commit: `9e1e1a4d75485fef531b25b3ea1960bd028f6dd2`. Exact-head CI rerun is required; the previous CI run's other successful workflow groups do not validate this new head.


- Attachment-download CORS hardening: confirmed the Edge Function is called by the native Android Retrofit POST client only; removed wildcard CORS and made browser OPTIONS preflight return 405. Added a source-contract regression. Commits: `222aee6b`, `9c348961`.
- Admin Device Security global event paging: added exact page-length, previous-offset continuity, cross-page ordering, and stable-total checks so changing offset pages fail closed instead of silently omitting or duplicating alerts. Added a source-contract regression. Commits: `35a6348b`, `f68aa8a2`.
- PR #370 was synchronized with main by a non-force two-parent merge commit `74b6b051`; comparison now reports zero commits behind. The main tree matched the merge base, so the branch tree and all feature work were preserved.
- These source changes and the merge are repository-only. No Supabase migration, Edge Function deployment, Render configuration, production data, backup, or restore operation was performed. Fresh exact-head CI is still required.


- Device-verifier trace correlation and Play Integrity wiring: implemented the missing Edge Function database adapters for issuing/retrieving/completing integrity challenges. Validated W3C `traceparent` is now set as transaction-local PostgreSQL request context for registration completion, failed-proof events, and integrity completion; the existing trigger stamps `trace_id`. Local integration asserts trace IDs on successful registration and failed-proof events and exercises the actual integrity-challenge endpoint.
- Admin device-event session attribution: the session-correlation migration now derives an actor session only from verified PostgREST JWT claims matched to a live `auth.sessions` row, and stamps it only when the trusted event writer omitted `auth_session_id`. The local integration test verifies Admin revocation session attribution.
- Exact-head `6f66ddf3` validation completed successfully: source/contract checks, Admin browser tests, local Supabase migration replay and Edge Function integration, PostgreSQL 16/17 migration replay, RPC grant contract, Laravel/dashboard integration, Render smoke, CodeQL, automated code review, Android JVM tests, instrumentation compilation, lint, and debug/release APK builds. APK artifacts uploaded; release signing verification skipped because no signing configuration was present.
- PR #370 remains open and unmerged, synchronized with main (zero commits behind). No production migrations, Edge Function deployments, Render settings, or live data changes were made. Hosted rollout and physical-device acceptance remain release gates.


- Activity Log redesign: replaced the crowded audit-history screen with a focused report layout, cleaner heading/actions, compact search and filter controls, advanced actor/target/incident filters, responsive event cards, and simpler result/pagination status. Removed duplicated source-coverage essays, repeated operational disclaimers, the separate duplicate account-lifecycle panel (lifecycle events remain selectable in the unified protected investigation feed), redundant per-page export, and the page-only notification-read count. Kept server-side search/filter/pagination, CSV export of all matching results with the 2,000-event ceiling and consistency checks, event detail expansion, technical-reference correlation searches, and sensitive-field redaction. Updated Activity Log contract tests and operator export guidance. Commits include a39a1921, 2c08f331, 35c3485c, aae99f6a, f91e29df, a576775f, 39e90ef8, 7a6980db, 0458a3ab, 25c0e631, f545e8b6, and bb7fcfdd. Repository-only UI, tests, and documentation changes; no database, API, authorization, or deployment changes. Automated tests and browser visual QA have not yet been run.


## 2026-12-03 — Extract and improve the Admin notification center

- Extracted the notification inbox into a dedicated controlled presentation component. AdminConsole retains the Supabase reads, mark-read mutation, refresh lifecycle, unread count, and error/loading state ownership.
- Added All/Unread filtering, visible result counts, an explicit refresh action, empty-unread state, Escape/outside-click dismissal, and focus return to the notification trigger. No new notification RPC, delivery claim, or database behavior was introduced.
- Added notification-center regression assertions and scoped responsive controls styling.
- Validation at edit time: source-level contract added; exact-head CI/build and browser keyboard/visual checks remain pending. No production data or deployment changes.

## 2026-12-03 — Correct Security event and correlation semantics

- Updated the Security workspace copy to distinguish the source-specific device-security event feed from a unified alert engine; the page no longer implies that cross-source security alerts are generated.
- Renamed correlation actions to identify the exact reference being searched. A stored `trace_id` is presented as a recorded trace reference, not automatically as a verified distributed trace.
- Clarified that missing correlation fields cannot be reconstructed by matching timestamps or account names. Existing Activity Log search remains the destination; no fabricated joins, new alert rules, device trust enforcement, session revocation, or production changes were added.
- Added source-level regression assertions to the existing Security/Analytics UI contract. Execution and browser acceptance remain pending until CI runs on the updated head.
- Analytics terminology now says protected aggregates are loading rather than calling values verified before they are returned; source-level contract protects the distinction.

## 2026-12-03 — Scope Admin IPS navigation to the IDS/IPS criteria

- Reduced the visible Admin navigation to Overview, Users & roles, System logs, and IDS/IPS flowchart. Old direct links for removed workspaces resolve to Overview.
- Removed the Overview's dependency-reachability panel, dependency probe calls, and explanatory coverage/count notes.
- Added the required IDS/IPS process flow with user identification, session recording, role/permission validation, ADD/EDIT/DELETE logging using the seven required field names, and administrator warning/notification.
- Replaced the operator guide with criteria-scoped sections and removed unrelated workspace guidance.
- Added a dedicated source contract and CI invocation for the scoped navigation, removed Overview diagnostics, and flowchart requirements. Removed obsolete contracts for the removed Overview dependency-health and Analytics workspace presentation.
- No database schema, authorization policy, Supabase RPC, production data, Render configuration, or deployment was changed. The flowchart documents the required process; it does not by itself prove that role/permission discrepancy detection or notifications are implemented in the backend.

## 2026-12-03 — Remove unrelated directory and session UI details

- Reduced the User Directory to account identity, assigned role, creation date, role-change action, per-user log history, and per-user session records. Removed operational duty status, account-status display, suspend/reactivate controls, and the separate suspension-history panel.
- Simplified session records to the session reference and recorded timestamps; removed assurance/expiry/validity commentary and cross-stack session notes. The session-to-System-logs action remains.
- Updated System logs labels and search wording to match the IDS/IPS workflow.
- Reworked the flowchart into distinct authorized and discrepancy branches: the authorized branch logs ADD/EDIT/DELETE with the seven required fields; the discrepancy branch prevents the operation and notifies the administrator.
- Updated directory, session, account-lifecycle, and IDS/IPS source contracts to protect the reduced scope. Existing protected backend lifecycle code is unchanged; the related website controls are no longer exposed.
- No production data or deployment changed. CI/build execution remains pending on the final PR head.

## 2026-12-03 — Finalize IDS/IPS-only Admin surface

- Updated the User Directory table to show only account identity, assigned role, creation date, and role actions. Removed account-status and operational-duty columns, suspension/reactivation actions, and suspension-history UI.
- Removed stale session notes and non-required validity/assurance fields from the per-user session display. Kept session identity, timestamps, pagination, and the System logs link.
- Changed the flowchart from a single linear list to an explicit decision followed by separate authorized and discrepancy branches.
- Updated System logs accessible names and search wording; kept application operation sources and session references.
- Replaced the old account-status UI contract with assertions that the website no longer exposes those controls while leaving protected backend functions untouched.
- Exact PR head and CI status are being refreshed; no test execution or build success is claimed until a workflow result is observed.

## 2026-12-03 — Remove remaining out-of-scope directory labels

- Removed the account-lifecycle source from the System logs filter and display it only as a generic administrative record if returned in the combined feed.
- Simplified Overview and empty-directory wording to avoid references to unrelated source integrations or demo-data behavior.
- System logs remain focused on application operations, users, and session references.


## 2026-12-03 — Consolidate Admin TOTP management and prevent duplicate mutations

- Kept the Settings page TOTP switch focused on enabling/disabling the account factor. Backup authenticator enrollment and removal remain in the existing Security → Account protection workspace, avoiding two competing backup-factor managers.
- Added synchronous in-flight guards to the Settings enrollment, verification, pending-factor cancellation, and disable handlers. This prevents rapid repeated clicks from starting overlapping Supabase Auth mutations before React state updates render.
- Updated the TOTP regression contract to require one canonical backup-factor manager, block enrollment when TOTP is already enabled, and assert the synchronous mutation locks.
- Branch: `fix/admin-totp-settings-toggle`; PR #383. Relevant commits: `a5c4b994e879b9d02603975f651e19797d0de601`, `c8e58fbc365fb061aca5bf2e27f3940f84aa5e2f`, `db51939f762d4a75022f8b9823cffc8bcf875355`, and `2bd8e9bac57cdffda206b2f673c815ae93802fcf`.
- Source inspection confirms one backup-enrollment entry point remains and all four Settings mutation handlers acquire/release the in-flight lock. Exact-head frontend review and read-only profile verification passed; RPC grant contract and QA are running; TACResQ CI is pending; Security is running. No new test/build pass is claimed for this latest head until those runs complete.
- No live Supabase Auth factors, user sessions, production data, Render configuration, or deployments were changed. Live administrator-account enrollment/disable/post-disable sign-in verification remains outstanding.


## 2026-12-03 — Restore the Security workspace entry point

- Restored the top-level Security navigation item and URL route so administrators can reach the existing Account protection workspace and its single backup-authenticator manager. This is required by the Settings TOTP guidance added in the preceding update.
- Updated the navigation contract and browser exercise to verify that Security is reachable and exposes live MFA status and the canonical backup-authenticator control. Updated the Admin technical-status guide to list Security in the primary navigation and identify the correct backup-factor location.
- Branch: `fix/admin-totp-settings-toggle`; PR #383; route restoration commit `a7f2bb20b180f877a07007e2099fd6f743b0ca69`; documentation correction `48a475effcb3522dab99af805b5ecca30f2d8f9e`.
- The exact-head Frontend Review and read-only profile verification passed at the route-restoration commit. TACResQ CI, RPC grant contract, QA, and Security were still running/queued at the time of this entry; the later documentation-only commit requires final status refresh. No live Auth factors, sessions, production data, Render configuration, or deployments were changed.


## 2026-12-03 — Repair stale Admin navigation regression assertion

- Exact-head TACResQ CI on route-restoration commit `a7f2bb20b180f877a07007e2099fd6f743b0ca69` exposed a stale directory-pagination contract that still prohibited the Security navigation item and expected the old four-route resolver.
- Updated the contract to require the restored Security route while continuing to prohibit the removed Analytics & reports and Data & continuity workspaces.
- Fix commit: `b2b6b1fb2f80d1811bfce0c5806fccbd9b88aa19`. The failing source-check result is recorded as **failed** on the prior head; a new exact-head CI run is required to validate the correction. No production or live Auth state was changed.


## 2026-12-03 — Admin TOTP/settings work merged and verified

- PR #383 (`feat(admin): add TOTP on/off control in security settings`) merged successfully at code head `f5c20d309558e6d5efa659516979139fc924f5ae`.
- All GitHub Actions workflows passed: TACResQ CI, TACResQ Security (Web and Android CodeQL), RPC grant contract, TACResQ Frontend Review, QA, and read-only profile verification.
- Admin source contracts passed, including workspace alignment/navigation, TOTP/AAL2 enforcement, frontend type-check/production build, real-browser Admin tests, RPC/table grants, and Render startup migration safety.
- Full local Supabase migration replay and clean PostgreSQL replay passed. Laravel/dashboard integration and runtime checks passed. Android debug/release builds, JVM tests, instrumentation compilation, and lint passed.
- Changes consolidated backup-authenticator management in Security → Account protection, restored the Security sidebar route, added synchronous guards to TOTP mutations, and repaired stale navigation/TOTP contract assertions.
- Reconfirmed that protected Admin RPCs validate the JWT session ID against the live `auth.sessions` row; restrictive audit policies also check session presence. No redundant MFA migration was needed.
- CodeRabbit's triggered review was still processing at merge time and had not returned findings or review threads. No live Auth factors, sessions, production records, Render settings, or deployments were changed.
- Remaining production acceptance: test TOTP enrollment, disable, global sign-out, and post-disable sign-in with a real administrator account; verify recovery email delivery and the Supabase redirect allowlist.


## 2026-12-03 — Refresh live Admin security-correlation diagnosis

- Read-only Supabase checks confirmed the connected TACResQ project is healthy and has applied the Admin session inventory, session revocation, trace attribution, investigation-feed, and device-security correlation migrations through `20261202203012`. The live investigation and device-security RPCs exist and include the expected session/trace sources.
- Exact-reference cross-source search is implemented in the website: Security events can pass trace/session/device references to System logs, and the investigation search clears previous filters before searching across sources.
- Live event coverage remains incomplete: `device_security_events` 0, `api_operation_logs` 0, `account_lifecycle_audit_logs` 0, `incident_claimability_logs` 0, `fcm_delivery_attempts` 0, and `auth.audit_log_entries` 0. Populated examples include app-action audit (34, all with trace/session IDs), incident assignment (8), incident status (13), chat upload (2), request edit (1), Admin audit (1), and user notifications (49).
- The separate external `auth_audit_logs` stream had 94 events in the preceding 24 hours, but is not mirrored into `auth.audit_log_entries` and therefore is not visible in the website's database-backed investigation feed. The live Edge Function inventory does not include `tacresq-device-verifier`, so the device-security event source has no deployed writer.
- Updated `docs/admin-portal-technical-status.md` and `docs/security/admin-session-security-correlation-live-findings-2026-11-27.md` to supersede stale November 27 deployment findings with the December 3 live snapshot.
- No production migrations, Edge Functions, secrets, Auth settings, sessions, Render configuration, or production records were changed. Remaining work that requires deployment approval: deploy and verify the device verifier; design an approved Auth audit-log ingestion adapter; decide whether an actual alert-rule engine and delivery workflow is required. Do not label exact-reference search as automated alerts.


## 2026-12-03 — Verify live Admin correlation sources and verifier deployment boundary

- Read-only checks against the connected Supabase project confirmed the session/trace migrations are present through `20261202203012`, and the live investigation/session/device-security RPCs exist with their expected source references.
- The live `api_admin_list_investigation_events` source union includes Auth audit mirror, account lifecycle, Admin audit, API operation, app-action, device-security, FCM delivery, incident history, and notification sources. The device-security reader returns trace and Auth-session references.
- Current live counts: app-action audit 34 (all 34 have trace + session IDs), incident assignment 8, incident status 13, chat upload 2, requester edit 1, Admin audit 1, notifications 49; device-security 0, API-operation 0, account-lifecycle 0, claimability 0, FCM attempts 0, and `auth.audit_log_entries` 0.
- The external Supabase `auth_audit_logs` stream has 94 entries in the preceding 24 hours, but is not mirrored into the database table used by the website investigation feed. Auth provider logs in the same window include email rate-limit 429s, one invalid-credentials event, and one-time-token-not-found events; this is provider rate limiting, not a separate per-account failed-password lockout.
- The live project has only `tacresq-notify` and `tacresq-incident-chat-download` deployed. The dedicated `tacresq_device_verifier` role and private routines exist, but `rolcanlogin=false`; the verifier Edge Function is not deployed and `device_security_events` remains empty.
- Deployment prerequisites are a controlled dedicated-role credential, `TACRESQ_DEVICE_VERIFIER_DATABASE_URL` configured for the hosted transaction pooler, `TACRESQ_PLAY_INTEGRITY_SERVICE_ACCOUNT_JSON`, and verified pooler `session_user`/TLS behavior. No secrets were read or modified.
- Updated the Admin technical status, live correlation findings, and task log. No production migration, role change, Edge Function deployment, secret, Auth setting, session, Render configuration, or production data was changed.


## SUPERSEDED / REMOVED 2026-12-08 — Previous requester-submitted account-deletion request workflow

> Historical implementation record only. The portal, request queue, request RPCs, and requester submission/withdrawal flow described below were removed from the current PR branch and must not be restored. The approved current scope is Admin-controlled terminal soft deletion with all database records retained.

- Added a public, authenticated request page at `/admin/?account-deletion=1`. It uses the signed-in user's own identity, shows request status/review notes, submits a typed-`DELETE` request, and permits withdrawal only while status is `requested`.
- Added caller-scoped client RPC wrappers with runtime response validation for request submission, status lookup, and withdrawal. The public page does not call Admin RPCs or access request tables directly.
- Added Admin → Account requests with paginated request list, requester and profile references, supplied reason, review timestamps/notes, immutable event timeline, and start-review/approve/reject actions. The UI requires a reasoned note for approval/rejection and confirms the action before invoking the protected RPC.
- Added custom navigation SVG and responsive styling for the new Admin workspace. Approval is explicitly not deletion execution.
- Expanded Android Help & guidance with notification/connectivity troubleshooting, duplicate-request avoidance, account-safety reminders, and practical issue-reporting guidance. The Privacy Notice now links to the public deletion-request route.
- Added `tools/test_admin_account_deletion_portal_contract.py` to the CI source checks.
- Branch: `agent/android-profile-security-workspace`; PR #416 only. Changes are committed on the existing branch.
- Release boundary: external route is source-implemented but not deployed or production-verified; the new migration is not applied to production; there is still no approved data-retention schedule or actual deletion executor/completion RPC. Admin approval only records approval for a separate processing step. No Auth identity, profile, incident, message, location, or audit data is deleted.
- Exact-head validation completed on `9586abd5ea6982096521b9fa8ba0304b5a3b41b1`: frontend type-check/build, account-deletion and Android Profile contracts, Admin requester/reviewer browser flow, local Supabase and clean PostgreSQL migration replays, Android debug/release APK builds, JVM tests, instrumentation-test compilation, and lint all passed. QA, Security/CodeQL, Frontend Review, RPC grant contract, and read-only profile verification workflows passed. Review threads are empty. Emulator/physical-device acceptance, production migration/deployment, approved retention policy, and the actual deletion executor remain outstanding. No merge or production change was performed.


## 2026-12-08 — PR #416 soft-delete correction and completeness pass

- Branch: `agent/android-profile-security-workspace`; PR #416 remains the only workstream.
- Implemented terminal `deleted` account status in a new migration. The implementation updates the existing private WebAuthn-protected Admin lifecycle function rather than replacing the public WebAuthn wrapper, preserving the required recent WebAuthn assertion and AAL2/TOTP checks.
- Added Admin account directory controls for suspend/reactivate/soft-delete. Soft deletion requires an operator reason and typed `DELETE`; the target must be a non-Admin account and cannot retain active response assignments.
- Kept all account and emergency-response data in place. The account status and immutable audit row are changed atomically. Deleted accounts remain visible in the Admin directory and cannot be reactivated through this workflow.
- Removed the former public requester portal, Admin request queue, request RPCs, request migration, and request-specific browser/source contracts. Profile privacy guidance now explains the retained-data soft-delete behavior without offering a submission control.
- Updated the migration history, callable inventory, Admin privilege contract, Android Profile source contract, browser flow, CI source check, security crosswalk, retention review, and UI master plan.
- Validation still pending on the exact latest commit. Do not merge or apply the migration to hosted Supabase until all mandatory exact-head checks pass and deployment is explicitly authorized.


## 2026-12-09 — PR #416 production migration applied

- Explicitly authorized production deployment of PR #416's terminal account soft-delete migration to the TACResQ Supabase project.
- Applied as live migration ledger version `20261208211825`; repository migration filename is aligned to this exact version to prevent a duplicate replay after merge.
- Post-apply verification confirmed the lifecycle columns and constraints, WebAuthn/TOTP-protected RPC wrappers, least-privilege function grants, and all 28 existing protected-write guard triggers. Existing profile counts remain unchanged (7 active, 0 suspended, 0 deleted).
- No account was suspended/deleted and no Auth identity or operational record was physically removed. Production security scan reported no critical issues; a pre-existing RLS-disabled private upload-reservation table remains a separate remediation item.

## 2026-12-09 — Consolidate Admin Settings layout styles

- Reviewed the current Settings component, AdminConsole preference lifecycle, route handling, and the existing Settings/Security source contract against the Admin IPS master plan.
- Removed the superseded card-heavy Settings CSS block and duplicate base navigation declarations; retained the keyboard focus indicator and the required overflow behavior.
- Kept the existing flat preference rows, compact Settings navigation, responsive horizontal navigation, and separate top-level Security route. Explicitly retained the Security workspace grid display after removing the older style block that had supplied it.
- Expanded `tools/test_admin_settings_navigation_contract.py` to guard against the removed decorative overview, duplicate navigation styling, lost keyboard focus, broken Security grid layout, and regressions in local persistence, cross-tab synchronization, and unsaved-change protection.
- Branch: `agent/admin-settings-css-cleanup`, based on `4bbf74890ac91371fddcbd2092af7e25c5c8f1fd`.
- Validation: pending exact-branch CI. No live settings, authentication configuration, database, production data, or deployment changes.

## 2026-12-09 — Fix final stylesheet override for Admin Settings

- Deeper cascade review found `AdminPageComposition.css` is imported after `AdminConsole.css` and was overriding the compact Settings tabs with a bordered, rounded pill container. It also overrode the flat Settings action alignment and content padding.
- Split Settings navigation rules from Data & Continuity navigation rules so the Settings page uses compact text tabs with an underline while the separate continuity navigation retains its existing pill treatment.
- Aligned the final Settings grid and action overrides with the intended flat layout; preserved responsive overflow, touch-safe horizontal navigation, and existing Security route behavior.
- Expanded the Settings contract to assert the effective last-loaded composition rules rather than only checking the earlier stylesheet.
- Validation: Settings source contract and Admin frontend build were successful on the prior PR head; this follow-up needs a fresh exact-head run. Manual visual review remains not run.

- Final alignment pass: restored explicit inline-flex centering for Settings navigation buttons after removing the older style block that had provided it. Added a regression assertion so the compact tabs remain vertically aligned.

- Screenshot review of the latest Admin browser capture found the page-level Settings glyph remained; removed only that decorative heading glyph while retaining the shared sidebar navigation icon.

- CI exposed a baseline test-script NameError in `test_responder_assigned_request_details_contract.py` (`dispatcher` was referenced although the dispatcher screen source is loaded as `review`); corrected the test variable without changing responder/dispatcher runtime behavior.
