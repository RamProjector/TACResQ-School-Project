BEGIN;

-- Device-security rows already carry the signed Auth session ID at the trusted
-- verifier boundary. Expose that existing attribution key to the protected
-- Admin reader so the alert can open the same session's investigation feed.
-- This is historical attribution, not proof that the session is currently live.
CREATE OR REPLACE FUNCTION public.device_security_admin_list_events(
  p_device_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 50,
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
  PERFORM private.tacresq_require_bound_device_session();

  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100
     OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid device event history page' USING ERRCODE = '22023';
  END IF;

  SELECT count(*) INTO v_total
  FROM public.device_security_events e
  WHERE p_device_id IS NULL OR e.device_id = p_device_id;

  SELECT coalesce(jsonb_agg(item ORDER BY occurred_at DESC, event_id DESC), '[]'::jsonb)
  INTO v_events
  FROM (
    SELECT jsonb_build_object(
      'event_id', e.id,
      'device_id', e.device_id,
      'profile_id', e.profile_id,
      'account_name', p.name,
      'account_email', p.email,
      'event_type', e.event_type,
      'severity', e.severity,
      'occurred_at', e.created_at,
      'reason', CASE
        WHEN e.event_type IN ('device_revoked', 'session_revoked', 'suspicious_activity')
        THEN left(coalesce(e.details ->> 'reason', ''), 500)
        ELSE NULL
      END,
      'source', left(coalesce(e.details ->> 'source', 'verifier'), 80),
      'auth_sessions_terminated',
        CASE WHEN e.details ->> 'auth_sessions_terminated' = 'true' THEN true ELSE false END,
      'trace_id',
        CASE WHEN e.trace_id ~ '^[0-9a-f]{32}$' THEN e.trace_id ELSE NULL END,
      'auth_session_id',
        CASE WHEN e.auth_session_id IS NOT NULL THEN e.auth_session_id ELSE NULL END
    ) AS item,
    e.created_at AS occurred_at,
    e.id AS event_id
    FROM public.device_security_events e
    LEFT JOIN public.profiles p ON p.id = e.profile_id
    WHERE p_device_id IS NULL OR e.device_id = p_device_id
    ORDER BY e.created_at DESC, e.id DESC
    LIMIT p_limit OFFSET p_offset
  ) q;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'observed_at', statement_timestamp()
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.device_security_admin_list_events(uuid, integer, integer)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.device_security_admin_list_events(uuid, integer, integer)
  TO authenticated;

COMMENT ON FUNCTION public.device_security_admin_list_events(uuid, integer, integer) IS
  'AAL2/TOTP and bound-device protected Admin reader. Returns minimized metadata, validated W3C trace ID, and historical signed Auth session ID for cross-feed investigation; neither correlation key is authorization.';

-- Admin-created device events (for example, device revocation) are written
-- through SECURITY DEFINER RPCs and historically omitted auth_session_id.
-- Stamp the verified PostgREST Auth session when the writer did not already
-- supply one. The Edge verifier's direct-Postgres path passes its verified
-- session explicitly and is preserved by COALESCE.
CREATE OR REPLACE FUNCTION private.tacresq_current_auth_session_id()
RETURNS uuid
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_claims jsonb;
  v_user_id text;
  v_session_id text;
  v_user_uuid uuid;
  v_session_uuid uuid;
BEGIN
  v_claims := nullif(current_setting('request.jwt.claims', true), '')::jsonb;
  v_user_id := v_claims ->> 'sub';
  v_session_id := v_claims ->> 'session_id';
  IF v_user_id IS NULL OR v_session_id IS NULL
     OR v_user_id !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
     OR v_session_id !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    RETURN NULL;
  END IF;
  v_user_uuid := v_user_id::uuid;
  v_session_uuid := v_session_id::uuid;
  IF v_user_uuid = '00000000-0000-0000-0000-000000000000'::uuid
     OR v_session_uuid = '00000000-0000-0000-0000-000000000000'::uuid THEN
    RETURN NULL;
  END IF;
  PERFORM 1
    FROM auth.sessions AS s
   WHERE s.id = v_session_uuid
     AND s.user_id = v_user_uuid
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp());
  IF NOT FOUND THEN
    RETURN NULL;
  END IF;
  RETURN v_session_uuid;
EXCEPTION WHEN OTHERS THEN
  -- Missing/malformed request context is not allowed to break event writes.
  RETURN NULL;
END;
$function$;

CREATE OR REPLACE FUNCTION private.tacresq_stamp_device_security_session_id()
RETURNS trigger
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  IF NEW.auth_session_id IS NULL THEN
    NEW.auth_session_id := private.tacresq_current_auth_session_id();
  END IF;
  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_current_auth_session_id()
  FROM PUBLIC, anon, authenticated, service_role, tacresq_device_verifier;
REVOKE ALL ON FUNCTION private.tacresq_stamp_device_security_session_id()
  FROM PUBLIC, anon, authenticated, service_role, tacresq_device_verifier;

DROP TRIGGER IF EXISTS tacresq_stamp_device_security_session_id
  ON public.device_security_events;
CREATE TRIGGER tacresq_stamp_device_security_session_id
  BEFORE INSERT ON public.device_security_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_stamp_device_security_session_id();

COMMENT ON FUNCTION private.tacresq_current_auth_session_id() IS
  'Returns only a live session_id from the verified PostgREST JWT claims after matching it to the provider-owned Auth session row; malformed or absent context returns NULL.';
COMMENT ON FUNCTION private.tacresq_stamp_device_security_session_id() IS
  'Stamps the verified actor Auth session on device-security events when the trusted writer has not already supplied it; historical attribution only, never authorization.';

COMMIT;

     OR v_session_id !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}
    RETURN NULL;
  END IF;
  v_user_uuid := v_user_id::uuid;
  v_session_uuid := v_session_id::uuid;
  IF v_user_uuid = '00000000-0000-0000-0000-000000000000'::uuid
     OR v_session_uuid = '00000000-0000-0000-0000-000000000000'::uuid THEN
    RETURN NULL;
  END IF;
  PERFORM 1
    FROM auth.sessions AS s
   WHERE s.id = v_session_uuid
     AND s.user_id = v_user_uuid
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp());
  IF NOT FOUND THEN
    RETURN NULL;
  END IF;
  RETURN v_session_uuid;
EXCEPTION WHEN OTHERS THEN
  -- Missing/malformed request context is not allowed to break event writes.
  RETURN NULL;
END;
$function$;

CREATE OR REPLACE FUNCTION private.tacresq_stamp_device_security_session_id()
RETURNS trigger
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  IF NEW.auth_session_id IS NULL THEN
    NEW.auth_session_id := private.tacresq_current_auth_session_id();
  END IF;
  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_current_auth_session_id()
  FROM PUBLIC, anon, authenticated, service_role, tacresq_device_verifier;
REVOKE ALL ON FUNCTION private.tacresq_stamp_device_security_session_id()
  FROM PUBLIC, anon, authenticated, service_role, tacresq_device_verifier;

DROP TRIGGER IF EXISTS tacresq_stamp_device_security_session_id
  ON public.device_security_events;
CREATE TRIGGER tacresq_stamp_device_security_session_id
  BEFORE INSERT ON public.device_security_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_stamp_device_security_session_id();

COMMENT ON FUNCTION private.tacresq_current_auth_session_id() IS
  'Returns only a live session_id from the verified PostgREST JWT claims after matching it to the provider-owned Auth session row; malformed or absent context returns NULL.';
COMMENT ON FUNCTION private.tacresq_stamp_device_security_session_id() IS
  'Stamps the verified actor Auth session on device-security events when the trusted writer has not already supplied it; historical attribution only, never authorization.';

COMMIT;
 THEN
    RETURN NULL;
  END IF;
  v_user_uuid := v_user_id::uuid;
  v_session_uuid := v_session_id::uuid;
  IF v_user_uuid = '00000000-0000-0000-0000-000000000000'::uuid
     OR v_session_uuid = '00000000-0000-0000-0000-000000000000'::uuid THEN
    RETURN NULL;
  END IF;
  PERFORM 1
    FROM auth.sessions AS s
   WHERE s.id = v_session_uuid
     AND s.user_id = v_user_uuid
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp());
  IF NOT FOUND THEN
    RETURN NULL;
  END IF;
  RETURN v_session_uuid;
EXCEPTION WHEN OTHERS THEN
  -- Missing/malformed request context is not allowed to break event writes.
  RETURN NULL;
END;
$function$;

CREATE OR REPLACE FUNCTION private.tacresq_stamp_device_security_session_id()
RETURNS trigger
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  IF NEW.auth_session_id IS NULL THEN
    NEW.auth_session_id := private.tacresq_current_auth_session_id();
  END IF;
  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_current_auth_session_id()
  FROM PUBLIC, anon, authenticated, service_role, tacresq_device_verifier;
REVOKE ALL ON FUNCTION private.tacresq_stamp_device_security_session_id()
  FROM PUBLIC, anon, authenticated, service_role, tacresq_device_verifier;

DROP TRIGGER IF EXISTS tacresq_stamp_device_security_session_id
  ON public.device_security_events;
CREATE TRIGGER tacresq_stamp_device_security_session_id
  BEFORE INSERT ON public.device_security_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_stamp_device_security_session_id();

COMMENT ON FUNCTION private.tacresq_current_auth_session_id() IS
  'Returns only a live session_id from the verified PostgREST JWT claims after matching it to the provider-owned Auth session row; malformed or absent context returns NULL.';
COMMENT ON FUNCTION private.tacresq_stamp_device_security_session_id() IS
  'Stamps the verified actor Auth session on device-security events when the trusted writer has not already supplied it; historical attribution only, never authorization.';

COMMIT;
