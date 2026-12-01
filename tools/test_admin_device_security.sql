DO $admin_device_security_contract$
DECLARE definition text; public_execute boolean;
BEGIN
  IF to_regprocedure('public.api_admin_list_device_security(integer,integer,text,text)') IS NULL
     OR to_regprocedure('public.api_admin_revoke_device_binding(uuid,text)') IS NULL THEN
    RAISE EXCEPTION 'Admin device-security RPCs are missing';
  END IF;
  IF NOT has_function_privilege('authenticated','public.api_admin_list_device_security(integer,integer,text,text)','EXECUTE')
     OR NOT has_function_privilege('authenticated','public.api_admin_revoke_device_binding(uuid,text)','EXECUTE')
     OR has_function_privilege('anon','public.api_admin_list_device_security(integer,integer,text,text)','EXECUTE')
     OR has_function_privilege('anon','public.api_admin_revoke_device_binding(uuid,text)','EXECUTE')
     OR has_function_privilege('service_role','public.api_admin_list_device_security(integer,integer,text,text)','EXECUTE')
     OR has_function_privilege('service_role','public.api_admin_revoke_device_binding(uuid,text)','EXECUTE') THEN
    RAISE EXCEPTION 'Admin device-security RPC grants are incorrect';
  END IF;
  SELECT EXISTS (
    SELECT 1 FROM pg_proc p
    CROSS JOIN LATERAL aclexplode(coalesce(p.proacl, acldefault('f',p.proowner))) a
    WHERE p.oid='public.api_admin_revoke_device_binding(uuid,text)'::regprocedure
      AND a.grantee=0 AND a.privilege_type='EXECUTE'
  ) INTO public_execute;
  IF public_execute THEN RAISE EXCEPTION 'PUBLIC can execute device revocation'; END IF;
  SELECT lower(pg_get_functiondef('public.api_admin_list_device_security(integer,integer,text,text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_admin_mfa' IN definition)=0
     OR position('public.user_devices' IN definition)=0
     OR position('public.device_sessions' IN definition)=0 THEN
    RAISE EXCEPTION 'Inventory lacks MFA guard or expected registry sources';
  END IF;
  SELECT lower(pg_get_functiondef('private.tacresq_require_admin_mfa()'::regprocedure))
    INTO definition;
  IF position('tacresq_require_bound_device_session' IN definition)=0
     OR position('aal2' IN definition)=0
     OR position('totp' IN definition)=0 THEN
    RAISE EXCEPTION 'Shared Admin MFA helper must require AAL2/TOTP and enforce bound-device authorization';
  END IF;

  SELECT lower(pg_get_functiondef('public.api_admin_revoke_device_binding(uuid,text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_recent_admin_webauthn_step_up' IN definition)=0
     OR position('private.api_admin_revoke_device_binding_webauthn_internal' IN definition)=0 THEN
    RAISE EXCEPTION 'Admin device revocation wrapper must require recent WebAuthn MFA before delegation';
  END IF;

  SELECT lower(pg_get_functiondef('private.api_admin_revoke_device_binding_webauthn_internal(uuid,text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_admin_mfa' IN definition)=0
     OR position('char_length(btrim(p_reason)) not between 10 and 500' IN definition)=0
     OR position('public.device_security_events' IN definition)=0
     OR position('auth_sessions_terminated' IN definition)=0 THEN
    RAISE EXCEPTION 'Private revocation implementation must preserve the Admin MFA guard, reason, audit, and Auth-session semantics';
  END IF;
END;
$admin_device_security_contract$;


DO $device_self_service_contract$
DECLARE definition text;
BEGIN
  FOREACH definition IN ARRAY ARRAY[
    'public.device_security_my_list_devices(integer,integer)',
    'public.device_security_my_list_events(uuid,integer,integer)',
    'public.device_security_my_revoke_device(uuid,text)',
    'public.device_security_revoke_all_my_devices(text)',
    'public.device_security_admin_list_events(uuid,integer,integer)'
  ] LOOP
    IF to_regprocedure(definition) IS NULL THEN
      RAISE EXCEPTION 'Missing device self-service/event RPC: %', definition;
    END IF;
    IF NOT has_function_privilege('authenticated', definition, 'EXECUTE')
       OR has_function_privilege('anon', definition, 'EXECUTE')
       OR has_function_privilege('service_role', definition, 'EXECUTE') THEN
      RAISE EXCEPTION 'Unexpected grants on device RPC: %', definition;
    END IF;
  END LOOP;

  SELECT lower(pg_get_functiondef('private.tacresq_current_auth_session_valid()'::regprocedure))
    INTO definition;
  IF has_function_privilege('anon','private.tacresq_current_auth_session_valid()','EXECUTE')
     OR has_function_privilege('authenticated','private.tacresq_current_auth_session_valid()','EXECUTE')
     OR has_function_privilege('service_role','private.tacresq_current_auth_session_valid()','EXECUTE')
     OR has_function_privilege('anon','private.tacresq_require_bound_device_session()','EXECUTE')
     OR has_function_privilege('authenticated','private.tacresq_require_bound_device_session()','EXECUTE')
     OR has_function_privilege('service_role','private.tacresq_require_bound_device_session()','EXECUTE') THEN
    RAISE EXCEPTION 'Private Auth/device checkpoint helpers must not be directly executable by API roles';
  END IF;
  IF position('not_after' IN definition)=0 THEN
    RAISE EXCEPTION 'Current Auth-session guard must reject provider-expired sessions';
  END IF;

  SELECT lower(pg_get_functiondef('private.tacresq_require_bound_device_session()'::regprocedure))
    INTO definition;
  IF position('public.device_sessions' IN definition)=0
     OR position('public.user_devices' IN definition)=0
     OR position('auth.sessions' IN definition)=0
     OR position('revoked' IN definition)=0
     OR position('expires_at' IN definition)=0 THEN
    RAISE EXCEPTION 'Bound-device checkpoint must validate device, binding, and current Auth-session state';
  END IF;

  SELECT lower(pg_get_functiondef('public.device_security_my_list_devices(integer,integer)'::regprocedure))
    INTO definition;
  IF position('p.auth_user_id=auth.uid()' IN definition)=0
     OR position('tacresq_current_auth_session_valid' IN definition)=0
     OR position('p.account_status=''active''' IN definition)=0
     OR position('for share' IN definition)=0
     OR position('public.user_devices' IN definition)=0
     OR position('public.device_sessions' IN definition)=0 THEN
    RAISE EXCEPTION 'My Devices inventory must derive owner from auth.uid and filter by profile';
  END IF;

  SELECT lower(pg_get_functiondef('public.device_security_my_list_events(uuid,integer,integer)'::regprocedure))
    INTO definition;
  IF position('p.auth_user_id = auth.uid()' IN definition)=0
     OR position('tacresq_current_auth_session_valid' IN definition)=0
     OR position('for share' IN definition)=0
     OR position('d.profile_id = v_profile_id' IN definition)=0 THEN
    RAISE EXCEPTION 'My Devices event history must enforce device ownership';
  END IF;

  -- The public entrypoints are narrow recent-auth wrappers. Preserve and
  -- inspect the original owner/session/audit implementation in the private
  -- functions they delegate to.
  SELECT lower(pg_get_functiondef('public.device_security_my_revoke_device(uuid,text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_recent_authentication' IN definition)=0
     OR position('device_security_my_revoke_device_unchecked' IN definition)=0 THEN
    RAISE EXCEPTION 'Self-revocation entrypoint must enforce recent authentication before delegation';
  END IF;

  SELECT lower(pg_get_functiondef('private.device_security_my_revoke_device_unchecked(uuid,text)'::regprocedure))
    INTO definition;
  IF position('char_length(btrim(p_reason)) not between 10 and 500' IN definition)=0
     OR position('tacresq_current_auth_session_valid' IN definition)=0
     OR position('for share' IN definition)=0
     OR position('public.device_sessions' IN definition)=0
     OR position('public.device_security_events' IN definition)=0
     OR position('auth_sessions_terminated' IN definition)=0 THEN
    RAISE EXCEPTION 'Self-revocation must validate reason, revoke bindings, and audit without claiming Auth termination';
  END IF;

  SELECT lower(pg_get_functiondef('public.device_security_revoke_all_my_devices(text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_recent_authentication' IN definition)=0
     OR position('device_security_revoke_all_my_devices_unchecked' IN definition)=0 THEN
    RAISE EXCEPTION 'Lost-device recovery entrypoint must enforce recent authentication before delegation';
  END IF;

  SELECT lower(pg_get_functiondef('private.device_security_revoke_all_my_devices_unchecked(text)'::regprocedure))
    INTO definition;
  IF position('lost_device_recovery' IN definition)=0
     OR position('tacresq_current_auth_session_valid' IN definition)=0
     OR position('emergency_access_preserved' IN definition)=0
     OR position('auth_sessions_terminated' IN definition)=0 THEN
    RAISE EXCEPTION 'Lost-device recovery must be auditable, preserve emergency access, and state Auth-session semantics';
  END IF;

  SELECT lower(pg_get_functiondef('private.tacresq_require_recent_authentication()'::regprocedure))
    INTO definition;
  IF position('auth.sessions' IN definition)=0
     OR position('session_id' IN definition)=0
     OR position('created_at' IN definition)=0
     OR position('interval ''5 minutes''' IN definition)=0
     OR position('not_after' IN definition)=0 THEN
    RAISE EXCEPTION 'Recent-auth guard must enforce provider-owned active session age';
  END IF;

  SELECT lower(pg_get_functiondef('public.device_security_admin_list_events(uuid,integer,integer)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_admin_mfa' IN definition)=0
     OR position('tacresq_require_bound_device_session' IN definition)=0
     OR position('public.device_security_events' IN definition)=0
     OR position('auth_session_id' IN definition)=0 THEN
    RAISE EXCEPTION 'Admin event history must enforce AAL2/TOTP and bound-session authorization';
  END IF;

  SELECT lower(pg_get_functiondef('private.api_admin_revoke_device_binding_webauthn_internal(uuid,text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_bound_device_session' IN definition)=0 THEN
    RAISE EXCEPTION 'Admin revocation implementation must reject revoked/stale device-bound Admin sessions';
  END IF;
END;
$device_self_service_contract$;
