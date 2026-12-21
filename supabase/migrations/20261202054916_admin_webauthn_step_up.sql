BEGIN;

-- A WebAuthn assertion is an additional short-lived proof for the highest-risk
-- Admin mutations. The shared Admin guard still requires an active Admin,
-- active Auth session, AAL2 and a verified TOTP AMR entry.
CREATE OR REPLACE FUNCTION private.tacresq_require_recent_admin_webauthn_step_up()
RETURNS void
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_now timestamptz := clock_timestamp();
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  IF NOT EXISTS (
    SELECT 1
      FROM jsonb_array_elements(coalesce(auth.jwt() -> 'amr', '[]'::jsonb)) AS amr(value)
     WHERE jsonb_typeof(amr.value) = 'object'
       AND amr.value ->> 'method' = 'mfa/webauthn'
       AND coalesce(amr.value ->> 'timestamp', '') ~ '^[0-9]+([.][0-9]+)?$'
       AND to_timestamp((amr.value ->> 'timestamp')::double precision)
             >= v_now - interval '5 minutes'
       AND to_timestamp((amr.value ->> 'timestamp')::double precision)
             <= v_now + interval '30 seconds'
  ) THEN
    RAISE EXCEPTION 'A recent WebAuthn MFA assertion is required for this Admin action'
      USING ERRCODE = '42501';
  END IF;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_require_recent_admin_webauthn_step_up()
  FROM PUBLIC, anon, authenticated, service_role;

COMMENT ON FUNCTION private.tacresq_require_recent_admin_webauthn_step_up() IS
  'Internal high-risk Admin guard. Requires the existing active Admin + current Auth session + AAL2/TOTP guard and a Supabase Auth mfa/webauthn AMR event timestamped within five minutes (30 seconds future skew).';

-- Role changes keep the existing transaction lock ordering and private
-- implementation. Only the assurance predicate is strengthened.
CREATE OR REPLACE FUNCTION public.api_admin_set_user_role(
  p_user_id bigint,
  p_role text,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  PERFORM pg_advisory_xact_lock(hashtext('tacresq-admin-account-lifecycle'));
  PERFORM private.tacresq_require_recent_admin_webauthn_step_up();
  RETURN public.api_admin_set_user_role_internal(p_user_id, p_role, p_reason);
END;
$function$;

-- Preserve the fully reviewed account lifecycle implementation behind a
-- private function and add a narrow WebAuthn-enforcing public wrapper.
REVOKE ALL ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text)
  FROM PUBLIC, anon, authenticated, service_role;
ALTER FUNCTION public.api_admin_set_account_status(bigint, text, text, text)
  SET SCHEMA private;
ALTER FUNCTION private.api_admin_set_account_status(bigint, text, text, text)
  RENAME TO api_admin_set_account_status_webauthn_internal;
REVOKE ALL ON FUNCTION private.api_admin_set_account_status_webauthn_internal(bigint, text, text, text)
  FROM PUBLIC, anon, authenticated, service_role;

CREATE FUNCTION public.api_admin_set_account_status(
  p_target_profile_id bigint,
  p_expected_account_status text,
  p_account_status text,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  PERFORM private.tacresq_require_recent_admin_webauthn_step_up();
  RETURN private.api_admin_set_account_status_webauthn_internal(
    p_target_profile_id,
    p_expected_account_status,
    p_account_status,
    p_reason
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text)
  TO authenticated;

-- Device revocation also retains the original reason validation, row locking,
-- session-binding revocation and immutable event write in its private body.
REVOKE ALL ON FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  FROM PUBLIC, anon, authenticated, service_role;
ALTER FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  SET SCHEMA private;
ALTER FUNCTION private.api_admin_revoke_device_binding(uuid, text)
  RENAME TO api_admin_revoke_device_binding_webauthn_internal;
REVOKE ALL ON FUNCTION private.api_admin_revoke_device_binding_webauthn_internal(uuid, text)
  FROM PUBLIC, anon, authenticated, service_role;

CREATE FUNCTION public.api_admin_revoke_device_binding(
  p_device_id uuid,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  PERFORM private.tacresq_require_recent_admin_webauthn_step_up();
  RETURN private.api_admin_revoke_device_binding_webauthn_internal(p_device_id, p_reason);
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_revoke_device_binding(uuid, text)
  TO authenticated;

COMMENT ON FUNCTION public.api_admin_set_user_role(bigint, text, text) IS
  'Admin role mutation requiring active Admin, current Auth session, AAL2/TOTP, and a recent WebAuthn MFA assertion within five minutes; preserves transaction serialization and immutable audit.';
COMMENT ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text) IS
  'Admin account lifecycle transition requiring active Admin, current Auth session, AAL2/TOTP, and a recent WebAuthn MFA assertion within five minutes; delegates to the preserved private transition implementation.';
COMMENT ON FUNCTION public.api_admin_revoke_device_binding(uuid, text) IS
  'Admin device-binding revocation requiring active Admin, current Auth session, AAL2/TOTP, and a recent WebAuthn MFA assertion within five minutes; delegates to the preserved private revocation implementation.';

COMMIT;
