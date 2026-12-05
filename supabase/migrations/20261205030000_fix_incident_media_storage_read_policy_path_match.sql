-- Keep private SOS media readable by authorized incident participants.
-- This historical repair can precede the media foundation on a clean replay.
-- Apply it only when the bucket policy and authorization helper already exist;
-- the forward repair after the foundation migration installs the final policy.
DO $migration$
BEGIN
  IF to_regclass('storage.objects') IS NOT NULL
     AND to_regprocedure('private.tacresq_auth_can_access_incident_media(bigint)') IS NOT NULL
     AND EXISTS (
       SELECT 1
         FROM pg_policies
        WHERE schemaname = 'storage'
          AND tablename = 'objects'
          AND policyname = 'tacresq_incident_request_media_read'
     ) THEN
    EXECUTE $policy$
      ALTER POLICY tacresq_incident_request_media_read
        ON storage.objects
        USING (
          bucket_id = 'incident-request-media'
          AND name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}[.](jpg|png|webp|mp4|webm)$'
          AND private.tacresq_auth_can_access_incident_media(
            CASE
              WHEN name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}[.](jpg|png|webp|mp4|webm)$'
              THEN split_part(name, '/', 1)::bigint
              ELSE NULL
            END
          )
        )
    $policy$;
  END IF;
END;
$migration$;
