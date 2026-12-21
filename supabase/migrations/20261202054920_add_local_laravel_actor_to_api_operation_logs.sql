BEGIN;

-- Laravel/Sanctum users are stored in the Render application's local users
-- table. Keep that numeric identity distinct from Supabase Auth UUIDs and
-- Supabase session UUIDs; never overload actor_auth_user_id or auth_session_id.
ALTER TABLE public.api_operation_logs
  ADD COLUMN IF NOT EXISTS actor_local_user_id bigint;

CREATE INDEX IF NOT EXISTS api_operation_logs_local_actor_created_idx
  ON public.api_operation_logs (actor_local_user_id, created_at DESC, id DESC)
  WHERE actor_local_user_id IS NOT NULL;

COMMENT ON COLUMN public.api_operation_logs.actor_local_user_id IS
  'Numeric ID of the authenticated local Laravel users row for render_api events. Not a Supabase Auth user UUID and not a Supabase Auth session ID.';

COMMIT;
