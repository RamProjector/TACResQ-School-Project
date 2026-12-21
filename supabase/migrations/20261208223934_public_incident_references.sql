BEGIN;

-- Public incident numbers are independent random references. The numeric primary key
-- remains unchanged for foreign keys, internal RPC parameters, chat, evidence and tracking.
ALTER TABLE public.incidents
  ADD COLUMN IF NOT EXISTS incident_reference text NOT NULL
  DEFAULT (
    'TRQ-' ||
    upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8)) ||
    '-' ||
    upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8))
  );

CREATE UNIQUE INDEX IF NOT EXISTS incidents_incident_reference_uidx
  ON public.incidents (incident_reference);

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conname = 'incidents_incident_reference_format_check'
      AND conrelid = 'public.incidents'::regclass
  ) THEN
    ALTER TABLE public.incidents
      ADD CONSTRAINT incidents_incident_reference_format_check
      CHECK (incident_reference ~ '^TRQ-[A-F0-9]{8}-[A-F0-9]{8}$');
  END IF;
END;
$$;

-- Do not return the internal incident primary key in the duplicate-request error.
-- The caller already knows they have an active request; the internal ID is not a public reference.
CREATE OR REPLACE FUNCTION public.tacresq_guard_single_active_incident()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
DECLARE
  active_id bigint;
BEGIN
  PERFORM 1
    FROM public.profiles
   WHERE id = NEW.requester_id
   FOR UPDATE;

  SELECT id
    INTO active_id
    FROM public.incidents
   WHERE requester_id = NEW.requester_id
     AND status NOT IN ('resolved', 'cancelled')
   ORDER BY created_at DESC
   LIMIT 1;

  IF active_id IS NOT NULL THEN
    RAISE EXCEPTION
      'You already have an active request. Cancel it while pending or contact dispatch if a unit may be responding.'
      USING ERRCODE = '23514';
  END IF;

  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.tacresq_guard_single_active_incident() FROM PUBLIC, anon, authenticated;

-- Keep all existing authorization predicates and payload fields; expose only the
-- new public label in addition to the internal id needed by app operations.
CREATE OR REPLACE FUNCTION public.api_my_incidents()
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public, private
AS $function$
  SELECT coalesce(jsonb_agg(
    jsonb_build_object(
      'id', i.id, 'incident_reference', i.incident_reference, 'type', i.type, 'description', i.description,
      'latitude', i.latitude, 'longitude', i.longitude, 'accuracy_m', i.accuracy_m,
      'location_notes', i.location_notes, 'location_recorded_at', i.location_recorded_at,
      'location_source', i.location_source, 'status', i.status,
      'requester_name', requester_contact.contact ->> 'name',
      'requester_phone', requester_contact.contact ->> 'phone',
      'assigned_to', i.assigned_to,
      'assigned_user_ids', coalesce((
        SELECT jsonb_agg(a.user_id ORDER BY a.assigned_at, a.user_id)
          FROM public.incident_assignments a WHERE a.incident_id = i.id
      ), '[]'::jsonb),
      'assigned_user_statuses', coalesce((
        SELECT jsonb_agg(jsonb_build_object(
          'user_id', a.user_id,
          'status', a.responder_status,
          'status_updated_at', a.status_updated_at
        ) ORDER BY a.assigned_at, a.user_id)
          FROM public.incident_assignments a WHERE a.incident_id = i.id
      ), '[]'::jsonb),
      'created_at', i.created_at,
      'requester_edit_count', i.requester_edit_count,
      'requester_last_edited_at', i.requester_last_edited_at
    ) ORDER BY i.created_at DESC
  ), '[]'::jsonb)
  FROM public.incidents i
  LEFT JOIN LATERAL (
    SELECT private.tacresq_incident_requester_contact_read(i.id) AS contact
  ) requester_contact ON true
  WHERE i.requester_id IN (
      SELECT p.id FROM public.profiles p WHERE p.auth_user_id = auth.uid()
    )
     OR i.assigned_to IN (
      SELECT p.id FROM public.profiles p WHERE p.auth_user_id = auth.uid()
    )
     OR private.tacresq_is_incident_assignee_read(i.id);
$function$;

CREATE OR REPLACE FUNCTION public.api_all_incidents()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public, private
AS $function$
BEGIN
  IF private.tacresq_actor_role() IS DISTINCT FROM 'dispatcher' THEN
    RAISE EXCEPTION 'Only active dispatchers can view the queue'
      USING ERRCODE = '42501';
  END IF;

  RETURN (
    SELECT coalesce(jsonb_agg(
      jsonb_build_object(
        'id', i.id, 'incident_reference', i.incident_reference, 'type', i.type, 'description', i.description,
        'latitude', i.latitude, 'longitude', i.longitude, 'accuracy_m', i.accuracy_m,
        'location_notes', i.location_notes, 'location_recorded_at', i.location_recorded_at,
        'location_source', i.location_source, 'status', i.status,
        'requester_name', r.name, 'requester_phone', r.phone,
        'assigned_to', i.assigned_to,
        'assigned_user_ids', coalesce((SELECT jsonb_agg(a.user_id ORDER BY a.assigned_at, a.user_id)
          FROM public.incident_assignments a WHERE a.incident_id = i.id), '[]'::jsonb),
        'created_at', i.created_at,
        'requester_edit_count', i.requester_edit_count,
        'requester_last_edited_at', i.requester_last_edited_at
      ) ORDER BY i.created_at DESC
    ), '[]'::jsonb)
    FROM public.incidents i JOIN public.profiles r ON r.id = i.requester_id
  );
END;
$function$;

CREATE OR REPLACE FUNCTION public.api_claimable_incidents()
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog
AS $function$
DECLARE
  v_auth_uid uuid:=auth.uid();
  v_actor_id bigint;
  v_actor_role text;
  v_duty_status text;
  v_result jsonb;
BEGIN
  IF v_auth_uid IS NULL THEN RAISE EXCEPTION 'Authentication required.' USING ERRCODE='42501'; END IF;
  SELECT id,role,duty_status INTO v_actor_id,v_actor_role,v_duty_status
  FROM public.profiles WHERE auth_user_id=v_auth_uid AND account_status = 'active' FOR SHARE;
  IF v_actor_id IS NULL OR v_actor_role NOT IN ('responder','driver')
     OR v_duty_status IS DISTINCT FROM 'available'
     OR NOT private.tacresq_responder_is_online(v_actor_id) THEN RETURN '[]'::jsonb; END IF;
  IF EXISTS(
    SELECT 1 FROM public.incident_assignments a JOIN public.incidents i ON i.id=a.incident_id
    WHERE a.user_id=v_actor_id AND i.status IN ('assigned','en_route','on_scene','transporting')
  ) OR EXISTS(
    SELECT 1 FROM public.incidents i WHERE i.assigned_to=v_actor_id
      AND i.status IN ('assigned','en_route','on_scene','transporting')
  ) THEN RETURN '[]'::jsonb; END IF;
  SELECT coalesce(jsonb_agg(
    jsonb_build_object(
      'id',i.id,'incident_reference',i.incident_reference,'type',i.type,'description',i.description,'latitude',i.latitude,
      'longitude',i.longitude,'status',i.status,'is_claimable',i.is_claimable,
      'created_at',i.created_at,'updated_at',i.updated_at,
      'assigned_user_ids',coalesce((
        SELECT jsonb_agg(a.user_id ORDER BY a.assigned_at,a.user_id)
        FROM public.incident_assignments a WHERE a.incident_id=i.id
      ),'[]'::jsonb)
    ) ORDER BY i.created_at ASC
  ),'[]'::jsonb) INTO v_result
  FROM public.incidents i
  WHERE i.is_claimable=true AND i.status IN ('pending','assigned')
    AND i.assigned_to IS DISTINCT FROM v_actor_id
    AND NOT EXISTS(SELECT 1 FROM public.incident_assignments a WHERE a.incident_id=i.id AND a.user_id=v_actor_id)
    AND (
      SELECT count(*)+CASE WHEN i.assigned_to IS NOT NULL AND NOT EXISTS(
        SELECT 1 FROM public.incident_assignments lead
        WHERE lead.incident_id=i.id AND lead.user_id=i.assigned_to
      ) THEN 1 ELSE 0 END
      FROM public.incident_assignments a WHERE a.incident_id=i.id
    )<5;
  RETURN v_result;
END;
$function$;

COMMIT;
