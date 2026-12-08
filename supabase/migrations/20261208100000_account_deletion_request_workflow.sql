BEGIN;

-- Account deletion starts as a verified, auditable request. It never deletes
-- profiles, Auth identities, emergency requests, messages, or response evidence.
CREATE TABLE public.account_deletion_requests (
  request_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  auth_user_id uuid NOT NULL,
  profile_id bigint REFERENCES public.profiles(id) ON DELETE SET NULL,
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

CREATE TABLE public.account_deletion_request_events (
  event_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  request_id uuid NOT NULL REFERENCES public.account_deletion_requests(request_id) ON DELETE RESTRICT,
  actor_auth_user_id uuid NOT NULL,
  actor_profile_id bigint,
  action text NOT NULL CHECK (action IN (
    'request_submitted', 'request_withdrawn', 'review_started',
    'request_approved', 'request_rejected'
  )),
  previous_status text,
  new_status text NOT NULL CHECK (new_status IN (
    'requested', 'in_review', 'approved', 'rejected', 'withdrawn', 'completed'
  )),
  note text CHECK (note IS NULL OR length(btrim(note)) <= 1000),
  created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE TRIGGER tacresq_active_account_write_guard
  BEFORE INSERT OR UPDATE OR DELETE ON public.account_deletion_requests
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_suspended_account_write();
CREATE TRIGGER tacresq_active_account_write_guard
  BEFORE INSERT OR UPDATE OR DELETE ON public.account_deletion_request_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_suspended_account_write();

CREATE INDEX account_deletion_request_events_request_idx
  ON public.account_deletion_request_events (request_id, created_at DESC, event_id DESC);
ALTER TABLE public.account_deletion_request_events ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.account_deletion_request_events
  FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL PRIVILEGES ON SEQUENCE public.account_deletion_request_events_event_id_seq
  FROM PUBLIC, anon, authenticated, service_role;

CREATE OR REPLACE FUNCTION private.tacresq_reject_account_deletion_event_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  RAISE EXCEPTION 'Account-deletion request history is append-only'
    USING ERRCODE = '42501';
END;
$function$;
REVOKE ALL ON FUNCTION private.tacresq_reject_account_deletion_event_mutation()
  FROM PUBLIC, anon, authenticated, service_role;
CREATE TRIGGER tacresq_account_deletion_request_events_immutable
  BEFORE UPDATE OR DELETE ON public.account_deletion_request_events
  FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_account_deletion_event_mutation();

CREATE UNIQUE INDEX account_deletion_one_open_request_per_user
  ON public.account_deletion_requests (auth_user_id)
  WHERE status IN ('requested', 'in_review', 'approved');
CREATE INDEX account_deletion_requests_recent_idx
  ON public.account_deletion_requests (requested_at DESC, request_id DESC);
CREATE INDEX account_deletion_requests_user_recent_idx
  ON public.account_deletion_requests (auth_user_id, requested_at DESC, request_id DESC);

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
  v_created boolean := false;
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
    v_created := v_request.request_id IS NOT NULL;

    IF v_request.request_id IS NULL THEN
      SELECT * INTO v_request
        FROM public.account_deletion_requests
       WHERE auth_user_id = v_auth_user_id
         AND status IN ('requested', 'in_review', 'approved')
       ORDER BY requested_at DESC
       LIMIT 1;
    END IF;
  END IF;

  IF v_created THEN
    INSERT INTO public.account_deletion_request_events (
      request_id, actor_auth_user_id, actor_profile_id, action, previous_status, new_status, note
    ) VALUES (
      v_request.request_id, v_auth_user_id, v_profile_id, 'request_submitted', NULL, 'requested', v_reason
    );
  END IF;

  RETURN jsonb_build_object(
    'request_id', v_request.request_id,
    'status', v_request.status,
    'requested_at', v_request.requested_at
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_my_account_deletion_request()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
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
  v_request_id uuid;
  v_profile_id bigint;
BEGIN
  IF v_auth_user_id IS NULL THEN
    RAISE EXCEPTION 'Sign in to withdraw your account-deletion request'
      USING ERRCODE = '28000';
  END IF;

  SELECT id INTO v_profile_id FROM public.profiles WHERE auth_user_id = v_auth_user_id;
  UPDATE public.account_deletion_requests
     SET status = 'withdrawn'
   WHERE auth_user_id = v_auth_user_id
     AND status = 'requested'
   RETURNING request_id INTO v_request_id;

  IF v_request_id IS NOT NULL THEN
    INSERT INTO public.account_deletion_request_events (
      request_id, actor_auth_user_id, actor_profile_id, action, previous_status, new_status
    ) VALUES (
      v_request_id, v_auth_user_id, v_profile_id, 'request_withdrawn', 'requested', 'withdrawn'
    );
  END IF;
  RETURN v_request_id IS NOT NULL;
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_admin_list_account_deletion_requests(
  p_limit integer DEFAULT 25,
  p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_requests jsonb;
  v_total bigint;
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  IF p_limit IS NULL OR p_limit < 1 OR p_limit > 100
     OR p_offset IS NULL OR p_offset < 0 OR p_offset > 1000000 THEN
    RAISE EXCEPTION 'Account-deletion request pagination is outside the allowed range'
      USING ERRCODE = '22023';
  END IF;

  WITH total AS (
    SELECT count(*)::bigint AS total_count
      FROM public.account_deletion_requests
  ),
  request_page AS (
    SELECT
      r.request_id,
      r.profile_id,
      coalesce(p.name, 'Unavailable profile') AS requester_name,
      r.status,
      r.reason,
      r.requested_at,
      r.reviewed_at,
      r.reviewed_by,
      r.review_note,
      r.completed_at,
      coalesce((
        SELECT jsonb_agg(
          jsonb_build_object(
            'action', e.action,
            'actor_profile_id', e.actor_profile_id,
            'previous_status', e.previous_status,
            'new_status', e.new_status,
            'note', e.note,
            'created_at', e.created_at
          )
          ORDER BY e.created_at, e.event_id
        )
        FROM public.account_deletion_request_events AS e
        WHERE e.request_id = r.request_id
      ), '[]'::jsonb) AS event_history
    FROM public.account_deletion_requests AS r
    LEFT JOIN public.profiles AS p ON p.id = r.profile_id
    ORDER BY r.requested_at DESC, r.request_id DESC
    LIMIT p_limit OFFSET p_offset
  )
  SELECT
    total.total_count,
    coalesce(
      jsonb_agg(
        to_jsonb(request_page)
        ORDER BY request_page.requested_at DESC, request_page.request_id DESC
      ) FILTER (WHERE request_page.request_id IS NOT NULL),
      '[]'::jsonb
    )
    INTO v_total, v_requests
    FROM total
    LEFT JOIN request_page ON true
    GROUP BY total.total_count;

  RETURN jsonb_build_object('requests', v_requests, 'total_count', v_total);
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_admin_review_account_deletion_request(
  p_request_id uuid,
  p_action text,
  p_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_actor_profile_id bigint;
  v_request public.account_deletion_requests%ROWTYPE;
  v_previous_status text;
  v_note text := nullif(left(btrim(coalesce(p_note, '')), 1000), '');
BEGIN
  PERFORM private.tacresq_require_admin_mfa();

  SELECT p.id INTO v_actor_profile_id
    FROM public.profiles AS p
   WHERE p.auth_user_id = auth.uid();
  IF v_actor_profile_id IS NULL THEN
    RAISE EXCEPTION 'The administrator profile could not be confirmed'
      USING ERRCODE = '42501';
  END IF;

  SELECT status INTO v_previous_status
    FROM public.account_deletion_requests
   WHERE request_id = p_request_id
   FOR UPDATE;

  IF p_action IN ('approve', 'reject') AND length(coalesce(v_note, '')) < 10 THEN
    RAISE EXCEPTION 'A review note of at least 10 characters is required to approve or reject a request'
      USING ERRCODE = '22023';
  END IF;

  IF p_action = 'start_review' THEN
    UPDATE public.account_deletion_requests
       SET status = 'in_review'
     WHERE request_id = p_request_id AND status = 'requested'
     RETURNING * INTO v_request;
  ELSIF p_action = 'approve' THEN
    UPDATE public.account_deletion_requests
       SET status = 'approved',
           reviewed_at = clock_timestamp(),
           reviewed_by = v_actor_profile_id,
           review_note = v_note
     WHERE request_id = p_request_id AND status IN ('requested', 'in_review')
     RETURNING * INTO v_request;
  ELSIF p_action = 'reject' THEN
    UPDATE public.account_deletion_requests
       SET status = 'rejected',
           reviewed_at = clock_timestamp(),
           reviewed_by = v_actor_profile_id,
           review_note = v_note
     WHERE request_id = p_request_id AND status IN ('requested', 'in_review')
     RETURNING * INTO v_request;
  ELSE
    RAISE EXCEPTION 'Unsupported account-deletion review action'
      USING ERRCODE = '22023';
  END IF;

  IF v_request.request_id IS NULL THEN
    RAISE EXCEPTION 'The request was not found or its status no longer allows this action'
      USING ERRCODE = 'P0002';
  END IF;

  INSERT INTO public.account_deletion_request_events (
    request_id, actor_auth_user_id, actor_profile_id, action, previous_status, new_status, note
  ) VALUES (
    v_request.request_id,
    auth.uid(),
    v_actor_profile_id,
    CASE p_action
      WHEN 'start_review' THEN 'review_started'
      WHEN 'approve' THEN 'request_approved'
      ELSE 'request_rejected'
    END,
    v_previous_status,
    v_request.status,
    v_note
  );

  RETURN jsonb_build_object(
    'request_id', v_request.request_id,
    'status', v_request.status,
    'requested_at', v_request.requested_at,
    'reviewed_at', v_request.reviewed_at,
    'reviewed_by', v_request.reviewed_by,
    'review_note', v_request.review_note
  );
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
COMMENT ON FUNCTION public.api_admin_list_account_deletion_requests(integer, integer) IS
  'Bounded Admin AAL2-only account-deletion request queue. Direct table access remains revoked.';
COMMENT ON FUNCTION public.api_admin_review_account_deletion_request(uuid, text, text) IS
  'Admin AAL2-only compare-and-set review action for account-deletion requests. Approval does not itself delete Auth identities or emergency records.';

REVOKE ALL ON FUNCTION public.api_admin_list_account_deletion_requests(integer, integer)
  FROM PUBLIC, anon, service_role;
REVOKE ALL ON FUNCTION public.api_admin_review_account_deletion_request(uuid, text, text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_list_account_deletion_requests(integer, integer)
  TO authenticated;
GRANT EXECUTE ON FUNCTION public.api_admin_review_account_deletion_request(uuid, text, text)
  TO authenticated;

COMMIT;

