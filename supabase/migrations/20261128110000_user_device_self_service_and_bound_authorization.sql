BEGIN;

-- Treat Auth sessions whose provider-side not_after has elapsed as stale,
-- even if an old access JWT is still cryptographically valid.
CREATE OR REPLACE FUNCTION private.tacresq_current_auth_session_valid()
RETURNS boolean
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_user_id uuid;
  v_session_id_text text;
  v_session_id uuid;
BEGIN
  v_auth_user_id := auth.uid();
  IF v_auth_user_id IS NULL THEN
    RETURN false;
  END IF;
  v_session_id_text := auth.jwt() ->> 'session_id';
  IF v_session_id_text IS NULL
     OR v_session_id_text !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
     OR lower(v_session_id_text) = '00000000-0000-0000-0000-000000000000' THEN
    RETURN false;
  END IF;
  v_session_id := v_session_id_text::uuid;
  PERFORM 1
    FROM auth.sessions AS s
   WHERE s.id = v_session_id
     AND s.user_id = v_auth_user_id
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp())
   FOR SHARE;
  RETURN FOUND;
END;
$function$;

CREATE OR REPLACE FUNCTION private.tacresq_require_bound_device_session()
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog
AS $function$
DECLARE
  v_uid uuid := auth.uid();
  v_session_text text := auth.jwt() ->> 'session_id';
  v_profile_id bigint;
  v_device_id uuid;
  v_device_status text;
  v_device_revoked_at timestamptz;
  v_binding_revoked_at timestamptz;
  v_binding_expires_at timestamptz;
  v_auth_not_after timestamptz;
BEGIN
  IF v_uid IS NULL OR v_session_text IS NULL
     OR v_session_text !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$' THEN
    RETURN;
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=v_uid AND p.account_status='active';
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  SELECT ds.device_id INTO v_device_id FROM public.device_sessions ds
   WHERE ds.auth_session_id=v_session_text::uuid AND ds.profile_id=v_profile_id;
  IF NOT FOUND THEN RETURN; END IF;
  SELECT d.trust_status,d.revoked_at INTO v_device_status,v_device_revoked_at
    FROM public.user_devices d WHERE d.id=v_device_id AND d.profile_id=v_profile_id FOR SHARE;
  IF NOT FOUND OR v_device_status<>'active' OR v_device_revoked_at IS NOT NULL THEN
    RAISE EXCEPTION 'This device registration is no longer authorized' USING ERRCODE='42501';
  END IF;
  SELECT ds.revoked_at,ds.expires_at INTO v_binding_revoked_at,v_binding_expires_at
    FROM public.device_sessions ds WHERE ds.auth_session_id=v_session_text::uuid
      AND ds.profile_id=v_profile_id AND ds.device_id=v_device_id FOR SHARE;
  IF NOT FOUND OR v_binding_revoked_at IS NOT NULL
     OR (v_binding_expires_at IS NOT NULL AND v_binding_expires_at<=clock_timestamp()) THEN
    RAISE EXCEPTION 'This device session binding is revoked or expired' USING ERRCODE='42501';
  END IF;
  SELECT s.not_after INTO v_auth_not_after FROM auth.sessions s
   WHERE s.id=v_session_text::uuid AND s.user_id=v_uid FOR SHARE;
  IF NOT FOUND OR (v_auth_not_after IS NOT NULL AND v_auth_not_after<=clock_timestamp()) THEN
    RAISE EXCEPTION 'The Auth session is no longer active' USING ERRCODE='42501';
  END IF;
END;
$function$;
REVOKE ALL ON FUNCTION private.tacresq_require_bound_device_session() FROM PUBLIC,anon,authenticated,service_role;

-- All privileged Admin RPCs that reuse the shared MFA helper now also reject
-- revoked, expired, or stale device-bound Admin sessions. Legacy unbound
-- Admin sessions remain compatible while enrollment is intentionally dormant.
CREATE OR REPLACE FUNCTION private.tacresq_require_admin_mfa()
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
BEGIN
  IF auth.uid() IS NULL
     OR (auth.jwt()->>'aal') IS DISTINCT FROM 'aal2'
     OR NOT EXISTS (
       SELECT 1 FROM jsonb_array_elements(coalesce(auth.jwt()->'amr','[]'::jsonb)) AS method
       WHERE CASE jsonb_typeof(method)
         WHEN 'object' THEN method->>'method'
         WHEN 'string' THEN method #>> '{}'
         ELSE NULL
       END='totp'
     ) THEN
    RAISE EXCEPTION 'Administrator TOTP verification required' USING ERRCODE='42501';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active administrator session required' USING ERRCODE='42501';
  END IF;
  PERFORM 1 FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.role='admin' AND p.account_status='active'
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active administrator access required' USING ERRCODE='42501';
  END IF;
  PERFORM private.tacresq_require_bound_device_session();
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_my_list_devices(p_limit integer DEFAULT 25,p_offset integer DEFAULT 0)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_devices jsonb; v_total bigint;
BEGIN
  IF auth.uid() IS NULL THEN RAISE EXCEPTION 'Authentication required' USING ERRCODE='42501'; END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 50 OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid device inventory page' USING ERRCODE='22023';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.account_status='active';
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  SELECT count(*) INTO v_total FROM public.user_devices d WHERE d.profile_id=v_profile_id;
  SELECT coalesce(jsonb_agg(x.item ORDER BY x.registered_at DESC),'[]'::jsonb) INTO v_devices
  FROM (
    SELECT d.registered_at,jsonb_build_object(
      'device_id',d.id,'device_name',d.device_name,'platform',d.platform,
      'device_model',d.device_model,'app_version',d.app_version,'trust_status',d.trust_status,
      'registered_at',d.registered_at,'last_seen_at',d.last_seen_at,
      'last_verified_at',d.last_verified_at,'revoked_at',d.revoked_at,
      'revoked_reason',d.revoked_reason,
      'active_session_bindings',(SELECT count(*) FROM public.device_sessions ds
        WHERE ds.device_id=d.id AND ds.profile_id=v_profile_id AND ds.revoked_at IS NULL
          AND (ds.expires_at IS NULL OR ds.expires_at>clock_timestamp())),
      'last_security_event_at',(SELECT max(e.created_at) FROM public.device_security_events e
        WHERE e.device_id=d.id AND e.profile_id=v_profile_id)
    ) AS item
    FROM public.user_devices d WHERE d.profile_id=v_profile_id
    ORDER BY d.registered_at DESC,d.id LIMIT p_limit OFFSET p_offset
  ) x;
  RETURN jsonb_build_object('devices',v_devices,'total_count',v_total,
    'observed_at',statement_timestamp(),'source','owned_device_registry');
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_my_list_events(p_device_id uuid,p_limit integer DEFAULT 25,p_offset integer DEFAULT 0)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_events jsonb; v_total bigint;
BEGIN
  IF auth.uid() IS NULL OR p_device_id IS NULL THEN RAISE EXCEPTION 'Authentication and device are required' USING ERRCODE='42501'; END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 50 OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid event history page' USING ERRCODE='22023';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.account_status='active';
  IF v_profile_id IS NULL OR NOT EXISTS(SELECT 1 FROM public.user_devices d WHERE d.id=p_device_id AND d.profile_id=v_profile_id) THEN
    RAISE EXCEPTION 'Owned device required' USING ERRCODE='42501';
  END IF;
  SELECT count(*) INTO v_total FROM public.device_security_events e WHERE e.profile_id=v_profile_id AND e.device_id=p_device_id;
  SELECT coalesce(jsonb_agg(jsonb_build_object(
    'event_type',e.event_type,'severity',e.severity,'created_at',e.created_at,
    'reason',CASE WHEN e.event_type IN ('device_revoked','session_revoked') THEN left(coalesce(e.details->>'reason',''),500) ELSE NULL END
  ) ORDER BY e.created_at DESC),'[]'::jsonb) INTO v_events
  FROM (SELECT e.* FROM public.device_security_events e
    WHERE e.profile_id=v_profile_id AND e.device_id=p_device_id
    ORDER BY e.created_at DESC,e.id DESC LIMIT p_limit OFFSET p_offset) e;
  RETURN jsonb_build_object('events',v_events,'total_count',v_total,'source','owned_device_events');
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_my_revoke_device(p_device_id uuid,p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_status text; v_now timestamptz; v_count integer;
BEGIN
  IF auth.uid() IS NULL OR p_device_id IS NULL OR p_reason IS NULL
     OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A device and a reason between 10 and 500 characters are required' USING ERRCODE='22023';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p WHERE p.auth_user_id=auth.uid() AND p.account_status='active';
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  SELECT d.trust_status INTO v_status FROM public.user_devices d
   WHERE d.id=p_device_id AND d.profile_id=v_profile_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Owned device not found' USING ERRCODE='42501'; END IF;
  IF v_status='revoked' THEN RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked',
    'already_revoked',true,'auth_sessions_terminated',false); END IF;
  v_now:=clock_timestamp();
  UPDATE public.user_devices SET trust_status='revoked',revoked_at=v_now,revoked_by=v_profile_id,revoked_reason=btrim(p_reason)
   WHERE id=p_device_id AND profile_id=v_profile_id;
  UPDATE public.device_sessions SET revoked_at=v_now,revoked_by=v_profile_id,revoke_reason=btrim(p_reason)
   WHERE device_id=p_device_id AND profile_id=v_profile_id AND revoked_at IS NULL;
  GET DIAGNOSTICS v_count=ROW_COUNT;
  INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
  VALUES(v_profile_id,p_device_id,'device_revoked','warning',jsonb_build_object(
    'actor_profile_id',v_profile_id,'reason',btrim(p_reason),'revoked_session_bindings',v_count,
    'auth_sessions_terminated',false,'source','self_service'));
  RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked','already_revoked',false,
    'revoked_session_bindings',v_count,'auth_sessions_terminated',false,'revoked_at',v_now);
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_revoke_all_my_devices(p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_now timestamptz; v_devices integer; v_bindings integer;
BEGIN
  IF auth.uid() IS NULL OR p_reason IS NULL OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A recovery reason between 10 and 500 characters is required' USING ERRCODE='22023';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.account_status='active' FOR SHARE;
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  v_now:=clock_timestamp();
  WITH targets AS MATERIALIZED (
    SELECT d.id FROM public.user_devices d WHERE d.profile_id=v_profile_id AND d.trust_status<>'revoked'
    ORDER BY d.id FOR UPDATE
  ), changed AS (
    UPDATE public.user_devices d SET trust_status='revoked',revoked_at=v_now,revoked_by=v_profile_id,revoked_reason=btrim(p_reason)
    FROM targets t WHERE d.id=t.id RETURNING d.id
  ), bindings AS (
    UPDATE public.device_sessions ds SET revoked_at=v_now,revoked_by=v_profile_id,revoke_reason=btrim(p_reason)
    FROM changed c WHERE ds.device_id=c.id AND ds.profile_id=v_profile_id AND ds.revoked_at IS NULL RETURNING ds.id
  ), events AS (
    INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
    SELECT v_profile_id,c.id,'device_revoked','high',jsonb_build_object(
      'actor_profile_id',v_profile_id,'reason',btrim(p_reason),'source','lost_device_recovery',
      'auth_sessions_terminated',false) FROM changed c RETURNING id
  )
  SELECT (SELECT count(*) FROM changed),(SELECT count(*) FROM bindings) INTO v_devices,v_bindings;
  INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
  VALUES(v_profile_id,NULL,'suspicious_activity','warning',jsonb_build_object(
    'reason',btrim(p_reason),'source','lost_device_recovery','revoked_devices',v_devices,
    'revoked_session_bindings',v_bindings,'auth_sessions_terminated',false,'emergency_access_preserved',true));
  RETURN jsonb_build_object('revoked_devices',v_devices,'revoked_session_bindings',v_bindings,
    'auth_sessions_terminated',false,'emergency_access_preserved',true,'revoked_at',v_now);
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_admin_list_events(p_device_id uuid DEFAULT NULL,p_limit integer DEFAULT 50,p_offset integer DEFAULT 0)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_events jsonb; v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();
  PERFORM private.tacresq_require_bound_device_session();
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100 OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid device event history page' USING ERRCODE='22023';
  END IF;
  SELECT count(*) INTO v_total FROM public.device_security_events e WHERE p_device_id IS NULL OR e.device_id=p_device_id;
  SELECT coalesce(jsonb_agg(item ORDER BY occurred_at DESC),'[]'::jsonb) INTO v_events FROM (
    SELECT jsonb_build_object('event_id',e.id,'device_id',e.device_id,'profile_id',e.profile_id,
      'account_name',p.name,'account_email',p.email,'event_type',e.event_type,'severity',e.severity,
      'occurred_at',e.created_at,
      'reason',CASE WHEN e.event_type IN ('device_revoked','session_revoked','suspicious_activity')
        THEN left(coalesce(e.details->>'reason',''),500) ELSE NULL END,
      'source',left(coalesce(e.details->>'source','verifier'),80),
      'auth_sessions_terminated',CASE WHEN e.details->>'auth_sessions_terminated'='true' THEN true ELSE false END
    ) AS item,e.created_at AS occurred_at
    FROM public.device_security_events e LEFT JOIN public.profiles p ON p.id=e.profile_id
    WHERE p_device_id IS NULL OR e.device_id=p_device_id
    ORDER BY e.created_at DESC,e.id DESC LIMIT p_limit OFFSET p_offset
  ) q;
  RETURN jsonb_build_object('events',v_events,'total_count',v_total,'observed_at',statement_timestamp());
END;
$function$;

-- Admin revocation is a sensitive checkpoint: reject a stale/revoked device-
-- bound Admin session before allowing the registry mutation. Unbound legacy
-- sessions remain compatible while staged registration stays dormant.
CREATE OR REPLACE FUNCTION public.api_admin_revoke_device_binding(p_device_id uuid,p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_actor_profile_id bigint; v_target_profile_id bigint; v_status text; v_revoked_at timestamptz; v_revoked_sessions integer;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();
  PERFORM private.tacresq_require_bound_device_session();
  IF p_device_id IS NULL OR p_reason IS NULL OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A device and a reason between 10 and 500 characters are required' USING ERRCODE='22023';
  END IF;
  SELECT p.id INTO v_actor_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.role='admin' AND p.account_status='active';
  IF v_actor_profile_id IS NULL THEN RAISE EXCEPTION 'Active administrator required' USING ERRCODE='42501'; END IF;
  SELECT d.profile_id,d.trust_status INTO v_target_profile_id,v_status FROM public.user_devices d WHERE d.id=p_device_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Device not found' USING ERRCODE='P0002'; END IF;
  IF v_status='revoked' THEN RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked',
    'already_revoked',true,'revoked_session_bindings',0,'auth_sessions_terminated',false); END IF;
  v_revoked_at:=clock_timestamp();
  UPDATE public.user_devices SET trust_status='revoked',revoked_at=v_revoked_at,revoked_by=v_actor_profile_id,
    revoked_reason=btrim(p_reason) WHERE id=p_device_id;
  UPDATE public.device_sessions SET revoked_at=v_revoked_at,revoked_by=v_actor_profile_id,revoke_reason=btrim(p_reason)
   WHERE device_id=p_device_id AND revoked_at IS NULL;
  GET DIAGNOSTICS v_revoked_sessions=ROW_COUNT;
  INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
  VALUES(v_target_profile_id,p_device_id,'device_revoked','warning',jsonb_build_object(
    'actor_profile_id',v_actor_profile_id,'reason',btrim(p_reason),'revoked_session_bindings',v_revoked_sessions,
    'auth_sessions_terminated',false,'source','admin_device_security'));
  RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked','already_revoked',false,
    'revoked_session_bindings',v_revoked_sessions,'auth_sessions_terminated',false,'revoked_at',v_revoked_at);
END;
$function$;

REVOKE ALL ON FUNCTION public.device_security_my_list_devices(integer,integer) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_list_devices(integer,integer) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_my_list_events(uuid,integer,integer) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_list_events(uuid,integer,integer) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_my_revoke_device(uuid,text) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_revoke_device(uuid,text) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_revoke_all_my_devices(text) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_revoke_all_my_devices(text) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_admin_list_events(uuid,integer,integer) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_admin_list_events(uuid,integer,integer) TO authenticated;

COMMENT ON FUNCTION private.tacresq_require_bound_device_session() IS
  'Rejects expired, revoked, or stale device-bound Auth sessions at reviewed sensitive RPC checkpoints; unbound legacy sessions remain compatible.';
COMMENT ON FUNCTION public.device_security_revoke_all_my_devices(text) IS
  'Lost-device recovery revokes all owned device registrations and registry bindings; does not terminate Supabase Auth sessions and preserves emergency SOS access.';
COMMIT;

     OR lower(v_session_id_text) = '00000000-0000-0000-0000-000000000000' THEN
    RETURN false;
  END IF;
  v_session_id := v_session_id_text::uuid;
  PERFORM 1 FROM auth.sessions AS s
   WHERE s.id = v_session_id
     AND s.user_id = v_auth_user_id
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp())
   FOR SHARE;
  RETURN FOUND;
END;
$function$;

CREATE OR REPLACE FUNCTION private.tacresq_require_bound_device_session()
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog
AS $function$
DECLARE
  v_uid uuid := auth.uid();
  v_session_text text := auth.jwt() ->> 'session_id';
  v_profile_id bigint;
  v_device_id uuid;
  v_device_status text;
  v_device_revoked_at timestamptz;
  v_binding_revoked_at timestamptz;
  v_binding_expires_at timestamptz;
  v_auth_not_after timestamptz;
BEGIN
  IF v_uid IS NULL OR v_session_text IS NULL
     OR v_session_text !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$' THEN
    RETURN;
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=v_uid AND p.account_status='active';
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  SELECT ds.device_id INTO v_device_id FROM public.device_sessions ds
   WHERE ds.auth_session_id=v_session_text::uuid AND ds.profile_id=v_profile_id;
  IF NOT FOUND THEN RETURN; END IF;
  SELECT d.trust_status,d.revoked_at INTO v_device_status,v_device_revoked_at
    FROM public.user_devices d WHERE d.id=v_device_id AND d.profile_id=v_profile_id FOR SHARE;
  IF NOT FOUND OR v_device_status<>'active' OR v_device_revoked_at IS NOT NULL THEN
    RAISE EXCEPTION 'This device registration is no longer authorized' USING ERRCODE='42501';
  END IF;
  SELECT ds.revoked_at,ds.expires_at INTO v_binding_revoked_at,v_binding_expires_at
    FROM public.device_sessions ds WHERE ds.auth_session_id=v_session_text::uuid
      AND ds.profile_id=v_profile_id AND ds.device_id=v_device_id FOR SHARE;
  IF NOT FOUND OR v_binding_revoked_at IS NOT NULL
     OR (v_binding_expires_at IS NOT NULL AND v_binding_expires_at<=clock_timestamp()) THEN
    RAISE EXCEPTION 'This device session binding is revoked or expired' USING ERRCODE='42501';
  END IF;
  SELECT s.not_after INTO v_auth_not_after FROM auth.sessions s
   WHERE s.id=v_session_text::uuid AND s.user_id=v_uid FOR SHARE;
  IF NOT FOUND OR (v_auth_not_after IS NOT NULL AND v_auth_not_after<=clock_timestamp()) THEN
    RAISE EXCEPTION 'The Auth session is no longer active' USING ERRCODE='42501';
  END IF;
END;
$function$;
REVOKE ALL ON FUNCTION private.tacresq_require_bound_device_session() FROM PUBLIC,anon,authenticated,service_role;

-- All privileged Admin RPCs that reuse the shared MFA helper now also reject
-- revoked, expired, or stale device-bound Admin sessions. Legacy unbound
-- Admin sessions remain compatible while enrollment is intentionally dormant.
CREATE OR REPLACE FUNCTION private.tacresq_require_admin_mfa()
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
BEGIN
  IF auth.uid() IS NULL
     OR (auth.jwt()->>'aal') IS DISTINCT FROM 'aal2'
     OR NOT EXISTS (
       SELECT 1 FROM jsonb_array_elements(coalesce(auth.jwt()->'amr','[]'::jsonb)) AS method
       WHERE CASE jsonb_typeof(method)
         WHEN 'object' THEN method->>'method'
         WHEN 'string' THEN method #>> '{}'
         ELSE NULL
       END='totp'
     ) THEN
    RAISE EXCEPTION 'Administrator TOTP verification required' USING ERRCODE='42501';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active administrator session required' USING ERRCODE='42501';
  END IF;
  PERFORM 1 FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.role='admin' AND p.account_status='active'
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active administrator access required' USING ERRCODE='42501';
  END IF;
  PERFORM private.tacresq_require_bound_device_session();
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_my_list_devices(p_limit integer DEFAULT 25,p_offset integer DEFAULT 0)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_devices jsonb; v_total bigint;
BEGIN
  IF auth.uid() IS NULL THEN RAISE EXCEPTION 'Authentication required' USING ERRCODE='42501'; END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 50 OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid device inventory page' USING ERRCODE='22023';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.account_status='active';
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  SELECT count(*) INTO v_total FROM public.user_devices d WHERE d.profile_id=v_profile_id;
  SELECT coalesce(jsonb_agg(x.item ORDER BY x.registered_at DESC),'[]'::jsonb) INTO v_devices
  FROM (
    SELECT d.registered_at,jsonb_build_object(
      'device_id',d.id,'device_name',d.device_name,'platform',d.platform,
      'device_model',d.device_model,'app_version',d.app_version,'trust_status',d.trust_status,
      'registered_at',d.registered_at,'last_seen_at',d.last_seen_at,
      'last_verified_at',d.last_verified_at,'revoked_at',d.revoked_at,
      'revoked_reason',d.revoked_reason,
      'active_session_bindings',(SELECT count(*) FROM public.device_sessions ds
        WHERE ds.device_id=d.id AND ds.profile_id=v_profile_id AND ds.revoked_at IS NULL
          AND (ds.expires_at IS NULL OR ds.expires_at>clock_timestamp())),
      'last_security_event_at',(SELECT max(e.created_at) FROM public.device_security_events e
        WHERE e.device_id=d.id AND e.profile_id=v_profile_id)
    ) AS item
    FROM public.user_devices d WHERE d.profile_id=v_profile_id
    ORDER BY d.registered_at DESC,d.id LIMIT p_limit OFFSET p_offset
  ) x;
  RETURN jsonb_build_object('devices',v_devices,'total_count',v_total,
    'observed_at',statement_timestamp(),'source','owned_device_registry');
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_my_list_events(p_device_id uuid,p_limit integer DEFAULT 25,p_offset integer DEFAULT 0)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_events jsonb; v_total bigint;
BEGIN
  IF auth.uid() IS NULL OR p_device_id IS NULL THEN RAISE EXCEPTION 'Authentication and device are required' USING ERRCODE='42501'; END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 50 OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid event history page' USING ERRCODE='22023';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.account_status='active';
  IF v_profile_id IS NULL OR NOT EXISTS(SELECT 1 FROM public.user_devices d WHERE d.id=p_device_id AND d.profile_id=v_profile_id) THEN
    RAISE EXCEPTION 'Owned device required' USING ERRCODE='42501';
  END IF;
  SELECT count(*) INTO v_total FROM public.device_security_events e WHERE e.profile_id=v_profile_id AND e.device_id=p_device_id;
  SELECT coalesce(jsonb_agg(jsonb_build_object(
    'event_type',e.event_type,'severity',e.severity,'created_at',e.created_at,
    'reason',CASE WHEN e.event_type IN ('device_revoked','session_revoked') THEN left(coalesce(e.details->>'reason',''),500) ELSE NULL END
  ) ORDER BY e.created_at DESC),'[]'::jsonb) INTO v_events
  FROM (SELECT e.* FROM public.device_security_events e
    WHERE e.profile_id=v_profile_id AND e.device_id=p_device_id
    ORDER BY e.created_at DESC,e.id DESC LIMIT p_limit OFFSET p_offset) e;
  RETURN jsonb_build_object('events',v_events,'total_count',v_total,'source','owned_device_events');
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_my_revoke_device(p_device_id uuid,p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_status text; v_now timestamptz; v_count integer;
BEGIN
  IF auth.uid() IS NULL OR p_device_id IS NULL OR p_reason IS NULL
     OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A device and a reason between 10 and 500 characters are required' USING ERRCODE='22023';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p WHERE p.auth_user_id=auth.uid() AND p.account_status='active';
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  SELECT d.trust_status INTO v_status FROM public.user_devices d
   WHERE d.id=p_device_id AND d.profile_id=v_profile_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Owned device not found' USING ERRCODE='42501'; END IF;
  IF v_status='revoked' THEN RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked',
    'already_revoked',true,'auth_sessions_terminated',false); END IF;
  v_now:=clock_timestamp();
  UPDATE public.user_devices SET trust_status='revoked',revoked_at=v_now,revoked_by=v_profile_id,revoked_reason=btrim(p_reason)
   WHERE id=p_device_id AND profile_id=v_profile_id;
  UPDATE public.device_sessions SET revoked_at=v_now,revoked_by=v_profile_id,revoke_reason=btrim(p_reason)
   WHERE device_id=p_device_id AND profile_id=v_profile_id AND revoked_at IS NULL;
  GET DIAGNOSTICS v_count=ROW_COUNT;
  INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
  VALUES(v_profile_id,p_device_id,'device_revoked','warning',jsonb_build_object(
    'actor_profile_id',v_profile_id,'reason',btrim(p_reason),'revoked_session_bindings',v_count,
    'auth_sessions_terminated',false,'source','self_service'));
  RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked','already_revoked',false,
    'revoked_session_bindings',v_count,'auth_sessions_terminated',false,'revoked_at',v_now);
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_revoke_all_my_devices(p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_profile_id bigint; v_now timestamptz; v_devices integer; v_bindings integer;
BEGIN
  IF auth.uid() IS NULL OR p_reason IS NULL OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A recovery reason between 10 and 500 characters is required' USING ERRCODE='22023';
  END IF;
  IF NOT private.tacresq_current_auth_session_valid() THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE='42501';
  END IF;
  SELECT p.id INTO v_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.account_status='active' FOR SHARE;
  IF v_profile_id IS NULL THEN RAISE EXCEPTION 'Active account required' USING ERRCODE='42501'; END IF;
  v_now:=clock_timestamp();
  WITH targets AS MATERIALIZED (
    SELECT d.id FROM public.user_devices d WHERE d.profile_id=v_profile_id AND d.trust_status<>'revoked'
    ORDER BY d.id FOR UPDATE
  ), changed AS (
    UPDATE public.user_devices d SET trust_status='revoked',revoked_at=v_now,revoked_by=v_profile_id,revoked_reason=btrim(p_reason)
    FROM targets t WHERE d.id=t.id RETURNING d.id
  ), bindings AS (
    UPDATE public.device_sessions ds SET revoked_at=v_now,revoked_by=v_profile_id,revoke_reason=btrim(p_reason)
    FROM changed c WHERE ds.device_id=c.id AND ds.profile_id=v_profile_id AND ds.revoked_at IS NULL RETURNING ds.id
  ), events AS (
    INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
    SELECT v_profile_id,c.id,'device_revoked','high',jsonb_build_object(
      'actor_profile_id',v_profile_id,'reason',btrim(p_reason),'source','lost_device_recovery',
      'auth_sessions_terminated',false) FROM changed c RETURNING id
  )
  SELECT (SELECT count(*) FROM changed),(SELECT count(*) FROM bindings) INTO v_devices,v_bindings;
  INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
  VALUES(v_profile_id,NULL,'suspicious_activity','warning',jsonb_build_object(
    'reason',btrim(p_reason),'source','lost_device_recovery','revoked_devices',v_devices,
    'revoked_session_bindings',v_bindings,'auth_sessions_terminated',false,'emergency_access_preserved',true));
  RETURN jsonb_build_object('revoked_devices',v_devices,'revoked_session_bindings',v_bindings,
    'auth_sessions_terminated',false,'emergency_access_preserved',true,'revoked_at',v_now);
END;
$function$;

CREATE OR REPLACE FUNCTION public.device_security_admin_list_events(p_device_id uuid DEFAULT NULL,p_limit integer DEFAULT 50,p_offset integer DEFAULT 0)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_events jsonb; v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();
  PERFORM private.tacresq_require_bound_device_session();
  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100 OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 10000 THEN
    RAISE EXCEPTION 'Invalid device event history page' USING ERRCODE='22023';
  END IF;
  SELECT count(*) INTO v_total FROM public.device_security_events e WHERE p_device_id IS NULL OR e.device_id=p_device_id;
  SELECT coalesce(jsonb_agg(item ORDER BY occurred_at DESC),'[]'::jsonb) INTO v_events FROM (
    SELECT jsonb_build_object('event_id',e.id,'device_id',e.device_id,'profile_id',e.profile_id,
      'account_name',p.name,'account_email',p.email,'event_type',e.event_type,'severity',e.severity,
      'occurred_at',e.created_at,
      'reason',CASE WHEN e.event_type IN ('device_revoked','session_revoked','suspicious_activity')
        THEN left(coalesce(e.details->>'reason',''),500) ELSE NULL END,
      'source',left(coalesce(e.details->>'source','verifier'),80),
      'auth_sessions_terminated',CASE WHEN e.details->>'auth_sessions_terminated'='true' THEN true ELSE false END
    ) AS item,e.created_at AS occurred_at
    FROM public.device_security_events e LEFT JOIN public.profiles p ON p.id=e.profile_id
    WHERE p_device_id IS NULL OR e.device_id=p_device_id
    ORDER BY e.created_at DESC,e.id DESC LIMIT p_limit OFFSET p_offset
  ) q;
  RETURN jsonb_build_object('events',v_events,'total_count',v_total,'observed_at',statement_timestamp());
END;
$function$;

-- Admin revocation is a sensitive checkpoint: reject a stale/revoked device-
-- bound Admin session before allowing the registry mutation. Unbound legacy
-- sessions remain compatible while staged registration stays dormant.
CREATE OR REPLACE FUNCTION public.api_admin_revoke_device_binding(p_device_id uuid,p_reason text)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path=pg_catalog
AS $function$
DECLARE v_actor_profile_id bigint; v_target_profile_id bigint; v_status text; v_revoked_at timestamptz; v_revoked_sessions integer;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();
  PERFORM private.tacresq_require_bound_device_session();
  IF p_device_id IS NULL OR p_reason IS NULL OR char_length(btrim(p_reason)) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'A device and a reason between 10 and 500 characters are required' USING ERRCODE='22023';
  END IF;
  SELECT p.id INTO v_actor_profile_id FROM public.profiles p
   WHERE p.auth_user_id=auth.uid() AND p.role='admin' AND p.account_status='active';
  IF v_actor_profile_id IS NULL THEN RAISE EXCEPTION 'Active administrator required' USING ERRCODE='42501'; END IF;
  SELECT d.profile_id,d.trust_status INTO v_target_profile_id,v_status FROM public.user_devices d WHERE d.id=p_device_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Device not found' USING ERRCODE='P0002'; END IF;
  IF v_status='revoked' THEN RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked',
    'already_revoked',true,'revoked_session_bindings',0,'auth_sessions_terminated',false); END IF;
  v_revoked_at:=clock_timestamp();
  UPDATE public.user_devices SET trust_status='revoked',revoked_at=v_revoked_at,revoked_by=v_actor_profile_id,
    revoked_reason=btrim(p_reason) WHERE id=p_device_id;
  UPDATE public.device_sessions SET revoked_at=v_revoked_at,revoked_by=v_actor_profile_id,revoke_reason=btrim(p_reason)
   WHERE device_id=p_device_id AND revoked_at IS NULL;
  GET DIAGNOSTICS v_revoked_sessions=ROW_COUNT;
  INSERT INTO public.device_security_events(profile_id,device_id,event_type,severity,details)
  VALUES(v_target_profile_id,p_device_id,'device_revoked','warning',jsonb_build_object(
    'actor_profile_id',v_actor_profile_id,'reason',btrim(p_reason),'revoked_session_bindings',v_revoked_sessions,
    'auth_sessions_terminated',false,'source','admin_device_security'));
  RETURN jsonb_build_object('device_id',p_device_id,'trust_status','revoked','already_revoked',false,
    'revoked_session_bindings',v_revoked_sessions,'auth_sessions_terminated',false,'revoked_at',v_revoked_at);
END;
$function$;

REVOKE ALL ON FUNCTION public.device_security_my_list_devices(integer,integer) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_list_devices(integer,integer) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_my_list_events(uuid,integer,integer) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_list_events(uuid,integer,integer) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_my_revoke_device(uuid,text) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_my_revoke_device(uuid,text) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_revoke_all_my_devices(text) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_revoke_all_my_devices(text) TO authenticated;
REVOKE ALL ON FUNCTION public.device_security_admin_list_events(uuid,integer,integer) FROM PUBLIC,anon,service_role;
GRANT EXECUTE ON FUNCTION public.device_security_admin_list_events(uuid,integer,integer) TO authenticated;

COMMENT ON FUNCTION private.tacresq_require_bound_device_session() IS
  'Rejects expired, revoked, or stale device-bound Auth sessions at reviewed sensitive RPC checkpoints; unbound legacy sessions remain compatible.';
COMMENT ON FUNCTION public.device_security_revoke_all_my_devices(text) IS
  'Lost-device recovery revokes all owned device registrations and registry bindings; does not terminate Supabase Auth sessions and preserves emergency SOS access.';
COMMIT;
