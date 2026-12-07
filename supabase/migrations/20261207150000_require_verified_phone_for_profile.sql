BEGIN;

-- A mobile number is trusted only after Supabase Auth completes phone_change
-- verification. The legacy profile RPC remains callable for compatibility,
-- but it can no longer write a phone number through user metadata.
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
BEGIN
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
  IF NEW.phone_change IS DISTINCT FROM OLD.phone_change
     AND NEW.phone_change IS NOT NULL
     AND pg_catalog.btrim(NEW.phone_change) <> '' THEN
    phone_value := pg_catalog.btrim(NEW.phone_change);
    IF phone_value !~ '^\+63[89][0-9]{9}$' THEN
      RAISE EXCEPTION 'Enter a valid Philippine mobile number in E.164 format'
        USING ERRCODE = '22023';
    END IF;

    -- Serialize same-number requests and reject any existing confirmed or
    -- pending owner to prevent duplicate Auth phone_change values.
    PERFORM pg_catalog.pg_advisory_xact_lock(
      pg_catalog.hashtextextended(phone_value, 0)
    );
    IF EXISTS (
      SELECT 1
      FROM auth.users other_user
      WHERE other_user.id <> NEW.id
        AND (
          other_user.phone = phone_value
          OR pg_catalog.btrim(coalesce(other_user.phone_change, '')) = phone_value
        )
    ) THEN
      RAISE EXCEPTION 'This mobile number cannot be used for verification'
        USING ERRCODE = '23505';
    END IF;

    changed_fields := array_append(changed_fields, 'phone_change_requested');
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

  -- auth.users.phone is changed only when Auth accepts the phone-change OTP.
  -- Never project raw_user_meta_data.phone or the pending phone_change value.
  IF NEW.phone IS DISTINCT FROM OLD.phone THEN
    IF NEW.phone_confirmed_at IS NULL THEN
      RAISE EXCEPTION 'A mobile number must be verified before it can be saved'
        USING ERRCODE = '22023';
    END IF;
    phone_value := pg_catalog.btrim(coalesce(NEW.phone, ''));
    IF phone_value !~ '^\+63[89][0-9]{9}$' THEN
      RAISE EXCEPTION 'Enter a verified Philippine mobile number in E.164 format'
        USING ERRCODE = '22023';
    END IF;
    changed_fields := array_append(changed_fields, 'phone');
  END IF;

  IF cardinality(changed_fields) = 0 THEN
    RETURN NEW;
  END IF;

  IF NEW.email IS DISTINCT FROM OLD.email
     OR (NEW.raw_user_meta_data ->> 'name')
       IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'name')
     OR NEW.phone IS DISTINCT FROM OLD.phone THEN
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
        WHEN NEW.phone IS DISTINCT FROM OLD.phone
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
AFTER UPDATE OF email, email_change, raw_user_meta_data, phone, phone_change, phone_confirmed_at
ON auth.users
FOR EACH ROW
WHEN (
  NEW.email IS DISTINCT FROM OLD.email
  OR NEW.email_change IS DISTINCT FROM OLD.email_change
  OR NEW.raw_user_meta_data IS DISTINCT FROM OLD.raw_user_meta_data
  OR NEW.phone IS DISTINCT FROM OLD.phone
  OR NEW.phone_change IS DISTINCT FROM OLD.phone_change
  OR NEW.phone_confirmed_at IS DISTINCT FROM OLD.phone_confirmed_at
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
  v_profile public.profiles%ROWTYPE;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication is required' USING ERRCODE = '28000';
  END IF;

  IF v_name = '' OR pg_catalog.char_length(v_name) > 120 THEN
    RAISE EXCEPTION 'Name must contain between 1 and 120 characters'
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

  IF v_phone IS DISTINCT FROM pg_catalog.btrim(coalesce(v_profile.phone, '')) THEN
    RAISE EXCEPTION 'Mobile number changes require SMS verification'
      USING ERRCODE = '22023';
  END IF;

  UPDATE auth.users
  SET raw_user_meta_data = pg_catalog.jsonb_set(
    coalesce(raw_user_meta_data, '{}'::jsonb),
    '{name}', pg_catalog.to_jsonb(v_name), true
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
 THEN
      RAISE EXCEPTION 'Enter a valid Philippine mobile number in E.164 format'
        USING ERRCODE = '22023';
    END IF;

    -- Supabase Auth uses the pending phone value during phone_change
    -- verification. Serialize same-number requests and reject any existing
    -- confirmed or pending owner to prevent duplicate pending phone changes.
    PERFORM pg_catalog.pg_advisory_xact_lock(
      pg_catalog.hashtextextended(phone_value, 0)
    );
    IF EXISTS (
      SELECT 1
      FROM auth.users other_user
      WHERE other_user.id <> NEW.id
        AND (
          other_user.phone = phone_value
          OR pg_catalog.btrim(coalesce(other_user.phone_change, '')) = phone_value
        )
    ) THEN
      RAISE EXCEPTION 'This mobile number cannot be used for verification'
        USING ERRCODE = '23505';
    END IF;

    changed_fields := array_append(changed_fields, 'phone_change_requested');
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

  -- auth.users.phone is changed only when Auth accepts the phone-change OTP.
  -- Never project raw_user_meta_data.phone or the pending phone_change value.
  IF NEW.phone IS DISTINCT FROM OLD.phone THEN
    IF NEW.phone_confirmed_at IS NULL THEN
      RAISE EXCEPTION 'A mobile number must be verified before it can be saved'
        USING ERRCODE = '22023';
    END IF;
    phone_value := pg_catalog.btrim(coalesce(NEW.phone, ''));
    IF phone_value !~ '^\+63[89][0-9]{9}$' THEN
      RAISE EXCEPTION 'Enter a verified Philippine mobile number in E.164 format'
        USING ERRCODE = '22023';
    END IF;
    changed_fields := array_append(changed_fields, 'phone');
  END IF;

  IF cardinality(changed_fields) = 0 THEN
    RETURN NEW;
  END IF;

  IF NEW.email IS DISTINCT FROM OLD.email
     OR (NEW.raw_user_meta_data ->> 'name')
       IS DISTINCT FROM (OLD.raw_user_meta_data ->> 'name')
     OR NEW.phone IS DISTINCT FROM OLD.phone THEN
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
        WHEN NEW.phone IS DISTINCT FROM OLD.phone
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
AFTER UPDATE OF email, email_change, raw_user_meta_data, phone, phone_change, phone_confirmed_at
ON auth.users
FOR EACH ROW
WHEN (
  NEW.email IS DISTINCT FROM OLD.email
  OR NEW.email_change IS DISTINCT FROM OLD.email_change
  OR NEW.raw_user_meta_data IS DISTINCT FROM OLD.raw_user_meta_data
  OR NEW.phone IS DISTINCT FROM OLD.phone
  OR NEW.phone_change IS DISTINCT FROM OLD.phone_change
  OR NEW.phone_confirmed_at IS DISTINCT FROM OLD.phone_confirmed_at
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
  v_profile public.profiles%ROWTYPE;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication is required' USING ERRCODE = '28000';
  END IF;

  IF v_name = '' OR pg_catalog.char_length(v_name) > 120 THEN
    RAISE EXCEPTION 'Name must contain between 1 and 120 characters'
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

  IF v_phone IS DISTINCT FROM pg_catalog.btrim(coalesce(v_profile.phone, '')) THEN
    RAISE EXCEPTION 'Mobile number changes require SMS verification'
      USING ERRCODE = '22023';
  END IF;

  UPDATE auth.users
  SET raw_user_meta_data = pg_catalog.jsonb_set(
    coalesce(raw_user_meta_data, '{}'::jsonb),
    '{name}', pg_catalog.to_jsonb(v_name), true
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
