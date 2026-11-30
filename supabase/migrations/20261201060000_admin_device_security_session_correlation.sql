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

COMMIT;
