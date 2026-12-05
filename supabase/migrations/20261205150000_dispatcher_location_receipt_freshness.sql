-- Separate responder-location ingestion freshness from device capture age.
-- Update only the internal coordinate query. The callable wrapper created by
-- 20261125020907 keeps its active-dispatcher profile lock and delegates here.
BEGIN;

CREATE OR REPLACE FUNCTION private.tacresq_active_responder_locations_internal()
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
      -- Server receipt time controls ingestion freshness. Legacy rows with no
      -- receipt time retain the old capture-time fallback.
      AND COALESCE(l.received_at, l.recorded_at) <= pg_catalog.now()
      AND COALESCE(l.received_at, l.recorded_at) >= pg_catalog.now() - interval '2 minutes'
      -- Preserve the writer's accepted device-clock allowance. Android keeps
      -- capture age separate and never labels a future capture as fresh.
      AND l.recorded_at <= pg_catalog.now() + interval '5 minutes'
    ORDER BY i.id, l.user_id, COALESCE(l.received_at, l.recorded_at) DESC;
END;
$function$;

-- Keep the implementation callable only by its guarded wrapper.
REVOKE ALL ON FUNCTION private.tacresq_active_responder_locations_internal()
  FROM PUBLIC, anon, authenticated;

COMMIT;
