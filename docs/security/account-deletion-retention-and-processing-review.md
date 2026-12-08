# Account deletion: retention and execution safety review

**Status:** engineering review for PR #416. This is not an approved retention schedule, legal opinion, or authorization to delete production data.

## Decision

Do not implement an automatic Auth-user/profile deletion step yet. The current schema couples Auth identity removal to profile deletion, and profile deletion has both cascading and restrictive effects across emergency-response data. The request workflow therefore stops at **Approved for processing** until TACRU's data owner approves the retention schedule and the processing procedure.

## Confirmed relational effects

The repository migrations define the following relevant foreign-key behavior:

| Relation | Foreign-key behavior | Consequence for deletion |
|---|---|---|
| `auth.users → public.profiles.auth_user_id` | `ON DELETE CASCADE` | Deleting an Auth identity automatically attempts to delete its profile. |
| `public.profiles → public.incidents.requester_id` | No explicit delete action (default NO ACTION) | A profile referenced as an incident requester blocks profile deletion unless the incident reference is deliberately handled first. |
| `public.profiles → public.incidents.assigned_to` | No explicit delete action (default NO ACTION) | Historical/current responder assignment references can block profile deletion. |
| `public.incident_assignments.user_id` | `ON DELETE RESTRICT` | Assignment history/relationships can block profile deletion. |
| `public.user_devices.profile_id` | `ON DELETE RESTRICT` | Device records can block profile deletion. |
| `public.incident_request_media.uploaded_by` | `ON DELETE RESTRICT` | Uploaded evidence attribution can block profile deletion. |
| `public.incident_messages.sender_id` | `ON DELETE CASCADE` | Profile deletion can erase incident chat messages authored by the account. |
| `public.location_logs.user_id` | `ON DELETE CASCADE` | Profile deletion can erase location history, including responder tracking evidence. |
| `public.fcm_tokens.profile_id` | `ON DELETE CASCADE` | Registered push tokens are removed with the profile. |
| `public.incident_submission_keys.requester_id` | `ON DELETE CASCADE` | SOS idempotency records are removed with the profile. |
| `public.user_notifications.recipient_user_id` | `ON DELETE CASCADE` | Notification history is removed with the profile. |
| `public.notification_realtime_acknowledgements.profile_id` | `ON DELETE CASCADE` | Per-device notification acknowledgement records are removed with the profile. |
| `public.incident_request_edit_logs.requester_id` | No explicit delete action (default NO ACTION) | Request-edit history can block profile deletion. |

The account-deletion request and event tables intentionally do not cascade with the Auth identity. The request's `profile_id` is `ON DELETE SET NULL`; event history stores the actor Auth UUID/profile ID as historical values and is append-only. This preserves the request trail if a future approved process changes identity linkage.

## Why approval is not completion

A naive call to Supabase Auth Admin `deleteUser` is not a safe implementation for this schema. It invokes the Auth-to-profile cascade. Depending on the account's incident, assignment, device, and media relationships, that can either:

1. fail because NO ACTION / RESTRICT references remain; or
2. succeed while cascading away messages, location logs, notifications, FCM registrations, and SOS idempotency records.

Neither outcome is an acceptable default for an emergency-response system. Do not work around the constraints by disabling triggers, dropping foreign keys, or deleting related rows in bulk.

## Required owner decisions before an executor is built

TACRU's authorized data owner must approve, in writing:

1. **Retention periods and legal basis** for incident requests, status history, responder assignments, chat, uploaded media, location records, notifications, and audit/security events.
2. **Identity treatment:** whether the profile is retained with anonymized identity fields, detached from Auth, or deleted after all required historical attribution has been preserved.
3. **Evidence handling:** whether incident media and chat are retained, redacted, or removed, including storage-object handling and attribution.
4. **Operational safeguards:** treatment of active incidents/assignments, open account requests, suspended accounts, legal holds, and requests from privileged/dispatcher/responder accounts.
5. **Completion proof:** the trusted service identity, per-table/object operation receipt, retry/idempotency behavior, failure recovery, and the exact event that may transition a request to `completed`.
6. **Requester communication:** what is deleted, what is retained, and how the requester can obtain the result without disclosing protected emergency records.

## Safe next implementation sequence

Once those decisions are approved:

1. Build a read-only per-account impact preview that enumerates all dependent records and storage objects without exposing other users' data.
2. Add a server-only, idempotent processing worker; never put a Supabase service-role key in Android or browser code.
3. Preserve incident and audit attribution using an approved anonymization/detachment model before any Auth identity removal.
4. Record every operation and failure in an append-only event trail, with retries safe against partial completion.
5. Permit `completed` only from the trusted worker after it verifies all required steps; remove any manual Admin path to mark completion.
6. Test all FK combinations, storage cleanup, concurrent requests, worker retries, and failure rollback against disposable Supabase fixtures before any hosted rollout.

## Source migrations reviewed

- `20261015080806_tacresq_core_schema.sql` — Auth/profile linkage, incidents, incident status history, and location logs.
- `20261023031801_durable_sos_idempotency.sql` — requester-scoped SOS submission keys.
- `20261023081706_dispatch_team_assignment.sql` — responder assignment references and RESTRICT behavior.
- `20261105235009_persistent_in_app_notifications.sql` — notification recipient linkage.
- `20261108092044_incident_scoped_chat.sql` — incident messages and sender cascade.
- `20261122050845_device_security_registry_foundation.sql` — device/profile RESTRICT relationship.
- `20261204110000_realtime_notification_delivery_ack.sql` — notification acknowledgement linkage.
- `20261205160000_incident_request_media_foundation.sql` — uploaded-media attribution and RESTRICT behavior.

**Deployment boundary:** this review changes no database, Auth identity, storage object, secret, Render service, or live user data.