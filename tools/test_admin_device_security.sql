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
  SELECT lower(pg_get_functiondef('public.api_admin_revoke_device_binding(uuid,text)'::regprocedure))
    INTO definition;
  IF position('tacresq_require_admin_mfa' IN definition)=0
     OR position('char_length(btrim(p_reason)) not between 10 and 500' IN definition)=0
     OR position('public.device_security_events' IN definition)=0
     OR position('auth_sessions_terminated' IN definition)=0 THEN
    RAISE EXCEPTION 'Revocation must be guarded, reason-required, audited, and explicit about Auth-session semantics';
  END IF;
END;
$admin_device_security_contract$;
