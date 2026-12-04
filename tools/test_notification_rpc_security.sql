-- Runtime security contract for the single-notification lookup used by push taps.
-- Runs only on the disposable PostgreSQL database created by migration replay.
BEGIN;

DO $notification_lookup_privileges$
DECLARE
  lookup_oid regprocedure := to_regprocedure('public.api_my_notification(bigint)');
  page_oid regprocedure := to_regprocedure('public.api_my_unread_notifications_page(integer,timestamp with time zone,bigint)');
  lookup_definer boolean;
  lookup_settings text[];
BEGIN
  IF lookup_oid IS NULL THEN
    RAISE EXCEPTION 'Caller-scoped notification lookup function is missing';
  END IF;
  IF NOT has_function_privilege('authenticated', lookup_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'authenticated must execute the caller-scoped notification lookup';
  END IF;
  IF has_function_privilege('anon', lookup_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'anon/PUBLIC must not execute the caller-scoped notification lookup';
  END IF;
  SELECT prosecdef, proconfig INTO lookup_definer, lookup_settings
    FROM pg_proc WHERE oid = lookup_oid;
  IF lookup_definer IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'Notification lookup must remain SECURITY DEFINER';
  END IF;
  IF NOT (coalesce(lookup_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']) THEN
    RAISE EXCEPTION 'Notification lookup must pin search_path to pg_catalog';
  END IF;
  IF page_oid IS NULL
     OR NOT has_function_privilege('authenticated', page_oid, 'EXECUTE')
     OR has_function_privilege('anon', page_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Unread notification page RPC must be authenticated-only';
  END IF;
  IF has_table_privilege('authenticated', 'public.user_notifications', 'SELECT') THEN
    RAISE EXCEPTION 'authenticated must not bypass the protected notification RPC';
  END IF;
END;
$notification_lookup_privileges$;

INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('a1600000-1111-4111-8111-000000000160', 'notification-lookup-owner@example.test', '{"name":"Notification Lookup Owner","phone":"+639170000160"}'),
  ('a1610000-1111-4111-8111-000000000161', 'notification-lookup-outsider@example.test', '{"name":"Notification Lookup Outsider","phone":"+639170000161"}');

UPDATE public.profiles SET role = 'dispatcher', duty_status = NULL
 WHERE auth_user_id = 'a1600000-1111-4111-8111-000000000160';

-- Create a real pending incident as the second test account. The dispatcher
-- notification trigger creates its normal alert; mark that generated inbox row
-- read so the generic unread-pagination fixture remains isolated.
SELECT set_config('request.jwt.claim.sub', 'a1610000-1111-4111-8111-000000000161', true);
SET LOCAL ROLE authenticated;
DO $seed_pending_incident$
DECLARE
  incident_result jsonb;
BEGIN
  incident_result := public.api_create_incident_v4(
    'medical'::text,
    'Notification acknowledgement active-page fixture'::text,
    11.243::double precision,
    125.004::double precision,
    10.0::real,
    'Park entrance'::text,
    now(),
    'gps'::text,
    '00000000-0000-4000-8000-000000000161'::uuid
  );
  PERFORM set_config('tacresq.test_incident_id', incident_result->>'id', true);
END;
$seed_pending_incident$;
RESET ROLE;
UPDATE public.user_notifications
   SET read_at = now()
 WHERE recipient_user_id = (
       SELECT id FROM public.profiles
        WHERE auth_user_id = 'a1600000-1111-4111-8111-000000000160'
     )
   AND incident_id = current_setting('tacresq.test_incident_id')::bigint
   AND event_type = 'incident_request_created';

INSERT INTO public.user_notifications (
  recipient_user_id, incident_id, event_type, title, body
)
SELECT p.id, NULL, 'incident_status_changed', 'Disposable notification lookup', 'Private notification lookup test.'
  FROM public.profiles p
 WHERE p.auth_user_id = 'a1600000-1111-4111-8111-000000000160';

INSERT INTO public.user_notifications (
  recipient_user_id, incident_id, event_type, title, body
)
SELECT p.id, NULL, 'incident_assigned', 'Second unread notification', 'Second unread page test.'
  FROM public.profiles p
 WHERE p.auth_user_id = 'a1600000-1111-4111-8111-000000000160';

INSERT INTO public.user_notifications (
  recipient_user_id, incident_id, event_type, title, body, read_at
)
SELECT p.id, NULL, 'incident_status_changed', 'Already read notification', 'This row must not enter unread pages.', now()
  FROM public.profiles p
 WHERE p.auth_user_id = 'a1600000-1111-4111-8111-000000000160';

SELECT set_config(
  'tacresq.test_notification_id',
  (
    SELECT n.id::text
      FROM public.user_notifications n
      JOIN public.profiles p ON p.id = n.recipient_user_id
     WHERE p.auth_user_id = 'a1600000-1111-4111-8111-000000000160'
       AND n.title = 'Disposable notification lookup'
     LIMIT 1
  ),
  true
);
UPDATE public.user_notifications
   SET read_at = now(),
       title = 'Emergency acknowledgement test',
       body = 'Human acknowledgement must be independent from read state.'
 WHERE recipient_user_id = (
       SELECT id FROM public.profiles
        WHERE auth_user_id = 'a1600000-1111-4111-8111-000000000160'
     )
   AND incident_id = current_setting('tacresq.test_incident_id')::bigint
   AND event_type = 'incident_request_created';

SELECT set_config(
  'tacresq.test_emergency_notification_id',
  (SELECT id::text FROM public.user_notifications WHERE title = 'Emergency acknowledgement test' LIMIT 1),
  true
);
SELECT set_config('request.jwt.claim.sub', 'a1600000-1111-4111-8111-000000000160', true);
SET LOCAL ROLE authenticated;
DO $owner_can_read$
DECLARE
  notification_id bigint;
  payload jsonb;
  first_page jsonb;
  second_page jsonb;
  third_page jsonb;
  first_page_id bigint;
  first_page_created_at timestamptz;
  second_page_id bigint;
  second_page_created_at timestamptz;
  emergency_id bigint;
  emergency_payload jsonb;
  emergency_read_at timestamptz;
  active_alerts jsonb;
BEGIN
  notification_id := current_setting('tacresq.test_notification_id')::bigint;
  payload := public.api_my_notification(notification_id);
  IF payload IS NULL OR payload->>'id' IS DISTINCT FROM notification_id::text THEN
    RAISE EXCEPTION 'The notification owner must receive their exact notification row';
  END IF;
  IF payload->>'title' IS DISTINCT FROM 'Disposable notification lookup' THEN
    RAISE EXCEPTION 'The notification owner received an unexpected payload';
  END IF;

  first_page := public.api_my_unread_notifications_page(1, NULL, NULL);
  IF jsonb_array_length(first_page) <> 1 OR first_page->0->>'read_at' IS NOT NULL THEN
    RAISE EXCEPTION 'Unread page must return one unread row only';
  END IF;
  first_page_id := (first_page->0->>'id')::bigint;
  first_page_created_at := (first_page->0->>'created_at')::timestamptz;

  second_page := public.api_my_unread_notifications_page(1, first_page_created_at, first_page_id);
  IF jsonb_array_length(second_page) <> 1 OR second_page->0->>'read_at' IS NOT NULL THEN
    RAISE EXCEPTION 'Composite cursor must return the next unread row';
  END IF;
  second_page_id := (second_page->0->>'id')::bigint;
  second_page_created_at := (second_page->0->>'created_at')::timestamptz;
  IF second_page_id = first_page_id THEN
    RAISE EXCEPTION 'Keyset paging repeated the first notification';
  END IF;

  third_page := public.api_my_unread_notifications_page(10, second_page_created_at, second_page_id);
  IF jsonb_array_length(third_page) <> 0 THEN
    RAISE EXCEPTION 'Read notifications or already paged rows leaked into the unread cursor';
  END IF;

  emergency_id := current_setting('tacresq.test_emergency_notification_id')::bigint;
  emergency_payload := public.api_my_notification(emergency_id);
  emergency_read_at := (emergency_payload->>'read_at')::timestamptz;
  IF emergency_read_at IS NULL THEN
    RAISE EXCEPTION 'The acknowledgement test must begin with a read-but-unacknowledged emergency alert';
  END IF;
  active_alerts := public.api_my_unacknowledged_emergency_alerts_page(100, NULL, NULL);
  IF NOT EXISTS (
    SELECT 1 FROM jsonb_array_elements(active_alerts) AS alert(value)
     WHERE alert.value->>'id' = emergency_id::text
       AND alert.value->>'read_at' IS NOT NULL
  ) THEN
    RAISE EXCEPTION 'A read-but-unacknowledged pending dispatcher alert must remain in the active alert page';
  END IF;
  IF public.api_ack_emergency_notification(emergency_id) IS DISTINCT FROM true
     OR public.api_ack_emergency_notification(emergency_id) IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'Owner emergency acknowledgement must succeed and be idempotent';
  END IF;
  emergency_payload := public.api_my_notification(emergency_id);
  IF emergency_payload->>'acknowledged_at' IS NULL
     OR (emergency_payload->>'read_at')::timestamptz IS DISTINCT FROM emergency_read_at THEN
    RAISE EXCEPTION 'Human acknowledgement must preserve the existing notification read timestamp';
  END IF;
  active_alerts := public.api_my_unacknowledged_emergency_alerts_page(100, NULL, NULL);
  IF EXISTS (
    SELECT 1 FROM jsonb_array_elements(active_alerts) AS alert(value)
     WHERE alert.value->>'id' = emergency_id::text
  ) THEN
    RAISE EXCEPTION 'An explicitly acknowledged alert must leave the active emergency alert page';
  END IF;

  BEGIN
    PERFORM public.api_my_unread_notifications_page(10, first_page_created_at, NULL);
    RAISE EXCEPTION 'Incomplete unread cursor was unexpectedly accepted';
  EXCEPTION WHEN SQLSTATE '22023' THEN
    NULL;
  END;
END;
$owner_can_read$;

SELECT set_config('request.jwt.claim.sub', 'a1610000-1111-4111-8111-000000000161', true);
DO $outsider_cannot_read$
DECLARE
  notification_id bigint;
  payload jsonb;
BEGIN
  notification_id := current_setting('tacresq.test_notification_id')::bigint;
  payload := public.api_my_notification(notification_id);
  IF payload IS NOT NULL THEN
    RAISE EXCEPTION 'A different authenticated profile must not read this notification';
  END IF;
  payload := public.api_my_unread_notifications_page(10, NULL, NULL);
  IF payload IS DISTINCT FROM '[]'::jsonb THEN
    RAISE EXCEPTION 'A different authenticated profile must not see another profile unread notifications';
  END IF;
  IF public.api_ack_emergency_notification(current_setting('tacresq.test_emergency_notification_id')::bigint) IS DISTINCT FROM false THEN
    RAISE EXCEPTION 'A different authenticated profile must not acknowledge another profile emergency alert';
  END IF;
END;
$outsider_cannot_read$;

RESET ROLE;
ROLLBACK;

SELECT 'PASS: notification lookup, unread paging, human emergency acknowledgement, owner isolation, idempotency, and read/acknowledgement separation.' AS result;
