-- End-to-end requester SOS media authorization against the Storage schema shim.
INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('00000000-0000-4000-8000-000000000280', 'request-media-requester-170@example.test',
   '{"name":"Media Requester","phone":"+63917000170","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000281', 'request-media-responder-171@example.test',
   '{"name":"Media Responder","phone":"+63917000171","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000282', 'request-media-dispatcher-172@example.test',
   '{"name":"Media Dispatcher","phone":"+63917000172","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000283', 'request-media-unrelated-173@example.test',
   '{"name":"Media Unrelated","phone":"+63917000173","role":"requester"}'::jsonb);
INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('00000000-0000-4000-8000-000000000285', 'request-media-edit-requester-175@example.test',
   '{"name":"Media Edit Requester","phone":"+63917000175","role":"requester"}'::jsonb);
INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('00000000-0000-4000-8000-000000000286', 'request-media-race-responder-176@example.test',
   '{"name":"Media Race Responder","phone":"+63917000176","role":"responder"}'::jsonb);

DO $request_media_fixture$
DECLARE
  requester_id bigint;
  responder_id bigint;
  dispatcher_id bigint;
  incident_id bigint;
  edit_incident_id bigint;
  edit_requester_id bigint;
  race_responder_id bigint;
BEGIN
  SELECT id INTO requester_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000280';
  SELECT id INTO responder_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000281';
  SELECT id INTO dispatcher_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000282';
  SELECT id INTO edit_requester_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000285';
  SELECT id INTO race_responder_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000286';

  UPDATE public.profiles SET role = 'requester', duty_status = NULL WHERE id = requester_id;
  UPDATE public.profiles SET role = 'requester', duty_status = NULL WHERE id = edit_requester_id;
  UPDATE public.profiles SET role = 'responder', duty_status = 'available' WHERE id = responder_id;
  UPDATE public.profiles SET role = 'responder', duty_status = 'available' WHERE id = race_responder_id;
  UPDATE public.profiles SET role = 'dispatcher', duty_status = NULL WHERE id = dispatcher_id;

  INSERT INTO private.responder_presence (profile_id, session_id, last_seen_at)
  VALUES (responder_id, '10000000-0000-4000-8000-000000000281', statement_timestamp());
  INSERT INTO private.responder_presence (profile_id, session_id, last_seen_at)
  VALUES (race_responder_id, '10000000-0000-4000-8000-000000000286', statement_timestamp());

  INSERT INTO public.incidents (
    requester_id, type, description, latitude, longitude,
    location_recorded_at, location_source
  ) VALUES (
    requester_id, 'medical', 'Synthetic requester media authorization test',
    11.244, 125.003, now(), 'manual'
  ) RETURNING id INTO incident_id;

  INSERT INTO public.incidents (
    requester_id, type, description, latitude, longitude,
    location_recorded_at, location_source
  ) VALUES (
    edit_requester_id, 'medical', 'Synthetic pending requester media edit test',
    11.245, 125.004, now(), 'manual'
  ) RETURNING id INTO edit_incident_id;

  PERFORM set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000282', true);
  PERFORM public.api_assign_incident_team(incident_id, ARRAY[responder_id]);

  PERFORM set_config('test.media_incident_id', incident_id::text, false);
  PERFORM set_config('test.media_requester_profile_id', requester_id::text, false);
  PERFORM set_config('test.media_edit_incident_id', edit_incident_id::text, false);
  PERFORM set_config('test.media_edit_requester_profile_id', edit_requester_id::text, false);
  PERFORM set_config('test.media_edit_race_responder_profile_id', race_responder_id::text, false);
  PERFORM set_config('test.media_responder_profile_id', responder_id::text, false);
END;
$request_media_fixture$;

DO $request_media_bucket_contract$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM storage.buckets
     WHERE id = 'incident-request-media'
       AND public IS FALSE
       AND file_size_limit = 52428800
       AND allowed_mime_types = ARRAY[
         'image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm'
       ]::text[]
  ) THEN
    RAISE EXCEPTION 'Requester media bucket must be private and bounded to the reviewed MIME types and 50 MiB ceiling';
  END IF;

  IF has_table_privilege('anon', 'public.incident_media_attachments', 'SELECT')
     OR has_table_privilege('authenticated', 'public.incident_media_attachments', 'INSERT')
     OR has_table_privilege('authenticated', 'public.incident_media_attachments', 'UPDATE')
     OR has_table_privilege('authenticated', 'public.incident_media_attachments', 'DELETE') THEN
    RAISE EXCEPTION 'Media metadata must be client read-only and unavailable to anon';
  END IF;
END;
$request_media_bucket_contract$;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000280', false);
SET ROLE authenticated;

DO $request_media_authorization$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  requester_id bigint := private.tacresq_auth_profile_id();
  upload_id uuid := '00000000-0000-4000-8000-000000000284';
  reservation jsonb;
  retry_reservation jsonb;
  finalized jsonb;
  retry_finalized jsonb;
  image_path text;
  visible_count integer;
  denied boolean;
BEGIN
  image_path := format(
    '%s/%s/%s.jpg', v_incident_id, requester_id, upload_id
  );

  reservation := public.api_reserve_incident_media_upload(
    v_incident_id, upload_id, 'image/jpeg', 4
  );
  IF reservation->>'object_path' IS DISTINCT FROM image_path
     OR reservation->'consumed' IS DISTINCT FROM 'false'::jsonb
     OR reservation->>'reservation_id' IS NULL THEN
    RAISE EXCEPTION 'Requester media reservation returned unexpected result: %', reservation;
  END IF;

  retry_reservation := public.api_reserve_incident_media_upload(
    v_incident_id, upload_id, 'image/jpeg', 4
  );
  IF retry_reservation->>'reservation_id' IS DISTINCT FROM reservation->>'reservation_id' THEN
    RAISE EXCEPTION 'Requester media reservation retry must preserve its operation identity';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000285'::uuid,
      'application/pdf', 4
    );
  EXCEPTION WHEN invalid_parameter_value THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Unsupported requester media MIME type must be rejected';
  END IF;
  denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000299'::uuid,
      NULL, 4
    );
  EXCEPTION WHEN invalid_parameter_value THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Null initial media MIME type must be rejected';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000286'::uuid,
      'video/mp4', 52428801
    );
  EXCEPTION WHEN invalid_parameter_value THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Requester video above the 50 MiB ceiling must be rejected';
  END IF;

  -- Diagnose the same authorization helper used by the Storage INSERT
  -- policy before attempting the object write.
  IF NOT private.tacresq_incident_media_upload_allows_insert(
    image_path, 'image/jpeg', 4
  ) THEN
    RAISE EXCEPTION
      'Requester media Storage authorization helper rejected reserved upload (role %, profile %, incident %, path %)',
      current_user,
      requester_id,
      v_incident_id,
      image_path;
  END IF;

  INSERT INTO storage.objects (bucket_id, name, metadata)
  VALUES (
    'incident-request-media',
    image_path,
    '{"mimetype":"image/jpeg","size":"4"}'::jsonb
  );

  finalized := public.api_finalize_incident_media_upload(
    (reservation->>'reservation_id')::uuid
  );
  IF finalized->>'storage_path' IS DISTINCT FROM image_path
     OR finalized->>'media_kind' IS DISTINCT FROM 'image'
     OR finalized->>'mime_type' IS DISTINCT FROM 'image/jpeg'
     OR finalized->>'size_bytes' IS DISTINCT FROM '4' THEN
    RAISE EXCEPTION 'Requester media finalization returned unexpected metadata: %', finalized;
  END IF;

  retry_finalized := public.api_finalize_incident_media_upload(
    (reservation->>'reservation_id')::uuid
  );
  IF retry_finalized->>'attachment_id' IS DISTINCT FROM finalized->>'attachment_id' THEN
    RAISE EXCEPTION 'Requester media finalization must be idempotent';
  END IF;

  SELECT count(*) INTO visible_count
    FROM storage.objects
   WHERE bucket_id = 'incident-request-media'
     AND name = image_path;
  IF visible_count <> 1 THEN
    RAISE EXCEPTION 'Requester must be able to read their own incident media';
  END IF;

  SELECT count(*) INTO visible_count
    FROM public.incident_media_attachments a
   WHERE a.incident_id = v_incident_id;
  IF visible_count <> 1 THEN
    RAISE EXCEPTION 'Requester must be able to read authorized media metadata';
  END IF;

  -- A duplicate upload path cannot overwrite the original object.
  denied := false;
  BEGIN
    INSERT INTO storage.objects (bucket_id, name, metadata)
    VALUES (
      'incident-request-media',
      image_path,
      '{"mimetype":"image/jpeg","size":"4"}'::jsonb
    );
  EXCEPTION WHEN insufficient_privilege OR unique_violation THEN
    -- Storage RLS can reject the duplicate before the unique index is reached.
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Requester media object path must not permit overwrite';
  END IF;
END;
$request_media_authorization$;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000285', false);

DO $request_media_edit_authorization$
DECLARE
  v_incident_id bigint := current_setting('test.media_edit_incident_id')::bigint;
  v_assigned_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  v_requester_id bigint := private.tacresq_auth_profile_id();
  v_first_id uuid := '00000000-0000-4000-8000-000000000288';
  v_replacement_id uuid := '00000000-0000-4000-8000-000000000289';
  v_first_reservation jsonb;
  v_replacement_reservation jsonb;
  v_retry_replacement_reservation jsonb;
  v_race_reservation jsonb;
  v_first_attachment jsonb;
  v_replacement_attachment jsonb;
  v_first_path text;
  v_replacement_path text;
  v_race_path text;
  v_visible_count integer;
  v_denied boolean;
  v_index integer;
  v_client_id uuid;
BEGIN
  -- An assigned incident remains eligible for initial-upload continuity, not edits.
  v_denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_edit_upload(
      v_assigned_incident_id, '00000000-0000-4000-8000-000000000287'::uuid,
      'image/jpeg', 4, NULL
    );
  EXCEPTION WHEN insufficient_privilege THEN
    v_denied := true;
  END;
  IF NOT v_denied THEN
    RAISE EXCEPTION 'Requester media edits must be rejected after assignment';
  END IF;

  v_denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_edit_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000300'::uuid,
      NULL, 4, NULL
    );
  EXCEPTION WHEN invalid_parameter_value THEN
    v_denied := true;
  END;
  IF NOT v_denied THEN
    RAISE EXCEPTION 'Null media edit MIME type must be rejected';
  END IF;

  v_first_reservation := public.api_reserve_incident_media_edit_upload(
    v_incident_id, v_first_id, 'image/jpeg', 4, NULL
  );
  v_first_path := v_first_reservation->>'object_path';
  IF v_first_path IS DISTINCT FROM format('%s/%s/%s.jpg', v_incident_id, v_requester_id, v_first_id)
     OR v_first_reservation->>'reservation_id' IS NULL
     OR v_first_reservation->'consumed' IS DISTINCT FROM 'false'::jsonb THEN
    RAISE EXCEPTION 'Pending requester media add reservation returned unexpected data: %', v_first_reservation;
  END IF;
  IF NOT private.tacresq_incident_media_upload_allows_insert(v_first_path, 'image/jpeg', 4) THEN
    RAISE EXCEPTION 'Storage INSERT helper rejected a valid pending media edit reservation';
  END IF;
  INSERT INTO storage.objects (bucket_id, name, metadata)
  VALUES ('incident-request-media', v_first_path, '{"mimetype":"image/jpeg","size":"4"}'::jsonb);
  v_first_attachment := public.api_finalize_incident_media_edit_upload(
    (v_first_reservation->>'reservation_id')::uuid
  );
  IF v_first_attachment->>'storage_path' IS DISTINCT FROM v_first_path THEN
    RAISE EXCEPTION 'Pending requester media add did not finalize to the reserved object';
  END IF;

  v_replacement_reservation := public.api_reserve_incident_media_edit_upload(
    v_incident_id, v_replacement_id, 'image/jpeg', 4,
    (v_first_attachment->>'attachment_id')::uuid
  );
  v_replacement_path := v_replacement_reservation->>'object_path';
  INSERT INTO storage.objects (bucket_id, name, metadata)
  VALUES ('incident-request-media', v_replacement_path, '{"mimetype":"image/jpeg","size":"4"}'::jsonb);
  v_replacement_attachment := public.api_finalize_incident_media_edit_upload(
    (v_replacement_reservation->>'reservation_id')::uuid
  );
  IF v_replacement_attachment->>'storage_path' IS DISTINCT FROM v_replacement_path THEN
    RAISE EXCEPTION 'Requester media replacement did not finalize to the reserved object';
  END IF;
  v_retry_replacement_reservation := public.api_reserve_incident_media_edit_upload(
    v_incident_id, v_replacement_id, 'image/jpeg', 4,
    (v_first_attachment->>'attachment_id')::uuid
  );
  IF v_retry_replacement_reservation->>'reservation_id'
       IS DISTINCT FROM v_replacement_reservation->>'reservation_id'
     OR v_retry_replacement_reservation->'consumed' IS DISTINCT FROM 'true'::jsonb THEN
    RAISE EXCEPTION 'Replacement reservation retry must remain idempotent after finalization';
  END IF;

  SELECT count(*) INTO v_visible_count
    FROM public.incident_media_attachments
   WHERE incident_id = v_incident_id;
  IF v_visible_count <> 1 THEN
    RAISE EXCEPTION 'Replacement must expose exactly one active attachment, found %', v_visible_count;
  END IF;

  IF public.api_remove_incident_media_attachment(
    (v_replacement_attachment->>'attachment_id')::uuid
  ) IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'Requester media soft removal was not acknowledged';
  END IF;
  SELECT count(*) INTO v_visible_count
    FROM public.incident_media_attachments
   WHERE incident_id = v_incident_id;
  IF v_visible_count <> 0 THEN
    RAISE EXCEPTION 'Soft-removed requester media must disappear from the active attachment view';
  END IF;
  SELECT count(*) INTO v_visible_count
    FROM storage.objects
   WHERE bucket_id = 'incident-request-media' AND name = v_replacement_path;
  IF v_visible_count <> 0 THEN
    RAISE EXCEPTION 'Soft-removed media must no longer be readable through Storage';
  END IF;

  -- Simulate assignment after upload but before finalization. The object remains
  -- private/orphaned and must never become an attachment after dispatch takes over.
  v_race_reservation := public.api_reserve_incident_media_edit_upload(
    v_incident_id, '00000000-0000-4000-8000-000000000297'::uuid,
    'image/jpeg', 4, NULL
  );
  v_race_path := v_race_reservation->>'object_path';
  INSERT INTO storage.objects (bucket_id, name, metadata)
  VALUES ('incident-request-media', v_race_path, '{"mimetype":"image/jpeg","size":"4"}'::jsonb);
  PERFORM set_config(
    'test.media_edit_race_reservation_id',
    v_race_reservation->>'reservation_id',
    false
  );
  PERFORM set_config('test.media_edit_race_path', v_race_path, false);
  PERFORM set_config('test.media_edit_replacement_path', v_replacement_path, false);

  -- Reservation locking serializes the five-item quota, including parallel adds.
  -- The pre-existing race reservation counts as one of the five.
  FOR v_index IN 1..4 LOOP
    v_client_id := ('00000000-0000-4000-8000-' || lpad((290 + v_index)::text, 12, '0'))::uuid;
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, v_client_id, 'image/jpeg', 4
    );
  END LOOP;
  v_denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_edit_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000296'::uuid,
      'image/jpeg', 4, NULL
    );
  EXCEPTION WHEN program_limit_exceeded THEN
    v_denied := true;
  END;
  IF NOT v_denied THEN
    RAISE EXCEPTION 'Requester edit reservations must count in-flight initial uploads against the shared five-file ceiling';
  END IF;
  v_denied := false;
  BEGIN
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000298'::uuid,
      'image/jpeg', 4
    );
  EXCEPTION WHEN program_limit_exceeded THEN
    v_denied := true;
  END;
  IF NOT v_denied THEN
    RAISE EXCEPTION 'Initial reservations must count in-flight edit uploads against the shared five-file ceiling';
  END IF;
END;
$request_media_edit_authorization$;

RESET ROLE;

DO $media_storage_retention$
DECLARE
  v_visible_count integer;
BEGIN
  SELECT count(*) INTO v_visible_count
    FROM storage.objects
   WHERE bucket_id = 'incident-request-media'
     AND name IN (
       current_setting('test.media_edit_race_path'),
       current_setting('test.media_edit_replacement_path')
     );
  IF v_visible_count <> 2 THEN
    RAISE EXCEPTION 'Soft-removed and unfinalized media objects must be retained privately for controlled retention';
  END IF;
END;
$media_storage_retention$;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000282', false);
SET ROLE authenticated;
DO $request_media_assignment_race$
DECLARE
  v_incident_id bigint := current_setting('test.media_edit_incident_id')::bigint;
  v_responder_id bigint := current_setting('test.media_edit_race_responder_profile_id')::bigint;
BEGIN
  PERFORM public.api_assign_incident_team(v_incident_id, ARRAY[v_responder_id]);
END;
$request_media_assignment_race$;
RESET ROLE;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000285', false);
SET ROLE authenticated;
DO $request_media_finalize_after_assignment$
DECLARE
  v_incident_id bigint := current_setting('test.media_edit_incident_id')::bigint;
  v_reservation_id uuid := current_setting('test.media_edit_race_reservation_id')::uuid;
  v_path text := current_setting('test.media_edit_race_path');
  v_denied boolean := false;
  v_visible_count integer;
BEGIN
  BEGIN
    PERFORM public.api_finalize_incident_media_edit_upload(v_reservation_id);
  EXCEPTION WHEN insufficient_privilege THEN
    v_denied := true;
  END;
  IF NOT v_denied THEN
    RAISE EXCEPTION 'Media edit finalization must be rejected if dispatch assigns the incident during upload';
  END IF;
  SELECT count(*) INTO v_visible_count
    FROM public.incident_media_attachments WHERE incident_id = v_incident_id;
  IF v_visible_count <> 0 THEN
    RAISE EXCEPTION 'A media upload racing with assignment must not become a visible attachment';
  END IF;
  SELECT count(*) INTO v_visible_count
    FROM storage.objects
   WHERE bucket_id = 'incident-request-media' AND name = v_path;
  IF v_visible_count <> 0 THEN
    RAISE EXCEPTION 'An unfinalized assignment-race upload must not be readable through Storage';
  END IF;
END;
$request_media_finalize_after_assignment$;
RESET ROLE;

-- Dispatcher and assigned responder may read the incident media. An unrelated
-- account cannot read either the object or its metadata.
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000282', false);
SET ROLE authenticated;
DO $request_media_dispatcher_read$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000284.jpg',
    v_incident_id, current_setting('test.media_requester_profile_id')
  );
  SELECT count(*) INTO visible_count FROM storage.objects
   WHERE bucket_id = 'incident-request-media' AND name = object_path;
  IF visible_count <> 1 THEN
    RAISE EXCEPTION 'Dispatcher must be able to read incident media';
  END IF;
END;
$request_media_dispatcher_read$;
RESET ROLE;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000281', false);
SET ROLE authenticated;
DO $request_media_assignee_read$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000284.jpg',
    v_incident_id, current_setting('test.media_requester_profile_id')
  );
  SELECT count(*) INTO visible_count FROM storage.objects
   WHERE bucket_id = 'incident-request-media' AND name = object_path;
  IF visible_count <> 1 THEN
    RAISE EXCEPTION 'Assigned responder must be able to read incident media';
  END IF;
END;
$request_media_assignee_read$;
RESET ROLE;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000283', false);
SET ROLE authenticated;
DO $request_media_unrelated_denial$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
  denied boolean := false;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000284.jpg',
    v_incident_id, current_setting('test.media_requester_profile_id')
  );
  SELECT count(*) INTO visible_count FROM storage.objects
   WHERE bucket_id = 'incident-request-media' AND name = object_path;
  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Unrelated requester must not read incident media';
  END IF;

  SELECT count(*) INTO visible_count FROM public.incident_media_attachments a
   WHERE a.incident_id = v_incident_id;
  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Unrelated requester must not read incident media metadata';
  END IF;

  BEGIN
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000287'::uuid,
      'image/jpeg', 4
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Unrelated requester must not reserve media for another incident';
  END IF;
END;
$request_media_unrelated_denial$;
RESET ROLE;

-- Suspended accounts with a still-valid JWT must lose both metadata/object read
-- access and the ability to create new upload reservations.
SELECT set_config('request.jwt.claim.sub', '', false);
UPDATE public.profiles
   SET account_status = 'suspended',
       suspended_at = now(),
       suspended_by = (SELECT id FROM public.profiles WHERE auth_user_id = '00000000-0000-4000-8000-000000000282'),
       suspension_reason = 'Synthetic requester media authorization test'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000280';

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000280', false);
SET ROLE authenticated;
DO $request_media_suspended_denial$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
  denied boolean := false;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000284.jpg',
    v_incident_id, current_setting('test.media_requester_profile_id')
  );
  SELECT count(*) INTO visible_count FROM storage.objects
   WHERE bucket_id = 'incident-request-media' AND name = object_path;
  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Suspended requester must not download incident media';
  END IF;

  SELECT count(*) INTO visible_count FROM public.incident_media_attachments a
   WHERE a.incident_id = v_incident_id;
  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Suspended requester must not read incident media metadata';
  END IF;

  BEGIN
    PERFORM public.api_reserve_incident_media_upload(
      v_incident_id, '00000000-0000-4000-8000-000000000288'::uuid,
      'image/jpeg', 4
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Suspended requester must not reserve additional incident media';
  END IF;
END;
$request_media_suspended_denial$;
RESET ROLE;

DO $media_read_authorization_contract$
DECLARE
  v_function_definition text;
  v_policy_expression text;
BEGIN
  SELECT pg_get_functiondef(
    'private.tacresq_auth_can_access_incident_media(bigint)'::regprocedure
  ) INTO v_function_definition;

  IF v_function_definition IS NULL
     OR upper(v_function_definition) LIKE '%FOR SHARE%'
     OR upper(v_function_definition) LIKE '%FOR UPDATE%' THEN
    RAISE EXCEPTION
      'Incident media read authorization must not acquire row locks in read-only Storage/PostgREST transactions';
  END IF;

  SELECT qual INTO v_policy_expression
    FROM pg_policies
   WHERE schemaname = 'storage'
     AND tablename = 'objects'
     AND policyname = 'tacresq_incident_request_media_read';

  IF v_policy_expression IS NULL
     OR position('[.]' IN v_policy_expression) = 0
     OR position('tacresq_auth_can_access_incident_media' IN v_policy_expression) = 0 THEN
    RAISE EXCEPTION
      'Private media Storage SELECT policy must use the literal-dot path matcher and participant authorization helper';
  END IF;
END;
$media_read_authorization_contract$;

SELECT 'PASS: requester SOS media reservations, private uploads, authorized reads, idempotent finalization, limits, unrelated-account denial, and suspended-session denial' AS result;

SELECT 'PASS: requester media edit add/replace/remove, shared five-file quota, assignment-race rejection, and retained-but-unreadable Storage objects' AS result;
