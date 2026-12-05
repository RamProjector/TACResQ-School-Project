-- Separate responder-location ingestion freshness from device capture age.
-- A recently accepted fix must remain visible to dispatch even when the device
-- clock is behind. The client still receives recorded_at and labels old captures
-- as stale; receipt time is not evidence that the coordinate itself is current.
BEGIN;

CREATE OR REPLACE FUNCTION private.tacresq_active_responder_locations()
RETURNS TABLE (
  incident_id bigint,
  user_id bigint,
  latitude double precision,
  longitude double precision,
  accuracy_m real,
  recorded_at timestamptz
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  IF private.tacresq_actor_role() IS DISTINCT FROM 'dispatcher' THEN
    RAISE EXCEPTION 'Only dispatchers can view responder locations'
      USING ERRCODE = '42501';
  END IF;

  RETURN QUERY
    SELECT DISTINCT ON (i.id, l.user_id)
      i.id, l.user_id, l.latitude, l.longitude, l.accuracy_m, l.recorded_at
    FROM public.incidents i
    JOIN public.incident_assignments a ON a.incident_id = i.id
    JOIN public.location_logs l ON l.incident_id = i.id AND l.user_id = a.user_id
    WHERE i.status = 'en_route'
      AND a.responder_status = 'en_route'
      AND l.latitude BETWEEN -90 AND 90
      AND l.longitude BETWEEN -180 AND 180
      AND (l.accuracy_m IS NULL OR l.accuracy_m >= 0)
      -- Reject future server receipt times and only return points ingested
      -- in the live-map window. Legacy rows without received_at fall back
      -- to recorded_at, preserving their historical freshness behavior.
      AND COALESCE(l.received_at, l.recorded_at) <= pg_catalog.now()
      AND COALESCE(l.received_at, l.recorded_at) >= pg_catalog.now() - interval '2 minutes'
      -- Keep the writer's existing device-clock allowance. Android separately
      -- treats a future capture timestamp as invalid and never calls it fresh.
      AND l.recorded_at <= pg_catalog.now() + interval '5 minutes'
    ORDER BY i.id, l.user_id, COALESCE(l.received_at, l.recorded_at) DESC;
END;
$function$;

-- The existing public SECURITY INVOKER RPC and its six-column response contract
-- remain unchanged. Its private helper remains callable only by authenticated
-- clients and independently enforces dispatcher authorization.
REVOKE ALL ON FUNCTION private.tacresq_active_responder_locations() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_active_responder_locations() TO authenticated;

COMMIT;
