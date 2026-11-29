BEGIN;

-- A challenge is not an unlimited signature oracle. Bound cryptographic proof
-- attempts per issued challenge, without locking the account or device.
ALTER TABLE public.device_challenges
  ADD COLUMN failed_attempts smallint NOT NULL DEFAULT 0
    CHECK (failed_attempts BETWEEN 0 AND 3);

CREATE OR REPLACE FUNCTION private.device_verifier_record_failure(
  p_auth_user_id uuid,
  p_auth_session_id uuid,
  p_challenge_id uuid
)
RETURNS integer
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_device_id uuid;
  v_purpose text;
  v_attempts integer;
BEGIN
  IF session_user <> 'tacresq_device_verifier' THEN
    RAISE EXCEPTION 'Trusted device verifier connection required' USING ERRCODE = '42501';
  END IF;
  IF p_auth_user_id IS NULL OR p_auth_session_id IS NULL OR p_challenge_id IS NULL THEN
    RAISE EXCEPTION 'Verified Auth context and challenge are required' USING ERRCODE = '22023';
  END IF;

  -- Keep lock order consistent with challenge issuance and account suspension:
  -- active profile, live Auth session, then the single challenge row.
  SELECT p.id
    INTO v_profile_id
    FROM public.profiles AS p
   WHERE p.auth_user_id = p_auth_user_id
     AND p.account_status = 'active'
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active TACResQ profile required' USING ERRCODE = '42501';
  END IF;

  PERFORM 1
    FROM auth.sessions AS s
   WHERE s.id = p_auth_session_id
     AND s.user_id = p_auth_user_id
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp())
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE = '42501';
  END IF;

  SELECT c.device_id, c.purpose
    INTO v_device_id, v_purpose
    FROM public.device_challenges AS c
   WHERE c.id = p_challenge_id
     AND c.profile_id = v_profile_id
     AND c.auth_session_id = p_auth_session_id
     AND c.consumed_at IS NULL
     AND c.expires_at > clock_timestamp()
     AND c.failed_attempts < 3
   FOR UPDATE;
  IF NOT FOUND THEN
    -- Do not reveal whether a challenge belongs to another user/session,
    -- has expired, or has already been consumed.
    RAISE EXCEPTION 'Challenge is invalid or unavailable' USING ERRCODE = '42501';
  END IF;

  UPDATE public.device_challenges AS c
     SET failed_attempts = c.failed_attempts + 1,
         consumed_at = CASE
           WHEN c.failed_attempts + 1 >= 3 THEN clock_timestamp()
           ELSE c.consumed_at
         END
   WHERE c.id = p_challenge_id
     AND c.profile_id = v_profile_id
     AND c.auth_session_id = p_auth_session_id
     AND c.consumed_at IS NULL
     AND c.expires_at > clock_timestamp()
     AND c.failed_attempts < 3
  RETURNING c.failed_attempts INTO v_attempts;

  IF v_attempts IS NULL THEN
    RAISE EXCEPTION 'Challenge is invalid or unavailable' USING ERRCODE = '42501';
  END IF;

  INSERT INTO public.device_security_events (
    profile_id, device_id, auth_session_id, event_type, severity, details
  ) VALUES (
    v_profile_id,
    v_device_id,
    p_auth_session_id,
    'proof_rejected',
    'warning',
    pg_catalog.jsonb_build_object(
      'purpose', v_purpose,
      'failed_attempts', v_attempts,
      'challenge_locked', v_attempts >= 3,
      'verifier', 'tacresq-device-verifier-v1'
    )
  );

  RETURN v_attempts;
END;
$function$;

REVOKE ALL ON FUNCTION private.device_verifier_record_failure(uuid, uuid, uuid)
  FROM PUBLIC, anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION private.device_verifier_record_failure(uuid, uuid, uuid)
  TO tacresq_device_verifier;

COMMENT ON FUNCTION private.device_verifier_record_failure(uuid, uuid, uuid) IS
  'Trusted verifier-only failure accounting. Three failed cryptographic proofs consume only that challenge and append a metadata-only security event; it never locks the account or device.';

COMMIT;
