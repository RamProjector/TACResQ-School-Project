BEGIN;

-- Responders may read incidents assigned through incident_assignments, but the
-- requester's profiles row is intentionally hidden by profiles RLS. Resolve only
-- the two contact fields needed by the incident card after checking participation.
CREATE OR REPLACE FUNCTION private.tacresq_incident_requester_contact_read(
  p_incident_id bigint
)
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
  SELECT jsonb_build_object(
    'name', requester.name,
    'phone', requester.phone
  )
  FROM public.incidents i
  JOIN public.profiles requester ON requester.id = i.requester_id
  WHERE i.id = p_incident_id
    AND EXISTS (
      SELECT 1
      FROM public.profiles actor
      WHERE actor.auth_user_id = auth.uid()
        AND actor.account_status = 'active'
        AND (
          actor.id = i.requester_id
          OR actor.id = i.assigned_to
          OR actor.role = 'dispatcher'
          OR EXISTS (
            SELECT 1
            FROM public.incident_assignments a
            WHERE a.incident_id = i.id
              AND a.user_id = actor.id
          )
        )
    );
$function$;

REVOKE ALL ON FUNCTION private.tacresq_incident_requester_contact_read(bigint) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_incident_requester_contact_read(bigint) TO authenticated;

-- Avoid an RLS-filtered inner join to the requester's profile. The incident row
-- remains protected by incidents RLS; the helper returns only name/phone to a
-- verified participant, assigned unit, or dispatcher.
CREATE OR REPLACE FUNCTION public.api_my_incidents()
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public, private
AS $function$
  SELECT coalesce(jsonb_agg(
    jsonb_build_object(
      'id', i.id, 'type', i.type, 'description', i.description,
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

COMMIT;
