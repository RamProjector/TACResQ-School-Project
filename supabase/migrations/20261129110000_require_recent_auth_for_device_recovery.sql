BEGIN;

-- Destructive device-security self-service actions require a recent
-- authentication event. A valid long-lived session alone is insufficient.
CREATE OR REPLACE FUNCTION private.tacresq_require_recent_authentication()
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_session_id_text text;
  v_session_id uuid;
  v_created_at timestamptz;
  v_now timestamptz;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  -- Use the provider-owned session creation time rather than JWT iat. Token
  -- refreshes change iat but must never renew the five-minute reauth window.
  v_session_id_text := auth.jwt() ->> 'session_id';
  BEGIN
    v_session_id := v_session_id_text::uuid;
  EXCEPTION WHEN invalid_text_representation THEN
    RAISE EXCEPTION 'Recent authentication required' USING ERRCODE = '42501';
  END;

  v_now := clock_timestamp();
  SELECT s.created_at
    INTO v_created_at
    FROM auth.sessions AS s
   WHERE s.id = v_session_id
     AND s.user_id = auth.uid()
     AND (s.not_after IS NULL OR s.not_after > v_now)
   FOR SHARE;

  IF NOT FOUND
     OR v_created_at IS NULL
     OR v_created_at > v_now + interval '30 seconds'
     OR v_created_at < v_now - interval '5 minutes' THEN
    RAISE EXCEPTION 'Recent authentication required' USING ERRCODE = '42501';
  END IF;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_require_recent_authentication()
  FROM PUBLIC, anon, authenticated, service_role;

-- Move the existing, fully authorized state transitions behind private
-- wrappers. Their original ownership checks, row locks, audit writes, and
-- emergency-access guarantees remain unchanged.
ALTER FUNCTION public.device_security_my_revoke_device(uuid, text) SET SCHEMA private;
ALTER FUNCTION private.device_security_my_revoke_device(uuid, text)
  RENAME TO device_security_my_revoke_device_unchecked;
ALTER FUNCTION public.device_security_revoke_all_my_devices(text) SET SCHEMA private;
ALTER FUNCTION private.device_security_revoke_all_my_devices(text)
  RENAME TO device_security_revoke_all_my_devices_unchecked;

REVOKE ALL ON FUNCTION private.device_security_my_revoke_device_unchecked(uuid, text)
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON FUNCTION private.device_security_revoke_all_my_devices_unchecked(text)
  FROM PUBLIC, anon, authenticated, service_role;

CREATE FUNCTION public.device_security_my_revoke_device(p_device_id uuid, p_reason text)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  PERFORM private.tacresq_require_recent_authentication();
  RETURN private.device_security_my_revoke_device_unchecked(p_device_id, p_reason);
END;
$function$;

CREATE FUNCTION public.device_security_revoke_all_my_devices(p_reason text)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  PERFORM private.tacresq_require_recent_authentication();
  RETURN private.device_security_revoke_all_my_devices_unchecked(p_reason);
END;
$function$;

REVOKE ALL ON FUNCTION public.device_security_my_revoke_device(uuid, text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_revoke_device(uuid, text)
  TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_revoke_all_my_devices(text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.device_security_revoke_all_my_devices(text)
  TO authenticated;

COMMENT ON FUNCTION private.tacresq_require_recent_authentication() IS
  'Requires a verified JWT auth_time using the provider-owned auth.sessions.created_at for the JWT-bound session, within five minutes (with 30 seconds of clock skew), for destructive device self-service actions.';
COMMENT ON FUNCTION public.device_security_my_revoke_device(uuid, text) IS
  'Owner-only device revocation with a five-minute recent-authentication requirement; preserves the underlying ownership, audit, and session-binding checks.';
COMMENT ON FUNCTION public.device_security_revoke_all_my_devices(text) IS
  'Lost-device recovery with a five-minute recent-authentication requirement; revokes registry bindings but does not terminate Supabase Auth sessions or block SOS.';

COMMIT;
