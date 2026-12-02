# TACResQ Admin Portal

## Available sections

- **Overview:** account totals and recent recorded system activity.
- **Users & roles:** application users, assigned roles, role changes, and each user's recorded authentication sessions.
- **System logs:** recorded user operations and session activity.
- **IDS/IPS flowchart:** the user, session, role/permission validation, operation logging, and administrator notification process.

## System log fields

Each user operation is recorded with the required fields:

`session_id`, `log_id`, `actions`, `description`, `ip_address`, `timestamp`, and `device_used`.

The allowed operation values are **ADD**, **EDIT**, and **DELETE**.

## Role and permission checks

The administrator reviews each user's assigned role and its applicable permissions. A role or permission assignment that does not apply to the user must be treated as a discrepancy and reported to the administrator.

## Administrator access

Administrator sign-in retains the existing protected authentication and authorization checks. The Admin portal does not replace server-side role enforcement or the protected system-log readers.
