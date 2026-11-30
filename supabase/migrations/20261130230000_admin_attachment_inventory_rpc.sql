BEGIN;

-- Read-only aggregate inventory for the private incident-chat attachment bucket.
-- No object paths, reservation IDs, signed URLs, message content, or coordinates
-- leave the database. Admin access is protected by the shared AAL2/TOTP guard.
CREATE OR REPLACE FUNCTION public.api_admin_incident_chat_attachment_inventory()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_result jsonb;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  WITH bucket AS (
    SELECT id, public, file_size_limit, allowed_mime_types,
           versioning_status, lifecycle_configuration
    FROM storage.buckets
    WHERE id = 'incident-chat-attachments'
  ),
  objects AS (
    SELECT
      o.id,
      o.name,
      o.created_at,
      o.metadata->>'size' AS size_text,
      CASE
        WHEN o.metadata->>'size' ~ '^[0-9]{1,18}$'
        THEN (o.metadata->>'size')::bigint
        ELSE NULL
      END AS size_bytes,
      o.metadata->>'mimetype' AS mime_type,
      o.name ~ '^[1-9][0-9]*/[1-9][0-9]*/[0-9a-f-]{36}[.](jpg|png|webp)$'
        AS valid_path_shape,
      EXISTS (
        SELECT 1 FROM public.incident_messages m
        WHERE m.attachment_path = o.name
      ) AS has_message_reference,
      EXISTS (
        SELECT 1 FROM public.incident_messages m
        WHERE m.attachment_path = o.name
          AND (
            m.incident_id::text <> split_part(o.name, '/', 1)
            OR m.sender_id::text <> split_part(o.name, '/', 2)
          )
      ) AS has_path_owner_mismatch,
      EXISTS (
        SELECT 1 FROM public.incident_messages m
        WHERE m.attachment_path = o.name
          AND (
            m.attachment_mime_type IS DISTINCT FROM o.metadata->>'mimetype'
            OR m.attachment_size_bytes IS DISTINCT FROM CASE
              WHEN o.metadata->>'size' ~ '^[0-9]{1,18}$'
              THEN (o.metadata->>'size')::bigint
              ELSE NULL
            END
          )
      ) AS has_message_metadata_mismatch,
      EXISTS (
        SELECT 1 FROM private.incident_chat_upload_reservations r
        WHERE r.object_path = o.name
          AND (
            r.mime_type IS DISTINCT FROM o.metadata->>'mimetype'
            OR r.size_bytes IS DISTINCT FROM CASE
              WHEN o.metadata->>'size' ~ '^[0-9]{1,18}$'
              THEN (o.metadata->>'size')::bigint
              ELSE NULL
            END
          )
      ) AS has_reservation_metadata_mismatch,
      EXISTS (
        SELECT 1 FROM private.incident_chat_upload_reservations r
        WHERE r.object_path = o.name AND r.consumed_at IS NULL
      ) AS has_unconsumed_reservation,
      EXISTS (
        SELECT 1 FROM private.incident_chat_upload_reservations r
        WHERE r.object_path = o.name
      ) AS has_any_reservation,
      CASE
        WHEN o.metadata->>'size' ~ '^[0-9]+$'
          THEN length(o.metadata->>'size') > 7
            OR (length(o.metadata->>'size') = 7 AND o.metadata->>'size' > '5242880')
        ELSE false
      END AS is_over_limit
    FROM storage.objects o
    WHERE o.bucket_id = 'incident-chat-attachments'
  ),
  object_summary AS (
    SELECT
      count(*) AS object_count,
      count(*) FILTER (WHERE has_message_reference) AS referenced_object_count,
      count(*) FILTER (WHERE NOT has_message_reference) AS unreferenced_object_count,
      count(*) FILTER (WHERE NOT has_message_reference AND has_unconsumed_reservation)
        AS pending_unfinalized_object_count,
      count(*) FILTER (WHERE NOT has_message_reference AND NOT has_any_reservation)
        AS unreserved_orphan_object_count,
      coalesce(sum(size_bytes) FILTER (
        WHERE NOT has_message_reference AND NOT has_any_reservation
      ), 0) AS unreserved_orphan_bytes,
      count(*) FILTER (WHERE has_path_owner_mismatch) AS path_owner_mismatch_count,
      count(*) FILTER (WHERE has_message_metadata_mismatch) AS message_metadata_mismatch_count,
      count(*) FILTER (WHERE has_reservation_metadata_mismatch) AS reservation_metadata_mismatch_count,
      count(*) FILTER (WHERE NOT valid_path_shape) AS invalid_path_shape_count,
      count(*) FILTER (WHERE size_bytes IS NULL) AS missing_or_invalid_size_count,
      count(*) FILTER (WHERE is_over_limit) AS over_limit_size_count,
      count(*) FILTER (WHERE mime_type NOT IN ('image/jpeg', 'image/png', 'image/webp') OR mime_type IS NULL)
        AS unsupported_mime_type_count,
      min(created_at) AS oldest_object_created_at,
      max(created_at) AS newest_object_created_at,
      coalesce(sum(size_bytes), 0) AS total_metadata_bytes
    FROM objects
  ),
  message_summary AS (
    SELECT count(*) AS messages_with_missing_object_count
    FROM public.incident_messages m
    WHERE m.attachment_path IS NOT NULL
      AND NOT EXISTS (
        SELECT 1 FROM storage.objects o
        WHERE o.bucket_id = 'incident-chat-attachments'
          AND o.name = m.attachment_path
      )
  ),
  policy_summary AS (
    SELECT
      coalesce(bool_or(
        pol.polname = 'tacresq_incident_chat_attachment_insert'
        AND pol.polcmd = 'a'
        AND pol.polpermissive IS TRUE
        AND pol.polroles = ARRAY['authenticated'::regrole::oid]
        AND coalesce(pg_catalog.pg_get_expr(pol.polwithcheck, pol.polrelid), '') LIKE '%tacresq_auth_profile_id%'
        AND coalesce(pg_catalog.pg_get_expr(pol.polwithcheck, pol.polrelid), '') LIKE '%tacresq_auth_can_access_incident_chat%'
      ), false) AS expected_insert_policy_matches,
      coalesce(bool_or(
        pol.polname = 'tacresq_incident_chat_attachment_read'
        AND pol.polcmd = 'r'
        AND pol.polpermissive IS TRUE
        AND pol.polroles = ARRAY['authenticated'::regrole::oid]
        AND coalesce(pg_catalog.pg_get_expr(pol.polqual, pol.polrelid), '') LIKE '%tacresq_auth_can_access_incident_chat%'
      ), false) AS expected_select_policy_matches,
      count(*) FILTER (
        WHERE pol.polpermissive IS TRUE
          AND pol.polcmd IN ('*', 'r', 'a', 'w')
          AND (0 = ANY(pol.polroles) OR 'authenticated'::regrole::oid = ANY(pol.polroles))
          AND pol.polname NOT IN (
            'tacresq_incident_chat_attachment_insert',
            'tacresq_incident_chat_attachment_read'
          )
      ) AS unexpected_permissive_client_policy_count
    FROM pg_catalog.pg_policy pol
    WHERE pol.polrelid = 'storage.objects'::regclass
  ),
  reservation_summary AS (
    SELECT
      count(*) AS reservation_count,
      count(*) FILTER (WHERE consumed_at IS NULL AND expires_at > statement_timestamp())
        AS active_reservation_count,
      count(*) FILTER (WHERE consumed_at IS NULL AND expires_at <= statement_timestamp())
        AS expired_unconsumed_reservation_count,
      count(*) FILTER (
        WHERE consumed_at IS NULL AND expires_at > statement_timestamp()
          AND NOT EXISTS (
            SELECT 1 FROM storage.objects o
            WHERE o.bucket_id = 'incident-chat-attachments' AND o.name = r.object_path
          )
      ) AS active_reservation_without_object_count,
      count(*) FILTER (
        WHERE consumed_at IS NULL AND expires_at <= statement_timestamp()
          AND NOT EXISTS (
            SELECT 1 FROM storage.objects o
            WHERE o.bucket_id = 'incident-chat-attachments' AND o.name = r.object_path
          )
      ) AS expired_reservation_without_object_count,
      count(*) FILTER (
        WHERE consumed_at IS NOT NULL
          AND NOT EXISTS (
            SELECT 1 FROM public.incident_messages m
            WHERE m.attachment_path = r.object_path
          )
      ) AS consumed_reservation_without_message_count,
      coalesce(sum(size_bytes) FILTER (
        WHERE consumed_at IS NULL AND expires_at > statement_timestamp()
      ), 0) AS active_reserved_declared_bytes
    FROM private.incident_chat_upload_reservations r
  )
  SELECT jsonb_build_object(
    'observed_at', statement_timestamp(),
    'bucket', jsonb_build_object(
      'exists', b.id IS NOT NULL,
      'is_public', b.public,
      'configured_max_bytes', b.file_size_limit,
      'allowed_mime_types', b.allowed_mime_types,
      'versioning_status', b.versioning_status,
      'has_lifecycle_configuration', b.lifecycle_configuration IS NOT NULL
    ),
    'policy_checks', jsonb_build_object(
      'expected_insert_policy_matches', ps.expected_insert_policy_matches,
      'expected_select_policy_matches', ps.expected_select_policy_matches,
      'unexpected_permissive_client_policy_count', ps.unexpected_permissive_client_policy_count,
      'unexpected_bucket_count', (
        SELECT count(*) FROM storage.buckets other_bucket
        WHERE other_bucket.id <> 'incident-chat-attachments'
      ),
      'bucket_configuration_matches_contract', coalesce((
        SELECT b2.public IS FALSE
          AND b2.file_size_limit = 5242880
          AND b2.allowed_mime_types = ARRAY['image/jpeg', 'image/png', 'image/webp']::text[]
        FROM storage.buckets b2
        WHERE b2.id = 'incident-chat-attachments'
      ), false)
    ),
    'objects', jsonb_build_object(
      'object_count', o.object_count,
      'referenced_object_count', o.referenced_object_count,
      'unreferenced_object_count', o.unreferenced_object_count,
      'pending_unfinalized_object_count', o.pending_unfinalized_object_count,
      'unreserved_orphan_object_count', o.unreserved_orphan_object_count,
      'unreserved_orphan_bytes', o.unreserved_orphan_bytes::text,
      'path_owner_mismatch_count', o.path_owner_mismatch_count,
      'message_metadata_mismatch_count', o.message_metadata_mismatch_count,
      'reservation_metadata_mismatch_count', o.reservation_metadata_mismatch_count,
      'invalid_path_shape_count', o.invalid_path_shape_count,
      'missing_or_invalid_size_count', o.missing_or_invalid_size_count,
      'over_limit_size_count', o.over_limit_size_count,
      'unsupported_mime_type_count', o.unsupported_mime_type_count,
      'oldest_object_created_at', o.oldest_object_created_at,
      'newest_object_created_at', o.newest_object_created_at,
      'total_metadata_bytes', o.total_metadata_bytes::text
    ),
    'messages', jsonb_build_object(
      'messages_with_missing_object_count', m.messages_with_missing_object_count
    ),
    'reservations', jsonb_build_object(
      'reservation_count', r.reservation_count,
      'active_reservation_count', r.active_reservation_count,
      'expired_unconsumed_reservation_count', r.expired_unconsumed_reservation_count,
      'active_reservation_without_object_count', r.active_reservation_without_object_count,
      'expired_reservation_without_object_count', r.expired_reservation_without_object_count,
      'consumed_reservation_without_message_count', r.consumed_reservation_without_message_count,
      'active_reserved_declared_bytes', r.active_reserved_declared_bytes::text
    ),
    'inventory_semantics', 'live_metadata_aggregate_not_byte_integrity_verified'
  )
  INTO v_result
  FROM (SELECT 1 AS singleton) AS anchor
  LEFT JOIN bucket b ON true
  CROSS JOIN object_summary o
  CROSS JOIN message_summary m
  CROSS JOIN policy_summary ps
  CROSS JOIN reservation_summary r;

  RETURN v_result;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_incident_chat_attachment_inventory()
  FROM PUBLIC, anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_incident_chat_attachment_inventory()
  TO authenticated;

COMMENT ON FUNCTION public.api_admin_incident_chat_attachment_inventory() IS
  'AAL2/TOTP-protected read-only aggregate inventory of incident-chat Storage metadata and reservation/message references. Does not return object paths or bytes and does not verify binary integrity or backups.';

COMMIT;
