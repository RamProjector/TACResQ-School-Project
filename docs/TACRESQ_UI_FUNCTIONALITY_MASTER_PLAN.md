## Section 73 — service-role default ACL and trusted writer inventory

### 73.1 Read-only catalog finding

A read-only catalog review found broad schema-scoped default ACL entries for `postgres/public` and `supabase_admin/public`. These defaults grant future-object privileges to `anon`, `authenticated`, and `service_role`, including table DML, sequence USAGE/SELECT/UPDATE, and function EXECUTE. The effective-privilege snapshot found that `service_role` had at least one DML privilege on **20 public tables**. This is a point-in-time catalog snapshot, not a statement that every role can access every row or that every grant is used by an active writer.

Default privileges apply to objects created by the relevant owner and are not retroactive. They must be interpreted alongside object ownership, RLS, function security mode, PostgREST exposed schemas, and the trusted application writer that actually uses each relation.

### 73.2 Trusted writer inventory

| Writer / path | Repository evidence | Boundary / decision |
|---|---|---|
| `ApiOperationAuditLogger` | Laravel metadata-only API-operation writer records bounded provider/operation/outcome metadata through the server-side Supabase bridge. | Retain the server-only credential boundary; no browser or Android service-role access. Confirm the exact table/column privileges required by the deployed writer before narrowing defaults. |
| `FcmNotificationDispatcher` | Laravel queue worker claims bounded delivery work, records per-token attempts, retry timing, lease state, and terminal outcomes. | Keep the queue/attempt-ledger path distinct from provider acceptance and device receipt. Preserve the required server-side read/write path while the exact relation/column map is verified. |
| `tacresq-notify` | A legacy active Edge Function uses a service-role client for direct FCM sends and does not use the canonical Laravel delivery ledger. | Do not add callers or enable duplicate delivery. Trace deployed callers before disabling or changing the function. |
| `api_record_location` | Legacy service-role location writer identified in the source/catalog review. | Keep separate from current v4/private SECURITY DEFINER location paths; verify callers and exact write requirements before changing grants. |
| Legacy incident v1/v2/v3 writers | Older service-role writer paths were identified and their public RPC EXECUTE paths are revoked by the reviewed branch migration. | Do not infer that the legacy paths are still callable merely because old source files remain. |
| Current incident v4/private SECURITY DEFINER paths | Current repository path uses protected private implementation and narrowly granted public entry points. | Preserve caller/session authorization and do not substitute blanket table grants for the RPC boundary. |

### 73.3 Why a blanket revoke is not safe yet

Do not revoke `service_role` from all public tables in one migration. The role is used by server-side API auditing, FCM queue/attempt processing, Storage and backup operations, and potentially external server consumers. The complete writer-to-table-to-column map and deployment caller topology must be established before changing effective privileges. The direct `service_role` INSERT on `public.incidents` remains under review; do not assume the old RPC EXECUTE path is still available.

### 73.4 Required integration proof

Column-only PostgREST PATCH behavior must be verified with an isolated disposable integration test before narrowing existing table-level grants. The test must prove the exact update-column allowlist, row filtering, trigger behavior, and server writer behavior under the intended role; catalog inspection alone is insufficient. Do not replace the existing broad grants until that integration test demonstrates that every required server-side path continues to work and unauthorized columns/rows remain inaccessible.

### 73.5 Deployment boundary

This section is an evidence inventory and staged least-privilege proposal, not an approved production migration. No hosted ACL, default privilege, table data, migration ledger, or deployment was changed during the review. Re-run the read-only catalog inventory and clean PostgreSQL 16/17 migration contracts after any future approved grant change. Obtain a complete writer map, owner approval, rollback plan, and hosted validation before rollout.

### 73.7 Applied migration source recovered — actor-role lookup volatility

The connected project's migration ledger records `20261125030354_make_actor_role_lookup_read_only_safe`. The source migration is now restored in the repository under that exact version identity. The hosted catalog was checked read-only: `private.tacresq_actor_role()` is **STABLE SECURITY DEFINER**, uses `search_path = pg_catalog`, filters to active accounts, and contains no row-lock clause.

The migration source is included for clean-replay reproducibility; it is not a new forward migration and must not be applied again to the hosted project. The runtime contract now distinguishes this non-locking read-only RLS helper from the separate VOLATILE profile-identity and mutation guards, which retain their explicit locking behavior.

### 73.6 candidate least-privilege service-role matrix (not yet migrated)

| Candidate area | Required next evidence | Current disposition |
|---|---|---|
| API operation audit | Confirm `ApiOperationAuditLogger` writes only its minimized audit relation/columns and that failures remain fail-open. | Candidate for narrow writer privileges after exact column and PostgREST behavior tests. |
| FCM delivery | Trace `FcmNotificationDispatcher`, its claim RPC, token reads, delivery-attempt writes, and any scheduler/worker caller. | Preserve the canonical Laravel queue path; do not widen client roles or activate a duplicate Edge Function path. |
| Legacy notification Edge Function | Confirm every deployed caller and whether it overlaps the Laravel queue. | Keep under separate deployment audit; do not revoke grants or disable the function based only on repository source. |
| Location / incident writers | Reconcile legacy `api_record_location`, retired v1/v2/v3 RPCs, and current v4/private routines. | Keep old EXECUTE revokes; do not blanket-revoke table privileges until all server writers and external consumers are mapped. |

Required phrases for this gate are intentional: `ApiOperationAuditLogger`, `FcmNotificationDispatcher`, `tacresq-notify`, `column-only PostgREST PATCH behavior must be verified`, and `do not replace the existing broad grants until that integration test`.

---


## 75. Admin session inventory loading cancellation

**Observed source defect (2026-11-28):** `AdminAccountSessions.tsx` already has a request-generation cancellation guard. Closing the expanded inventory increments the generation, clears its page/error state, and sets loading false so a late Supabase RPC response is ignored. The header's View/Hide sessions button was nevertheless disabled whenever `loading` was true. This made the existing cancellation path unreachable during the initial request and left the panel impossible to close until the request settled.

**Decision:** Keep the session inventory read-only and make the disclosure control available throughout the request lifecycle. A user may close the panel while loading; the request-generation guard invalidates the pending result. Do not abort or revoke an Auth session as a side effect of closing the UI. Pagination and retry remain guarded against duplicate requests.

**Implementation and regression contract:** PR #370 removes only the loading-based disabled attribute from the disclosure button. `tools/test_admin_session_inventory_ui_contract.py` asserts that the disclosure button remains actionable while loading and that the collapse path increments the request generation, closes the panel, and clears loading state. Existing stale-response guards remain the authority for ignoring late results.

**Acceptance:** The Admin can close the session inventory immediately after opening it, including while the read is pending. Reopening starts a fresh first-page request; an earlier response cannot repopulate a closed or newly opened view. The change does not modify the RPC, grants, session semantics, or any operational Android/SOS flow.

**Validation boundary:** Static contract and exact-head CI are required. A successful build/source test is not a manual browser acceptance run. No hosted Supabase/Render change is authorized or required for this UI-only correction.

## Section 76 — Global Admin device-security event stream

**Observed gap:** The Security workspace exposed device event history only after an administrator selected a device. The existing `device_security_admin_list_events(p_device_id, p_limit, p_offset)` RPC already supports a global query when `p_device_id IS NULL`; the SQL projection is bounded, newest-first, and protected by the existing Admin MFA and bound-session checks. No new table, RPC, policy, or event writer is required for the global view.

**Implementation:** The Admin Device Security workspace now loads the global stream independently from the device inventory and per-device history. It presents a separate Security events & alerts section with source timestamp, bounded pagination, event type, available account label, shortened device reference, severity, reason where the backend projection permits it, and Auth-session-termination semantics. Loading, empty, unavailable, retry, and pagination states are separate. Request-generation guards prevent older page responses from replacing a newer offset or an unmounted view.

**Interpretation and limits:** The view is a global browser over the existing `device_security_events` source, not a new IDS detection engine or a complete system-wide alert feed. Event severity is the trusted writer's classification, not a confirmed compromise verdict. Empty results do not establish absence of suspicious activity. It does not cover provider Auth logs, every direct Android/browser request, generic application exceptions, FCM receipt, or network-level intrusion telemetry. It does not automatically restrict, suspend, or revoke anything.

**Acceptance:** The Admin portal browser fixture supplies one synthetic global `suspicious_activity` event and verifies severity, reason, source display, and total count. Existing per-device history outage/retry coverage remains independent. Source contracts assert the null-device RPC call, pagination bounds, freshness/error/empty state, and stale-response guard. CI must be checked on the final exact PR head; browser fixtures use intercepted Supabase responses and are not hosted production acceptance.

**Deployment boundary:** UI and test changes only. No migration, grant, RLS policy, trusted writer, production data, Auth setting, Render setting, or deployment changed.

## Section 77 — Activity Log API failure and rejection quick views

**Observed requirement:** The Admin IPS requires a usable Errors investigation surface. The existing protected investigation feed already includes `api_operation_logs`, whose metadata projection contains outcome, HTTP status, duration, provider, operation, error code, and correlation references. The source is written by Laravel bridge/worker paths and does not cover direct Android/browser Supabase requests or all application exceptions.

**Implementation:** Added quick views to Activity Log for `API failures` and `API rejections`. They set the existing category to `operations`, source to `api_operation_logs`, and query to the exact recorded outcome token (`failure` or `rejected`). The operator can return to All activity and continue using the existing source/date/actor/target/incident filters and bounded pagination. No new table, RPC, schema, or grant was added.

**Coverage boundary:** This is a source-bounded investigation view, not a complete Errors console or real-time alerting service. It covers Laravel operation telemetry only; direct Android/browser Supabase and Storage operations, external Auth logs, and generic application exceptions remain outside the source. API-operation writes are best-effort. Zero rows do not establish that no errors occurred.

**Acceptance:** Chromium browser fixtures return separate synthetic failure and rejection records through the existing RPC and verify both quick views, their error codes, active state, and return to All activity. Source contracts verify the exact filter combination and coverage warning. These tests use intercepted fixtures and do not prove live telemetry ingestion.


## Section 78 — API operation audit sink configuration diagnostics

**Observed gap:** `ApiOperationAuditLogger` intentionally fails open when the server-side Supabase URL or secret is missing. Before this regression guard, that path could silently skip every API-operation audit write. The logger now emits one process-local, sanitized warning that reports only whether each required configuration value is present; it never emits the URL, key, or payload.

**Regression coverage added in PR #370:** `ApiOperationAuditLoggerTest::test_missing_audit_configuration_emits_one_sanitized_diagnostic_and_remains_fail_open` resets the process-local warning guard for deterministic testing, invokes the logger twice with a missing server key, asserts exactly one warning with boolean-only fields, and asserts no HTTP request is attempted.

**Operational boundary:** This proves the application code's missing-configuration diagnostic behavior under a test fixture. It does not reveal whether the connected Render service has the required secret, prove that a live audit write succeeds, or change runtime configuration. The writer remains fail-open so audit telemetry cannot block emergency/API operations. Hosted configuration and delivery acceptance remain separate gates.


### Section 78 follow-up — both missing audit sink configuration cases

The Laravel regression coverage now exercises both missing configuration dimensions independently: missing server key with URL present, and missing URL with server key present. Each case asserts a single warning with only the two boolean presence flags and confirms that no network write is attempted. This remains a code-level diagnostic test; it does not establish hosted configuration or successful delivery.


## Section 79 — Audit-sink read-denial diagnostic contract

The explicit read-only `tacru:dependency-health --live` probe of `api_operation_logs` now has a regression test for an HTTP 403 response. The test confirms that a denied table read is reported as `unavailable`, provider response details and both Supabase keys remain absent from CLI output, and the only audit-table request is the bounded GET of `?select=id&limit=0`. It also asserts that no POST, PATCH, PUT, or DELETE request is sent.

This is a diagnostic-contract test only. A successful GET proves reachability and SELECT permission, not INSERT permission or audit event delivery. A 403 does not establish why production access is denied; hosted configuration and grants must be investigated through the approved read-only/deployment process. The command remains fail-safe and returns a sanitized component status without exposing provider error bodies. No hosted database, secret, grant, Render configuration, or deployment was changed.


## Section 80 — Keyboard-safe Admin device revocation confirmation

**Observed accessibility gap:** The device-revocation confirmation used `role="dialog"` and `aria-modal="true"`, but did not move keyboard focus into the dialog, constrain Tab navigation to its controls, support Escape dismissal, or return focus to the initiating device action. An ARIA modal declaration alone does not implement modal keyboard behavior.

**Implementation:** The dialog now focuses its first available control when opened, traps Tab and Shift+Tab at the first/last focusable controls, and returns focus to the initiating revoke button when dismissed. Escape closes an unsubmitted confirmation but is ignored while the privileged revocation RPC is in flight. The explanatory text is associated through `aria-describedby`. Existing reason validation, MFA-protected server authorization, request serialization, and explicit warning that Auth sessions are not terminated remain unchanged.

**Acceptance:** The source-contract test asserts the focus-management and in-flight Escape guard. The Chromium Admin browser test verifies initial focus, Escape dismissal and focus restoration, both directions of the focus loop, and the subsequent reason-required confirmation flow. This test is part of CI and must pass on the exact final PR head. It is automated browser evidence, not a substitute for manual assistive-technology review.

**Deployment boundary:** Frontend and test changes only. No RPC, migration, privilege, policy, production data, Auth factor, device state, Supabase setting, Render setting, or deployment changed. Emergency SOS and dispatch flows are unaffected.


## Section 81 — Disposable Supabase CI config format compatibility

Supabase CLI 3.4.0 changed the default file created by `supabase init` from `config.toml` to `config.jsonc`. The local migration-replay workflow had pinned CLI 3.4.0 but still assumed that initialization produced TOML, causing its config preparation step to stop before starting the disposable local stack.

The CI workflow now converts only the generated, unlinked disposable config to TOML with the CLI's supported `supabase config convert --to toml --reason ci-or-deploy` command. It then applies the existing isolated local database-port override and validates the config. It does not read, link, or mutate hosted project settings. This change addresses CI tool compatibility; a fresh full local migration replay is still required before the migration path is considered validated.


## 82. Admin device-event request trace correlation (2026-11-30)

The global Admin Security Center previously showed device event type, severity, source, account/device reference, and timestamp, while the investigation feed independently supported W3C trace-ID search. The event reader did not return the trace ID, leaving operators unable to move directly from a device alert to related request-level records.

The follow-up migration `20261130120000_admin_device_security_trace_correlation.sql` replaces only the existing `device_security_admin_list_events(uuid, integer, integer)` reader. It preserves the shared Admin MFA guard, bound-device-session checkpoint, bounded pagination, minimized event projection, SECURITY DEFINER/search-path boundary, and authenticated-only execution grant. It adds `trace_id` only when the database-stamped value matches 32 lowercase hexadecimal characters; otherwise the value is null.

The web response validator accepts only null or a correctly formatted trace ID. The Security Center displays the value as **Request trace** and the browser fixture verifies that it renders. Operators can use this ID in the protected investigation feed to find records from the same request trace.

This improves request-level correlation only. It does not establish parent/child distributed tracing, identify a user or Auth session, authenticate a device, grant authorization, or prove compromise. Events without valid inbound trace context remain uncorrelated and are explicitly labelled unavailable. No production migration or deployment is authorized by this change; it remains staged in PR #370 pending exact-head validation and review.


## 83. Admin push-delivery investigation (2026-11-30)

The Activity Log now includes the server-only `fcm_delivery_attempts` ledger as a read-only operational source. The forward migration `20261130150000_admin_fcm_delivery_investigation.sql` extends the existing bounded Admin investigation reader; it preserves the Admin MFA/TOTP/AAL2 gate, existing pagination and filters, and authenticated-only EXECUTE grant. The projection includes only delivery status, notification and recipient references, attempt count, timestamps, and sanitized error code. FCM registration tokens and provider payloads are never returned.

The web client adds an **FCM delivery attempts** source and **Push delivery** / **Push failures** quick views. Failed, permanently failed, and invalid-token outcomes receive a normalized searchable failure event type while retaining the original ledger status in the details. This is delivery telemetry, not a business audit event. `sent` means the provider accepted the message; it does not prove handset receipt, display, or user acknowledgement. The view cannot start the worker, retry delivery, change recipient eligibility, or suppress emergency notifications. Render worker scheduling and physical-device delivery remain separate deployment gates.

The migration is repository-only and classified as unapplied in the migration inventory. No hosted Supabase schema/data, Render configuration, worker schedule, FCM credential, notification, or production deployment was changed. This implementation was committed without running tests at the user's request; migration replay, frontend build, and runtime behavior remain unverified.


## 84. Trusted Laravel role-denial capture (2026-11-30)

The shared Laravel API role-gate helper now writes a metadata-only `authorization.role_denied` event through the existing server-side API-operation audit sink before returning 403. It retains the local Laravel numeric actor identity in `actor_local_user_id`, distinct from Supabase Auth UUID and Auth session UUID fields. The Activity Log adds a **Role denials** quick view.

Existing Laravel admin re-authentication and suspended-account middleware also emit rejected operation events. These records are best-effort and only cover their respective Laravel paths. They do not establish complete denied-action coverage across direct browser/Android Supabase calls, PostgREST, every privileged RPC, unauthenticated requests, or non-Laravel middleware. The UI and Security inventory state these limits explicitly. No client-side denial logger was added.

No schema or hosted configuration was changed. The audit writer's live delivery remains unverified. Per user request, tests were not run; source/runtime behavior remains unverified.


## 2026-11-30 — Protected operator recovery evidence register

- Added migration `20261130170000_admin_recovery_evidence_register.sql` with an append-only evidence table and two TOTP/AAL2-protected RPCs: record an evidence event and read a bounded, provider-filtered history page.
- Actor identity is derived from `auth.uid()` and resolved to the current Admin profile; callers cannot supply an actor ID. Direct table access is revoked from public/anon/authenticated/service_role, with writes performed only through the protected security-definer function. No update/delete API is exposed.
- Added the Admin **Data & continuity → Backup & recovery** form and history list. Supported entries: backup created, checksum verified, isolated restore drill passed/failed, and recovery configuration reviewed. Providers: Supabase database, Storage, Auth/configuration, Render, FCM, and other approved systems. Checksum-verification entries require a SHA-256 digest.
- The register explicitly stores operator attestations, not provider verification. It does not inspect provider backups, compare a submitted digest with artifact bytes, measure backup freshness, prove an off-site copy, or independently validate a restore. Existing readiness indicators remain unverified until independent evidence is available.
- Updated the operator guide, Admin feature plan, and UI copy to distinguish the new append-only evidence record from provider-side backup/restore control.
- Migration history inventory updated in both expected/pending lists.
- **Testing intentionally not run**, per user request. Migration application, RPC behavior, frontend compilation, and browser workflow remain unverified. No production Supabase or Render changes were made.


## 85. Database-enforced immutability for recovery evidence (2026-11-30)

The recovery evidence register already revoked direct table privileges and exposed only an insert RPC, but its actor-profile foreign key used `ON DELETE SET NULL`. That meant deleting an administrator profile could rewrite a historical evidence row, contradicting the append-only description. The migration now changes that reference to `ON DELETE RESTRICT` and installs a table trigger that rejects every UPDATE and DELETE with SQLSTATE `55000`. The trigger function is SECURITY INVOKER with a fixed search path and no direct EXECUTE grants. Inserts through the existing MFA/TOTP-protected RPC remain unchanged.

This protects ordinary SQL/API mutation paths while the trigger is enabled; it is not cryptographic tamper evidence against a database owner or privileged operator who can alter the schema or disable triggers. Profile deletion is intentionally blocked while evidence references the profile; use the existing account deactivation/soft-delete lifecycle rather than deleting an actor with retained evidence. Migration remains staged in PR #370. No tests were run, and no production database was changed.


## 86. Recovery evidence URL and signed-link exclusion (2026-11-30)

The recovery evidence form and its database recording RPC now reject HTTP(S) URLs in both evidence references and operator notes. The table also enforces this restriction with CHECK constraints, so the policy is not limited to the browser. Operators must use approved non-secret identifiers (for example, a provider snapshot ID or an internal drill record ID), not signed Storage URLs, credential-bearing links, or URL query parameters. This reduces the chance that temporary access tokens are copied into a long-lived audit record. Existing evidence is not rewritten. No production migration was applied; no tests were run.


## 87. Recovery evidence response integrity

The Admin recovery-evidence client rejects malformed or internally inconsistent history before rendering it. Validation covers duplicate record IDs, strict event/provider allowlists, bounded printable non-URL references, bounded notes without HTTP(S) links, SHA-256 format and checksum-required semantics, actor-label bounds, valid observation/creation timestamps, and observation/creation times that do not exceed the server page observation by more than five minutes. This is client-side response validation in addition to the staged database constraints and protected RPC; it does not independently verify provider backups, artifact bytes, or restore success. No existing evidence is rewritten. Implementation commit: `db53567d60612f4ce36781e3f4d401d30884650e`.


## 88. Recovery evidence timeline ordering

The recovery-evidence client now enforces the protected reader's documented newest-first ordering, using descending creation timestamp and descending record ID as the deterministic tie-breaker. It rejects pages that arrive out of order rather than rendering a misleading audit timeline. It also rejects non-trimmed notes/actor labels and pre-2000 observation or creation timestamps. This validates response consistency only; it does not make offset pagination a tamper-proof archive or verify provider artifacts. Implementation commit: `90d9f474c6afd0547f737a2839e11e3ee5db41e5`.


## 89. Device-security inventory and event-history page consistency

The Admin device-security readers now validate the ordering guarantees already emitted by their protected PostgreSQL RPCs. Device inventory pages must be newest-first by registration timestamp with the UUID ascending as the deterministic tie-breaker; device event pages must be newest-first by event timestamp and descending event ID. Both readers reject records later than the page observation timestamp. Device-specific event reads also reject rows belonging to a different device. The device-history pagination UI checks the boundary between consecutive offset pages and refuses overlapping/reversed records or a page whose count is inconsistent with the already-loaded history. These checks prevent a changing or malformed response from being silently presented as a continuous security timeline; offset pagination still cannot provide a transactionally frozen snapshot during concurrent writes. Implementation commits: `be943ca80efefb25c860c17ef2a810885c344d6f` (typed RPC response validation) and `3bc8136460a8acebf59d0f2eaba1b1746a5bcafd` (history page-boundary validation). No tests/builds were run; no production database or service was changed.


## 90. Recovery evidence printable-input enforcement

The recovery evidence form now rejects ASCII control characters (including DEL) in both evidence references and operator notes before submission. This closes a browser-side validation gap where the prior reference pattern did not reliably represent the intended control-character range and notes were only length-bounded. Existing database URL exclusions, protected RPC validation, and server response checks remain in place. This is input hygiene, not secret detection or provider-artifact verification. Implementation commit: `89803235e6da07b7c6b10b0dbf01f7da998017d9`. No tests/builds were run; no production state was changed.


## 91. Role-change confirmation revalidates account lifecycle state

The User Management role-change confirmation now re-reads the selected account and requires both its role and account status to match the values shown when the confirmation dialog opened. If another administrator suspends/reactivates the account while the role dialog is open, the pending role change is abandoned, the dialog/reason are cleared, and the directory is refreshed for review. This closes a stale-confirmation gap without changing the protected role RPC or allowing role changes to be inferred from stale client state. Implementation commit: `ff9a30bab41db39df2d64dc7158fd472abf9dbe1`. No tests/builds were run; no production state was changed.


## 92. Attachment inventory missing-bucket visibility

The read-only incident-chat attachment inventory now returns one aggregate row even when the `incident-chat-attachments` bucket is absent. The new `bucket_exists` field distinguishes a missing bucket from an existing but empty bucket; previously the inner dependency on the bucket CTE suppressed the entire result row and made those two states indistinguishable. The query remains read-only and continues to omit object paths, reservation IDs, signed URLs, message content, and coordinates. Implementation commit: `225f94bdd816b60e7849fe0bfbee88b221d0cea5`. No live Storage inventory was queried and no objects or configuration were changed.

## 93. Recovery evidence operator-note database enforcement

A forward migration adds a `NOT VALID` CHECK constraint rejecting control characters in recovery evidence notes. PostgreSQL enforces the constraint for new and updated rows while preserving historical rows without an unapproved rewrite or backfill. This complements the form validation and ensures writes through the protected RPC or other database paths cannot persist new control-character notes. Existing historical rows are not certified by this constraint until a separately approved validation/backfill. Implementation migration: `20261130220000_admin_recovery_evidence_note_controls.sql`. The migration is staged in PR only and has not been applied to production. No tests/builds were run.


## 94. Recovery evidence reader character validation correction

Corrected the browser-side recovery evidence response validator to use actual ASCII control-character ranges (including DEL), rather than a double-escaped character class that could reject ordinary characters while failing to express the intended range. The reader now applies the printable-character check to evidence references, notes, and administrator labels. Its HTTP(S)-URL checks now use a correctly escaped slash expression. This is important for both accepting valid historical evidence and rejecting malformed or unsafe text from a compromised/malformed response. Implementation commits: `57866b8fe83560a1918997a55d89d08c4f264e2e`, `18398030012316fd97da49bd3b4d3e01a3c5ba76`, and `352164edb55f8ab761c860ee21b2921ce42cc8cc`. No tests/builds were run.


## 95. Activity Log full-export overlap rejection

The all-matching-events CSV export now tracks every exported event identifier across its page requests and aborts before creating a CSV if any later page repeats an identifier from an earlier page. The existing total-count and final-row-count checks remain. This detects common offset-pagination shifts that would otherwise produce a same-count export containing duplicates and omitted records. It does not create a transactionally frozen database snapshot; a concurrent replacement that preserves both count and unique identifiers can still evade client-side detection. Implementation commit: `aa344b8993ac776fb10320d8db5573ff37bdc3f3`. No tests/builds were run.


## 96. Recovery evidence actor identity validation

The recovery evidence response reader now validates the optional actor profile ID as either null or a positive safe integer, and requires the returned administrator label to be nonempty, trimmed, bounded, and free of ASCII control characters. This prevents malformed actor identity metadata from being rendered as trusted attribution. The record remains operator-attested; the reader does not independently authenticate historical provider evidence. Implementation commit: `de85046365cd975847691989d02e1cced64cf224`. No tests/builds were run.


## 97. Protected live incident-chat attachment inventory

Added `api_admin_incident_chat_attachment_inventory()`, a read-only SECURITY DEFINER RPC protected by the shared Admin AAL2/TOTP guard and executable only by authenticated callers. It returns aggregate counts for bucket configuration, object/message references, pending uploads, orphan candidates, metadata mismatches, unsupported MIME types, missing object references, and reservation state. It never returns object paths, reservation IDs, signed URLs, message content, coordinates, or object bytes. The Admin Data & continuity > Attachment safeguards view now loads this live snapshot and distinguishes a missing bucket from an empty bucket. The snapshot explicitly does not prove upload/download success, object-byte integrity, backup freshness, or restore integrity. Migration `20261130230000_admin_attachment_inventory_rpc.sql` and web reader/panel are staged in PR #370; no production migration has been applied. Implementation commits: `dab43a3f02754545c87041f0d01f55d0c876f3ae`, `33f64f182a30913d5e412240abc79fadec07715f`, `731bc59b2a8ce2f8be7e2e22775a21598634cc03`, `b390a37c3caf9e4e577f1fd24c75e4c15ffa29e4`, `38cf398fbeeef11237c851c0644b3216050fbf69`, and `a1da559fb9a1355fc95e96bf0593188087d892fb`. No tests/builds were run.


The live inventory's byte totals are serialized as decimal text to avoid JavaScript integer precision loss. The UI also exposes a detailed warning-signal breakdown for path ownership, message/reservation metadata, invalid path shape, size/MIME metadata, and reservation/object mismatches. Bucket-visibility iconography and the operator/help copy now match the actual live metadata scope; policy-definition checks, upload/download outcome telemetry, and byte hashing are not implied. Follow-up commits: `92db9f6d91ed1c1ec3a60b1a6a18d9f2dff4e7d8`, `5152d52ab194b21ce1b522cd87138aa1e4157695`, `c61054d7658371b61d7f614f32e018bc6ecc1262`, and `e7eee7700020d5588f21423f8c5c95386b1e4125`.


The live attachment inventory was extended to inspect the current Storage policy catalog without returning policy expressions or object-level data. It checks that the reviewed authenticated INSERT and SELECT policies exist with their required profile/membership predicates, detects additional permissive policies applying to PUBLIC/authenticated clients, detects additional buckets, and checks the expected private/5 MiB/JPEG-PNG-WebP bucket configuration. The UI reports a policy-contract status and folds policy drift into its warning state. This is a catalog contract check, not proof of every object's runtime authorization. Follow-up commits: `6e3f123befa2c6fc5e1e9984e3106f0eb953e57d`, `ea9552fac836938497dbe2623890c7b9b1c0df08`, `4f8f01c4ad35eaad134829b72b0c694c8824e3e9`, and `20fd3ef90f746ceba97f4b6d81ea772a88d3455b`.


## 98. Admin preference synchronization and security/session timeline integrity

Admin browser-local display preferences now synchronize across tabs without silently overwriting unsaved changes in the receiving tab. The receiving tab validates the preference payload and updates the account-directory page size only after accepting the remote saved state.

The device-security event timeline now validates positive integer event IDs (matching the RPC contract), newest-first event ordering, duplicate IDs, and adjacent-page boundaries using the device-event pagination offset. The Auth session inventory reader now validates nullable creation-time ordering, descending UUID tie-breaks, and exact agreement between the last returned row and the keyset cursor. These are response-integrity guards; they do not replace database authorization or provide snapshot isolation against concurrent source changes.

Implementation commits: `5f18dfb2b7ef83bab94f60e820869ddd0d261cb7`, `e7c11097b68285a215ac65bb6d325e1d90710b18`, `4bc701e6b1b60dda9cbba0e5bd3b9d20f1c8ad45`, `907737354dcf7cc76db19afac8a8de7905e07688`, `15756053aea17fde748fb5b8f149eaefa69b6ba4`, and `eec4648c1dbe4402bafa26a5c2a6e2b7e8026639`. Testing was intentionally not run; runtime compatibility and browser behavior remain unverified.



## 99. Device-security event export

The Admin Device security view now supports exporting the complete global event stream or one device's event history to CSV. The export reads protected event pages sequentially, caps output at 2,000 rows, requires stable reported counts and complete page sizes, rejects duplicate event IDs and broken newest-first chronology across page boundaries, and creates the file only after every reported row has been retrieved. Spreadsheet formula prefixes are neutralized and CSV values are quoted. The export intentionally omits account email addresses and exports only the event metadata already exposed by the protected reader.

This is a bounded offset-page export, not a transactionally frozen database snapshot. A concurrent source mutation that preserves the total count and does not produce duplicate IDs or chronology violations may still cause a same-count omission/replacement. The UI discloses this limitation. Implementation commits: `cf3367027567bca4ea533a9ee85e147cd4d695d7`, `f86c618b704bd4acc22228adc532017991a5e796`, `d72147e4716c7b850f3547ba2da6c74d99a84586`, and `ee05a8eacac3d309a912edfc7d6a4c141ddc8878`. No tests/builds were run.


The export control wiring was subsequently corrected, and a synchronous in-flight guard now prevents rapid double activation from starting duplicate privileged export reads. Follow-up implementation commits: `059d7f9542f74ee22843d9825d08a37a4861448c`, `be6894b9f35a4a60a56ecdcf690cbf418d4dc95d`, `bfd114a5986fc08298638d92310af0b541d9aaef`, and `47ced718d0ea0ff638755f3bbe1ef94a441ed199`. No tests/builds were run.

## 100. Laravel-mediated Supabase denial-code telemetry

The Laravel Supabase bridge now extracts only a provider-supplied machine error code from unsuccessful Auth `/user` and allowlisted PostgREST RPC responses. The code is accepted only when it is a string of 1–80 ASCII letters, digits, underscore, period, colon, or hyphen. Provider messages, details, hints, SQL text, response bodies, request bodies, and credentials remain excluded. The value is written to the existing metadata-only `api_operation_logs.error_code` field alongside provider request ID, operation, HTTP status, duration, and request correlation ID.

The audit table's local Laravel actor and verified Auth session columns were introduced by migrations `20261130100000` and `20261127050000`; this update does not duplicate those columns. A follow-up migration adds a positive-ID constraint for the local actor. This remains limited to requests that pass through the Laravel bridge. Direct browser/Android PostgREST denials do not pass through this code and are not newly claimed as captured. Implementation commits: `94421fc30ccdcd30f961d486f89c4b1a3294188c`, `9b1a9e474e245f2f988c3191aab8767667ea8f01`, `b616fd81311a80b5e97bfc736f5057cab3af015b`, `f47d956cf21873f63a2dd37d3d66919ba9552de5`, `a5bcdf7f71d61742da9c8e0b9aaadc28495667d7`, and `7e87a56de89abb15e093b93136868ed35527b5e1`. No tests/builds were run.


## 101. Trusted incident-chat upload event telemetry

A database trigger now records metadata when a new object row is successfully inserted into the `incident-chat-attachments` Storage bucket. The immutable, RLS-enabled event ledger records the authenticated actor UUID when available, bucket ID, metadata-declared size, MIME type, and server timestamp. It deliberately omits object paths, filenames, message contents, coordinates, signed URLs, and object bytes. A bounded Admin + TOTP/AAL2 RPC returns the newest events with a minimized profile label; the Attachment safeguards panel displays the latest ten and reports the total count.

This is prospective telemetry: it does not backfill uploads that predate deployment. It establishes a successful Storage object-row insertion, not a recipient download/open, byte integrity, or backup/restore. It does not yet capture downloads; those require a trusted Storage gateway/log-drain source rather than client assertions. Migration `20261130235000_admin_incident_chat_upload_telemetry.sql` is staged only and has not been applied. Frontend reader validates page bounds, event IDs, actor IDs, MIME, size, bucket, timestamp, and newest-first order. No tests/builds were run.


The Storage trigger is deliberately fail-open: if telemetry persistence fails, the attachment insert continues and a sanitized SQLSTATE warning is emitted. Consequently the event stream is best-effort and cannot be treated as complete without monitoring database warnings. This preserves the emergency chat upload path over telemetry completeness. Commit: `6a20b5d823085fb7a88264ef86738096c2ed6f4a`.

## 102. Activity Log integration for Storage uploads

The protected Admin investigation feed now includes `incident_chat_upload_events` as an Operations source, with a dedicated filter label in Activity Log. The source projects only event reference, linked profile identity when available, bucket, metadata size/MIME, and timestamp. It excludes object names/paths, message content, raw Auth UUIDs, and bytes. It is prospective and inherits the Storage trigger's fail-open semantics; a missing event is possible if telemetry persistence fails. It does not provide download/open evidence or byte integrity.

The migration recreates the latest FCM/session/local-actor-aware investigation function and adds the upload source to its allowlist and source union. Staged migration: `20261130235500_admin_investigation_upload_telemetry.sql`. No production migration applied; no tests/builds run.


Upload events now also retain the verified JWT `session_id` claim when present, with a dedicated partial index and Admin Activity Log technical-reference correlation. The claim is captured from the Storage request JWT context, never supplied as object metadata. The upload inventory reader validates the session UUID before exposing it. Commits: `9ce0de32192dfc10bacfca26230ef4c8966f3c56`, `9ac9faeb4a7b2e7c8fb3b50c111a2c1db41e3d0b`, `87da0e0b568cd06e7cd0f861f7388a414c8f0cd5`, `05dced0fd3a4cdba49203fcdb9eb7cdf796b0072`, and `4c08bd7f957eb017f16788bfd74d88850234be63`.

## Section 103 — Refreshable account Auth-session inventory

- Expanded Admin account details now expose an explicit Refresh action while the read-only Supabase Auth session inventory is open.
- Refresh reuses the current keyset cursor, retains the selected page, and is disabled while a request is in flight. Collapse still invalidates pending responses; refresh does not add session revocation or claim validity evaluation.
- This provides an operator-controlled way to retrieve a current snapshot without closing and reopening the account details panel.
- The inventory remains a point-in-time, read-only record list. Session validity, device identity, token expiry acceptance, and provider-side revocation are not inferred from the returned records.

## Section 104 — Device-security audit coverage wording

- Corrected the Activity Log coverage disclosure to distinguish repository code paths from deployed, end-to-end enforcement. The repository contains device-verifier, Play Integrity, and owner/Admin revocation code paths, but this does not establish hosted deployment, Android Keystore enrollment, physical-device execution, or complete client enforcement.
- The disclosure now states that registry revocation alone does not terminate Supabase Auth sessions or guarantee rejection of an already-issued token.
- Device-security event rows remain evidence that an event was recorded, not proof that a device was blocked or that all access paths enforce device binding.


## Section 105 — User Management activity history navigation

- Account suspension/reactivation history now has bounded “Load older events” pagination, using the existing protected lifecycle reader and total count. Duplicate IDs are suppressed when appending. Offset pagination is not a frozen snapshot, so concurrent lifecycle writes can shift later pages.
- Expanded account details now support refresh and pagination for the protected investigation timeline. The reader queries actor and target dimensions independently, merges events by event ID, sorts newest-first, and retains all unique candidates fetched from both pages before advancing offsets. This avoids silently discarding already-fetched rows between pages.
- The timeline remains limited to currently integrated investigation sources and is explicitly not a complete account history. It does not add client-authored audit claims or widen source permissions.
- No production changes. No tests/builds/lint/CI were run, as requested.

## Section 106 — Account activity pagination no-progress handling

- Per-account actor and target timeline reads now calculate their next offsets independently from the number of rows actually returned.
- If both source pages return zero rows while their reported totals still indicate more records, the timeline stops advertising another page and displays a refresh instruction. This prevents a repeated no-op “Load older events” loop after concurrent source changes or stale counts.
- If only one source returns an empty page, the other source can continue paging normally; the empty source is not treated as proof that the entire merged timeline is exhausted.
- The behavior remains best-effort offset pagination, not a transactionally frozen snapshot. No production changes. No tests/builds/lint/CI were run.

## Section 107 — Account lifecycle history paging correctness

- The lifecycle history reader now tracks the source offset independently from the deduplicated event list. Each page advances by the number of source rows returned, so duplicate suppression cannot make the next request repeat an earlier offset.
- Empty initial or subsequent pages with a non-zero reported remainder stop pagination and surface a refresh instruction instead of leaving a misleading “Load older events” action.
- The UI distinguishes unique events displayed from source rows consumed. This remains offset pagination and can still shift under concurrent writes; it is not a frozen history snapshot.
- No production changes. No tests/builds/lint/CI were run.

## Section 108 — Device-security history pagination safety

- Device-specific verification history maintains a source-row offset separately from the rendered event count. This prevents deduplication or concurrent source changes from repeatedly requesting the same page.
- Empty or overlapping pages stop further pagination and instruct the operator to reopen the history for a fresh paging position. Invalid or failed subsequent pages likewise stop unsafe retries at the same cursor.
- This remains best-effort offset pagination and is not a transactionally frozen snapshot. No production changes. No tests/builds/lint/CI were run.

## Section 109 — Trusted incident attachment deletion telemetry

- Added a server-side `storage.objects` AFTER DELETE trigger for the private incident-chat bucket. It writes an immutable metadata-only event containing verified actor/session context when available, bucket ID, metadata-declared size and MIME, and server timestamp.
- The ledger does not retain object paths, filenames, message content, signed URLs, or object bytes. Its trigger is fail-open to avoid making emergency attachment cleanup dependent on telemetry availability; database warning monitoring is therefore still required.
- A bounded Admin + AAL2/TOTP RPC exposes a strict newest-first page. The attachment safeguards panel shows deletion events separately from successful upload events and live object inventory.
- This does not record downloads, prove that a recipient opened an attachment, prove secure byte erasure, or verify cryptographic integrity or backups. The migration is staged only and has not been applied to production. No tests/builds/lint/CI were run.

## Section 110 — Global device-security event paging guard

- The global device-security stream enables its next-page action only after a full 25-row page when the source count indicates additional rows.
- If a short or empty page conflicts with the reported remaining count, further offset paging is paused and the UI asks the operator to refresh rather than skip records or repeat an unsafe offset.
- The global stream remains offset-based, not a transactionally frozen snapshot. No production changes. No tests/builds/lint/CI were run.

## Section 111 — Restore-drill evidence quality and actual backup tier

- The Admin recovery evidence register now requires a substantive operator note for both passed and failed restore-drill entries. The note must identify an isolated restore target and the review performed, and must contain at least 40 characters. This is an evidence-quality gate, not provider verification.
- Live Supabase organization metadata retrieved on 2026-12-01 reports the TACResQ project is currently on the Free plan. Supabase's current [Database Backups documentation](https://supabase.com/docs/guides/platform/backups) states that automatic daily database backups are provided on Pro, Team, and Enterprise plans. Free-plan projects should regularly export using the Supabase CLI and maintain off-site backups.
- The project does not currently have a confirmed encrypted off-site destination or a configured Supabase Management API access token available to this implementation. Therefore, automatic backup freshness, retention, and restore status cannot truthfully be reported or automated from the current repository integration. Do not infer backup availability from the database being healthy.
- Supabase database backups do not include Storage object bytes; attachment object protection requires a separate backup process and restore verification.
- No production changes. No tests/builds/lint/CI were run.
- A staged database CHECK constraint in `20261201020000_admin_recovery_restore_drill_note_guard.sql` enforces the same minimum note length and isolated-target/review context for new restore-drill records, including calls that bypass the browser UI. It is added `NOT VALID` so historical rows are not retroactively rejected; new writes are still checked.

## Section 112 — Activity Log export disclosure and recovery evidence paging

- Activity Log now accurately distinguishes the current-page CSV export (up to 25 loaded events) from the all-matching-events export (up to 2,000). The cap is rendered dynamically, and escaped newline artifacts were removed from the page layout.
- The recovery evidence register detects a short page that conflicts with the server-reported total, blocks further offset navigation, and asks the operator to refresh for a new position. This avoids presenting an empty/incomplete page as a valid continuation.
- Both remain offset-pagination flows and are not transactionally frozen snapshots. No production changes. No tests/builds/lint/CI were run.

## Section 113 — PostgreSQL-only encrypted backup automation

- A daily/manual GitHub Actions workflow and runner script now stage logical database backup automation for the TACResQ Supabase project. The workflow is scheduled daily at 02:00 Philippines time, is not triggered by pull requests, and pins Supabase CLI 3.3.0.
- The runner exports user-managed schema, row data, and custom PostgreSQL roles, creates the repository's SHA-256 manifest, encrypts the archive with age, uploads it to a private S3-compatible destination, and verifies the remote ciphertext by downloading it and comparing byte count and SHA-256.
- Required repository Actions secrets: `SUPABASE_DB_URL` (TACResQ Session pooler connection string), `BACKUP_AGE_RECIPIENT` (public age recipient only), `S3_ACCESS_KEY_ID`, and `S3_SECRET_ACCESS_KEY`. Required Actions variables: `S3_ENDPOINT_URL`, `S3_BUCKET`, `S3_REGION`; optional `S3_PREFIX`.
- Secrets, destination variables, private age key custody, and bucket retention have not been configured or verified. Therefore this is staged automation, not an active/verified backup service. The first successful scheduled run and an isolated restore drill remain required.
- Supabase CLI excludes managed `auth`, `storage`, and extension schemas. This implementation is deliberately database-only and does not back up Auth identities/MFA, Storage metadata/object bytes, attachments, or Render files. No production changes and no backup execution. No tests/builds/lint/CI were run.

## Section 114 — Backup connection and runner prerequisites

- The PostgreSQL backup runner now explicitly verifies Docker availability before calling Supabase CLI because `supabase db dump` runs pg_dump in a Docker container.
- The TACResQ Session pooler URL must explicitly carry `sslmode=require`, `verify-ca`, or `verify-full`; plaintext/prefer-only connection strings are rejected.
- Empty encrypted archives are rejected before object upload. The existing remote read-back size and SHA-256 verification remains mandatory.
- These source-level hardening changes do not activate the workflow. GitHub Actions secrets/destination variables, successful scheduled backup execution, and an isolated restore drill remain outstanding. No tests or CI were run.

## Section 115 — Admin directory email response minimization

- Added `20261201030000_admin_directory_email_masking.sql` after the existing phone-field minimization migration. The private Admin directory implementation continues to filter on the raw stored email internally but emits only a one-character masked hint in the RPC response. The browser and confirmation dialogs no longer receive the full email address.
- Retains the existing public AAL2/TOTP wrapper and private function EXECUTE restrictions. Existing phone removal remains in force.
- The source-contract regression assertions are authored but not run. The migration is staged in PR #370 only and has not been applied to Supabase. Do not claim the hosted Admin directory is masked until approved deployment and runtime verification.

## Section 116 — Activity Log export tooltip

- Corrected the “Export all matches” button tooltip so it displays the configured export cap dynamically instead of showing a literal JSX placeholder.
- Added a source-contract assertion; not run. No export behavior or backend logic changed.

## Section 117 — Activity Log source inventory contract

- Aligned the source-inventory contract with the twelve Activity Log readers currently represented in the UI. Added explicit expected entries for FCM delivery attempts and incident-chat uploads.
- Incident-chat deletion telemetry remains a separate Attachment safeguards reader, not an Activity Log source. The assertion was added but not run.


## Section 118 — Safe database-backup archive verification

- Added `tools/verify_database_backup_archive.py` to replace generic archive extraction in the PostgreSQL-only restore procedure. It requires exactly one each of the three SQL components and the manifest, rejects traversal/nested paths, duplicate entries, links and non-regular members, and writes only into a new or empty recovery directory.
- The helper verifies the embedded SHA-256 component manifest and project reference before declaring the decrypted archive structurally intact. The runbook now uses this verifier instead of `tar -x`.
- This is archive-structure and component-integrity verification only. It does not parse or execute SQL, validate extension/role compatibility, or establish that a database restore succeeds. An isolated restore drill remains mandatory. No backup was executed and no tests/builds/lint/CI were run.


## Section 119 — Explicit activation gate for PostgreSQL backup schedule

- The scheduled/manual database-backup job now requires the repository Actions variable `POSTGRES_BACKUP_ENABLED` to equal the exact string `true`. Before setup is complete, the workflow skips the job rather than generating recurring expected failures or appearing to perform a backup.
- The runbook documents the owner-controlled activation sequence after the destination, credentials, and offline age private-key custody are ready. Enabling the variable is not proof of a successful backup; a successful upload/read-back verification and isolated restore drill remain outstanding.
- No secrets were configured and no backup was executed. No production database changes. No tests/builds/lint/CI were run.


## Section 120 — Attachment safeguards concurrent-refresh and error privacy

- The live inventory, upload-event, and deletion-event readers now share a refresh generation guard. Only the newest refresh may publish results; unmount invalidates pending responses so stale asynchronous work cannot overwrite newer state.
- Each data source continues to fail independently. Provider/PostgREST exception messages are not rendered to the Admin UI; the operator receives a generic access/connection retry instruction instead.
- This is frontend race and error-disclosure hardening, not additional telemetry coverage or proof of attachment integrity. No tests/builds/lint/CI were run.


## Section 121 — Recovery evidence backend error privacy

- The recovery evidence register now returns generic access/connection guidance for unexpected read/write failures rather than rendering raw Supabase/PostgREST exception messages.
- Client-side validation errors remain specific, so operators can correct invalid evidence references, hashes, notes, and timestamps without seeing backend internals.
- This is UI error-disclosure hardening only; it does not change the append-only evidence RPC or provider-verification limitations. No tests/builds/lint/CI were run.


## Section 122 — Admin Console backend error disclosure

- Admin Console read surfaces (authentication activity, overview activity, account timelines, lifecycle history, analytics, and the account directory) now display bounded access/connection or refresh guidance rather than raw provider/PostgREST exceptions.
- Role and account-status mutation failures likewise use generic operator guidance. The compare-and-set conflict case remains distinguishable and refreshes the directory, without echoing the backend exception string.
- This reduces accidental disclosure of provider/schema internals through privileged UI error surfaces; it does not change backend authorization or mutation behavior. No tests/builds/lint/CI were run.


## Section 123 — Activity Log error disclosure

- The investigation feed, account lifecycle history, and all-matching CSV export now use bounded failure messages rather than exposing raw Supabase/PostgREST exception strings.
- Filter validation and pagination-specific messages remain available; only unexpected backend failure details are suppressed.
- No Activity Log query scope, export behavior, cap, or audit-source coverage changed. No tests/builds/lint/CI were run.


## Section 124 — Authentication session cursor progression

- The protected Auth-session reader validates input cursors before issuing the RPC and rejects continuation cursors that repeat or move backwards in the newest-first ordering (creation timestamp descending, session UUID descending, null timestamps last).
- This complements exact last-row/cursor matching and within-page duplicate detection, preventing a faulty or stale backend page from trapping operators in a repeated Next-page sequence.
- The UI remains read-only: this does not assess live token validity or revoke Auth sessions. No tests/builds/lint/CI were run.


## Section 125 — Device verification history paging consistency

- Per-device verification history only offers a continuation page after a full 50-row first page. A short first page with a larger reported total pauses paging because offset continuation could skip rows.
- Each older page must preserve the first page's total count and contain the exact expected number of rows for its offset. Count drift, short/empty pages, overlap, and chronology reversals stop navigation and require a fresh history read.
- This is defensive offset-pagination handling, not a frozen snapshot guarantee. No tests/builds/lint/CI were run.


## Section 126 — Verified device revocation outcomes

- The Admin device revocation reader validates the RPC's already-revoked and newly-revoked response shapes separately. A prior revocation must report zero newly revoked device-session bindings and no new timestamp; a new revocation must include a valid server timestamp. Both must explicitly confirm that Supabase Auth sessions were not terminated.
- The UI reports whether the device was already revoked or newly revoked and, for a new action, the exact number of device-registry session bindings revoked. It does not describe those registry bindings as Supabase Auth sessions.
- The SQL inventory order (registration timestamp descending, device UUID ascending) already matched the frontend comparator; the comparator's ordering contract is now documented. No tests/builds/lint/CI were run.


## Section 127 — Admin login MFA error disclosure

- The login-time TOTP gate maps known Supabase MFA verification error codes to bounded, actionable messages and does not echo arbitrary provider exception text into the administrator login page.
- The gate retains its local assurance-verification failure message; factor enrollment/cancellation and sign-out flows are unchanged. No tests/builds/lint/CI were run.


## Section 128 — Verified backup authenticator cleanup boundary

- In the Admin MFA backup-enrollment flow, a successful Supabase `challengeAndVerify` now clears the pending-enrollment teardown marker immediately and clears the QR/manual-secret state before performing the follow-up assurance-level read.
- This prevents a failed assurance read or component unmount from treating an already-verified backup factor as an abandoned enrollment and attempting to unenroll it. A later status refresh remains the authoritative factor inventory.
- TOTP/AAL2 requirements remain unchanged. This is client lifecycle safety only; no hosted Auth settings, factors, migrations, or production data were changed. No tests/builds/lint/CI were run.


## Section 129 — Serialize Admin authenticator mutations

- The Admin MFA status component now uses a synchronous in-flight ref in addition to React's `busy` state for backup-factor enrollment, verification, removal, cancellation, and global sign-out.
- Each mutation acquires the lock before its first asynchronous provider call and releases it in `finally`, preventing rapid repeated clicks from launching overlapping Auth operations during the render-state update window.
- Existing TOTP/AAL2 checks, factor inventory re-reads, last-verified-factor protection, and bounded error messages are preserved. No hosted Auth configuration or factor records were changed. No tests/builds/lint/CI were run.


## Section 130 — Fresh TOTP proof for Admin authenticator removal

- Removing a TOTP factor from the Admin security page now requires an explicit six-digit Google Authenticator code and a fresh Supabase `challengeAndVerify` call. Merely observing a previously elevated AAL2/TOTP session is no longer treated as fresh proof.
- The factor inventory is re-read before and after the challenge. The target must still exist, the challenge factor must remain verified, and the action must preserve at least one verified TOTP factor. When removing a verified factor, the challenge prefers a different verified factor.
- The UI clears the code after cancellation, failure, or completion. Existing AAL2 gating and last-factor lockout protection remain. No hosted Auth configuration or factor records were changed. No tests/builds/lint/CI were run.


## Section 131 — Late backup-factor enrollment cleanup

- The Admin MFA status component now tracks whether its view is mounted. If a TOTP enrollment request resolves after navigation has already triggered teardown, the returned pending factor is immediately sent to best-effort cancellation instead of being stranded after the cleanup effect has already run.
- Existing cleanup for pending factors created while the view is mounted remains unchanged. Failed cancellation is not claimed as successful; the next Supabase factor inventory is authoritative.
- This is a frontend async-lifecycle correction only. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.


## Section 132 — Revalidate WebAuthn factor identity before unenrollment

- The Admin passkey-removal flow now checks the current Supabase Auth factor inventory before the fresh TOTP challenge and re-reads it after the challenge succeeds.
- The selected ID must still resolve to a WebAuthn factor at both points. A factor removed or changed in another session causes the operation to stop and request a refresh instead of using a stale UI factor ID.
- Fresh TOTP proof remains mandatory. The operation only unenrolls the revalidated WebAuthn factor and never targets a TOTP factor. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.


## Section 133 — Validate WebAuthn factor inventory payloads

- The Admin passkey inventory reader now validates Supabase Auth factor data before presenting WebAuthn factors as actionable controls.
- It requires an array, UUID identifiers, unique factor IDs, verified/unverified status values, parseable creation/update/challenge timestamps, and correctly typed optional names. Invalid or ambiguous inventory fails closed through the existing generic load-error state.
- Removal still re-reads inventory around its fresh TOTP challenge. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.


## Section 134 — Validate WebAuthn proof response shape

- Passkey registration and step-up verification now require a non-empty string access token in the Supabase Auth response before showing success.
- Malformed or incomplete responses fail closed through the existing bounded error handling. The token is not displayed or copied into audit metadata. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.


## Section 135 — Clear one-time code after failed passkey removal

- The Admin passkey-removal flow now clears the entered TOTP code after any failed removal attempt and disables the input while the removal request is in flight.
- Retrying requires a newly entered code; the confirmation UI and bounded provider error handling remain intact. No hosted Auth settings or factor records were changed. No tests/builds/lint/CI were run.


## Section 136 — Reject malformed MFA inventory entries

- The Admin passkey inventory parser now rejects malformed entries anywhere in Supabase Auth's combined MFA factor list before filtering it down to WebAuthn factors. Null/non-object entries and records without a non-empty string `factor_type` can no longer be silently skipped and misrepresented as a complete inventory.
- Valid non-WebAuthn factor types remain excluded from the passkey UI. WebAuthn-specific UUID, duplicate-ID, status, timestamp, and optional-name validation remains unchanged; invalid inventory fails closed through the bounded load-error state.
- No hosted Auth settings, factors, migrations, or production data changed. No tests/builds/lint/CI were run.


## Section 137 — Android self-service device pagination consistency

- The Android My Devices panel validates the initial device/history page and every continuation page before rendering/appending. It checks source identity, exact expected bounded page length, stable total count, valid device UUIDs and timestamps, duplicate device IDs, and newest-first device ordering. Device-event history timestamps must remain non-increasing across page boundaries.
- Count drift, short/empty continuation pages, duplicate device IDs, malformed timestamps, and ordering reversals pause paging and require a fresh read rather than silently appending a potentially incomplete timeline. The current device-event RPC does not return event IDs, so the client cannot independently detect duplicate events sharing identical timestamps; that source contract remains a limitation.
- No device registration policy, server authorization, production data, or emergency workflow changed. No tests/builds/lint/CI were run.


## Section 138 — Stable identity for Android device-history pagination

- Forward migration `20261201040000_device_history_event_ids.sql` adds the immutable `device_security_events.id` to the owner-only device-history RPC projection. It preserves the current-session and ownership checks, bounded limit/offset validation, newest-first ordering, SECURITY DEFINER fixed search path, and authenticated-only execution grant.
- The Android event model requires the returned event ID. Its history pager now rejects non-positive or duplicate IDs and validates the complete `created_at DESC, event_id DESC` order across all loaded pages, including events sharing the same timestamp.
- The migration is staged in PR #370 and must be applied before distributing a client that requires the field. No hosted schema/data or emergency workflow changed. No tests/builds/lint/CI were run.


## Section 139 — Serialize Android self-service device mutations

- The My Devices panel acquires a synchronous in-flight guard before starting single-device revocation or lost-device recovery. Rapid repeated taps cannot start overlapping privileged RPCs during Compose's asynchronous state update window.
- Both paths release the guard and clear busy state in `finally`, including cancellation/error exits. Existing server-side ownership checks, five-minute recent-authentication requirements, reason validation, and explicit semantics that Supabase Auth sessions are not terminated remain unchanged.
- No hosted state or emergency workflow changed. No tests/builds/lint/CI were run.


## Section 140 — Preserve verified TOTP during WebAuthn factor removal

- Admin passkey removal validates the complete MFA factor-list envelope before and after the fresh TOTP challenge. It confirms both the selected WebAuthn factor and the exact verified TOTP factor used for the challenge remain enrolled before requesting WebAuthn unenrollment.
- Concurrent factor-list changes stop the operation and require a refresh; the flow no longer proceeds solely because the passkey still exists when the required TOTP factor may have been removed in another session. Existing fresh six-digit TOTP proof, WebAuthn-only target, and one-time-code clearing remain.
- Supabase factor-list reads and unenrollment are separate provider calls, so this is a defensive race check, not an atomic provider transaction. No hosted Auth configuration/factors changed. No tests/builds/lint/CI were run.


## Section 141 — Sanitize Admin MFA preparation errors

- The Admin login MFA gate now maps known Supabase Auth factor-limit, factor-name-conflict, and enrollment-disabled codes to bounded guidance. Unrecognized errors during factor inventory, assurance-level reads, or TOTP enrollment preparation are replaced with a generic retry/owner-contact message instead of exposing arbitrary provider exception text.
- The existing verification-specific mapping and explicit local AAL2/TOTP confirmation failure message are preserved. No MFA enrollment/sign-in/cancellation behavior or hosted Auth state changed. No tests/builds/lint/CI were run.


## Section 142 — Validate Admin TOTP factor inventories

- Admin Security Status validates the complete Supabase MFA factor-list envelope before presenting or acting on TOTP factors. Malformed factor entries, empty/invalid factor types, malformed or duplicate TOTP UUIDs, unsupported TOTP statuses, and invalid optional friendly names fail closed.
- The shared parser is used for initial status refresh and fresh factor inventories before/after backup enrollment and factor removal, preventing malformed provider data from being silently filtered into an incomplete-looking security snapshot.
- TOTP/AAL2 requirements, provider mutation behavior, and hosted Auth state are unchanged. No tests/builds/lint/CI were run.


## Section 143 — Canonical MFA factor identity checks

- WebAuthn and TOTP inventory parsers canonicalize UUIDs to lowercase when checking duplicate factor identities. Case-variant spellings of the same UUID can no longer bypass duplicate detection.
- The original provider ID remains the value used for display and Supabase operations. No hosted Auth state changed. No tests/builds/lint/CI were run.


## Section 144 — Validate MFA gate TOTP inventory

- Admin login MFA preparation validates the full Supabase factor-list envelope before selecting verified TOTP factors. Malformed entries, invalid/empty factor types, malformed or case-duplicate TOTP UUIDs, unsupported statuses, and invalid optional friendly names fail closed.
- Only verified TOTP factors are offered for the challenge. Existing login, enrollment, AAL2 confirmation, and sign-out behavior is unchanged. No hosted Auth state changed. No tests/builds/lint/CI were run.


## Section 145 — Validate exact TOTP identity across passkey operations

- Admin passkey management validates the complete MFA factor inventory when resolving the verified TOTP factor used for step-up and removal. Malformed factor records, invalid UUIDs, duplicate IDs across factor types, and unsupported statuses fail closed; the UI no longer relies solely on the provider's filtered `totp` convenience list.
- Before and after passkey removal's fresh TOTP challenge, the exact TOTP factor ID must remain present and verified. The selected WebAuthn factor is matched using canonical UUID identity. A malformed or changed inventory stops removal.
- This supplements the WebAuthn-factor parser and cross-session revalidation. Supabase factor-list reads and unenrollment remain separate calls, not an atomic provider transaction. No hosted Auth state changed. No tests/builds/lint/CI were run.


## Section 146 — Validate MFA inventory before accepting an existing AAL2 session

- Admin login MFA preparation parses the complete factor inventory before any early return for an already-AAL2 session. Portal entry now requires both a TOTP authentication method in the current session and at least one verified TOTP factor in the validated provider inventory.
- If the session reports AAL2/TOTP but the inventory is malformed or contains no verified TOTP factor, the gate fails closed or follows the existing verified-factor/enrollment path rather than trusting the assurance claim alone.
- No sign-in, challenge, enrollment, or cancellation provider behavior changed. No hosted Auth state changed. No tests/builds/lint/CI were run.


## Section 147 — Enforce the MFA factor cap across factor types

- Admin backup-authenticator enrollment checks the size of the freshly validated complete Supabase factor inventory rather than only counting TOTP entries. Existing WebAuthn and other factor types count toward the account-wide factor limit before another TOTP factor is created.
- The rendered page snapshot remains an early UI guard only; the final cap decision uses a fresh provider inventory immediately before enrollment. No existing factor is removed and no hosted Auth state changed. No tests/builds/lint/CI were run.


## Section 148 — Validate identity and status across the complete MFA factor inventory

- Admin login MFA, Security Status, and passkey management validate every factor record returned by Supabase, rather than validating only the currently displayed factor type. Each record must include a non-empty factor type, valid UUID, supported verified/unverified status, and correctly typed optional friendly name; UUID uniqueness is checked across factor types using lowercase canonical identity.
- Existing TOTP- and WebAuthn-specific field validation remains in place after the common inventory-envelope checks. Malformed non-target factor records now fail closed instead of being silently skipped while the remaining inventory is presented as complete.
- No Auth provider settings/factors changed. No tests/builds/lint/CI were run.


## Section 149 — Synchronize PR #370 with main and restore mergeability

- PR #370 was one commit behind `main`. The only missing main-branch change was `backend/web/src/components/AdminRecoveryEvidence.css`; the exact tracked file was added to the feature branch in a two-parent merge commit. Existing feature history was preserved and no force-push was used.
- The branch now has zero commits behind `main`. GitHub's PR API reports `mergeable: true`; its separate `mergeable_state: unstable` remains a check/review gate and is not interpreted as merge approval.
- PR remains open and unmerged. No checks were run, no production changes were made, and no merge was attempted.


## Section 150 — Validate TOTP enrollment responses before exposing setup material

- Admin login MFA and backup-authenticator enrollment validate the Supabase response before storing or displaying setup material. The factor ID must be a UUID, the QR code must be a bounded image data URL, and the shared secret must be a non-empty bounded string.
- Backup-authenticator teardown tracking is initialized only from the validated factor ID; late-navigation cleanup and normal verification use that validated identity. Malformed responses fail closed rather than rendering invalid setup material or passing an unvalidated ID to unenrollment.
- Existing provider enrollment/challenge semantics and hosted Auth state are unchanged. No tests/builds/lint/CI were run.


## Section 151 — Prevent Admin login MFA enrollment beyond the account factor cap

- When no verified TOTP factor is available, the Admin login gate checks the complete validated Supabase factor inventory before attempting enrollment. At the ten-factor account limit it stops with bounded owner-contact guidance rather than issuing an enrollment request that cannot succeed.
- Verified-factor challenge, pending-factor preservation, and provider-side factor enforcement remain unchanged. No hosted Auth state changed. No tests/builds/lint/CI were run.

## Section 152 — Fail closed on incomplete attachment telemetry pages

- The upload, deletion, and verified-download event readers now validate the exact expected page length against the reported total and requested offset. A short non-final page or a page/count mismatch is rejected instead of being treated as a valid partial result.
- This matters because the workspace uses fixed-offset pagination: silently accepting a short page could cause the next request to skip events while the UI still reports the original total. The existing bounded error/retry path asks the Admin to refresh rather than presenting a potentially incomplete timeline.
- The shared source-contract test asserts the page-length check appears exactly three times, once in each reader. Exact-head CI remains the validation gate. No hosted Supabase state or production deployment changed.

## Section 153 — Validate attachment actor labels and trusted provider correlation

- The upload-event reader now rejects empty, whitespace-padded, or overlong actor labels, aligning it with the stricter deletion/download readers. All three telemetry readers enforce exact page lengths from the bounded limit, offset, and total count; inconsistent pages fail closed to prevent fixed-offset history gaps.
- A Laravel feature regression test supplies an attacker-controlled incoming `X-Request-Id` while the mocked upstream response has no request-ID header. The audit record must keep `provider_request_id` null; only validated provider response headers may populate it. The session inventory remains a read-only allowlisted projection of session ID, timestamps, AAL, and not-after metadata.
- Exact code/test head `82c0d92e96275b8a013355fd3596aa72552889d1` passed all nine workflow groups. Android instrumentation was compiled but not executed on a physical device/emulator; release signing was skipped without signing configuration. CodeRabbit was skipped by repository policy; the human review on PR #370 is a comment-only review, not an approval.
- No production Supabase or Render changes were made. PR #370 remains open pending independent maintainer/security review and hosted/device rollout gates.

## Section 154 — Scheduled encrypted Supabase Storage object backup

- Added a daily 02:30 Philippines-time GitHub Actions workflow and manual dispatch for the private `incident-chat-attachments` bucket. The job is fail-closed and disabled unless the protected repository variable `STORAGE_BACKUP_ENABLED` is exactly `true`.
- The runner pins Supabase CLI 3.3.0, specifies the TACResQ project and bucket explicitly, downloads objects recursively, creates and verifies the object-path/size/SHA-256 manifest, encrypts the archive with age before off-site transfer, validates remote object size and identifying metadata, then downloads the ciphertext and verifies its SHA-256 against the uploaded source.
- Added a static contract test, Bash syntax validation, and ShellCheck to the repository CI. The workflow does not print CLI diagnostics that may contain sensitive context and performs no Storage delete/move operation.
- Credential warning: the CLI personal access token is not bucket-scoped and can be broadly privileged. The workflow must remain disabled until a dedicated service identity and approved credential boundary are established. No PAT, S3 credentials, age private key, destination configuration, or production object data was added to the repository.
- This is implementation code, not evidence of an active backup. The workflow has not run; off-site destination, retention, key recovery, alerting, and isolated restore remain unverified. It does not cover Auth users, bucket policies, or database metadata.

## Section 155 — Safe offline Supabase Storage archive restore verification

- Added an offline archive verifier for the encrypted Storage backup format. After decryption with the offline age identity, operators can validate and unpack only the expected manifest and regular object files into a private recovery directory before any upload to a recovery project.
- The verifier rejects noncanonical/traversal paths, duplicate entries, symlinks, hardlinks, devices, FIFOs, sparse files, malformed directory entries, unexpected files, wrong bucket identity, insufficient disk space, and object-manifest hash mismatches. Partial extraction is cleaned on failure; extracted files are owner-read/write only.
- Added regression coverage for successful restore preparation, zero-byte objects, wrong bucket, traversal, duplicate members, symlinks, tampered objects, symlink archives, and non-empty destinations. CI now runs the verifier test.
- The operator procedure now requires this verifier before restoring to an isolated bucket. It does not write to production, perform the actual restore, or prove a complete disaster-recovery drill.



## Section 156 — PostgreSQL backup runner behavioral integration coverage

- Added a subprocess test harness for the actual encrypted PostgreSQL backup runner, with isolated fake Supabase CLI, Docker, age, and S3-compatible commands. It verifies the three explicit project Session-pooler dump calls, component flags/exclusions, real manifest creation and verification, exact archive membership, remote metadata/size/ciphertext hash round-trip, dump-stage secret redaction, invalid target/recipient/endpoint/prefix preflight, CLI version rejection, upload failure, remote tampering, and temporary workspace cleanup.
- Required CI Source checks run this harness. The fake age executable copies bytes and is not cryptography; the test validates runner orchestration and failure handling only, not real provider connectivity, encryption, S3 compatibility, retention, or restoreability.
- The database runner now validates the source commit identifier before issuing any dump command. No production database connection, export, upload, or configuration change was performed.
- Exact-head CI is the validation gate; no passing result is claimed until the current head completes.


## Section 157 — PostgreSQL backup failure-path regression coverage

- Extended the PostgreSQL backup runner harness to verify remote metadata corruption is rejected, Docker unavailability stops the run before database export, and malformed Git commit metadata is rejected before dump commands.
- The initial static-contract run caught only a brittle assertion against a wrapped docstring; the assertion now checks stable component phrases. The behavioral harness itself had not yet executed in that failed run.
- A new exact-head CI run must execute the expanded harness before this coverage is marked validated. No production database connection or backup operation was performed.


## Section 158 — PostgreSQL backup negative-path and archive special-member coverage

- Added runner integration cases for Docker daemon failure before database export, malformed source commit metadata before dump, and remote S3 metadata mismatch. All dump stages now return consistent redaction guidance without echoing Supabase CLI output.
- Expanded the offline PostgreSQL archive verifier suite to reject hard links, FIFOs, device members, and zero-byte SQL components, confirming failed verification leaves no extracted files.
- These are synthetic regression tests; fake age is not encryption and the tests do not connect to production. Exact-head CI remains required before the coverage is considered validated.

## Section 159 — PostgreSQL backup harness executable fixture correction and validation

- The initial PostgreSQL backup behavioral run revealed that generated fake provider scripts had a blank line before their shebang, causing `Exec format error`; all subsequent runner failures were cascades from the CLI version check.
- Added a direct synthetic CLI version smoke test, corrected the Supabase/age/AWS fake executable prefixes so each shebang begins at byte zero, and preserved real newline generation in fake SQL dump/call-log content.
- Exact code head `a43a1e729985e2ffead8ce10e8a063773773f8b3` subsequently passed the PostgreSQL backup behavioral harness and all seven workflow groups. Source checks also passed the Admin browser suite, offline archive/manifest tests, and all backup contracts.
- Android JVM tests, Lint, instrumentation-test compilation, debug/release APK builds, clean PostgreSQL and local Supabase migration replays, Laravel/dashboard integration, Android/Web CodeQL, RPC grants, QA, Frontend Review, profile verification, and Render live smoke passed.
- Instrumentation was compiled but not run on a device/emulator; release signature verification was skipped without signing credentials. Fake age is not cryptography. No production backup or restore was performed.
- PR #370 remains open and unmerged pending independent human review and hosted/device/recovery gates.


## Section 160 — Remove wildcard CORS from the native-only attachment download endpoint

- Confirmed the only client call site for `tacresq-incident-chat-download` is the native Android Retrofit POST path; no browser/Admin portal caller was found.
- Removed the wildcard `Access-Control-Allow-Origin: *` preflight response. The function now rejects `OPTIONS` with 405 and continues to accept its authenticated native POST path. This avoids advertising cross-origin browser access for an endpoint with no supported browser consumer; native Android networking does not enforce browser CORS.
- Added a source-contract regression asserting the wildcard header is absent and preflight is rejected. Commits: `222aee6b`, `9c348961`.
- No Edge Function deployment or production configuration change was made. Exact-head CI remains required.

## Section 161 — Fail closed on global device-security event page drift

- The global Admin device-security event feed now validates the exact expected page length against the reported total, requires the preceding offset page to be the expected cursor, and rejects a changed total count between pages.
- The previous page's final event remains the cross-page ordering boundary. This prevents a new event or a changing source total from silently shifting offset pages and presenting a misleadingly complete alert history.
- Added a source-contract regression for exact page length, cursor continuity, and stable totals. Commits: `35a6348b`, `f68aa8a2`.
- No database schema, production data, or emergency workflow changed. Exact-head CI remains required.


## Section 162 — Restore end-to-end device-verifier trace correlation and Play Integrity adapters

- Root cause: Android already sends W3C `traceparent`, and the database trigger already derives `trace_id` from transaction-local `request.headers`, but the Edge Function used a direct PostgreSQL connection without setting that request context. Verifier events therefore had a session ID but no trace ID.
- The Edge Function now validates the W3C version-00 header shape and non-zero trace/span identifiers, then sets `request.headers` transaction-locally in the same transaction as event writes. Registration completion, failed-proof accounting, and Play Integrity completion now persist the trace ID through the existing trigger. Trace context is attribution metadata only and is never used for authentication or authorization.
- Implemented the missing `issueIntegrityChallenge`, `getIntegrityChallenge`, and `completeIntegrityCheck` database adapters. The local integration test now exercises the real Edge Function challenge-issuance action and checks trace IDs on successful registration and failed-proof events.
- Exact-head validation on `6f66ddf3`: source checks, Admin browser checks, local Supabase migration replay, live local Edge Function/Auth/PostgreSQL integration, PostgreSQL 16 and 17 migration replay, RPC grants, Laravel/dashboard integration, Render smoke, CodeQL, automated review, and Android debug/release builds all passed.
- Android APK artifacts were uploaded by CI. Release-signature verification was skipped because release signing is not configured in the CI environment.
- No hosted Supabase migration, Edge Function deployment, Render configuration, or production data change was performed.

## Section 163 — Attribute Admin device-security events to the verified actor session

- Root cause: the Admin device-revocation RPC appended a `device_security_events` row without `auth_session_id`, so the UI's session-activity correlation action had no actor-session reference.
- The session-correlation migration now validates the PostgREST JWT `sub` and `session_id` claims against a live `auth.sessions` row and stamps that session on device-security inserts only when the trusted writer did not supply one. Explicit session IDs from the native device verifier remain unchanged.
- The local integration test asserts that an Admin device-revocation event carries the actual administrator session ID. A source-contract assertion also rejects duplicated SQL after the migration's single terminal `COMMIT`.
- The trigger provides attribution for investigation only; it does not grant access or alter authorization decisions.

## Section 164 — Bound offline backup archive header processing

- The offline PostgreSQL backup archive verifier now streams archive headers instead of eagerly materializing the archive's complete member list. It retains only the four explicitly expected backup components and rejects an unsupported member as soon as it is encountered.
- Duplicate expected members are rejected immediately; missing expected components are rejected after the header stream ends. Traversal/unknown names, links, special files, malformed entries, and unexpected members remain fail-closed.
- Added a hostile-archive regression containing 10,000 unsupported member headers. The verifier rejects the first unsupported entry without retaining the attacker-controlled header list. The test also preserves the duplicate-entry and traversal rejection contracts.
- Exact PR head `978b22768f52d8835ee5e67234e72adfbe1ddcb8` passed all seven workflow groups: Source checks, Android debug/release builds, local Supabase migration replay, clean PostgreSQL migration replay, Laravel/dashboard integration, Android/Web/GitHub Actions CodeQL, repository security guardrails, RPC grant contract, QA stress/prototype capture, frontend review, read-only profile contract, and Render endpoint smoke.
- The archive regression is synthetic/offline coverage. It does not establish a production backup, real encryption, remote upload, restore, or disaster-recovery drill. No production database, Supabase, Render, or user data was changed.
- PR #370 remains open and unmerged pending independent human review and the previously documented hosted/device/recovery acceptance gates.

## Section 165 — Preserve Supabase Auth as the Admin browser sign-in boundary

- Admin web password sign-in continues to call Supabase Auth directly with `signInWithPassword`; the Supabase client persists and refreshes the session.
- Supabase Auth 429/rate-limit responses receive a clear wait-and-retry message. The browser does not implement a local countdown, client-side lockout, or separate password-attempt counter.
- The Render `POST /api/supabase/auth/login` proxy remains part of the Android authentication path; do not route Admin browser password sign-in through that endpoint.
- Supabase provider rate limits remain the protection for the Admin browser's direct Auth request. Project-specific quotas must be verified in the Supabase dashboard; no hosted Auth settings are changed by this UI work.
- Recovery email, password update, refresh, sign-out, MFA challenge/verification, and authenticator management remain direct Supabase Auth operations. No new Laravel login endpoint, Auth table, or custom lockout is part of the Admin UI work.
- Regression coverage verifies direct Supabase sign-in, provider 429 guidance without a browser timer, and the separate Android Render proxy contract.

## Section 166 — Preserve the provenance of Activity Log correlation references

- The Activity Log previously displayed `correlation_id` for every source. In several application audit tables this is a row-local UUID, not an end-to-end or cross-source correlation key.
- The UI now exposes the Laravel request correlation ID only for `api_operation_logs`, where that field has request-scoped semantics. Other sources no longer present row-local UUIDs as cross-source links.
- Expanded event details explicitly state when neither an Auth-session ID nor a W3C trace ID was recorded. Operators must not infer a relationship from timestamps or account names.
- Auth-session IDs and W3C trace IDs remain distinct technical references. A trace ID is request-level context, not actor authentication or authorization evidence.

## Section 167 — Connected IDS/IPS source-coverage snapshot

- A read-only connected Supabase inspection on 2026-12-06 found 75 application-action rows (all with actor, Auth-session, and trace references), 43 API-operation rows (all with trace references but no actor/Auth-session references), 64 incident-status rows (62 with session/trace and all with an actor), and 14 assignment rows (all with actor/session/trace).
- The same snapshot found zero `device_security_events`, zero rows in the device registry/session/challenge/integrity tables, zero Postgres `auth.audit_log_entries`, and zero FCM delivery attempts. The external Supabase log explorer returned 49 `auth_audit_logs` rows in its current query window; these were not mirrored into the Postgres Auth audit table.
- Persistent notifications contained incident workflow event types but no security-discrepancy or intrusion-alert event type. No device-verifier Edge Function appeared in the deployed function inventory.
- The inspected audit source tables do not yet satisfy the exact coursework record contract `session_id, log_id, actions, description, ip_address, timestamp, device_used`; in particular, IP/device fields and normalized ADD/EDIT/DELETE action values were not established.
- These are live read-only observations, not a claim that all events are absent outside the inspected sources. No production data, schema, Auth setting, Edge Function, Render configuration, or deployment was changed.

## Section 168 — Make Activity Log source-coverage limits visible

- The Activity Log now displays a compact source-coverage note directly below its heading, without adding another nested card or promotional panel.
- It explains that the feed contains only events recorded by connected sources, that direct Supabase Auth and uninstrumented Android/browser activity may be absent, and that an empty result does not prove there was no suspicious activity.
- A regression contract requires this disclosure to remain visible. This is an operator-interpretation safeguard, not new telemetry or a claim of complete IDS/IPS coverage.
- No schema, RPC, grant, event writer, hosted configuration, or production data changed.

## Section 169 — Flatten User Management account details and remove redundant session labels

- Keep one clear outer account-details surface. The expanded per-user activity results now use a simple divider and transparent background instead of a rounded, bordered card nested inside the account panel.
- Shorten the activity controls and empty/loading copy while preserving the per-user actor/target query, pagination, refresh, and error/retry behavior.
- The session inventory keeps its source/freshness metadata and per-session “Open logs” action, but removes the repeated account-name subtitle and the meaningless “Record present” label.
- The account activity and session lists remain source-bounded; this presentation change does not claim a complete account history or alter the protected AAL2/TOTP readers.
- Regression coverage was added to the existing Admin directory contract. No RPC, schema, role, or production behavior changed.

## Section 170 — Keep Overview administrative and use the custom SVG icon family

- Rename the Overview metric region's accessible label from “Operational snapshot” to “Administration snapshot”; its two measures are matching directory accounts and recorded log entries today, not dispatch operations.
- Use the purpose-built Admin SVG icons for the Overview activity heading and User Management account-directory heading instead of generic Lucide symbols.
- Remove the redundant “Directory results” subtitle under the matching-account metric and shorten the zero-record state to “No matching records today.”
- Preserve the Overview's source-backed activity list and direct “Open today's logs” action. Do not add an analytics dashboard or operational dispatch metrics to this page.
- The existing Admin directory contract now checks the accessible label and icon selection. No data query, role, permission, or production behavior changed.

## Section 171 — Keep Device Security feed labels source-specific

- Replace the misleading “GLOBAL EVENT STREAM” eyebrow with “DEVICE SECURITY FEED”; the component is not a unified alert engine.
- Change the loading and empty states to “Loading device-security events…” and “No events recorded in this feed.” This describes the selected source without implying that all security activity has been monitored.
- Preserve the existing explicit scope note and the trace/device/Auth-session search actions on recorded events.
- Regression coverage keeps the source-specific wording. No device-verifier writer, Edge Function deployment, notification rule, schema, or production setting was added or changed.

## Section 172 — Role-discrepancy detection needs an explicit eligibility policy

- The coursework PDF says an administrator must be warned when a role/permission is assigned to a non-applicable user, but it does not define applicability for requester, responder, driver, or dispatcher accounts.
- The live `profiles` table has one `role` column and no eligibility/verification marker or separate responder/driver/dispatcher profile table. The existing admin role RPC allowlists the four operational roles, uses the privileged admin flow, blocks changes during active incident assignments, and audits successful role changes; it does not decide whether a target user is eligible for a given role.
- Keep the existing role set; do not add extra roles or invent eligibility criteria. Ask for the policy before implementing discrepancy detection or notifications.

## Section 173 — Record the live IDS/IPS log-contract gap without masking it in UI

- The coursework PDF requires the exact fields `session_id`, `log_id`, `actions`, `description`, `ip_address`, `timestamp`, and `device_used`, with operation classes limited to ADD, EDIT, and DELETE.
- Read-only inspection of the connected database shows the current audit sources use different names and shapes: `event_id`/`event_type`/`occurred_at`/`auth_session_id`, plus source-specific details. The investigation RPC returns JSONB and does not expose the full seven-field contract as a normalized record.
- The raw `api_operation_logs`, `admin_audit_logs`, `app_action_audit_logs`, and `account_lifecycle_audit_logs` tables do not all carry IP/device fields. `auth.sessions` has 45 session rows with IP and user-agent data, while `auth.audit_log_entries` has zero rows in the inspected snapshot. The current `app_action_audit_logs` values are `duty_status_changed`, `incident_message_sent`, and `notification_marked_read`; they are not normalized to ADD/EDIT/DELETE.
- The Activity Log now explicitly states that IP/device details appear only where a source records them. This is an honest coverage disclosure, not a claim that the coursework requirement is complete.
- No database schema, RPC, trigger, audit writer, or production data was changed. A normalized seven-field projection and complete action instrumentation require a separately reviewed backend design and approval; do not simulate compliance by relabeling incomplete fields in the browser.

## Section 174 — Security-alert source and notification pipeline are not live

- Read-only live checks returned `device_security_events = 0`, `user_devices = 0`, `auth.audit_log_entries = 0`, and `auth.sessions = 45`. The Supabase Edge Function inventory contains `tacresq-notify` and `tacresq-incident-chat-download`, but no deployed `tacresq-device-verifier`.
- `user_notifications` currently contains only incident event types (`incident_assigned`, `incident_cancelled`, `incident_message`, `incident_request_created`, `incident_request_updated`, `incident_status_changed)); there is no role-discrepancy or device-security alert event type in the inspected data.
- Therefore the empty Device Security feed is not caused only by missing correlation links: the trusted device-event writer is not deployed, the device registry/event tables are empty, and the notification data has no security-alert records. Existing correlation search is useful only after a trusted source writes an event with trace/Auth-session/device references.
- Do not fabricate browser alerts or infer compromise from missing records. A trusted writer, event classification policy, admin notification fan-out, and delivery monitoring require a separately reviewed backend task and explicit approval.

## Section 175 — Make Notification Center empty states state-specific

- Replace the casual “All caught up” header with “No unread items” and “No notifications yet” with “No notifications recorded.”
- Keep the notification popover generic so it can render any trusted notification written to `user_notifications`; do not fabricate security alerts or imply that incident-only notifications are a complete security feed.
- The live notification table currently contains incident event types only. Security-alert generation remains a backend source/notification-pipeline task, not a browser-only UI simulation.
- Regression coverage lives in `tools/test_admin_hci_layout_contract.py`.

## Section 176 — Historical decision: separate Analytics workspace

- The separate Analytics & Reports workspace was originally introduced to keep period-scoped request aggregates apart from the operational Overview.
- That separation was later reconsidered because the Overview already serves as the administrator's entry point and the additional page duplicated reporting navigation.
- The current implementation decision is recorded in Section 182: keep the protected period-scoped reporting data, but render the charts directly inside Overview. Do not restore a separate Analytics sidebar page without a new requirement.

## Section 177 — Make Device Security event history compact and expandable

- The captured Device Security screen rendered 25 events as fully expanded multi-line records, producing a 7,874px full-page capture. The page was technically paginated, but each event consumed excessive vertical space.
- Event rows now show a compact summary (event type, account, severity, timestamp) and place the reason, source/device/session status, and exact trace/device/Auth-session search actions inside a native expandable “Event details” disclosure.
- All existing reference-search actions remain available and retain the exact recorded identifiers. No event data is removed from the UI, and the 25-row server page, export cap, source-scope warning, and severity classification remain unchanged.
- Regression coverage verifies the disclosure structure, all three reference-search actions, and compact desktop/mobile layout. This is a presentation improvement only; it does not create missing device events or a unified alert engine.

## Section 178 — Retire the separate Device Security Admin page

**Historical note:** This section records the earlier Settings placement of personal account-security controls. Section 189 supersedes that placement: personal account protection now lives in the top-level Security destination, while Settings is limited to Workspace and Accessibility.


- Remove Device Security from the Admin primary navigation, route allowlist, and page rendering. A stale `?adminPage=security` URL resolves to the Overview rather than exposing a retired workspace.
- Remove the page component and its page-specific styles. Keep personal account protection (TOTP, backup authenticators, WebAuthn, and current-account session controls) in Settings → Sign-in & security.
- Keep System Logs as the Admin investigation surface. Existing device-security source records may still be included there when present; this does not create a separate device inventory, event feed, or alert engine.
- Do not delete device-security database tables, migrations, RPCs, or native verifier code as part of a UI-only page retirement. Those backend assets are separate implementation scope and must not be changed or deployed implicitly.
- Regression coverage verifies that Device Security is absent from the primary navigation and page component while account-security settings and the System Logs investigation surface remain intact.


## Section 179 — Keep Settings navigation, operator guidance, and regression coverage aligned

**Historical note:** This section records the earlier navigation state. Its instruction to keep account-security controls inside Settings and its five-item navigation description were superseded by Section 189. The current source of truth is five primary destinations: Overview, Users & roles, System logs, Security, and Settings; Security is top-level, and Settings contains only Workspace and Accessibility.


- The primary Admin navigation is Overview, Analytics & reports, Users & roles, System logs, and Settings. Device Security is retired as a separate page; it must not reappear in the primary navigation, route allowlist, or page component.
- Settings retains three subpages: Workspace, Accessibility, and Sign-in & security. The security subpage remains the home for password changes, TOTP, backup authenticators, WebAuthn, and current-account session controls.
- Workspace and accessibility preferences are browser-local. They preview in the current Admin shell, save to the versioned local-storage key, synchronize across Admin tabs without overwriting dirty edits, and warn before discarding unsaved changes. Do not describe these preferences as account-wide server settings.
- Align `tools/test_admin_settings_navigation_contract.py` with the retired Device Security route and the actual Settings composition stylesheet. Keep explicit regression assertions that account-security controls remain in Settings.
- Update the operator guide to include Analytics & reports, remove the retired Device Security page from the available-section list, and accurately disclose that source coverage and the unauthorized-action notification pipeline are not fully verified.
- No database schema, migrations, Auth provider settings, privileged RPCs, Render configuration, or production deployment changes are part of this documentation and regression-alignment task.


## Section 180 — Preserve reporting aggregate definitions and Manila date labels

- Keep the status distribution denominator equal to `total_requests`. The database aggregate may leave part of the total unclassified; the Overview doughnut chart must show that remainder as **Other / unclassified** instead of silently dropping it.
- Keep daily trend labels tied to the Manila calendar-day buckets returned by the RPC. Format date-only buckets with an explicit `en-PH` locale and UTC parsing/formatting so a browser's local timezone cannot shift the displayed day.
- Preserve the accessible daily-values table as the exact-value alternative to the visual trend.
- Keep the status mix explicitly scoped to the current status of requests created during the selected period; it is not a historical status-transition chart.
- No query, RPC, schema, or production data behavior changes.


## Section 181 — Overview snapshot independence and workspace shortcuts

- Overview now has its own unfiltered account-count read. It calls the existing protected `api_admin_list_users_page` wrapper with an empty query, `all` roles, offset zero, and a one-row page, then uses the RPC's exact `total_count`. It must not reuse the Users & Roles directory's search text, role filter, page, or page size.
- The Overview refresh action refreshes both the total-account snapshot and today's recorded-activity preview. Directory refresh remains scoped to Users & Roles.
- The two snapshot metrics are explicitly labeled **Total accounts** and **Log records today**. The latter remains the exact count returned by the protected investigation RPC for the Manila calendar day; it is not a count of only the five preview rows.
- Keep Overview quick access limited to Users & Roles and System Logs; reporting is displayed directly in Overview rather than routed to a separate workspace.
- Browser regression coverage checks the total-account label and value, the two remaining quick-access controls, and that changing directory search/role filters does not contaminate the Overview count.
- No new RPC, database migration, schema, permission, or production deployment is introduced.


## Section 182 — Consolidate reporting into Overview with distinct chart types

- Remove Analytics & reports from the primary navigation and from the active Admin section route allowlist. A legacy `?adminPage=analytics` URL resolves to Overview; it does not open a hidden second reporting page.
- Keep Overview as the single administrator dashboard. Alongside the unfiltered total-account snapshot and today's recorded-activity preview, show period-scoped request reporting with 7/30/90-day selection and the existing CSV export.
- Use distinct chart forms for distinct questions: an area/line chart for daily request volume, a doughnut chart for current request-status composition, and horizontal comparison bars for average versus median time to first assignment.
- The doughnut chart must account for any unclassified remainder. The status labels must not imply historical status transitions. The assignment comparison is unavailable when no requests have recorded assignment timestamps.
- Keep a daily-values table as a screen-reader and exact-value alternative to the trend visualization. All chart values must come from the existing protected `api_admin_analytics_summary` RPC; preserve its Admin AAL2/TOTP enforcement and input/result validation.
- The Overview period selector, refresh action, CSV export, chart loading/error/empty states, and Manila timezone labels remain within the same workspace. Do not fabricate chart points or fallback sample data.
- Uiverse research informed presentation only: the Analytics overview and Revenue chart originals demonstrate date-range controls, readable line/area trends, and compact chart composition. Uiverse's chart guide recommends line/area charts for time-series data and bars for categorical comparisons. Adapt the layout ideas to TACResQ's existing charcoal/sage/coral tokens; do not copy their seeded example data or introduce fictitious values. References: https://www.uiverse.tech/screen/o-analytics-overview, https://www.uiverse.tech/component/o-revenue-chart, and https://uiverse.io/blog/animating-data-visualizations-an-expert-guide.
- Update the Admin browser test and source contracts to assert that Analytics navigation is absent and all three chart types render in Overview. No new database objects, migrations, grants, RPCs, or production deployment are introduced.

## Section 183 — Correlate successful Android password sign-in with its trusted Auth session

- A fresh read-only inspection of the connected TACResQ project on 2026-12-07 found 45 `api_operation_logs` rows: 41 successful and 4 rejected Supabase password sign-ins. All 45 had W3C trace IDs, but none had an Auth actor or Auth-session ID. The 76 app-action rows all had actor, Auth-session, and trace references; 64 incident-status rows had 62 session/trace references; all 14 assignment rows had both.
- The same snapshot found zero `device_security_events`, zero device registry/session/challenge/integrity rows, zero `auth.audit_log_entries`, zero FCM delivery attempts, and zero account-lifecycle audit rows. The 112 persistent notifications were incident-only event types. The deployed Edge Function inventory contained `tacresq-notify` and `tacresq-incident-chat-download`, not `tacresq-device-verifier`.
- The Laravel Android password-grant bridge now attaches `actor_auth_user_id` and `auth_session_id` to a successful sign-in audit event only when the same trusted Supabase Auth response contains a valid user UUID and a returned token whose `sub` matches that user and whose `session_id` is a valid UUID. The existing audit writer persists those request-scoped values. The bridge does not use the submitted email, store tokens/credentials, or make a second Auth request.
- Rejected password attempts, malformed/missing session claims, and mismatched token subjects remain unattributed. Existing historical rows are not backfilled. The change covers only new Android password sign-ins through Render; Admin web sign-in and other direct Supabase Auth operations remain outside this Laravel source.
- Regression coverage now checks successful actor/session attribution, mismatched-subject non-attribution, metadata-only persistence, and the ordering of identity attribution before the audit write. Exact-head CI must validate the branch before merge.
- Read-only unified logs for the preceding 24 hours showed 2,081 Edge API requests, zero HTTP 5xx responses, 19 HTTP 403 `bad_jwt` responses on `/auth/v1/user`, and 8 HTTP 401 responses on notification/FCM RPC paths. Four PostgREST SQLSTATE 42501 events were permission-denied calls to authenticated-only functions; live ACL inspection confirmed authenticated EXECUTE is granted and anon EXECUTE is not, so do not broaden grants based on these unauthenticated/invalid-token outcomes. Two management-API SQL errors were separate from the PostgREST application request path.
- This improves future session correlation but does not implement security-alert rules or notification fan-out. Role-discrepancy detection still requires an explicit eligibility policy; direct-client denied-operation coverage, trusted device-event ingestion, Auth mirror availability, security-alert persistence, and delivery monitoring remain open.
- No production migration, Auth setting, Edge Function, secret, Render configuration, or live data was changed.

## Section 184 — Bring Android Profile Security controls into one account-protection workspace

- The Android Profile → Security destination provides a compact Material 3 account-protection overview and the existing authenticator verification controls. It intentionally does not include device-security inventory, registered-device history, or device revocation.
- TOTP controls are shown only when the configured backend supports MFA. Existing verified-factor and pending-factor safeguards remain in place.
- Notification permission controls remain in Profile → App settings; notification switches are not duplicated in Security. No admin-only passkeys, provider-session inventory, or authentication-event feed is represented as available to mobile roles.
- Scope limitation: Android does not yet provide an inline signed-in password-change flow or a provider-backed authentication-event timeline in Profile Security. Password recovery remains in the existing sign-in recovery flow.
- Added `tools/test_android_profile_security_contract.py` and wired it into the Source checks CI workflow. The contract checks the Profile route, TOTP backend gating and safeguards, deliberate exclusion of device-security inventory, and notification-settings separation.
- No production Supabase migration, Auth setting, Edge Function, secret, Render configuration, or live data was changed. Exact-head Android debug/release builds and CI remain required before merge.

## Section 185 — SUPERSEDED by Section 187: earlier Android privacy notice scope

- Expand Profile → Privacy & account's notice into readable sections for information handled, response purposes, location awareness, data-subject rights, and retention/service-provider/request limitations.
- Describe only the categories already disclosed by the app: account/contact details, GPS location fixes, emergency request notes, and incident chat. Explain their response/coordination purpose without inventing additional data categories or processing uses.
- Remove unsupported blanket claims that all data is transmitted over encrypted channels or retained strictly for audit compliance. The in-app notice now explicitly says it does not publish a specific retention period, a complete service-provider list, or a named privacy contact.
- Explain that lawful-basis detail and additional processing uses must be covered by TACRU's official privacy policy. Describe RA 10173 rights as subject to applicable conditions and exceptions, rather than implying every request is automatically granted.
- Clarify that location-sharing behavior depends on the active response flow and Android permission state; direct users to TACRU's official support channel for clarification rather than implying a location-control screen exists.
- Historical note: the earlier version stated that account deletion could not be requested in-app. Section 187 replaces that copy with an explanation of the Admin-controlled terminal soft-delete access state; no requester submission or request tracking is provided.
- Extend the Android Profile source contract to check these notice sections and guard against reintroducing the unsupported retention/encryption claims.
- This is a client-side disclosure and presentation update only. No backend endpoint, retention policy, privacy contact, data export, deletion workflow, database schema, migration, Auth setting, or production data was changed. TACRU must still supply and approve the authoritative privacy policy details before this notice can be treated as complete legal documentation.


## Section 186 — SUPERSEDED by Section 187: earlier Privacy & account layout

- Replace the former plain information card with a Material 3 privacy overview surface, a concise RA 10173 context label, and visually separated data-category rows for contact details, GPS location fixes, and emergency activity.
- Historical note: the earlier layout described account deletion as unavailable. Section 187 supersedes that content with a concise Admin soft-delete explanation, including retained records and terminal status. The page still provides no requester submission, withdrawal, or tracking control.
- Use theme-driven tonal surfaces, typography hierarchy, shape tokens, and category icons so the information is easier to scan on compact and expanded layouts.
- Extend the Android Profile source contract to guard the privacy overview, category rows, notice action, and accurate Admin-controlled soft-delete explanation.
- This historical presentation change was later superseded by Section 187's Admin lifecycle implementation. Do not treat this section as the current account-lifecycle behavior.


## Section 187 — Replace account-deletion requests with terminal soft deletion

- Supersede the requester-submitted deletion-request design. TACResQ does not create a requester queue, approval/rejection workflow, withdrawal action, or public deletion-request route.
- Extend the existing Admin account-lifecycle state with a terminal `deleted` status. The Admin directory exposes status controls only for non-Admin accounts and requires an operator reason plus exact `DELETE` confirmation for soft deletion.
- Require the existing AAL2/TOTP plus recent-WebAuthn-protected Admin lifecycle RPC, target-row lock, expected-status compare-and-set, self/Admin-target protection, active-assignment guard, and atomic immutable audit event.
- Soft deletion changes lifecycle metadata only. It blocks normal account operations through the current-database-state active-account guards while retaining the Auth identity, profile, incidents, assignments, chat, location, media, notifications, FCM/SOS metadata, and audit history.
- Deleted accounts are terminal in this workflow and cannot be reactivated. Suspended accounts may still be reactivated through the existing lifecycle control.
- Profile → Privacy & account explains the Admin-controlled access-state behavior without offering a request submission button or external request link.
- Physical Auth/profile deletion, data anonymization, retention scheduling, and legal erasure decisions remain out of scope. Do not imply that a soft-delete flag satisfies every statutory erasure obligation.

## Section 188 — Validate the retained-data soft-delete boundary

- Add a forward migration that extends profile lifecycle constraints and the existing Admin transition RPC without adding new public callable endpoints or direct client table grants.
- Update the Admin account directory to show Active, Suspended, or Deleted state and provide reasoned lifecycle actions. Deleted accounts remain visible for audit/record continuity and cannot be reactivated from the UI.
- Add source and browser contracts for terminal status, typed confirmation, reason validation, blocked account operations, retained records, and the absence of requester submission/withdrawal APIs.
- Update the callable inventory and security crosswalk to remove obsolete request RPC signatures and retain the existing lifecycle RPC as the single Admin transition entry point.
- Keep the migration repository-only until explicit approval. Exact-head CI, clean Supabase/PostgreSQL replay, SQL authorization checks, Android builds, and browser verification are required before merge.
- No production migration, live account status change, Auth identity deletion, data cleanup, or deployment is performed by this PR.


## Section 189 — Keep Admin Security separate from browser-local Settings

- The current Admin primary navigation is Overview, Users & roles, Security, System logs, and Settings. Period-scoped request analytics remain within Overview; there is no separate Analytics destination in the current route set.
- Security is the top-level destination for the signed-in administrator's password, primary TOTP, backup authenticator, WebAuthn passkeys, MFA assurance, and current-account Auth-session controls.
- Settings contains only browser-local Workspace and Accessibility preferences: interface density, default directory page size, contextual guidance, reduced motion, and high contrast. Do not restore password, MFA, passkey, or session controls as Settings subpages.
- Preserve legacy `?adminPage=settings&adminSettings=security` bookmarks by resolving them to the top-level Security destination. The route mapping is compatibility behavior, not a second Settings security page.
- Keep security authorization in existing Supabase Auth assurance checks and protected backend operations. This navigation correction does not alter account data, migrations, grants, Auth provider configuration, or production deployment.
- Regression coverage must verify that Settings exposes only Workspace and Accessibility, Security remains a distinct top-level route, and legacy security bookmarks resolve to Security.
