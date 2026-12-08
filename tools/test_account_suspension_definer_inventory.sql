-- Regression contract for the clean-replay account-suspension callable inventory.
-- This classifies the current public SECURITY DEFINER entry points; it does NOT
-- claim that any entry point already enforces account_status.
DO $account_suspension_definer_inventory$
DECLARE
  expected_signature text;
  resolved_oid oid;
  unexpected_signature text;
  api_callable_count integer;
  api_definer_count integer;
  api_invoker_count integer;
  expected_signatures text[] := ARRAY[
    'public.api_admin_analytics_summary(timestamp with time zone,timestamp with time zone)',
    'public.api_admin_list_account_lifecycle_events(integer,integer)',
    'public.api_admin_list_account_deletion_requests(integer,integer)',
    'public.api_admin_review_account_deletion_request(uuid,text,text)',
    'public.api_admin_list_auth_sessions_page(bigint,integer,timestamp with time zone,uuid)',
    'public.api_admin_incident_chat_attachment_inventory()',
    'public.api_admin_list_incident_chat_upload_events(integer,integer)',
    'public.api_admin_list_incident_chat_deletion_events(integer,integer)',
    'public.api_admin_list_incident_chat_download_events(integer,integer)',
    'public.api_admin_list_recovery_evidence(integer,integer,text)',
    'public.api_admin_record_recovery_evidence(text,text,text,text,timestamp with time zone,text)',
    'public.api_admin_list_device_security(integer,integer,text,text)',
    'public.api_admin_revoke_device_binding(uuid,text)',
    'public.device_security_admin_list_events(uuid,integer,integer)',
    'public.device_security_my_list_devices(integer,integer)',
    'public.device_security_my_list_events(uuid,integer,integer)',
    'public.device_security_my_revoke_device(uuid,text)',
    'public.device_security_revoke_all_my_devices(text)',
    'public.api_admin_list_audit_logs(integer)',
    'public.api_admin_list_audit_logs_page(integer,integer,text,text,timestamp with time zone,timestamp with time zone,bigint,bigint)',
    'public.api_admin_list_investigation_events(integer,integer,text,text,text,timestamp with time zone,timestamp with time zone,bigint,bigint,bigint)',
    'public.api_admin_list_users_page(integer,integer,text,text)',
    'public.api_admin_set_user_role(bigint,text,text)',
    'public.api_admin_set_account_status(bigint,text,text,text)',
    'public.api_ack_emergency_notification(bigint)',
    'public.api_ack_notification_realtime(bigint,text)',
    'public.api_cancel_my_incident(bigint)',
    'public.api_claim_incident(bigint)',
    'public.api_claimable_incidents()',
    'public.api_create_incident_v4(text,text,double precision,double precision,real,text,timestamp with time zone,text,uuid)',
    'public.api_mark_notification_read(bigint)',
    'public.api_my_incident_messages(bigint,integer,bigint)',
    'public.api_my_notification(bigint)',
    'public.api_my_account_deletion_request()',
    'public.api_my_notifications(integer)',
    'public.api_my_unacknowledged_emergency_alerts_page(integer,timestamp with time zone,bigint)',
    'public.api_my_unread_notifications_page(integer,timestamp with time zone,bigint)',
    'public.api_register_fcm_token(text)',
    'public.api_request_account_deletion(text,text)',
    'public.api_unregister_fcm_token(text)',
    'public.api_reserve_incident_image_upload(bigint,text,bigint,uuid)',
    'public.api_reserve_incident_media_upload(bigint,uuid,text,bigint)',
    'public.api_finalize_incident_media_upload(uuid)',
    'public.api_reserve_incident_media_edit_upload(bigint,uuid,text,bigint,uuid)',
    'public.api_finalize_incident_media_edit_upload(uuid)',
    'public.api_remove_incident_media_attachment(uuid)',
    'public.api_responder_presence_end()',
    'public.api_responder_presence_heartbeat()',
    'public.api_send_incident_image_message(bigint,text,text,text,bigint,uuid)',
    'public.api_send_incident_message(bigint,text,uuid)',
    'public.api_set_incident_claimable(bigint,boolean)',
    'public.api_units()',
    'public.api_update_my_incident(bigint,text,text,double precision,double precision,real,text,timestamp with time zone,text,boolean)',
    'public.api_update_my_profile(text,text)',
    'public.api_withdraw_account_deletion_request()'
  ];
  expected_invoker_signatures text[] := ARRAY[
    'public.api_active_responder_locations()',
    'public.api_all_incidents()',
    'public.api_assign_incident(bigint,bigint)',
    'public.api_assign_incident_team(bigint,bigint[])',
    'public.api_dependency_health()',
    'public.api_me()',
    'public.api_my_incidents()',
    'public.api_record_location_v2(bigint,double precision,double precision,real,timestamp with time zone)',
    'public.api_release_incident_assignment(bigint,bigint)',
    'public.api_set_duty_status(text)',
    'public.api_update_incident_status(bigint,text)'
  ];
BEGIN
  FOREACH expected_signature IN ARRAY expected_signatures LOOP
    resolved_oid := to_regprocedure(expected_signature);
    IF resolved_oid IS NULL THEN
      RAISE EXCEPTION 'Account-suspension inventory signature is missing: %', expected_signature;
    END IF;
    IF NOT EXISTS (
      SELECT 1
      FROM pg_catalog.pg_proc AS p
      JOIN pg_catalog.pg_namespace AS n ON n.oid = p.pronamespace
      WHERE p.oid = resolved_oid
        AND n.nspname = 'public'
        AND p.prosecdef
        AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
    ) THEN
      RAISE EXCEPTION 'Expected callable SECURITY DEFINER contract changed: %', expected_signature;
    END IF;

    IF has_function_privilege('anon', resolved_oid, 'EXECUTE')
       OR EXISTS (
         SELECT 1
         FROM pg_catalog.pg_proc AS p
         CROSS JOIN LATERAL pg_catalog.aclexplode(
           coalesce(p.proacl, pg_catalog.acldefault('f', p.proowner))
         ) AS acl
         WHERE p.oid = resolved_oid
           AND acl.grantee = 0
           AND acl.privilege_type = 'EXECUTE'
       ) THEN
      RAISE EXCEPTION 'Callable public SECURITY DEFINER must not be executable by anon or PUBLIC: %',
        expected_signature;
    END IF;
  END LOOP;

  FOREACH expected_signature IN ARRAY expected_invoker_signatures LOOP
    resolved_oid := to_regprocedure(expected_signature);
    IF resolved_oid IS NULL THEN
      RAISE EXCEPTION 'Application invoker signature is missing: %', expected_signature;
    END IF;
    IF NOT EXISTS (
      SELECT 1
      FROM pg_catalog.pg_proc AS p
      JOIN pg_catalog.pg_namespace AS n ON n.oid = p.pronamespace
      WHERE p.oid = resolved_oid
        AND n.nspname = 'public'
        AND p.prokind = 'f'
        AND NOT p.prosecdef
        AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
    ) THEN
      RAISE EXCEPTION 'Expected authenticated-callable application SECURITY INVOKER changed: %', expected_signature;
    END IF;
    IF expected_signature <> 'public.api_dependency_health()'
       AND has_function_privilege('anon', resolved_oid, 'EXECUTE') THEN
      RAISE EXCEPTION 'Application invoker must not be executable by anon: %', expected_signature;
    END IF;
  END LOOP;

  IF NOT has_function_privilege('anon', 'public.api_dependency_health()', 'EXECUTE') THEN
    RAISE EXCEPTION 'The fixed-result dependency health probe must remain available to anon';
  END IF;

  SELECT p.oid::regprocedure::text
    INTO unexpected_signature
  FROM pg_catalog.pg_proc AS p
  JOIN pg_catalog.pg_namespace AS n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.prokind = 'f'
    AND p.prosecdef
    AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
    AND NOT (p.oid = ANY (
      SELECT to_regprocedure(signature)::oid
      FROM unnest(expected_signatures) AS expected(signature)
    ))
  ORDER BY p.oid::regprocedure::text
  LIMIT 1;

  IF unexpected_signature IS NOT NULL THEN
    RAISE EXCEPTION 'New authenticated-callable public SECURITY DEFINER function needs explicit account-suspension review: %',
      unexpected_signature;
  END IF;

  SELECT p.oid::regprocedure::text
    INTO unexpected_signature
  FROM pg_catalog.pg_proc AS p
  JOIN pg_catalog.pg_namespace AS n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.prokind = 'f'
    AND left(p.proname, 4) = 'api_'
    AND NOT p.prosecdef
    AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
    AND NOT (p.oid = ANY (
      SELECT to_regprocedure(signature)::oid
      FROM unnest(expected_invoker_signatures) AS expected(signature)
    ))
  ORDER BY p.oid::regprocedure::text
  LIMIT 1;

  IF unexpected_signature IS NOT NULL THEN
    RAISE EXCEPTION 'New authenticated-callable public application invoker needs explicit authorization review: %',
      unexpected_signature;
  END IF;

  -- Self-service profile writes are permitted only for the caller's active profile.
  -- They update Auth-owned metadata, which the trusted Auth trigger projects into
  -- public.profiles; the RPC must never accept a caller-supplied profile identifier.
  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_update_my_profile(text,text)')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%auth.uid()%'
      AND p.prosrc LIKE '%v_profile.account_status IS DISTINCT FROM ''active''%'
      AND p.prosrc LIKE '%FOR UPDATE%'
      AND p.prosrc LIKE '%UPDATE auth.users%'
      AND p.prosrc LIKE '%raw_user_meta_data%'
      AND p.prosrc LIKE '%public.profiles%'
  ) THEN
    RAISE EXCEPTION 'Self-service profile RPC must be pinned SECURITY DEFINER, caller-bound, and active-account-only';
  END IF;

  -- Initial SOS media upload RPCs must derive the active profile from auth.uid().
  -- Reservation is requester/incident-owner scoped; finalization is bound to
  -- the caller-owned reservation and cannot publish a different object's path.
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid = to_regprocedure('public.api_reserve_incident_media_upload(bigint,uuid,text,bigint)')
      AND p.prosecdef
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_auth_profile_id()%'
      AND p.prosrc LIKE '%private.tacresq_actor_role()%'
      AND p.prosrc LIKE '%i.requester_id = v_profile_id%'
      AND p.prosrc LIKE '%i.status IN (''pending'', ''assigned'', ''en_route'', ''on_scene'', ''transporting'')%'
  ) THEN
    RAISE EXCEPTION 'Initial media reservation must require an active requester and the owner of an active incident';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid = to_regprocedure('private.tacresq_incident_media_upload_allows_insert(text,text,bigint)')
      AND p.prosecdef
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_auth_profile_id()%'
      AND p.prosrc LIKE '%private.tacresq_actor_role()%'
      AND p.prosrc LIKE '%r.object_path = p_object_path%'
      AND p.prosrc LIKE '%r.profile_id = v_profile_id%'
      AND p.prosrc LIKE '%i.requester_id = v_profile_id%'
      AND p.prosrc LIKE '%i.status IN (''pending'', ''assigned'', ''en_route'', ''on_scene'', ''transporting'')%'
  ) THEN
    RAISE EXCEPTION 'Requester media Storage INSERT helper must bind the active requester, exact reservation, incident owner, and active lifecycle';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid = to_regprocedure('public.api_finalize_incident_media_upload(uuid)')
      AND p.prosecdef
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_auth_profile_id()%'
      AND p.prosrc LIKE '%r.profile_id = v_profile_id%'
      AND p.prosrc LIKE '%r.reservation_id = p_reservation_id%'
      AND p.prosrc LIKE '%FROM storage.objects%'
  ) THEN
    RAISE EXCEPTION 'Initial media finalization must require the active reservation owner and an uploaded object matching its reservation';
  END IF;

  -- Realtime delivery acknowledgement is a responder/driver-only SECURITY
  -- DEFINER RPC. It must reject suspended/off-duty profiles, cross-recipient
  -- notification IDs, and FCM tokens not registered to the caller.
  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_ack_notification_realtime(bigint,text)')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%auth.uid()%'
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%p.account_status=''active''%'
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%p.roleIN(''responder'',''driver'')%'
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%p.duty_status<>''off_duty''%'
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%n.recipient_user_id=v_profile_id%'
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%t.profile_id=v_profile_id%'
      AND regexp_replace(p.prosrc, '\s+', '', 'g') LIKE '%private.tacresq_fcm_token_sha256(p_token)%'
  ) THEN
    RAISE EXCEPTION 'Realtime acknowledgement must enforce active on-duty field role, notification ownership, and registered token ownership';
  END IF;

  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('private.tacresq_fcm_token_sha256(text)')
      AND NOT p.prosecdef
      AND p.provolatile = 's'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%to_regprocedure(''extensions.digest(bytea,text)'')%'
      AND p.prosrc LIKE '%to_regprocedure(''public.digest(bytea,text)'')%'
      AND p.prosrc LIKE '%public.digest($1, $2)%'
      AND NOT has_function_privilege('authenticated', p.oid, 'EXECUTE')
      AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
      AND NOT has_function_privilege('service_role', p.oid, 'EXECUTE')
  ) THEN
    RAISE EXCEPTION 'Private FCM token hash helper must be invoker-only, schema-pinned, portable, and non-callable by clients or service role';
  END IF;

  -- Account-deletion requests are caller-bound and never perform direct deletion.
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_request_account_deletion(text,text)')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%auth.uid()%'
      AND p.prosrc LIKE '%private.tacresq_current_account_active()%'
      AND p.prosrc LIKE '%p_confirmation IS DISTINCT FROM ''DELETE''%'
      AND p.prosrc LIKE '%INSERT INTO public.account_deletion_requests%'
      AND p.prosrc LIKE '%INSERT INTO public.account_deletion_request_events%'
  ) THEN
    RAISE EXCEPTION 'Account-deletion submission must be caller-bound, active-account-only, explicitly confirmed, and event-audited';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_my_account_deletion_request()')
      AND p.prosecdef
      AND p.provolatile = 's'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%auth.uid()%'
      AND p.prosrc LIKE '%auth_user_id = v_auth_user_id%'
  ) OR NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_withdraw_account_deletion_request()')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%auth.uid()%'
      AND p.prosrc LIKE '%auth_user_id = v_auth_user_id%'
  ) THEN
    RAISE EXCEPTION 'Account-deletion status must be stable and caller-scoped; withdrawal must remain volatile, caller-scoped, and search-path pinned';
  END IF;

  IF EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc AS p
    WHERE p.oid IN (
      to_regprocedure('public.api_admin_list_account_deletion_requests(integer,integer)'),
      to_regprocedure('public.api_admin_review_account_deletion_request(uuid,text,text)')
    )
      AND (
        NOT p.prosecdef
        OR p.provolatile <> 'v'
        OR NOT (coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
        OR p.prosrc NOT LIKE '%private.tacresq_require_admin_mfa()%'
      )
  ) THEN
    RAISE EXCEPTION 'Account-deletion Admin queue and review RPCs must remain pinned SECURITY DEFINER functions guarded by Admin AAL2/TOTP';
  END IF;

  -- The Admin session inventory is a new callable definer. Its own body
  -- must reuse the current active-Admin/AAL2/TOTP guard and expose only the
  -- provider-owned Auth session reader behind that boundary.
  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    JOIN pg_catalog.pg_namespace AS n ON n.oid = p.pronamespace
    WHERE p.oid = to_regprocedure(
      'public.api_admin_list_auth_sessions_page(bigint,integer,timestamp with time zone,uuid)'
    )
      AND n.nspname = 'public'
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_require_admin_mfa()%'
      AND p.prosrc LIKE '%FROM auth.sessions AS s%'
      AND p.prosrc LIKE '%FROM public.profiles AS p%'
      AND p.prosrc LIKE '%p.auth_user_id%'
  ) THEN
    RAISE EXCEPTION 'Admin session reader must be a volatile, pinned SECURITY DEFINER wrapper guarded by the active Admin MFA helper and canonical profile mapping';
  END IF;

  -- Admin device inventory and registry revocation must use the shared
  -- active-Admin/AAL2/TOTP guard; device revocation also requires recent WebAuthn.
  IF EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc p
    WHERE p.oid IN (
      to_regprocedure('public.api_admin_list_device_security(integer,integer,text,text)'),
      to_regprocedure('public.api_admin_revoke_device_binding(uuid,text)')
    )
      AND (
        NOT p.prosecdef
        OR NOT (coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog'])
        OR (
          p.prosrc NOT LIKE '%private.tacresq_require_admin_mfa()%'
          AND p.prosrc NOT LIKE '%private.tacresq_require_recent_admin_webauthn_step_up()%'
        )
      )
  ) THEN
    RAISE EXCEPTION 'Admin device-security RPCs must be pinned SECURITY DEFINER functions guarded by Admin MFA';
  END IF;

  -- Attachment inventory and immutable upload/deletion event readers are
  -- read-only Admin SECURITY DEFINER functions and must use the shared
  -- active-Admin/AAL2/TOTP guard with a pinned search path.
  IF EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid IN (
      to_regprocedure('public.api_admin_incident_chat_attachment_inventory()'),
      to_regprocedure('public.api_admin_list_incident_chat_upload_events(integer,integer)'),
      to_regprocedure('public.api_admin_list_incident_chat_deletion_events(integer,integer)'),
      to_regprocedure('public.api_admin_list_incident_chat_download_events(integer,integer)'),
      to_regprocedure('public.api_admin_list_recovery_evidence(integer,integer,text)'),
      to_regprocedure('public.api_admin_record_recovery_evidence(text,text,text,text,timestamp with time zone,text)')
    )
      AND (
        NOT p.prosecdef
        OR coalesce(p.proconfig, ARRAY[]::text[]) NOT IN (ARRAY['search_path=pg_catalog'])
        OR p.prosrc NOT LIKE '%private.tacresq_require_admin_mfa()%'
      )
  ) THEN
    RAISE EXCEPTION 'Admin attachment inventory and event readers must be pinned SECURITY DEFINER functions guarded by Admin MFA';
  END IF;

  -- Incident-chat download telemetry is a read-only Admin projection. It
  -- must use the same active-Admin/AAL2/TOTP gate and a pinned search path.
  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure(
      'public.api_admin_list_incident_chat_download_events(integer,integer)'
    )
      AND p.prosecdef
      AND p.provolatile = 's'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_require_admin_mfa()%'
      AND p.prosrc LIKE '%FROM public.incident_chat_download_events%'
  ) THEN
    RAISE EXCEPTION 'Incident-chat download telemetry reader must be a stable, pinned SECURITY DEFINER function guarded by Admin MFA';
  END IF;

  -- The three highest-risk Admin mutations must be protected by the
  -- fresh WebAuthn step-up wrapper while the helper itself stays private.
  IF EXISTS (
    SELECT 1
      FROM pg_catalog.pg_proc AS p
     WHERE p.oid IN (
       to_regprocedure('public.api_admin_set_user_role(bigint,text,text)'),
       to_regprocedure('public.api_admin_set_account_status(bigint,text,text,text)'),
       to_regprocedure('public.api_admin_revoke_device_binding(uuid,text)')
     )
       AND p.prosrc NOT LIKE '%private.tacresq_require_recent_admin_webauthn_step_up()%'
  ) THEN
    RAISE EXCEPTION 'Role, account-lifecycle, and device-revocation wrappers must all enforce recent WebAuthn MFA';
  END IF;

  -- Presence heartbeat must bind to the signed Auth session and reject suspended
  -- or non-field-unit profiles. Session-end deliberately remains available to the
  -- same authenticated JWT so a suspended account can clear only its own presence row.
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_responder_presence_heartbeat()')
      AND p.prosecdef
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%auth.uid()%'
      AND p.prosrc LIKE '%auth.jwt()%'
      AND p.prosrc LIKE '%session_id%'
      AND p.prosrc LIKE '%p.account_status = ''active''%'
      AND p.prosrc LIKE '%p.role IN (''responder'',%''driver'')%'
      AND p.prosrc LIKE '%INSERT INTO private.responder_presence%'
  ) THEN
    RAISE EXCEPTION 'Responder heartbeat must use signed session identity and require an active responder/driver profile';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_responder_presence_end()')
      AND p.prosecdef
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%auth.uid()%'
      AND p.prosrc LIKE '%auth.jwt()%'
      AND p.prosrc LIKE '%session_id%'
      AND p.prosrc LIKE '%DELETE FROM private.responder_presence%'
      AND p.prosrc NOT LIKE '%p_profile_id%'
  ) THEN
    RAISE EXCEPTION 'Responder presence end must delete only the caller session derived from its JWT';
  END IF;

  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure(
      'public.api_my_unread_notifications_page(integer,timestamp with time zone,bigint)'
    )
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_auth_profile_id()%'
      AND p.prosrc LIKE '%n.recipient_user_id = actor_profile_id%'
      AND p.prosrc LIKE '%n.read_at IS NULL%'
      AND p.prosrc LIKE '%(n.created_at, n.id) < (p_before_created_at, p_before_id)%'
      AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
      AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
  ) THEN
    RAISE EXCEPTION 'Unread notification paging must be a caller-scoped, active-profile, pinned SECURITY DEFINER RPC with stable composite keyset ordering';
  END IF;

  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_ack_emergency_notification(bigint)')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_auth_profile_id()%'
      AND p.prosrc LIKE '%n.recipient_user_id = actor_profile_id%'
      AND p.prosrc LIKE '%SET acknowledged_at = coalesce(n.acknowledged_at, now())%'
      AND p.prosrc NOT LIKE '%read_at =%'
      AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
      AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
  ) THEN
    RAISE EXCEPTION 'Human emergency acknowledgement must be owner-scoped, active-profile, idempotent, and independent from read_at';
  END IF;

  IF NOT EXISTS (
    SELECT 1
    FROM pg_catalog.pg_proc AS p
    WHERE p.oid = to_regprocedure('public.api_my_unacknowledged_emergency_alerts_page(integer,timestamp with time zone,bigint)')
      AND p.prosecdef
      AND p.provolatile = 'v'
      AND coalesce(p.proconfig, ARRAY[]::text[]) @> ARRAY['search_path=pg_catalog']
      AND p.prosrc LIKE '%private.tacresq_auth_profile_id()%'
      AND p.prosrc LIKE '%n.recipient_user_id = actor_profile_id%'
      AND p.prosrc LIKE '%n.acknowledged_at IS NULL%'
      AND p.prosrc NOT LIKE '%n.read_at IS NULL%'
      AND p.prosrc LIKE '%i.status = ''pending''%'
      AND p.prosrc LIKE '%a.user_id = actor_profile_id%'
      AND p.prosrc LIKE '%(n.created_at, n.id) < (p_before_created_at, p_before_id)%'
      AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
      AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
  ) THEN
    RAISE EXCEPTION 'Active emergency alert recovery must be caller-scoped, role/actionability filtered, active-profile, and keyset paged';
  END IF;

  IF cardinality(expected_signatures) <> 55 OR cardinality(expected_invoker_signatures) <> 11 THEN
    RAISE EXCEPTION 'Inventory contract must contain 50 public API and five public device-security SECURITY DEFINER signatures plus 11 API invoker signatures; found %',
      cardinality(expected_signatures);
  END IF;

  SELECT
    count(*)::integer,
    count(*) FILTER (WHERE p.prosecdef)::integer,
    count(*) FILTER (WHERE NOT p.prosecdef)::integer
  INTO api_callable_count, api_definer_count, api_invoker_count
  FROM pg_catalog.pg_proc AS p
  JOIN pg_catalog.pg_namespace AS n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.prokind = 'f'
    AND left(p.proname, 4) = 'api_'
    AND has_function_privilege('authenticated', p.oid, 'EXECUTE');

  IF api_callable_count <> 61
     OR api_definer_count <> 50
     OR api_invoker_count <> 11 THEN
    RAISE EXCEPTION
      'Application API callable baseline drifted: total %, SECURITY DEFINER %, SECURITY INVOKER %; expected 61/50/11',
      api_callable_count, api_definer_count, api_invoker_count;
  END IF;
END;
$account_suspension_definer_inventory$;

\echo 'PASS: all 50 public API SECURITY DEFINER and 11 public API SECURITY INVOKER signatures remain inventoried; legacy requester-create invokers are tested separately.'
