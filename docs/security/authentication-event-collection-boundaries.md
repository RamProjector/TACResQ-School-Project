# Authentication event collection boundaries

## Decision

Do not treat Laravel's `/login` and `/register` routes as the system-wide authentication audit source. Android password sign-in now passes through the Render Supabase Auth proxy, while Android signup, logout, password recovery, MFA, and other Auth lifecycle operations remain direct Supabase Auth flows. The Admin web portal also authenticates directly with Supabase Auth. The Render password-sign-in proxy adds one bounded metadata event source, but it does not provide complete authentication-event coverage.

This document records the repository-level implementation boundary and the safe sequence for extending authentication-event visibility. The Laravel/Sanctum adapter emits bounded metadata-only operation events through the existing server-side logger. The Render bridge also records metadata for Android password sign-in; direct Android and Admin web Auth operations remain separate sources. These records do not establish complete authentication-event coverage.

## Verified client and server paths

| Surface | Current authentication path | Audit implication |
|---|---|---|
| Android | `SupabaseTacApi.login()` calls Render `POST /api/supabase/auth/login`, which forwards the password grant to Supabase Auth; `register()` calls `auth/v1/signup` directly. Refresh, logout, recovery, and MFA remain direct Supabase Auth operations. | Password sign-in produces a metadata-only `supabase` / `auth.sign_in_with_password` event through the Render audit logger. Other direct Auth operations do not pass through that logger. |
| Admin web | `Home.tsx` calls `getSupabase().auth.signInWithPassword()`; the Supabase client persists and refreshes its session. | Sign-in and session lifecycle events are not written by the Laravel audit logger. |
| Laravel adapter | `POST /login`, `POST /register`, `POST /logout`, `POST /logout-all`, and `POST /change-password` are implemented in `backend/src/routes/api.php`. | These routes now emit `laravel_auth` metadata events for successful outcomes and selected credential/rate-limit rejections. They cover this adapter only; they do not prove that active Android or web authentication uses these routes. |
| Laravel Supabase bridge | `SupabaseBridge::signInWithPassword()` forwards the Android password grant and records `auth.sign_in_with_password`; a successful provider response now contributes its matching Auth user UUID and signed `session_id` to the audit row. `getUser()` continues to validate caller-supplied tokens before attributing their user/session. | Successful Render-proxied password sign-ins can now correlate to subsequent app-action events carrying the same Auth session. Rejected attempts remain unattributed; this still does not cover direct signup, refresh, sign-out, recovery, MFA, or Admin-web direct Auth events. |

## Existing event sources are not interchangeable

## 2026-12-07 — Correlate successful Android password-grant audit events

The Render Supabase Auth proxy now captures `actor_auth_user_id` and `auth_session_id` for a successful password-grant event when the Auth response includes a valid user UUID and a token whose `sub` matches that user and whose `session_id` is a valid UUID. The token is returned by Supabase Auth over the same trusted HTTPS request; the bridge does not use the submitted email, store credentials/tokens, or make an additional Auth request. The existing audit writer reads these request-scoped attributes when it writes the metadata-only `auth.sign_in_with_password` event.

A rejected login has no authenticated session and remains unattributed. A successful response with a missing/malformed user/session claim, or a mismatched token subject, remains unattributed rather than guessing. Existing historical rows are not backfilled because the original records do not contain trusted actor/session evidence.

This improves correlation only for new Android password sign-ins routed through Render. Admin web sign-in, Android direct Auth signup/refresh/sign-out/recovery/MFA, and direct PostgREST operations remain separate sources. The change does not create security alerts or notifications. It is repository code only until the corresponding backend deployment is approved and verified.

- `api_operation_logs` is metadata-only operation telemetry. Its `laravel_auth` provider now records Laravel/Sanctum login, registration, logout, logout-all, and password-change outcomes; this remains a source-scoped adapter record, not a complete authentication-event ledger or a general business-action ledger.
- `admin_audit_logs` currently records administrator role changes. It is not a general account-security history.
- Supabase Auth's own audit/event facilities are the natural source to investigate for direct-client authentication lifecycle events. Their persistence, event coverage, retention, exportability, and access controls must be verified in the actual project configuration; repository code alone does not establish those live settings.
- Incident status/assignment history and FCM delivery attempts remain operational records, not authentication events.

## Required event coverage

The eventual security-event model should distinguish at least:

1. Authentication success and failure, including the event source and a stable event time.
2. Signup completion and relevant signup rejection outcomes.
3. Session refresh/revocation and sign-out outcomes where the provider exposes them.
4. Password recovery/change events where the provider exposes them.
5. Authorization denials and privileged-operation rejections at the enforcement point.
6. Administrative privilege changes and security configuration changes.

Not every provider exposes every event with the same semantics. Preserve the provider's original event type and source; do not manufacture a success/failure event from an unrelated health probe or infer a user identity from an unverified client payload.

## Safe implementation sequence

### Phase 1 — verify the provider source

Before building a new sink or dashboard, verify in the Supabase project:

- Which Auth events are emitted for password sign-in, signup, token refresh, sign-out, and recovery.
- Whether Auth audit events are persisted, where they are stored, and what retention applies.
- Whether the available event stream covers both Android and browser clients.
- Which project roles can read the records and whether access is auditable.
- Whether event export or a database-side integration is available on the currently approved plan.

Record the verification date and configuration evidence. Do not assume a provider feature is enabled because the project uses Supabase Auth.

### Phase 2 — use a trusted server-side collector

If the provider exposes a supported event hook or persisted event source, ingest it through a server-controlled path. Never put the Supabase service-role/secret key in Android, browser code, runtime-config JSON, or a public build artifact.

Normalize only safe metadata, such as:

- provider and original event type;
- event timestamp and ingestion timestamp;
- outcome, when the provider supplies one;
- provider event/request identifier, when available;
- actor Auth UUID, only when authoritatively supplied by the provider;
- source category (for example, Android, browser, or unknown) only when trustworthy;
- a server-generated correlation identifier when a reliable request correlation exists.

Do not store passwords, access/refresh tokens, authorization headers, full request/response bodies, exact GPS coordinates, incident narratives, chat content, or unnecessary contact details in security-event records.

### Phase 3 — preserve source boundaries

Keep provider authentication events, application authorization/security events, administrator audit events, and emergency operational history as distinct event classes with explicit source labels. A unified read-only investigation view may correlate them, but must not imply that one source contains records it does not collect.

### Phase 4 — cover server-enforced actions

**Laravel/Sanctum adapter implementation added 2026-11-29:** the five routes now emit `provider=laravel_auth` operation events for successful login, registration, logout, logout-all, and password change, plus rejected invalid credentials, duplicate registration, incorrect current password, and explicit rate-limit responses. Events use the existing bounded, fail-open server-only writer and include only operation/outcome/status/duration/correlation metadata. The event deliberately has no local Laravel user ID or email because no immutable mapping to Supabase Auth UUIDs exists. The provider CHECK constraint is extended by forward migration `20261129120000`; clean replay executes `tools/test_laravel_auth_operation_audit.sql`. Laravel feature tests assert event outcomes and absence of credential/identity payload fields.

This does not capture validation exceptions rejected before route decision points, failures before the route closure executes, or every middleware denial. It does not instrument Android direct signup/logout/password-recovery/MFA flows, Admin-web direct sign-in and session lifecycle, refresh-token lifecycle, provider MFA events, or direct Supabase authorization denials. Keep those as separate provider-source and enforcement-boundary work; do not infer missing events or identity.

**Admin step-up extension added 2026-11-29:** the Laravel local Admin reauthentication middleware now records success, invalid/malformed credential rejection, role/suspension denial, and rate-limit outcomes as `laravel_auth` / `auth.admin_reauthentication` metadata events. The same bounded fail-open writer is used. It intentionally does not persist the local Laravel numeric user ID as a Supabase Auth identity, nor the password/TOTP input. Tests cover successful step-up, invalid TOTP, and throttled attempts. These events prove only the local Laravel Admin step-up result; they do not represent Supabase TOTP/AAL2 events in the Admin web client.

For direct Supabase RPC and PostgREST paths, record authorization denials at the trusted database/API enforcement boundary. A client-side error toast or browser callback is not authoritative evidence that a privileged action was denied.

### Phase 5 — validate operational safety

Before enabling any new collector:

- Bound network timeouts and payload size.
- Ensure telemetry failure cannot block SOS creation, assignment, status updates, or other emergency workflows.
- Define retry/duplicate handling without creating unbounded queues.
- Apply least-privilege read access, retention, and tamper-resistance controls.
- Test both success and rejection paths, missing provider configuration, event-source outage, and duplicate delivery.
- Clearly label missing or unavailable event sources as unknown; never present missing data as zero events.

## Explicit non-goals

- No new client-side service key or direct client write access to a privileged event table.
- No claim that the existing Admin Audit Logs page contains all authentication or security events.
- No migration or production configuration change in this documentation commit.
- No replacement of incident status/assignment history or FCM delivery records.
- No assumption that Supabase Platform Audit Logs or any paid-tier feature is available or enabled.

## Repository evidence reviewed

- `app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt`
- `backend/web/src/pages/Home.tsx`
- `backend/web/src/lib/supabase.ts`
- `backend/src/routes/api.php`
- `backend/src/app/SupabaseBridge.php`
- `backend/src/app/ApiOperationAuditLogger.php`
- `docs/API.md`
- `supabase/migrations/20261122050811_api_operation_audit_and_fk_indexes.sql`

This is a source-code review, not verification of the live Supabase project's Auth log configuration or retention settings.


## 2026-11-29 — Live Supabase Auth audit-source verification

A read-only check of the connected `TACResQ-School-Project` Supabase project established the following:

- The project is active and healthy in `ap-southeast-1`.
- The provider-owned `auth.audit_log_entries` table exists but currently contains **zero rows**.
- The Supabase unified log stream exposes an `auth_audit_logs` source. A last-24-hour aggregate returned two events: one `token_refreshed` and one `token_revoked`, both timestamped 2026-11-28 11:34:33 UTC. No user IDs, email addresses, IP addresses, or user-agent values were retrieved for this check.
- These external log-stream records are distinct from rows persisted in `auth.audit_log_entries`. The existing Admin investigation SQL adapter reads the Postgres table; it therefore does not currently ingest the two external-stream records.

Supabase documents that Auth audit events are available in external log storage, while Postgres persistence is an optional setting controlled under Authentication → Audit Logs. See the [Supabase Auth Audit Logs documentation](https://supabase.com/docs/guides/auth/audit-logs).

**Disposition:** the project has an external Auth audit log source, but Postgres-backed Auth event persistence is not demonstrated by the current database state. Do not claim the Admin investigation feed provides complete Supabase Auth history. The database-persistence toggle, retention, and event coverage must be verified in the project dashboard. This check did not change that setting, create a log drain, deploy a collector, or alter production schema/data.

**Next implementation gate:** after owner approval of an ingestion destination and retention policy, choose either (a) enable the supported Postgres audit-log storage option and verify new rows arrive, or (b) configure an approved log drain/collector. Then add a bounded, source-preserving reader that correlates only provider-authoritative user/event/request identifiers and excludes unnecessary IP/user-agent/payload data. Do not attempt to query the external log stream from application code using ChatGPT-only connector credentials.

## 2026-11-29 — Suspended local Sanctum access-denial events

The Laravel account.active middleware now emits a metadata-only laravel_auth / auth.suspended_account_access rejected operation event whenever an already-authenticated local Sanctum account is denied because its current account state is suspended. The event uses the existing server-only, bounded, fail-open audit writer. It deliberately does not identify the local Laravel account as a Supabase Auth UUID and does not include email, local user ID, credentials, token material, or request payloads.

The middleware denial remains authoritative even if audit delivery is unavailable: the event write cannot turn a suspended request into an allowed request or make SOS/dispatch functionality depend on the audit service. The feature test exercises the real middleware route and asserts the metadata-only event contract; the source contract requires this denial instrumentation.

This source does not capture unauthenticated requests rejected before Sanctum resolves a user, every framework-level exception, direct Supabase Android/browser Auth events, or all direct database authorization denials. Those remain separate collection boundaries; no completeness claim is made.


## Android Supabase password sign-in proxy

Android password sign-in now calls the Render API route POST /api/supabase/auth/login. The route applies the trusted source-IP ceiling and the per-normalized-email-plus-source failure bucket before forwarding credentials to Supabase Auth. The response is the original Supabase session; this route does not create a Laravel user or Sanctum token.

Only password sign-in is proxied. Signup, logout, password recovery, MFA enrollment/challenge, and normal Supabase RPC calls remain on their existing Supabase paths. The optional Render RPC bridge remains a separate opt-in transport.

The Render route accepts the Cloudflare-overwritten CF-Connecting-IP header only and fails closed if it is missing or invalid. It does not fall back to caller-controlled X-Forwarded-For. Audit events record provider, operation, outcome, HTTP status, duration, provider request ID, error code, and request correlation only; email, password, access token, and refresh token are not recorded.
