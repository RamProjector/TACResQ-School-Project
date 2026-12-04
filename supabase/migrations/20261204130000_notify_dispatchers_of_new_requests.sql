BEGIN;

-- A newly submitted pending emergency must reach the dispatch team before
-- assignment. Keep the alert in the same durable inbox/FCM queue as all other
-- notification events; never send directly from the requester client.
ALTER TABLE public.user_notifications
  DROP CONSTRAINT IF EXISTS user_notifications_event_type_check;

ALTER TABLE public.user_notifications
  ADD CONSTRAINT user_notifications_event_type_check
  CHECK (event_type IN (
    'incident_assigned',
    'incident_status_changed',
    'incident_message',
    'incident_request_updated',
    'incident_cancelled',
    'incident_request_created'
  ));

-- Request creation is a one-time event, so reading the alert must not allow
-- another copy to be inserted for the same dispatcher/incident pair.
CREATE UNIQUE INDEX IF NOT EXISTS user_notifications_one_request_created_alert_idx
  ON public.user_notifications (recipient_user_id, incident_id)
  WHERE event_type = 'incident_request_created';

CREATE OR REPLACE FUNCTION private.tacresq_notify_dispatcher_of_new_request()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
BEGIN
  -- Only newly-created pending requests enter the dispatcher queue.
  IF NEW.status IS DISTINCT FROM 'pending' THEN
    RETURN NEW;
  END IF;

  INSERT INTO public.user_notifications (
    recipient_user_id, incident_id, event_type, title, body
  )
  SELECT
    dispatcher.id,
    NEW.id,
    'incident_request_created',
    'New emergency request',
    'A new emergency request is waiting in the dispatch queue. Open TACResQ to review and assign a response unit.'
  FROM public.profiles AS dispatcher
  WHERE dispatcher.role = 'dispatcher'
    AND dispatcher.account_status = 'active'
    AND dispatcher.id IS DISTINCT FROM NEW.requester_id
  ON CONFLICT (recipient_user_id, incident_id)
    WHERE event_type = 'incident_request_created'
    DO NOTHING;

  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.tacresq_notify_dispatcher_of_new_request()
  FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS tacresq_notify_dispatcher_of_new_request ON public.incidents;
CREATE TRIGGER tacresq_notify_dispatcher_of_new_request
AFTER INSERT ON public.incidents
FOR EACH ROW
EXECUTE FUNCTION private.tacresq_notify_dispatcher_of_new_request();

COMMIT;
