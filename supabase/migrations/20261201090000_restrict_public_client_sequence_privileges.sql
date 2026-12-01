-- Keep application-owned public sequences unavailable to Supabase client roles.
-- Server-side RPCs and trusted writers retain their existing service_role/owner grants.
BEGIN;

-- Keep trusted service_role sequence grants intact: the download Edge Function
-- needs USAGE/SELECT for incident_chat_download_events_id_seq, while no client
-- role should be able to call nextval/currval/setval directly.
REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public
  FROM PUBLIC, anon, authenticated, service_role;

-- Only these narrowly scoped server-side writers use public identity sequences
-- directly. RPC/trigger-owned sequences remain inaccessible to service_role.
GRANT USAGE, SELECT ON SEQUENCE
  public.api_operation_logs_id_seq,
  public.incidents_id_seq,
  public.location_logs_id_seq,
  public.device_security_events_id_seq,
  public.device_integrity_checks_id_seq,
  public.incident_chat_download_events_id_seq
TO service_role;

-- Prevent the postgres migration owner from reintroducing client sequence grants
-- when future application sequences are created in public.
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public
  REVOKE ALL ON SEQUENCES FROM PUBLIC, anon, authenticated, service_role;

-- Reinstall the suspended-account write guard after later telemetry migrations
-- add public tables. The shared trigger permits trusted no-user-JWT server jobs
-- and serializes any end-user JWT write against account suspension.
DO $install_account_write_guard$
DECLARE
  target_table record;
BEGIN
  FOR target_table IN
    SELECT n.nspname AS schema_name, c.relname AS table_name
      FROM pg_catalog.pg_class c
      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public'
       AND c.relkind IN ('r', 'p')
     ORDER BY n.nspname, c.relname
  LOOP
    EXECUTE format(
      'DROP TRIGGER IF EXISTS tacresq_active_account_write_guard ON %I.%I',
      target_table.schema_name,
      target_table.table_name
    );
    EXECUTE format(
      'CREATE TRIGGER tacresq_active_account_write_guard '
      'BEFORE INSERT OR UPDATE OR DELETE ON %I.%I '
      'FOR EACH ROW EXECUTE FUNCTION private.tacresq_reject_suspended_account_write()',
      target_table.schema_name,
      target_table.table_name
    );
  END LOOP;
END;
$install_account_write_guard$;

COMMIT;
