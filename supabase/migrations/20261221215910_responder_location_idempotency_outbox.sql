-- Idempotent responder-location writes for the encrypted, single-latest-fix Android outbox.
-- v2 remains available for older clients; v3 adds a client event UUID and bypasses Render.
BEGIN;
ALTER TABLE public.location_logs ADD COLUMN IF NOT EXISTS client_event_id uuid;
CREATE UNIQUE INDEX IF NOT EXISTS location_logs_responder_incident_client_event_uidx
  ON public.location_logs (user_id, incident_id, client_event_id)
  WHERE client_event_id IS NOT NULL;
GRANT USAGE ON SCHEMA private TO authenticated;

CREATE OR REPLACE FUNCTION private.tacresq_record_location_v3_internal(
  p_incident_id bigint, p_client_event_id uuid, p_latitude double precision,
  p_longitude double precision, p_accuracy_m real, p_recorded_at timestamptz
) RETURNS bigint
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog
AS $function$
DECLARE
  actor_id bigint;
  incident_status text;
  assignment_status text;
  result_id bigint;
  existing_latitude double precision;
  existing_longitude double precision;
  existing_accuracy real;
  existing_recorded_at timestamptz;
  recorded_at_value timestamptz := coalesce(p_recorded_at, pg_catalog.now());
BEGIN
  IF p_client_event_id IS NULL THEN
    RAISE EXCEPTION 'Location event identifier is required' USING ERRCODE = '22023';
  END IF;
  IF p_latitude IS NULL OR p_longitude IS NULL
     OR p_latitude < -90 OR p_latitude > 90
     OR p_longitude < -180 OR p_longitude > 180 THEN
    RAISE EXCEPTION 'Location coordinates are invalid' USING ERRCODE = '22023';
  END IF;
  IF p_accuracy_m IS NOT NULL AND (p_accuracy_m < 0 OR p_accuracy_m > 100000) THEN
    RAISE EXCEPTION 'Location accuracy is outside the supported range' USING ERRCODE = '22023';
  END IF;
  IF recorded_at_value > pg_catalog.now() + interval '5 minutes' THEN
    RAISE EXCEPTION 'Location timestamp is in the future' USING ERRCODE = '22023';
  END IF;
  IF recorded_at_value < pg_catalog.now() - interval '15 minutes' THEN
    RAISE EXCEPTION 'Location timestamp is too old' USING ERRCODE = '22023';
  END IF;

  SELECT p.id, i.status, a.responder_status
    INTO actor_id, incident_status, assignment_status
    FROM public.profiles p
    JOIN public.incidents i ON i.id = p_incident_id
    JOIN public.incident_assignments a ON a.incident_id = i.id AND a.user_id = p.id
   WHERE p.auth_user_id = auth.uid() AND p.role IN ('responder', 'driver')
   FOR UPDATE OF i, a;

  IF actor_id IS NULL OR incident_status IS DISTINCT FROM 'en_route'
     OR assignment_status IS DISTINCT FROM 'en_route' THEN
    RAISE EXCEPTION 'Location sharing is only available to your assigned unit while you are en route'
      USING ERRCODE = '42501';
  END IF;

  PERFORM pg_catalog.pg_advisory_xact_lock(actor_id);

  -- Idempotent retries return the original row before the normal write throttle.
  SELECT l.id, l.latitude, l.longitude, l.accuracy_m, l.recorded_at
    INTO result_id, existing_latitude, existing_longitude, existing_accuracy, existing_recorded_at
    FROM public.location_logs l
   WHERE l.user_id = actor_id AND l.incident_id = p_incident_id
     AND l.client_event_id = p_client_event_id;
  IF result_id IS NOT NULL THEN
    IF existing_latitude IS DISTINCT FROM p_latitude
       OR existing_longitude IS DISTINCT FROM p_longitude
       OR existing_accuracy IS DISTINCT FROM p_accuracy_m
       OR existing_recorded_at IS DISTINCT FROM recorded_at_value THEN
      RAISE EXCEPTION 'Location event identifier was reused with a different payload' USING ERRCODE = '22023';
    END IF;
    RETURN result_id;
  END IF;

  IF EXISTS (
    SELECT 1 FROM public.location_logs l
     WHERE l.user_id = actor_id AND l.incident_id = p_incident_id
       AND COALESCE(l.received_at, l.recorded_at) > pg_catalog.clock_timestamp() - interval '8 seconds'
  ) THEN
    RAISE EXCEPTION 'Location updates are arriving too quickly' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.location_logs(
    user_id, incident_id, latitude, longitude, accuracy_m, recorded_at, client_event_id
  ) VALUES (
    actor_id, p_incident_id, p_latitude, p_longitude, p_accuracy_m, recorded_at_value, p_client_event_id
  ) RETURNING id INTO result_id;
  RETURN result_id;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_record_location_v3_internal(bigint, uuid, double precision, double precision, real, timestamptz) FROM PUBLIC, anon, authenticated;

-- Match the active-account boundary used by the current v2 writer. The profile
-- lock serializes GPS writes against account suspension/reactivation.
CREATE OR REPLACE FUNCTION private.tacresq_record_location_v3(
  p_incident_id bigint, p_client_event_id uuid, p_latitude double precision,
  p_longitude double precision, p_accuracy_m real, p_recorded_at timestamptz
) RETURNS bigint
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog
AS $function$
DECLARE
  actor_id bigint;
  actor_role text;
BEGIN
  SELECT p.id, p.role
    INTO actor_id, actor_role
    FROM public.profiles p
   WHERE p.auth_user_id = auth.uid()
     AND p.account_status = 'active'
   FOR SHARE;

  IF actor_id IS NULL OR actor_role NOT IN ('responder', 'driver') THEN
    RAISE EXCEPTION 'Only active responders and drivers can share incident locations'
      USING ERRCODE = '42501';
  END IF;

  RETURN private.tacresq_record_location_v3_internal(
    p_incident_id, p_client_event_id, p_latitude, p_longitude, p_accuracy_m, p_recorded_at
  );
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_record_location_v3(bigint, uuid, double precision, double precision, real, timestamptz) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_record_location_v3(bigint, uuid, double precision, double precision, real, timestamptz) TO authenticated;

CREATE OR REPLACE FUNCTION public.api_record_location_v3(
  p_incident_id bigint, p_client_event_id uuid, p_latitude double precision,
  p_longitude double precision, p_accuracy_m real, p_recorded_at timestamptz
) RETURNS bigint
LANGUAGE sql SECURITY INVOKER SET search_path = pg_catalog
AS $function$
  SELECT private.tacresq_record_location_v3(
    p_incident_id, p_client_event_id, p_latitude, p_longitude, p_accuracy_m, p_recorded_at
  );
$function$;
REVOKE ALL ON FUNCTION public.api_record_location_v3(bigint, uuid, double precision, double precision, real, timestamptz) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_record_location_v3(bigint, uuid, double precision, double precision, real, timestamptz) TO authenticated;
COMMENT ON FUNCTION public.api_record_location_v3(bigint, uuid, double precision, double precision, real, timestamptz)
  IS 'Idempotent validated responder GPS write for the authenticated assigned en-route unit.';
COMMIT;
