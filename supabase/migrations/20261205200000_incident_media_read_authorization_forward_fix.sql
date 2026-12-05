-- Reassert the incident-media read path after the media foundation migration.
-- The earlier path/read fixes predate the foundation in the migration sequence;
-- this forward migration ensures the final function and policy are correct.
CREATE OR REPLACE FUNCTION private.tacresq_auth_can_access_incident_media(
  p_incident_id bigint
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_role text;
BEGIN
  IF auth.uid() IS NULL OR p_incident_id IS NULL OR p_incident_id < 1 THEN
    RETURN false;
  END IF;

  -- Read the active profile without acquiring a row lock: Storage SELECT and
  -- PostgREST read transactions must remain genuinely read-only.
  SELECT p.id
    INTO v_profile_id
    FROM public.profiles AS p
   WHERE p.auth_user_id = auth.uid()
     AND p.account_status = 'active'
   LIMIT 1;

  IF v_profile_id IS NULL THEN
    RETURN false;
  END IF;

  v_role := private.tacresq_actor_role();

  RETURN EXISTS (
    SELECT 1
      FROM public.incidents AS i
     WHERE i.id = p_incident_id
       AND (
         i.requester_id = v_profile_id
         OR v_role = 'dispatcher'
         OR EXISTS (
           SELECT 1
             FROM public.incident_assignments AS a
            WHERE a.incident_id = i.id
              AND a.user_id = v_profile_id
         )
       )
  );
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_auth_can_access_incident_media(bigint)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_auth_can_access_incident_media(bigint)
  TO authenticated;

DROP POLICY IF EXISTS tacresq_incident_request_media_read ON storage.objects;
CREATE POLICY tacresq_incident_request_media_read
  ON storage.objects
  FOR SELECT TO authenticated
  USING (
    bucket_id = 'incident-request-media'
    AND name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}[.](jpg|png|webp|mp4|webm)$'
    AND private.tacresq_auth_can_access_incident_media(
      CASE
        WHEN name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}[.](jpg|png|webp|mp4|webm)$'
        THEN split_part(name, '/', 1)::bigint
        ELSE NULL
      END
    )
  );
