# Location reader freshness and access review

## Scope

Review the database boundary for responder location writes and dispatcher location reads, with emphasis on access control, timestamp trust, and emergency-operation reliability.

This review covers repository source plus a read-only inspection of the live TACResQ Supabase catalog and migration ledger. The receipt-freshness migration was subsequently applied to the live project; this review did not modify Storage policies or runtime configuration.

## Access-control findings

### Location writes

The current `api_record_location_v2` public function is a SECURITY INVOKER wrapper around the private `private.tacresq_record_location_v2` SECURITY DEFINER implementation.

The private writer:

- Derives the actor profile from `auth.uid()`; it does not accept a client-selected profile ID.
- Requires a responder/driver profile with a matching assignment to the incident.
- Requires both the incident and that unit's assignment status to be `en_route`.
- Validates latitude, longitude, accuracy, and the client capture timestamp bounds.
- Locks the incident and assignment rows, then serializes writes by actor before applying an eight-second interval limit.
- Inserts through the private helper after direct authenticated INSERT on `location_logs` has been revoked.
- Uses server-generated `received_at` separately from client-supplied `recorded_at`.

The public wrapper and private implementation have explicit authenticated execute grants; anonymous/public execution is revoked in the reviewed migration.

### Location reads

The current `api_active_responder_locations` public RPC delegates to a private SECURITY DEFINER helper. The helper checks that the caller's current profile role is dispatcher before reading location rows. It returns only the latest eligible point per incident/unit and limits results to incidents and individual assignments that are both `en_route`.

The query validates coordinate ranges and non-negative accuracy. The guarded private wrapper checks that the caller has an active account and the `dispatcher` role before invoking the internal coordinate query. The wrapper is executable by authenticated callers; the renamed internal query helper is not directly executable by `PUBLIC`, `anon`, or `authenticated`. The public RPC remains an invoker-security entry point.

The reviewed boundary does not show an obvious route for requesters, responders, drivers, or Admin accounts to use this dispatcher location reader successfully. This conclusion is limited to the reviewed source definitions and grants; it is not a live catalog verification.

## Finding: receipt-time freshness mismatch — corrected in source

The writer accepts `p_recorded_at` from the device, defaulting it to database time only when omitted. It permits capture timestamps up to 15 minutes old and up to five minutes in the future. It stores a separate server receipt timestamp in `received_at`.

The previous reader ordered candidate points by `COALESCE(received_at, recorded_at)` but applied its two-minute visibility window to the device-controlled `recorded_at`. A point accepted recently by the server could therefore disappear from the dispatcher's active-location response when the device clock was behind.

Migration `20261206115955_dispatcher_location_receipt_freshness.sql` corrects that mismatch without changing the six-column public RPC response:

- `received_at` (falling back to `recorded_at` for legacy rows) controls the two-minute ingestion-recency window and latest-point ordering.
- `recorded_at` remains the original device capture timestamp and is still returned unchanged.
- Android continues to label capture age independently: under 30 seconds is Fresh, up to two minutes is Aging, and older captures are Stale. Future capture timestamps are not presented as fresh.
- The existing active-dispatcher wrapper, incident and assignment `en_route` filters, coordinate validation, and authenticated-only execute grant on the guarded wrapper are preserved. The internal coordinate query remains inaccessible directly to client roles.

Deployment verification: Supabase applied this migration under version `20261206115955`. A post-apply catalog check confirmed the updated internal helper definition, no direct EXECUTE privilege for `authenticated` on that helper, EXECUTE on the guarded wrapper for `authenticated`, and no wrapper EXECUTE for `anon`. The live project had zero en-route assignments at verification time, so live responder-row behavior still requires a device/dispatcher test. A client-supplied capture time remains unsuitable as proof of physical presence or as a trusted security timestamp.

## Additional privacy and operational safeguards

- Keep exact responder coordinates out of general Admin audit logs and aggregate analytics.
- Restrict live coordinate access to dispatch workflows that need it; do not broaden access to all Admin accounts by convenience.
- Keep the two-minute live-map window bounded and explicit in UI copy; distinguish no recent location from no active assignment.
- Avoid logging coordinate values in telemetry, errors, or request bodies.
- Ensure any future location observability records only metadata and cannot delay SOS creation, assignment, status updates, or GPS writes.
- Verify live RLS policies and function grants before claiming the deployed project matches the repository.

## Repository evidence reviewed

- `supabase/migrations/20261112215429_isolate_per_responder_location_writer.sql`
- `supabase/migrations/20261112215554_isolate_multi_responder_location_reader.sql`
- `supabase/migrations/20261122050839_restrict_incident_assignment_table_privileges.sql`
- `supabase/migrations/20261125020907_account_lifecycle_claimability_and_responder_read_guard.sql`
- `supabase/migrations/20261023103737_per_responder_assignment_status.sql`

The freshness migration changes only the private reader implementation; the public RPC signature and guarded wrapper remain unchanged. The migration is deployed to the live TACResQ Supabase project; no runtime configuration was changed.
