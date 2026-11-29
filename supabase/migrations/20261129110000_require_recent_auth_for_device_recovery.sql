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
  v_auth_time_text text;
  v_auth_time bigint;
  v_now bigint;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  v_auth_time_text := auth.jwt() ->> 'auth_time';
  IF v_auth_time_text IS NULL OR v_auth_time_text !~ '^[0-9]{1,12}$' THEN
    RAISE EXCEPTION 'Recent authentication required' USING ERRCODE = '42501';
  END IF;

  v_auth_time := v_auth_time_text::bigint;
  v_now := floor(extract(epoch FROM clock_timestamp()))::bigint;
  IF v_auth_time > v_now + 30 OR v_auth_time < v_now - 300 THEN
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
  'Requires a verified JWT auth_time within the previous five minutes (with 30 seconds of clock skew) for destructive device self-service actions.';
COMMENT ON FUNCTION public.device_security_my_revoke_device(uuid, text) IS
  'Owner-only device revocation with a five-minute recent-authentication requirement; preserves the underlying ownership, audit, and session-binding checks.';
COMMENT ON FUNCTION public.device_security_revoke_all_my_devices(text) IS
  'Lost-device recovery with a five-minute recent-authentication requirement; revokes registry bindings but does not terminate Supabase Auth sessions or block SOS.';

COMMIT;
