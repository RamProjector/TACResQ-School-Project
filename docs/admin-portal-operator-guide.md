# TACResQ Admin Portal

## Available sections

- **Overview:** account totals and recent recorded system activity.
- **Users & roles:** application users, assigned roles, role changes, per-user activity, and each user's recorded authentication sessions.
- **System logs:** recorded user operations and session activity.
- **IDS/IPS flowchart:** the required user, session, role/permission validation, operation logging, and administrator notification process.

## Required system log record

Each user operation must use these fields:

`session_id`, `log_id`, `actions`, `description`, `ip_address`, `timestamp`, and `device_used`.

The allowed `actions` values are **ADD**, **EDIT**, and **DELETE**.

The System logs page reads the protected event feed. Do not treat the presence of an event in that feed as proof that every source writes all seven required fields. Confirm each action writer and its field mapping before marking the logging criterion complete.

## Role and permission checks

The required IDS/IPS process compares each user's assigned role or roles and permissions with the requested operation. An assignment that does not apply to the user must prevent the operation, be recorded, and trigger an administrator warning and notification.

The directory currently displays the assigned role. A complete role/permission mapping and trusted discrepancy-detection/notification path must be verified before this criterion is considered complete.

## Administrator access

Administrator sign-in retains the existing protected authentication and authorization checks. The Admin portal does not replace server-side role enforcement or the protected system-log readers.
