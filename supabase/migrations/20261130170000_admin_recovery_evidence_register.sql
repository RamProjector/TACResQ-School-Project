BEGIN;

-- Append-only, operator-attested recovery evidence. This records what an
-- administrator inspected; it does not connect to or verify provider backups.
CREATE TABLE public.admin_recovery_evidence (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  evidence_type text NOT NULL CHECK (evidence_type IN (
    'backup_created',
    'checksum_verified',
    'restore_drill_passed',
    'restore_drill_failed',
    'recovery_configuration_reviewed'
  )),
  provider text NOT NULL CHECK (provider IN (
    'supabase_database',
    'supabase_storage',
    'supabase_auth',
    'render',
    'fcm',
    'other'
  )),
  evidence_reference text NOT NULL CHECK (
    length(btrim(evidence_reference)) BETWEEN 1 AND 240
    AND evidence_reference !~ '[[:cntrl:]]'
    AND evidence_reference !~* 'https?://'
  ),
  artifact_sha256 text CHECK (
    artifact_sha256 IS NULL OR artifact_sha256 ~ '^[0-9a-f]{64}$'
  ),
  observed_at timestamptz NOT NULL,
  note text NOT NULL DEFAULT '' CHECK (length(note) <= 500 AND note !~* 'https?://'),
  actor_profile_id bigint REFERENCES public.profiles(id) ON DELETE RESTRICT,
  actor_auth_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT statement_timestamp(),
  CONSTRAINT admin_recovery_evidence_hash_required_for_checksum
    CHECK (evidence_type <> 'checksum_verified' OR artifact_sha256 IS NOT NULL),
  CONSTRAINT admin_recovery_evidence_observed_not_future
    CHECK (observed_at <= created_at + interval '5 minutes')
);

CREATE INDEX admin_recovery_evidence_created_idx
  ON public.admin_recovery_evidence (created_at DESC, id DESC);
CREATE INDEX admin_recovery_evidence_provider_idx
  ON public.admin_recovery_evidence (provider, observed_at DESC, id DESC);

-- Enforce append-only semantics at the table boundary as well as through
-- revoked table privileges and the insert-only RPC. Profile deletion is
-- restricted while evidence references that actor; history is never rewritten.
CREATE OR REPLACE FUNCTION private.tacresq_reject_recovery_evidence_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $function$
BEGIN
  RAISE EXCEPTION 'Recovery evidence is append-only; % is not permitted', TG_OP
    USING ERRCODE = '55000';
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_reject_recovery_evidence_mutation()
  FROM PUBLIC, anon, authenticated, service_role;
CREATE TRIGGER admin_recovery_evidence_immutable
  BEFORE UPDATE OR DELETE ON public.admin_recovery_evidence
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_recovery_evidence_mutation();

ALTER TABLE public.admin_recovery_evidence ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.admin_recovery_evidence FORCE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.admin_recovery_evidence FROM PUBLIC, anon, authenticated, service_role;

CREATE OR REPLACE FUNCTION public.api_admin_record_recovery_evidence(
  p_evidence_type text,
  p_provider text,
  p_evidence_reference text,
  p_artifact_sha256 text DEFAULT NULL,
  p_observed_at timestamptz DEFAULT statement_timestamp(),
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_user_id uuid := auth.uid();
  v_actor_profile_id bigint;
  v_id bigint;
  v_created_at timestamptz;
  v_reference text := btrim(coalesce(p_evidence_reference, ''));
  v_note text := btrim(coalesce(p_note, ''));
  v_hash text := nullif(lower(btrim(coalesce(p_artifact_sha256, ''))), '');
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  IF v_auth_user_id IS NULL THEN
    RAISE EXCEPTION 'Authenticated administrator required' USING ERRCODE = '42501';
  END IF;

  SELECT p.id INTO v_actor_profile_id
  FROM public.profiles AS p
  WHERE p.auth_user_id = v_auth_user_id
    AND p.role = 'admin'
  LIMIT 1;

  IF v_actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'Administrator profile could not be resolved' USING ERRCODE = '42501';
  END IF;

  IF p_evidence_type IS NULL OR p_evidence_type NOT IN (
    'backup_created', 'checksum_verified', 'restore_drill_passed',
    'restore_drill_failed', 'recovery_configuration_reviewed'
  ) THEN
    RAISE EXCEPTION 'Unsupported recovery evidence type' USING ERRCODE = '22023';
  END IF;
  IF p_provider IS NULL OR p_provider NOT IN (
    'supabase_database', 'supabase_storage', 'supabase_auth',
    'render', 'fcm', 'other'
  ) THEN
    RAISE EXCEPTION 'Unsupported recovery evidence provider' USING ERRCODE = '22023';
  END IF;
  IF length(v_reference) NOT BETWEEN 1 AND 240 OR v_reference ~ '[[:cntrl:]]' THEN
    RAISE EXCEPTION 'Evidence reference must be 1 to 240 printable characters' USING ERRCODE = '22023';
  END IF;
  IF length(v_note) > 500 THEN
    RAISE EXCEPTION 'Evidence note must be 500 characters or fewer' USING ERRCODE = '22023';
  END IF;
  IF v_reference ~* 'https?://' OR v_note ~* 'https?://' THEN
    RAISE EXCEPTION 'Do not store URLs or signed links in recovery evidence; use an approved non-secret evidence reference' USING ERRCODE = '22023';
  END IF;
  IF v_hash IS NOT NULL AND v_hash !~ '^[0-9a-f]{64}$' THEN
    RAISE EXCEPTION 'Artifact SHA-256 must be 64 hexadecimal characters' USING ERRCODE = '22023';
  END IF;
  IF p_evidence_type = 'checksum_verified' AND v_hash IS NULL THEN
    RAISE EXCEPTION 'A SHA-256 digest is required for checksum verification evidence' USING ERRCODE = '22023';
  END IF;
  IF p_observed_at IS NULL OR p_observed_at > statement_timestamp() + interval '5 minutes'
     OR p_observed_at < timestamptz '2000-01-01 00:00:00+00' THEN
    RAISE EXCEPTION 'Evidence observation time is outside the accepted range' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.admin_recovery_evidence (
    evidence_type, provider, evidence_reference, artifact_sha256,
    observed_at, note, actor_profile_id, actor_auth_user_id
  ) VALUES (
    p_evidence_type, p_provider, v_reference, v_hash,
    p_observed_at, v_note, v_actor_profile_id, v_auth_user_id
  )
  RETURNING id, created_at INTO v_id, v_created_at;

  RETURN jsonb_build_object(
    'id', v_id,
    'evidence_type', p_evidence_type,
    'provider', p_provider,
    'evidence_reference', v_reference,
    'artifact_sha256', v_hash,
    'observed_at', p_observed_at,
    'note', v_note,
    'actor_profile_id', v_actor_profile_id,
    'created_at', v_created_at
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_admin_list_recovery_evidence(
  p_limit integer DEFAULT 25,
  p_offset integer DEFAULT 0,
  p_provider text DEFAULT 'all'
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_events jsonb;
  v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100
     OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 100000 THEN
    RAISE EXCEPTION 'Invalid recovery evidence page' USING ERRCODE = '22023';
  END IF;
  IF p_provider IS NULL OR p_provider NOT IN (
    'all', 'supabase_database', 'supabase_storage', 'supabase_auth',
    'render', 'fcm', 'other'
  ) THEN
    RAISE EXCEPTION 'Unsupported recovery evidence provider filter' USING ERRCODE = '22023';
  END IF;

  -- Count and page share one PostgreSQL statement snapshot. This avoids
  -- returning a total from one READ COMMITTED snapshot and rows from another
  -- when an operator appends evidence during pagination or export.
  WITH total AS (
    SELECT count(*)::bigint AS total_count
    FROM public.admin_recovery_evidence AS e
    WHERE p_provider = 'all' OR e.provider = p_provider
  ),
  evidence_page AS (
    SELECT
      e.id, e.evidence_type, e.provider, e.evidence_reference,
      e.artifact_sha256, e.observed_at, e.note,
      e.actor_profile_id, coalesce(p.name, 'Former / unavailable administrator') AS actor_name,
      e.created_at
    FROM public.admin_recovery_evidence AS e
    LEFT JOIN public.profiles AS p ON p.id = e.actor_profile_id
    WHERE p_provider = 'all' OR e.provider = p_provider
    ORDER BY e.created_at DESC, e.id DESC
    LIMIT p_limit OFFSET p_offset
  )
  SELECT
    total.total_count,
    coalesce(
      jsonb_agg(
        to_jsonb(evidence_page)
        ORDER BY evidence_page.created_at DESC, evidence_page.id DESC
      ) FILTER (WHERE evidence_page.id IS NOT NULL),
      '[]'::jsonb
    )
    INTO v_total, v_events
    FROM total
    LEFT JOIN evidence_page ON true
    GROUP BY total.total_count;

  RETURN jsonb_build_object(
    'events', v_events,
    'total_count', v_total,
    'observed_at', statement_timestamp(),
    'evidence_semantics', 'operator_attested_not_provider_verified'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.api_admin_record_recovery_evidence(text, text, text, text, timestamptz, text)
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON FUNCTION public.api_admin_list_recovery_evidence(integer, integer, text)
  FROM PUBLIC, anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_record_recovery_evidence(text, text, text, text, timestamptz, text)
  TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_admin_list_recovery_evidence(integer, integer, text)
  TO authenticated;

COMMENT ON TABLE public.admin_recovery_evidence IS
  'Append-only administrator-submitted recovery evidence references. Entries are attestations and do not prove provider backup existence, integrity, or successful restoration.';
COMMENT ON FUNCTION public.api_admin_record_recovery_evidence(text, text, text, text, timestamptz, text) IS
  'AAL2/TOTP-protected append-only record of operator-attested recovery evidence. Actor identity is derived from auth.uid(); callers cannot assign another actor.';
COMMENT ON FUNCTION public.api_admin_list_recovery_evidence(integer, integer, text) IS
  'AAL2/TOTP-protected bounded reader for operator-attested recovery evidence. Does not query provider backup state.';

COMMIT;
