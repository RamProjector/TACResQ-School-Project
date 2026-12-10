from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
store = (ROOT / "app/src/main/java/com/tacresq/app/data/local/SessionStore.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
service = (ROOT / "app/src/main/java/com/tacresq/app/location/ResponderLocationTrackingService.kt").read_text()
provider = (ROOT / "app/src/main/java/com/tacresq/app/location/LocationProvider.kt").read_text()
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
migration = (ROOT / "supabase/migrations/20261210060000_responder_location_idempotency_outbox.sql").read_text()

assert 'pending_responder_location_v1' in store
assert 'encrypt(gson.toJson(record))' in store
assert 'inMemoryPendingResponderLocation = record' in store
assert 'prefs.remove(pendingResponderLocationKey)' in store
assert '14L * 60L * 1000L' in store
assert 'PendingResponderLocation' in repository
assert 'cacheResponderLocation(user.id, incidentId, capture.fix)' in service
assert 'recordResponderLocation(incidentId, capture.fix, eventId, expectedOwnerUserId = user.id)' in service
assert 'clearPendingResponderLocation(it)' in service
assert 'clearPendingResponderLocationForIncident(incidentId)' in service
assert 'clearPendingResponderLocationForIncident(stoppedIncidentId)' in service
assert 'locationProvider.connectivityRestoredEvents().map { locationProvider.currentResponderFix() }' in service
assert 'NetworkCapabilities.NET_CAPABILITY_VALIDATED' in provider
assert 'NetworkCapabilities.NET_CAPABILITY_INTERNET' in provider
assert 'registerDefaultNetworkCallback(callback)' in provider
assert 'unregisterNetworkCallback(callback)' in provider
assert 'setGranularity(Granularity.GRANULARITY_COARSE)' in provider
assert 'setMaxUpdateAgeMillis(0L)' in provider
assert 'ACCESS_NETWORK_STATE' in manifest
assert 'delay(8_500L)' in repository
assert 'failure?.httpCode == 422' in repository
assert 'too quickly' in repository
assert 'failure.hasHttpStatus(401, 403, 404)' in service
assert 'failure.hasHttpStatus(401, 403, 404, 422)' not in service
assert 'return write()' in repository
assert 'catch (cancelled: CancellationException)' in repository
assert 'activeUserId == ownerUserId' in repository
assert 'activeUserId != expectedOwnerUserId' in repository
assert 'expectedOwnerUserId = user.id' in service
assert '@POST("rest/v1/rpc/api_record_location_v3")' in api
assert 'return rpc.recordLocation(request)' in api
assert 'return if (bridgeRpc != null) bridgeRpc.recordLocation(request)' not in api
assert 'client_event_id uuid' in migration
assert "account_status = 'active'" in migration
assert 'FOR SHARE' in migration
assert 'tacresq_record_location_v3_internal' in migration
assert 'FROM PUBLIC, anon, authenticated' in migration
assert 'CREATE UNIQUE INDEX' in migration
assert 'pg_advisory_xact_lock(actor_id)' in migration
assert migration.index('IF result_id IS NOT NULL THEN') < migration.index("interval '8 seconds'")
assert 'Location event identifier was reused with a different payload' in migration
assert "incident_status IS DISTINCT FROM 'en_route'" in migration
assert "assignment_status IS DISTINCT FROM 'en_route'" in migration
assert "interval '15 minutes'" in migration
assert 'REVOKE ALL ON FUNCTION public.api_record_location_v3' in migration
assert 'GRANT EXECUTE ON FUNCTION public.api_record_location_v3' in migration
print("Responder location outbox contract checks passed.")
