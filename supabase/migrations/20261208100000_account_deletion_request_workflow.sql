BEGIN;

-- Account deletion starts as a verified, auditable request. It never deletes
-- profiles, Auth identities, emergency requests, messages, or response evidence.
CREATE TABLE public.account_deletion_requests (
  request_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  auth_user_id uuid NOT NULL,
  profile_id bigint,
  status text NOT NULL DEFAULT 'requested'
    CHECK (status IN ('requested', 'in_review', 'approved', 'rejected', 'withdrawn', 'completed')),
  reason text
    CHECK (reason IS NULL OR length(btrim(reason)) BETWEEN 1 AND 500),
  requested_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  reviewed_at timestamptz,
  reviewed_by bigint,
  review_note text
    CHECK (review_note IS NULL OR length(btrim(review_note)) <= 1000),
  completed_at timestamptz,
  CONSTRAINT account_deletion_review_state_check CHECK (
    (status IN ('requested', 'in_review') AND reviewed_at IS NULL AND reviewed_by IS NULL AND completed_at IS NULL)
    OR (status IN ('approved', 'rejected') AND reviewed_at IS NOT NULL AND reviewed_by IS NOT NULL AND completed_at IS NULL)
    OR (status = 'withdrawn' AND completed_at IS NULL)
    OR (status = 'completed' AND reviewed_at IS NOT NULL AND reviewed_by IS NOT NULL AND completed_at IS NOT NULL)
  )
);

CREATE UNIQUE INDEX account_deletion_one_open_request_per_user
  ON public.account_deletion_requests (auth_user_id)
  WHERE status IN ('requested', 'in_review', 'approved');
CREATE INDEX account_deletion_requests_recent_idx
  ON public.account_deletion_requests (requested_at DESC, request_id DESC);

ALTER TABLE public.account_deletion_requests ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.account_deletion_requests
  FROM PUBLIC, anon, authenticated, service_role;

COMMENT ON TABLE public.account_deletion_requests IS
  'Private account-deletion request queue. Client access is through caller-bound RPCs only. A request is not deletion approval; emergency and statutory records require a retention review before processing.';

CREATE OR REPLACE FUNCTION public.api_request_account_deletion(
  p_confirmation text,
  p_reason text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_user_id uuid := auth.uid();
  v_profile_id bigint;
  v_request public.account_deletion_requests%ROWTYPE;
  v_reason text := nullif(left(btrim(coalesce(p_reason, '')), 500), '');
BEGIN
  IF v_auth_user_id IS NULL THEN
    RAISE EXCEPTION 'Sign in before requesting account deletion'
      USING ERRCODE = '28000';
  END IF;
  IF p_confirmation IS DISTINCT FROM 'DELETE' THEN
    RAISE EXCEPTION 'Type DELETE to confirm the account-deletion request'
      USING ERRCODE = '22023';
  END IF;
  IF NOT private.tacresq_current_account_active() THEN
    RAISE EXCEPTION 'This account cannot submit a request in its current state'
      USING ERRCODE = '42501';
  END IF;

  SELECT p.id INTO v_profile_id
    FROM public.profiles AS p
   WHERE p.auth_user_id = v_auth_user_id;
  IF v_profile_id IS NULL THEN
    RAISE EXCEPTION 'The signed-in profile could not be found'
      USING ERRCODE = 'P0002';
  END IF;

  SELECT * INTO v_request
    FROM public.account_deletion_requests
   WHERE auth_user_id = v_auth_user_id
     AND status IN ('requested', 'in_review', 'approved')
   ORDER BY requested_at DESC
   LIMIT 1
   FOR UPDATE;

  IF v_request.request_id IS NULL THEN
    INSERT INTO public.account_deletion_requests (auth_user_id, profile_id, reason)
    VALUES (v_auth_user_id, v_profile_id, v_reason)
    ON CONFLICT (auth_user_id)
      WHERE status IN ('requested', 'in_review', 'approved')
      DO NOTHING
    RETURNING * INTO v_request;

    IF v_request.request_id IS NULL THEN
      SELECT * INTO v_request
        FROM public.account_deletion_requests
       WHERE auth_user_id = v_auth_user_id
         AND status IN ('requested', 'in_review', 'approved')
       ORDER BY requested_at DESC
       LIMIT 1;
    END IF;
  END IF;

  RETURN jsonb_build_object(
    'request_id', v_request.request_id,
    'status', v_request.status,
    'requested_at', v_request.requested_at,
    'already_open', v_request.reason IS DISTINCT FROM v_reason
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_my_account_deletion_request()
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_user_id uuid := auth.uid();
  v_request public.account_deletion_requests%ROWTYPE;
BEGIN
  IF v_auth_user_id IS NULL THEN
    RAISE EXCEPTION 'Sign in to view your account-deletion request'
      USING ERRCODE = '28000';
  END IF;

  SELECT * INTO v_request
    FROM public.account_deletion_requests
   WHERE auth_user_id = v_auth_user_id
   ORDER BY requested_at DESC
   LIMIT 1;

  IF v_request.request_id IS NULL THEN
    RETURN NULL;
  END IF;

  RETURN jsonb_build_object(
    'request_id', v_request.request_id,
    'status', v_request.status,
    'requested_at', v_request.requested_at,
    'reviewed_at', v_request.reviewed_at,
    'review_note', v_request.review_note,
    'completed_at', v_request.completed_at
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_withdraw_account_deletion_request()
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_user_id uuid := auth.uid();
BEGIN
  IF v_auth_user_id IS NULL THEN
    RAISE EXCEPTION 'Sign in to withdraw your account-deletion request'
      USING ERRCODE = '28000';
  END IF;

  UPDATE public.account_deletion_requests
     SET status = 'withdrawn'
   WHERE auth_user_id = v_auth_user_id
     AND status = 'requested';

  RETURN FOUND;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_request_account_deletion(text, text)
  FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.api_my_account_deletion_request()
  FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.api_withdraw_account_deletion_request()
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_request_account_deletion(text, text)
  TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_my_account_deletion_request()
  TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_withdraw_account_deletion_request()
  TO authenticated;

COMMENT ON FUNCTION public.api_request_account_deletion(text, text) IS
  'Creates or returns the caller own account-deletion request after explicit confirmation. Does not delete the account or emergency records.';
COMMENT ON FUNCTION public.api_my_account_deletion_request() IS
  'Returns only the authenticated caller own latest account-deletion request.';
COMMENT ON FUNCTION public.api_withdraw_account_deletion_request() IS
  'Withdraws only the caller own request while it is still in requested state.';

COMMIT;
