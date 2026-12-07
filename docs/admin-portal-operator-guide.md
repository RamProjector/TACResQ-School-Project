# TACResQ Admin Portal

## Available sections

- **Overview:** administrator-facing account totals, recent recorded system activity, and period-scoped request reporting. It includes a daily area/line trend, current status doughnut, average-versus-median assignment comparison bars, a 7/30/90-day period selector, and CSV export. It is not a dispatch operations dashboard.
- **Users & roles:** application users, assigned roles, protected role changes, per-user activity, and each user's recorded authentication sessions.
- **Security:** current administrator account protection (password, TOTP on/off, backup authenticators, WebAuthn passkeys, MFA assurance) and read-only session inventory for the signed-in account.
- **System logs:** the protected event-investigation workspace for recorded user operations and session activity. Source coverage varies; an empty feed is not proof that no suspicious activity occurred.
- **Settings:** browser-local workspace preferences and accessibility options only.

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
