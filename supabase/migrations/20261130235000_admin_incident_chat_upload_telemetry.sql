BEGIN;

-- Record successful Storage object creation for the incident-chat bucket at
-- the database boundary. No object path, filename, message, signed URL, or
-- byte contents are retained. This is upload metadata telemetry, not a
-- cryptographic integrity check and not download/receipt telemetry.
CREATE TABLE public.incident_chat_upload_events (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor_auth_user_id uuid,
  auth_session_id uuid,
  bucket_id text NOT NULL CHECK (bucket_id = 'incident-chat-attachments'),
  object_size_bytes bigint CHECK (object_size_bytes IS NULL OR object_size_bytes >= 0),
  mime_type text CHECK (mime_type IS NULL OR length(mime_type) <= 127),
  created_at timestamptz NOT NULL DEFAULT statement_timestamp()
);

CREATE INDEX incident_chat_upload_events_created_idx
  ON public.incident_chat_upload_events (created_at DESC, id DESC);
CREATE INDEX incident_chat_upload_events_actor_created_idx
  ON public.incident_chat_upload_events (actor_auth_user_id, created_at DESC, id DESC)
  WHERE actor_auth_user_id IS NOT NULL;
CREATE INDEX incident_chat_upload_events_session_created_idx
  ON public.incident_chat_upload_events (auth_session_id, created_at DESC, id DESC)
  WHERE auth_session_id IS NOT NULL;

ALTER TABLE public.incident_chat_upload_events ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.incident_chat_upload_events
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL PRIVILEGES ON SEQUENCE public.incident_chat_upload_events_id_seq
  FROM PUBLIC, anon, authenticated, service_role;

CREATE OR REPLACE FUNCTION private.tacresq_reject_incident_chat_upload_event_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  RAISE EXCEPTION 'Incident-chat upload telemetry is immutable'
    USING ERRCODE = '42501';
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_reject_incident_chat_upload_event_mutation()
  FROM PUBLIC, anon, authenticated, service_role;

CREATE TRIGGER incident_chat_upload_events_immutable
  BEFORE UPDATE OR DELETE ON public.incident_chat_upload_events
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_reject_incident_chat_upload_event_mutation();

CREATE OR REPLACE FUNCTION private.tacresq_record_incident_chat_upload()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_size bigint;
  v_mime text;
  v_session_text text;
  v_auth_session_id uuid;
BEGIN
  IF NEW.bucket_id IS DISTINCT FROM 'incident-chat-attachments' THEN
    RETURN NEW;
  END IF;

  IF coalesce(NEW.metadata ->> 'size', '') ~ '^[0-9]{1,12}$' THEN
    v_size := (NEW.metadata ->> 'size')::bigint;
  END IF;

  v_mime := coalesce(NEW.metadata ->> 'mimetype', NEW.metadata ->> 'contentType');
  v_session_text := (SELECT auth.jwt()) ->> 'session_id';
  IF v_session_text ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    v_auth_session_id := v_session_text::uuid;
  END IF;
  IF v_mime IS NOT NULL
     AND (length(v_mime) > 127 OR v_mime !~ '^[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+$') THEN
    v_mime := NULL;
  END IF;

  INSERT INTO public.incident_chat_upload_events (
    actor_auth_user_id, auth_session_id, bucket_id, object_size_bytes, mime_type
  ) VALUES (
    auth.uid(), v_auth_session_id, NEW.bucket_id, v_size, v_mime
  );

  RETURN NEW;
EXCEPTION
  WHEN OTHERS THEN
    -- Telemetry must not turn a successful emergency attachment upload into
    -- an outage. The missing event is surfaced only through database logs and
    -- must not be misrepresented as a complete telemetry stream.
    RAISE WARNING 'TACResQ incident-chat upload telemetry write failed (SQLSTATE %)', SQLSTATE;
    RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_record_incident_chat_upload()
  FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS tacresq_incident_chat_upload_telemetry ON storage.objects;
CREATE TRIGGER tacresq_incident_chat_upload_telemetry
  AFTER INSERT ON storage.objects
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_record_incident_chat_upload();

CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_upload_events(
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
  v_events jsonb;
  v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100
     OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 100000 THEN
    RAISE EXCEPTION 'Invalid incident-chat upload event page'
      USING ERRCODE = '22023';
  END IF;

  SELECT count(*) INTO v_total
  FROM public.incident_chat_upload_events;

  SELECT coalesce(
    jsonb_agg(item ORDER BY occurred_at DESC, event_id DESC),
    '[]'::jsonb
  )
  INTO v_events
  FROM (
    SELECT
      jsonb_build_object(
        'event_id', e.id,
        'actor_profile_id', p.id,
        'auth_session_id', e.auth_session_id,
        'actor_name', coalesce(p.name, 'Unlinked / service upload'),
        'bucket_id', e.bucket_id,
        'object_size_bytes', e.object_size_bytes,
        'mime_type', e.mime_type,
        'created_at', e.created_at
      ) AS item,
      e.created_at AS occurred_at,
      e.id AS event_id
    FROM public.incident_chat_upload_events e
    LEFT JOIN public.profiles p ON p.auth_user_id = e.actor_auth_user_id
    ORDER BY e.created_at DESC, e.id DESC
    LIMIT p_limit OFFSET p_offset
  ) q;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'observed_at', statement_timestamp(),
    'telemetry_semantics', 'successful_storage_object_insert_metadata_only_not_download_or_byte_integrity'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_list_incident_chat_upload_events(integer, integer)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_list_incident_chat_upload_events(integer, integer)
  TO authenticated;

COMMENT ON TABLE public.incident_chat_upload_events IS
  'Immutable metadata-only record of successful INSERTs into the incident-chat Storage bucket; retains verified request actor/session UUIDs but no object path or bytes.';
COMMENT ON FUNCTION public.api_admin_list_incident_chat_upload_events(integer, integer) IS
  'TOTP/AAL2-protected bounded reader for server-recorded incident-chat Storage object creation events. Does not establish download completion, byte integrity, or backup status.';

COMMIT;
 THEN
    v_auth_session_id := v_session_text::uuid;
  END IF;
  IF v_mime IS NOT NULL
     AND (length(v_mime) > 127 OR v_mime !~ '^[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+$') THEN
    v_mime := NULL;
  END IF;

  INSERT INTO public.incident_chat_upload_events (
    actor_auth_user_id, bucket_id, object_size_bytes, mime_type
  ) VALUES (
    auth.uid(), NEW.bucket_id, v_size, v_mime
  );

  RETURN NEW;
EXCEPTION
  WHEN OTHERS THEN
    -- Telemetry must not turn a successful emergency attachment upload into
    -- an outage. The missing event is surfaced only through database logs and
    -- must not be misrepresented as a complete telemetry stream.
    RAISE WARNING 'TACResQ incident-chat upload telemetry write failed (SQLSTATE %)', SQLSTATE;
    RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_record_incident_chat_upload()
  FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS tacresq_incident_chat_upload_telemetry ON storage.objects;
CREATE TRIGGER tacresq_incident_chat_upload_telemetry
  AFTER INSERT ON storage.objects
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_record_incident_chat_upload();

CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_upload_events(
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
  v_events jsonb;
  v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100
     OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 100000 THEN
    RAISE EXCEPTION 'Invalid incident-chat upload event page'
      USING ERRCODE = '22023';
  END IF;

  SELECT count(*) INTO v_total
  FROM public.incident_chat_upload_events;

  SELECT coalesce(
    jsonb_agg(item ORDER BY occurred_at DESC, event_id DESC),
    '[]'::jsonb
  )
  INTO v_events
  FROM (
    SELECT
      jsonb_build_object(
        'event_id', e.id,
        'actor_profile_id', p.id,
        'actor_name', coalesce(p.name, 'Unlinked / service upload'),
        'bucket_id', e.bucket_id,
        'object_size_bytes', e.object_size_bytes,
        'mime_type', e.mime_type,
        'created_at', e.created_at
      ) AS item,
      e.created_at AS occurred_at,
      e.id AS event_id
    FROM public.incident_chat_upload_events e
    LEFT JOIN public.profiles p ON p.auth_user_id = e.actor_auth_user_id
    ORDER BY e.created_at DESC, e.id DESC
    LIMIT p_limit OFFSET p_offset
  ) q;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'observed_at', statement_timestamp(),
    'telemetry_semantics', 'successful_storage_object_insert_metadata_only_not_download_or_byte_integrity'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_list_incident_chat_upload_events(integer, integer)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_list_incident_chat_upload_events(integer, integer)
  TO authenticated;

COMMENT ON TABLE public.incident_chat_upload_events IS
  'Immutable metadata-only record of successful INSERTs into the incident-chat Storage bucket; no object path or bytes.';
COMMENT ON FUNCTION public.api_admin_list_incident_chat_upload_events(integer, integer) IS
  'TOTP/AAL2-protected bounded reader for server-recorded incident-chat Storage object creation events. Does not establish download completion, byte integrity, or backup status.';

COMMIT;
