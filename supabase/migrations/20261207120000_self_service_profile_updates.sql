BEGIN;

-- Keep profile identity protected from direct PostgREST writes. Self-service
-- edits update Auth-owned metadata through a caller-bound RPC; this trigger
-- projects the committed Auth values into the matching profile row.
ALTER TABLE public.app_action_audit_logs
  DROP CONSTRAINT app_action_audit_logs_action_check;
ALTER TABLE public.app_action_audit_logs
  ADD CONSTRAINT app_action_audit_logs_action_check
  CHECK (action IN (
    'incident_message_sent',
    'notification_marked_read',
    'duty_status_changed',
    'profile_updated'
  ));

-- A transaction-scoped permit is written only by the trusted Auth projection
-- trigger. This preserves unconditional identity immutability for all direct
-- and unrelated nested profile writes.
CREATE TABLE IF NOT EXISTS private.tacresq_profile_identity_projection_permits (
  transaction_id bigint NOT NULL,
  auth_user_id uuid NOT NULL,
  PRIMARY KEY (transaction_id, auth_user_id)
);
ALTER TABLE private.tacresq_profile_identity_projection_permits ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE private.tacresq_profile_identity_projection_permits
  FROM PUBLIC, anon, authenticated, service_role;

CREATE OR REPLACE FUNCTION public.tacresq_guard_profile_update()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  actor_role text;
  dispatcher_progress_sync boolean := false;
BEGIN
  IF auth.uid() IS NOT NULL THEN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.auth_user_id IS DISTINCT FROM OLD.auth_user_id
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
      RAISE EXCEPTION 'Profile identifiers and creation timestamps cannot be changed through the application API'
        USING ERRCODE = '42501';
    END IF;

    -- Identity is immutable even for nested triggers unless the trusted Auth
    -- projection has issued a one-transaction, one-user permit.
    IF (NEW.name IS DISTINCT FROM OLD.name
        OR NEW.email IS DISTINCT FROM OLD.email
        OR NEW.phone IS DISTINCT FROM OLD.phone)
       AND NOT EXISTS (
         SELECT 1
         FROM private.tacresq_profile_identity_projection_permits permit
         WHERE permit.transaction_id = txid_current()
           AND permit.auth_user_id = OLD.auth_user_id
           AND NEW.auth_user_id = OLD.auth_user_id
       ) THEN
      RAISE EXCEPTION 'Profile identity fields must be changed through authenticated account operations'
        USING ERRCODE = '42501';
    END IF;

    IF pg_trigger_depth() = 1 THEN
      SELECT p.role::text INTO actor_role
      FROM public.profiles p
      WHERE p.auth_user_id = auth.uid();

      IF NEW.role IS DISTINCT FROM OLD.role
         AND actor_role IS DISTINCT FROM 'admin' THEN
        RAISE EXCEPTION 'Only an administrator can change account roles'
          USING ERRCODE = '42501';
      END IF;

      IF NEW.role IS DISTINCT FROM OLD.role
         AND (OLD.role = 'admin' OR NEW.role = 'admin') THEN
        RAISE EXCEPTION 'Administrator promotion and demotion require trusted operator provisioning'
          USING ERRCODE = '42501';
      END IF;

      IF NEW.role IN ('responder', 'driver') AND NEW.duty_status IS NULL THEN
        RAISE EXCEPTION 'Field-unit accounts require an explicit duty status'
          USING ERRCODE = '22023';
      ELSIF NEW.role IN ('requester', 'dispatcher', 'admin') AND NEW.duty_status IS NOT NULL THEN
        RAISE EXCEPTION 'This role cannot have a field-unit duty status'
          USING ERRCODE = '22023';
      END IF;

      dispatcher_progress_sync := coalesce(
        actor_role = 'dispatcher'
        AND NEW.role IN ('responder', 'driver')
        AND NEW.duty_status IN ('en_route', 'on_scene', 'transporting')
        AND (
          EXISTS (
            SELECT 1 FROM public.incidents i
            WHERE i.assigned_to = OLD.id AND i.status = NEW.duty_status
          )
          OR EXISTS (
            SELECT 1
            FROM public.incident_assignments ia
            JOIN public.incidents i ON i.id = ia.incident_id
            WHERE ia.user_id = OLD.id AND i.status = NEW.duty_status
          )
        ),
        false
      );

      IF NEW.duty_status IS DISTINCT FROM OLD.duty_status
         AND NEW.role IN ('responder', 'driver')
         AND NEW.duty_status NOT IN ('available', 'off_duty')
         AND NOT dispatcher_progress_sync THEN
        RAISE EXCEPTION 'Invalid user-set duty status'
          USING ERRCODE = '22023';
      END IF;

      IF (
        EXISTS (
          SELECT 1 FROM public.incidents
          WHERE assigned_to = OLD.id
            AND status IN ('assigned', 'en_route', 'on_scene', 'transporting')
        )
        OR EXISTS (
          SELECT 1
          FROM public.incident_assignments ia
          JOIN public.incidents i ON i.id = ia.incident_id
          WHERE ia.user_id = OLD.id
            AND i.status IN ('assigned', 'en_route', 'on_scene', 'transporting')
        )
      )
      AND (NEW.role IS DISTINCT FROM OLD.role OR NEW.duty_status IS DISTINCT FROM OLD.duty_status)
      AND NOT dispatcher_progress_sync THEN
        RAISE EXCEPTION 'Finish the active incident before changing a field unit role or duty status'
          USING ERRCODE = '22023';
      END IF;
    END IF;
  END IF;

  NEW.updated_at := now();
  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.tacresq_guard_profile_update()
  FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION public.tacresq_sync_auth_identity_to_profile()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  profile_row public.profiles%ROWTYPE;
  changed_fields text[] := ARRAY[]::text[];
  name_value text;
  phone_value text;
  phone_digits text;
BEGIN
  -- Supabase Auth email and metadata changes must obey the same account-state
  -- boundary as application RPCs, including Auth requests whose DB context has
  -- no request JWT claim available to auth.uid().
  SELECT p.* INTO profile_row
  FROM public.profiles p
  WHERE p.auth_user_id = NEW.id
  FOR UPDATE;
  IF NOT FOUND OR profile_row.account_status IS DISTINCT FROM 'active' THEN
    RAISE EXCEPTION 'An active account is required to change account identity'
      USING ERRCODE = '42501';
  END IF;

  IF NEW.email IS DISTINCT FROM OLD.email THEN
    changed_fields := array_append(changed_fields, 'email');
  END IF;
  IF NEW.email_change IS DISTINCT FROM OLD.email_change
     AND NEW.email_change IS NOT NULL
     AND pg_catalog.btrim(NEW.email_change) <> '' THEN
    changed_fields := array_append(changed_fields, 'email_change_requested');
  END IF;

  IF (NEW.raw_user_meta_data ->> 'name')
      IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'name') THEN
    name_value := pg_catalog.btrim(coalesce(NEW.raw_user_meta_data ->> 'name', ''));
    IF name_value = '' OR pg_catalog.char_length(name_value) > 120 THEN
      RAISE EXCEPTION 'Name must contain between 1 and 120 characters'
        USING ERRCODE = '22023';
    END IF;
    changed_fields := array_append(changed_fields, 'name');
  END IF;

  IF (NEW.raw_user_meta_data ->> 'phone')
      IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'phone') THEN
    phone_value := pg_catalog.btrim(coalesce(NEW.raw_user_meta_data ->> 'phone', ''));
    IF phone_value = '' OR pg_catalog.char_length(phone_value) > 25
       OR phone_value !~ '^[0-9+() -]+$' THEN
      RAISE EXCEPTION 'Enter a valid mobile number' USING ERRCODE = '22023';
    END IF;
    phone_digits := pg_catalog.regexp_replace(phone_value, '[^0-9]', '', 'g');
    IF pg_catalog.length(phone_digits) NOT BETWEEN 7 AND 15 THEN
      RAISE EXCEPTION 'Mobile number must contain 7 to 15 digits'
        USING ERRCODE = '22023';
    END IF;
    changed_fields := array_append(changed_fields, 'phone');
  END IF;

  IF cardinality(changed_fields) = 0 THEN
    RETURN NEW;
  END IF;

  -- Pending email requests are audit events, not profile mutations. Avoid
  -- touching profiles.updated_at until the address is actually confirmed.
  IF NEW.email IS DISTINCT FROM OLD.email
     OR (NEW.raw_user_meta_data ->> 'name')
       IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'name')
     OR (NEW.raw_user_meta_data ->> 'phone')
       IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'phone') THEN
    INSERT INTO private.tacresq_profile_identity_projection_permits (
      transaction_id, auth_user_id
    ) VALUES (txid_current(), NEW.id)
    ON CONFLICT (transaction_id, auth_user_id) DO NOTHING;

    UPDATE public.profiles p
    SET
      email = CASE WHEN NEW.email IS DISTINCT FROM OLD.email
        THEN pg_catalog.lower(pg_catalog.btrim(NEW.email)) ELSE p.email END,
      name = CASE
        WHEN (NEW.raw_user_meta_data ->> 'name')
          IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'name')
        THEN name_value ELSE p.name END,
      phone = CASE
        WHEN (NEW.raw_user_meta_data ->> 'phone')
          IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'phone')
        THEN phone_value ELSE p.phone END
    WHERE p.auth_user_id = NEW.id
    RETURNING p.* INTO profile_row;
  END IF;

  IF profile_row.id IS NOT NULL THEN
    INSERT INTO public.app_action_audit_logs (
      actor_profile_id, actor_role, action, target_type, target_id,
      target_user_id, outcome, metadata
    ) VALUES (
      profile_row.id, profile_row.role::text, 'profile_updated', 'profile',
      profile_row.id::text, profile_row.id, 'success',
      jsonb_build_object('changed_fields', to_jsonb(changed_fields))
    );
  END IF;

  DELETE FROM private.tacresq_profile_identity_projection_permits
  WHERE transaction_id = txid_current()
    AND auth_user_id = NEW.id;

  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.tacresq_sync_auth_identity_to_profile()
  FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS tacresq_sync_auth_identity_to_profile_trigger
  ON auth.users;
CREATE TRIGGER tacresq_sync_auth_identity_to_profile_trigger
AFTER UPDATE OF email, email_change, raw_user_meta_data ON auth.users
FOR EACH ROW
WHEN (
  NEW.email IS DISTINCT FROM OLD.email
  OR NEW.email_change IS DISTINCT FROM OLD.email_change
  OR NEW.raw_user_meta_data IS DISTINCT FROM OLD.raw_user_meta_data
)
EXECUTE FUNCTION public.tacresq_sync_auth_identity_to_profile();

CREATE OR REPLACE FUNCTION public.api_update_my_profile(
  p_name text,
  p_phone text
)
RETURNS public.profiles
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  v_uid uuid := auth.uid();
  v_name text := pg_catalog.btrim(coalesce(p_name, ''));
  v_phone text := pg_catalog.btrim(coalesce(p_phone, ''));
  v_digits text;
  v_profile public.profiles%ROWTYPE;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication is required' USING ERRCODE = '28000';
  END IF;

  IF v_name = '' OR pg_catalog.char_length(v_name) > 120 THEN
    RAISE EXCEPTION 'Name must contain between 1 and 120 characters'
      USING ERRCODE = '22023';
  END IF;
  IF v_phone = '' OR pg_catalog.char_length(v_phone) > 25
     OR v_phone !~ '^[0-9+() -]+$' THEN
    RAISE EXCEPTION 'Enter a valid mobile number' USING ERRCODE = '22023';
  END IF;
  v_digits := pg_catalog.regexp_replace(v_phone, '[^0-9]', '', 'g');
  IF pg_catalog.length(v_digits) NOT BETWEEN 7 AND 15 THEN
    RAISE EXCEPTION 'Mobile number must contain 7 to 15 digits'
      USING ERRCODE = '22023';
  END IF;

  SELECT p.* INTO v_profile
  FROM public.profiles p
  WHERE p.auth_user_id = v_uid
  FOR UPDATE;
  IF NOT FOUND OR v_profile.account_status IS DISTINCT FROM 'active' THEN
    RAISE EXCEPTION 'An active account is required to edit profile details'
      USING ERRCODE = '42501';
  END IF;

  UPDATE auth.users
  SET raw_user_meta_data = pg_catalog.jsonb_set(
    pg_catalog.jsonb_set(
      coalesce(raw_user_meta_data, '{}'::jsonb),
      '{name}', pg_catalog.to_jsonb(v_name), true
    ),
    '{phone}', pg_catalog.to_jsonb(v_phone), true
  )
  WHERE id = v_uid;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Authenticated account was not found'
      USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_profile
  FROM public.profiles
  WHERE auth_user_id = v_uid;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Account profile could not be updated'
      USING ERRCODE = '42501';
  END IF;

  RETURN v_profile;
END;
$function$;

REVOKE ALL ON FUNCTION public.api_update_my_profile(text, text)
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_update_my_profile(text, text)
  TO authenticated;

COMMIT;
