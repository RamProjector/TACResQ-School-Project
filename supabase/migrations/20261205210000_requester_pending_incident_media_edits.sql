-- Requester media edits are a separate capability from initial SOS uploads.
-- Only the owner of a pending, unassigned incident may add, replace, or remove
-- attachments. Existing active-incident upload continuity remains unchanged.
-- Objects are retained; attachment removal is a soft hide, never Storage DELETE.

ALTER TABLE public.incident_media_attachments
  ADD COLUMN IF NOT EXISTS removed_at timestamptz,
  ADD COLUMN IF NOT EXISTS removed_by bigint REFERENCES public.profiles(id) ON DELETE RESTRICT,
  ADD COLUMN IF NOT EXISTS replaced_by_attachment_id uuid
    REFERENCES public.incident_media_attachments(attachment_id) ON DELETE RESTRICT;

CREATE INDEX IF NOT EXISTS incident_media_attachments_active_incident_idx
  ON public.incident_media_attachments (incident_id, uploaded_at, attachment_id)
  WHERE removed_at IS NULL;

CREATE TABLE IF NOT EXISTS private.incident_media_edit_upload_reservations (
  reservation_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  profile_id bigint NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
  incident_id bigint NOT NULL REFERENCES public.incidents(id) ON DELETE RESTRICT,
  client_upload_id uuid NOT NULL,
  object_path text NOT NULL UNIQUE,
  mime_type text NOT NULL CHECK (
    mime_type IN ('image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm')
  ),
  size_bytes bigint NOT NULL CHECK (size_bytes > 0),
  replaces_attachment_id uuid REFERENCES public.incident_media_attachments(attachment_id) ON DELETE RESTRICT,
  created_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  consumed_at timestamptz,
  CONSTRAINT incident_media_edit_reservation_path_shape CHECK (
    object_path ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)$'
  ),
  CONSTRAINT incident_media_edit_reservation_client_key UNIQUE (profile_id, client_upload_id)
);

CREATE INDEX IF NOT EXISTS incident_media_edit_reservations_active_idx
  ON private.incident_media_edit_upload_reservations (incident_id, expires_at)
  WHERE consumed_at IS NULL;

-- Multiple short-lived retries may target the same source attachment. The
-- incident row lock serializes finalization; only the first valid replacement
-- can consume the source, and later reservations fail closed after that change.

CREATE TABLE IF NOT EXISTS private.incident_media_edit_events (
  event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  incident_id bigint NOT NULL REFERENCES public.incidents(id) ON DELETE RESTRICT,
  actor_profile_id bigint NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
  action text NOT NULL CHECK (action IN ('add', 'replace', 'remove')),
  attachment_id uuid NOT NULL REFERENCES public.incident_media_attachments(attachment_id) ON DELETE RESTRICT,
  replaced_attachment_id uuid REFERENCES public.incident_media_attachments(attachment_id) ON DELETE RESTRICT,
  occurred_at timestamptz NOT NULL DEFAULT now()
);

REVOKE ALL ON TABLE private.incident_media_edit_upload_reservations,
  private.incident_media_edit_events FROM PUBLIC, anon, authenticated;

-- Keep the original SOS upload reservation API on the same five-attachment
-- quota as edit reservations. Both APIs lock the incident before counting so
-- concurrent initial and edit uploads cannot overbook the same request.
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
     OR p_mime_type IS NULL
     OR p_mime_type NOT IN (
       'image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm'
     )
     OR p_size_bytes IS NULL OR p_size_bytes < 1 THEN
    RAISE EXCEPTION 'Invalid incident media upload request'
      USING ERRCODE = '22023';
  END IF;

  IF p_mime_type LIKE 'image/%' AND p_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Images must be 10 MiB or smaller' USING ERRCODE = '22023';
  ELSIF p_mime_type LIKE 'video/%' AND p_size_bytes > 52428800 THEN
    RAISE EXCEPTION 'Videos must be 50 MiB or smaller' USING ERRCODE = '22023';
  END IF;

  v_extension := CASE p_mime_type
    WHEN 'image/jpeg' THEN 'jpg' WHEN 'image/png' THEN 'png'
    WHEN 'image/webp' THEN 'webp' WHEN 'video/mp4' THEN 'mp4' ELSE 'webm'
  END;

  PERFORM 1 FROM public.incidents i
   WHERE i.id = p_incident_id
     AND i.requester_id = v_profile_id
     AND i.status IN ('pending', 'assigned', 'en_route', 'on_scene', 'transporting')
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Only the owner of an active incident may attach initial media'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_existing
    FROM private.incident_media_upload_reservations r
   WHERE r.profile_id = v_profile_id AND r.client_upload_id = p_client_upload_id
   FOR UPDATE;
  IF FOUND THEN
    IF v_existing.incident_id <> p_incident_id
       OR v_existing.mime_type <> p_mime_type
       OR v_existing.size_bytes <> p_size_bytes THEN
      RAISE EXCEPTION 'Upload retry key was reused with different media details'
        USING ERRCODE = '23505';
    END IF;

    IF v_existing.consumed_at IS NOT NULL THEN
      SELECT * INTO v_attachment FROM public.incident_media_attachments a
       WHERE a.storage_path = v_existing.object_path;
      RETURN jsonb_build_object(
        'reservation_id', v_existing.reservation_id,
        'object_path', v_existing.object_path,
        'expires_at', v_existing.expires_at,
        'consumed', true,
        'attachment_id', v_attachment.attachment_id
      );
    END IF;

    IF v_existing.expires_at <= now() THEN
      SELECT
        (SELECT count(*) FROM public.incident_media_attachments a
          WHERE a.incident_id = p_incident_id AND a.removed_at IS NULL)
        +
        (SELECT count(*) FROM private.incident_media_upload_reservations r
          WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
            AND r.expires_at > now() AND r.reservation_id <> v_existing.reservation_id)
        +
        (SELECT count(*) FROM private.incident_media_edit_upload_reservations r
          WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
            AND r.expires_at > now() AND r.replaces_attachment_id IS NULL)
        INTO v_used_count;
      IF v_used_count >= 5 THEN
        RAISE EXCEPTION 'An incident may contain at most five active media attachments'
          USING ERRCODE = '54000';
      END IF;
    END IF;

    UPDATE private.incident_media_upload_reservations
       SET created_at = now(), expires_at = now() + make_interval(secs => v_ttl_seconds)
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
      WHERE a.incident_id = p_incident_id AND a.removed_at IS NULL)
    +
    (SELECT count(*) FROM private.incident_media_upload_reservations r
      WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
        AND r.expires_at > now())
    +
    (SELECT count(*) FROM private.incident_media_edit_upload_reservations r
      WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
        AND r.expires_at > now() AND r.replaces_attachment_id IS NULL)
    INTO v_used_count;
  IF v_used_count >= 5 THEN
    RAISE EXCEPTION 'An incident may contain at most five active media attachments'
      USING ERRCODE = '54000';
  END IF;

  v_path := p_incident_id::text || '/' || v_profile_id::text || '/'
    || p_client_upload_id::text || '.' || v_extension;
  INSERT INTO private.incident_media_upload_reservations (
    profile_id, incident_id, client_upload_id, object_path, mime_type, size_bytes, expires_at
  ) VALUES (
    v_profile_id, p_incident_id, p_client_upload_id, v_path, p_mime_type, p_size_bytes,
    now() + make_interval(secs => v_ttl_seconds)
  ) RETURNING * INTO v_existing;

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

-- Preserve the original upload path (including its active-incident continuity)
-- while separately authorizing edit reservations only for pending/unassigned requests.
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
  ) OR EXISTS (
    SELECT 1
      FROM private.incident_media_edit_upload_reservations r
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
       AND NOT EXISTS (
         SELECT 1 FROM public.incident_assignments a
          WHERE a.incident_id = i.id
       )
  );
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_incident_media_upload_allows_insert(text, text, bigint)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_incident_media_upload_allows_insert(text, text, bigint)
  TO authenticated;

DROP POLICY IF EXISTS incident_media_attachments_read_authorized
  ON public.incident_media_attachments;
CREATE POLICY incident_media_attachments_read_authorized
  ON public.incident_media_attachments
  FOR SELECT TO authenticated
  USING (
    removed_at IS NULL
    AND private.tacresq_auth_can_access_incident_media(incident_id)
  );

-- A retained Storage object is readable only while its attachment remains active.
-- This keeps soft-removed and unfinalized uploads private even when a client still
-- knows the former object path.
DROP POLICY IF EXISTS tacresq_incident_request_media_read ON storage.objects;
CREATE POLICY tacresq_incident_request_media_read
  ON storage.objects
  FOR SELECT TO authenticated
  USING (
    bucket_id = 'incident-request-media'
    AND name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}\.(jpg|png|webp|mp4|webm)CREATE OR REPLACE FUNCTION public.api_reserve_incident_media_edit_upload(
  p_incident_id bigint,
  p_client_upload_id uuid,
  p_mime_type text,
  p_size_bytes bigint,
  p_replaces_attachment_id uuid DEFAULT NULL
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
  v_existing private.incident_media_edit_upload_reservations%ROWTYPE;
  v_attachment public.incident_media_attachments%ROWTYPE;
  v_effective_count integer;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required' USING ERRCODE = '42501';
  END IF;

  IF p_incident_id IS NULL OR p_incident_id < 1 OR p_client_upload_id IS NULL
     OR p_mime_type IS NULL
     OR p_mime_type NOT IN ('image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm')
     OR p_size_bytes IS NULL OR p_size_bytes < 1 THEN
    RAISE EXCEPTION 'Invalid incident media edit upload request' USING ERRCODE = '22023';
  END IF;
  IF p_mime_type LIKE 'image/%' AND p_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Images must be 10 MiB or smaller' USING ERRCODE = '22023';
  ELSIF p_mime_type LIKE 'video/%' AND p_size_bytes > 52428800 THEN
    RAISE EXCEPTION 'Videos must be 50 MiB or smaller' USING ERRCODE = '22023';
  END IF;

  PERFORM 1 FROM public.incidents i
   WHERE i.id = p_incident_id AND i.requester_id = v_profile_id AND i.status = 'pending'
   FOR UPDATE;
  IF NOT FOUND OR EXISTS (
    SELECT 1 FROM public.incident_assignments a WHERE a.incident_id = p_incident_id
  ) THEN
    RAISE EXCEPTION 'Only the owner of a pending, unassigned incident may edit attachments'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_existing
    FROM private.incident_media_edit_upload_reservations r
   WHERE r.profile_id = v_profile_id AND r.client_upload_id = p_client_upload_id
   FOR UPDATE;
  IF FOUND THEN
    IF v_existing.incident_id <> p_incident_id
       OR v_existing.mime_type <> p_mime_type
       OR v_existing.size_bytes <> p_size_bytes
       OR v_existing.replaces_attachment_id IS DISTINCT FROM p_replaces_attachment_id THEN
      RAISE EXCEPTION 'Upload retry key was reused with different media details'
        USING ERRCODE = '23505';
    END IF;
    IF v_existing.consumed_at IS NOT NULL THEN
      RETURN jsonb_build_object(
        'reservation_id', v_existing.reservation_id,
        'object_path', v_existing.object_path,
        'expires_at', v_existing.expires_at,
        'consumed', true
      );
    END IF;
    IF p_replaces_attachment_id IS NOT NULL THEN
      SELECT * INTO v_attachment
        FROM public.incident_media_attachments a
       WHERE a.attachment_id = p_replaces_attachment_id
         AND a.incident_id = p_incident_id
         AND a.uploaded_by = v_profile_id
         AND a.removed_at IS NULL
       FOR UPDATE;
      IF NOT FOUND THEN
        RAISE EXCEPTION 'The attachment selected for replacement is no longer available'
          USING ERRCODE = '42501';
      END IF;
    END IF;
    IF v_existing.expires_at <= now() AND v_existing.replaces_attachment_id IS NULL THEN
        SELECT
          (SELECT count(*) FROM public.incident_media_attachments a
            WHERE a.incident_id = p_incident_id AND a.removed_at IS NULL)
          +
          (SELECT count(*) FROM private.incident_media_upload_reservations r
            WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
              AND r.expires_at > now())
          +
          (SELECT count(*) FROM private.incident_media_edit_upload_reservations r
            WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
              AND r.expires_at > now() AND r.replaces_attachment_id IS NULL
              AND r.reservation_id <> v_existing.reservation_id)
          INTO v_effective_count;
        IF v_effective_count >= 5 THEN
          RAISE EXCEPTION 'An incident may contain at most five active media attachments'
            USING ERRCODE = '54000';
        END IF;
      END IF;
      UPDATE private.incident_media_edit_upload_reservations
         SET expires_at = now() + interval '15 minutes', created_at = now()
       WHERE reservation_id = v_existing.reservation_id
      RETURNING * INTO v_existing;
    RETURN jsonb_build_object(
      'reservation_id', v_existing.reservation_id,
      'object_path', v_existing.object_path,
      'expires_at', v_existing.expires_at,
      'consumed', false
    );
  END IF;

  IF p_replaces_attachment_id IS NOT NULL THEN
    SELECT * INTO v_attachment
      FROM public.incident_media_attachments a
     WHERE a.attachment_id = p_replaces_attachment_id
       AND a.incident_id = p_incident_id
       AND a.uploaded_by = v_profile_id
       AND a.removed_at IS NULL
     FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'The attachment selected for replacement is no longer available'
        USING ERRCODE = '42501';
    END IF;
  END IF;

  SELECT
    (SELECT count(*) FROM public.incident_media_attachments a
      WHERE a.incident_id = p_incident_id AND a.removed_at IS NULL)
    +
    (SELECT count(*) FROM private.incident_media_upload_reservations r
      WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
        AND r.expires_at > now())
    +
    (SELECT count(*) FROM private.incident_media_edit_upload_reservations r
      WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
        AND r.expires_at > now() AND r.replaces_attachment_id IS NULL)
    INTO v_effective_count;
  IF p_replaces_attachment_id IS NULL AND v_effective_count >= 5 THEN
    RAISE EXCEPTION 'An incident may contain at most five active media attachments'
      USING ERRCODE = '54000';
  END IF;

  v_extension := CASE p_mime_type
    WHEN 'image/jpeg' THEN 'jpg' WHEN 'image/png' THEN 'png'
    WHEN 'image/webp' THEN 'webp' WHEN 'video/mp4' THEN 'mp4' ELSE 'webm'
  END;
  v_path := p_incident_id::text || '/' || v_profile_id::text || '/'
    || p_client_upload_id::text || '.' || v_extension;

  INSERT INTO private.incident_media_edit_upload_reservations (
    profile_id, incident_id, client_upload_id, object_path, mime_type,
    size_bytes, replaces_attachment_id, expires_at
  ) VALUES (
    v_profile_id, p_incident_id, p_client_upload_id, v_path, p_mime_type,
    p_size_bytes, p_replaces_attachment_id, now() + interval '15 minutes'
  ) RETURNING * INTO v_existing;

  RETURN jsonb_build_object(
    'reservation_id', v_existing.reservation_id,
    'object_path', v_existing.object_path,
    'expires_at', v_existing.expires_at,
    'consumed', false
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_reserve_incident_media_edit_upload(bigint, uuid, text, bigint, uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_reserve_incident_media_edit_upload(bigint, uuid, text, bigint, uuid)
  TO authenticated;

CREATE OR REPLACE FUNCTION public.api_finalize_incident_media_edit_upload(p_reservation_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_reservation private.incident_media_edit_upload_reservations%ROWTYPE;
  v_incident public.incidents%ROWTYPE;
  v_object storage.objects%ROWTYPE;
  v_attachment public.incident_media_attachments%ROWTYPE;
  v_kind text;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR p_reservation_id IS NULL
     OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required' USING ERRCODE = '42501';
  END IF;

  -- Read first without a row lock so the incident can be locked before the
  -- reservation. All edit operations use incident -> attachment/reservation
  -- lock order, avoiding a reserve/finalize/remove deadlock.
  SELECT * INTO v_reservation
    FROM private.incident_media_edit_upload_reservations r
   WHERE r.reservation_id = p_reservation_id AND r.profile_id = v_profile_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Media edit reservation was not found' USING ERRCODE = 'P0002';
  END IF;

  IF v_reservation.consumed_at IS NOT NULL THEN
    SELECT * INTO v_attachment FROM public.incident_media_attachments a
     WHERE a.storage_path = v_reservation.object_path;
    IF FOUND THEN
      RETURN jsonb_build_object(
        'attachment_id', v_attachment.attachment_id, 'incident_id', v_attachment.incident_id,
        'uploaded_by', v_attachment.uploaded_by, 'storage_path', v_attachment.storage_path,
        'media_kind', v_attachment.media_kind, 'mime_type', v_attachment.mime_type,
        'size_bytes', v_attachment.size_bytes, 'uploaded_at', v_attachment.uploaded_at
      );
    END IF;
    RAISE EXCEPTION 'Consumed media edit reservation has no attachment record' USING ERRCODE = '55000';
  END IF;

  SELECT * INTO v_incident FROM public.incidents i
   WHERE i.id = v_reservation.incident_id AND i.requester_id = v_profile_id
     AND i.status = 'pending'
   FOR UPDATE;
  IF NOT FOUND OR EXISTS (
    SELECT 1 FROM public.incident_assignments a WHERE a.incident_id = v_reservation.incident_id
  ) THEN
    RAISE EXCEPTION 'The incident is no longer pending and unassigned; media edits are blocked'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_reservation
    FROM private.incident_media_edit_upload_reservations r
   WHERE r.reservation_id = p_reservation_id AND r.profile_id = v_profile_id
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Media edit reservation was not found' USING ERRCODE = 'P0002';
  END IF;
  IF v_reservation.consumed_at IS NOT NULL THEN
    SELECT * INTO v_attachment FROM public.incident_media_attachments a
     WHERE a.storage_path = v_reservation.object_path;
    IF FOUND THEN
      RETURN jsonb_build_object(
        'attachment_id', v_attachment.attachment_id, 'incident_id', v_attachment.incident_id,
        'uploaded_by', v_attachment.uploaded_by, 'storage_path', v_attachment.storage_path,
        'media_kind', v_attachment.media_kind, 'mime_type', v_attachment.mime_type,
        'size_bytes', v_attachment.size_bytes, 'uploaded_at', v_attachment.uploaded_at
      );
    END IF;
    RAISE EXCEPTION 'Consumed media edit reservation has no attachment record' USING ERRCODE = '55000';
  END IF;
  IF v_reservation.expires_at <= now() THEN
    RAISE EXCEPTION 'Media edit reservation expired; reserve the upload again' USING ERRCODE = '57014';
  END IF;

  IF v_reservation.replaces_attachment_id IS NOT NULL THEN
    PERFORM 1 FROM public.incident_media_attachments a
     WHERE a.attachment_id = v_reservation.replaces_attachment_id
       AND a.incident_id = v_reservation.incident_id
       AND a.uploaded_by = v_profile_id AND a.removed_at IS NULL
     FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'The attachment being replaced is no longer active' USING ERRCODE = '42501';
    END IF;
  END IF;

  SELECT * INTO v_object FROM storage.objects o
   WHERE o.bucket_id = 'incident-request-media' AND o.name = v_reservation.object_path;
  IF NOT FOUND
     OR (v_object.metadata ->> 'mimetype') IS DISTINCT FROM v_reservation.mime_type
     OR COALESCE(v_object.metadata ->> 'size', v_object.metadata ->> 'contentLength') !~ '^[0-9]+$'
     OR COALESCE(v_object.metadata ->> 'size', v_object.metadata ->> 'contentLength')::bigint
        IS DISTINCT FROM v_reservation.size_bytes THEN
    RAISE EXCEPTION 'Uploaded object is missing or does not match its reservation' USING ERRCODE = '22023';
  END IF;

  v_kind := CASE WHEN v_reservation.mime_type LIKE 'image/%' THEN 'image' ELSE 'video' END;
  INSERT INTO public.incident_media_attachments (
    incident_id, uploaded_by, storage_path, media_kind, mime_type, size_bytes
  ) VALUES (
    v_reservation.incident_id, v_profile_id, v_reservation.object_path,
    v_kind, v_reservation.mime_type, v_reservation.size_bytes
  ) RETURNING * INTO v_attachment;

  IF v_reservation.replaces_attachment_id IS NOT NULL THEN
    UPDATE public.incident_media_attachments
       SET removed_at = now(), removed_by = v_profile_id,
           replaced_by_attachment_id = v_attachment.attachment_id
     WHERE attachment_id = v_reservation.replaces_attachment_id
       AND removed_at IS NULL;
  END IF;

  INSERT INTO private.incident_media_edit_events (
    incident_id, actor_profile_id, action, attachment_id, replaced_attachment_id
  ) VALUES (
    v_reservation.incident_id, v_profile_id,
    CASE WHEN v_reservation.replaces_attachment_id IS NULL THEN 'add' ELSE 'replace' END,
    v_attachment.attachment_id, v_reservation.replaces_attachment_id
  );

  UPDATE private.incident_media_edit_upload_reservations
     SET consumed_at = now()
   WHERE reservation_id = v_reservation.reservation_id;

  RETURN jsonb_build_object(
    'attachment_id', v_attachment.attachment_id, 'incident_id', v_attachment.incident_id,
    'uploaded_by', v_attachment.uploaded_by, 'storage_path', v_attachment.storage_path,
    'media_kind', v_attachment.media_kind, 'mime_type', v_attachment.mime_type,
    'size_bytes', v_attachment.size_bytes, 'uploaded_at', v_attachment.uploaded_at
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_finalize_incident_media_edit_upload(uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_finalize_incident_media_edit_upload(uuid)
  TO authenticated;

CREATE OR REPLACE FUNCTION public.api_remove_incident_media_attachment(p_attachment_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_incident_id bigint;
  v_attachment public.incident_media_attachments%ROWTYPE;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR p_attachment_id IS NULL
     OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required' USING ERRCODE = '42501';
  END IF;

  SELECT a.incident_id INTO v_incident_id
    FROM public.incident_media_attachments a
   WHERE a.attachment_id = p_attachment_id AND a.uploaded_by = v_profile_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Attachment was not found for this requester' USING ERRCODE = 'P0002';
  END IF;

  -- Keep the same lock order as reserve/finalize: incident first, attachment second.
  PERFORM 1 FROM public.incidents i
   WHERE i.id = v_incident_id AND i.requester_id = v_profile_id
     AND i.status = 'pending'
   FOR UPDATE;
  IF NOT FOUND OR EXISTS (
    SELECT 1 FROM public.incident_assignments a WHERE a.incident_id = v_incident_id
  ) THEN
    -- An already removed attachment is idempotently acknowledged even after
    -- assignment; no new mutation is made in that case.
    SELECT * INTO v_attachment FROM public.incident_media_attachments a
     WHERE a.attachment_id = p_attachment_id AND a.uploaded_by = v_profile_id;
    IF FOUND AND v_attachment.removed_at IS NOT NULL THEN
      RETURN true;
    END IF;
    RAISE EXCEPTION 'Only attachments on a pending, unassigned incident may be removed'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_attachment FROM public.incident_media_attachments a
   WHERE a.attachment_id = p_attachment_id
     AND a.incident_id = v_incident_id
     AND a.uploaded_by = v_profile_id
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Attachment was not found for this requester' USING ERRCODE = 'P0002';
  END IF;
  IF v_attachment.removed_at IS NOT NULL THEN
    RETURN true;
  END IF;

  UPDATE public.incident_media_attachments
     SET removed_at = now(), removed_by = v_profile_id
   WHERE attachment_id = p_attachment_id AND removed_at IS NULL;

  INSERT INTO private.incident_media_edit_events (
    incident_id, actor_profile_id, action, attachment_id
  ) VALUES (
    v_incident_id, v_profile_id, 'remove', p_attachment_id
  );
  RETURN true;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_remove_incident_media_attachment(uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_remove_incident_media_attachment(uuid)
  TO authenticated;

COMMENT ON COLUMN public.incident_media_attachments.removed_at IS
  'Soft-removal timestamp; storage object is retained and is never deleted by the requester client.';
COMMENT ON TABLE private.incident_media_edit_events IS
  'Private audit trail for requester attachment additions, replacements, and soft removals.';

    AND EXISTS (
      SELECT 1
        FROM public.incident_media_attachments a
       WHERE a.storage_path = name
         AND a.removed_at IS NULL
         AND private.tacresq_auth_can_access_incident_media(a.incident_id)
    )
  );

CREATE OR REPLACE FUNCTION public.api_reserve_incident_media_edit_upload(
  p_incident_id bigint,
  p_client_upload_id uuid,
  p_mime_type text,
  p_size_bytes bigint,
  p_replaces_attachment_id uuid DEFAULT NULL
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
  v_existing private.incident_media_edit_upload_reservations%ROWTYPE;
  v_attachment public.incident_media_attachments%ROWTYPE;
  v_effective_count integer;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required' USING ERRCODE = '42501';
  END IF;

  IF p_incident_id IS NULL OR p_incident_id < 1 OR p_client_upload_id IS NULL
     OR p_mime_type IS NULL
     OR p_mime_type NOT IN ('image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm')
     OR p_size_bytes IS NULL OR p_size_bytes < 1 THEN
    RAISE EXCEPTION 'Invalid incident media edit upload request' USING ERRCODE = '22023';
  END IF;
  IF p_mime_type LIKE 'image/%' AND p_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Images must be 10 MiB or smaller' USING ERRCODE = '22023';
  ELSIF p_mime_type LIKE 'video/%' AND p_size_bytes > 52428800 THEN
    RAISE EXCEPTION 'Videos must be 50 MiB or smaller' USING ERRCODE = '22023';
  END IF;

  PERFORM 1 FROM public.incidents i
   WHERE i.id = p_incident_id AND i.requester_id = v_profile_id AND i.status = 'pending'
   FOR UPDATE;
  IF NOT FOUND OR EXISTS (
    SELECT 1 FROM public.incident_assignments a WHERE a.incident_id = p_incident_id
  ) THEN
    RAISE EXCEPTION 'Only the owner of a pending, unassigned incident may edit attachments'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_existing
    FROM private.incident_media_edit_upload_reservations r
   WHERE r.profile_id = v_profile_id AND r.client_upload_id = p_client_upload_id
   FOR UPDATE;
  IF FOUND THEN
    IF v_existing.incident_id <> p_incident_id
       OR v_existing.mime_type <> p_mime_type
       OR v_existing.size_bytes <> p_size_bytes
       OR v_existing.replaces_attachment_id IS DISTINCT FROM p_replaces_attachment_id THEN
      RAISE EXCEPTION 'Upload retry key was reused with different media details'
        USING ERRCODE = '23505';
    END IF;
    IF v_existing.consumed_at IS NOT NULL THEN
      RETURN jsonb_build_object(
        'reservation_id', v_existing.reservation_id,
        'object_path', v_existing.object_path,
        'expires_at', v_existing.expires_at,
        'consumed', true
      );
    END IF;
    IF p_replaces_attachment_id IS NOT NULL THEN
      SELECT * INTO v_attachment
        FROM public.incident_media_attachments a
       WHERE a.attachment_id = p_replaces_attachment_id
         AND a.incident_id = p_incident_id
         AND a.uploaded_by = v_profile_id
         AND a.removed_at IS NULL
       FOR UPDATE;
      IF NOT FOUND THEN
        RAISE EXCEPTION 'The attachment selected for replacement is no longer available'
          USING ERRCODE = '42501';
      END IF;
    END IF;
    IF v_existing.expires_at <= now() AND v_existing.replaces_attachment_id IS NULL THEN
        SELECT
          (SELECT count(*) FROM public.incident_media_attachments a
            WHERE a.incident_id = p_incident_id AND a.removed_at IS NULL)
          +
          (SELECT count(*) FROM private.incident_media_upload_reservations r
            WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
              AND r.expires_at > now())
          +
          (SELECT count(*) FROM private.incident_media_edit_upload_reservations r
            WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
              AND r.expires_at > now() AND r.replaces_attachment_id IS NULL
              AND r.reservation_id <> v_existing.reservation_id)
          INTO v_effective_count;
        IF v_effective_count >= 5 THEN
          RAISE EXCEPTION 'An incident may contain at most five active media attachments'
            USING ERRCODE = '54000';
        END IF;
      END IF;
      UPDATE private.incident_media_edit_upload_reservations
         SET expires_at = now() + interval '15 minutes', created_at = now()
       WHERE reservation_id = v_existing.reservation_id
      RETURNING * INTO v_existing;
    RETURN jsonb_build_object(
      'reservation_id', v_existing.reservation_id,
      'object_path', v_existing.object_path,
      'expires_at', v_existing.expires_at,
      'consumed', false
    );
  END IF;

  IF p_replaces_attachment_id IS NOT NULL THEN
    SELECT * INTO v_attachment
      FROM public.incident_media_attachments a
     WHERE a.attachment_id = p_replaces_attachment_id
       AND a.incident_id = p_incident_id
       AND a.uploaded_by = v_profile_id
       AND a.removed_at IS NULL
     FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'The attachment selected for replacement is no longer available'
        USING ERRCODE = '42501';
    END IF;
  END IF;

  SELECT
    (SELECT count(*) FROM public.incident_media_attachments a
      WHERE a.incident_id = p_incident_id AND a.removed_at IS NULL)
    +
    (SELECT count(*) FROM private.incident_media_upload_reservations r
      WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
        AND r.expires_at > now())
    +
    (SELECT count(*) FROM private.incident_media_edit_upload_reservations r
      WHERE r.incident_id = p_incident_id AND r.consumed_at IS NULL
        AND r.expires_at > now() AND r.replaces_attachment_id IS NULL)
    INTO v_effective_count;
  IF p_replaces_attachment_id IS NULL AND v_effective_count >= 5 THEN
    RAISE EXCEPTION 'An incident may contain at most five active media attachments'
      USING ERRCODE = '54000';
  END IF;

  v_extension := CASE p_mime_type
    WHEN 'image/jpeg' THEN 'jpg' WHEN 'image/png' THEN 'png'
    WHEN 'image/webp' THEN 'webp' WHEN 'video/mp4' THEN 'mp4' ELSE 'webm'
  END;
  v_path := p_incident_id::text || '/' || v_profile_id::text || '/'
    || p_client_upload_id::text || '.' || v_extension;

  INSERT INTO private.incident_media_edit_upload_reservations (
    profile_id, incident_id, client_upload_id, object_path, mime_type,
    size_bytes, replaces_attachment_id, expires_at
  ) VALUES (
    v_profile_id, p_incident_id, p_client_upload_id, v_path, p_mime_type,
    p_size_bytes, p_replaces_attachment_id, now() + interval '15 minutes'
  ) RETURNING * INTO v_existing;

  RETURN jsonb_build_object(
    'reservation_id', v_existing.reservation_id,
    'object_path', v_existing.object_path,
    'expires_at', v_existing.expires_at,
    'consumed', false
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_reserve_incident_media_edit_upload(bigint, uuid, text, bigint, uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_reserve_incident_media_edit_upload(bigint, uuid, text, bigint, uuid)
  TO authenticated;

CREATE OR REPLACE FUNCTION public.api_finalize_incident_media_edit_upload(p_reservation_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_reservation private.incident_media_edit_upload_reservations%ROWTYPE;
  v_incident public.incidents%ROWTYPE;
  v_object storage.objects%ROWTYPE;
  v_attachment public.incident_media_attachments%ROWTYPE;
  v_kind text;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR p_reservation_id IS NULL
     OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required' USING ERRCODE = '42501';
  END IF;

  -- Read first without a row lock so the incident can be locked before the
  -- reservation. All edit operations use incident -> attachment/reservation
  -- lock order, avoiding a reserve/finalize/remove deadlock.
  SELECT * INTO v_reservation
    FROM private.incident_media_edit_upload_reservations r
   WHERE r.reservation_id = p_reservation_id AND r.profile_id = v_profile_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Media edit reservation was not found' USING ERRCODE = 'P0002';
  END IF;

  IF v_reservation.consumed_at IS NOT NULL THEN
    SELECT * INTO v_attachment FROM public.incident_media_attachments a
     WHERE a.storage_path = v_reservation.object_path;
    IF FOUND THEN
      RETURN jsonb_build_object(
        'attachment_id', v_attachment.attachment_id, 'incident_id', v_attachment.incident_id,
        'uploaded_by', v_attachment.uploaded_by, 'storage_path', v_attachment.storage_path,
        'media_kind', v_attachment.media_kind, 'mime_type', v_attachment.mime_type,
        'size_bytes', v_attachment.size_bytes, 'uploaded_at', v_attachment.uploaded_at
      );
    END IF;
    RAISE EXCEPTION 'Consumed media edit reservation has no attachment record' USING ERRCODE = '55000';
  END IF;

  SELECT * INTO v_incident FROM public.incidents i
   WHERE i.id = v_reservation.incident_id AND i.requester_id = v_profile_id
     AND i.status = 'pending'
   FOR UPDATE;
  IF NOT FOUND OR EXISTS (
    SELECT 1 FROM public.incident_assignments a WHERE a.incident_id = v_reservation.incident_id
  ) THEN
    RAISE EXCEPTION 'The incident is no longer pending and unassigned; media edits are blocked'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_reservation
    FROM private.incident_media_edit_upload_reservations r
   WHERE r.reservation_id = p_reservation_id AND r.profile_id = v_profile_id
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Media edit reservation was not found' USING ERRCODE = 'P0002';
  END IF;
  IF v_reservation.consumed_at IS NOT NULL THEN
    SELECT * INTO v_attachment FROM public.incident_media_attachments a
     WHERE a.storage_path = v_reservation.object_path;
    IF FOUND THEN
      RETURN jsonb_build_object(
        'attachment_id', v_attachment.attachment_id, 'incident_id', v_attachment.incident_id,
        'uploaded_by', v_attachment.uploaded_by, 'storage_path', v_attachment.storage_path,
        'media_kind', v_attachment.media_kind, 'mime_type', v_attachment.mime_type,
        'size_bytes', v_attachment.size_bytes, 'uploaded_at', v_attachment.uploaded_at
      );
    END IF;
    RAISE EXCEPTION 'Consumed media edit reservation has no attachment record' USING ERRCODE = '55000';
  END IF;
  IF v_reservation.expires_at <= now() THEN
    RAISE EXCEPTION 'Media edit reservation expired; reserve the upload again' USING ERRCODE = '57014';
  END IF;

  IF v_reservation.replaces_attachment_id IS NOT NULL THEN
    PERFORM 1 FROM public.incident_media_attachments a
     WHERE a.attachment_id = v_reservation.replaces_attachment_id
       AND a.incident_id = v_reservation.incident_id
       AND a.uploaded_by = v_profile_id AND a.removed_at IS NULL
     FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'The attachment being replaced is no longer active' USING ERRCODE = '42501';
    END IF;
  END IF;

  SELECT * INTO v_object FROM storage.objects o
   WHERE o.bucket_id = 'incident-request-media' AND o.name = v_reservation.object_path;
  IF NOT FOUND
     OR (v_object.metadata ->> 'mimetype') IS DISTINCT FROM v_reservation.mime_type
     OR COALESCE(v_object.metadata ->> 'size', v_object.metadata ->> 'contentLength') !~ '^[0-9]+$'
     OR COALESCE(v_object.metadata ->> 'size', v_object.metadata ->> 'contentLength')::bigint
        IS DISTINCT FROM v_reservation.size_bytes THEN
    RAISE EXCEPTION 'Uploaded object is missing or does not match its reservation' USING ERRCODE = '22023';
  END IF;

  v_kind := CASE WHEN v_reservation.mime_type LIKE 'image/%' THEN 'image' ELSE 'video' END;
  INSERT INTO public.incident_media_attachments (
    incident_id, uploaded_by, storage_path, media_kind, mime_type, size_bytes
  ) VALUES (
    v_reservation.incident_id, v_profile_id, v_reservation.object_path,
    v_kind, v_reservation.mime_type, v_reservation.size_bytes
  ) RETURNING * INTO v_attachment;

  IF v_reservation.replaces_attachment_id IS NOT NULL THEN
    UPDATE public.incident_media_attachments
       SET removed_at = now(), removed_by = v_profile_id,
           replaced_by_attachment_id = v_attachment.attachment_id
     WHERE attachment_id = v_reservation.replaces_attachment_id
       AND removed_at IS NULL;
  END IF;

  INSERT INTO private.incident_media_edit_events (
    incident_id, actor_profile_id, action, attachment_id, replaced_attachment_id
  ) VALUES (
    v_reservation.incident_id, v_profile_id,
    CASE WHEN v_reservation.replaces_attachment_id IS NULL THEN 'add' ELSE 'replace' END,
    v_attachment.attachment_id, v_reservation.replaces_attachment_id
  );

  UPDATE private.incident_media_edit_upload_reservations
     SET consumed_at = now()
   WHERE reservation_id = v_reservation.reservation_id;

  RETURN jsonb_build_object(
    'attachment_id', v_attachment.attachment_id, 'incident_id', v_attachment.incident_id,
    'uploaded_by', v_attachment.uploaded_by, 'storage_path', v_attachment.storage_path,
    'media_kind', v_attachment.media_kind, 'mime_type', v_attachment.mime_type,
    'size_bytes', v_attachment.size_bytes, 'uploaded_at', v_attachment.uploaded_at
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_finalize_incident_media_edit_upload(uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_finalize_incident_media_edit_upload(uuid)
  TO authenticated;

CREATE OR REPLACE FUNCTION public.api_remove_incident_media_attachment(p_attachment_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_incident_id bigint;
  v_attachment public.incident_media_attachments%ROWTYPE;
BEGIN
  v_profile_id := private.tacresq_auth_profile_id();
  IF v_profile_id IS NULL OR p_attachment_id IS NULL
     OR private.tacresq_actor_role() <> 'requester' THEN
    RAISE EXCEPTION 'Active requester authentication is required' USING ERRCODE = '42501';
  END IF;

  SELECT a.incident_id INTO v_incident_id
    FROM public.incident_media_attachments a
   WHERE a.attachment_id = p_attachment_id AND a.uploaded_by = v_profile_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Attachment was not found for this requester' USING ERRCODE = 'P0002';
  END IF;

  -- Keep the same lock order as reserve/finalize: incident first, attachment second.
  PERFORM 1 FROM public.incidents i
   WHERE i.id = v_incident_id AND i.requester_id = v_profile_id
     AND i.status = 'pending'
   FOR UPDATE;
  IF NOT FOUND OR EXISTS (
    SELECT 1 FROM public.incident_assignments a WHERE a.incident_id = v_incident_id
  ) THEN
    -- An already removed attachment is idempotently acknowledged even after
    -- assignment; no new mutation is made in that case.
    SELECT * INTO v_attachment FROM public.incident_media_attachments a
     WHERE a.attachment_id = p_attachment_id AND a.uploaded_by = v_profile_id;
    IF FOUND AND v_attachment.removed_at IS NOT NULL THEN
      RETURN true;
    END IF;
    RAISE EXCEPTION 'Only attachments on a pending, unassigned incident may be removed'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_attachment FROM public.incident_media_attachments a
   WHERE a.attachment_id = p_attachment_id
     AND a.incident_id = v_incident_id
     AND a.uploaded_by = v_profile_id
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Attachment was not found for this requester' USING ERRCODE = 'P0002';
  END IF;
  IF v_attachment.removed_at IS NOT NULL THEN
    RETURN true;
  END IF;

  UPDATE public.incident_media_attachments
     SET removed_at = now(), removed_by = v_profile_id
   WHERE attachment_id = p_attachment_id AND removed_at IS NULL;

  INSERT INTO private.incident_media_edit_events (
    incident_id, actor_profile_id, action, attachment_id
  ) VALUES (
    v_incident_id, v_profile_id, 'remove', p_attachment_id
  );
  RETURN true;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_remove_incident_media_attachment(uuid)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_remove_incident_media_attachment(uuid)
  TO authenticated;

COMMENT ON COLUMN public.incident_media_attachments.removed_at IS
  'Soft-removal timestamp; storage object is retained and is never deleted by the requester client.';
COMMENT ON TABLE private.incident_media_edit_events IS
  'Private audit trail for requester attachment additions, replacements, and soft removals.';
