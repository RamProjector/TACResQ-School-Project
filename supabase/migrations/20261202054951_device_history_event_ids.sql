BEGIN;

-- Expose the immutable event primary key in the owner's bounded device-history
-- projection. The Android client can then detect overlap and validate the
-- existing (created_at DESC, id DESC) ordering across offset pages.
CREATE OR REPLACE FUNCTION public.device_security_my_list_events(
  p_device_id uuid,
  p_limit integer DEFAULT 25,
  p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_events jsonb;
  v_total bigint;
BEGIN
  IF auth.uid() IS NULL OR p_device_id IS NULL THEN
    RAISE EXCEPTION 'Authentication and device are required' USING ERRCODE = '42501';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE = '42501';
  END IF;
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 50
     OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid event history page' USING ERRCODE = '22023';
  END IF;

  SELECT p.id
    INTO v_profile_id
    FROM public.profiles AS p
   WHERE p.auth_user_id = auth.uid()
     AND p.account_status = 'active'
   FOR SHARE;
  IF v_profile_id IS NULL
     OR NOT EXISTS (
       SELECT 1
         FROM public.user_devices AS d
        WHERE d.id = p_device_id
          AND d.profile_id = v_profile_id
     ) THEN
    RAISE EXCEPTION 'Owned device required' USING ERRCODE = '42501';
  END IF;

  SELECT count(*)
    INTO v_total
    FROM public.device_security_events AS e
   WHERE e.profile_id = v_profile_id
     AND e.device_id = p_device_id;

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'event_id', e.id,
        'event_type', e.event_type,
        'severity', e.severity,
        'created_at', e.created_at,
        'reason', CASE
          WHEN e.event_type IN ('device_revoked', 'session_revoked')
            THEN left(coalesce(e.details ->> 'reason', ''), 500)
          ELSE NULL
        END
      )
      ORDER BY e.created_at DESC, e.id DESC
    ),
    '[]'::jsonb
  )
    INTO v_events
    FROM (
      SELECT e.id, e.event_type, e.severity, e.created_at, e.details
        FROM public.device_security_events AS e
       WHERE e.profile_id = v_profile_id
         AND e.device_id = p_device_id
       ORDER BY e.created_at DESC, e.id DESC
       LIMIT p_limit
       OFFSET p_offset
    ) AS e;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'source', 'owned_device_events'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.device_security_my_list_events(uuid, integer, integer)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_list_events(uuid, integer, integer)
  TO authenticated;

COMMENT ON FUNCTION public.device_security_my_list_events(uuid, integer, integer) IS
  'Owner-only bounded device event history. Returns immutable event IDs so clients can detect overlapping offset pages; preserves active-session and ownership checks.';

COMMIT;
