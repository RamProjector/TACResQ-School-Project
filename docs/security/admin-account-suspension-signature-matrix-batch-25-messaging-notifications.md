# Account suspension authorization matrix — batch 25: messaging and notifications

**Evidence:** clean-replay snapshot, callable crosswalk, Storage inventory, and Edge Function review. Service-role paths require explicit checks because client RLS does not constrain service-role access.

| Exact callable / surface | Operation | Branch guard evidence | Remaining proof / decision |
|---|---|---|---|
| `api_my_incident_messages(bigint,integer,bigint)` | Chat history | Read guard migration and active-aware chat authorization helper are documented. | Same-valid-JWT suspended read denial; verify pagination cursor cannot cross incident membership. |
| `api_send_incident_message(bigint,text,uuid)` | Send chat text | Idempotency guard migration checks active-aware profile/chat access before replay lookup. | Test duplicate request, cross-incident membership, suspended sender, and concurrent suspension. |
| `api_send_incident_image_message(bigint,text,text,text,bigint,uuid)` | Finalize image message | Guarded idempotency path and Storage authorization are documented. | Test reservation ownership, object metadata, replay ordering, and suspended finalization. |
| `api_reserve_incident_image_upload` | Reserve image upload | Identified in chat idempotency migration and source contract. | Resolve exact signature from fresh replay; test same-JWT denial before reservation lookup. |
| Storage `incident-chat-attachments` INSERT/SELECT | Upload/download | Active-aware authorization helpers are documented in the object policies. | Execute HTTP-level Storage tests for old-object download and new upload; SQL policy tests alone are not HTTP integration proof. |
| `api_my_notifications(integer)` | Notification list | Read guard migration is documented for active account-aware caller. | Test suspended list denial and no row/count metadata leakage. |
| `api_my_unread_notifications_page(integer,timestamp with time zone,bigint)` | Unread emergency recovery page | New caller-scoped, active-profile RPC; returns unread rows only with composite keyset cursor. | Verify same-JWT suspension denial, owner isolation, stable cursor progression, and read-row exclusion. |
| `api_my_notification(bigint)` | Notification detail | Read guard migration is documented for active account-aware caller. | Test ownership and suspended same-JWT denial. |
| `api_mark_notification_read(bigint)` | Mark read | Included in the notification read/write guard review. | Verify active-state check precedes row mutation and replay; run positive/negative tests. |
| `api_register_fcm_token(text)` | Register device token | Registration wrapper requires active profile lock. | Test suspended token registration denial and duplicate-device behavior. |
| `api_unregister_fcm_token(text)` | Self-cleanup | Narrow suspended-user cleanup exception is documented. | Prove only caller-owned token removal is possible; no arbitrary profile/token deletion. |
| `api_ack_emergency_notification(bigint)` | Human emergency acknowledgement | Caller-owned, role-matched emergency notification only; idempotently sets `acknowledged_at` without changing `read_at`. | Clean-replay owner/outsider and suspended-caller tests; UI and real-device alarm lifecycle still require verification. |
| `api_my_unacknowledged_emergency_alerts_page(integer,timestamp with time zone,bigint)` | Actionable emergency alert recovery | Caller-scoped, role/actionability-filtered keyset page; excludes acknowledged alerts but deliberately includes read-but-unacknowledged alerts. | Verify read/ack separation, actionability transitions, cursor progression, and multi-incident alarm behavior. |
| `api_ack_notification_realtime(bigint,text)` | Realtime notification acknowledgement / FCM fallback | Active account, on-duty responder/driver, notification ownership, and registered-token ownership are checked in the pinned SECURITY DEFINER RPC; only a SHA-256 token hash is stored. | Disposable PostgreSQL replay covers owner acknowledgement, wrong-token rejection, hash-only storage, and per-device FCM fallback; hosted migration and production dispatcher activation remain deployment gates. |
| `tacresq-notify` Edge Function | Push dispatch | Source review found service-role profile/recipient reads; a later source contract is described as rejecting suspended actor and filtering active recipients before FCM lookup. | Execute isolated Deno tests with fetch/OAuth/FCM spies; prove denied actor/recipient causes zero provider calls. |
 
## Required test cases

- Suspended sender cannot read/send/replay chat or upload/download attachments with the same unexpired JWT.
- Active incident participants retain normal chat and image behavior.
- Suspended recipient is filtered before token lookup; no Google OAuth or FCM request occurs for a denied event/recipient.
- Unregister remains narrowly self-service and does not become a general suspended-account write bypass.
- Pagination and idempotency responses reveal no protected history to suspended callers.

**Status:** Catalog/source review only. No Deno provider-spy suite or HTTP Storage integration suite is claimed as executed.


## Current-branch signature reconciliation

The image reservation row's exact callable signature is public.api_reserve_incident_image_upload(bigint,text,bigint,uuid). It is an authenticated-callable public SECURITY DEFINER entry point in the current 39-signature public definer inventory. Its active-account/idempotency guard must execute before returning a prior reservation or creating a new one.

The current public API callable inventory now includes 39 SECURITY DEFINER and 11 SECURITY INVOKER functions; five separately named device_security_* definers are inventoried independently. The current private callable inventory also includes private.tacresq_upload_reservation_allows_insert(text,text,bigint), an authenticated-callable SECURITY DEFINER helper used by the Storage reservation policy chain. Treat this helper as an independent callable entry point and inspect its exact grants and behavior; do not infer its safety only from the public reservation RPC.

The earlier source note that the private active-responder location helper lacked current guard proof is historical; the current crosswalk and lifecycle migrations describe its guarded wrapper and inaccessible internal query. Keep Storage HTTP upload/download and Deno provider-spy tests as outstanding until those tests actually execute.

## Realtime-first notification acknowledgement — 2026-12-04

The new `api_ack_notification_realtime(bigint,text)` entry point is a responder/driver-only acknowledgement. It rejects suspended accounts, off-duty field roles, notification IDs belonging to another profile, and FCM tokens not registered to the authenticated profile. The delivery ledger stores only a one-way token hash. The FCM claim gate waits 20 seconds and excludes acknowledged notification/token pairs independently, so a receipt on one device does not suppress fallback on another.

The clean-replay queue test exercises a successful acknowledgement, wrong-token rejection, hash-only storage, and the second-device fallback. Production migration deployment and automatic Render dispatcher execution are not claimed by this source review.
