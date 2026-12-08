# Account soft deletion and data-retention safety

**Status:** implementation review for PR #416. This describes an access-state change, not physical deletion, a legal opinion, or an approved retention schedule.

## Decision

TACResQ account deletion is a **terminal soft-delete flag**. It is not a requester-submitted deletion request and does not create a review queue. An authorized Admin performs the action through the existing AAL2/TOTP-protected account-lifecycle control.

The transition sets `profiles.account_status = 'deleted'` and records `deleted_at`, `deleted_by`, and `deletion_reason`. It does not delete the Auth identity, profile row, incident, assignment, chat, location, media, notification, FCM, SOS idempotency, or audit records.

## Access behavior

- The existing `private.tacresq_current_account_active()` helper returns true only when the current profile status is `active`. A `deleted` account therefore fails the same active-account RLS and RPC checks as a suspended account.
- The existing public-table write guard also rejects writes made with a deleted account's still-valid JWT because it uses that current-database-state helper.
- The account status is read from the database, not trusted from user-editable JWT metadata.
- The status transition and immutable lifecycle audit insert occur in one database transaction.
- Only an active Admin with verified TOTP/AAL2 and a recent WebAuthn step-up can invoke the public Admin lifecycle RPC. Admin accounts cannot be soft-deleted through this workflow, and an administrator cannot change their own status.
- The transition is compare-and-set against the status shown in the directory. Stale Admin views cannot overwrite a concurrent lifecycle change.
- Active responder/driver assignments must be released or completed before suspension or soft deletion.
- `deleted` is terminal in this workflow. The UI and RPC do not provide reactivation from that state.

A user may still hold an Auth session until the token expires or is revoked, but protected TACResQ data and operations must reject that session based on the current profile status. The implementation does not claim that the Auth identity itself is removed or disabled at the Supabase Auth provider.

## Why records are retained

The schema intentionally couples Auth identity removal to profile deletion. Relevant foreign-key behavior includes:

| Relation | Foreign-key behavior | Consequence of physical deletion |
|---|---|---|
| `auth.users → public.profiles.auth_user_id` | `ON DELETE CASCADE` | Removing an Auth identity attempts to remove its profile. |
| `public.profiles → public.incidents.requester_id` | Default NO ACTION | Incident requester attribution can block profile deletion. |
| `public.profiles → public.incidents.assigned_to` | Default NO ACTION | Assignment attribution can block profile deletion. |
| `public.incident_assignments.user_id` | `ON DELETE RESTRICT` | Assignment history can block profile deletion. |
| `public.user_devices.profile_id` | `ON DELETE RESTRICT` | Device history can block profile deletion. |
| `public.incident_request_media.uploaded_by` | `ON DELETE RESTRICT` | Evidence attribution can block profile deletion. |
| `public.incident_messages.sender_id` | `ON DELETE CASCADE` | Chat messages could be erased. |
| `public.location_logs.user_id` | `ON DELETE CASCADE` | Responder location history could be erased. |
| `public.fcm_tokens.profile_id` | `ON DELETE CASCADE` | Push-token records could be erased. |
| `public.incident_submission_keys.requester_id` | `ON DELETE CASCADE` | SOS idempotency history could be erased. |
| `public.user_notifications.recipient_user_id` | `ON DELETE CASCADE` | Notification history could be erased. |
| `public.incident_request_edit_logs.requester_id` | Default NO ACTION | Request-edit history can block profile deletion. |

These relationships are why a physical Auth/profile deletion is not the requested behavior. Soft deletion leaves the relational graph intact and only changes the account's access state.

## Admin safeguards

The lifecycle action requires a reason of 10–500 characters and an exact `DELETE` confirmation in the Admin UI. The database independently validates the reason, actor, target, expected status, MFA state, and active assignment constraints. The UI confirmation is not treated as a security boundary.

The immutable `account_lifecycle_audit_logs` table records the actor identity, target profile, previous status, new status, reason, and timestamp. Direct client access to the audit table remains revoked.

## Separate Laravel Sanctum identity boundary

The repository also contains a legacy/local Laravel Sanctum account store with its own `users.is_suspended` lifecycle. Those local accounts are deliberately not linked to Supabase Auth profiles by email or another inferred identifier. This Supabase soft-delete transition therefore does not mutate a local Sanctum user. The Supabase-backed Android app and Supabase bridge are blocked by the profile status; an independently provisioned local Sanctum identity remains governed by its own local lifecycle and must not be assumed to represent the same person.

If TACRU later requires local Sanctum accounts to support terminal soft deletion, that needs a separate local-admin workflow with its own authenticated actor, TOTP/re-authentication, append-only local audit, and protected-route tests. Do not add automatic cross-provider matching.

## Explicit non-goals

- No public account-deletion request route or requester submission API.
- No approval/rejection/withdrawal queue.
- No Supabase Auth `deleteUser` call.
- No profile deletion, cascade, truncation, or cleanup of related operational data.
- No promise of a legal retention duration; TACRU must publish its approved retention policy separately.
- No claim that an existing Auth session is immediately revoked by the soft-delete transition.

## Validation boundary

The migration is repository-only until reviewed and explicitly approved for deployment. Clean local migration replay and runtime contract tests must prove the constraints, active-account denial, assignment guard, AAL2 authorization, terminal transition, and audit atomicity. No production migration or live account status change is performed by this PR.
