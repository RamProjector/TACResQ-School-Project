# TACResQ FCM delivery: Render execution audit

**Audit date:** 2026-11-14  
**Scope:** repository `main`, live Render web-service metadata/logs, and read-only Supabase extension/trigger inspection. No credentials were read, no notification was sent, and no production setting was changed.

## What is already configured

- The backend contains a Firebase HTTP v1 sender (`App\\FcmHttpV1Client`) using Google Application Default Credentials (ADC).
- Google ADC reads the credential file referenced by `GOOGLE_APPLICATION_CREDENTIALS`. Keep the existing Render secret file and its existing environment-variable path; do not copy the JSON into source control, logs, or a second secret store.
- The Render service has the repository's `backend/` directory as its root and builds the existing Dockerfile.
- The dispatcher command exists: `php artisan tacresq:dispatch-fcm`.
- The non-sending preflight command exists: `php artisan tacresq:dispatch-fcm --check-config`. It validates required Supabase/FCM configuration and that ADC can mint an FCM-scoped access token. It does not send a message or prove Supabase queue access/device delivery.

## Execution gap found

The live Render service is a single **Free Web Service**. The deployed Dockerfile starts only:

```sh
php -S 0.0.0.0:${PORT:-10000} -t public router.php
```

There is no scheduler, worker process, cron invocation, or command invocation in that startup command. The application logs inspected for 2026-11-13 through 2026-11-14 show PHP built-in-server connection/close messages; no FCM dispatcher execution was found.

The database currently has the Supabase Vault extension, but the read-only extension inventory did not find `pg_cron` or `pg_net`. The only notification-related trigger found was the existing `tacresq_broadcast_notification_insert` trigger; it does not itself prove an HTTP worker is being invoked.

Therefore, credential setup and sender implementation are present, but automatic queue processing is not established by the deployed service configuration.

## Why not just run the scheduler inside the web container?

Render documents that Free Web Services spin down after 15 minutes without inbound HTTP/WebSocket traffic and can take about a minute to wake. A background loop inside that same container would stop when the service spins down. It cannot guarantee prompt delivery for a newly created incident while the service is asleep.

Render also documents that Background Workers and Cron Jobs do not have Free instances; Cron Jobs have a minimum monthly charge. Do not create one or change the service plan without explicit approval.

## Candidate execution designs (not enabled)

1. **Render Cron Job / Background Worker:** simplest supported execution model, but not free. Requires explicit cost approval.
2. **Supabase-triggered HTTP dispatch:** enable and configure `pg_net` (and optionally `pg_cron` for reconciliation), store a high-entropy webhook secret in Vault, and call a narrowly scoped authenticated Render endpoint. This requires a reviewed production migration/configuration and careful handling of secrets in the asynchronous request queue. A sleeping Free Render service still introduces cold-start delay; this is not a delivery SLA.
3. **GitHub Actions scheduled caller:** not recommended for emergency notifications. Scheduled workflows can be delayed or skipped and would require another protected credential path.

Do not run `schedule:work` in the web container and call the result reliable. Do not use an unauthenticated public dispatch endpoint.

## Safe validation sequence

1. Preserve the existing Render secret file and `GOOGLE_APPLICATION_CREDENTIALS` value/path.
2. Run `php artisan tacresq:dispatch-fcm --check-config` in the deployed environment only after confirming the command can be run safely. It sends no push.
3. Add an authenticated execution mechanism only after its trigger, authentication, rate limit, concurrency behavior, and retry semantics are reviewed.
4. Use a dedicated test device/token and synthetic notification; verify the FCM provider message name and delivery on-device.
5. Monitor queue age, due attempts, sent, invalid-token, retrying, permanent-failure, and expired-lease counts.

**Operational warning:** until a dispatcher is invoked automatically and a real device test succeeds, TACResQ push delivery must be treated as unverified. FCM must not be the sole emergency-alert channel.

## Follow-up implementation — signed Supabase Cron trigger

A repository branch now adds a private POST endpoint at /internal/fcm/dispatch. It accepts only an empty JSON object and requires an HMAC-SHA256 signature over the timestamp, UUID request ID, and exact body. It rejects stale timestamps, malformed IDs, invalid signatures, replayed request IDs, and query/body parameters; it applies a per-minute throttle and a single-instance file-cache lock. The route never accepts caller-supplied recipients, notification IDs, tokens, or message content. It calls the existing FCM delivery dispatcher with a fixed batch size of three and returns only aggregate counts.

The matching operator guide is [FCM_SUPABASE_CRON_TRIGGER.md](FCM_SUPABASE_CRON_TRIGGER.md). It uses Supabase Vault + pg_cron + pg_net to check the delivery ledger every minute and call Render only when new, retry-due, or expired-lease work exists. This avoids an idle keep-alive that would consume Render Free instance hours. The current project already has Vault and pgcrypto installed, but pg_cron and pg_net were not installed at the time of review. No live extensions, Vault secrets, cron jobs, Render variables, deployments, or notifications have been changed by this implementation branch.

**Deployment caveat:** this is best-effort queue processing, not a delivery SLA. Render Free can spin down after 15 minutes and needs about a minute to wake; pg_net's request timeout is set to 120 seconds. The worker batch is limited to three to keep provider calls bounded. The file-cache lock is only suitable for the current single-instance Render service. Physical-device delivery and actual Cron-to-Render invocation remain unverified until the operator setup and synthetic-device test are completed.

## 2026-11-22 follow-up: deployed caller topology

A fresh read-only check of the connected Supabase project (`kttguamhznoflzagfutr`) found:

- Project status: `ACTIVE_HEALTHY`; PostgreSQL 17.
- One active Edge Function: `tacresq-notify`, version 2, `verify_jwt = true`.
- Installed extensions among the relevant dispatch set: `pgcrypto` only. Neither `pg_cron` nor `pg_net` is installed.
- The database has no `cron.job` relation, consistent with `pg_cron` being absent. No Supabase database Cron job can currently be the caller for the signed Render endpoint through this project.
- Repository-wide exact-string searches found no app, backend, or web caller for the legacy `tacresq-notify` function. They did find the signed Render endpoint implementation and its test, and PR #310's merged handoff records the endpoint deployed to Render.

**What this proves:** there is no in-repository caller and no current Supabase Postgres Cron caller visible in this project. The Edge Function itself remains active and JWT-protected.

**What this does not prove:** there may be external/manual callers, third-party automation, dashboard invocations, or other infrastructure outside this repository and the Supabase database. Function invocation logs and external integrations were not exhaustively inspected. Do not disable the active function until its owner confirms no external dependency.

The legacy Edge Function is therefore classified as **active but with no caller identified in the inspected repository/database**. The signed Render endpoint is implemented and documented, but the required pg_cron/pg_net schedule is not configured in this project. No secrets, functions, extensions, cron jobs, deployments, or production data were changed.

## 2026-12-05 follow-up: live queue and execution recheck

A second read-only inspection of the connected TACResQ Supabase project and Render workspace was performed while investigating reports that incident messages and other notifications were not reaching devices. No notification was sent, no delivery claim was executed, no secrets were read, and no production configuration was changed.

### Live Supabase evidence

- Project status: `ACTIVE_HEALTHY`; PostgreSQL 17.11.
- Three FCM tokens are registered.
- There are 84 durable inbox notifications from the last seven days, of which 77 are unread.
- The live database currently has 19 eligible unread notification/token pairs across two recipient profiles after applying the existing active-account, 20-second emergency grace-period, and per-device Realtime-acknowledgement rules.
- The eligible snapshot includes 6 `incident_message` pairs, 8 `incident_status_changed` pairs, and 5 `incident_cancelled` pairs. Thus incident-message notifications are being persisted and are eligible for FCM fallback, but no worker has claimed them.
- `public.fcm_delivery_attempts` currently contains zero rows. This is consistent with the queue claim RPC never having been invoked: the RPC creates/claims ledger rows when a worker runs; notification insertion alone does not populate this ledger.
- The installed-extension catalog contains neither `pg_cron` nor `pg_net`; `pg_extension` has no installed rows for either extension. The `cron.job`, `cron.job_run_details`, and `net._http_response` relations are absent.

### Live Render evidence

- The workspace contains the `TACResQ-Admin` Free web service on the repository's `main` branch.
- No TACResQ FCM Cron Job or Background Worker is present in the workspace service inventory.
- A read-only search of the TACResQ web-service application logs from 2026-12-04 through 2026-12-05 found no FCM dispatch log entries.
- The Render service's direct environment-key inventory includes `FCM_PROJECT_ID`, `SUPABASE_URL`, `SUPABASE_SECRET_KEY`, and `GOOGLE_APPLICATION_CREDENTIALS`, but does not list `FCM_DISPATCH_WEBHOOK_SECRET`. The inventory omits variables inherited from linked environment groups, so the webhook secret's effective presence remains unverified; no environment values were read.
- The web service remains a web-only process; its startup configuration does not invoke `php artisan tacresq:dispatch-fcm`.

### Diagnosis

The app is persisting notifications and the backend has registered FCM tokens, but the automatic worker/trigger that claims eligible delivery pairs and calls Firebase is not configured in the inspected production topology. This explains why messages can appear in the in-app inbox while no corresponding FCM delivery attempts or device pushes are observed.

This is an execution/configuration gap, not evidence that the notification-insert path failed. The 19 eligible pairs are a read-only snapshot and may change as notifications are read, tokens rotate, profiles change, or devices acknowledge Realtime delivery.

### Remaining production activation gates

1. Confirm the existing Render webhook endpoint deployment is live and its protected HMAC environment value is present without exposing the value.
2. Obtain explicit authorization before enabling `pg_cron`/`pg_net`, creating Vault secrets, or scheduling the production job.
3. After approval, configure the documented due-work-only Supabase Cron trigger; do not add a second sender or a polling loop to the Free web service.
4. Run a non-sensitive synthetic notification through the scheduled path and verify the Render aggregate dispatch result, FCM provider acceptance, and receipt on a dedicated test device.
5. Verify the same test across foreground/background states, notification permission granted/denied, token refresh, sign-out, and account switching.

Until those gates pass, FCM remains unverified in production and the persistent in-app inbox remains authoritative.
