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
      'id',i.id,'type',i.type,'description',i.description,'latitude',i.latitude,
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
REVOKE ALL ON FUNCTION public.api_claimable_incidents() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.api_claimable_incidents() TO authenticated;
