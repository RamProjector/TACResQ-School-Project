BEGIN;

-- The emergency monitor needs to recover every unread notification, not just the
-- newest 100. Keep this index aligned with the composite keyset ordering.
CREATE INDEX IF NOT EXISTS user_notifications_unread_cursor_idx
  ON public.user_notifications (recipient_user_id, created_at DESC, id DESC)
  WHERE read_at IS NULL;

-- This separate RPC deliberately leaves api_my_notifications unchanged for the
-- bounded inbox screen. It exposes only unread rows for the authenticated profile.
-- Reconciliation restarts at the newest row on each sweep; no persistent monotonic
-- cursor is stored because transactions can commit out of sequence.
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
          'read_at', page.read_at
        ) ORDER BY page.created_at DESC, page.id DESC
      ),
      '[]'::jsonb
    )
    FROM (
      SELECT n.id, n.incident_id, n.event_type, n.title, n.body, n.created_at, n.read_at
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

REVOKE ALL ON FUNCTION public.api_my_unread_notifications_page(integer, timestamptz, bigint)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_my_unread_notifications_page(integer, timestamptz, bigint)
  TO authenticated;

COMMIT;
