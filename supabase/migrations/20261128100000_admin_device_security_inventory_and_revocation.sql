BEGIN;

-- AAL2/TOTP-protected Admin device inventory and registry-binding revocation.
-- This intentionally does not claim to terminate Supabase Auth sessions.
CREATE OR REPLACE FUNCTION public.api_admin_list_device_security(
  p_limit integer DEFAULT 25,
  p_offset integer DEFAULT 0,
  p_query text DEFAULT '',
  p_status text DEFAULT 'all'
)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE v_devices jsonb; v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 50
     OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000
     OR p_query IS NULL OR char_length(p_query) > 120
     OR p_status IS NULL OR p_status NOT IN ('all','active','restricted','revoked','pending') THEN
    RAISE EXCEPTION 'Invalid device inventory filters' USING ERRCODE = '22023';
  END IF;
  WITH filtered AS MATERIALIZED (
    SELECT d.id, d.profile_id, d.device_name, d.platform, d.device_model,
      d.app_version, d.key_algorithm, d.trust_status, d.registered_at,
      d.last_seen_at, d.last_verified_at, d.revoked_at, d.revoked_reason,
      p.name AS profile_name, p.email AS profile_email, p.role AS profile_role,
      (SELECT count(*) FROM public.device_sessions ds
        WHERE ds.device_id = d.id AND ds.revoked_at IS NULL) AS associated_session_records,
      (SELECT max(e.created_at) FROM public.device_security_events e
        WHERE e.device_id = d.id) AS last_security_event_at
    FROM public.user_devices d JOIN public.profiles p ON p.id = d.profile_id
    WHERE (p_status = 'all' OR d.trust_status = p_status)
      AND (p_query = '' OR d.device_name ILIKE '%' || p_query || '%'
        OR coalesce(d.device_model,'') ILIKE '%' || p_query || '%'
        OR coalesce(d.app_version,'') ILIKE '%' || p_query || '%'
        OR p.name ILIKE '%' || p_query || '%' OR p.email ILIKE '%' || p_query || '%'
        OR d.id::text = p_query)
  )
  SELECT (SELECT count(*) FROM filtered),
    coalesce((SELECT jsonb_agg(jsonb_build_object(
      'device_id', f.id, 'profile_id', f.profile_id,
      'account_name', f.profile_name, 'account_email', f.profile_email,
      'account_role', f.profile_role, 'device_name', f.device_name,
      'platform', f.platform, 'device_model', f.device_model,
      'app_version', f.app_version, 'key_algorithm', f.key_algorithm,
      'trust_status', f.trust_status, 'registered_at', f.registered_at,
      'last_seen_at', f.last_seen_at, 'last_verified_at', f.last_verified_at,
      'revoked_at', f.revoked_at, 'revoked_reason', f.revoked_reason,
      'associated_session_records', f.associated_session_records,
      'last_security_event_at', f.last_security_event_at
    ) ORDER BY f.registered_at DESC, f.id)
    FROM (SELECT * FROM filtered ORDER BY registered_at DESC, id LIMIT p_limit OFFSET p_offset) f), '[]'::jsonb)
  INTO v_total, v_devices;
  RETURN jsonb_build_object(
    'devices', v_devices, 'total_count', v_total,
    'observed_at', statement_timestamp(), 'source', 'device_registry',
    'session_semantics', 'Associated session counts are registry records only; they do not prove active Auth sessions and this reader does not terminate Supabase Auth sessions.'
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_admin_revoke_device_binding(p_device_id uuid, p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_actor_profile_id bigint; v_target_profile_id bigint; v_status text;
  v_revoked_at timestamptz; v_revoked_sessions integer;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();
  IF p_device_id IS NULL OR p_reason IS NULL
     OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A device and a reason between 10 and 500 characters are required'
      USING ERRCODE = '22023';
  END IF;
  SELECT p.id INTO v_actor_profile_id FROM public.profiles p
   WHERE p.auth_user_id = auth.uid() AND p.role = 'admin' AND p.account_status = 'active';
  IF v_actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Active administrator required' USING ERRCODE = '42501';
  END IF;
  SELECT d.profile_id, d.trust_status INTO v_target_profile_id, v_status
    FROM public.user_devices d WHERE d.id = p_device_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Device not found' USING ERRCODE = 'P0002'; END IF;
  IF v_status = 'revoked' THEN
    RETURN jsonb_build_object('device_id', p_device_id, 'trust_status', 'revoked',
      'already_revoked', true, 'revoked_session_bindings', 0, 'auth_sessions_terminated', false);
  END IF;
  v_revoked_at := clock_timestamp();
  UPDATE public.user_devices SET trust_status = 'revoked', revoked_at = v_revoked_at,
    revoked_by = v_actor_profile_id, revoked_reason = btrim(p_reason) WHERE id = p_device_id;
  UPDATE public.device_sessions SET revoked_at = v_revoked_at, revoked_by = v_actor_profile_id,
    revoke_reason = btrim(p_reason) WHERE device_id = p_device_id AND revoked_at IS NULL;
  GET DIAGNOSTICS v_revoked_sessions = ROW_COUNT;
  INSERT INTO public.device_security_events(profile_id, device_id, event_type, severity, details)
  VALUES (v_target_profile_id, p_device_id, 'device_revoked', 'warning',
    jsonb_build_object('actor_profile_id', v_actor_profile_id, 'reason', btrim(p_reason),
      'revoked_session_bindings', v_revoked_sessions, 'auth_sessions_terminated', false,
      'source', 'admin_device_security'));
  RETURN jsonb_build_object('device_id', p_device_id, 'trust_status', 'revoked',
    'already_revoked', false, 'revoked_session_bindings', v_revoked_sessions,
    'auth_sessions_terminated', false, 'revoked_at', v_revoked_at);
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_list_device_security(integer, integer, text, text)
  FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.api_admin_list_device_security(integer, integer, text, text)
  FROM service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_list_device_security(integer, integer, text, text)
  TO authenticated;
REVOKE ALL ON FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  FROM service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  TO authenticated;

COMMENT ON FUNCTION public.api_admin_list_device_security(integer, integer, text, text) IS
  'AAL2/TOTP-protected bounded Admin device inventory; omits public keys, Auth session IDs, and validity claims.';
COMMENT ON FUNCTION public.api_admin_revoke_device_binding(uuid, text) IS
  'AAL2/TOTP-protected reason-required registry-binding revocation; does not terminate Supabase Auth sessions.';
COMMIT;
