BEGIN;

-- Trusted download receipts for the private incident-chat attachment bucket.
-- The caller's JWT is used for the Storage GET (so existing Storage RLS still
-- decides access); only the Edge Function's service-role writer can insert.
CREATE TABLE public.incident_chat_download_events (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor_auth_user_id uuid NOT NULL,
  auth_session_id uuid NOT NULL,
  bucket_id text NOT NULL CHECK (bucket_id = 'incident-chat-attachments'),
  object_size_bytes bigint NOT NULL CHECK (object_size_bytes BETWEEN 0 AND 5242880),
  mime_type text NOT NULL CHECK (length(mime_type) BETWEEN 3 AND 127),
  content_sha256 text NOT NULL CHECK (content_sha256 ~ '^[0-9a-f]{64}$'),
  downloaded_at timestamptz NOT NULL DEFAULT statement_timestamp()
);

CREATE INDEX incident_chat_download_events_time_idx
  ON public.incident_chat_download_events (downloaded_at DESC, id DESC);
CREATE INDEX incident_chat_download_events_actor_time_idx
  ON public.incident_chat_download_events (actor_auth_user_id, downloaded_at DESC, id DESC);
CREATE INDEX incident_chat_download_events_session_time_idx
  ON public.incident_chat_download_events (auth_session_id, downloaded_at DESC, id DESC);

-- This table is created after the global account-write-guard reconciliation
-- migration, so attach the same existing guard explicitly at creation time.
CREATE TRIGGER tacresq_active_account_write_guard
  BEFORE INSERT OR UPDATE OR DELETE ON public.incident_chat_download_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_suspended_account_write();

ALTER TABLE public.incident_chat_download_events ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.incident_chat_download_events
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL PRIVILEGES ON SEQUENCE public.incident_chat_download_events_id_seq
  FROM PUBLIC, anon, authenticated, service_role;
GRANT INSERT ON TABLE public.incident_chat_download_events TO service_role;
GRANT USAGE, SELECT ON SEQUENCE public.incident_chat_download_events_id_seq TO service_role;

CREATE OR REPLACE FUNCTION private.tacresq_reject_incident_chat_download_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  RAISE EXCEPTION 'Incident-chat download telemetry is immutable'
    USING ERRCODE = '42501';
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_reject_incident_chat_download_mutation()
  FROM PUBLIC, anon, authenticated, service_role;

CREATE TRIGGER incident_chat_download_events_immutable
  BEFORE UPDATE OR DELETE ON public.incident_chat_download_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_incident_chat_download_mutation();

CREATE OR REPLACE FUNCTION public.api_admin_list_incident_chat_download_events(
  p_limit integer DEFAULT 25,
  p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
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
    RAISE EXCEPTION 'Invalid incident-chat download event page'
      USING ERRCODE = '22023';
  END IF;

  SELECT count(*) INTO v_total FROM public.incident_chat_download_events;
  SELECT coalesce(jsonb_agg(item ORDER BY occurred_at DESC, event_id DESC), '[]'::jsonb)
    INTO v_events
  FROM (
    SELECT jsonb_build_object(
      'event_id', e.id,
      'actor_profile_id', p.id,
      'auth_session_id', e.auth_session_id,
      'actor_name', coalesce(p.name, 'Unlinked Auth user'),
      'bucket_id', e.bucket_id,
      'object_size_bytes', e.object_size_bytes,
      'mime_type', e.mime_type,
      'content_sha256', e.content_sha256,
      'downloaded_at', e.downloaded_at
    ) AS item,
    e.downloaded_at AS occurred_at,
    e.id AS event_id
    FROM public.incident_chat_download_events e
    LEFT JOIN public.profiles p ON p.auth_user_id = e.actor_auth_user_id
    ORDER BY e.downloaded_at DESC, e.id DESC
    LIMIT p_limit OFFSET p_offset
  ) q;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'observed_at', statement_timestamp(),
    'telemetry_semantics', 'verified_storage_response_prepared_and_sha256_computed_not_proof_client_receipt'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_list_incident_chat_download_events(integer, integer)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_list_incident_chat_download_events(integer, integer)
  TO authenticated;

COMMENT ON TABLE public.incident_chat_download_events IS
  'Immutable trusted metadata for a successful authenticated Storage GET routed through the attachment download Edge Function; SHA-256 describes response bytes prepared by the server and does not prove client receipt.';
COMMENT ON FUNCTION public.api_admin_list_incident_chat_download_events(integer, integer) IS
  'TOTP/AAL2-protected bounded reader for incident-chat download response telemetry. No object path, filename, signed URL, or attachment bytes are retained.';

COMMIT;
