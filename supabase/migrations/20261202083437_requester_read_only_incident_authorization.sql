BEGIN;

-- SELECT policies and stable RPCs execute inside PostgREST read-only transactions.
-- The existing write-serialization helper takes FOR SHARE locks and must remain
-- available to mutation paths, but it cannot be called from a read-only query.
CREATE OR REPLACE FUNCTION private.tacresq_is_incident_assignee_read(
  p_incident_id bigint
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog
AS $function$
  SELECT auth.uid() IS NOT NULL
     AND p_incident_id IS NOT NULL
     AND p_incident_id > 0
     AND EXISTS (
       SELECT 1
         FROM public.profiles p
         JOIN public.incident_assignments a ON a.user_id = p.id
        WHERE p.auth_user_id = auth.uid()
          AND p.account_status = 'active'
          AND a.incident_id = p_incident_id
     );
$function$;

REVOKE ALL ON FUNCTION private.tacresq_is_incident_assignee_read(bigint) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION private.tacresq_is_incident_assignee_read(bigint) TO authenticated;

-- Keep row-locking authorization for writes, but use the lock-free predicate
-- for reads so PostgREST can execute these SELECT policies in read-only mode.
DROP POLICY IF EXISTS incidents_read_participant_or_dispatcher ON public.incidents;
CREATE POLICY incidents_read_participant_or_dispatcher
ON public.incidents
FOR SELECT TO authenticated
USING (
  requester_id IN (
    SELECT p.id FROM public.profiles p WHERE p.auth_user_id = (SELECT auth.uid())
  )
  OR assigned_to IN (
    SELECT p.id FROM public.profiles p WHERE p.auth_user_id = (SELECT auth.uid())
  )
  OR private.tacresq_is_incident_assignee_read(id)
  OR (SELECT private.tacresq_actor_role()) = 'dispatcher'
);

DROP POLICY IF EXISTS incident_assignments_read_participants ON public.incident_assignments;
CREATE POLICY incident_assignments_read_participants
ON public.incident_assignments
FOR SELECT TO authenticated
USING (
  private.tacresq_is_incident_assignee_read(incident_id)
  OR (SELECT private.tacresq_actor_role()) = 'dispatcher'
  OR EXISTS (
    SELECT 1
      FROM public.incidents i
      JOIN public.profiles requester ON requester.id = i.requester_id
     WHERE i.id = incident_assignments.incident_id
       AND requester.auth_user_id = (SELECT auth.uid())
  )
);

-- Rebuild the requester/assigned-unit incident list with the lock-free read
-- predicate. Ownership, active-account checks, and assignment scoping remain.
CREATE OR REPLACE FUNCTION public.api_my_incidents()
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $function$
  SELECT coalesce(jsonb_agg(
    jsonb_build_object(
      'id', i.id, 'type', i.type, 'description', i.description,
      'latitude', i.latitude, 'longitude', i.longitude, 'accuracy_m', i.accuracy_m,
      'location_notes', i.location_notes, 'location_recorded_at', i.location_recorded_at,
      'location_source', i.location_source, 'status', i.status,
      'requester_name', r.name, 'requester_phone', r.phone,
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
  JOIN public.profiles r ON r.id = i.requester_id
  WHERE i.requester_id IN (
      SELECT p.id FROM public.profiles p WHERE p.auth_user_id = auth.uid()
    )
     OR i.assigned_to IN (
      SELECT p.id FROM public.profiles p WHERE p.auth_user_id = auth.uid()
    )
     OR private.tacresq_is_incident_assignee_read(i.id);
$function$;

COMMIT;
