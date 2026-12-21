-- Requester SOS media foundation.
-- Uploads are private, requester-owned at creation, and readable only by the
-- requester, dispatchers, or field units assigned to the incident.
-- This migration deliberately does not add client-side upload code or deploy
-- an Edge Function; those are separate application/deployment steps.

CREATE TABLE IF NOT EXISTS private.incident_media_upload_reservations (
  reservation_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  profile_id bigint NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
  incident_id bigint NOT NULL REFERENCES public.incidents(id) ON DELETE RESTRICT,
  client_upload_id uuid NOT NULL,
  object_path text NOT NULL UNIQUE,
  mime_type text NOT NULL,
  size_bytes bigint NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  consumed_at timestamptz,
  CONSTRAINT incident_media_reservation_size_positive CHECK (size_bytes > 0),
  CONSTRAINT incident_media_reservation_mime_allowed CHECK (
    mime_type IN (
      'image/jpeg', 'image/png', 'image/webp',
      'video/mp4', 'video/webm'
    )
  ),
  CONSTRAINT incident_media_reservation_path_shape CHECK (
    object_path ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
  ),
  CONSTRAINT incident_media_reservation_client_key UNIQUE (profile_id, client_upload_id)
);

CREATE INDEX IF NOT EXISTS incident_media_reservations_active_incident_idx
  ON private.incident_media_upload_reservations (incident_id, expires_at)
  WHERE consumed_at IS NULL;

CREATE TABLE IF NOT EXISTS public.incident_media_attachments (
  attachment_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  incident_id bigint NOT NULL REFERENCES public.incidents(id) ON DELETE RESTRICT,
  uploaded_by bigint NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
  storage_path text NOT NULL UNIQUE,
  media_kind text NOT NULL CHECK (media_kind IN ('image', 'video')),
  mime_type text NOT NULL CHECK (
    mime_type IN (
      'image/jpeg', 'image/png', 'image/webp',
      'video/mp4', 'video/webm'
    )
  ),
  size_bytes bigint NOT NULL CHECK (size_bytes > 0),
  uploaded_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT incident_media_kind_matches_mime CHECK (
    (media_kind = 'image' AND mime_type LIKE 'image/%')
    OR (media_kind = 'video' AND mime_type LIKE 'video/%')
  ),
  CONSTRAINT incident_media_storage_path_shape CHECK (
    storage_path ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
  )
);

CREATE INDEX IF NOT EXISTS incident_media_attachments_incident_uploaded_idx
  ON public.incident_media_attachments (incident_id, uploaded_at, attachment_id);

ALTER TABLE public.incident_media_attachments ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.incident_media_attachments FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.incident_media_attachments TO authenticated;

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

  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL THEN
    RETURN false;
  END IF;

  v_role := private.tacresq_actor_role();

  RETURN EXISTS (
    SELECT 1
      FROM public.incidents i
     WHERE i.id = p_incident_id
       AND (
         i.requester_id = v_profile_id
         OR v_role = 'dispatcher'
         OR EXISTS (
           SELECT 1
             FROM public.incident_assignments a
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

DROP POLICY IF EXISTS incident_media_attachments_read_authorized
  ON public.incident_media_attachments;
CREATE POLICY incident_media_attachments_read_authorized
  ON public.incident_media_attachments
  FOR SELECT TO authenticated
  USING (private.tacresq_auth_can_access_incident_media(incident_id));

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
       AND i.status = 'pending'
  );
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_incident_media_upload_allows_insert(text, text, bigint)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_incident_media_upload_allows_insert(text, text, bigint)
  TO authenticated;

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
     AND i.status = 'pending'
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

REVOKE ALL ON FUNCTION public.api_reserve_incident_media_upload(bigint, uuid, text, bigint)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_reserve_incident_media_upload(bigint, uuid, text, bigint)
  TO authenticated;

CREATE OR REPLACE FUNCTION public.api_finalize_incident_media_upload(
  p_reservation_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_reservation private.incident_media_upload_reservations%ROWTYPE;
  v_object storage.objects%ROWTYPE;
  v_attachment public.incident_media_attachments%ROWTYPE;
  v_kind text;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR p_reservation_id IS NULL THEN
    RAISE EXCEPTION 'Active authentication and a reservation are required'
      USING ERRCODE = '42501';
  END IF;

  SELECT *
    INTO v_reservation
    FROM private.incident_media_upload_reservations r
   WHERE r.reservation_id = p_reservation_id
     AND r.profile_id = v_profile_id
   FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Upload reservation was not found'
      USING ERRCODE = 'P0002';
  END IF;

  IF v_reservation.consumed_at IS NOT NULL THEN
    SELECT *
      INTO v_attachment
      FROM public.incident_media_attachments a
     WHERE a.storage_path = v_reservation.object_path;
    IF FOUND THEN
      RETURN jsonb_build_object(
        'attachment_id', v_attachment.attachment_id,
        'incident_id', v_attachment.incident_id,
        'storage_path', v_attachment.storage_path,
        'media_kind', v_attachment.media_kind,
        'mime_type', v_attachment.mime_type,
        'size_bytes', v_attachment.size_bytes,
        'uploaded_at', v_attachment.uploaded_at
      );
    END IF;
    RAISE EXCEPTION 'Consumed upload reservation has no attachment record'
      USING ERRCODE = '55000';
  END IF;

  IF v_reservation.expires_at <= now() THEN
    RAISE EXCEPTION 'Upload reservation expired; reserve the upload again'
      USING ERRCODE = '57014';
  END IF;

  SELECT *
    INTO v_object
    FROM storage.objects o
   WHERE o.bucket_id = 'incident-request-media'
     AND o.name = v_reservation.object_path;

  IF NOT FOUND
     OR (v_object.metadata ->> 'mimetype') IS DISTINCT FROM v_reservation.mime_type
     OR COALESCE(v_object.metadata ->> 'size', v_object.metadata ->> 'contentLength') !~ '^[0-9]+$'
     OR COALESCE(v_object.metadata ->> 'size', v_object.metadata ->> 'contentLength')::bigint
        IS DISTINCT FROM v_reservation.size_bytes THEN
    RAISE EXCEPTION 'Uploaded object is missing or does not match its reservation'
      USING ERRCODE = '22023';
  END IF;

  v_kind := CASE WHEN v_reservation.mime_type LIKE 'image/%' THEN 'image' ELSE 'video' END;

  INSERT INTO public.incident_media_attachments (
    incident_id, uploaded_by, storage_path, media_kind,
    mime_type, size_bytes
  ) VALUES (
    v_reservation.incident_id, v_profile_id, v_reservation.object_path,
    v_kind, v_reservation.mime_type, v_reservation.size_bytes
  )
  RETURNING * INTO v_attachment;

  UPDATE private.incident_media_upload_reservations
     SET consumed_at = now()
   WHERE reservation_id = v_reservation.reservation_id;

  RETURN jsonb_build_object(
    'attachment_id', v_attachment.attachment_id,
    'incident_id', v_attachment.incident_id,
    'storage_path', v_attachment.storage_path,
    'media_kind', v_attachment.media_kind,
    'mime_type', v_attachment.mime_type,
    'size_bytes', v_attachment.size_bytes,
    'uploaded_at', v_attachment.uploaded_at
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_finalize_incident_media_upload(uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_finalize_incident_media_upload(uuid)
  TO authenticated;

-- Create a separate private bucket; do not change the existing chat bucket.
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'incident-request-media',
  'incident-request-media',
  false,
  52428800,
  ARRAY['image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm']::text[]
)
ON CONFLICT (id) DO NOTHING;

DO $bucket_check$
DECLARE
  v_bucket storage.buckets%ROWTYPE;
BEGIN
  SELECT * INTO v_bucket
    FROM storage.buckets
   WHERE id = 'incident-request-media';

  IF NOT FOUND
     OR v_bucket.public IS DISTINCT FROM false
     OR v_bucket.file_size_limit IS DISTINCT FROM 52428800
     OR v_bucket.allowed_mime_types IS DISTINCT FROM
        ARRAY['image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm']::text[] THEN
    RAISE EXCEPTION 'incident-request-media bucket exists with unexpected settings; review it before migration';
  END IF;
END;
$bucket_check$;

DROP POLICY IF EXISTS tacresq_incident_request_media_insert ON storage.objects;
CREATE POLICY tacresq_incident_request_media_insert
  ON storage.objects
  FOR INSERT TO authenticated
  WITH CHECK (
    bucket_id = 'incident-request-media'
    AND name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
    AND private.tacresq_incident_media_upload_allows_insert(
      name,
      metadata ->> 'mimetype',
      CASE
        WHEN COALESCE(metadata ->> 'size', metadata ->> 'contentLength') ~ '^[0-9]+$'
        THEN COALESCE(metadata ->> 'size', metadata ->> 'contentLength')::bigint
        ELSE NULL
      END
    )
  );

DROP POLICY IF EXISTS tacresq_incident_request_media_read ON storage.objects;
CREATE POLICY tacresq_incident_request_media_read
  ON storage.objects
  FOR SELECT TO authenticated
  USING (
    bucket_id = 'incident-request-media'
    AND name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
    AND private.tacresq_auth_can_access_incident_media(
      CASE
        WHEN name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
        THEN split_part(name, '/', 1)::bigint
        ELSE NULL
      END
    )
  );

COMMENT ON TABLE public.incident_media_attachments IS
  'Private requester-submitted initial SOS images/videos; access is limited by incident participant RLS.';
COMMENT ON TABLE private.incident_media_upload_reservations IS
  'Short-lived, idempotent reservations for requester-submitted initial SOS media uploads.';
