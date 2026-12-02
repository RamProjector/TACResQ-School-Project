-- Keep the helper's declared STABLE volatility truthful: the expiry boundary
-- is fixed at the start of the calling statement, not sampled mid-query.
CREATE OR REPLACE FUNCTION private.tacresq_responder_is_online(p_profile_id bigint)
RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
  SELECT EXISTS (
    SELECT 1 FROM private.responder_presence rp
    WHERE rp.profile_id = p_profile_id
      AND rp.last_seen_at >= statement_timestamp() - interval '90 seconds'
  );
$function$;
REVOKE ALL ON FUNCTION private.tacresq_responder_is_online(bigint) FROM PUBLIC, anon, authenticated;
