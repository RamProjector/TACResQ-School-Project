# TACResQ Admin Portal

## Available sections

- **Overview:** account totals and recent recorded system activity.
- **Users & roles:** application users, assigned roles, role changes, per-user activity, and each user's recorded authentication sessions.
- **System logs:** recorded user operations and session activity.
- **Settings:** workspace preferences, accessibility, password changes, TOTP enrollment/disablement, backup authenticators, WebAuthn factors, and current-account sign-out.
- **Device security:** global registered-device records and registry events. Device-registry revocation does not itself terminate Auth sessions or immediately invalidate access tokens.

## Required system log record

Each user operation must use these fields:

`session_id`, `log_id`, `actions`, `description`, `ip_address`, `timestamp`, and `device_used`.

The allowed `actions` values are **ADD**, **EDIT**, and **DELETE**.

The System logs page reads the protected event feed. Do not treat the presence of an event in that feed as proof that every source writes all seven required fields. Confirm each action writer and its field mapping before marking the logging criterion complete.

## Authorization and permission checks

The portal does not expose a separate diagram page. Authorization remains enforced by the application and protected backend operations: resolve the authenticated user and session, verify the assigned role and permission for the requested action, reject unauthorized operations, and record security-relevant outcomes for administrator investigation. Unauthorized operations must trigger the configured administrator warning and notification path.

The directory displays assigned roles. Role changes and privileged operations must continue to use the protected server-side authorization path; a visual role label is not an authorization decision.

## Administrator access

Administrator sign-in retains the existing protected authentication and authorization checks. The Admin portal does not replace server-side role enforcement or the protected system-log readers.
