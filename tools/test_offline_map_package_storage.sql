-- Runtime RLS contract for the private, versioned offline map package bucket.
-- Run in the clean PostgreSQL migration replay; all fixture rows roll back.
BEGIN;

INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES
  ('00000000-0000-4000-8000-000000000211', 'offline-map-requester@example.test', '{"name":"Offline Map Requester","phone":"09171234567"}'::jsonb),
  ('00000000-0000-4000-8000-000000000212', 'offline-map-admin@example.test', '{"name":"Offline Map Admin","phone":"09171234568"}'::jsonb),
  ('00000000-0000-4000-8000-000000000213', 'offline-map-suspended@example.test', '{"name":"Offline Map Suspended","phone":"09171234569"}'::jsonb)
ON CONFLICT (id) DO NOTHING;

UPDATE public.profiles
   SET role = 'requester', account_status = 'active'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000211';

UPDATE public.profiles
   SET role = 'admin', account_status = 'active'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000212';

UPDATE public.profiles AS suspended_requester
   SET role = 'requester',
       account_status = 'suspended',
       suspended_at = statement_timestamp(),
       suspended_by = (
         SELECT id FROM public.profiles
          WHERE auth_user_id = '00000000-0000-4000-8000-000000000212'
       ),
       suspension_reason = 'Synthetic offline map storage authorization test'
 WHERE suspended_requester.auth_user_id = '00000000-0000-4000-8000-000000000213';

INSERT INTO storage.objects (bucket_id, name, metadata)
VALUES
  ('tacresq-map-packages', 'tacloban/manifest.json', '{"mimetype":"application/json","size":"256"}'::jsonb),
  ('tacresq-map-packages', 'tacloban/2026.12.10.1/tacloban-map.zip', '{"mimetype":"application/zip","size":"1024"}'::jsonb),
  ('tacresq-map-packages', 'tacloban/2026.12.10.1/valhalla_tiles.tar', '{"mimetype":"application/x-tar","size":"2048"}'::jsonb),
  ('tacresq-map-packages', 'tacloban/2026.12.10.1/valhalla-support.zip', '{"mimetype":"application/zip","size":"512"}'::jsonb),
  ('tacresq-map-packages', 'other/private-object.txt', '{"mimetype":"text/plain","size":"32"}'::jsonb);

SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000211', true);
SELECT set_config(
  'request.jwt.claims',
  '{"sub":"00000000-0000-4000-8000-000000000211","role":"authenticated"}',
  true
);
SELECT set_config('storage.operation', 'object.get_authenticated', true);

DO $offline_map_active_mobile_get$
DECLARE
  visible_count integer;
BEGIN
  SELECT count(*) INTO visible_count
    FROM storage.objects
   WHERE bucket_id = 'tacresq-map-packages';

  IF visible_count <> 4 THEN
    RAISE EXCEPTION 'Active mobile profile should GET only the manifest and three versioned artifacts; found %', visible_count;
  END IF;
END;
$offline_map_active_mobile_get$;

SELECT set_config('storage.operation', 'object.list', true);

DO $offline_map_no_listing$
DECLARE
  visible_count integer;
BEGIN
  SELECT count(*) INTO visible_count
    FROM storage.objects
   WHERE bucket_id = 'tacresq-map-packages';

  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Offline map bucket must not permit object listing; found % visible objects', visible_count;
  END IF;
END;
$offline_map_no_listing$;

SELECT set_config('storage.operation', 'object.get_authenticated', true);

DO $offline_map_no_client_upload$
BEGIN
  BEGIN
    INSERT INTO storage.objects (bucket_id, name, metadata)
    VALUES (
      'tacresq-map-packages',
      'tacloban/2026.12.10.1/client-upload.zip',
      '{"mimetype":"application/zip","size":"16"}'::jsonb
    );
    RAISE EXCEPTION 'Authenticated client unexpectedly uploaded an offline map artifact';
  EXCEPTION
    WHEN insufficient_privilege THEN
      NULL;
  END;
END;
$offline_map_no_client_upload$;

RESET ROLE;
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000212', true);
SELECT set_config(
  'request.jwt.claims',
  '{"sub":"00000000-0000-4000-8000-000000000212","role":"authenticated"}',
  true
);
SET LOCAL ROLE authenticated;

DO $offline_map_admin_denied$
DECLARE
  visible_count integer;
BEGIN
  SELECT count(*) INTO visible_count
    FROM storage.objects
   WHERE bucket_id = 'tacresq-map-packages';

  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Admin role must not receive mobile offline map package access';
  END IF;
END;
$offline_map_admin_denied$;

RESET ROLE;
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000213', true);
SELECT set_config(
  'request.jwt.claims',
  '{"sub":"00000000-0000-4000-8000-000000000213","role":"authenticated"}',
  true
);
SET LOCAL ROLE authenticated;

DO $offline_map_suspended_denied$
DECLARE
  visible_count integer;
BEGIN
  SELECT count(*) INTO visible_count
    FROM storage.objects
   WHERE bucket_id = 'tacresq-map-packages';

  IF visible_count <> 0 THEN
    RAISE EXCEPTION 'Suspended profile must not receive offline map package access';
  END IF;
END;
$offline_map_suspended_denied$;

RESET ROLE;

DO $offline_map_read_only_policy_inventory$
BEGIN
  IF EXISTS (
    SELECT 1
      FROM pg_catalog.pg_policy pol
     WHERE pol.polrelid = 'storage.objects'::regclass
       AND pol.polname = 'tacresq_offline_map_package_read'
       AND pol.polcmd <> 'r'
  ) THEN
    RAISE EXCEPTION 'Offline map package policy must remain SELECT-only';
  END IF;

  IF EXISTS (
    SELECT 1
      FROM pg_catalog.pg_policy pol
     WHERE pol.polrelid = 'storage.objects'::regclass
       AND pol.polpermissive IS TRUE
       AND pol.polcmd IN ('*', 'r', 'a', 'w')
       AND (0 = ANY(pol.polroles)
         OR 'authenticated'::regrole::oid = ANY(pol.polroles))
       AND pg_catalog.pg_get_expr(pol.polqual, pol.polrelid) LIKE '%tacresq-map-packages%'
       AND pol.polname <> 'tacresq_offline_map_package_read'
  ) THEN
    RAISE EXCEPTION 'An unreviewed permissive client policy applies to the offline map package bucket';
  END IF;
END;
$offline_map_read_only_policy_inventory$;

ROLLBACK;
