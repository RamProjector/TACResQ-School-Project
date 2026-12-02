BEGIN;

-- Record deletion of incident-chat Storage object rows without retaining
-- object paths, filenames, message content, signed URLs, or object bytes.
-- This is metadata-only deletion telemetry, not download or integrity proof.
CREATE TABLE public.incident_chat_deletion_events (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor_auth_user_id uuid,
  auth_session_id uuid,
  bucket_id text NOT NULL CHECK (bucket_id = 'incident-chat-attachments'),
  object_size_bytes bigint CHECK (object_size_bytes IS NULL OR object_size_bytes >= 0),
  mime_type text CHECK (mime_type IS NULL OR length(mime_type) <= 127),
  deleted_at timestamptz NOT NULL DEFAULT statement_timestamp()
);

CREATE INDEX incident_chat_deletion_events_deleted_idx
  ON public.incident_chat_deletion_events (deleted_at DESC, id DESC);
CREATE INDEX incident_chat_deletion_events_actor_deleted_idx
  ON public.incident_chat_deletion_events (actor_auth_user_id, deleted_at DESC, id DESC)
  WHERE actor_auth_user_id IS NOT NULL;

ALTER TABLE public.incident_chat_deletion_events ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.incident_chat_deletion_events
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL PRIVILEGES ON SEQUENCE public.incident_chat_deletion_events_id_seq
  FROM PUBLIC, anon, authenticated, service_role;

CREATE OR REPLACE FUNCTION private.tacresq_reject_incident_chat_deletion_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  RAISE EXCEPTION 'Incident-chat deletion telemetry is immutable'
    USING ERRCODE = '42501';
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_reject_incident_chat_deletion_mutation()
  FROM PUBLIC, anon, authenticated, service_role;

CREATE TRIGGER incident_chat_deletion_events_immutable
  BEFORE UPDATE OR DELETE ON public.incident_chat_deletion_events
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_reject_incident_chat_deletion_mutation();

CREATE OR REPLACE FUNCTION private.tacresq_record_incident_chat_deletion()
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
  IF OLD.bucket_id IS DISTINCT FROM 'incident-chat-attachments' THEN
    RETURN OLD;
  END IF;

  IF coalesce(OLD.metadata ->> 'size', '') ~ '^[0-9]{1,12}$' THEN
    v_size := (OLD.metadata ->> 'size')::bigint;
  END IF;

  v_mime := coalesce(OLD.metadata ->> 'mimetype', OLD.metadata ->> 'contentType');
  v_session_text := (SELECT auth.jwt()) ->> 'session_id';
  IF v_session_text ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    v_auth_session_id := v_session_text::uuid;
  END IF;
  IF v_mime IS NOT NULL
     AND (length(v_mime) > 127 OR v_mime !~ '^[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+$') THEN
    v_mime := NULL;
  END IF;

  INSERT INTO public.incident_chat_deletion_events (
    actor_auth_user_id, auth_session_id, bucket_id, object_size_bytes, mime_type
  ) VALUES (
    auth.uid(), v_auth_session_id, OLD.bucket_id, v_size, v_mime
  );

  RETURN OLD;
EXCEPTION
  WHEN OTHERS THEN
    -- A telemetry outage must not prevent Storage cleanup. Missing events
    -- remain possible and must be monitored through database warnings.
    RAISE WARNING 'TACResQ incident-chat deletion telemetry write failed (SQLSTATE %)', SQLSTATE;
    RETURN OLD;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_record_incident_chat_deletion()
  FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS tacresq_incident_chat_deletion_telemetry ON storage.objects;
CREATE TRIGGER tacresq_incident_chat_deletion_telemetry
  AFTER DELETE ON storage.objects
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_record_incident_chat_deletion();

CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_deletion_events(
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
    RAISE EXCEPTION 'Invalid incident-chat deletion event page'
      USING ERRCODE = '22023';
  END IF;

  SELECT count(*) INTO v_total
  FROM public.incident_chat_deletion_events;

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
        'actor_name', coalesce(p.name, 'Unlinked / service deletion'),
        'bucket_id', e.bucket_id,
        'object_size_bytes', e.object_size_bytes,
        'mime_type', e.mime_type,
        'deleted_at', e.deleted_at
      ) AS item,
      e.deleted_at AS occurred_at,
      e.id AS event_id
    FROM public.incident_chat_deletion_events e
    LEFT JOIN public.profiles p ON p.auth_user_id = e.actor_auth_user_id
    ORDER BY e.deleted_at DESC, e.id DESC
    LIMIT p_limit OFFSET p_offset
  ) q;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'observed_at', statement_timestamp(),
    'telemetry_semantics', 'storage_object_delete_metadata_only_not_download_or_byte_integrity'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_list_incident_chat_deletion_events(integer, integer)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_list_incident_chat_deletion_events(integer, integer)
  TO authenticated;

COMMENT ON TABLE public.incident_chat_deletion_events IS
  'Immutable metadata-only record of DELETEs from the incident-chat Storage bucket; retains verified request actor/session UUIDs when available but no object path or bytes.';
COMMENT ON FUNCTION public.api_admin_list_incident_chat_deletion_events(integer, integer) IS
  'TOTP/AAL2-protected bounded reader for server-recorded incident-chat Storage object deletion events. Does not establish download completion, byte integrity, or backup status.';

COMMIT;
