BEGIN;

-- Terminal soft deletion: keep the profile and all related operational records.
-- The existing active-account guards already deny reads/writes when status != active.
ALTER TABLE public.profiles
  ADD COLUMN deleted_at timestamptz,
  ADD COLUMN deleted_by bigint,
  ADD COLUMN deletion_reason text;

ALTER TABLE public.profiles
  DROP CONSTRAINT profiles_account_status_check,
  ADD CONSTRAINT profiles_account_status_check
    CHECK (account_status IN ('active', 'suspended', 'deleted'));

ALTER TABLE public.profiles
  DROP CONSTRAINT profiles_account_suspension_metadata_check,
  ADD CONSTRAINT profiles_account_lifecycle_metadata_check
    CHECK (
      (
        account_status = 'active'
        AND suspended_at IS NULL AND suspended_by IS NULL AND suspension_reason IS NULL
        AND deleted_at IS NULL AND deleted_by IS NULL AND deletion_reason IS NULL
      )
      OR
      (
        account_status = 'suspended'
        AND suspended_at IS NOT NULL AND suspended_by IS NOT NULL
        AND suspension_reason IS NOT NULL
        AND length(btrim(suspension_reason)) BETWEEN 10 AND 500
        AND deleted_at IS NULL AND deleted_by IS NULL AND deletion_reason IS NULL
      )
      OR
      (
        account_status = 'deleted'
        AND suspended_at IS NULL AND suspended_by IS NULL AND suspension_reason IS NULL
        AND deleted_at IS NOT NULL AND deleted_by IS NOT NULL
        AND deletion_reason IS NOT NULL
        AND length(btrim(deletion_reason)) BETWEEN 10 AND 500
      )
    );

COMMENT ON COLUMN public.profiles.account_status IS
  'Account access lifecycle: active, suspended, or terminal deleted. Deleted accounts are blocked from normal authenticated operations; profile and related records are retained.';
COMMENT ON COLUMN public.profiles.deleted_at IS
  'Server timestamp when the account was soft-deleted. This is an access-state marker, not a physical data deletion.';
COMMENT ON COLUMN public.profiles.deleted_by IS
  'Profile ID of the active Admin who passed AAL2/TOTP and recent WebAuthn step-up before soft-deleting the account.';
COMMENT ON COLUMN public.profiles.deletion_reason IS
  'Required operator reason retained with the account lifecycle audit trail.';

ALTER TABLE public.account_lifecycle_audit_logs
  DROP CONSTRAINT account_lifecycle_audit_logs_action_check,
  DROP CONSTRAINT account_lifecycle_audit_logs_previous_status_check,
  DROP CONSTRAINT account_lifecycle_audit_logs_new_status_check,
  DROP CONSTRAINT account_lifecycle_audit_transition_check,
  ADD CONSTRAINT account_lifecycle_audit_logs_action_check
    CHECK (action IN ('account_suspended', 'account_reactivated', 'account_soft_deleted')),
  ADD CONSTRAINT account_lifecycle_audit_logs_previous_status_check
    CHECK (previous_status IN ('active', 'suspended')),
  ADD CONSTRAINT account_lifecycle_audit_logs_new_status_check
    CHECK (new_status IN ('active', 'suspended', 'deleted')),
  ADD CONSTRAINT account_lifecycle_audit_transition_check CHECK (
    (action = 'account_suspended' AND previous_status = 'active' AND new_status = 'suspended')
    OR (action = 'account_reactivated' AND previous_status = 'suspended' AND new_status = 'active')
    OR (action = 'account_soft_deleted' AND previous_status IN ('active', 'suspended') AND new_status = 'deleted')
  );

COMMENT ON TABLE public.account_lifecycle_audit_logs IS
  'Append-only, server-authored history of account suspension, reactivation, and terminal soft deletion. Soft deletion retains all application records.';

CREATE OR REPLACE FUNCTION private.api_admin_set_account_status_webauthn_internal(
  p_target_profile_id bigint,
  p_expected_account_status text,
  p_account_status text,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_actor_id bigint;
  v_actor_name text;
  v_actor_email text;
  v_target public.profiles%ROWTYPE;
  v_reason text := btrim(coalesce(p_reason, ''));
  v_audit_id bigint;
  v_audit_created_at timestamptz;
  v_action text;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtext('tacresq-admin-account-lifecycle'));
  PERFORM private.tacresq_require_admin_mfa();

  SELECT p.id, p.name, p.email
    INTO v_actor_id, v_actor_name, v_actor_email
    FROM public.profiles p
   WHERE p.auth_user_id = auth.uid()
     AND p.role = 'admin'
     AND p.account_status = 'active'
   FOR SHARE;

  IF v_actor_id IS NULL THEN
    RAISE EXCEPTION 'Active administrator access required' USING ERRCODE = '42501';
  END IF;

  IF p_target_profile_id IS NULL OR p_target_profile_id < 1
     OR p_expected_account_status NOT IN ('active', 'suspended', 'deleted')
     OR p_expected_account_status IS NULL
     OR p_account_status NOT IN ('active', 'suspended', 'deleted')
     OR p_account_status IS NULL THEN
    RAISE EXCEPTION 'Account lifecycle target or status is invalid' USING ERRCODE = '22023';
  END IF;
  IF length(v_reason) NOT BETWEEN 10 AND 500 THEN
    RAISE EXCEPTION 'Account lifecycle reason must be between 10 and 500 characters' USING ERRCODE = '22023';
  END IF;
  IF p_target_profile_id = v_actor_id THEN
    RAISE EXCEPTION 'Administrators cannot change their own account status' USING ERRCODE = '42501';
  END IF;

  SELECT p.* INTO v_target
    FROM public.profiles p
   WHERE p.id = p_target_profile_id
   FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Target account was not found' USING ERRCODE = 'P0002';
  END IF;
  IF v_target.role = 'admin' THEN
    RAISE EXCEPTION 'Administrator accounts cannot be changed through this workflow' USING ERRCODE = '42501';
  END IF;
  IF v_target.account_status IS DISTINCT FROM p_expected_account_status THEN
    RAISE EXCEPTION 'Account status changed since it was reviewed; refresh before retrying' USING ERRCODE = '40001';
  END IF;
  -- Deleted is terminal regardless of the requested next state. Without this
  -- guard a caller could move deleted -> suspended and then suspended -> active.
  IF v_target.account_status = 'deleted' AND p_account_status <> 'deleted' THEN
    RAISE EXCEPTION 'Soft-deleted accounts are terminal and cannot be reactivated or changed'
      USING ERRCODE = '42501';
  END IF;

  -- Do not disable or soft-delete a field unit that still owns active response work.
  IF p_account_status IN ('suspended', 'deleted') AND (
    EXISTS (
      SELECT 1 FROM public.incidents i
       WHERE i.assigned_to = v_target.id
         AND i.status IN ('assigned', 'en_route', 'on_scene', 'transporting')
       FOR UPDATE
    )
    OR EXISTS (
      SELECT 1
        FROM public.incident_assignments ia
        JOIN public.incidents i ON i.id = ia.incident_id
       WHERE ia.user_id = v_target.id
         AND ia.responder_status IN ('assigned', 'en_route', 'on_scene', 'transporting')
         AND i.status NOT IN ('resolved', 'cancelled')
       FOR UPDATE OF ia, i
    )
  ) THEN
    RAISE EXCEPTION 'Release or complete active incident assignments before changing this account'
      USING ERRCODE = '55006';
  END IF;

  IF v_target.account_status = p_account_status THEN
    RETURN jsonb_build_object('status', 'unchanged',
      'target_profile_id', v_target.id, 'account_status', v_target.account_status);
  END IF;

  IF p_account_status = 'suspended' THEN
    v_action := 'account_suspended';
    UPDATE public.profiles
       SET account_status = 'suspended',
           suspended_at = clock_timestamp(),
           suspended_by = v_actor_id,
           suspension_reason = v_reason,
           deleted_at = NULL, deleted_by = NULL, deletion_reason = NULL
     WHERE id = v_target.id;
  ELSIF p_account_status = 'active' THEN
    IF v_target.account_status = 'deleted' THEN
      RAISE EXCEPTION 'Soft-deleted accounts are terminal and cannot be reactivated'
        USING ERRCODE = '42501';
    END IF;
    v_action := 'account_reactivated';
    UPDATE public.profiles
       SET account_status = 'active',
           suspended_at = NULL, suspended_by = NULL, suspension_reason = NULL
     WHERE id = v_target.id;
  ELSE
    v_action := 'account_soft_deleted';
    UPDATE public.profiles
       SET account_status = 'deleted',
           suspended_at = NULL, suspended_by = NULL, suspension_reason = NULL,
           deleted_at = clock_timestamp(),
           deleted_by = v_actor_id,
           deletion_reason = v_reason
     WHERE id = v_target.id;
  END IF;

  INSERT INTO public.account_lifecycle_audit_logs (
    actor_profile_id, actor_identity, target_profile_id, action,
    previous_status, new_status, reason
  ) VALUES (
    v_actor_id,
    left(coalesce(nullif(btrim(v_actor_name), ''), nullif(btrim(v_actor_email), ''),
      'Admin profile #' || v_actor_id::text), 200),
    v_target.id, v_action, v_target.account_status, p_account_status, v_reason
  )
  RETURNING id, created_at INTO v_audit_id, v_audit_created_at;

  RETURN jsonb_build_object('status', 'changed', 'action', v_action,
    'target_profile_id', v_target.id, 'account_status', p_account_status,
    'audit_id', v_audit_id, 'changed_at', v_audit_created_at);
END;
$function$;

REVOKE ALL ON FUNCTION private.api_admin_set_account_status_webauthn_internal(bigint, text, text, text)
  FROM PUBLIC, anon, authenticated, service_role;
-- Keep the public WebAuthn wrapper created by 20261129140000_admin_webauthn_step_up.sql.
-- It continues to require a recent WebAuthn assertion before calling this private implementation.
REVOKE ALL ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text)
  TO authenticated;
COMMENT ON FUNCTION public.api_admin_set_account_status(bigint, text, text, text) IS
  'Admin account lifecycle transition requiring active Admin, AAL2/TOTP, and recent WebAuthn step-up. Delegates to a private compare-and-set implementation supporting suspension, reactivation, and terminal soft deletion with retained data and atomic audit.';


-- A terminal soft-deleted profile cannot be repurposed through the separate
-- Admin role-change action. Keep the same WebAuthn/AAL2 guard and lifecycle
-- advisory lock before checking the target's current state under row lock.
CREATE OR REPLACE FUNCTION public.api_admin_set_user_role(
  p_user_id bigint,
  p_role text,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_target_status text;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtext('tacresq-admin-account-lifecycle'));
  PERFORM private.tacresq_require_recent_admin_webauthn_step_up();

  SELECT p.account_status
    INTO v_target_status
    FROM public.profiles AS p
   WHERE p.id = p_user_id
   FOR UPDATE;

  IF v_target_status = 'deleted' THEN
    RAISE EXCEPTION 'Soft-deleted accounts cannot be changed through role management'
      USING ERRCODE = '42501';
  END IF;

  RETURN public.api_admin_set_user_role_internal(p_user_id, p_role, p_reason);
END;
$function$;

COMMENT ON FUNCTION public.api_admin_set_user_role(bigint, text, text) IS
  'Admin role mutation requiring active Admin, current Auth session, AAL2/TOTP and recent WebAuthn step-up; locks the target profile and rejects terminal soft-deleted accounts before delegating to the preserved role-change implementation.';

REVOKE ALL ON FUNCTION public.api_admin_set_user_role(bigint, text, text)
  FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.api_admin_set_user_role(bigint, text, text)
  TO authenticated;

-- Keep the existing non-active write guard's behavior, but make its denial
-- message accurate for both suspended and terminal soft-deleted accounts.
CREATE OR REPLACE FUNCTION private.tacresq_reject_suspended_account_write()
RETURNS trigger
LANGUAGE plpgsql
VOLATILE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  IF auth.uid() IS NOT NULL
     AND NOT private.tacresq_current_account_active() THEN
    IF TG_OP = 'DELETE' AND TG_TABLE_SCHEMA = 'public' AND TG_TABLE_NAME = 'fcm_tokens' THEN
      IF current_setting('tacresq.allow_suspended_fcm_self_cleanup', true) = 'on'
         AND OLD.profile_id = private.tacresq_auth_profile_id_for_token_cleanup() THEN
        RETURN OLD;
      END IF;
    END IF;

    RAISE EXCEPTION 'Inactive or soft-deleted accounts cannot perform protected writes'
      USING ERRCODE = '42501';
  END IF;

  IF TG_OP = 'DELETE' THEN
    RETURN OLD;
  END IF;
  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_reject_suspended_account_write()
  FROM PUBLIC, anon, authenticated, service_role;
COMMENT ON FUNCTION private.tacresq_reject_suspended_account_write() IS
  'Rejects public-table row writes made with a non-active end-user JWT, including suspended and soft-deleted accounts, even inside SECURITY DEFINER RPCs. Trusted no-user-JWT server/Auth operations retain their existing path.';

COMMIT;
