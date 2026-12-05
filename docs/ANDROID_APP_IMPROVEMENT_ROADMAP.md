# TACResQ Android app improvement roadmap

This roadmap separates verified implementation from proposed work. It is scoped to the TACResQ Android application and its required Supabase/Render integration; it does not include the separate LifeLink project or the web Admin portal.

## Priority 1 — trustworthy live responder locations

**Current branch implementation**

- Use server-generated `location_logs.received_at` for the dispatcher's two-minute ingestion-recency window.
- Continue returning the existing device capture timestamp `recorded_at`; do not reinterpret or replace it.
- Keep Android's Fresh/Aging/Stale labels based on capture age, so a recently received but delayed fix cannot be mistaken for a current device position.
- Preserve dispatcher-only authorization, incident and per-responder `en_route` checks, coordinate validation, and the existing RPC response shape.
- Add source-contract coverage and update the location/security documentation.

**Still requires deployment/device verification**

- Confirm the new Supabase migration is applied to the intended environment.
- Exercise clock-behind, clock-ahead, delayed upload, stale point, and assignment-ended cases against authenticated dispatcher/responder accounts.
- Verify marker state and age labels on a physical Android device.

## Priority 2 — responder tracking continuity

- Make tracking state explicit across starting, active, waiting-for-fix, sending, temporarily offline, permission-revoked, settings-disabled, assignment-ended, and stopped states.
- On a recoverable network interruption, keep the user-visible service state honest and resume only with a newly captured, validated fix after connectivity returns.
- Do not replay old queued coordinates as if they were current. If diagnostic history is needed, keep it separate from live-location writes and do not broaden retention or access.
- Ensure stale callbacks from an ended assignment/session cannot update the current tracking status.
- Keep the visible foreground-service notification and explicit user start/stop boundary; do not add silent background or boot-time tracking.

## Priority 3 — assignment synchronization across roles

- Verify that dispatcher assignment, responder claim, release, and reassignment converge to the same server-confirmed state.
- Handle concurrent dispatcher actions and assignment changes while a responder is sharing location.
- Reconcile stale local screens after Realtime reconnect, app resume, or ambiguous request outcomes.
- Show clear pending, confirmed, and failed feedback; never display an optimistic assignment as server-confirmed.
- Stop location sharing promptly when the server confirms that the responder is no longer assigned or en route.

## Priority 4 — emergency request and evidence resilience

- Preserve the existing idempotent pending-SOS and requester-evidence retry behavior.
- Verify retries after process death, account switch, token expiry, and intermittent connectivity.
- Keep pending, server-confirmed, failed, and explicitly discarded states distinguishable.
- Prevent duplicate incidents or duplicate attachments after ambiguous network responses.
- Keep private evidence files owner-bound and clean them only after confirmed completion or explicit discard.

## Priority 5 — notifications and incident messaging

- Verify FCM token registration, rotation, invalidation, recipient selection, and account-switch cleanup.
- Reconcile push delivery with the in-app notification inbox without duplicate alerts or unread-count drift.
- Verify acknowledgement and read state across multiple devices and Realtime reconnects.
- Give incident messages explicit sending, sent, and failed states with safe retry and duplicate prevention.
- Test foreground, background, terminated-app, offline, and expired-session scenarios. Treat FCM delivery as best-effort; the in-app inbox remains the durable record.

## Priority 6 — role workflow, accessibility, and performance

- Review requester, responder/driver, and dispatcher journeys independently; keep Android Admin functionality out of the app.
- Remove dead-end actions and make the next operational action obvious without adding unnecessary status controls.
- Validate font scaling, TalkBack labels, touch targets, contrast, keyboard/inset behavior, and narrow screens.
- Bound image/video memory, cancel obsolete requests, release map/player/location resources, and prevent duplicate Realtime subscriptions.
- Check battery and network behavior under long-running responder sessions.

## Validation gates for each implementation batch

1. Inspect the exact current `main` source and existing tests before editing.
2. Make one cohesive set of changes; avoid stacking unrelated features in one PR.
3. Add regression tests for the behavior and the failure modes, not only source-string checks where executable tests are practical.
4. Run the repository's required CI, Android compile/lint/test workflows, SQL migration replay, and relevant authorization contracts.
5. Review the complete diff against the exact base SHA; verify no production data is deleted or rewritten.
6. Verify the exact PR head SHA, all required checks, mergeability, and unresolved review threads before merge.
7. Report separately what is implemented in source, what CI verified, and what still needs live Supabase or physical-device verification.

## Current implementation status

- [x] Dispatcher location ingestion freshness correction is implemented in the current feature branch migration and contract test.
- [ ] Supabase deployment and physical-device behavior for that correction are not yet verified.
- [ ] Responder tracking recovery improvements are planned, not implemented by this branch.
- [ ] Assignment synchronization, notification/messaging reliability, and accessibility/performance batches are planned, not implemented by this branch.
