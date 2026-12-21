BEGIN;

-- Acknowledgements are per notification and per registered FCM installation.
-- This lets the queue use FCM only when that particular device did not process
-- the primary Realtime event. Store a one-way token hash, never a raw FCM token.
CREATE TABLE IF NOT EXISTS public.notification_realtime_acknowledgements (
  notification_id bigint NOT NULL
    REFERENCES public.user_notifications(id) ON DELETE CASCADE,
  profile_id bigint NOT NULL
    REFERENCES public.profiles(id) ON DELETE CASCADE,
  token_hash text NOT NULL
    CHECK (token_hash ~ '^[0-9a-f]{64}$'),
  acknowledged_at timestamptz NOT NULL DEFAULT statement_timestamp(),
  PRIMARY KEY (notification_id, token_hash)
);

DROP TRIGGER IF EXISTS tacresq_active_account_write_guard
  ON public.notification_realtime_acknowledgements;
CREATE TRIGGER tacresq_active_account_write_guard
  BEFORE INSERT OR UPDATE OR DELETE ON public.notification_realtime_acknowledgements
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_reject_suspended_account_write();

CREATE INDEX IF NOT EXISTS notification_realtime_ack_profile_idx
  ON public.notification_realtime_acknowledgements (profile_id, acknowledged_at DESC);

ALTER TABLE public.notification_realtime_acknowledgements ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.notification_realtime_acknowledgements
  FROM PUBLIC, anon, authenticated;

-- Keep pgcrypto schema placement portable without adding public/extensions to
-- a SECURITY DEFINER search_path. The helper is private and invoker-only;
-- callers below execute it under their own SECURITY DEFINER owner.
CREATE OR REPLACE FUNCTION private.tacresq_fcm_token_sha256(p_token text)
RETURNS text
LANGUAGE plpgsql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_digest bytea;
BEGIN
  IF p_token IS NULL OR length(p_token) < 20 OR length(p_token) > 4096 THEN
    RETURN NULL;
  END IF;

  IF pg_catalog.to_regprocedure('extensions.digest(bytea,text)') IS NOT NULL THEN
    EXECUTE 'SELECT extensions.digest($1, $2)'
      INTO v_digest
      USING pg_catalog.convert_to(p_token, 'UTF8'), 'sha256';
  ELSIF pg_catalog.to_regprocedure('public.digest(bytea,text)') IS NOT NULL THEN
    EXECUTE 'SELECT public.digest($1, $2)'
      INTO v_digest
      USING pg_catalog.convert_to(p_token, 'UTF8'), 'sha256';
  ELSE
    RETURN NULL;
  END IF;

  RETURN pg_catalog.encode(v_digest, 'hex');
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_fcm_token_sha256(text)
  FROM PUBLIC, anon, authenticated, service_role;

-- The authenticated client may acknowledge only its own durable notification
-- and only for an FCM token already registered to that same profile.
CREATE OR REPLACE FUNCTION public.api_ack_notification_realtime(
  p_notification_id bigint,
  p_token text
)
RETURNS boolean
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_uid uuid := auth.uid();
  v_profile_id bigint;
  v_token_hash text;
BEGIN
  IF v_auth_uid IS NULL
     OR p_notification_id IS NULL
     OR p_notification_id < 1
     OR p_token IS NULL
     OR length(p_token) < 20
     OR length(p_token) > 4096 THEN
    RETURN false;
  END IF;

  SELECT p.id
    INTO v_profile_id
    FROM public.profiles AS p
   WHERE p.auth_user_id = v_auth_uid
     AND p.account_status = 'active'
     AND (
       p.role = 'dispatcher'
       OR (
         p.role IN ('responder', 'driver')
         AND p.duty_status IS NOT NULL
         AND p.duty_status <> 'off_duty'
       )
     );

  IF v_profile_id IS NULL THEN
    RETURN false;
  END IF;

  IF NOT EXISTS (
    SELECT 1
      FROM public.user_notifications AS n
     WHERE n.id = p_notification_id
       AND n.recipient_user_id = v_profile_id
  ) THEN
    RETURN false;
  END IF;

  IF NOT EXISTS (
    SELECT 1
      FROM public.fcm_tokens AS t
     WHERE t.profile_id = v_profile_id
       AND t.token = p_token
  ) THEN
    RETURN false;
  END IF;

  v_token_hash := private.tacresq_fcm_token_sha256(p_token);
  IF v_token_hash IS NULL THEN
    RETURN false;
  END IF;

  INSERT INTO public.notification_realtime_acknowledgements (
    notification_id, profile_id, token_hash, acknowledged_at
  )
  VALUES (
    p_notification_id, v_profile_id, v_token_hash, statement_timestamp()
  )
  ON CONFLICT (notification_id, token_hash)
  DO UPDATE SET
    profile_id = EXCLUDED.profile_id,
    acknowledged_at = EXCLUDED.acknowledged_at;

  RETURN true;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_ack_notification_realtime(bigint, text)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_ack_notification_realtime(bigint, text)
  TO authenticated;

-- The existing queue remains the only FCM sender contract. It waits briefly
-- for the Realtime app acknowledgement, then claims only devices without one.
-- The per-device filter is important: another device's Realtime receipt must
-- not suppress fallback to this installation.
CREATE OR REPLACE FUNCTION public.api_claim_fcm_delivery_batch(
  p_limit integer DEFAULT 50,
  p_lease_seconds integer DEFAULT 600
)
RETURNS TABLE (
  attempt_id bigint,
  notification_id bigint,
  profile_id bigint,
  token text,
  incident_id bigint,
  event_type text,
  attempt_count integer
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  IF p_limit IS NULL OR p_limit < 1 OR p_limit > 50 THEN
    RAISE EXCEPTION 'FCM delivery batch limit must be between 1 and 50'
      USING ERRCODE = '22023';
  END IF;

  IF p_lease_seconds IS NULL OR p_lease_seconds < 60 OR p_lease_seconds > 1800 THEN
    RAISE EXCEPTION 'FCM delivery lease must be between 60 and 1800 seconds'
      USING ERRCODE = '22023';
  END IF;

  RETURN QUERY
  WITH candidates AS MATERIALIZED (
    SELECT n.id AS notification_id, n.recipient_user_id AS profile_id, t.token
    FROM public.user_notifications AS n
    JOIN public.profiles AS recipient_profile
      ON recipient_profile.id = n.recipient_user_id
     AND recipient_profile.account_status = 'active'
    JOIN public.fcm_tokens AS t
      ON t.profile_id = recipient_profile.id
    WHERE n.read_at IS NULL
      AND (
        NOT (
          (n.event_type = 'incident_assigned'
            AND recipient_profile.role IN ('responder', 'driver'))
          OR
          (n.event_type = 'incident_request_created'
            AND recipient_profile.role = 'dispatcher')
        )
        OR n.created_at <= statement_timestamp() - interval '20 seconds'
      )
      AND NOT EXISTS (
        SELECT 1
          FROM public.notification_realtime_acknowledgements AS realtime_ack
         WHERE realtime_ack.notification_id = n.id
           AND realtime_ack.token_hash = private.tacresq_fcm_token_sha256(t.token)
      )
      AND NOT EXISTS (
        SELECT 1 FROM public.fcm_delivery_attempts AS existing
        WHERE existing.notification_id = n.id
          AND existing.token = t.token
          AND (
            existing.status IN ('sent', 'invalid_token', 'permanent_failure')
            OR (existing.status = 'claimed' AND (
              existing.attempt_count >= 8
              OR existing.attempted_at > statement_timestamp() - make_interval(secs => p_lease_seconds)
            ))
            OR (existing.status = 'failed' AND (
              existing.attempt_count >= 8
              OR existing.next_attempt_at > statement_timestamp()
            ))
          )
      )
    ORDER BY n.id ASC, t.id ASC
    LIMIT p_limit
  ),
  claimed AS (
    INSERT INTO public.fcm_delivery_attempts AS existing (
      notification_id, profile_id, token, status, attempted_at,
      updated_at, attempt_count, next_attempt_at
    )
    SELECT candidates.notification_id, candidates.profile_id, candidates.token,
      'claimed', statement_timestamp(), statement_timestamp(), 1, statement_timestamp()
    FROM candidates
    ON CONFLICT ON CONSTRAINT fcm_delivery_attempts_notification_id_token_key DO UPDATE
      SET status = 'claimed', attempted_at = statement_timestamp(),
          updated_at = statement_timestamp(),
          attempt_count = existing.attempt_count + 1,
          next_attempt_at = statement_timestamp()
      WHERE (
        (existing.status = 'failed' AND existing.attempt_count < 8
          AND existing.next_attempt_at <= statement_timestamp())
        OR (existing.status = 'claimed' AND existing.attempt_count < 8
          AND existing.attempted_at <= statement_timestamp() - make_interval(secs => p_lease_seconds))
      )
    RETURNING existing.id, existing.notification_id, existing.profile_id,
      existing.token, existing.attempt_count
  )
  SELECT claimed.id, claimed.notification_id, claimed.profile_id,
    claimed.token, n.incident_id, n.event_type, claimed.attempt_count
  FROM claimed
  JOIN public.user_notifications AS n ON n.id = claimed.notification_id
  ORDER BY claimed.notification_id ASC, claimed.profile_id ASC;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_claim_fcm_delivery_batch(integer, integer)
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.api_claim_fcm_delivery_batch(integer, integer)
  TO service_role;

COMMIT;
