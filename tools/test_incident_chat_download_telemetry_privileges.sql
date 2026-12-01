DO $test$
BEGIN
  IF NOT has_table_privilege('service_role', 'public.incident_chat_download_events', 'INSERT') THEN
    RAISE EXCEPTION 'service_role must be able to append trusted attachment download receipts';
  END IF;
  IF has_table_privilege('service_role', 'public.incident_chat_download_events', 'SELECT')
     OR has_table_privilege('service_role', 'public.incident_chat_download_events', 'UPDATE')
     OR has_table_privilege('service_role', 'public.incident_chat_download_events', 'DELETE') THEN
    RAISE EXCEPTION 'service_role must not read, update, or delete attachment download receipts';
  END IF;
  IF has_table_privilege('anon', 'public.incident_chat_download_events', 'INSERT')
     OR has_table_privilege('authenticated', 'public.incident_chat_download_events', 'INSERT')
     OR has_table_privilege('anon', 'public.incident_chat_download_events', 'SELECT')
     OR has_table_privilege('authenticated', 'public.incident_chat_download_events', 'SELECT') THEN
    RAISE EXCEPTION 'client roles must not access attachment download receipt table directly';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_trigger
    WHERE tgrelid = 'public.incident_chat_download_events'::regclass
      AND tgname = 'tacresq_active_account_write_guard'
      AND NOT tgisinternal
  ) THEN
    RAISE EXCEPTION 'download receipt table is missing the suspended-account write guard';
  END IF;
  IF NOT has_sequence_privilege('service_role', 'public.incident_chat_download_events_id_seq', 'USAGE')
     OR has_sequence_privilege('authenticated', 'public.incident_chat_download_events_id_seq', 'USAGE')
     OR has_sequence_privilege('anon', 'public.incident_chat_download_events_id_seq', 'USAGE') THEN
    RAISE EXCEPTION 'attachment download receipt identity sequence grants are not least-privilege';
  END IF;
  IF NOT has_function_privilege('authenticated', 'public.api_admin_list_incident_chat_download_events(integer,integer)', 'EXECUTE')
     OR has_function_privilege('anon', 'public.api_admin_list_incident_chat_download_events(integer,integer)', 'EXECUTE')
     OR has_function_privilege('service_role', 'public.api_admin_list_incident_chat_download_events(integer,integer)', 'EXECUTE') THEN
    RAISE EXCEPTION 'attachment download receipt reader RPC grants are not least-privilege';
  END IF;
END
$test$;

SELECT 'incident chat download telemetry privilege contract passed' AS result;
