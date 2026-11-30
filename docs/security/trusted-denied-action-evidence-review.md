# TACResQ Admin — Trusted Denied-Action Evidence Review

**Review date:** 2026-11-22  
**Branch:** `admin/remove-unimplemented-pages`  
**Scope:** Determine whether TACResQ can safely record denied privileged RPC/API attempts without trusting the browser or changing emergency workflow authorization.

## Decision

**Do not add a browser-side denial logger or write a denial row inside the transaction that raises the authorization exception.** Neither is trustworthy: a client can fabricate a report, while a same-transaction insert is rolled back when the RPC fails.

The next viable evidence source to investigate is Supabase's managed Postgres logs for failed Data API/PostgREST statements. Supabase's current documentation says failed queries across roles, including PostgREST, are logged with error details and SQLSTATE. Those records are exposed through the Supabase Logs/ClickHouse interface, not as an ordinary application table. This makes them useful for operator investigation, but does not by itself provide a safe, supported, low-cost, in-app Admin feed.

## Options reviewed

| Option | Trust / coverage | Decision |
|---|---|---|
| Browser reports its own RPC denial | Client-controlled; actor and outcome can be fabricated | Reject |
| Insert event then raise inside the same PostgreSQL transaction | Event insert rolls back with the failed transaction | Reject |
| Laravel API operation logger | Trusted server-side metadata for Laravel-mediated calls; best-effort and does not cover direct browser/Android Supabase calls | Retain for its existing narrow purpose |
| Supabase Postgres managed logs | Provider-generated failed-query evidence, including SQLSTATE; available through Logs/ClickHouse and subject to project retention/access | Use for operator investigation only until a supported app read/ingestion path is verified |
| Route all Admin RPCs through a trusted backend gateway | Could record request outcome outside the failed DB transaction, if the gateway validates the user's Supabase JWT and calls narrow RPCs with the correct caller identity | Candidate only after a complete endpoint/auth/identity review |
| Add a separate Edge Function solely to accept client-reported failures | Still trusts the client's claim that an operation was attempted/denied unless the function itself performs the operation | Reject as a standalone logger |

## What managed Postgres logs can establish

The Supabase documentation reviewed on 2026-11-22 states:

- Postgres logs are available through Supabase Logs and the SQL log explorer.
- Failed queries from PostgREST and other roles are logged with error details.
- Error entries expose SQLSTATE, which can be used to classify failures.
- The query text may also be recorded according to `log_min_error_statement`; statements and messages can contain sensitive values.
- Query logging and pgAudit can increase noise, performance impact, and storage use when configured too broadly.
- Data API traffic is not covered by settings intended only for connections using the `postgres` role.

This is promising for incident investigation, but it is not equivalent to a domain audit event. A failed SQL statement may represent a validation error, stale client, expired session, permission denial, application bug, or platform condition. It must not be rendered as a confirmed malicious attempt without careful classification.

## Required checks before any integration

1. Verify the actual project log access available on the current Supabase plan and account. Do not assume Platform Audit Logs or Audit Log Drains are available; current Supabase documentation limits Platform Audit Logs to Team and Enterprise plans.
2. Verify log retention and whether the available interface/API can be queried by a trusted server process without exposing a privileged credential to the browser.
3. Confirm whether the log source returns a trustworthy request/session identifier that can be correlated with a TACResQ profile. Do not infer a profile from IP address or user-agent.
4. Confirm whether SQL query text or bound values can contain incident descriptions, coordinates, tokens, or other sensitive data. Do not ingest raw query text into the Admin event feed.
5. Establish a strict allowlist of relevant RPC names and SQLSTATE classes. Exclude routine validation failures and platform/resource errors unless a separate operational category is justified.
6. Establish bounded polling, deduplication, source freshness, failure visibility, and retention before presenting the source in the Admin website.
7. Test with disposable accounts and known denied calls; verify the actor attribution and classification before enabling the source.

## Backend gateway alternative

If managed logs cannot be queried safely from the application, evaluate moving only the sensitive Admin mutations behind a trusted backend gateway.

The gateway must:
- Validate the incoming Supabase access token and resolve the current user from the verified token, never from a caller-supplied profile ID.
- Re-check the current Admin role and TOTP/AAL2 claims on every request.
- Preserve the existing database authorization checks; a gateway check is not a replacement for the database check.
- Invoke narrowly scoped database operations while preserving the authenticated actor identity. Do not use a service-role call that makes every action appear to be the service account or bypasses the existing actor checks.
- Record a minimal outcome envelope in a separate trusted persistence operation after the database call returns, including request correlation ID, verified actor, fixed operation name, outcome, SQLSTATE/error class, and timestamp.
- Never record access tokens, refresh tokens, TOTP codes, raw request bodies, incident narratives, coordinates, or database query text.
- Use rate limits and bounded timeouts; the event sink must not delay SOS creation, assignment, responder status, or location operations.
- Keep the existing direct database authorization and RLS boundaries intact during rollout.

This gateway is a larger architectural change. Do not implement it until every Admin mutation path and its actor-identity semantics have been inventoried.

## Current TACResQ implementation status

- The Audit Logs page already reads six existing event sources through a bounded Admin + AAL2 + TOTP protected RPC.
- The current source set does not provide a durable, comprehensive record of denied privileged RPC attempts.
- The Laravel `api_operation_logs` writer remains limited to Laravel-mediated provider operations and is best-effort.
- Device security tables remain backend-only until trusted device-verification writers exist.
- Supabase Auth Audit Logs are a separate source; Postgres storage is optional and the project's setting remains unverified.
- No additional source should be shown as active merely because a table or provider log interface exists.

## Implementation decision

**No new database table, migration, project setting, or UI category is justified yet.** First verify whether managed Postgres logs can be accessed safely and whether they provide enough actor/request context. If not, inventory every Admin mutation and design a narrow backend gateway as a separate reviewed change.

This avoids a misleading audit feed, avoids a paid logging dependency, and does not weaken current authorization or emergency-response paths.

## External references

- Supabase, [How to Interpret and Explore the Postgres Logs](https://supabase.com/kb/troubleshooting/how-to-interpret-and-explore-the-postgres-logs-OuCIOj)
- Supabase, [Postgres log configurations](https://supabase.com/docs/guides/database/postgres/postgres-log-config)
- Supabase, [Log slow and failing queries](https://supabase.com/docs/guides/observability/log-slow-queries)
- Supabase, [Query logs with SQL](https://supabase.com/docs/guides/observability/advanced-log-filtering)
- Supabase, [Platform Audit Logs](https://supabase.com/docs/guides/security/platform-audit-logs)


## 2026-11-30 — Read-only hosted Postgres log feasibility check

A read-only inspection of the connected TACResQ Supabase project was performed before considering any denied-RPC ingestion or Admin UI integration.

- Unified log sources returned records in the inspected window: 57 `edge_logs`, 72 `pgbouncer_logs`, and 12 `postgres_logs`.
- The 12 Postgres log records grouped as follows: eight checkpointer `LOG` records with SQLSTATE `00000`; two client-backend `ERROR` records with SQLSTATE `42501`; one client-backend `ERROR` with SQLSTATE `42883`; and one client-backend `LOG` with SQLSTATE `08006`.
- The structured Postgres log attributes include a server-side `parsed.session_id`, SQLSTATE, severity, backend type, query ID, and timestamp. This is a Postgres backend-session identifier, not evidence that it is the Supabase Auth `session_id` claim or an authenticated TACResQ profile identity.
- No raw SQL statement, query text, bound value, IP address, or user-agent was retrieved for this feasibility check.
- The connected `public.api_operation_logs` table contained zero rows total, zero rows in the preceding seven days, and no latest event timestamp at the time of inspection.
- The connected migration ledger's latest recorded version was `20261125030354`. The PR branch contains later Admin/device/security migrations through `20261129140000`; these are repository changes and are not evidence of hosted application.

**Conclusion:** Managed Postgres logs are present and expose useful error classification, including two permission-denied SQLSTATE events in the inspected log window. The available evidence does not establish that either event was a denied Admin RPC, identify an Admin actor, or correlate the Postgres backend session to a Supabase Auth session. Therefore these records must not be ingested into the Admin Security Events feed or labelled as privileged-action denials. The existing API-operation sink is also currently empty, so its integrated feed cannot be treated as live telemetry until its server-side writer configuration and delivery are independently verified.

**Next safe action:** inspect Render's application logs for the existing audit-writer's missing-secret / failed-write warnings without exposing environment-variable values. If the writer is unavailable, resolve the operational configuration through the approved deployment process; do not broaden database grants, create a browser-side denial logger, or make emergency paths depend on telemetry. Revisit managed-log ingestion only after a supported actor/request correlation path, strict event allowlist, bounded retention, and privacy-safe projection are proven.

**Safety:** This was a read-only inspection. No Supabase schema, data, Auth setting, migration ledger, secret, Render configuration, or deployment was changed.


### Render audit-writer log check — 2026-11-30

A read-only query of the TACResQ Render web-service application logs for 2026-11-29 01:45 UTC through 2026-11-30 01:53 UTC returned no entries matching the text `audit` and no application records labelled warning or error. The visible application stream in that window was primarily PHP development-server connection lifecycle messages. This does not prove the Supabase secret is configured: Render service metadata does not expose environment-variable presence or values, and the absence of an audit warning may also mean the logger was not invoked. No environment variables or secret values were read. The next diagnostic must verify secret-key presence through an approved boolean-only configuration check or a controlled synthetic server-side audit write, without returning the secret to the operator or changing production configuration implicitly.


### Audit-sink configuration visibility implementation — 2026-11-30

The Laravel audit writer now emits a single sanitized warning per PHP process/worker when the Supabase URL or server-only key is absent. The warning contains boolean configuration-presence fields only. The `tacru:dependency-health` command also reports audit-sink configuration presence and, only when explicitly invoked with `--live`, performs a bounded read-only GET of `api_operation_logs?select=id&limit=0` using the server-key header helper. A successful result establishes table reachability and SELECT permission only; it does not establish INSERT permission, successful writes, or live event capture. No synthetic row was inserted and no production setting was changed. A separately approved controlled write test would be required to prove INSERT delivery end-to-end.

### Local Laravel actor identity — implementation on PR #370

The Laravel/Sanctum audit writer now records the authenticated local TACResQ `users.id` in a separate `actor_local_user_id` column. A branch migration adds the nullable bigint column and a descending actor/time index. Feature and SQL contract tests cover this field for authenticated logout, logout-all, and password-change events; public login and registration events remain without an authenticated actor.

This is intentionally separate from `actor_auth_user_id` (Supabase Auth UUID) and `auth_session_id` (verified Supabase Auth session UUID). A local Sanctum personal-access-token row ID is not an Auth session ID. The change therefore improves attribution for Laravel-originated events without inventing Supabase identity/session correlations.

**Boundary:** the new migration is branch-only and is not applied to hosted Supabase. It does not add browser-side Supabase actor attribution or capture PostgREST permission-denial events. Those still require a supported trusted server-side ingestion/correlation path.

The subsequent Admin investigation-feed migration now projects that value as a distinct `Laravel local account #N` actor label and exposes it in bounded technical details. It deliberately does not map the numeric local ID into the Supabase profile actor filter. The projection retains the existing Admin MFA/AAL2-protected RPC boundary. The migration remains branch-only pending clean replay and review.


### Render audit-writer follow-up — 2026-11-30 (read-only)

A second read-only query was made against the TACResQ Render web service (srv-db8s5kfavr4c73c5dft0) for 2026-11-29 00:00 UTC through 2026-11-30 11:30 UTC:

- Application logs filtered for the text `audit`: zero matching records.
- Application logs filtered for warning/error severities: zero matching records.
- Service metadata still identifies the production deployment source as branch `main`, with automatic deploy on commit. PR #370 is not deployed by this service.
- Render's service metadata response does not expose environment-variable names or values, so this query does not establish whether the server-only Supabase URL/key are configured.

**Interpretation:** the empty filtered result is not evidence that the audit sink is healthy or unhealthy. The logger may not have been invoked during the window, may not have emitted a warning, or may not be configured. Do not change Render environment variables or deploy the PR as a diagnostic shortcut. The next safe proof remains a separately approved boolean-only configuration-presence check or a controlled synthetic server-side write with a verified cleanup/retention plan. Keep the audit path fail-open and independent of emergency-response operations.

No Render configuration, deployment, Supabase secret, database schema, or production data was changed.


## 2026-11-30 — Laravel role-gate denial capture implementation

The Laravel API's shared role-check closure now records a rejected `authorization.role_denied` operation before returning HTTP 403. The event is written through the existing server-side `ApiOperationAuditLogger`, includes the authenticated local Laravel account ID in its separate `actor_local_user_id` field, and uses the existing fail-open bounded telemetry path. It does not include request bodies, credentials, IP addresses, or user-supplied denial claims.

The Admin Activity Log now has a **Role denials** quick view scoped to `api_operation_logs`. The Security coverage inventory distinguishes this new server-side slice from complete denied-action coverage.

**Coverage remains partial:** this records role denials that pass through the Laravel `$onlyRoles` helper. Existing Laravel admin re-authentication and suspended-account middleware also record their own rejection outcomes. It does not capture direct Supabase/PostgREST permission denials, all privileged RPC denials, unauthenticated requests, or denials from paths that do not invoke these Laravel guards. The API audit sink remains best-effort; no live write delivery is claimed. Do not infer an absence of denied activity from an empty feed.

No database schema, hosted Supabase log configuration, Render secret, production deployment, or emergency workflow was changed. This implementation was committed without running tests at the user's request; PHP syntax, request behavior, and end-to-end audit delivery remain unverified.


## 2026-12-01 hosted evidence recheck (read-only)

The connected Supabase project currently exposes only `postgres_logs` and `pgbouncer_logs` through the unified log query. The inspected 24-hour aggregate contained no PostgreSQL `ERROR`, `FATAL`, or `PANIC` severity rows; it did contain one informational `LOG` row with SQLSTATE `08006` (client connection reset). A separate filtered aggregate for SQLSTATE `42501` and messages containing `permission denied`, `row-level security`, or `not authorized` also returned zero rows. This is not evidence that no authorization denials occurred: no PostgREST/Edge log source was available in that result, and SQLSTATEs from routine/denied requests cannot be attributed to a TACResQ user without a verified request/session correlation.

The connected Supabase organization is on the Free plan. No supported in-app ingestion or Platform Audit Log Drain capability was verified. Therefore keep the current design decision: do not accept browser-reported denials, do not insert an audit row in the transaction that raises, and do not label generic database errors as malicious attempts. Use the provider's operator log interface for incident investigation only until a supported server-side read/ingestion path and reliable actor correlation are verified.

No log contents containing SQL text, bound values, tokens, coordinates, or personal data were copied into the Admin event feed. No hosted state was changed.
