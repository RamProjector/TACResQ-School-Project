BEGIN;

ALTER TABLE public.user_notifications
  ADD COLUMN IF NOT EXISTS acknowledged_at timestamptz;

COMMENT ON COLUMN public.user_notifications.acknowledged_at IS
  'Explicit human acknowledgement of an emergency alert; independent of read_at and per-device Realtime delivery acknowledgement.';

CREATE INDEX IF NOT EXISTS user_notifications_unacknowledged_emergency_page_idx
  ON public.user_notifications (recipient_user_id, created_at DESC, id DESC)
  WHERE acknowledged_at IS NULL
    AND event_type IN ('incident_request_created', 'incident_assigned');

CREATE OR REPLACE FUNCTION public.api_my_notifications(p_limit integer DEFAULT 50)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  actor_profile_id bigint;
BEGIN
  actor_profile_id := private.tacresq_auth_profile_id();

  IF actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated profile is required'
      USING ERRCODE = '42501';
  END IF;

  IF p_limit IS NULL OR p_limit < 1 OR p_limit > 100 THEN
    RAISE EXCEPTION 'Notification page size must be between 1 and 100'
      USING ERRCODE = '22023';
  END IF;

  RETURN (
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'id', n.id,
          'incident_id', n.incident_id,
          'event_type', n.event_type,
          'title', n.title,
          'body', n.body,
          'created_at', n.created_at,
          'read_at', n.read_at,
          'acknowledged_at', n.acknowledged_at
        ) ORDER BY n.created_at DESC, n.id DESC
      ),
      '[]'::jsonb
    )
    FROM (
      SELECT id, incident_id, event_type, title, body, created_at, read_at, acknowledged_at
        FROM public.user_notifications n
       WHERE n.recipient_user_id = actor_profile_id
       ORDER BY n.created_at DESC, n.id DESC
       LIMIT p_limit
    ) n
  );
END;
$function$;
REVOKE ALL ON FUNCTION public.api_my_notifications(integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_my_notifications(integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.api_my_notification(p_notification_id bigint)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  actor_profile_id bigint;
  notification_payload jsonb;
BEGIN
  actor_profile_id := private.tacresq_auth_profile_id();

  IF actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated profile is required'
      USING ERRCODE = '42501';
  END IF;

  IF p_notification_id IS NULL OR p_notification_id < 1 THEN
    RAISE EXCEPTION 'Notification ID is invalid'
      USING ERRCODE = '22023';
  END IF;

  SELECT jsonb_build_object(
    'id', n.id,
    'incident_id', n.incident_id,
    'event_type', n.event_type,
    'title', n.title,
    'body', n.body,
    'created_at', n.created_at,
    'read_at', n.read_at,
    'acknowledged_at', n.acknowledged_at
  )
    INTO notification_payload
    FROM public.user_notifications n
   WHERE n.id = p_notification_id
     AND n.recipient_user_id = actor_profile_id;

  -- A missing row and a row owned by another profile are indistinguishable.
  RETURN notification_payload;
END;
$function$;
REVOKE ALL ON FUNCTION public.api_my_notification(bigint) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_my_notification(bigint) TO authenticated;

CREATE OR REPLACE FUNCTION public.api_my_unread_notifications_page(
  p_limit integer DEFAULT 100,
  p_before_created_at timestamptz DEFAULT NULL,
  p_before_id bigint DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  actor_profile_id bigint;
BEGIN
  actor_profile_id := private.tacresq_auth_profile_id();

  IF actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated profile is required'
      USING ERRCODE = '42501';
  END IF;

  IF p_limit IS NULL OR p_limit < 1 OR p_limit > 100
     OR (p_before_created_at IS NULL) IS DISTINCT FROM (p_before_id IS NULL)
     OR (p_before_id IS NOT NULL AND p_before_id < 1) THEN
    RAISE EXCEPTION 'Unread notification page parameters are invalid'
      USING ERRCODE = '22023';
  END IF;

  RETURN (
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'id', page.id,
          'incident_id', page.incident_id,
          'event_type', page.event_type,
          'title', page.title,
          'body', page.body,
          'created_at', page.created_at,
          'read_at', page.read_at,
          'acknowledged_at', page.acknowledged_at
        ) ORDER BY page.created_at DESC, page.id DESC
      ),
      '[]'::jsonb
    )
    FROM (
      SELECT n.id, n.incident_id, n.event_type, n.title, n.body,
             n.created_at, n.read_at, n.acknowledged_at
        FROM public.user_notifications n
       WHERE n.recipient_user_id = actor_profile_id
         AND n.read_at IS NULL
         AND (
           p_before_created_at IS NULL
           OR (n.created_at, n.id) < (p_before_created_at, p_before_id)
         )
       ORDER BY n.created_at DESC, n.id DESC
       LIMIT p_limit
    ) page
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_ack_emergency_notification(p_notification_id bigint)
RETURNS boolean
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  actor_profile_id bigint;
  actor_role text;
BEGIN
  actor_profile_id := private.tacresq_auth_profile_id();

  IF actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated profile is required'
      USING ERRCODE = '42501';
  END IF;

  IF p_notification_id IS NULL OR p_notification_id < 1 THEN
    RAISE EXCEPTION 'Notification ID is invalid'
      USING ERRCODE = '22023';
  END IF;

  SELECT p.role
    INTO actor_role
    FROM public.profiles p
   WHERE p.id = actor_profile_id;

  UPDATE public.user_notifications n
     SET acknowledged_at = coalesce(n.acknowledged_at, now())
   WHERE n.id = p_notification_id
     AND n.recipient_user_id = actor_profile_id
     AND (
       (actor_role = 'dispatcher' AND n.event_type = 'incident_request_created')
       OR (actor_role IN ('responder', 'driver') AND n.event_type = 'incident_assigned')
     );

  -- Idempotent for an already acknowledged row; false also covers foreign IDs.
  RETURN FOUND;
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_my_unacknowledged_emergency_alerts_page(
  p_limit integer DEFAULT 100,
  p_before_created_at timestamptz DEFAULT NULL,
  p_before_id bigint DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  actor_profile_id bigint;
  actor_role text;
BEGIN
  actor_profile_id := private.tacresq_auth_profile_id();

  IF actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated profile is required'
      USING ERRCODE = '42501';
  END IF;

  IF p_limit IS NULL OR p_limit < 1 OR p_limit > 100
     OR (p_before_created_at IS NULL) IS DISTINCT FROM (p_before_id IS NULL)
     OR (p_before_id IS NOT NULL AND p_before_id < 1) THEN
    RAISE EXCEPTION 'Emergency alert page parameters are invalid'
      USING ERRCODE = '22023';
  END IF;

  SELECT p.role
    INTO actor_role
    FROM public.profiles p
   WHERE p.id = actor_profile_id;

  IF actor_role NOT IN ('dispatcher', 'responder', 'driver') THEN
    RETURN '[]'::jsonb;
  END IF;

  RETURN (
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'id', page.id,
          'incident_id', page.incident_id,
          'event_type', page.event_type,
          'title', page.title,
          'body', page.body,
          'created_at', page.created_at,
          'read_at', page.read_at,
          'acknowledged_at', page.acknowledged_at
        ) ORDER BY page.created_at DESC, page.id DESC
      ),
      '[]'::jsonb
    )
    FROM (
      SELECT n.id, n.incident_id, n.event_type, n.title, n.body,
             n.created_at, n.read_at, n.acknowledged_at
        FROM public.user_notifications n
        JOIN public.incidents i ON i.id = n.incident_id
       WHERE n.recipient_user_id = actor_profile_id
         AND n.acknowledged_at IS NULL
         AND (
           (
             actor_role = 'dispatcher'
             AND n.event_type = 'incident_request_created'
             AND i.status = 'pending'
           )
           OR (
             actor_role IN ('responder', 'driver')
             AND n.event_type = 'incident_assigned'
             AND i.status IN ('assigned', 'en_route', 'on_scene', 'transporting')
             AND EXISTS (
               SELECT 1
                 FROM public.incident_assignments a
                WHERE a.incident_id = i.id
                  AND a.user_id = actor_profile_id
             )
           )
         )
         AND (
           p_before_created_at IS NULL
           OR (n.created_at, n.id) < (p_before_created_at, p_before_id)
         )
       ORDER BY n.created_at DESC, n.id DESC
       LIMIT p_limit
    ) page
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_my_notifications(integer) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.api_my_notification(bigint) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.api_my_unread_notifications_page(integer, timestamptz, bigint)
  FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.api_ack_emergency_notification(bigint) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.api_my_unacknowledged_emergency_alerts_page(integer, timestamptz, bigint)
  FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.api_my_notifications(integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_my_notification(bigint) TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_my_unread_notifications_page(integer, timestamptz, bigint)
  TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_ack_emergency_notification(bigint) TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_my_unacknowledged_emergency_alerts_page(integer, timestamptz, bigint)
  TO authenticated;

COMMIT;
