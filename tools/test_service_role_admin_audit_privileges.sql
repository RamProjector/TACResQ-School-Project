-- Runtime catalog contract for the targeted service_role Admin/audit reduction.
-- Run after the complete migration replay in the disposable PostgreSQL lane.
DO $service_role_admin_audit_contract$
DECLARE
  privilege_name text;
  sequence_name text;
  function_signature text;
  function_oid oid;
  grantee_name text;
  default_privilege_count integer;
  protected_functions text[] := ARRAY[
    'public.api_admin_analytics_summary(timestamptz,timestamptz)',
    'public.api_admin_analytics_summary_internal(timestamptz,timestamptz)',
    'public.api_admin_list_account_lifecycle_events(integer,integer)',
    'public.api_admin_list_account_deletion_requests(integer,integer)',
    'public.api_admin_review_account_deletion_request(uuid,text,text)',
    'public.api_admin_list_audit_logs(integer)',
    'public.api_admin_list_audit_logs_internal(integer)',
    'public.api_admin_list_audit_logs_page(integer,integer,text,text,timestamptz,timestamptz,bigint,bigint)',
    'public.api_admin_list_investigation_events(integer,integer,text,text,text,timestamptz,timestamptz,bigint,bigint,bigint)',
    'public.api_admin_list_users()',
    'public.api_admin_list_users_page(integer,integer,text,text)',
    'public.api_admin_list_users_page_internal(integer,integer,text,text)',
    'public.api_admin_set_account_status(bigint,text,text,text)',
    'public.api_admin_set_user_role(bigint,text,text)',
    'public.api_admin_set_user_role_internal(bigint,text,text)'
  ];
  authenticated_functions text[] := ARRAY[
    'public.api_admin_analytics_summary(timestamptz,timestamptz)',
    'public.api_admin_list_account_lifecycle_events(integer,integer)',
    'public.api_admin_list_account_deletion_requests(integer,integer)',
    'public.api_admin_review_account_deletion_request(uuid,text,text)',
    'public.api_admin_list_audit_logs(integer)',
    'public.api_admin_list_audit_logs_page(integer,integer,text,text,timestamptz,timestamptz,bigint,bigint)',
    'public.api_admin_list_investigation_events(integer,integer,text,text,text,timestamptz,timestamptz,bigint,bigint,bigint)',
    'public.api_admin_list_users_page(integer,integer,text,text)',
    'public.api_admin_set_account_status(bigint,text,text,text)',
    'public.api_admin_set_user_role(bigint,text,text)'
  ];
BEGIN
  -- Prove the disposable replay includes the live owner/schema default ACL
  -- responsible for granting service_role EXECUTE on newly created public functions.
  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_default_acl AS default_acl
    CROSS JOIN LATERAL pg_catalog.aclexplode(default_acl.defaclacl) AS privilege_row
    WHERE default_acl.defaclrole = 'postgres'::regrole
      AND default_acl.defaclnamespace = 'public'::regnamespace
      AND default_acl.defaclobjtype = 'f'
      AND privilege_row.grantee = 'service_role'::regrole
      AND privilege_row.privilege_type = 'EXECUTE'
  ) THEN
    RAISE EXCEPTION 'Replay fixture must model postgres/public default EXECUTE for service_role';
  END IF;

  FOREACH grantee_name IN ARRAY ARRAY['anon', 'authenticated', 'service_role'] LOOP
    SELECT count(DISTINCT privilege_row.privilege_type)
      INTO default_privilege_count
      FROM pg_catalog.pg_default_acl AS default_acl
      CROSS JOIN LATERAL pg_catalog.aclexplode(default_acl.defaclacl) AS privilege_row
     WHERE default_acl.defaclrole = 'postgres'::regrole
       AND default_acl.defaclnamespace = 'public'::regnamespace
       AND default_acl.defaclobjtype = 'r'
       AND privilege_row.grantee = grantee_name::regrole;
    IF default_privilege_count < 7 THEN
      RAISE EXCEPTION 'Replay fixture must model all hosted public-table defaults for %', grantee_name;
    END IF;

    IF NOT EXISTS (
      SELECT 1
      FROM pg_catalog.pg_default_acl AS default_acl
      CROSS JOIN LATERAL pg_catalog.aclexplode(default_acl.defaclacl) AS privilege_row
      WHERE default_acl.defaclrole = 'postgres'::regrole
        AND default_acl.defaclnamespace = 'public'::regnamespace
        AND default_acl.defaclobjtype = 'f'
        AND privilege_row.grantee = grantee_name::regrole
        AND privilege_row.privilege_type = 'EXECUTE'
    ) THEN
      RAISE EXCEPTION 'Replay fixture must model hosted public-function EXECUTE defaults for %', grantee_name;
    END IF;
  END LOOP;

  -- The forward sequence-hardening migration must remove the hosted broad
  -- defaults for every client/server API role and PUBLIC, including UPDATE
  -- (setval). Table and function defaults remain independently inventoried.
  IF EXISTS (
    SELECT 1
    FROM pg_catalog.pg_default_acl AS default_acl
    CROSS JOIN LATERAL pg_catalog.aclexplode(default_acl.defaclacl) AS privilege_row
    WHERE default_acl.defaclrole = 'postgres'::regrole
      AND default_acl.defaclnamespace = 'public'::regnamespace
      AND default_acl.defaclobjtype = 'S'
      AND privilege_row.grantee IN (
        0::oid,
        'anon'::regrole,
        'authenticated'::regrole,
        'service_role'::regrole
      )
  ) THEN
    RAISE EXCEPTION 'Public sequence defaults must be revoked from PUBLIC and all Supabase API roles';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_class
    WHERE oid = 'public.admin_audit_logs'::regclass
      AND relowner = 'postgres'::regrole
      AND relrowsecurity
  ) THEN
    RAISE EXCEPTION 'admin_audit_logs must remain postgres-owned with RLS enabled';
  END IF;

  FOREACH privilege_name IN ARRAY ARRAY[
    'SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE', 'REFERENCES', 'TRIGGER'
  ] LOOP
    IF has_table_privilege('service_role', 'public.admin_audit_logs', privilege_name) THEN
      RAISE EXCEPTION 'service_role unexpectedly retains % on admin_audit_logs', privilege_name;
    END IF;
  END LOOP;

  IF has_table_privilege('anon', 'public.admin_audit_logs', 'SELECT')
     OR has_table_privilege('anon', 'public.admin_audit_logs', 'INSERT')
     OR has_table_privilege('anon', 'public.admin_audit_logs', 'UPDATE')
     OR has_table_privilege('anon', 'public.admin_audit_logs', 'DELETE')
     OR has_table_privilege('anon', 'public.admin_audit_logs', 'TRUNCATE') THEN
    RAISE EXCEPTION 'anon must not receive direct admin_audit_logs privileges';
  END IF;
  IF NOT has_table_privilege('authenticated', 'public.admin_audit_logs', 'SELECT') THEN
    RAISE EXCEPTION 'Authenticated Admin audit reader lost its SELECT grant';
  END IF;

  IF EXISTS (
    SELECT 1
    FROM pg_catalog.pg_attribute AS attribute_row
    CROSS JOIN LATERAL pg_catalog.aclexplode(attribute_row.attacl) AS column_privilege
    WHERE attribute_row.attrelid = 'public.admin_audit_logs'::regclass
      AND attribute_row.attnum > 0
      AND NOT attribute_row.attisdropped
      AND column_privilege.grantee = 'service_role'::regrole
  ) THEN
    RAISE EXCEPTION 'service_role unexpectedly retains column-level privileges on admin_audit_logs';
  END IF;

  sequence_name := pg_get_serial_sequence('public.admin_audit_logs', 'id');
  IF sequence_name IS NULL THEN
    RAISE EXCEPTION 'admin_audit_logs identity sequence is missing';
  END IF;
  FOREACH privilege_name IN ARRAY ARRAY['USAGE', 'SELECT', 'UPDATE'] LOOP
    IF has_sequence_privilege('anon', sequence_name, privilege_name)
       OR has_sequence_privilege('authenticated', sequence_name, privilege_name)
       OR has_sequence_privilege('service_role', sequence_name, privilege_name) THEN
      RAISE EXCEPTION 'Client/service roles unexpectedly retain % on %', privilege_name, sequence_name;
    END IF;
  END LOOP;
  IF EXISTS (
    SELECT 1
    FROM pg_catalog.pg_class AS sequence_row
    CROSS JOIN LATERAL pg_catalog.aclexplode(sequence_row.relacl) AS sequence_privilege
    WHERE sequence_row.oid = sequence_name::regclass
      AND sequence_privilege.grantee = 0
  ) THEN
    RAISE EXCEPTION 'PUBLIC must not retain privileges on the audit identity sequence';
  END IF;

  -- Service-role must not invoke Admin-only or internal Admin functions directly.
  FOREACH function_signature IN ARRAY protected_functions LOOP
    function_oid := to_regprocedure(function_signature);
    IF function_oid IS NULL THEN
      RAISE EXCEPTION 'Expected Admin function is missing: %', function_signature;
    END IF;
    IF has_function_privilege('service_role', function_oid, 'EXECUTE') THEN
      RAISE EXCEPTION 'service_role unexpectedly retains EXECUTE on %', function_signature;
    END IF;
    IF NOT has_function_privilege('postgres', function_oid, 'EXECUTE') THEN
      RAISE EXCEPTION 'Function owner lost EXECUTE on %', function_signature;
    END IF;
  END LOOP;

  -- Catch future Admin RPCs too: default ACLs or a new migration must not
  -- silently restore service_role EXECUTE on the Admin API family.
  IF EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS function_row
    JOIN pg_catalog.pg_namespace AS namespace_row
      ON namespace_row.oid = function_row.pronamespace
    WHERE namespace_row.nspname = 'public'
      AND function_row.proname LIKE 'api_admin_%'
      AND (
        has_function_privilege('service_role', function_row.oid, 'EXECUTE')
        OR has_function_privilege('anon', function_row.oid, 'EXECUTE')
        OR EXISTS (
          SELECT 1
          FROM pg_catalog.aclexplode(
            coalesce(
              function_row.proacl,
              pg_catalog.acldefault('f', function_row.proowner)
            )
          ) AS function_privilege
          WHERE function_privilege.grantee = 0
            AND function_privilege.privilege_type = 'EXECUTE'
        )
      )
  ) THEN
    RAISE EXCEPTION 'PUBLIC, anon or service_role must not have EXECUTE on any public api_admin_* function';
  END IF;

  -- Preserve the actual authenticated Admin RPC surface; role/MFA checks in
  -- each function remain authoritative and are exercised by separate tests.
  FOREACH function_signature IN ARRAY authenticated_functions LOOP
    function_oid := to_regprocedure(function_signature);
    IF function_oid IS NULL OR NOT has_function_privilege('authenticated', function_oid, 'EXECUTE') THEN
      RAISE EXCEPTION 'Authenticated Admin RPC grant was lost: %', function_signature;
    END IF;
  END LOOP;

  IF has_table_privilege('authenticated', 'public.admin_audit_logs', 'INSERT')
     OR has_table_privilege('authenticated', 'public.admin_audit_logs', 'UPDATE')
     OR has_table_privilege('authenticated', 'public.admin_audit_logs', 'DELETE')
     OR has_table_privilege('authenticated', 'public.admin_audit_logs', 'TRUNCATE') THEN
    RAISE EXCEPTION 'Authenticated users must not gain direct audit-table writes';
  END IF;
END;
$service_role_admin_audit_contract$;
