-- Runtime contract for the staged account-lifecycle schema and current-state helper.
-- Executed only by the disposable PostgreSQL migration replay harness.
DO $schema_contract$
DECLARE
  helper_oid oid := to_regprocedure('private.tacresq_current_account_active()');
  helper_settings text[];
  helper_source text;
  helper_volatility "char";
  helper_is_definer boolean;
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'profiles'
      AND column_name = 'account_status' AND is_nullable = 'NO'
      AND column_default LIKE '%active%'
  ) THEN
    RAISE EXCEPTION 'Profiles must default new accounts to active';
  END IF;
  IF helper_oid IS NULL THEN
    RAISE EXCEPTION 'Current-account active-state helper is missing';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_constraint
    WHERE conrelid = 'public.profiles'::regclass
      AND conname = 'profiles_account_lifecycle_metadata_check'
  ) OR NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_constraint
    WHERE conrelid = 'public.profiles'::regclass
      AND conname = 'profiles_account_status_check'
      AND pg_get_constraintdef(oid) ILIKE '%deleted%'
  ) THEN
    RAISE EXCEPTION 'Profile lifecycle constraints must include terminal soft-deleted status and metadata';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_constraint
    WHERE conrelid = 'public.account_lifecycle_audit_logs'::regclass
      AND conname = 'account_lifecycle_audit_transition_check'
      AND pg_get_constraintdef(oid) ILIKE '%account_soft_deleted%'
  ) THEN
    RAISE EXCEPTION 'Lifecycle audit must accept only the explicit soft-delete transition';
  END IF;

  SELECT p.prosecdef, p.proconfig, p.prosrc, p.provolatile
    INTO helper_is_definer, helper_settings, helper_source, helper_volatility
    FROM pg_catalog.pg_proc p
   WHERE p.oid = to_regprocedure('private.tacresq_current_account_active()');
  IF helper_is_definer IS DISTINCT FROM true
     OR helper_volatility IS DISTINCT FROM 'v'
     OR NOT (coalesce(helper_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR helper_source NOT ILIKE '%FOR SHARE%' THEN
    RAISE EXCEPTION 'Current-account helper must be VOLATILE SECURITY DEFINER, pin search_path, and lock the caller profile FOR SHARE';
  END IF;
  IF NOT has_function_privilege('authenticated', helper_oid, 'EXECUTE')
     OR has_function_privilege('anon', helper_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Current-account helper must be callable only by authenticated clients';
  END IF;

  IF NOT has_function_privilege('authenticated', 'private.tacresq_actor_role()', 'EXECUTE')
     OR has_function_privilege('anon', 'private.tacresq_actor_role()', 'EXECUTE')
     OR NOT has_function_privilege('authenticated', 'private.tacresq_auth_profile_id()', 'EXECUTE')
     OR has_function_privilege('anon', 'private.tacresq_auth_profile_id()', 'EXECUTE') THEN
    RAISE EXCEPTION 'Account-aware identity helpers must remain authenticated-only';
  END IF;
  IF has_function_privilege('authenticated', 'private.tacresq_require_admin_mfa()', 'EXECUTE')
     OR has_function_privilege('anon', 'private.tacresq_require_admin_mfa()', 'EXECUTE') THEN
    RAISE EXCEPTION 'The shared Admin MFA helper must remain internal to protected wrappers';
  END IF;
  -- Actor-role is used in read-only RLS and must not acquire a row lock.
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid = to_regprocedure('private.tacresq_actor_role()')
      AND p.prosecdef
      AND p.provolatile = 's'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc ILIKE '%account_status = ''active''%'
      AND p.prosrc NOT ILIKE '%FOR SHARE%'
  ) THEN
    RAISE EXCEPTION 'Actor-role helper must be STABLE, pinned, active-state filtered, and non-locking for read-only RLS';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid = to_regprocedure('private.tacresq_auth_profile_id()')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc ILIKE '%account_status = ''active''%'
      AND p.prosrc ILIKE '%FOR SHARE%'
  ) THEN
    RAISE EXCEPTION 'Profile-ID helper must retain its VOLATILE share-locking active-state guard';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_class c
    WHERE c.oid = 'public.account_lifecycle_audit_logs'::regclass
      AND c.relrowsecurity
  ) THEN
    RAISE EXCEPTION 'Account lifecycle audit table must have RLS enabled';
  END IF;
  IF has_table_privilege('authenticated', 'public.account_lifecycle_audit_logs', 'SELECT')
     OR has_table_privilege('authenticated', 'public.account_lifecycle_audit_logs', 'INSERT')
     OR has_table_privilege('authenticated', 'public.account_lifecycle_audit_logs', 'UPDATE')
     OR has_table_privilege('authenticated', 'public.account_lifecycle_audit_logs', 'DELETE')
     OR has_table_privilege('anon', 'public.account_lifecycle_audit_logs', 'SELECT')
     OR has_table_privilege('service_role', 'public.account_lifecycle_audit_logs', 'INSERT') THEN
    RAISE EXCEPTION 'Account lifecycle audit table must not expose client or service-role writes/reads';
  END IF;
  IF has_sequence_privilege('authenticated', 'public.account_lifecycle_audit_logs_id_seq', 'USAGE')
     OR has_sequence_privilege('anon', 'public.account_lifecycle_audit_logs_id_seq', 'USAGE') THEN
    RAISE EXCEPTION 'Account lifecycle audit sequence must not be exposed to client roles';
  END IF;

  IF has_column_privilege('authenticated', 'public.profiles', 'account_status', 'UPDATE')
     OR has_column_privilege('authenticated', 'public.profiles', 'suspended_at', 'UPDATE')
     OR has_column_privilege('authenticated', 'public.profiles', 'suspended_by', 'UPDATE')
     OR has_column_privilege('authenticated', 'public.profiles', 'suspension_reason', 'UPDATE') THEN
    RAISE EXCEPTION 'Authenticated clients must not directly update account lifecycle fields';
  END IF;

  IF has_table_privilege('authenticated', 'public.profiles', 'UPDATE') THEN
    RAISE EXCEPTION 'Authenticated users must not retain table-level UPDATE on profiles';
  END IF;
  IF NOT has_column_privilege('authenticated', 'public.profiles', 'duty_status', 'UPDATE')
     OR NOT has_column_privilege('authenticated', 'public.profiles', 'updated_at', 'UPDATE') THEN
    RAISE EXCEPTION 'The SECURITY INVOKER duty-status RPC lost its narrow profile column grants';
  END IF;
  IF EXISTS (
    SELECT 1
    FROM pg_catalog.pg_attribute AS profile_column
    WHERE profile_column.attrelid = 'public.profiles'::regclass
      AND profile_column.attnum > 0
      AND NOT profile_column.attisdropped
      AND profile_column.attname NOT IN ('duty_status', 'updated_at')
      AND has_column_privilege(
        'authenticated', 'public.profiles', profile_column.attname, 'UPDATE'
      )
  ) THEN
    RAISE EXCEPTION 'Authenticated profile UPDATE must be limited to duty_status and updated_at';
  END IF;

  -- No directly granted public table may bypass RLS entirely.
  IF EXISTS (
    SELECT 1
      FROM pg_catalog.pg_class c
      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public'
       AND c.relkind IN ('r', 'p')
       AND NOT c.relrowsecurity
       AND (
         has_table_privilege('authenticated', c.oid, 'SELECT')
         OR has_table_privilege('authenticated', c.oid, 'INSERT')
         OR has_table_privilege('authenticated', c.oid, 'UPDATE')
         OR has_table_privilege('authenticated', c.oid, 'DELETE')
         OR has_any_column_privilege('authenticated', c.oid, 'SELECT')
         OR has_any_column_privilege('authenticated', c.oid, 'INSERT')
         OR has_any_column_privilege('authenticated', c.oid, 'UPDATE')
       )
  ) THEN
    RAISE EXCEPTION 'A public table with authenticated privileges has RLS disabled';
  END IF;

  -- Every public table with a direct authenticated grant must have the
  -- restrictive account-state predicate, not merely its original role policy.
  IF EXISTS (
    SELECT 1
      FROM pg_catalog.pg_class c
      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public'
       AND c.relkind IN ('r', 'p')
       AND c.relrowsecurity
       AND c.relname <> 'fcm_tokens'
       AND (
         has_table_privilege('authenticated', c.oid, 'SELECT')
         OR has_table_privilege('authenticated', c.oid, 'INSERT')
         OR has_table_privilege('authenticated', c.oid, 'UPDATE')
         OR has_table_privilege('authenticated', c.oid, 'DELETE')
         OR has_any_column_privilege('authenticated', c.oid, 'SELECT')
         OR has_any_column_privilege('authenticated', c.oid, 'INSERT')
         OR has_any_column_privilege('authenticated', c.oid, 'UPDATE')
       )
       AND NOT EXISTS (
         SELECT 1 FROM pg_catalog.pg_policies p
          WHERE p.schemaname = 'public'
            AND p.tablename = c.relname
            AND p.policyname = 'tacresq_active_account_required'
            AND p.permissive = 'RESTRICTIVE'
            AND p.cmd = 'ALL'
            AND 'authenticated' = ANY(p.roles)
       )
  ) THEN
    RAISE EXCEPTION 'A public table with authenticated privileges is missing the restrictive active-account RLS policy';
  END IF;

  -- FCM deliberately uses operation-specific restrictive policies so
  -- suspended users can retain only the narrow self-unregister DELETE path.
  IF (
    SELECT count(*)
      FROM pg_catalog.pg_policies p
     WHERE p.schemaname = 'public'
       AND p.tablename = 'fcm_tokens'
       AND p.policyname IN (
         'tacresq_fcm_select_requires_active',
         'tacresq_fcm_insert_requires_active',
         'tacresq_fcm_update_requires_active'
       )
       AND p.permissive = 'RESTRICTIVE'
       AND 'authenticated' = ANY(p.roles)
       AND (
         coalesce(p.qual, '') ILIKE '%tacresq_current_account_active_read%'
         OR coalesce(p.with_check, '') ILIKE '%tacresq_current_account_active_read%'
       )
  ) <> 3 THEN
    RAISE EXCEPTION 'FCM SELECT/INSERT/UPDATE must each have a restrictive non-locking active-account policy';
  END IF;
  IF EXISTS (
    SELECT 1 FROM pg_catalog.pg_policies p
     WHERE p.schemaname = 'public'
       AND p.tablename = 'fcm_tokens'
       AND p.policyname = 'tacresq_active_account_required'
  ) THEN
    RAISE EXCEPTION 'FCM must not retain the legacy all-operations locking account policy';
  END IF;

  IF EXISTS (
    SELECT 1
      FROM pg_catalog.pg_class c
      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public'
       AND c.relkind IN ('r', 'p')
       AND NOT EXISTS (
         SELECT 1
           FROM pg_catalog.pg_trigger t
          WHERE t.tgrelid = c.oid
            AND t.tgname = 'tacresq_active_account_write_guard'
            AND t.tgenabled = 'O'
            AND t.tgfoid = to_regprocedure('private.tacresq_reject_suspended_account_write()')
            AND NOT t.tgisinternal
       )
  ) THEN
    RAISE EXCEPTION 'A public table is missing the enabled suspended-account write guard trigger';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid = to_regprocedure('private.tacresq_reject_suspended_account_write()')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc ILIKE '%private.tacresq_current_account_active()%'
  ) OR has_function_privilege('authenticated', 'private.tacresq_reject_suspended_account_write()', 'EXECUTE')
    OR has_function_privilege('anon', 'private.tacresq_reject_suspended_account_write()', 'EXECUTE') THEN
    RAISE EXCEPTION 'Suspended-account write trigger function must be pinned, privileged, and non-callable by clients';
  END IF;

  -- Legacy incident-create RPCs write through public.incidents too. Assert
  -- this specific table has the active-account trigger, not only that the
  -- current table inventory happens to be complete.
  IF NOT EXISTS (
    SELECT 1
      FROM pg_catalog.pg_trigger t
     WHERE t.tgrelid = 'public.incidents'::regclass
       AND t.tgname = 'tacresq_active_account_write_guard'
       AND t.tgenabled = 'O'
       AND t.tgfoid = to_regprocedure('private.tacresq_reject_suspended_account_write()')
       AND NOT t.tgisinternal
  ) THEN
    RAISE EXCEPTION 'Legacy and current incident creation paths must be covered by the active-account INSERT trigger';
  END IF;

  -- The location invariant function is a trigger implementation, not a
  -- PostgREST RPC. Trigger execution does not require caller EXECUTE grants.
  IF NOT EXISTS (
    SELECT 1
      FROM pg_catalog.pg_trigger t
     WHERE t.tgrelid = 'public.incidents'::regclass
       AND t.tgname = 'incidents_require_location_before_write'
       AND t.tgenabled = 'O'
       AND t.tgfoid = to_regprocedure('public.tacresq_require_incident_location()')
       AND NOT t.tgisinternal
  ) OR has_function_privilege('anon', 'public.tacresq_require_incident_location()', 'EXECUTE')
    OR has_function_privilege('authenticated', 'public.tacresq_require_incident_location()', 'EXECUTE')
    OR has_function_privilege('service_role', 'public.tacresq_require_incident_location()', 'EXECUTE') THEN
    RAISE EXCEPTION 'Incident location trigger must remain attached and not directly executable by client/service roles';
  END IF;
END;
$schema_contract$;

-- The same, still-valid JWT subject is reused before and after the server-side
-- profile state change. No token refresh, expiry, or revocation is involved.
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES (
  '00000000-0000-4000-8000-000000000991',
  'account-lifecycle-991@example.test',
  '{"name":"Lifecycle Contract","phone":"+63917000991","role":"requester"}'::jsonb
);

-- Disposable SECURITY DEFINER writer simulates a privileged application RPC.
-- It is removed before the replay's general callable-definer inventory runs.
CREATE OR REPLACE FUNCTION public.test_account_lifecycle_definer_write()
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $test$
BEGIN
  UPDATE public.profiles
     SET updated_at = clock_timestamp()
   WHERE auth_user_id = auth.uid();
END;
$test$;
REVOKE ALL ON FUNCTION public.test_account_lifecycle_definer_write()
  FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.test_account_lifecycle_definer_write()
  TO authenticated;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000991', false);
SET ROLE authenticated;
DO $active_account_contract$
DECLARE
  visible_profile_count bigint;
BEGIN
  IF private.tacresq_current_account_active() IS DISTINCT FROM true
     OR private.tacresq_auth_profile_id() IS NULL
     OR private.tacresq_actor_role() IS DISTINCT FROM 'requester' THEN
    RAISE EXCEPTION 'Newly created profile must resolve as active for its authenticated caller';
  END IF;
  SELECT count(*) INTO visible_profile_count
    FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';
  IF visible_profile_count <> 1 THEN
    RAISE EXCEPTION 'Active-account restrictive RLS must preserve the caller profile read';
  END IF;
  PERFORM public.api_update_my_profile('Updated Contract Name', '+63917000991');
  IF NOT EXISTS (
    SELECT 1 FROM public.profiles
    WHERE auth_user_id = auth.uid()
      AND name = 'Updated Contract Name'
      AND phone = '+63917000991'
  ) THEN
    RAISE EXCEPTION 'Authenticated name update changed the existing profile phone or failed to project the name';
  END IF;
  BEGIN
    PERFORM public.api_update_my_profile('Updated Contract Name', '+639170000992');
    RAISE EXCEPTION 'Profile RPC unexpectedly accepted an unverified phone change';
  EXCEPTION WHEN invalid_parameter_value THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_update_my_profile('', '+63917000991');
    RAISE EXCEPTION 'Profile RPC unexpectedly accepted an empty name';
  EXCEPTION WHEN invalid_parameter_value THEN
    NULL;
  END;
  BEGIN
    UPDATE public.profiles SET name = 'Direct table write must fail'
    WHERE auth_user_id = auth.uid();
    RAISE EXCEPTION 'Direct profile identity update unexpectedly succeeded';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  PERFORM public.test_account_lifecycle_definer_write();
END;
$active_account_contract$;
RESET ROLE;

-- Auth metadata is user-editable through Supabase Auth. The trusted trigger
-- validates name metadata independently, but never treats metadata phone as verified.
DO $auth_metadata_validation$
BEGIN
  BEGIN
    UPDATE auth.users
    SET raw_user_meta_data = jsonb_set(
      coalesce(raw_user_meta_data, '{}'::jsonb),
      '{name}', '""'::jsonb, true
    )
    WHERE id = auth.uid();
    RAISE EXCEPTION 'Auth metadata trigger unexpectedly accepted an empty name';
  EXCEPTION WHEN invalid_parameter_value THEN
    NULL;
  END;
  UPDATE auth.users
  SET raw_user_meta_data = jsonb_set(
    coalesce(raw_user_meta_data, '{}'::jsonb),
    '{phone}', '"invalid-phone"'::jsonb, true
  )
  WHERE id = auth.uid();

  IF NOT EXISTS (
    SELECT 1 FROM public.profiles
    WHERE auth_user_id = auth.uid()
      AND phone = '+63917000991'
  ) THEN
    RAISE EXCEPTION 'Unverified user metadata phone unexpectedly changed the trusted profile phone';
  END IF;
END;
$auth_metadata_validation$;

-- Pending Auth phone changes are audited without changing the trusted profile phone.
DO $phone_change_request_contract$
BEGIN
  -- A second account reserves another pending number. A duplicate pending
  -- request must fail before Auth can issue an OTP for the same destination.
  INSERT INTO auth.users (id, email, raw_user_meta_data)
  VALUES (
    '00000000-0000-4000-8000-000000000997',
    'account-lifecycle-phone-collision@example.test',
    '{"name":"Phone Collision Contract","phone":"+63917000997","role":"requester"}'::jsonb
  );
  UPDATE auth.users
  SET phone_change = '+639170000993'
  WHERE id = '00000000-0000-4000-8000-000000000997';

  BEGIN
    UPDATE auth.users
    SET phone_change = '+639170000993'
    WHERE id = auth.uid();
    RAISE EXCEPTION 'Duplicate pending phone-change number was unexpectedly accepted';
  EXCEPTION WHEN unique_violation THEN
    NULL;
  END;

  UPDATE auth.users
  SET phone_change = '+639170000992'
  WHERE id = auth.uid();

  IF NOT EXISTS (
    SELECT 1 FROM public.profiles
    WHERE auth_user_id = auth.uid()
      AND phone = '+63917000991'
  ) THEN
    RAISE EXCEPTION 'Pending phone-change request unexpectedly changed the trusted profile phone';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.app_action_audit_logs
    WHERE actor_profile_id = private.tacresq_auth_profile_id()
      AND action = 'profile_updated'
      AND metadata = '{"changed_fields":["phone_change_requested"]}'::jsonb
  ) THEN
    RAISE EXCEPTION 'Pending phone-change request did not create a privacy-safe audit event';
  END IF;

  BEGIN
    UPDATE auth.users
    SET phone = '+639170000992',
        phone_confirmed_at = NULL
    WHERE id = auth.uid();
    RAISE EXCEPTION 'Auth trigger unexpectedly accepted an unverified phone change';
  EXCEPTION WHEN invalid_parameter_value THEN
    NULL;
  END;

  UPDATE auth.users
  SET phone = '+639170000992',
      phone_confirmed_at = now(),
      phone_change = ''
  WHERE id = auth.uid();

  IF NOT EXISTS (
    SELECT 1 FROM public.profiles
    WHERE auth_user_id = auth.uid()
      AND phone = '+639170000992'
  ) THEN
    RAISE EXCEPTION 'Confirmed Auth phone was not projected to the profile';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.app_action_audit_logs
    WHERE actor_profile_id = private.tacresq_auth_profile_id()
      AND action = 'profile_updated'
      AND metadata = '{"changed_fields":["phone"]}'::jsonb
  ) THEN
    RAISE EXCEPTION 'Confirmed phone change did not create a privacy-safe audit event';
  END IF;
END;
$phone_change_request_contract$;

-- Audit rows are intentionally unreadable to authenticated clients. Verify the
-- server-written event as the migration owner while retaining the same JWT
-- subject claim used by the authenticated profile update above.
DO $profile_audit_contract$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM public.app_action_audit_logs
    WHERE actor_profile_id = private.tacresq_auth_profile_id()
      AND action = 'profile_updated'
      AND target_type = 'profile'
      AND metadata = '{"changed_fields":["name"]}'::jsonb
  ) THEN
    RAISE EXCEPTION 'Successful profile edit did not create a field-name-only audit event';
  END IF;
END;
$profile_audit_contract$;

-- A pending Auth email change is recorded without exposing the address or
-- prematurely changing the profile's confirmed email.
DO $email_change_request_audit_contract$
BEGIN
  UPDATE auth.users
  SET email_change = 'pending-email-change@example.test'
  WHERE id = auth.uid();

  IF NOT EXISTS (
    SELECT 1 FROM public.app_action_audit_logs
    WHERE actor_profile_id = private.tacresq_auth_profile_id()
      AND action = 'profile_updated'
      AND target_type = 'profile'
      AND metadata = '{"changed_fields":["email_change_requested"]}'::jsonb
  ) THEN
    RAISE EXCEPTION 'Pending email-change request did not create a privacy-safe audit event';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM public.profiles
    WHERE auth_user_id = auth.uid()
      AND email = 'account-lifecycle-991@example.test'
  ) THEN
    RAISE EXCEPTION 'Pending email-change request must not change the confirmed profile email';
  END IF;

  -- Simulate Supabase completing the confirmation. The profile receives only
  -- the confirmed address; clearing email_change must not be logged as a new
  -- pending request.
  UPDATE auth.users
  SET email = 'confirmed-email-change@example.test',
      email_change = ''
  WHERE id = auth.uid();

  IF NOT EXISTS (
    SELECT 1 FROM public.app_action_audit_logs
    WHERE actor_profile_id = private.tacresq_auth_profile_id()
      AND action = 'profile_updated'
      AND target_type = 'profile'
      AND metadata = '{"changed_fields":["email"]}'::jsonb
  ) THEN
    RAISE EXCEPTION 'Confirmed email change did not create a field-name-only audit event';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.profiles
    WHERE auth_user_id = auth.uid()
      AND email = 'confirmed-email-change@example.test'
  ) THEN
    RAISE EXCEPTION 'Confirmed Auth email was not projected to the profile';
  END IF;
END;
$email_change_request_audit_contract$;

-- Trusted fixture setup simulates the future atomic suspension transaction.
-- Clear only the test connection's claims for the privileged fixture write,
-- then restore the exact same JWT subject without refreshing or revoking it.
SELECT set_config('request.jwt.claim.sub', '', false);
UPDATE public.profiles
   SET account_status = 'suspended',
       suspended_at = clock_timestamp(),
       suspended_by = id,
       suspension_reason = 'Synthetic suspension contract fixture'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000991', false);

-- Supabase Auth's own user-update endpoint must not let a suspended account
-- bypass the public RPC guard by changing email or user metadata directly.
DO $suspended_auth_identity_contract$
BEGIN
  BEGIN
    UPDATE auth.users
    SET email_change = 'suspended-pending-email@example.test'
    WHERE id = auth.uid();
    RAISE EXCEPTION 'Suspended caller unexpectedly requested an Auth email change';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    UPDATE auth.users
    SET email = 'suspended-email-change@example.test'
    WHERE id = auth.uid();
    RAISE EXCEPTION 'Suspended caller unexpectedly changed Auth email';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    UPDATE auth.users
    SET raw_user_meta_data = jsonb_set(
      coalesce(raw_user_meta_data, '{}'::jsonb),
      '{name}', '"Suspended Metadata Change"'::jsonb, true
    )
    WHERE id = auth.uid();
    RAISE EXCEPTION 'Suspended caller unexpectedly changed Auth metadata';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
END;
$suspended_auth_identity_contract$;

SET ROLE authenticated;
DO $still_valid_jwt_denial$
DECLARE
  visible_profile_count bigint;
BEGIN
  IF public.api_me() IS NOT NULL THEN
    RAISE EXCEPTION 'Suspended caller must not resolve an active profile through api_me';
  END IF;
  IF private.tacresq_current_account_active() IS DISTINCT FROM false
     OR private.tacresq_auth_profile_id() IS NOT NULL
     OR private.tacresq_actor_role() IS NOT NULL THEN
    RAISE EXCEPTION 'A suspended profile must fail all active identity helpers with the same valid JWT';
  END IF;
  BEGIN
    PERFORM public.test_account_lifecycle_definer_write();
    RAISE EXCEPTION 'SECURITY DEFINER table write unexpectedly succeeded for a suspended caller';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_update_my_profile('Suspended edit must fail', '+63917000993');
    RAISE EXCEPTION 'Suspended caller unexpectedly updated account profile details';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_my_notifications(10);
    RAISE EXCEPTION 'Suspended caller unexpectedly read notification history';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_my_unread_notifications_page(10, NULL, NULL);
    RAISE EXCEPTION 'Suspended caller unexpectedly read paginated unread notifications';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_my_notification(1);
    RAISE EXCEPTION 'Suspended caller unexpectedly read a notification detail';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_ack_emergency_notification(1);
    RAISE EXCEPTION 'Suspended caller unexpectedly acknowledged an emergency notification';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_my_unacknowledged_emergency_alerts_page(10, NULL, NULL);
    RAISE EXCEPTION 'Suspended caller unexpectedly read unacknowledged emergency alerts';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_my_incident_messages(1, 10, NULL);
    RAISE EXCEPTION 'Suspended caller unexpectedly read incident chat history';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_send_incident_message(
      1, 'Suspended idempotent text retry must fail',
      '00000000-0000-4000-8000-000000000981'::uuid
    );
    RAISE EXCEPTION 'Suspended caller unexpectedly replayed a text-message operation';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_reserve_incident_image_upload(
      1, 'image/jpeg', 4,
      '00000000-0000-4000-8000-000000000982'::uuid
    );
    RAISE EXCEPTION 'Suspended caller unexpectedly replayed an image reservation';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_send_incident_image_message(
      1, '', '1/1/00000000-0000-4000-8000-000000000983.jpg',
      'image/jpeg', 4, '00000000-0000-4000-8000-000000000983'::uuid
    );
    RAISE EXCEPTION 'Suspended caller unexpectedly replayed an image-message operation';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_create_incident_v4(
      'medical', 'Suspended SOS must fail', 14.0, 121.0, 5.0,
      'test location', clock_timestamp(), 'gps',
      '00000000-0000-4000-8000-000000000984'::uuid
    );
    RAISE EXCEPTION 'Suspended requester unexpectedly replayed or created an SOS';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_cancel_my_incident(1);
    RAISE EXCEPTION 'Suspended requester unexpectedly accessed incident cancellation';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_update_my_incident(
      1, 'medical', 'Suspended requester edit must fail',
      14.0, 121.0, 5.0, 'test location', clock_timestamp(),
      'gps', true
    );
    RAISE EXCEPTION 'Suspended requester unexpectedly edited an incident';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_reserve_incident_media_edit_upload(
      1, '00000000-0000-4000-8000-000000000985'::uuid,
      'image/jpeg', 4, NULL
    );
    RAISE EXCEPTION 'Suspended requester unexpectedly reserved an incident media edit upload';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_finalize_incident_media_edit_upload(
      '00000000-0000-4000-8000-000000000986'::uuid
    );
    RAISE EXCEPTION 'Suspended requester unexpectedly finalized an incident media edit upload';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_remove_incident_media_attachment(
      '00000000-0000-4000-8000-000000000987'::uuid
    );
    RAISE EXCEPTION 'Suspended requester unexpectedly removed an incident media attachment';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  IF public.api_claim_incident(1)->>'code' IS DISTINCT FROM 'UNAUTHORIZED' THEN
    RAISE EXCEPTION 'Suspended caller must not enter the incident claim workflow';
  END IF;
  SELECT count(*) INTO visible_profile_count
    FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';
  IF visible_profile_count <> 0 THEN
    RAISE EXCEPTION 'Restrictive RLS must hide the suspended caller profile while the same JWT remains valid';
  END IF;
  BEGIN
    INSERT INTO public.account_lifecycle_audit_logs (
      actor_profile_id, actor_identity, target_profile_id, action,
      previous_status, new_status, reason
    ) VALUES (
      1, 'Unauthorized fixture', 1, 'account_suspended',
      'active', 'suspended', 'Client must not write audit rows'
    );
    RAISE EXCEPTION 'Authenticated client unexpectedly inserted an account audit row';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
END;
$still_valid_jwt_denial$;
RESET ROLE;

-- Use a real field-unit role for the claim-path negative test. A requester
-- would receive an empty claim queue even while active, which could mask a
-- broken suspended-account guard.
SELECT set_config('request.jwt.claim.sub', '', false);
SELECT set_config('request.jwt.claims', '', false);
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES (
  '00000000-0000-4000-8000-000000000996',
  'account-lifecycle-responder-996@example.test',
  '{"name":"Suspended Responder Contract","phone":"+63917000996","role":"responder"}'::jsonb
);
UPDATE public.profiles
   SET role = 'responder',
       duty_status = 'available',
       account_status = 'suspended',
       suspended_at = clock_timestamp(),
       suspended_by = id,
       suspension_reason = 'Synthetic suspended responder fixture'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000996';
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000996', false);
SET ROLE authenticated;
DO $suspended_responder_claim_contract$
BEGIN
  IF public.api_claimable_incidents() IS DISTINCT FROM '[]'::jsonb THEN
    RAISE EXCEPTION 'Suspended responder unexpectedly received claimable incident data';
  END IF;
  IF public.api_claim_incident(1)->>'code' IS DISTINCT FROM 'UNAUTHORIZED' THEN
    RAISE EXCEPTION 'Suspended responder unexpectedly entered the incident claim workflow';
  END IF;
END;
$suspended_responder_claim_contract$;
RESET ROLE;

-- Invalid lifecycle combinations must be rejected by the table constraint.
SELECT set_config('request.jwt.claim.sub', '', false);
DO $invalid_state_contract$
BEGIN
  BEGIN
    UPDATE public.profiles
       SET suspended_at = NULL
     WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';
    RAISE EXCEPTION 'Suspended state without timestamp must be rejected';
  EXCEPTION WHEN check_violation THEN
    NULL;
  END;
END;
$invalid_state_contract$;

-- Reactivation is also a trusted fixture write; restore the same subject for
-- the post-commit active-state assertion.
UPDATE public.profiles
   SET account_status = 'active',
       suspended_at = NULL,
       suspended_by = NULL,
       suspension_reason = NULL
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000991', false);

SET ROLE authenticated;
DO $reactivation_contract$
BEGIN
  IF private.tacresq_current_account_active() IS DISTINCT FROM true THEN
    RAISE EXCEPTION 'Reactivated profile must pass the current-state helper';
  END IF;
END;
$reactivation_contract$;
RESET ROLE;

-- Owner-side fixture insertion proves the audit immutability trigger is active.
INSERT INTO public.account_lifecycle_audit_logs (
  actor_profile_id, actor_identity, target_profile_id, action,
  previous_status, new_status, reason
)
SELECT id, 'Synthetic contract actor', id, 'account_suspended',
       'active', 'suspended', 'Synthetic immutable audit contract'
  FROM public.profiles
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';

DO $immutable_audit_contract$
DECLARE
  audit_id bigint;
BEGIN
  SELECT id INTO audit_id
    FROM public.account_lifecycle_audit_logs
   WHERE actor_identity = 'Synthetic contract actor';
  IF audit_id IS NULL THEN
    RAISE EXCEPTION 'Synthetic lifecycle audit row was not created';
  END IF;
  BEGIN
    UPDATE public.account_lifecycle_audit_logs
       SET reason = 'Tampered audit record'
     WHERE id = audit_id;
    RAISE EXCEPTION 'Account lifecycle audit UPDATE unexpectedly succeeded';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  IF NOT EXISTS (
    SELECT 1 FROM public.account_lifecycle_audit_logs
    WHERE id = audit_id AND reason = 'Synthetic immutable audit contract'
  ) THEN
    RAISE EXCEPTION 'Append-only audit row changed after rejected mutation';
  END IF;
END;
$immutable_audit_contract$;

DROP FUNCTION public.test_account_lifecycle_definer_write();

-- A suspended Admin with a still-valid AAL2/TOTP JWT must fail the shared
-- database MFA gate; the UI gate alone is not the authorization boundary.
SELECT set_config('request.jwt.claim.sub', '', false);
SELECT set_config('request.jwt.claims', '', false);
INSERT INTO auth.users (id, email, raw_user_meta_data)
VALUES (
  '00000000-0000-4000-8000-000000000992',
  'account-lifecycle-admin-992@example.test',
  '{"name":"Suspended Admin Contract","phone":"+63917000992","role":"requester"}'::jsonb
);
UPDATE public.profiles
   SET role = 'admin',
       duty_status = NULL,
       account_status = 'suspended',
       suspended_at = clock_timestamp(),
       suspended_by = id,
       suspension_reason = 'Synthetic suspended Admin fixture'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000992';

INSERT INTO auth.sessions (id, user_id)
VALUES (
  '10000000-0000-4000-8000-000000000992',
  '00000000-0000-4000-8000-000000000992'
);

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000992', false);
SELECT set_config(
  'request.jwt.claims',
  '{"sub":"00000000-0000-4000-8000-000000000992","session_id":"10000000-0000-4000-8000-000000000992","aal":"aal2","amr":[{"method":"totp"}]}',
  false
);
SET ROLE authenticated;
DO $suspended_admin_mfa_contract$
BEGIN
  BEGIN
    PERFORM public.api_admin_list_users_page(25, 0, '', 'all');
    RAISE EXCEPTION 'Suspended Admin unexpectedly passed the TOTP-protected directory RPC';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_admin_list_account_lifecycle_events(5, 0);
    RAISE EXCEPTION 'Suspended Admin unexpectedly read account lifecycle history';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
END;
$suspended_admin_mfa_contract$;
RESET ROLE;

-- A suspended dispatcher must not receive the field-unit directory through
-- the SECURITY INVOKER RPC or its active-aware role helper.
SELECT set_config('request.jwt.claim.sub', '', false);
SELECT set_config('request.jwt.claims', '', false);
UPDATE public.profiles
   SET role = 'dispatcher',
       duty_status = NULL,
       account_status = 'suspended',
       suspended_at = clock_timestamp(),
       suspended_by = id,
       suspension_reason = 'Synthetic suspended dispatcher fixture'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000991';
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000991', false);
SET ROLE authenticated;
DO $suspended_dispatcher_directory_contract$
BEGIN
  BEGIN
    PERFORM public.api_units();
    RAISE EXCEPTION 'Suspended dispatcher unexpectedly passed api_units';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
END;
$suspended_dispatcher_directory_contract$;
RESET ROLE;

-- The website transition is authenticated-callable only. Its own function
-- body enforces active Admin + current session + AAL2/TOTP; mutations additionally require fresh WebAuthn.
DO $transition_rpc_exposure$
BEGIN
  IF NOT has_function_privilege('authenticated', 'public.api_admin_set_account_status(bigint, text, text, text)', 'EXECUTE')
     OR has_function_privilege('anon', 'public.api_admin_set_account_status(bigint, text, text, text)', 'EXECUTE')
     OR has_function_privilege('public', 'public.api_admin_set_account_status(bigint, text, text, text)', 'EXECUTE') THEN
    RAISE EXCEPTION 'Website account lifecycle RPC must be authenticated-only, never anonymous or PUBLIC';
  END IF;
END;
$transition_rpc_exposure$;

-- Synthetic active Admin and target profiles exercise atomic transition logic.
SELECT set_config('request.jwt.claim.sub', '', false);
SELECT set_config('request.jwt.claims', '', false);
INSERT INTO auth.users (id, email, raw_user_meta_data) VALUES
  ('00000000-0000-4000-8000-000000000993', 'account-lifecycle-target-993@example.test',
   '{"name":"Lifecycle Target","phone":"+63917000993","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000994', 'account-lifecycle-rollback-994@example.test',
   '{"name":"Lifecycle Rollback Target","phone":"+63917000994","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000995', 'account-lifecycle-admin-995@example.test',
   '{"name":"Lifecycle Active Admin","phone":"+63917000995","role":"requester"}'::jsonb),
  ('00000000-0000-4000-8000-000000000998', 'account-lifecycle-soft-delete-998@example.test',
   '{"name":"Lifecycle Soft Delete Target","phone":"+63917000998","role":"requester"}'::jsonb);
UPDATE public.profiles
   SET role = 'responder', duty_status = 'available'
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000993';
UPDATE public.profiles
   SET role = 'admin', duty_status = NULL
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000995';

-- A related operational notification must survive the terminal access-state change.
INSERT INTO public.user_notifications (
  recipient_user_id, incident_id, event_type, title, body
)
SELECT id, NULL, 'incident_status_changed',
       'Retained lifecycle fixture', 'This related record must remain stored.'
  FROM public.profiles
 WHERE auth_user_id = '00000000-0000-4000-8000-000000000998';

INSERT INTO auth.sessions (id, user_id)
VALUES (
  '10000000-0000-4000-8000-000000000995',
  '00000000-0000-4000-8000-000000000995'
);

-- Reuse a valid responder JWT to prove the invoker duty-status RPC still has
-- its narrow column grants while direct lifecycle-field mutation is denied.
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000993', false);
SELECT set_config('request.jwt.claims', '', false);
SET ROLE authenticated;
DO $profile_update_boundary$
BEGIN
  PERFORM public.api_set_duty_status('available');
  BEGIN
    UPDATE public.profiles
       SET account_status = 'suspended',
           suspended_at = clock_timestamp(),
           suspended_by = (
             SELECT id FROM public.profiles
              WHERE auth_user_id = auth.uid()
           ),
           suspension_reason = 'Direct self-suspension must be denied'
     WHERE auth_user_id = auth.uid();
    RAISE EXCEPTION 'Authenticated responder unexpectedly changed account lifecycle fields directly';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
END;
$profile_update_boundary$;
RESET ROLE;

SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000995', false);
SELECT set_config(
  'request.jwt.claims',
  jsonb_build_object(
    'sub', '00000000-0000-4000-8000-000000000995',
    'session_id', '10000000-0000-4000-8000-000000000995',
    'aal', 'aal2',
    'amr', jsonb_build_array(
      jsonb_build_object('method', 'totp', 'timestamp', extract(epoch FROM clock_timestamp())::bigint),
      jsonb_build_object('method', 'mfa/webauthn', 'timestamp', extract(epoch FROM clock_timestamp())::bigint)
    )
  )::text,
  false
);

DO $atomic_account_transition_contract$
DECLARE
  actor_id bigint;
  target_id bigint;
  admin_target_id bigint;
  response jsonb;
  current_status text;
  current_duty_status text;
  audit_count bigint;
  denied boolean;
BEGIN
  SELECT id INTO actor_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000995';
  SELECT id INTO target_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000993';
  SELECT id INTO admin_target_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000992';

  response := public.api_admin_set_account_status(
    target_id, 'active', 'suspended', 'Synthetic account suspension reason'
  );
  IF response->>'status' IS DISTINCT FROM 'changed'
     OR response->>'account_status' IS DISTINCT FROM 'suspended'
     OR response->>'audit_id' IS NULL THEN
    RAISE EXCEPTION 'Admin suspension transition returned an unexpected result: %', response;
  END IF;

  SELECT account_status, duty_status
    INTO current_status, current_duty_status
    FROM public.profiles WHERE id = target_id;
  IF current_status IS DISTINCT FROM 'suspended'
     OR current_duty_status IS DISTINCT FROM 'available' THEN
    RAISE EXCEPTION 'Suspension must preserve the target field unit duty status';
  END IF;

  SELECT count(*) INTO audit_count
    FROM public.account_lifecycle_audit_logs
   WHERE target_profile_id = target_id;
  IF audit_count <> 1 THEN
    RAISE EXCEPTION 'Suspension and audit insertion must commit exactly one event';
  END IF;

  -- A stale Admin confirmation must not be treated as idempotent or
  -- reverse a newer transition: expected active no longer matches suspended.
  BEGIN
    PERFORM public.api_admin_set_account_status(
      target_id, 'active', 'active', 'Stale confirmation must be rejected'
    );
    RAISE EXCEPTION 'Stale account status confirmation unexpectedly succeeded';
  EXCEPTION WHEN serialization_failure THEN
    NULL;
  END;

  response := public.api_admin_set_account_status(
    target_id, 'suspended', 'suspended', 'Synthetic account suspension reason'
  );
  SELECT count(*) INTO audit_count
    FROM public.account_lifecycle_audit_logs
   WHERE target_profile_id = target_id;
  IF response->>'status' IS DISTINCT FROM 'unchanged' OR audit_count <> 1 THEN
    RAISE EXCEPTION 'Repeated suspension must be idempotent and must not duplicate audit events';
  END IF;

  response := public.api_admin_set_account_status(
    target_id, 'suspended', 'active', 'Synthetic account reactivation reason'
  );
  SELECT account_status, duty_status
    INTO current_status, current_duty_status
    FROM public.profiles WHERE id = target_id;
  SELECT count(*) INTO audit_count
    FROM public.account_lifecycle_audit_logs
   WHERE target_profile_id = target_id;
  IF response->>'status' IS DISTINCT FROM 'changed'
     OR current_status IS DISTINCT FROM 'active'
     OR current_duty_status IS DISTINCT FROM 'available'
     OR audit_count <> 2
     OR EXISTS (
       SELECT 1 FROM public.profiles
        WHERE id = target_id
          AND (suspended_at IS NOT NULL OR suspended_by IS NOT NULL OR suspension_reason IS NOT NULL)
     ) THEN
    RAISE EXCEPTION 'Reactivation must clear current suspension metadata and preserve duty state';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_admin_set_account_status(
      actor_id, 'active', 'suspended', 'Synthetic self-suspension reason'
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'An Admin must not suspend their own account';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_admin_set_account_status(
      admin_target_id, 'active', 'active', 'Synthetic Admin reactivation reason'
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Administrator accounts must remain outside ordinary account suspension management';
  END IF;
END;
$atomic_account_transition_contract$;

-- Prove the website's actual authenticated role can invoke both transitions
-- using one still-valid AAL2/TOTP JWT, rather than relying on owner execution.
SELECT set_config(
  'test.account_lifecycle_target_id',
  (SELECT id::text FROM public.profiles
    WHERE auth_user_id = '00000000-0000-4000-8000-000000000993'),
  false
);
SELECT set_config(
  'test.account_lifecycle_soft_delete_target_id',
  (SELECT id::text FROM public.profiles
    WHERE auth_user_id = '00000000-0000-4000-8000-000000000998'),
  false
);
SET ROLE authenticated;
DO $same_valid_jwt_admin_transition$
DECLARE
  target_id bigint := current_setting('test.account_lifecycle_target_id')::bigint;
  response jsonb;
BEGIN
  response := public.api_admin_set_account_status(
    target_id, 'active', 'suspended', 'Authenticated same-valid-JWT suspension test'
  );
  IF response->>'status' IS DISTINCT FROM 'changed'
     OR response->>'account_status' IS DISTINCT FROM 'suspended'
     OR response->>'audit_id' IS NULL THEN
    RAISE EXCEPTION 'Authenticated website suspension RPC failed: %', response;
  END IF;

  response := public.api_admin_set_account_status(
    target_id, 'suspended', 'active', 'Authenticated same-valid-JWT reactivation test'
  );
  IF response->>'status' IS DISTINCT FROM 'changed'
     OR response->>'account_status' IS DISTINCT FROM 'active'
     OR response->>'audit_id' IS NULL THEN
    RAISE EXCEPTION 'Authenticated website reactivation RPC failed: %', response;
  END IF;
END;
$same_valid_jwt_admin_transition$;

DO $same_valid_jwt_soft_delete_transition$
DECLARE
  target_id bigint := current_setting('test.account_lifecycle_soft_delete_target_id')::bigint;
  response jsonb;
  denied boolean := false;
BEGIN

  response := public.api_admin_set_account_status(
    target_id, 'active', 'deleted', 'Authenticated retained-data soft-delete test'
  );
  IF response->>'status' IS DISTINCT FROM 'changed'
     OR response->>'account_status' IS DISTINCT FROM 'deleted'
     OR response->>'action' IS DISTINCT FROM 'account_soft_deleted'
     OR response->>'audit_id' IS NULL THEN
    RAISE EXCEPTION 'Authenticated soft-delete RPC failed: %', response;
  END IF;

  BEGIN
    PERFORM public.api_admin_set_account_status(
      target_id, 'deleted', 'suspended', 'Terminal soft-delete suspension attempt'
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Terminal soft-deleted account was unexpectedly changed to suspended';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_admin_set_account_status(
      target_id, 'deleted', 'active', 'Terminal soft-delete reactivation attempt'
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Terminal soft-deleted account was unexpectedly reactivated';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_admin_set_account_status(
      target_id, 'deleted', 'suspended', 'Attempt suspension of terminal deleted account'
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Terminal soft-deleted account was unexpectedly moved to suspended';
  END IF;

  denied := false;
  BEGIN
    PERFORM public.api_admin_set_user_role(
      target_id, 'responder', 'Attempt role change on terminal deleted account'
    );
  EXCEPTION WHEN insufficient_privilege THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Terminal soft-deleted account was unexpectedly changed through role management';
  END IF;
END;
$same_valid_jwt_soft_delete_transition$;
RESET ROLE;

DO $same_valid_jwt_transition_persistence$
DECLARE
  target_id bigint;
  audit_count bigint;
  current_status text;
BEGIN
  SELECT id INTO target_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000993';
  SELECT account_status INTO current_status
    FROM public.profiles WHERE id = target_id;
  SELECT count(*) INTO audit_count
    FROM public.account_lifecycle_audit_logs WHERE target_profile_id = target_id;
  IF current_status IS DISTINCT FROM 'active' OR audit_count <> 4 THEN
    RAISE EXCEPTION 'Authenticated suspend/reactivate calls did not persist exactly two additional audit events';
  END IF;

  SELECT id INTO target_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000998';
  IF NOT EXISTS (
    SELECT 1 FROM auth.users
     WHERE id = '00000000-0000-4000-8000-000000000998'
  ) OR NOT EXISTS (
    SELECT 1 FROM public.profiles
     WHERE id = target_id
       AND account_status = 'deleted'
       AND role = 'requester'
       AND deleted_at IS NOT NULL
       AND deleted_by = (
         SELECT id FROM public.profiles
          WHERE auth_user_id = '00000000-0000-4000-8000-000000000995'
       )
       AND deletion_reason = 'Authenticated retained-data soft-delete test'
  ) OR NOT EXISTS (
    SELECT 1 FROM public.user_notifications
     WHERE recipient_user_id = target_id
       AND title = 'Retained lifecycle fixture'
       AND body = 'This related record must remain stored.'
  ) OR (
    SELECT count(*) FROM public.account_lifecycle_audit_logs
     WHERE target_profile_id = target_id
       AND action = 'account_soft_deleted'
       AND previous_status = 'active'
       AND new_status = 'deleted'
  ) <> 1 THEN
    RAISE EXCEPTION 'Soft deletion must retain Auth/profile rows and persist lifecycle metadata plus one audit event';
  END IF;
END;
$same_valid_jwt_transition_persistence$;

-- The soft-deleted subject keeps the same Auth identity, but its still-valid
-- JWT must fail current-state checks and restrictive profile reads.
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000998', false);
SELECT set_config(
  'request.jwt.claims',
  jsonb_build_object(
    'sub', '00000000-0000-4000-8000-000000000998',
    'aal', 'aal1',
    'role', 'authenticated'
  )::text,
  false
);
SET ROLE authenticated;
DO $same_valid_jwt_deleted_account_denial$
DECLARE
  visible_profiles bigint;
BEGIN
  IF private.tacresq_current_account_active() IS DISTINCT FROM false THEN
    RAISE EXCEPTION 'Soft-deleted account passed the current database-state active-account check';
  END IF;
  SELECT count(*) INTO visible_profiles
    FROM public.profiles
   WHERE auth_user_id = auth.uid();
  IF visible_profiles <> 0 THEN
    RAISE EXCEPTION 'Restrictive profile RLS exposed a soft-deleted account to its still-valid JWT';
  END IF;
  IF public.api_me() IS NOT NULL
     OR private.tacresq_auth_profile_id() IS NOT NULL
     OR private.tacresq_actor_role() IS NOT NULL THEN
    RAISE EXCEPTION 'Soft-deleted account resolved an active profile, identity, or role through its still-valid JWT';
  END IF;
  BEGIN
    PERFORM public.api_my_notifications(10);
    RAISE EXCEPTION 'Soft-deleted account unexpectedly read notification history';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_my_incident_messages(1, 10, NULL);
    RAISE EXCEPTION 'Soft-deleted account unexpectedly read incident chat history';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_update_my_profile('Deleted account edit must fail', NULL);
    RAISE EXCEPTION 'Soft-deleted account unexpectedly updated profile details';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  BEGIN
    PERFORM public.api_create_incident_v4(
      'medical', 'Deleted account SOS must fail', 14.0, 121.0, 5.0,
      'test location', clock_timestamp(), 'gps',
      '00000000-0000-4000-8000-000000000997'::uuid
    );
    RAISE EXCEPTION 'Soft-deleted requester unexpectedly created or replayed an SOS';
  EXCEPTION WHEN insufficient_privilege THEN
    NULL;
  END;
  IF public.api_claim_incident(1)->>'code' IS DISTINCT FROM 'UNAUTHORIZED' THEN
    RAISE EXCEPTION 'Soft-deleted account unexpectedly entered the incident claim workflow';
  END IF;
END;
$same_valid_jwt_deleted_account_denial$;
RESET ROLE;

-- Restore the active Admin's WebAuthn/AAL2 test context for rollback tests.
SELECT set_config('request.jwt.claim.sub', '00000000-0000-4000-8000-000000000995', false);
SELECT set_config(
  'request.jwt.claims',
  jsonb_build_object(
    'sub', '00000000-0000-4000-8000-000000000995',
    'session_id', '10000000-0000-4000-8000-000000000995',
    'aal', 'aal2',
    'amr', jsonb_build_array(
      jsonb_build_object('method', 'totp', 'timestamp', extract(epoch FROM clock_timestamp())::bigint),
      jsonb_build_object('method', 'mfa/webauthn', 'timestamp', extract(epoch FROM clock_timestamp())::bigint)
    )
  )::text,
  false
);

CREATE OR REPLACE FUNCTION public.test_reject_account_lifecycle_audit_insert()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog
AS $test$
BEGIN
  RAISE EXCEPTION 'Synthetic lifecycle audit insertion failure'
    USING ERRCODE = 'P0001';
END;
$test$;
CREATE TRIGGER test_reject_account_lifecycle_audit_insert
  BEFORE INSERT ON public.account_lifecycle_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.test_reject_account_lifecycle_audit_insert();

DO $audit_failure_rollback_contract$
DECLARE
  rollback_target_id bigint;
  current_status text;
  denied boolean := false;
BEGIN
  SELECT id INTO rollback_target_id FROM public.profiles
   WHERE auth_user_id = '00000000-0000-4000-8000-000000000994';
  BEGIN
    PERFORM public.api_admin_set_account_status(
      rollback_target_id, 'active', 'suspended', 'Synthetic rollback contract reason'
    );
  EXCEPTION WHEN raise_exception THEN
    denied := true;
  END;
  IF NOT denied THEN
    RAISE EXCEPTION 'Synthetic audit failure did not abort the transition';
  END IF;

  SELECT account_status INTO current_status
    FROM public.profiles WHERE id = rollback_target_id;
  IF current_status IS DISTINCT FROM 'active'
     OR EXISTS (
       SELECT 1 FROM public.account_lifecycle_audit_logs
        WHERE target_profile_id = rollback_target_id
     ) THEN
    RAISE EXCEPTION 'Account state must roll back when its audit insert fails';
  END IF;
END;
$audit_failure_rollback_contract$;

DROP TRIGGER test_reject_account_lifecycle_audit_insert
  ON public.account_lifecycle_audit_logs;
DROP FUNCTION public.test_reject_account_lifecycle_audit_insert();


SELECT set_config('request.jwt.claim.sub', '', false);
SELECT set_config('request.jwt.claims', '', false);
DELETE FROM auth.users
 WHERE id IN (
   '00000000-0000-4000-8000-000000000991',
   '00000000-0000-4000-8000-000000000992',
   '00000000-0000-4000-8000-000000000993',
   '00000000-0000-4000-8000-000000000994',
   '00000000-0000-4000-8000-000000000995',
   '00000000-0000-4000-8000-000000000996',
   '00000000-0000-4000-8000-000000000997',
   '00000000-0000-4000-8000-000000000998'
 );


-- The dispatcher progress helper is a directly callable private definer
-- implementation behind public.api_update_incident_status. Locking an active
-- dispatcher profile is part of its runtime authorization contract.
DO $dispatcher_progress_contract$
DECLARE
  routine_oid oid := to_regprocedure('private.tacresq_dispatch_update_incident_status(bigint,text)');
  routine_source text;
  routine_settings text[];
  routine_volatility "char";
  routine_is_definer boolean;
BEGIN
  IF routine_oid IS NULL THEN
    RAISE EXCEPTION 'Private dispatcher progress implementation is missing';
  END IF;
  SELECT p.prosrc, p.proconfig, p.provolatile, p.prosecdef
    INTO routine_source, routine_settings, routine_volatility, routine_is_definer
    FROM pg_catalog.pg_proc p
   WHERE p.oid = routine_oid;
  IF routine_is_definer IS DISTINCT FROM true
     OR routine_volatility IS DISTINCT FROM 'v'
     OR NOT (coalesce(routine_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR routine_source NOT ILIKE '%account_status = ''active''%'
     OR routine_source NOT ILIKE '%FOR SHARE%'
     OR routine_source NOT ILIKE '%Only active dispatchers can update incident progress%' THEN
    RAISE EXCEPTION 'Dispatcher progress helper must lock an active dispatcher under a VOLATILE, pinned SECURITY DEFINER body';
  END IF;
  IF NOT has_function_privilege('authenticated', routine_oid, 'EXECUTE')
     OR has_function_privilege('anon', routine_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Dispatcher progress helper must remain authenticated-only';
  END IF;
END;
$dispatcher_progress_contract$;


-- Team assignment, assignment release, and location recording are callable
-- SECURITY DEFINER boundaries. Their original implementations remain private
-- internal routines; only active-profile-locking wrappers retain client grants.
DO $active_assignment_location_entry_contract$
DECLARE
  v_signature text;
  v_oid oid;
  v_source text;
  v_config text[];
  v_volatility "char";
  v_definer boolean;
  required_routines text[] := ARRAY[
    'private.tacresq_assign_incident_team_guarded(bigint,bigint[])',
    'private.tacresq_release_incident_assignment(bigint,bigint)',
    'private.tacresq_record_location_v2(bigint,double precision,double precision,real,timestamp with time zone)'
  ];
  internal_routines text[] := ARRAY[
    'private.tacresq_assign_incident_team(bigint,bigint[])',
    'private.tacresq_release_incident_assignment_internal(bigint,bigint)',
    'private.tacresq_record_location_v2_internal(bigint,double precision,double precision,real,timestamp with time zone)'
  ];
BEGIN
  FOREACH v_signature IN ARRAY required_routines LOOP
    v_oid := to_regprocedure(v_signature);
    IF v_oid IS NULL THEN
      RAISE EXCEPTION 'Expected guarded callable is missing: %', v_signature;
    END IF;
    SELECT p.prosrc, p.proconfig, p.provolatile, p.prosecdef
      INTO v_source, v_config, v_volatility, v_definer
      FROM pg_catalog.pg_proc p
     WHERE p.oid = v_oid;
    IF v_definer IS DISTINCT FROM true
       OR v_volatility IS DISTINCT FROM 'v'
       OR NOT (coalesce(v_config, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
       OR v_source NOT ILIKE '%account_status = ''active''%'
       OR v_source NOT ILIKE '%FOR SHARE%' THEN
      RAISE EXCEPTION 'Callable % must be VOLATILE, pinned SECURITY DEFINER with an active-profile share lock', v_signature;
    END IF;
    IF NOT has_function_privilege('authenticated', v_oid, 'EXECUTE')
       OR has_function_privilege('anon', v_oid, 'EXECUTE') THEN
      RAISE EXCEPTION 'Guarded callable % must be authenticated-only', v_signature;
    END IF;
  END LOOP;

  FOREACH v_signature IN ARRAY internal_routines LOOP
    v_oid := to_regprocedure(v_signature);
    IF v_oid IS NULL
       OR has_function_privilege('authenticated', v_oid, 'EXECUTE')
       OR has_function_privilege('anon', v_oid, 'EXECUTE') THEN
      RAISE EXCEPTION 'Internal implementation must exist and be inaccessible to client roles: %', v_signature;
    END IF;
  END LOOP;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
     WHERE p.oid = to_regprocedure('public.api_assign_incident(bigint,bigint)')
       AND p.prosrc ILIKE '%api_assign_incident_team%'
  ) THEN
    RAISE EXCEPTION 'Legacy single-unit assignment alias must route through guarded team assignment';
  END IF;
END;
$active_assignment_location_entry_contract$;


-- Dispatcher directory and queue reads must not disclose operational roster
-- data to a suspended dispatcher using an otherwise-valid JWT.
DO $active_dispatcher_read_contract$
DECLARE
  v_oid oid;
  v_source text;
  v_config text[];
  v_volatility "char";
  v_definer boolean;
BEGIN
  v_oid := to_regprocedure('public.api_units()');
  IF v_oid IS NULL THEN RAISE EXCEPTION 'Guarded field-unit directory RPC is missing'; END IF;
  SELECT prosrc, proconfig, provolatile, prosecdef
    INTO v_source, v_config, v_volatility, v_definer
    FROM pg_catalog.pg_proc WHERE oid = v_oid;
  IF v_definer IS DISTINCT FROM true
     OR v_volatility IS DISTINCT FROM 'v'
     OR NOT (coalesce(v_config, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR v_source NOT ILIKE '%account_status = ''active''%'
     OR v_source NOT ILIKE '%FOR SHARE%'
     OR v_source NOT ILIKE '%tacresq_api_units_internal%' THEN
    RAISE EXCEPTION 'Field-unit directory must be a VOLATILE pinned definer with active dispatcher lock and private delegation';
  END IF;
  IF NOT has_function_privilege('authenticated', v_oid, 'EXECUTE')
     OR has_function_privilege('anon', v_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', to_regprocedure('private.tacresq_api_units_internal()'), 'EXECUTE')
     OR has_function_privilege('anon', to_regprocedure('private.tacresq_api_units_internal()'), 'EXECUTE') THEN
    RAISE EXCEPTION 'Directory RPC grants must expose only the guarded wrapper to authenticated users';
  END IF;

  v_oid := to_regprocedure('public.api_all_incidents()');
  IF v_oid IS NULL THEN RAISE EXCEPTION 'Dispatcher queue RPC is missing'; END IF;
  SELECT prosrc, proconfig, provolatile, prosecdef
    INTO v_source, v_config, v_volatility, v_definer
    FROM pg_catalog.pg_proc WHERE oid = v_oid;
  IF v_definer IS DISTINCT FROM false
     OR v_volatility IS DISTINCT FROM 's'
     OR v_source NOT ILIKE '%tacresq_actor_role()%'
     OR v_source NOT ILIKE '%only active dispatchers can view the queue%' THEN
    RAISE EXCEPTION 'Dispatcher queue must use the active-aware role helper as a stable invoker';
  END IF;
  IF NOT has_function_privilege('authenticated', v_oid, 'EXECUTE')
     OR has_function_privilege('anon', v_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Dispatcher queue RPC must be authenticated-only';
  END IF;
END;
$active_dispatcher_read_contract$;


-- Dispatcher team assignment exposes an invoker-safe public RPC. Its
-- private guard serializes against account suspension, then calls the original
-- private assignment implementation, which is not directly client-callable.
DO $team_assignment_catalog_contract$
DECLARE
  wrapper_oid oid := to_regprocedure('public.api_assign_incident_team(bigint,bigint[])');
  legacy_oid oid := to_regprocedure('public.api_assign_incident(bigint,bigint)');
  guard_oid oid := to_regprocedure('private.tacresq_assign_incident_team_guarded(bigint,bigint[])');
  implementation_oid oid := to_regprocedure('private.tacresq_assign_incident_team(bigint,bigint[])');
  wrapper_source text;
  wrapper_settings text[];
  guard_source text;
  guard_settings text[];
BEGIN
  IF wrapper_oid IS NULL OR legacy_oid IS NULL OR guard_oid IS NULL OR implementation_oid IS NULL THEN
    RAISE EXCEPTION 'Team assignment lifecycle wrapper, guard, alias, or implementation is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO wrapper_source, wrapper_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = wrapper_oid;
  IF (SELECT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = wrapper_oid)
     OR NOT (coalesce(wrapper_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR wrapper_source NOT ILIKE '%tacresq_assign_incident_team_guarded%' THEN
    RAISE EXCEPTION 'Public team assignment RPC must remain a pinned VOLATILE SECURITY INVOKER wrapper';
  END IF;
  SELECT p.prosrc, p.proconfig INTO guard_source, guard_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = guard_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = guard_oid)
     OR NOT (coalesce(guard_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR guard_source NOT ILIKE '%account_status = ''active''%'
     OR guard_source NOT ILIKE '%FOR SHARE%'
     OR guard_source NOT ILIKE '%private.tacresq_assign_incident_team%' THEN
    RAISE EXCEPTION 'Private team assignment guard must lock an active dispatcher and delegate to the private implementation';
  END IF;
  IF NOT has_function_privilege('authenticated', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('anon', wrapper_oid, 'EXECUTE')
     OR NOT has_function_privilege('authenticated', guard_oid, 'EXECUTE')
     OR has_function_privilege('anon', guard_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', implementation_oid, 'EXECUTE')
     OR has_function_privilege('anon', implementation_oid, 'EXECUTE')
     OR NOT has_function_privilege('authenticated', legacy_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Team assignment wrapper grants or private implementation grants are unsafe';
  END IF;
  IF (SELECT prosecdef FROM pg_catalog.pg_proc WHERE oid = legacy_oid) THEN
    RAISE EXCEPTION 'Legacy single-member assignment alias must remain SECURITY INVOKER';
  END IF;
END;
$team_assignment_catalog_contract$;


-- The release entry point must be guarded, and its preserved implementation
-- must not remain directly callable by client roles.
DO $assignment_release_catalog_contract$
DECLARE
  wrapper_oid oid := to_regprocedure('private.tacresq_release_incident_assignment(bigint,bigint)');
  internal_oid oid := to_regprocedure('private.tacresq_release_incident_assignment_internal(bigint,bigint)');
  wrapper_source text;
  wrapper_settings text[];
BEGIN
  IF wrapper_oid IS NULL OR internal_oid IS NULL THEN
    RAISE EXCEPTION 'Assignment release wrapper or internal routine is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO wrapper_source, wrapper_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = wrapper_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = wrapper_oid)
     OR NOT (coalesce(wrapper_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR wrapper_source NOT ILIKE '%account_status = ''active''%'
     OR wrapper_source NOT ILIKE '%FOR SHARE%'
     OR wrapper_source NOT ILIKE '%tacresq_release_incident_assignment_internal%' THEN
    RAISE EXCEPTION 'Assignment release must use a pinned active-dispatcher wrapper and share lock';
  END IF;
  IF NOT has_function_privilege('authenticated', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('anon', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', internal_oid, 'EXECUTE')
     OR has_function_privilege('anon', internal_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Assignment release wrapper/internal grants are unsafe';
  END IF;
END;
$assignment_release_catalog_contract$;


-- GPS writes must retain the validated implementation behind the active
-- responder/driver lifecycle wrapper.
DO $location_writer_catalog_contract$
DECLARE
  wrapper_oid oid := to_regprocedure('private.tacresq_record_location_v2(bigint,double precision,double precision,real,timestamptz)');
  internal_oid oid := to_regprocedure('private.tacresq_record_location_v2_internal(bigint,double precision,double precision,real,timestamptz)');
  wrapper_source text;
  wrapper_settings text[];
BEGIN
  IF wrapper_oid IS NULL OR internal_oid IS NULL THEN
    RAISE EXCEPTION 'GPS writer wrapper or internal routine is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO wrapper_source, wrapper_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = wrapper_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = wrapper_oid)
     OR NOT (coalesce(wrapper_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR wrapper_source NOT ILIKE '%account_status = ''active''%'
     OR wrapper_source NOT ILIKE '%FOR SHARE%'
     OR wrapper_source NOT ILIKE '%responder%'
     OR wrapper_source NOT ILIKE '%driver%'
     OR wrapper_source NOT ILIKE '%tacresq_record_location_v2_internal%' THEN
    RAISE EXCEPTION 'GPS writer must require an active responder/driver and lock the profile';
  END IF;
  IF NOT has_function_privilege('authenticated', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('anon', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', internal_oid, 'EXECUTE')
     OR has_function_privilege('anon', internal_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'GPS writer wrapper/internal grants are unsafe';
  END IF;
END;
$location_writer_catalog_contract$;


-- The dispatcher directory and queue are separate read boundaries: the
-- directory is a guarded definer wrapper; the queue delegates to the shared
-- active-aware identity helper as an invoker.
DO $dispatcher_read_catalog_contract$
DECLARE
  units_oid oid := to_regprocedure('public.api_units()');
  units_internal_oid oid := to_regprocedure('private.tacresq_api_units_internal()');
  queue_oid oid := to_regprocedure('public.api_all_incidents()');
  units_source text;
  units_settings text[];
  queue_source text;
BEGIN
  IF units_oid IS NULL OR units_internal_oid IS NULL OR queue_oid IS NULL THEN
    RAISE EXCEPTION 'Dispatcher directory or queue routine is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO units_source, units_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = units_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = units_oid)
     OR NOT (coalesce(units_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR units_source NOT ILIKE '%account_status = ''active''%'
     OR units_source NOT ILIKE '%FOR SHARE%'
     OR units_source NOT ILIKE '%tacresq_api_units_internal%' THEN
    RAISE EXCEPTION 'Field-unit directory must use a pinned active-dispatcher wrapper';
  END IF;
  SELECT p.prosrc INTO queue_source FROM pg_catalog.pg_proc p WHERE p.oid = queue_oid;
  IF (SELECT prosecdef OR provolatile <> 's' FROM pg_catalog.pg_proc WHERE oid = queue_oid)
     OR queue_source NOT ILIKE '%private.tacresq_actor_role()%'
     OR queue_source NOT ILIKE '%IS DISTINCT FROM ''dispatcher''%' THEN
    RAISE EXCEPTION 'Incident queue must be a stable invoker guarded by the active-aware dispatcher helper';
  END IF;
  IF NOT has_function_privilege('authenticated', units_oid, 'EXECUTE')
     OR has_function_privilege('anon', units_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', units_internal_oid, 'EXECUTE')
     OR has_function_privilege('anon', units_internal_oid, 'EXECUTE')
     OR NOT has_function_privilege('authenticated', queue_oid, 'EXECUTE')
     OR has_function_privilege('anon', queue_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Dispatcher read wrapper/internal grants are unsafe';
  END IF;
END;
$dispatcher_read_catalog_contract$;


-- Dispatch progress is a private SECURITY DEFINER routine invoked through
-- existing trusted call paths. Its own body must re-check and share-lock the
-- active dispatcher profile rather than relying on caller-side authorization.
DO $dispatch_progress_catalog_contract$
DECLARE
  routine_oid oid := to_regprocedure('private.tacresq_dispatch_update_incident_status(bigint,text)');
  routine_source text;
  routine_settings text[];
BEGIN
  IF routine_oid IS NULL THEN
    RAISE EXCEPTION 'Dispatcher progress routine is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO routine_source, routine_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = routine_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = routine_oid)
     OR NOT (coalesce(routine_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR routine_source NOT ILIKE '%account_status = ''active''%'
     OR routine_source NOT ILIKE '%FOR SHARE%'
     OR routine_source NOT ILIKE '%Only active dispatchers can update incident progress%' THEN
    RAISE EXCEPTION 'Dispatch progress must re-check an active dispatcher under a pinned share-locking definer';
  END IF;
  IF NOT has_function_privilege('authenticated', routine_oid, 'EXECUTE')
     OR has_function_privilege('anon', routine_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Dispatch progress must be authenticated-only';
  END IF;
END;
$dispatch_progress_catalog_contract$;


-- Notification and claimable-incident SECURITY DEFINER reads must resolve an
-- active identity before returning private account/incident data.
DO $notification_claimable_read_catalog_contract$
DECLARE
  f text;
  expected text[] := ARRAY[
    'public.api_my_notifications(integer)',
    'public.api_my_notification(bigint)',
    'public.api_my_incident_messages(bigint,integer,bigint)',
    'public.api_claimable_incidents()'
  ];
BEGIN
  FOREACH f IN ARRAY expected LOOP
    IF to_regprocedure(f) IS NULL THEN RAISE EXCEPTION 'Lifecycle-guarded read RPC is missing: %', f; END IF;
    IF (SELECT NOT p.prosecdef OR p.provolatile <> 'v'
          OR NOT (coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
        FROM pg_catalog.pg_proc p WHERE p.oid = to_regprocedure(f)) THEN
      RAISE EXCEPTION 'Read RPC must be a pinned VOLATILE SECURITY DEFINER: %', f;
    END IF;
    IF NOT has_function_privilege('authenticated', to_regprocedure(f), 'EXECUTE')
       OR has_function_privilege('anon', to_regprocedure(f), 'EXECUTE') THEN
      RAISE EXCEPTION 'Read RPC grants must be authenticated-only: %', f;
    END IF;
  END LOOP;
  IF (SELECT count(*) FROM pg_catalog.pg_proc p
       WHERE p.oid = ANY (ARRAY[
         to_regprocedure('public.api_my_notifications(integer)'),
         to_regprocedure('public.api_my_notification(bigint)'),
         to_regprocedure('public.api_my_incident_messages(bigint,integer,bigint)')
       ])
       AND p.prosrc ILIKE '%tacresq_auth_profile_id()%') <> 3 THEN
    RAISE EXCEPTION 'Notification/chat reads must resolve the account-aware profile';
  END IF;
  IF (SELECT prosrc NOT ILIKE '%account_status = ''active''%'
             OR prosrc NOT ILIKE '%FOR SHARE%'
        FROM pg_catalog.pg_proc WHERE oid = to_regprocedure('public.api_claimable_incidents()')) THEN
    RAISE EXCEPTION 'Claimable-incident discovery must lock and require an active profile';
  END IF;
END;
$notification_claimable_read_catalog_contract$;



-- The private assignee helper is directly executable by authenticated users
-- because incident RLS policies call it; it must independently reject suspended
-- profiles and remain unavailable to anon/PUBLIC.
DO $incident_assignee_helper_catalog_contract$
DECLARE
  routine_oid oid := to_regprocedure('private.tacresq_is_incident_assignee(bigint)');
  routine_source text;
  routine_settings text[];
BEGIN
  IF routine_oid IS NULL THEN RAISE EXCEPTION 'Incident assignee helper is missing'; END IF;
  SELECT p.prosrc, p.proconfig INTO routine_source, routine_settings
    FROM pg_catalog.pg_proc p WHERE p.oid = routine_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = routine_oid)
     OR NOT (coalesce(routine_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR routine_source NOT ILIKE '%account_status = ''active''%'
     OR routine_source NOT ILIKE '%FOR SHARE%'
     OR routine_source NOT ILIKE '%auth.uid()%' THEN
    RAISE EXCEPTION 'Assignee helper must be a pinned active-aware SECURITY DEFINER with a profile lock';
  END IF;
  IF NOT has_function_privilege('authenticated', routine_oid, 'EXECUTE')
     OR has_function_privilege('anon', routine_oid, 'EXECUTE')
 THEN
    RAISE EXCEPTION 'Assignee helper must be authenticated-only';
  END IF;
END;
$incident_assignee_helper_catalog_contract$;



-- Chat send and upload-reservation RPCs must resolve active identity before
-- replaying an idempotency key or reading prior message/reservation state.
DO $chat_idempotency_catalog_contract$
DECLARE
  f text;
  expected text[] := ARRAY[
    'public.api_reserve_incident_image_upload(bigint,text,bigint,uuid)',
    'public.api_send_incident_message(bigint,text,uuid)',
    'public.api_send_incident_image_message(bigint,text,text,text,bigint,uuid)'
  ];
  routine_source text;
  routine_settings text[];
BEGIN
  FOREACH f IN ARRAY expected LOOP
    IF to_regprocedure(f) IS NULL THEN RAISE EXCEPTION 'Chat idempotency RPC is missing: %', f; END IF;
    SELECT p.prosrc, p.proconfig INTO routine_source, routine_settings
      FROM pg_catalog.pg_proc p WHERE p.oid = to_regprocedure(f);
    IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = to_regprocedure(f))
       OR NOT (coalesce(routine_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
       OR routine_source NOT ILIKE '%tacresq_auth_profile_id()%'
       OR routine_source NOT ILIKE '%tacresq_can_access_incident_chat%' THEN
      RAISE EXCEPTION 'Chat RPC must use pinned active-aware identity and chat authorization: %', f;
    END IF;
    IF NOT has_function_privilege('authenticated', to_regprocedure(f), 'EXECUTE')
       OR has_function_privilege('anon', to_regprocedure(f), 'EXECUTE')
       OR has_function_privilege('public', to_regprocedure(f), 'EXECUTE') THEN
      RAISE EXCEPTION 'Chat RPC grants must be authenticated-only: %', f;
    END IF;
  END LOOP;
END;
$chat_idempotency_catalog_contract$;



-- Requester SOS create/retry and cancellation must lock an active requester
-- before returning an idempotent response or mutating incident state.
DO $requester_sos_write_catalog_contract$
DECLARE
  f text;
  expected text[] := ARRAY[
    'public.api_create_incident_v4(text,text,double precision,double precision,real,text,timestamp with time zone,text,uuid)',
    'public.api_cancel_my_incident(bigint)'
  ];
  routine_source text;
  routine_settings text[];
BEGIN
  FOREACH f IN ARRAY expected LOOP
    IF to_regprocedure(f) IS NULL THEN RAISE EXCEPTION 'Requester SOS RPC is missing: %', f; END IF;
    SELECT p.prosrc, p.proconfig INTO routine_source, routine_settings
      FROM pg_catalog.pg_proc p WHERE p.oid = to_regprocedure(f);
    IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = to_regprocedure(f))
       OR NOT (coalesce(routine_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
       OR routine_source NOT ILIKE '%account_status = ''active''%'
       OR routine_source NOT ILIKE '%FOR UPDATE%'
       OR routine_source NOT ILIKE '%requester%' THEN
      RAISE EXCEPTION 'Requester SOS RPC must lock an active requester under a pinned definer: %', f;
    END IF;
    IF NOT has_function_privilege('authenticated', to_regprocedure(f), 'EXECUTE')
       OR has_function_privilege('anon', to_regprocedure(f), 'EXECUTE') THEN
      RAISE EXCEPTION 'Requester SOS RPC grants must be authenticated-only: %', f;
    END IF;
  END LOOP;
END;
$requester_sos_write_catalog_contract$;



-- FCM registration is an active-account write, while unregister is the
-- intentionally narrow self-cleanup path retained for suspended sign-out.
DO $fcm_token_lifecycle_catalog_contract$
DECLARE
  register_oid oid := to_regprocedure('public.api_register_fcm_token(text)');
  unregister_oid oid := to_regprocedure('public.api_unregister_fcm_token(text)');
  cleanup_oid oid := to_regprocedure('private.tacresq_auth_profile_id_for_token_cleanup()');
  register_source text;
  unregister_source text;
  cleanup_source text;
  write_guard_oid oid := to_regprocedure('private.tacresq_reject_suspended_account_write()');
  write_guard_source text;
  register_settings text[];
  unregister_settings text[];
BEGIN
  IF register_oid IS NULL OR unregister_oid IS NULL OR cleanup_oid IS NULL THEN
    RAISE EXCEPTION 'FCM registration, unregister, or cleanup identity helper is missing';
  END IF;
  SELECT prosrc, proconfig INTO register_source, register_settings
    FROM pg_catalog.pg_proc WHERE oid = register_oid;
  SELECT prosrc, proconfig INTO unregister_source, unregister_settings
    FROM pg_catalog.pg_proc WHERE oid = unregister_oid;
  SELECT prosrc INTO cleanup_source FROM pg_catalog.pg_proc WHERE oid = cleanup_oid;
  SELECT prosrc INTO write_guard_source FROM pg_catalog.pg_proc WHERE oid = write_guard_oid;
  IF write_guard_oid IS NULL
     OR write_guard_source NOT ILIKE '%tacresq.allow_suspended_fcm_self_cleanup%'
     OR write_guard_source NOT ILIKE '%TG_TABLE_NAME = ''fcm_tokens''%'
     OR write_guard_source NOT ILIKE '%OLD.profile_id = private.tacresq_auth_profile_id_for_token_cleanup()%' THEN
    RAISE EXCEPTION 'Suspended FCM cleanup exception must remain restricted to the caller-owned token DELETE';
  END IF;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = register_oid)
     OR NOT (coalesce(register_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR register_source NOT ILIKE '%account_status = ''active''%'
     OR register_source NOT ILIKE '%FOR SHARE%' THEN
    RAISE EXCEPTION 'FCM registration must require and lock an active profile';
  END IF;
  -- The final staged migration replaces the earlier invoker/RLS path with a
  -- narrowly scoped SECURITY DEFINER cleanup RPC. Keep the stronger ownership
  -- invariant explicit: identity comes from auth.uid(), and DELETE matches
  -- both that caller's profile and the exact installation token.
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = unregister_oid)
     OR NOT (coalesce(unregister_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR unregister_source NOT ILIKE '%profile.auth_user_id = auth.uid()%'
     OR unregister_source NOT ILIKE '%token_row.profile_id = caller_profile_id%'
     OR unregister_source NOT ILIKE '%token_row.token = p_token%'
     OR unregister_source NOT ILIKE '%DELETE FROM public.fcm_tokens%'
     OR unregister_source NOT ILIKE '%set_config(''tacresq.allow_suspended_fcm_self_cleanup'', NULL, true)%'
     OR strpos(unregister_source, 'tacresq.allow_suspended_fcm_self_cleanup') = 0
     OR strpos(unregister_source, 'set_config(''tacresq.allow_suspended_fcm_self_cleanup'', NULL, true)') = 0 THEN
    RAISE EXCEPTION 'FCM unregister must be a pinned, caller-owned token cleanup operation';
  END IF;
  IF (SELECT NOT prosecdef OR provolatile <> 's' FROM pg_catalog.pg_proc WHERE oid = cleanup_oid)
     OR cleanup_source NOT ILIKE '%auth.uid()%' THEN
    RAISE EXCEPTION 'FCM cleanup identity helper must remain stable and narrowly scoped';
  END IF;
  IF NOT has_function_privilege('authenticated', register_oid, 'EXECUTE')
     OR has_function_privilege('anon', register_oid, 'EXECUTE')
     OR NOT has_function_privilege('authenticated', unregister_oid, 'EXECUTE')
     OR has_function_privilege('anon', unregister_oid, 'EXECUTE')
     OR NOT has_function_privilege('authenticated', cleanup_oid, 'EXECUTE')
     OR has_function_privilege('anon', cleanup_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'FCM lifecycle routine grants are unsafe';
  END IF;
END;
$fcm_token_lifecycle_catalog_contract$;

-- Requester edit is a SECURITY DEFINER write path. The public wrapper must
-- lock and verify the active requester before delegating to the preserved
-- validation/cooldown/edit-history implementation.
DO $active_requester_edit_entry_contract$
DECLARE
  wrapper_oid oid := to_regprocedure('public.api_update_my_incident(bigint,text,text,double precision,double precision,real,text,timestamp with time zone,text,boolean)');
  internal_oid oid := to_regprocedure('private.tacresq_update_my_incident_internal(bigint,text,text,double precision,double precision,real,text,timestamp with time zone,text,boolean)');
  wrapper_source text;
  wrapper_config text[];
  wrapper_volatility "char";
  wrapper_definer boolean;
  internal_source text;
BEGIN
  IF wrapper_oid IS NULL OR internal_oid IS NULL THEN
    RAISE EXCEPTION 'Requester edit lifecycle wrapper or private implementation is missing';
  END IF;

  SELECT p.prosrc, p.proconfig, p.provolatile, p.prosecdef
    INTO wrapper_source, wrapper_config, wrapper_volatility, wrapper_definer
    FROM pg_catalog.pg_proc p WHERE p.oid = wrapper_oid;

  IF wrapper_definer IS DISTINCT FROM true
     OR wrapper_volatility IS DISTINCT FROM 'v'
     OR NOT (coalesce(wrapper_config, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR wrapper_source NOT ILIKE '%account_status = ''active''%'
     OR wrapper_source NOT ILIKE '%actor_role IS DISTINCT FROM ''requester''%'
     OR wrapper_source NOT ILIKE '%FOR SHARE%'
     OR wrapper_source NOT ILIKE '%tacresq_update_my_incident_internal%' THEN
    RAISE EXCEPTION 'Requester edit wrapper must be a pinned VOLATILE definer with active requester lock and private delegation';
  END IF;

  SELECT p.prosrc INTO internal_source
    FROM pg_catalog.pg_proc p WHERE p.oid = internal_oid;
  IF internal_source NOT ILIKE '%requester_edit_count%'
     OR internal_source NOT ILIKE '%incident_request_edit_logs%'
     OR internal_source NOT ILIKE '%requester_last_edited_at%' THEN
    RAISE EXCEPTION 'Requester edit internal implementation lost its cooldown or edit-history behavior';
  END IF;

  IF NOT has_function_privilege('authenticated', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('anon', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', internal_oid, 'EXECUTE')
     OR has_function_privilege('anon', internal_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Requester edit must expose only its guarded wrapper to authenticated clients';
  END IF;
END;
$active_requester_edit_entry_contract$;


-- Dispatcher claimability must re-check active state under its existing
-- incident -> profile lock order, while preserving the audited transition.
DO $dispatcher_claimability_lifecycle_contract$
DECLARE
  routine_oid oid := to_regprocedure('public.api_set_incident_claimable(bigint,boolean)');
  routine_source text;
  routine_config text[];
BEGIN
  IF routine_oid IS NULL THEN
    RAISE EXCEPTION 'Dispatcher claimability RPC is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO routine_source, routine_config
    FROM pg_catalog.pg_proc p WHERE p.oid = routine_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = routine_oid)
     OR NOT (coalesce(routine_config, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR routine_source NOT ILIKE '%v_actor.account_status IS DISTINCT FROM ''active''%'
     OR routine_source NOT ILIKE '%FOR UPDATE%'
     OR routine_source NOT ILIKE '%incident_claimability_logs%'
     OR routine_source NOT ILIKE '%source_rpc%'
     OR routine_source NOT ILIKE '%Only active dispatchers can toggle field claiming%' THEN
    RAISE EXCEPTION 'Claimability must require a locked active dispatcher and preserve transactional audit behavior';
  END IF;
  IF NOT has_function_privilege('authenticated', routine_oid, 'EXECUTE')
     OR has_function_privilege('anon', routine_oid, 'EXECUTE')
     OR has_function_privilege('public', routine_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Claimability RPC must be authenticated-only';
  END IF;
END;
$dispatcher_claimability_lifecycle_contract$;

-- The responder-coordinate private callable must itself be active-aware.
-- The preserved query is internal-only; clients can execute only the wrapper.
DO $active_responder_location_read_contract$
DECLARE
  wrapper_oid oid := to_regprocedure('private.tacresq_active_responder_locations()');
  internal_oid oid := to_regprocedure('private.tacresq_active_responder_locations_internal()');
  wrapper_source text;
  wrapper_config text[];
BEGIN
  IF wrapper_oid IS NULL OR internal_oid IS NULL THEN
    RAISE EXCEPTION 'Responder location reader wrapper or internal query is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO wrapper_source, wrapper_config
    FROM pg_catalog.pg_proc p WHERE p.oid = wrapper_oid;
  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = wrapper_oid)
     OR NOT (coalesce(wrapper_config, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR wrapper_source NOT ILIKE '%account_status = ''active''%'
     OR wrapper_source NOT ILIKE '%FOR SHARE%'
     OR wrapper_source NOT ILIKE '%dispatcher%'
     OR wrapper_source NOT ILIKE '%tacresq_active_responder_locations_internal%' THEN
    RAISE EXCEPTION 'Responder location reader must lock an active dispatcher before delegation';
  END IF;
  IF NOT has_function_privilege('authenticated', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('anon', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('public', wrapper_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', internal_oid, 'EXECUTE')
     OR has_function_privilege('anon', internal_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Responder location reader grants must expose only the guarded wrapper';
  END IF;
END;
$active_responder_location_read_contract$;


-- Duty status must remain distinct from account lifecycle state. The RPC
-- locks the caller profile and rejects suspended field units before mutation.
DO $active_duty_status_callable_contract$
DECLARE
  routine_oid oid := to_regprocedure('public.api_set_duty_status(text)');
  routine_source text;
  routine_config text[];
BEGIN
  IF routine_oid IS NULL THEN
    RAISE EXCEPTION 'Duty-status RPC is missing';
  END IF;
  SELECT p.prosrc, p.proconfig INTO routine_source, routine_config
    FROM pg_catalog.pg_proc p WHERE p.oid = routine_oid;
  IF (SELECT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = routine_oid)
     OR NOT (coalesce(routine_config, ARRAY[]::text[]) @> ARRAY['search_path=public, pg_temp'])
     OR routine_source NOT ILIKE '%p.account_status IS DISTINCT FROM ''active''%'
     OR routine_source NOT ILIKE '%p.role NOT IN (''responder'', ''driver'')%'
     OR routine_source NOT ILIKE '%FOR UPDATE%'
     OR routine_source NOT ILIKE '%Finish your active incident first%'
     OR routine_source NOT ILIKE '%UPDATE public.profiles%' THEN
    RAISE EXCEPTION 'Duty-status RPC must lock an active field-unit profile and preserve active-incident protection';
  END IF;
  IF NOT has_function_privilege('authenticated', routine_oid, 'EXECUTE')
     OR has_function_privilege('anon', routine_oid, 'EXECUTE')
     OR has_function_privilege('public', routine_oid, 'EXECUTE') THEN
    RAISE EXCEPTION 'Duty-status RPC must remain authenticated-only';
  END IF;
END;
$active_duty_status_callable_contract$;


-- Delivery-worker cleanup is a separate service_role-only boundary. It must
-- never be callable by end-user roles or depend on auth.uid().
DO $fcm_delivery_cleanup_catalog_contract$
DECLARE
  cleanup_oid oid := to_regprocedure('public.api_unregister_fcm_token_for_delivery(bigint,text)');
  cleanup_source text;
  cleanup_settings text[];
BEGIN
  IF cleanup_oid IS NULL THEN
    RAISE EXCEPTION 'Service-only FCM delivery cleanup RPC is missing';
  END IF;

  SELECT prosrc, proconfig INTO cleanup_source, cleanup_settings
    FROM pg_catalog.pg_proc WHERE oid = cleanup_oid;

  IF (SELECT NOT prosecdef OR provolatile <> 'v' FROM pg_catalog.pg_proc WHERE oid = cleanup_oid)
     OR NOT (coalesce(cleanup_settings, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
     OR cleanup_source NOT ILIKE '%p_profile_id%'
     OR cleanup_source NOT ILIKE '%p_token%'
     OR cleanup_source NOT ILIKE '%token_row.profile_id = p_profile_id%'
     OR cleanup_source NOT ILIKE '%token_row.token = p_token%' THEN
    RAISE EXCEPTION 'Delivery cleanup must be a pinned definer deleting only the exact claimed profile/token pair';
  END IF;

  IF NOT has_function_privilege('service_role', cleanup_oid, 'EXECUTE')
     OR has_function_privilege('authenticated', cleanup_oid, 'EXECUTE')
     OR has_function_privilege('anon', cleanup_oid, 'EXECUTE')
     OR EXISTS (
       SELECT 1
         FROM pg_catalog.pg_proc AS routine,
              LATERAL pg_catalog.aclexplode(coalesce(routine.proacl, pg_catalog.acldefault('f', routine.proowner))) AS grant_entry
        WHERE routine.oid = cleanup_oid
          AND grant_entry.grantee = 0
          AND grant_entry.privilege_type = 'EXECUTE'
     ) THEN
    RAISE EXCEPTION 'Delivery cleanup RPC must be executable only by service_role';
  END IF;
END;
$fcm_delivery_cleanup_catalog_contract$;
