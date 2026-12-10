-- Private, read-only delivery for versioned Tacloban PMTiles and Valhalla packages.
-- The app downloads known object paths only; it never lists or uploads this bucket.
-- CI publishes immutable versioned artifacts with the service-role secret.
INSERT INTO storage.buckets (
  id,
  name,
  public,
  file_size_limit,
  allowed_mime_types,
  versioning_status
)
VALUES (
  'tacresq-map-packages',
  'tacresq-map-packages',
  false,
  52428800,
  ARRAY['application/json', 'application/zip', 'application/x-tar']::text[],
  'disabled'
)
ON CONFLICT (id) DO NOTHING;

DO $offline_map_bucket_configuration$
BEGIN
  IF NOT EXISTS (
    SELECT 1
      FROM storage.buckets
     WHERE id = 'tacresq-map-packages'
       AND name = 'tacresq-map-packages'
       AND public IS FALSE
       AND file_size_limit = 52428800
       AND allowed_mime_types = ARRAY[
         'application/json',
         'application/zip',
         'application/x-tar'
       ]::text[]
  ) THEN
    RAISE EXCEPTION
      'The tacresq-map-packages bucket must remain private, limited to 50 MiB per object, and restricted to JSON, ZIP, and TAR artifacts';
  END IF;
END;
$offline_map_bucket_configuration$;

DROP POLICY IF EXISTS tacresq_offline_map_package_read ON storage.objects;

CREATE POLICY tacresq_offline_map_package_read
ON storage.objects
FOR SELECT
TO authenticated
USING (
  bucket_id = 'tacresq-map-packages'
  AND storage.allow_only_operation('object.get_authenticated')
  AND private.tacresq_auth_profile_id() IS NOT NULL
  AND private.tacresq_actor_role() IN ('requester', 'responder', 'driver', 'dispatcher')
  AND (
    name = 'tacloban/manifest.json'
    OR name ~ '^tacloban/[0-9]{4}[.][0-9]{2}[.][0-9]{2}[.][0-9]+/(tacloban-map[.]zip|valhalla_tiles[.]tar|valhalla-support[.]zip)$'
  )
);

COMMENT ON POLICY tacresq_offline_map_package_read ON storage.objects IS
  'Allows active TACResQ mobile roles to GET only the current Tacloban manifest and immutable versioned map/routing artifacts. Listing and client writes are denied.';
