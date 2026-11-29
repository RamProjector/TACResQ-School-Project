BEGIN;

-- Laravel/Sanctum authentication events are distinct from upstream Supabase
-- provider telemetry. Keep the event payload metadata-only and the same
-- server-only writer/ACL boundary as the existing API operation ledger.
ALTER TABLE public.api_operation_logs
  DROP CONSTRAINT IF EXISTS api_operation_logs_provider_check;

ALTER TABLE public.api_operation_logs
  ADD CONSTRAINT api_operation_logs_provider_check
  CHECK (provider IN ('supabase', 'geoapify', 'private_osrm', 'fcm', 'laravel_auth'));

COMMENT ON COLUMN public.api_operation_logs.provider IS
  'Metadata source: upstream provider integration or the Laravel/Sanctum authentication adapter. This table is not a complete business-action or direct Supabase client audit ledger.';

COMMIT;
