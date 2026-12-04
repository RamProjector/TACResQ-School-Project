-- Runtime contract for the server-only, atomic FCM delivery queue.
-- Runs only against the disposable PostgreSQL database used by migration replay.
BEGIN;

DO $fcm_queue_privileges$
DECLARE
  claim_oid regprocedure := to_regprocedure(
    'public.api_claim_fcm_delivery_batch(integer,integer)'
  );
  function_definer boolean;
  function_settings text[];
  function_source text;
  ack_oid regprocedure := to_regprocedure('public.api_ack_notification_realtime(bigint,text)');
BEGIN
  IF ack_oid IS NULL THEN
    RAISE EXCEPTION 'Realtime acknowledgement RPC is missing';
  END IF;
  IF NOT has_function_privilege('authenticated', ack_oid, 'EXECUTE')
     OR has_function_privilege('anon', ack_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Realtime acknowledgement RPC must be authenticated-only';
  END IF;
  IF has_table_privilege('authenticated', 'public.notification_realtime_acknowledgements', 'SELECT')
     OR has_table_privilege('anon', 'public.notification_realtime_acknowledgements', 'SELECT') THEN
    RAISE EXCEPTION 'Client roles must not read the Realtime acknowledgement ledger';
  END IF;
  IF claim_oid IS NULL THEN
    RAISE EXCEPTION 'FCM delivery claim RPC is missing';
  END IF;
  IF NOT has_function_privilege('service_role', claim_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'service_role must execute the FCM delivery claim RPC';
  END IF;
  IF has_function_privilege('anon', claim_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', claim_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'FCM delivery claim RPC must not be executable by client roles';
  END IF;

  SELECT prosecdef, proconfig
    INTO function_definer, function_settings
    FROM pg_proc
   WHERE oid = claim_oid;
  IF function_definer IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'FCM delivery claim RPC must execute with its constrained owner privileges';
  END IF;
  IF NOT (coalesce(function_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']) THEN
    RAISE EXCEPTION 'FCM delivery claim RPC must pin search_path to pg_catalog';
  END IF;
  SELECT pg_get_functiondef(claim_oid) INTO function_source;
  IF position('recipient_profile.account_status = ''active''' IN function_source) = 0 THEN
    RAISE EXCEPTION 'FCM delivery claim RPC must exclude suspended recipients before creating delivery attempts';
  END IF;
  IF has_table_privilege('authenticated', 'public.fcm_delivery_attempts', 'SELECT')
     OR has_table_privilege('authenticated', 'public.fcm_delivery_attempts', 'INSERT')
     OR has_table_privilege('authenticated', 'public.fcm_delivery_attempts', 'UPDATE')
     OR has_table_privilege('anon', 'public.fcm_delivery_attempts', 'SELECT') THEN
    RAISE EXCEPTION 'Client roles must not access the private FCM delivery ledger';
  END IF;
END;
$fcm_queue_privileges$;

INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('f1000000-1111-4111-8111-000000000100', 'fcm-queue-fixture@example.test',
   '{"name":"FCM Queue Fixture","phone":"+63917000100"}');

DO $fcm_queue_seed$
DECLARE
  fixture_profile_id bigint;
  old_notification_id bigint;
  new_notification_id bigint;
  permanent_notification_id bigint;
  realtime_acked_notification_id bigint;
  recent_routine_notification_id bigint;
  fixture_token text := 'fcm-test-token-queue-0000000000000100';
  other_device_token text := 'fcm-test-token-queue-0000000000000200';
BEGIN
  SELECT id INTO fixture_profile_id
    FROM public.profiles
   WHERE auth_user_id = 'f1000000-1111-4111-8111-000000000100';
  IF fixture_profile_id IS NULL THEN
    RAISE EXCEPTION 'FCM queue fixture profile was not created';
  END IF;
  UPDATE public.profiles SET role = 'responder', duty_status = 'available'
   WHERE id = fixture_profile_id;

  INSERT INTO public.fcm_tokens (profile_id, token)
  VALUES (fixture_profile_id, fixture_token), (fixture_profile_id, other_device_token);

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'Older delivered notification', 'Already sent and remains unread.'
  ) RETURNING id INTO old_notification_id;
  UPDATE public.user_notifications SET created_at = statement_timestamp() - interval '1 minute'
   WHERE id = old_notification_id;

  INSERT INTO public.fcm_delivery_attempts (
    notification_id, profile_id, token, status, attempt_count
  ) VALUES (
    old_notification_id, fixture_profile_id, fixture_token, 'sent', 1
  );
  INSERT INTO public.fcm_delivery_attempts (notification_id, profile_id, token, status, attempt_count)
  VALUES (old_notification_id, fixture_profile_id, other_device_token, 'sent', 1);

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'New due notification', 'Must be available to the delivery worker.'
  ) RETURNING id INTO new_notification_id;
  UPDATE public.user_notifications SET created_at = statement_timestamp() - interval '1 minute'
   WHERE id = new_notification_id;
  INSERT INTO public.fcm_delivery_attempts (notification_id, profile_id, token, status, attempt_count)
  VALUES (new_notification_id, fixture_profile_id, other_device_token, 'sent', 1);

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'Permanently failed notification', 'Must never be retried.'
  ) RETURNING id INTO permanent_notification_id;
  UPDATE public.user_notifications SET created_at = statement_timestamp() - interval '1 minute'
   WHERE id = permanent_notification_id;

  INSERT INTO public.fcm_delivery_attempts (
    notification_id, profile_id, token, status, attempt_count
  ) VALUES (
    permanent_notification_id, fixture_profile_id, fixture_token, 'permanent_failure', 1
  );
  INSERT INTO public.fcm_delivery_attempts (notification_id, profile_id, token, status, attempt_count)
  VALUES (permanent_notification_id, fixture_profile_id, other_device_token, 'sent', 1);

  -- A notification already opened in the app must not be sent later as a push.
  -- This also proves the claim query's read-state filter independently of the
  -- delivery ledger's deduplication and retry behavior.
  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body, read_at
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'Already read notification', 'Must not be claimed for push.', statement_timestamp()
  );


  -- A fresh notification remains in the Realtime-first grace window and must
  -- not be claimed by the FCM fallback worker yet.
  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_assigned',
    'Recent Realtime-first notification', 'Wait for the primary transport.'
  );

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body, created_at
  ) VALUES (
    fixture_profile_id, NULL, 'incident_assigned',
    'Realtime acknowledged notification', 'This device already processed the event.',
    statement_timestamp() - interval '1 minute'
  ) RETURNING id INTO realtime_acked_notification_id;

  -- Routine notifications retain their existing immediate FCM eligibility.
  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'Recent routine notification', 'Do not apply the emergency Realtime grace period.'
  ) RETURNING id INTO recent_routine_notification_id;

  PERFORM set_config('tacresq.test_fcm_notification_id', new_notification_id::text, true);
  PERFORM set_config('tacresq.test_fcm_token', fixture_token, true);
  PERFORM set_config('tacresq.test_fcm_other_device_token', other_device_token, true);
  PERFORM set_config('tacresq.test_fcm_auth_user_id', 'f1000000-1111-4111-8111-000000000100', true);
  PERFORM set_config('tacresq.test_fcm_realtime_acked_id', realtime_acked_notification_id::text, true);
  PERFORM set_config('tacresq.test_fcm_recent_routine_id', recent_routine_notification_id::text, true);
END;
$fcm_queue_seed$;


-- A signed-in responder can acknowledge only a notification and FCM token
-- belonging to that same profile. The server stores only the token hash.
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub', current_setting('tacresq.test_fcm_auth_user_id'), true);
DO $fcm_realtime_ack$
DECLARE
  notification_id bigint := current_setting('tacresq.test_fcm_realtime_acked_id')::bigint;
  token text := current_setting('tacresq.test_fcm_token');
  acked boolean;
  token_hash text;
BEGIN
  acked := public.api_ack_notification_realtime(notification_id, token);
  IF acked IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'Authenticated owner should be able to acknowledge its Realtime notification';
  END IF;
  IF public.api_ack_notification_realtime(notification_id, token || '-wrong') IS DISTINCT FROM false THEN
    RAISE EXCEPTION 'Realtime acknowledgement must reject a token not registered to the caller';
  END IF;
END;
$fcm_realtime_ack$;
RESET ROLE;

DO $fcm_realtime_ack_hash$
DECLARE
  v_notification_id bigint := current_setting('tacresq.test_fcm_realtime_acked_id')::bigint;
  v_token text := current_setting('tacresq.test_fcm_token');
  v_token_hash text;
BEGIN
  SELECT realtime_ack.token_hash INTO v_token_hash
    FROM public.notification_realtime_acknowledgements AS realtime_ack
   WHERE realtime_ack.notification_id = v_notification_id;
  IF v_token_hash IS NULL OR length(v_token_hash) <> 64 OR v_token_hash = v_token THEN
    RAISE EXCEPTION 'Realtime acknowledgement must store only a one-way FCM token hash';
  END IF;
END;
$fcm_realtime_ack_hash$;

-- The first worker claims the due notification for its unacknowledged device and
-- the same notification for a second device that did not acknowledge Realtime.
SET LOCAL ROLE service_role;
DO $fcm_first_claim$
DECLARE
  expected_notification_id bigint := current_setting('tacresq.test_fcm_notification_id')::bigint;
  claimed_count integer;
  new_notification_claims integer;
  other_device_fallbacks integer;
  routine_notification_claims integer;
BEGIN
  SELECT count(*),
         count(*) FILTER (
           WHERE notification_id = expected_notification_id
             AND token = current_setting('tacresq.test_fcm_token')
         ),
         count(*) FILTER (
           WHERE notification_id = current_setting('tacresq.test_fcm_realtime_acked_id')::bigint
             AND token = current_setting('tacresq.test_fcm_other_device_token')
         ),
         count(*) FILTER (
           WHERE notification_id = current_setting('tacresq.test_fcm_recent_routine_id')::bigint
         )
    INTO claimed_count, new_notification_claims, other_device_fallbacks, routine_notification_claims
    FROM public.api_claim_fcm_delivery_batch(50, 600);

  IF claimed_count <> 4 OR new_notification_claims <> 1 OR other_device_fallbacks <> 1
     OR routine_notification_claims <> 2 THEN
    RAISE EXCEPTION 'Expected emergency per-device fallback plus immediate routine delivery; count %, emergency normal %, emergency other-device %, routine %',
      claimed_count, new_notification_claims, other_device_fallbacks, routine_notification_claims;
  END IF;

  SELECT count(*) INTO claimed_count
    FROM public.api_claim_fcm_delivery_batch(50, 600);
  IF claimed_count <> 0 THEN
    RAISE EXCEPTION 'A second worker claim must not reclaim a live lease';
  END IF;
END;
$fcm_first_claim$;
RESET ROLE;

-- Clear the prior authenticated fixture JWT before trusted fixture provisioning;
-- profile role changes must never be performed under an ordinary end-user claim.
SELECT set_config('request.jwt.claim.sub', '', true);

-- Dispatcher new-request alerts use the same Realtime-first grace window and
-- per-device acknowledgement as field-unit assignments.
INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('f2000000-2222-4222-8222-000000000200', 'fcm-dispatcher-fixture@example.test',
   '{"name":"FCM Dispatcher Fixture","phone":"+63917000200"}');

DO $fcm_dispatcher_seed$
DECLARE
  dispatcher_profile_id bigint;
  dispatcher_token text := 'fcm-test-token-dispatcher-0000000000200';
  recent_request_id bigint;
  acknowledged_request_id bigint;
BEGIN
  SELECT id INTO dispatcher_profile_id
    FROM public.profiles
   WHERE auth_user_id = 'f2000000-2222-4222-8222-000000000200';
  IF dispatcher_profile_id IS NULL THEN
    RAISE EXCEPTION 'FCM dispatcher fixture profile was not created';
  END IF;
  UPDATE public.profiles
     SET role = 'dispatcher', duty_status = NULL
   WHERE id = dispatcher_profile_id;

  INSERT INTO public.fcm_tokens (profile_id, token)
  VALUES (dispatcher_profile_id, dispatcher_token);

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    dispatcher_profile_id, NULL, 'incident_request_created',
    'Recent dispatcher request', 'Must wait for Realtime.'
  ) RETURNING id INTO recent_request_id;

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body, created_at
  ) VALUES (
    dispatcher_profile_id, NULL, 'incident_request_created',
    'Acknowledged dispatcher request', 'This dispatcher device received Realtime.',
    statement_timestamp() - interval '1 minute'
  ) RETURNING id INTO acknowledged_request_id;

  PERFORM set_config('tacresq.test_dispatcher_auth_user_id',
    'f2000000-2222-4222-8222-000000000200', true);
  PERFORM set_config('tacresq.test_dispatcher_token', dispatcher_token, true);
  PERFORM set_config('tacresq.test_dispatcher_recent_request_id',
    recent_request_id::text, true);
  PERFORM set_config('tacresq.test_dispatcher_acked_request_id',
    acknowledged_request_id::text, true);
END;
$fcm_dispatcher_seed$;

SET LOCAL ROLE authenticated;
SELECT set_config(
  'request.jwt.claim.sub',
  current_setting('tacresq.test_dispatcher_auth_user_id'),
  true
);
DO $fcm_dispatcher_ack$
BEGIN
  IF public.api_ack_notification_realtime(
    current_setting('tacresq.test_dispatcher_acked_request_id')::bigint,
    current_setting('tacresq.test_dispatcher_token')
  ) IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'An active dispatcher must be able to acknowledge its own Realtime request alert';
  END IF;
END;
$fcm_dispatcher_ack$;
RESET ROLE;

SET LOCAL ROLE service_role;
DO $fcm_dispatcher_grace$
DECLARE
  recent_id bigint := current_setting('tacresq.test_dispatcher_recent_request_id')::bigint;
  acknowledged_id bigint := current_setting('tacresq.test_dispatcher_acked_request_id')::bigint;
  claimed_recent integer;
  claimed_acknowledged integer;
BEGIN
  SELECT count(*) FILTER (WHERE notification_id = recent_id),
         count(*) FILTER (WHERE notification_id = acknowledged_id)
    INTO claimed_recent, claimed_acknowledged
    FROM public.api_claim_fcm_delivery_batch(50, 600);
  IF claimed_recent <> 0 OR claimed_acknowledged <> 0 THEN
    RAISE EXCEPTION 'Recent dispatcher alerts must wait 20 seconds and acknowledged dispatcher alerts must skip FCM; recent %, acknowledged %',
      claimed_recent, claimed_acknowledged;
  END IF;
END;
$fcm_dispatcher_grace$;
RESET ROLE;

UPDATE public.user_notifications
   SET created_at = statement_timestamp() - interval '1 minute'
 WHERE id = current_setting('tacresq.test_dispatcher_recent_request_id')::bigint;

SET LOCAL ROLE service_role;
DO $fcm_dispatcher_fallback$
DECLARE
  expected_id bigint := current_setting('tacresq.test_dispatcher_recent_request_id')::bigint;
  claimed_count integer;
  claimed_id bigint;
BEGIN
  SELECT count(*), min(notification_id)
    INTO claimed_count, claimed_id
    FROM public.api_claim_fcm_delivery_batch(50, 600);
  IF claimed_count <> 1 OR claimed_id <> expected_id THEN
    RAISE EXCEPTION 'An unacknowledged dispatcher alert must become FCM-eligible after the grace window; count %, id %',
      claimed_count, claimed_id;
  END IF;
END;
$fcm_dispatcher_fallback$;
RESET ROLE;

-- Failed work is excluded until its backoff expires, then is atomically re-claimed.
UPDATE public.fcm_delivery_attempts
   SET status = 'failed',
       next_attempt_at = statement_timestamp() + interval '5 minutes'
 WHERE notification_id = current_setting('tacresq.test_fcm_notification_id')::bigint
   AND token = current_setting('tacresq.test_fcm_token');

SET LOCAL ROLE service_role;
DO $fcm_backoff$
DECLARE
  claimed_count integer;
BEGIN
  SELECT count(*) INTO claimed_count
    FROM public.api_claim_fcm_delivery_batch(50, 600);
  IF claimed_count <> 0 THEN
    RAISE EXCEPTION 'A failed attempt must respect next_attempt_at backoff';
  END IF;
END;
$fcm_backoff$;
RESET ROLE;

UPDATE public.fcm_delivery_attempts
   SET next_attempt_at = statement_timestamp() - interval '1 second'
 WHERE notification_id = current_setting('tacresq.test_fcm_notification_id')::bigint
   AND token = current_setting('tacresq.test_fcm_token');

SET LOCAL ROLE service_role;
DO $fcm_retry$
DECLARE
  expected_notification_id bigint := current_setting('tacresq.test_fcm_notification_id')::bigint;
  claimed_count integer;
  claimed_id bigint;
  claimed_attempt_count integer;
BEGIN
  SELECT count(*), min(notification_id), min(attempt_count)
    INTO claimed_count, claimed_id, claimed_attempt_count
    FROM public.api_claim_fcm_delivery_batch(50, 600);

  IF claimed_count <> 1 OR claimed_id <> expected_notification_id THEN
    RAISE EXCEPTION 'A due failed attempt must be retried; count %, id %', claimed_count, claimed_id;
  END IF;
  IF claimed_attempt_count <> 2 THEN
    RAISE EXCEPTION 'A retry must increment attempt_count to 2; found %', claimed_attempt_count;
  END IF;
END;
$fcm_retry$;
RESET ROLE;

UPDATE public.fcm_delivery_attempts
   SET status = 'failed',
       attempt_count = 8,
       next_attempt_at = statement_timestamp() - interval '1 second'
 WHERE notification_id = current_setting('tacresq.test_fcm_notification_id')::bigint
   AND token = current_setting('tacresq.test_fcm_token');

SET LOCAL ROLE service_role;
DO $fcm_exhausted$
DECLARE
  claimed_count integer;
BEGIN
  SELECT count(*) INTO claimed_count
    FROM public.api_claim_fcm_delivery_batch(50, 600);
  IF claimed_count <> 0 THEN
    RAISE EXCEPTION 'Attempts at the retry ceiling must not be claimed again';
  END IF;
END;
$fcm_exhausted$;
RESET ROLE;

-- A crashed worker's expired lease may be reclaimed, but a claim already at
-- the eight-attempt ceiling must remain excluded even after its lease expires.
DO $fcm_lease_seed$
DECLARE
  fixture_profile_id bigint;
  stale_notification_id bigint;
  exhausted_notification_id bigint;
  fixture_token text := current_setting('tacresq.test_fcm_token');
BEGIN
  SELECT id INTO fixture_profile_id
    FROM public.profiles
   WHERE auth_user_id = 'f1000000-1111-4111-8111-000000000100';

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'Expired delivery lease', 'A crashed worker lease can be recovered.'
  ) RETURNING id INTO stale_notification_id;
  UPDATE public.user_notifications SET created_at = statement_timestamp() - interval '1 minute'
   WHERE id = stale_notification_id;

  INSERT INTO public.fcm_delivery_attempts (
    notification_id, profile_id, token, status, attempted_at, updated_at, attempt_count
  ) VALUES (
    stale_notification_id, fixture_profile_id, fixture_token, 'claimed',
    statement_timestamp() - interval '20 minutes',
    statement_timestamp() - interval '20 minutes',
    1
  );
  INSERT INTO public.fcm_delivery_attempts (notification_id, profile_id, token, status, attempt_count)
  VALUES (stale_notification_id, fixture_profile_id, current_setting('tacresq.test_fcm_other_device_token'), 'sent', 1);

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  ) VALUES (
    fixture_profile_id, NULL, 'incident_status_changed',
    'Expired attempt ceiling', 'This delivery has already exhausted retries.'
  ) RETURNING id INTO exhausted_notification_id;
  UPDATE public.user_notifications SET created_at = statement_timestamp() - interval '1 minute'
   WHERE id = exhausted_notification_id;

  INSERT INTO public.fcm_delivery_attempts (
    notification_id, profile_id, token, status, attempted_at, updated_at, attempt_count
  ) VALUES (
    exhausted_notification_id, fixture_profile_id, fixture_token, 'claimed',
    statement_timestamp() - interval '20 minutes',
    statement_timestamp() - interval '20 minutes',
    8
  );
  INSERT INTO public.fcm_delivery_attempts (notification_id, profile_id, token, status, attempt_count)
  VALUES (exhausted_notification_id, fixture_profile_id, current_setting('tacresq.test_fcm_other_device_token'), 'sent', 1);

  PERFORM set_config('tacresq.test_fcm_stale_notification_id', stale_notification_id::text, true);
END;
$fcm_lease_seed$;

SET LOCAL ROLE service_role;
DO $fcm_expired_lease$
DECLARE
  expected_notification_id bigint := current_setting('tacresq.test_fcm_stale_notification_id')::bigint;
  claimed_count integer;
  claimed_id bigint;
  claimed_attempt_count integer;
BEGIN
  SELECT count(*), min(notification_id), min(attempt_count)
    INTO claimed_count, claimed_id, claimed_attempt_count
    FROM public.api_claim_fcm_delivery_batch(50, 600);

  IF claimed_count <> 1 OR claimed_id <> expected_notification_id THEN
    RAISE EXCEPTION 'Only an expired lease below the retry ceiling must be reclaimed; count %, id %',
      claimed_count, claimed_id;
  END IF;
  IF claimed_attempt_count <> 2 THEN
    RAISE EXCEPTION 'Reclaiming an expired lease must increment attempt_count; found %', claimed_attempt_count;
  END IF;

  SELECT count(*) INTO claimed_count
    FROM public.api_claim_fcm_delivery_batch(50, 600);
  IF claimed_count <> 0 THEN
    RAISE EXCEPTION 'A reclaimed lease must be fresh and the exhausted lease must stay excluded';
  END IF;
END;
$fcm_expired_lease$;
RESET ROLE;

ROLLBACK;
SELECT 'PASS: FCM claims are service-role-only, delayed, per-device Realtime-aware, lease-protected, retry-aware, and skip read or terminal deliveries.' AS result;
