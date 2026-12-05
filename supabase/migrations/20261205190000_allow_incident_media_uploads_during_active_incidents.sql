-- Allow an already authenticated requester to complete or add initial
-- incident media while the incident remains active. This avoids losing a
-- valid upload when dispatch assigns a team between reservation and upload.
-- Terminal resolved/cancelled incidents remain closed to new reservations and uploads.

CREATE OR REPLACE FUNCTION private.tacresq_incident_media_upload_allows_insert(
  p_object_path text,
  p_mime_type text,
  p_size_bytes bigint
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_incident_id bigint;
BEGIN
  IF auth.uid() IS NULL
     OR p_object_path IS NULL
     OR p_mime_type IS NULL
     OR p_size_bytes IS NULL
     OR p_size_bytes < 1
     OR p_size_bytes > 52428800 THEN
    RETURN false;
  END IF;

  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR private.tacresq_actor_role() <> 'requester' THEN
    RETURN false;
  END IF;

  IF p_object_path !~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
     OR split_part(p_object_path, '/', 2) <> v_profile_id::text THEN
    RETURN false;
  END IF;

  BEGIN
    v_incident_id := split_part(p_object_path, '/', 1)::bigint;
  EXCEPTION WHEN OTHERS THEN
    RETURN false;
  END;

  RETURN EXISTS (
    SELECT 1
      FROM private.incident_media_upload_reservations r
      JOIN public.incidents i ON i.id = r.incident_id
     WHERE r.object_path = p_object_path
       AND r.profile_id = v_profile_id
       AND r.incident_id = v_incident_id
       AND r.mime_type = p_mime_type
       AND r.size_bytes = p_size_bytes
       AND r.consumed_at IS NULL
       AND r.expires_at > now()
       AND i.requester_id = v_profile_id
       AND i.status IN ('pending', 'assigned', 'en_route', 'on_scene', 'transporting')
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_reserve_incident_media_upload(
  p_incident_id bigint,
  p_client_upload_id uuid,
  p_mime_type text,
  p_size_bytes bigint
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_extension text;
  v_path text;
  v_existing private.incident_media_upload_reservations%ROWTYPE;
  v_attachment public.incident_media_attachments%ROWTYPE;
  v_used_count integer;
  v_ttl_seconds integer := 900;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required'
      USING ERRCODE = '42501';
  END IF;

  IF p_incident_id IS NULL OR p_incident_id < 1
     OR p_client_upload_id IS NULL
     OR p_mime_type NOT IN (
       'image/jpeg', 'image/png', 'image/webp',
       'video/mp4', 'video/webm'
     )
     OR p_size_bytes IS NULL OR p_size_bytes < 1 THEN
    RAISE EXCEPTION 'Invalid incident media upload request'
      USING ERRCODE = '22023';
  END IF;

  IF p_mime_type LIKE 'image/%' AND p_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Images must be 10 MiB or smaller'
      USING ERRCODE = '22023';
  ELSIF p_mime_type LIKE 'video/%' AND p_size_bytes > 52428800 THEN
    RAISE EXCEPTION 'Videos must be 50 MiB or smaller'
      USING ERRCODE = '22023';
  END IF;

  v_extension := CASE p_mime_type
    WHEN 'image/jpeg' THEN 'jpg'
    WHEN 'image/png' THEN 'png'
    WHEN 'image/webp' THEN 'webp'
    WHEN 'video/mp4' THEN 'mp4'
    WHEN 'video/webm' THEN 'webm'
  END;

  -- Serialize quota checks for one incident and ensure it still belongs to
  -- this requester and is awaiting dispatch.
  PERFORM 1
    FROM public.incidents i
   WHERE i.id = p_incident_id
     AND i.requester_id = v_profile_id
     AND i.status IN ('pending', 'assigned', 'en_route', 'on_scene', 'transporting')
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Only the owner of a pending incident may attach initial media'
      USING ERRCODE = '42501';
  END IF;

  SELECT *
    INTO v_existing
    FROM private.incident_media_upload_reservations r
   WHERE r.profile_id = v_profile_id
     AND r.client_upload_id = p_client_upload_id
   FOR UPDATE;

  IF FOUND THEN
    IF v_existing.incident_id <> p_incident_id
       OR v_existing.mime_type <> p_mime_type
       OR v_existing.size_bytes <> p_size_bytes THEN
      RAISE EXCEPTION 'Upload retry key was reused with different media details'
        USING ERRCODE = '23505';
    END IF;

    IF v_existing.consumed_at IS NOT NULL THEN
      SELECT *
        INTO v_attachment
        FROM public.incident_media_attachments a
       WHERE a.storage_path = v_existing.object_path;
      RETURN jsonb_build_object(
        'reservation_id', v_existing.reservation_id,
        'object_path', v_existing.object_path,
        'expires_at', v_existing.expires_at,
        'consumed', true,
        'attachment_id', v_attachment.attachment_id
      );
    END IF;

    UPDATE private.incident_media_upload_reservations
       SET created_at = now(),
           expires_at = now() + make_interval(secs => v_ttl_seconds)
     WHERE reservation_id = v_existing.reservation_id
    RETURNING * INTO v_existing;

    RETURN jsonb_build_object(
      'reservation_id', v_existing.reservation_id,
      'object_path', v_existing.object_path,
      'expires_at', v_existing.expires_at,
      'consumed', false
    );
  END IF;

  SELECT
    (SELECT count(*) FROM public.incident_media_attachments a
      WHERE a.incident_id = p_incident_id)
    +
    (SELECT count(*) FROM private.incident_media_upload_reservations r
      WHERE r.incident_id = p_incident_id
        AND r.consumed_at IS NULL
        AND r.expires_at > now())
    INTO v_used_count;

  IF v_used_count >= 5 THEN
    RAISE EXCEPTION 'An incident may contain at most five initial media attachments'
      USING ERRCODE = '54000';
  END IF;

  v_path := p_incident_id::text || '/' || v_profile_id::text || '/'
    || p_client_upload_id::text || '.' || v_extension;

  INSERT INTO private.incident_media_upload_reservations (
    profile_id, incident_id, client_upload_id, object_path,
    mime_type, size_bytes, expires_at
  ) VALUES (
    v_profile_id, p_incident_id, p_client_upload_id, v_path,
    p_mime_type, p_size_bytes, now() + make_interval(secs => v_ttl_seconds)
  )
  RETURNING * INTO v_existing;

  RETURN jsonb_build_object(
    'reservation_id', v_existing.reservation_id,
    'object_path', v_existing.object_path,
    'expires_at', v_existing.expires_at,
    'consumed', false
  );
END;
$function$;
