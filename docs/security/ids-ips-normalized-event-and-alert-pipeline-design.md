# TACResQ IDS/IPS normalized audit and alert pipeline — design review

**Status:** Design proposal only. No database migration, event writer, alert rule, notification trigger, extension, secret, or production configuration is changed by this document.

**Review basis:** TACResQ master plan Sections 172–175 and 183; the current Admin audit-source inventory; the connected Supabase and Render state inspected on 2026-12-07; and the existing FCM queue/dispatcher implementation.

## 1. Goals and user requirements

The IDS/IPS feature must:

- Identify the user, assigned roles/permissions, and authenticated session involved in each operation.
- Record qualifying user operations with exactly these required fields: `session_id`, `log_id`, `actions`, `description`, `ip_address`, `timestamp`, and `device_used`.
- Restrict CRUD action values to `ADD`, `EDIT`, and `DELETE`.
- Keep each user's audit history attributable to that user and protected from client fabrication.
- Detect role/permission discrepancies when an operation or assignment is not applicable to the user's approved role set.
- Block unauthorized operations, record trusted evidence, and warn/notify administrators.
- Preserve an investigation history, with severity and deduplication. No numeric detection thresholds have been approved; do not invent them.
- Avoid automatic account suspension based solely on heuristic alerts.
- Avoid device fingerprinting or additional device telemetry that has not been documented and approved.

## 2. Verified current state

### 2.1 Role model mismatch

The live `public.profiles` table has one non-null `role` text column with a check constraint for `requester`, `responder`, `driver`, `dispatcher`, and `admin`. There is no `profile_roles`, `user_roles`, `role_assignments`, or `role_permissions` table in the public schema. The `profiles_duty_status_role_check` constraint also assumes one role per profile: responders/drivers require a duty status; requester/dispatcher/admin require it to be null.

The earlier user requirement allows one user to hold one or more roles. The current database and Admin role editor model only one role. This is a real schema/authorization mismatch; role-discrepancy detection must not pretend that the current single-role column represents a multi-role policy.

The known capability boundaries are:

- **Requester:** create and track their own request; edit/cancel only while pending.
- **Responder:** work on assigned incidents and update responder progress.
- **Driver:** handle assigned transport work and update transport progress.
- **Dispatcher:** monitor incidents, assign/release one to five field members, and update shared dispatch status.
- **Admin:** manage accounts, roles, security, and administration; admin remains separate from dispatcher and does not inherit dispatcher privileges.

These are capability boundaries, not eligibility criteria. No formal evidence/approval rule has been specified for who may be assigned responder, driver, or dispatcher roles, nor for which role combinations are permitted beyond keeping admin separate from dispatcher.

### 2.2 Audit and correlation evidence

Read-only live counts on 2026-12-07:

| Source | Rows | Rows with Auth session |
|---|---:|---:|
| `app_action_audit_logs` | 76 | 76 |
| `api_operation_logs` | 45 | 0 |
| `incident_status_logs` | 64 | 62 |
| `incident_assignment_events` | 14 | 14 |
| `admin_audit_logs` | 1 | 0 |
| `account_lifecycle_audit_logs` | 0 | 0 |
| `device_security_events` | 0 | 0 |
| `auth.audit_log_entries` | 0 | — |

All 45 API-operation rows had trace IDs; 41 were successful password sign-ins and 4 were rejected. PR #414 now records the provider-returned actor/session on future successful Android password grants through Render, when the returned user UUID matches the token subject and a valid session UUID is present. It does not backfill the 45 historical rows and does not cover Admin web direct Supabase Auth.

The 112 existing in-app notification rows are incident event types only. The current snapshot contains 20 incident-message notifications, 5 registered FCM tokens, and zero FCM delivery-attempt rows. The device registry/session/challenge/integrity sources are empty. The external Auth log stream is not mirrored into `auth.audit_log_entries`.

### 2.3 Delivery and deployment evidence

The deployed Edge Functions are `tacresq-notify` and `tacresq-incident-chat-download`; `tacresq-device-verifier` is not deployed. The older `tacresq-notify` function accepts only incident-created, incident-assigned, and incident-status events; it is not the canonical queue dispatcher and does not handle incident-message events.

The repository already contains a Laravel `FcmNotificationDispatcher`, `tacresq:dispatch-fcm` command, durable per-token delivery ledger, retry logic, and a signed internal dispatch endpoint. The connected Render workspace currently has only the Free TACResQ web service, with no Cron Job or Background Worker. Supabase Vault is installed, but `pg_cron` and `pg_net` are not installed. No FCM dispatch logs were found for the inspected 2026-11-30 to 2026-12-07 window.

The repository includes `docs/FCM_SUPABASE_CRON_TRIGGER.md`, which describes a one-minute, HMAC-signed Supabase Cron trigger for the existing Laravel endpoint. It is not configured in production. Enabling extensions, creating Vault secrets, and scheduling the job are production changes and require explicit approval.

### 2.4 Recent error-log interpretation

The preceding 24-hour Supabase unified-log inspection showed 2,081 Edge API requests and no HTTP 5xx responses. It included 19 HTTP 403 `bad_jwt` responses on `/auth/v1/user` and 8 HTTP 401 responses on notification/FCM RPC paths. Four PostgREST SQLSTATE 42501 entries were permission-denied calls to authenticated-only functions; a live privilege check confirmed `authenticated` has EXECUTE and `anon` does not. These outcomes do not justify broadening RPC grants. They are consistent with missing/invalid bearer tokens. Two SQL errors came from the management API query path, not the PostgREST application path.

## 3. Proposed data model

Keep the existing domain event tables as the operational source of truth. Add a separate append-only normalized IDS/IPS event record only after this design is approved.

Proposed logical record:

| Field | Meaning and trusted source |
|---|---|
| `log_id` | Server-generated immutable event identifier; never supplied by the client. |
| `session_id` | Supabase Auth session UUID from the verified request context; require it to match the actor and a valid Auth session. |
| `actions` | Enum limited to ADD, EDIT, DELETE; derived from the actual committed database mutation or trusted attempted operation, never from an arbitrary client label. |
| `description` | Bounded server-generated description from an allowlisted event type and safe identifiers; never raw request bodies, credentials, tokens, or message content. |
| `ip_address` | Read only from a trusted Auth session/network source. Do not accept arbitrary `X-Forwarded-For` or client JSON values. Apply a reviewed access and retention policy. |
| `timestamp` | Database/server-generated timestamp, not client time. |
| `device_used` | Explicit device-registry value when verified; otherwise a sanitized client-reported platform/browser label derived from Auth session metadata, clearly distinguished from verified hardware identity. Never fingerprint. |

Additional internal fields are needed for reliable correlation and source traceability:

- `actor_profile_id` and `actor_auth_user_id`
- `source`, `source_event_id`, `source_table`, and `target_record_id`
- `event_type`, `outcome` (success/denied), and a bounded `reason_code`
- `request_trace_id`, provider request ID where available, and event schema version
- a stable idempotency/deduplication key

The normalized record must be append-only. Authenticated clients must have no direct INSERT, UPDATE, or DELETE permission. Admin reads must use a protected AAL2-gated RPC with bounded pagination and per-user filters. Successful CRUD records should be written by database triggers in the same transaction as the mutation, so a committed mutation and its audit record cannot silently diverge.

### 3.1 IP and device provenance

Supabase Auth session metadata is a possible source for IP and user-agent context, but user-agent strings are client-reported and are not proof of device identity. The device registry and verifier are currently empty/unavailable. Therefore:

- Never infer a physical device from an IP address.
- Never call a user-agent string a verified device.
- Use a verified device-registry binding only after the verifier is deployed and the session/device binding is validated.
- Do not collect/store raw IP or user-agent data until access controls, purpose, and retention are explicitly reviewed.
- Missing source values remain null/“Not recorded”; do not fill them with guesses.

### 3.2 Successful versus denied operations

Successful CRUD mutations can be audited transactionally by database triggers on an explicitly enumerated allowlist of tables and columns. Existing domain events should be reused where they already provide a trusted actor/session and exact mutation semantics.

A denied direct Supabase RPC call is different: when the RPC raises an authorization error, its transaction rolls back, so an INSERT made inside that same transaction will roll back too. A browser-side “log this error” call is forgeable and must not be treated as trusted evidence.

To record denied privileged operations reliably, route the relevant Admin privileged operations through a trusted server-side proxy (Laravel or a reviewed Edge Function). The proxy must validate the caller's Supabase JWT and AAL2 state, forward the caller's identity to the existing authorization-enforcing RPC, observe the result, and write a separate denied-event record with a service-only credential after the failed transaction has ended. Do not replace database authorization with service-role bypass. Direct non-proxied operations remain outside this denial-capture guarantee until migrated or covered by an approved managed-log ingestion path.

## 4. Role assignment and authorization model

Before role-discrepancy alerts can be correct, the role cardinality mismatch must be resolved.

Proposed direction for review:

1. Introduce a normalized role-assignment relation so a profile can hold one or more active roles, with assignment/revocation history and the assigning administrator recorded.
2. Backfill each existing `profiles.role` value as one active role assignment.
3. Preserve the existing role column only as a compatibility/primary-role projection during a staged migration; authorization checks must move to the assignment relation before any legacy field is retired.
4. Move role-dependent duty status to a model that supports a person holding multiple roles without violating the current single-role check constraint.
5. Keep admin separate from dispatcher; do not implicitly grant dispatcher capabilities to admins.
6. Enforce the approved role-capability matrix in database RPCs/RLS and the trusted proxy. UI hiding is not authorization.

The assignment table must record the assigning actor, timestamp, reason, status, and source. Whether assignments require eligibility evidence, a second approver, or only an authorized administrator has not been specified. Do not invent that policy.

## 5. Security-event and alert pipeline

Proposed flow:

1. **Validate:** validate the authenticated user, session, current role set, and AAL2 requirement for privileged operations.
2. **Authorize:** evaluate the requested operation against the approved role-capability matrix and any approved role-eligibility rules.
3. **Execute or block:** allow the mutation only when authorization passes. A denied operation must not mutate operational data.
4. **Record:** successful CRUD events are written transactionally; trusted denied events are written by the server-side proxy after the denied transaction returns.
5. **Correlate:** connect event records using Auth session UUID, actor IDs, request trace ID, provider request ID, and verified device binding when available. Do not join on email, IP alone, or unverified client-supplied identifiers.
6. **Detect:** evaluate only explicit, versioned rules. No numeric thresholds are set until approved.
7. **Alert:** create a deduplicated alert record with rule ID, severity, evidence references, and investigation status. Do not auto-suspend accounts from heuristic signals.
8. **Notify:** insert a persistent `security_alert` in-app notification for active administrators. Keep the alert record as the source of truth; notification delivery failure must not erase evidence.
9. **Deliver push:** use the existing FCM queue/ledger and the signed dispatch endpoint. Do not revive the legacy direct-send Edge Function as a second delivery system.
10. **Monitor:** expose alert creation, deduplication, acknowledgement, FCM attempts, retry exhaustion, and worker health separately from security event counts.

### 5.1 Initial deterministic rule candidates

These are rule categories, not enabled production rules:

- **Role-capability mismatch:** a verified user attempts an operation outside every active role's approved capability set.
- **Role-assignment discrepancy:** an active role assignment fails the approved eligibility/approval policy. This rule is blocked until that policy exists.
- **Privileged-session failure:** an operation requiring AAL2 is attempted with an invalid/missing session or insufficient assurance.
- **Repeated denied operations:** repeated trusted denials for the same actor/session/operation. Threshold and time window are intentionally unspecified.
- **Device trust failure:** a verified device binding or integrity check fails. Blocked until the verifier is deployed and produces trusted events.

The alert must preserve the source evidence and the rule version used. Deduplicate repeated evidence without suppressing materially new events. No alert rule may automatically change account role, suspend an account, revoke a session, or delete a device binding.

## 6. Notification delivery design

- Persist alerts and in-app notifications in Supabase. The Admin notification center must distinguish a security alert from an incident update and link to the corresponding investigation record.
- Deliver push using the existing Laravel queue and per-token ledger, which already supports generic event types and retry classification.
- Do not rely on `tacresq-notify` for this feature; the deployed legacy function handles only three incident event types.
- The existing Supabase Cron design is the best-fit candidate for the current Free Render service, because it wakes Render only when due work exists. It requires enabling `pg_cron` and `pg_net`, storing the HMAC secret in the already-installed Vault, and scheduling the signed endpoint. This is a production configuration change and must not be applied without explicit approval.
- The persistent in-app inbox remains authoritative when FCM is delayed, disabled, or unavailable. Push must never be the sole emergency-delivery channel.

## 7. Implementation phases

| Phase | Work | Gate |
|---|---|---|
| A. Resolve role model | Approve one-role versus multi-role representation, role combinations, eligibility evidence, and duty-status semantics. | User policy approval |
| B. Approve audit contract | Approve exact source tables, IP/device provenance, privacy access, and retention. | Backend design approval |
| C. Add normalized event schema | Add append-only table, indexes, RLS, protected AAL2 read RPC, migration replay tests. | Phase B complete |
| D. Add trusted writers | Transactional CRUD triggers and a trusted Admin-operation proxy for denied actions. | Threat-model review |
| E. Add detection and alerts | Versioned rules, severity, dedupe, investigation history, no auto-suspension. | Rule approval and tests |
| F. Add notification fan-out | Admin in-app notification and event-to-alert navigation. | End-to-end tests |
| G. Enable FCM dispatch | Configure approved scheduler, secret, rate limit, retry monitoring, and dedicated test device. | Explicit production configuration approval |
| H. Verify live | Exercise allowed/denied operations, multiple-role cases, session correlation, alert dedupe, and delivery. | Exact-head CI + deployment + controlled test account/device |

## 8. Acceptance tests

- Valid single-role and multi-role profiles receive only the capabilities of their active approved roles.
- Admin never receives dispatcher privileges implicitly.
- A role assignment that violates the approved eligibility policy is blocked, logged, and administrator-notified.
- A denied operation leaves operational data unchanged and produces one trusted, correlated security event.
- A successful ADD/EDIT/DELETE operation and its audit event commit atomically.
- The required seven fields are present; actions are only ADD/EDIT/DELETE; timestamps and log IDs are server-generated.
- A client cannot fabricate actor ID, session ID, IP address, device identity, action, or event outcome.
- A session ID is joined only to its verified Auth user/session; invalid or missing session IDs do not inherit another user's identity.
- IP and device fields are populated only from the approved source; absent values remain unavailable.
- Alerts are deduplicated, preserve source evidence and rule version, and support acknowledgement/investigation history.
- Repeated-denial rules use only approved thresholds; no hidden numeric threshold is introduced.
- FCM retry, invalid-token cleanup, worker wake-up, and delivery-ledger updates are verified with a dedicated test account/device.
- In-app notifications remain available when push delivery fails.

## 9. Decisions required before implementation

1. **Role eligibility:** what verified criteria make a profile eligible for responder, driver, or dispatcher assignment? The capability boundaries are known, but eligibility evidence/approval rules are not.
2. **Role combinations:** confirm whether multiple active roles are allowed as previously requested, and whether admin may coexist with any operational role other than dispatcher. Admin must remain separate from dispatcher.
3. **IP/device retention:** approve the retention period and who may view raw IP and sanitized client/device metadata.
4. **FCM scheduler:** explicitly approve enabling `pg_cron` and `pg_net`, storing the HMAC secret in Vault, and creating the recurring signed dispatch job.

Until these decisions are approved, keep the current live database and notification configuration unchanged. Do not claim the IDS/IPS logging or alerting requirement is complete.
