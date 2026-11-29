BEGIN;

-- Play Integrity is a distinct, server-decoded check for an already bound
-- Android installation. It does not participate in registration or SOS.
ALTER TABLE public.device_challenges
  DROP CONSTRAINT IF EXISTS device_challenges_purpose_check;
ALTER TABLE public.device_challenges
  ADD CONSTRAINT device_challenges_purpose_check
  CHECK (purpose IN ('registration', 'session_proof', 'step_up', 'integrity_check'));

CREATE OR REPLACE FUNCTION private.device_verifier_issue_integrity_challenge(
  p_auth_user_id uuid,
  p_auth_session_id uuid,
  p_device_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_device_uid uuid;
  v_raw bytea;
  v_challenge_id uuid;
  v_expires_at timestamptz;
  v_session_count integer;
  v_profile_count integer;
BEGIN
  IF session_user <> 'tacresq_device_verifier' THEN
    RAISE EXCEPTION 'Trusted device verifier connection required' USING ERRCODE = '42501';
  END IF;
  IF p_auth_user_id IS NULL OR p_auth_session_id IS NULL OR p_device_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated device context required' USING ERRCODE = '22023';
  END IF;

  SELECT p.id INTO v_profile_id
    FROM public.profiles p
   WHERE p.auth_user_id = p_auth_user_id AND p.account_status = 'active'
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active TACResQ profile required' USING ERRCODE = '42501';
  END IF;

  PERFORM pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended(v_profile_id::text, 0)
  );

  PERFORM 1 FROM auth.sessions s
   WHERE s.id = p_auth_session_id
     AND s.user_id = p_auth_user_id
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp())
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active Auth session required' USING ERRCODE = '42501';
  END IF;

  SELECT d.device_uid INTO v_device_uid
    FROM public.user_devices d
   WHERE d.id = p_device_id
     AND d.profile_id = v_profile_id
     AND d.platform = 'android'
     AND d.trust_status = 'active'
     AND d.revoked_at IS NULL
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active owned Android device required' USING ERRCODE = '42501';
  END IF;

  -- Integrity checks apply only after the installation has been bound to
  -- this exact live Auth session through the existing possession-proof flow.
  PERFORM 1 FROM public.device_sessions ds
   WHERE ds.device_id = p_device_id
     AND ds.profile_id = v_profile_id
     AND ds.auth_session_id = p_auth_session_id
     AND ds.revoked_at IS NULL
     AND (ds.expires_at IS NULL OR ds.expires_at > clock_timestamp())
   FOR SHARE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Current Auth session is not bound to this device' USING ERRCODE = '42501';
  END IF;

  SELECT count(*) FILTER (WHERE c.auth_session_id = p_auth_session_id)::integer,
         count(*)::integer
    INTO v_session_count, v_profile_count
    FROM public.device_challenges c
   WHERE c.profile_id = v_profile_id
     AND c.created_at >= clock_timestamp() - interval '15 minutes';
  IF v_session_count >= 5 OR v_profile_count >= 20 THEN
    RAISE EXCEPTION 'Device challenge rate limit exceeded' USING ERRCODE = '53300';
  END IF;

  v_raw := extensions.gen_random_bytes(32);
  v_expires_at := clock_timestamp() + interval '2 minutes';
  INSERT INTO public.device_challenges (
    profile_id, device_id, auth_session_id, purpose, challenge_hash, expires_at
  ) VALUES (
    v_profile_id, p_device_id, p_auth_session_id, 'integrity_check',
    pg_catalog.encode(extensions.digest(v_raw, 'sha256'), 'hex'), v_expires_at
  ) RETURNING id INTO v_challenge_id;

  RETURN pg_catalog.jsonb_build_object(
    'challenge_id', v_challenge_id,
    'challenge', pg_catalog.translate(
      pg_catalog.rtrim(pg_catalog.replace(pg_catalog.encode(v_raw, 'base64'), E'\\n', ''), '='),
      '+/', '-_'
    ),
    'purpose', 'integrity_check',
    'profile_id', v_profile_id::text,
    'device_id', p_device_id,
    'device_uid', v_device_uid,
    'expires_at', v_expires_at
  );
END;
$function$;

CREATE OR REPLACE FUNCTION private.device_verifier_get_integrity_challenge(
  p_auth_user_id uuid,
  p_auth_session_id uuid,
  p_challenge_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_result jsonb;
BEGIN
  IF session_user <> 'tacresq_device_verifier' THEN
    RAISE EXCEPTION 'Trusted device verifier connection required' USING ERRCODE = '42501';
  END IF;

  SELECT pg_catalog.jsonb_build_object(
    'challenge_id', c.id,
    'purpose', c.purpose,
    'profile_id', c.profile_id::text,
    'auth_session_id', c.auth_session_id,
    'device_id', c.device_id,
    'device_uid', d.device_uid,
    'expires_at', c.expires_at
  ) INTO v_result
  FROM public.device_challenges c
  JOIN public.profiles p
    ON p.id = c.profile_id AND p.auth_user_id = p_auth_user_id AND p.account_status = 'active'
  JOIN auth.sessions s
    ON s.id = p_auth_session_id AND s.user_id = p_auth_user_id
   AND (s.not_after IS NULL OR s.not_after > clock_timestamp())
  JOIN public.user_devices d
    ON d.id = c.device_id AND d.profile_id = c.profile_id
   AND d.platform = 'android' AND d.trust_status = 'active' AND d.revoked_at IS NULL
  JOIN public.device_sessions ds
    ON ds.device_id = d.id AND ds.profile_id = c.profile_id
   AND ds.auth_session_id = p_auth_session_id AND ds.revoked_at IS NULL
   AND (ds.expires_at IS NULL OR ds.expires_at > clock_timestamp())
  WHERE c.id = p_challenge_id
    AND c.purpose = 'integrity_check'
    AND c.auth_session_id = p_auth_session_id
    AND c.consumed_at IS NULL
    AND c.expires_at > clock_timestamp();

  IF v_result IS NULL THEN
    RAISE EXCEPTION 'Integrity challenge is invalid, expired, or unavailable' USING ERRCODE = '42501';
  END IF;
  RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION private.device_verifier_complete_integrity_check(
  p_auth_user_id uuid,
  p_auth_session_id uuid,
  p_challenge_id uuid,
  p_raw_challenge_base64url text,
  p_request_hash text,
  p_app_recognized boolean,
  p_device_integrity boolean,
  p_request_timestamp timestamptz
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_profile_id bigint;
  v_device_id uuid;
  v_device_uid uuid;
  v_expected_hash text;
  v_raw bytea;
  v_consumed uuid;
  v_verdict text;
  v_checked_at timestamptz := clock_timestamp();
  v_timestamp timestamptz;
  v_integrity_id bigint;
BEGIN
  IF session_user <> 'tacresq_device_verifier' THEN
    RAISE EXCEPTION 'Trusted device verifier connection required' USING ERRCODE = '42501';
  END IF;
  IF p_auth_user_id IS NULL OR p_auth_session_id IS NULL OR p_challenge_id IS NULL
     OR p_raw_challenge_base64url IS NULL
     OR p_raw_challenge_base64url !~ '^[A-Za-z0-9_-]{43}$'
     OR p_request_hash IS NULL OR p_request_hash !~ '^[a-f0-9]{64}$'
     OR p_app_recognized IS NULL OR p_device_integrity IS NULL
     OR p_request_timestamp IS NULL THEN
    RAISE EXCEPTION 'Invalid integrity result context' USING ERRCODE = '22023';
  END IF;

  v_raw := pg_catalog.decode(pg_catalog.translate(p_raw_challenge_base64url, '-_', '+/') || '=', 'base64');
  IF pg_catalog.octet_length(v_raw) <> 32
     OR pg_catalog.translate(
       pg_catalog.rtrim(pg_catalog.replace(pg_catalog.encode(v_raw, 'base64'), E'\\n', ''), '='),
       '+/', '-_'
     ) <> p_raw_challenge_base64url THEN
    RAISE EXCEPTION 'Invalid challenge encoding' USING ERRCODE = '22023';
  END IF;

  SELECT p.id, d.id, d.device_uid
    INTO v_profile_id, v_device_id, v_device_uid
    FROM public.device_challenges c
    JOIN public.profiles p
      ON p.id = c.profile_id AND p.auth_user_id = p_auth_user_id AND p.account_status = 'active'
    JOIN auth.sessions s
      ON s.id = p_auth_session_id AND s.user_id = p_auth_user_id
     AND (s.not_after IS NULL OR s.not_after > clock_timestamp())
    JOIN public.user_devices d
      ON d.id = c.device_id AND d.profile_id = c.profile_id
     AND d.platform = 'android' AND d.trust_status = 'active' AND d.revoked_at IS NULL
    JOIN public.device_sessions ds
      ON ds.device_id = d.id AND ds.profile_id = c.profile_id
     AND ds.auth_session_id = p_auth_session_id AND ds.revoked_at IS NULL
     AND (ds.expires_at IS NULL OR ds.expires_at > clock_timestamp())
   WHERE c.id = p_challenge_id
     AND c.purpose = 'integrity_check'
     AND c.auth_session_id = p_auth_session_id
     AND c.challenge_hash = pg_catalog.encode(extensions.digest(v_raw, 'sha256'), 'hex')
     AND c.consumed_at IS NULL
     AND c.expires_at > clock_timestamp()
   FOR UPDATE OF c, p, d;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Integrity challenge is invalid or unavailable' USING ERRCODE = '42501';
  END IF;

  -- Recompute the Android requestHash from trusted challenge context. This
  -- prevents the verifier caller from persisting a verdict for another request.
  v_expected_hash := pg_catalog.encode(extensions.digest(
    pg_catalog.convert_to(
      pg_catalog.concat_ws(E'\\n',
        'TACRESQ-PLAY-INTEGRITY', 'v1', pg_catalog.lower(p_challenge_id::text),
        p_raw_challenge_base64url, v_profile_id::text,
        pg_catalog.lower(p_auth_session_id::text), pg_catalog.lower(v_device_uid::text)
      ),
      'UTF8'
    ),
    'sha256'
  ), 'hex');
  IF v_expected_hash <> p_request_hash THEN
    RAISE EXCEPTION 'Integrity request hash mismatch' USING ERRCODE = '42501';
  END IF;

  v_timestamp := p_request_timestamp;
  IF v_timestamp < v_checked_at - interval '2 minutes'
     OR v_timestamp > v_checked_at + interval '30 seconds' THEN
    RAISE EXCEPTION 'Integrity token timestamp is stale' USING ERRCODE = '42501';
  END IF;

  UPDATE public.device_challenges
     SET consumed_at = v_checked_at
   WHERE id = p_challenge_id AND consumed_at IS NULL AND expires_at > v_checked_at
  RETURNING id INTO v_consumed;
  IF v_consumed IS NULL THEN
    RAISE EXCEPTION 'Integrity challenge has already been consumed' USING ERRCODE = '42501';
  END IF;

  v_verdict := CASE WHEN p_app_recognized AND p_device_integrity THEN 'pass' ELSE 'fail' END;
  INSERT INTO public.device_integrity_checks (
    profile_id, device_id, provider, verdict, app_recognized,
    device_integrity, verifier_version, result_summary, checked_at
  ) VALUES (
    v_profile_id, v_device_id, 'play_integrity', v_verdict,
    p_app_recognized, p_device_integrity, 'tacresq-play-integrity-standard-v1',
    pg_catalog.jsonb_build_object('request_timestamp', v_timestamp), v_checked_at
  ) RETURNING id INTO v_integrity_id;

  INSERT INTO public.device_security_events (
    profile_id, device_id, auth_session_id, event_type, severity, details
  ) VALUES (
    v_profile_id, v_device_id, p_auth_session_id,
    CASE WHEN v_verdict = 'pass' THEN 'integrity_passed' ELSE 'integrity_failed' END,
    CASE WHEN v_verdict = 'pass' THEN 'info' ELSE 'warning' END,
    pg_catalog.jsonb_build_object(
      'provider', 'play_integrity',
      'verdict', v_verdict,
      'app_recognized', p_app_recognized,
      'device_integrity', p_device_integrity,
      'integrity_check_id', v_integrity_id
    )
  );

  RETURN pg_catalog.jsonb_build_object(
    'integrity_check_id', v_integrity_id,
    'device_id', v_device_id,
    'verdict', v_verdict,
    'checked_at', v_checked_at
  );
END;
$function$;

REVOKE ALL ON FUNCTION private.device_verifier_issue_integrity_challenge(uuid, uuid, uuid)
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON FUNCTION private.device_verifier_get_integrity_challenge(uuid, uuid, uuid)
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON FUNCTION private.device_verifier_complete_integrity_check(uuid, uuid, uuid, text, text, boolean, boolean, timestamptz)
  FROM PUBLIC, anon, authenticated, service_role;

GRANT EXECUTE ON FUNCTION private.device_verifier_issue_integrity_challenge(uuid, uuid, uuid)
  TO tacresq_device_verifier;
GRANT EXECUTE ON FUNCTION private.device_verifier_get_integrity_challenge(uuid, uuid, uuid)
  TO tacresq_device_verifier;
GRANT EXECUTE ON FUNCTION private.device_verifier_complete_integrity_check(uuid, uuid, uuid, text, text, boolean, boolean, timestamptz)
  TO tacresq_device_verifier;

COMMENT ON FUNCTION private.device_verifier_issue_integrity_challenge(uuid, uuid, uuid) IS
  'Issues a short-lived Play Integrity challenge only for an active Android device already bound to the same live Auth session.';
COMMENT ON FUNCTION private.device_verifier_get_integrity_challenge(uuid, uuid, uuid) IS
  'Returns trusted server context for an unconsumed Play Integrity challenge after rechecking owner, active device, and live bound Auth session.';
COMMENT ON FUNCTION private.device_verifier_complete_integrity_check(uuid, uuid, uuid, text, text, boolean, boolean, timestamptz) IS
  'Atomically consumes a Play Integrity challenge, recomputes its request hash, persists only minimal decoded verdict fields, and appends a security event.';

COMMIT;
