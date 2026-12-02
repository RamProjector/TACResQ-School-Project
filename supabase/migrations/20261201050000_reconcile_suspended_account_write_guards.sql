BEGIN;

-- Reconcile the suspended-account write guard against the complete current
-- public-table inventory. Earlier migrations install this trigger for tables
-- that exist at their execution time; later telemetry/security migrations may
-- add tables after that snapshot. Re-running the same idempotent installer
-- closes that migration-order gap without changing the guard implementation.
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
