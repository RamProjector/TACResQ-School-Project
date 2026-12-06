# TACResQ Admin Portal

## Available sections

- **Overview:** current administrator-facing account totals and recent recorded system activity. It is not a dispatch operations dashboard.
- **Analytics & reports:** period-scoped request aggregates, status mix, first-assignment timing, daily trends, and CSV export. Report definitions and time ranges are shown in the workspace.
- **Users & roles:** application users, assigned roles, protected role changes, per-user activity, and each user's recorded authentication sessions.
- **System logs:** the protected event-investigation workspace for recorded user operations and session activity. Source coverage varies; an empty feed is not proof that no suspicious activity occurred.
- **Settings:** browser-local workspace preferences and accessibility options, plus account protection controls for password changes, TOTP, backup authenticators, WebAuthn factors, and current-account session management.

The separate **Device Security** page is retired. Device-security source records may still be relevant to System Logs when those records exist, but the Admin portal does not present a separate global device inventory or claim that a trusted device-event feed is active.

## Required system log record

Each user operation must use these fields:

`session_id`, `log_id`, `actions`, `description`, `ip_address`, `timestamp`, and `device_used`.

The allowed `actions` values are **ADD**, **EDIT**, and **DELETE**.

The System Logs page reads the protected event feed. Do not treat the presence of an event in that feed as proof that every source writes all seven required fields. Confirm each action writer and its field mapping before marking the logging criterion complete. IP and device details are source-dependent and must not be fabricated when a source does not record them.

## Authorization and permission checks

Authorization remains enforced by the application and protected backend operations: resolve the authenticated user and session, verify the assigned role and permission for the requested action, reject unauthorized operations, and record security-relevant outcomes for administrator investigation. A visual role label is not an authorization decision.

The coursework criterion expects warnings and notifications for unauthorized or non-applicable role operations. Do not claim that this pipeline is live until the trusted server-side event writer, eligibility policy, notification fan-out, and delivery path have been verified. The browser must not synthesize security alerts from missing records or correlation references.

## Administrator access

Administrator sign-in retains the existing protected authentication and authorization checks, including Supabase Auth MFA/TOTP and AAL2 gates for privileged account-security operations. The Admin portal does not replace server-side role enforcement or the protected System Logs readers.
