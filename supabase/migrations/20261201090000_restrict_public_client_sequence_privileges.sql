-- Keep application-owned public sequences unavailable to Supabase client roles.
-- Server-side RPCs and trusted writers retain their existing service_role/owner grants.
BEGIN;

REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public
  FROM PUBLIC, anon, authenticated;

-- Prevent the postgres migration owner from reintroducing client sequence grants
-- when future application sequences are created in public.
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public
  REVOKE ALL ON SEQUENCES FROM PUBLIC, anon, authenticated;

COMMIT;
