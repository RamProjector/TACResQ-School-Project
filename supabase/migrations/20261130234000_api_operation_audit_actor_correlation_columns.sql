BEGIN;

-- Keep the persisted audit schema aligned with ApiOperationAuditLogger. These
-- two nullable identity columns are intentionally separate: the Laravel
-- Sanctum user ID is not a Supabase Auth UUID, and the verified Supabase
-- session UUID is correlation metadata rather than an authorization token.
ALTER TABLE public.api_operation_logs
  ADD COLUMN IF NOT EXISTS auth_session_id uuid,
  ADD COLUMN IF NOT EXISTS actor_local_user_id bigint;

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
