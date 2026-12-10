# TACResQ Admin Portal — Technical Status and Security Boundaries

This document holds implementation details and operational caveats that do not belong in the Admin website interface. Keep the website focused on working controls, live records, and concise user-facing warnings. Update this file when implementation or deployment state changes.

## Admin navigation and authorization

The Admin website's primary navigation is Overview, Users & roles, Security, System logs, and Settings. Security contains the signed-in administrator's password, TOTP, backup-authenticator, passkey, MFA-assurance, and read-only Auth-session controls. Settings contains browser-local workspace and accessibility preferences only. The separate Device Security workspace remains retired because the connected device registry and event writer are not operationally populated; this does not remove the underlying database sources or their inclusion in System Logs investigation results when records exist.

Authorization and audit requirements remain part of the application design:
- Resolve the authenticated account and session.
- Verify the role and permission for the requested operation on the trusted server-side path.
- Reject unauthorized operations; do not rely on hidden or disabled UI controls.
- Record security-relevant outcomes and retain administrator investigation paths.
- Required coursework audit fields are session_id, log_id, actions, description, ip_address, timestamp, and device_used; allowed action labels are ADD, EDIT, and DELETE. The presence of a field in a UI projection is not proof every source writer populates it.

## Administrator TOTP setting

The account-level TOTP switch is in Security → Account protection.

### Enable
1. Read the current Supabase Auth factor inventory.
2. Enroll a TOTP factor through Supabase Auth.
3. Display the QR code and manual secret only during enrollment.
4. Require a current six-digit code using challengeAndVerify.
5. Confirm the resulting session is AAL2 and that TOTP appears in the authentication methods.
6. Refresh the factor inventory and show the setting as On only when a verified TOTP factor exists.
7. While TOTP is On, the administrator can add and verify a backup authenticator from Security → Backup authenticator before relying on a single device.

### Disable
1. Require a fresh code from an enrolled verified factor.
2. Confirm the session is AAL2 and TOTP-backed.
3. Re-read the factor inventory and remove all current TOTP factors.
4. Re-read the inventory and confirm that no TOTP factors remain.
5. Revoke refresh sessions with global sign-out.

Supabase global sign-out revokes refresh sessions but does not immediately invalidate access JWTs already issued to clients. Those access tokens may remain valid until expiration. Server-side privileged RPCs must continue to enforce AAL2; a client-side toggle is not a substitute for backend authorization. If factor inventory cannot be read or validated, the UI must fail closed and not claim the setting is Off.

The Admin sign-in gate must not silently enroll a factor. Administrators whose account has TOTP Off need to reach Security to enable it. A session without TOTP remains AAL1 and cannot satisfy AAL2-protected operations.

## Password sign-in, throttling, and recovery

### Account-level failed-password lockout

The Admin browser currently signs in through Supabase Auth's password token endpoint. Supabase provider rate limits are endpoint/IP-oriented controls; they are not a separate per-account failed-password lockout. No additional per-account failed-password lockout is implemented by the browser portal in this release. Do not describe an IP limit or a local UI cooldown as an account lockout.

The website password-recovery flow uses Supabase Auth recovery email, a canonical HTTPS portal redirect, and the shared one-time token-hash template in `supabase/templates/recovery.html`. The Admin portal redeems the proof with `verifyOtp` before accepting a password update. Successful recovery still depends on deploying the portal change and configuring the exact redirect allowlist, six email templates, and production SMTP. The repository contains six authentication templates and seven separate security-notification templates. No live Supabase Auth setting has been changed from this repository workflow.

## Settings pages

The website exposes functional Workspace and Accessibility settings only. These browser-local preferences cover interface density, default directory page size, contextual guidance, reduced motion, and high contrast. Account protection is a separate top-level Security destination and contains current-password-verified password changes, the primary TOTP enable/disable control, backup-authenticator management, WebAuthn factors, MFA assurance, and the signed-in administrator's read-only Auth-session inventory and current-account session controls. Device Security remains retired as a separate Admin page. Privacy request handling and notification-delivery preferences are not presented as configurable Admin settings because the website does not currently provide controlled workflows for those actions.

### Privacy request workflow

There is no online personal-data request intake, restricted case register, identity/representative verification workflow, per-case authorization, or append-only case decision audit exposed by the Admin portal. Do not imply that a request can be submitted or processed through the website. Any interim manual handling must follow an organization-approved privacy contact and restricted recordkeeping procedure.

### Overview snapshot scope

The Overview account and activity cards are operational summaries, not a complete audit record. The daily activity count is based on the protected investigation feed for the Manila calendar day. The recent-activity preview contains only events returned by that feed; it must not be represented as every action, denied attempt, or system event. Use the full System logs view for investigation and preserve source-specific limitations in technical documentation rather than adding static caveat panels to the website.

Provider acceptance, device delivery, in-app inbox receipt/read, and user acknowledgement are distinct notification outcomes. A provider-accepted push does not prove that a device received or displayed the alert.

## Device registry and device proof

The repository contains the `tacresq-device-verifier` Edge Function, Android Keystore client transport, and server-side migrations, but the connected hosted project does not currently have that function deployed. Its active Edge Functions inventory currently contains `tacresq-notify` and `tacresq-incident-chat-download` only. The hosted database contains the dedicated `tacresq_device_verifier` role and private verifier routines, but the role currently has `LOGIN` disabled. Deployment requires a controlled dedicated-role credential, the `TACRESQ_DEVICE_VERIFIER_DATABASE_URL` Edge Function secret using the hosted transaction pooler, and `TACRESQ_PLAY_INTEGRITY_SERVICE_ACCOUNT_JSON`; the pooler must be verified to preserve `session_user` and TLS before enabling the function. The live `device_security_events` table currently has zero rows, so device verification events cannot appear in the Admin feed until the verifier is deployed and exercised with its required secrets. Revoking a registry entry does not terminate Supabase Auth sessions or guarantee that an existing access token is rejected. Do not treat the registry as an active device-access control. Device proof must remain outside requester SOS and emergency dispatch until a separately reviewed, fail-safe recovery design is deployed. An empty device registry or event list is not evidence that no devices or suspicious activity exist.

## Security event correlation

The Admin UI no longer exposes a separate Device Security workspace. System Logs remains the event investigation surface and can include device-security records from the existing source when such records exist. Exact-reference searches are source-backed investigation, not an automatic correlated-alert engine.

### Connected Supabase source snapshot — 2026-12-03

The live migration ledger includes the Admin session inventory, session-revocation guard, session/trace attribution, investigation-feed, and device-security correlation migrations through `20261202203012`. The live `api_admin_list_investigation_events` RPC references `auth.audit_log_entries`, `account_lifecycle_audit_logs`, `admin_audit_logs`, `api_operation_logs`, `app_action_audit_logs`, `device_security_events`, FCM delivery attempts, incident history sources, and notifications. The live device-security reader returns both trace and Auth-session references.

Current live row counts (not a claim of complete event coverage):
- `app_action_audit_logs`: 34 rows; all 34 have trace and Auth-session references.
- `incident_assignment_events`: 8 rows; `incident_status_logs`: 13; `incident_chat_upload_events`: 2; `incident_request_edit_logs`: 1.
- `admin_audit_logs`: 1 row; `user_notifications`: 49.
- `device_security_events`, `api_operation_logs`, `account_lifecycle_audit_logs`, `incident_claimability_logs`, `fcm_delivery_attempts`, and `auth.audit_log_entries`: 0 rows each.

Supabase's separate external `auth_audit_logs` stream contained 94 entries in the preceding 24 hours, but those records are not mirrored into `auth.audit_log_entries` and are not currently part of the website's database-backed investigation feed. The Admin browser calls Supabase directly, which is why `api_operation_logs` remains empty without a separate trusted writer.

The current code can search existing records by exact shared references, but the live device-security source is empty because `tacresq-device-verifier` is not deployed. External Auth audit records also need a reviewed ingestion/adapter design before they can appear in the Admin feed. No automatic cross-source alert rules or alert-delivery workflow are implemented. Do not infer relationships from timestamps, account names, IP addresses, or unrelated provider request IDs, and do not interpret an empty source as evidence of no suspicious activity.

## Notification delivery

The in-app notification inbox is the user-facing notification record. Firebase Cloud Messaging is supplemental; provider acceptance, device delivery, inbox receipt/read, and user acknowledgement are distinct outcomes. Do not claim that a push attempt proves a person received or acted on an alert. Do not expose quiet-hour, suppression, or per-role delivery switches until server-side enforcement, emergency exceptions, audit history, and device verification exist.

## Attachment storage inventory

The Admin attachment view is a protected metadata/event inventory, not a media browser. A server-computed download receipt is evidence of a server response; it does not prove that a client received, opened, or acted on the media. Metadata comparison does not by itself verify object bytes or backup integrity.

Keep these concepts separate:
- Bucket and object metadata visibility.
- Incident-scoped authorization for each object.
- Successful authenticated upload and download over HTTP.
- Client receipt/open behavior.
- Object-byte hashing and integrity verification.
- Retention decisions, orphan cleanup, and deletion audit.
- Independent encrypted object backups and restore drills.

Do not present source-level or SQL contract tests as proof of end-to-end binary transfer or Android-device behavior.

### Incident chat attachment end-to-end acceptance

END-TO-END ACCEPTANCE

HTTP and device verification

Isolated HTTP Storage acceptance and Android device verification remain outstanding. Source-level checks and server-side metadata receipts are not end-to-end proof of client upload/download behavior. Production rollout is not approved by this workspace until isolated HTTP Storage acceptance and Android device verification are completed and reviewed.

## Backup and recovery evidence

The Admin recovery evidence register is an operator evidence record. A submitted reference or attestation is not automatically a provider-verified backup, a successful restore, or a measured recovery objective. PostgreSQL data, Supabase Auth/configuration, Storage object bytes, Render environment configuration, and notification credentials require separate recovery consideration.

Do not claim measured RPO/RTO, backup freshness, off-site-copy availability, or restore success without dated evidence from an isolated restore drill. Keep runbooks and credential-handling procedures in repository documentation, not in static website cards.

## Change and verification requirements

- Keep TOTP enrollment/removal decisions bound to the signed-in account's live Supabase Auth factor inventory.
- Preserve backend AAL2/RPC enforcement and RLS; do not weaken them to make the UI toggle appear functional.
- Do not store passwords, TOTP secrets, recovery tokens, or raw access tokens in logs or documentation.
- Run the focused TOTP, recovery, Admin navigation, attachment inventory, and frontend build contracts after changes.
- A green source contract is not a substitute for live account testing. Verify enrollment, step-up, disable, global sign-out, and a subsequent AAL1 login in a controlled administrator account.

## Connected Supabase read-only snapshot — 2026-12-06 15:29 UTC

The connected TACResQ Supabase project was inspected read-only. No SQL writes, migrations, configuration changes, or production deployments were performed.

| Source | Rows | Auth-session linkage | Trace linkage | Actor linkage |
|---|---:|---:|---:|---:|
| `api_operation_logs` | 43 | 0 | 43 | 0 |
| `app_action_audit_logs` | 75 | 75 | 75 | 75 |
| `incident_status_logs` | 64 | 62 | 62 | 64 |
| `incident_assignment_events` | 14 | 14 | 14 | 14 |
| `device_security_events` | 0 | 0 | 0 | 0 |
| `auth.audit_log_entries` | 0 | 0 | 0 | 0 |
| `fcm_delivery_attempts` | 0 | — | — | — |

Additional findings:

- The Supabase log explorer showed 49 `auth_audit_logs` rows in its current query window, while `auth.audit_log_entries` in Postgres remained empty. Provider logs exist outside the database-backed Activity Log; do not describe them as mirrored.
- Device registry tables `user_devices`, `device_sessions`, `device_challenges`, and `device_integrity_checks` each contained zero rows. The deployed Edge Function inventory did not include the device-verifier function.
- The persistent notification table contained incident workflow events only: incident status changes, incident messages, cancellations, request creation/updates, and assignments. No security-discrepancy or intrusion-alert event type was present.
- Current profile roles were one admin, one dispatcher, one driver, three requesters, and one responder. The live profile model stores one role per profile; no separate public role/permission matrix tables were found in the inspected schema.
- The inspected audit-source schemas do not expose the coursework's exact seven fields as a single record contract. Existing names include `event_id`, `auth_session_id`, `action`, `summary`, and `created_at`; `ip_address` and `device_used` were not present in the inspected operation/action source tables.
- `app_action_audit_logs` currently contains `duty_status_changed` (39), `incident_message_sent` (14), and `notification_marked_read` (22), not a normalized `ADD`/`EDIT`/`DELETE` action field.

The System Logs screen now places a concise source-coverage disclosure below its heading so operators are not led to interpret an empty filtered result as proof of safety.

Interpretation: the database contains useful session/trace-attributed application and incident events, but this is not yet complete IDS/IPS coverage. The missing device telemetry, database Auth mirror, security alert types, and exact coursework log-field contract remain open work. The Activity Log must not imply that an empty source means no suspicious activity occurred.

The requirement for an administrator warning and notification remains unverified as a live feature. Do not claim role-discrepancy alerts or unauthorized-operation notifications are working until the eligibility policy, trusted event writer, notification fan-out, and delivery evidence are implemented and tested.


## Security workspace boundaries

- The Security workspace manages the currently signed-in Supabase administrator account. It does not manage the separate local Laravel Sanctum identity namespace.
- Authenticator enrollment/removal, password changes, passkeys, and the account-wide Supabase sign-out remain bound to the existing provider session and AAL2/TOTP checks. The UI does not create a recovery bypass or claim that local Sanctum recovery is available.
- The current account's Auth-session inventory is read-only. Returned rows prove that records were present in the selected source at retrieval time; they do not prove that a session is still valid or that an access token has expired.
- System Logs remains the investigation surface. Its source coverage is not complete: provider Auth audit events that are not mirrored into the protected database feed, direct client requests without a writer, and absent device-security telemetry cannot be reconstructed from timestamps or account names. Empty results do not establish that no suspicious activity occurred.

## 2026-12-07 connected source and error-log verification

A read-only inspection of the connected Supabase project returned the following current counts:

| Source | Rows | Auth-session references |
|---|---:|---:|
| `app_action_audit_logs` | 76 | 76 |
| `api_operation_logs` | 45 | 0 |
| `incident_status_logs` | 64 | 62 |
| `incident_assignment_events` | 14 | 14 |
| `admin_audit_logs` | 1 | 0 |
| `account_lifecycle_audit_logs` | 0 | 0 |
| `device_security_events` | 0 | 0 |
| `auth.audit_log_entries` | 0 | — |
| `fcm_delivery_attempts` | 0 | — |

The 45 API-operation rows comprised 41 successful and 4 rejected Supabase password sign-ins. All had trace IDs, but none had a trusted Auth actor/session reference. Persistent notifications contained 112 incident-only records; no security-alert event type was present. The separate external `auth_audit_logs` stream contained 49 entries in the queried 24-hour window, but those are not mirrored into the Postgres Auth table used by the Admin investigation RPC.

The deployed Edge Function inventory contained `tacresq-notify` and `tacresq-incident-chat-download`; `tacresq-device-verifier` was not deployed. The device registry/event tables remain unpopulated in this snapshot.

The preceding 24-hour unified-log query returned 2,081 Edge API requests and no HTTP 5xx responses. It showed 19 HTTP 403 `bad_jwt` responses on `/auth/v1/user` and 8 HTTP 401 responses on notification/FCM RPC paths. Four PostgREST SQLSTATE 42501 entries were permission-denied calls to authenticated-only functions; a live ACL query confirmed `authenticated` has EXECUTE and `anon` does not for the affected RPCs. Do not broaden grants to hide missing/invalid bearer-token failures. Two SQL errors came from the separate management API query path, not the PostgREST application path.

Repository branch `agent/android-login-session-correlation` adds actor/session attribution to future successful Android password-grant audit events only when the trusted Supabase response user UUID matches the token subject and a valid session UUID is present. It does not backfill existing rows, collect IP/device metadata, or cover Admin web direct Auth operations. This is code on a review branch, not a deployed production fix.

The full IDS/IPS and alerting gap remains: role eligibility is undefined; direct-client denied-operation evidence is incomplete; trusted device event ingestion is not deployed; the Auth Postgres mirror is empty; and no security-alert event writer, notification fan-out, or security-delivery monitoring is live. No production database, Auth setting, Edge Function, secret, Render configuration, or live record was changed by this verification.
