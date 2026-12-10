-- Dispatcher-only responder location hints.
--
-- Coordinates remain behind api_active_responder_locations(). Realtime carries
-- identifiers and server receipt time only; clients must refresh the authorized
-- RPC after receiving a hint. Reuse the existing private per-dispatcher topic so
-- Android does not need a second WebSocket subscription.

BEGIN;

DO $migration$
BEGIN
  IF to_regclass('realtime.messages') IS NULL
     OR to_regprocedure('realtime.send(jsonb,text,text,boolean)') IS NULL THEN
    RAISE NOTICE 'Supabase Realtime is unavailable; responder location broadcast setup skipped.';
    RETURN;
  END IF;

  -- Existing notification authorization permits each authenticated profile to
  -- read only its own private user:<profile-id> broadcast topic. The trigger
  -- sends location hints only to active dispatcher profiles.
  EXECUTE $policy$
    DROP POLICY IF EXISTS tacresq_authenticated_notification_broadcast_read
      ON realtime.messages
  $policy$;

  EXECUTE $policy$
    CREATE POLICY tacresq_authenticated_notification_broadcast_read
      ON realtime.messages
      FOR SELECT
      TO authenticated
      USING (
        extension = 'broadcast'
        AND realtime.topic() = 'user:' || (
          SELECT p.id::text
            FROM public.profiles p
           WHERE p.auth_user_id = (SELECT auth.uid())
             AND p.account_status = 'active'
        )
      )
  $policy$;

  EXECUTE $function$
    CREATE OR REPLACE FUNCTION private.tacresq_broadcast_responder_location_insert()
    RETURNS trigger
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog
    AS $body$
    DECLARE
      dispatcher_profile_id bigint;
      receipt_time timestamptz;
    BEGIN
      IF NEW.incident_id IS NULL THEN
        RETURN NEW;
      END IF;

      -- A location row is only a live-dispatch hint while its responder is
      -- still assigned and both assignment and incident remain en route.
      IF NOT EXISTS (
        SELECT 1
          FROM public.incidents i
          JOIN public.incident_assignments a
            ON a.incident_id = i.id
         WHERE i.id = NEW.incident_id
           AND i.status = 'en_route'
           AND a.user_id = NEW.user_id
           AND a.responder_status = 'en_route'
      ) THEN
        RETURN NEW;
      END IF;

      receipt_time := COALESCE(NEW.received_at, NEW.recorded_at);

      FOR dispatcher_profile_id IN
        SELECT p.id
          FROM public.profiles p
         WHERE p.role = 'dispatcher'
           AND p.account_status = 'active'
      LOOP
        PERFORM realtime.send(
          jsonb_build_object(
            'incident_id', NEW.incident_id,
            'responder_user_id', NEW.user_id,
            'location_log_id', NEW.id,
            'received_at', receipt_time
          ),
          'responder_location_updated',
          'user:' || dispatcher_profile_id::text,
          true
        );
      END LOOP;

      RETURN NEW;
    END;
    $body$
  $function$;

  EXECUTE 'REVOKE ALL ON FUNCTION private.tacresq_broadcast_responder_location_insert() FROM PUBLIC, anon, authenticated';
  EXECUTE 'DROP TRIGGER IF EXISTS tacresq_broadcast_responder_location_insert ON public.location_logs';
  EXECUTE $trigger$
    CREATE TRIGGER tacresq_broadcast_responder_location_insert
    AFTER INSERT ON public.location_logs
    FOR EACH ROW
    EXECUTE FUNCTION private.tacresq_broadcast_responder_location_insert()
  $trigger$;
END;
$migration$;

COMMIT;
