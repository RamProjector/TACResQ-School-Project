BEGIN;

DO $laravel_auth_operation_audit_contract$
DECLARE
  v_event_id bigint;
BEGIN
  INSERT INTO public.api_operation_logs (
    correlation_id,
    actor_local_user_id,
    provider,
    operation,
    source,
    outcome,
    http_status,
    duration_ms
  ) VALUES (
    '10000000-0000-4000-8000-000000001201',
    701,
    'laravel_auth',
    'auth.login',
    'render_api',
    'rejected',
    422,
    1
  )
  RETURNING id INTO v_event_id;

  IF NOT EXISTS (
    SELECT 1
      FROM public.api_operation_logs
     WHERE id = v_event_id
       AND actor_local_user_id = 701
       AND provider = 'laravel_auth'
       AND operation = 'auth.login'
       AND source = 'render_api'
       AND outcome = 'rejected'
       AND http_status = 422
  ) THEN
    RAISE EXCEPTION 'Laravel auth operation event was not persisted with its metadata';
  END IF;

  BEGIN
    INSERT INTO public.api_operation_logs (
      correlation_id, provider, operation, source, outcome, duration_ms
    ) VALUES (
      '10000000-0000-4000-8000-000000001202',
      'untrusted_auth_source',
      'auth.login',
      'render_api',
      'rejected',
      0
    );
    RAISE EXCEPTION 'Unrecognized API operation source was accepted';
  EXCEPTION WHEN check_violation THEN
    NULL;
  END;
END;
$laravel_auth_operation_audit_contract$;

ROLLBACK;
