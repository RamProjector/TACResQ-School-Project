-- Keep private SOS media readable by authorized incident participants.
-- Use a character class for the extension separator to avoid SQL/regex
-- backslash escaping differences between migration runners.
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
  );
