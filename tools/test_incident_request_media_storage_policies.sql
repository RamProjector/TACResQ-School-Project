-- End-to-end requester SOS media authorization against the Storage schema shim.
INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('00000000-0000-4000-8000-000000000170', 'request-media-requester-170@example.test',
   '{"name":"Media Requester","phone":"+63917000170","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000171', 'request-media-responder-171@example.test',
   '{"name":"Media Responder","phone":"+63917000171","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000172', 'request-media-dispatcher-172@example.test',
   '{"name":"Media Dispatcher","phone":"+63917000172","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000173', 'request-media-unrelated-173@example.test',
   '{"name":"Media Unrelated","phone":"+63917000173","role":"requester"}'::jsonb);

DO $request_media_fixture$
DECLARE
  requester_id bigint;
  responder_id bigint;
  dispatcher_id bigint;
  incident_id bigint;
BEGIN
  SELECT id INTO requester_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000170';
  SELECT id INTO responder_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000171';
  SELECT id INTO dispatcher_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000172';

  UPDATE public.profiles SET role = 'requester', duty_status = NULL WHERE id = requester_id;
  UPDATE public.profiles SET role = 'responder', duty_status = 'available' WHERE id = responder_id;
  UPDATE public.profiles SET role = 'dispatcher', duty_status = NULL WHERE id = dispatcher_id;

  INSERT INTO private.responder_presence (profile_id, session_id, last_seen_at)
  VALUES (responder_id, '10000000-0000-4000-8000-000000000171', statement_timestamp());

  INSERT INTO public.incidents (
    requester_id, type, description, latitude, longitude,
    location_recorded_at, location_source
  ) VALUES (
    requester_id, 'medical', 'Synthetic requester media authorization test',
    11.244, 125.003, now(), 'manual'
  ) RETURNING id INTO incident_id;

  PERFORM set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000172', true);
  PERFORM public.api_assign_incident_team(incident_id, ARRAY[responder_id]);

  PERFORM set_config('test.media_incident_id', incident_id::text, false);
  PERFORM set_config('test.media_requester_profile_id', requester_id::text, false);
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

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000170', false);
SET ROLE authenticated;

DO $request_media_authorization$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  requester_id bigint := private.tacresq_auth_profile_id();
  upload_id uuid := '00000000-0000-4000-8000-000000000174';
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
      v_incident_id, '00000000-0000-4000-8000-000000000175'::uuid,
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
      v_incident_id, '00000000-0000-4000-8000-000000000176'::uuid,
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
      'Requester media Storage authorization helper rejected reserved upload (role %, profile %, incident %, path %, reservation count %)',
      current_user,
      requester_id,
      v_incident_id,
      image_path,
      (SELECT count(*)
         FROM private.incident_media_upload_reservations r
        WHERE r.object_path = image_path
          AND r.profile_id = requester_id
          AND r.incident_id = v_incident_id
          AND r.consumed_at IS NULL
          AND r.expires_at > now());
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

RESET ROLE;

-- Dispatcher and assigned responder may read the incident media. An unrelated
-- account cannot read either the object or its metadata.
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000172', false);
SET ROLE authenticated;
DO $request_media_dispatcher_read$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000171', false);
SET ROLE authenticated;
DO $request_media_assignee_read$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000173', false);
SET ROLE authenticated;
DO $request_media_unrelated_denial$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
  denied boolean := false;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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
      v_incident_id, '00000000-0000-4000-8000-000000000177'::uuid,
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
       suspended_by = (SELECT id FROM public.profiles WHERE auth_user_id = '00000000-0000-4000-8000-000000000172'),
       suspension_reason = 'Synthetic requester media authorization test'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000170';

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000170', false);
SET ROLE authenticated;
DO $request_media_suspended_denial$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
  denied boolean := false;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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
      v_incident_id, '00000000-0000-4000-8000-000000000178'::uuid,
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

SELECT 'PASS: requester SOS media reservations, private uploads, authorized reads, idempotent finalization, limits, unrelated-account denial, and suspended-session denial' AS result;

     OR NOT private.tacresq_incident_media_upload_allows_insert(image_path, 'image/jpeg', 4) THEN
    RAISE EXCEPTION
      'Requester media reservation predicate rejected upload: role %, profile %, incident status %, path %, matching reservations %',
      private.tacresq_actor_role(),
      requester_id,
      (SELECT i.status FROM public.incidents i WHERE i.id = v_incident_id),
      image_path,
      (SELECT count(*) FROM private.incident_media_upload_reservations r
        WHERE r.object_path = image_path
          AND r.profile_id = requester_id
          AND r.incident_id = v_incident_id
          AND r.mime_type = 'image/jpeg'
          AND r.size_bytes = 4
          AND r.consumed_at IS NULL
          AND r.expires_at > now());
  END IF;

  -- A Storage upload must have an exact, live reservation and matching
  -- MIME/size metadata. The test shim models the final object INSERT.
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
  EXCEPTION WHEN unique_violation THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Requester media object path must not permit overwrite';
  END IF;
END;
$request_media_authorization$;

RESET ROLE;

-- Dispatcher and assigned responder may read the incident media. An unrelated
-- account cannot read either the object or its metadata.
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000172', false);
SET ROLE authenticated;
DO $request_media_dispatcher_read$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000171', false);
SET ROLE authenticated;
DO $request_media_assignee_read$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000173', false);
SET ROLE authenticated;
DO $request_media_unrelated_denial$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
  denied boolean := false;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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
      v_incident_id, '00000000-0000-4000-8000-000000000177'::uuid,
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
       suspended_by = (SELECT id FROM public.profiles WHERE auth_user_id = '00000000-0000-4000-8000-000000000172'),
       suspension_reason = 'Synthetic requester media authorization test'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000170';

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000170', false);
SET ROLE authenticated;
DO $request_media_suspended_denial$
DECLARE
  v_incident_id bigint := current_setting('test.media_incident_id')::bigint;
  object_path text;
  visible_count integer;
  denied boolean := false;
BEGIN
  object_path := format(
    '%s/%s/00000000-0000-4000-8000-000000000174.jpg',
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
      v_incident_id, '00000000-0000-4000-8000-000000000178'::uuid,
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

SELECT 'PASS: requester SOS media reservations, private uploads, authorized reads, idempotent finalization, limits, unrelated-account denial, and suspended-session denial' AS result;
