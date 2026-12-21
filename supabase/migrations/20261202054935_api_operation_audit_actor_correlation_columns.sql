BEGIN;

-- Harden the two distinct identity fields added by earlier migrations:
-- Laravel/Sanctum numeric IDs are not Supabase Auth UUIDs, and Auth session
-- UUIDs are historical correlation metadata rather than credentials.
DO $constraints$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_constraint
    WHERE conrelid = 'public.api_operation_logs'::regclass
      AND conname = 'api_operation_logs_actor_local_user_positive'
  ) THEN
    ALTER TABLE public.api_operation_logs
      ADD CONSTRAINT api_operation_logs_actor_local_user_positive
      CHECK (actor_local_user_id IS NULL OR actor_local_user_id > 0);
  END IF;
END;
$constraints$;

COMMENT ON COLUMN public.api_operation_logs.auth_session_id IS
  'Session UUID extracted only after Supabase Auth /user validates the exact bearer token; correlation metadata, not a credential.';
COMMENT ON COLUMN public.api_operation_logs.actor_local_user_id IS
  'Verified Laravel/Sanctum local user primary key; separate from actor_auth_user_id because the identity systems are distinct.';

COMMIT;
