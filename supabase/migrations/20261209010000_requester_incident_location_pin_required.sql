begin;

-- Keep the database invariant even if a future trusted writer bypasses the
-- versioned RPC. New incidents require coordinates; historical rows that
-- already lack coordinates remain readable/editable without being rewritten.
create or replace function public.tacresq_require_incident_location()
returns trigger
language plpgsql
set search_path = pg_catalog
as $location_guard$
declare
  location_metadata_changed boolean := tg_op = 'INSERT';
begin
  if tg_op = 'UPDATE' then
    location_metadata_changed :=
      old.latitude is distinct from new.latitude
      or old.longitude is distinct from new.longitude
      or old.accuracy_m is distinct from new.accuracy_m
      or old.location_recorded_at is distinct from new.location_recorded_at
      or old.location_source is distinct from new.location_source;
  end if;

  if (new.latitude is null) <> (new.longitude is null) then
    raise exception 'Latitude and longitude must be supplied together'
      using errcode = '22023';
  end if;

  if new.latitude is null then
    if tg_op = 'INSERT' then
      raise exception 'A device location or manually selected map pin is required; landmark notes cannot replace coordinates'
        using errcode = '22023';
    elsif old.latitude is not null or old.longitude is not null then
      raise exception 'An existing incident location pin cannot be removed'
        using errcode = '22023';
    elsif location_metadata_changed and (
      new.accuracy_m is not null
      or new.location_recorded_at is not null
      or new.location_source is distinct from 'none'
    ) then
      raise exception 'Location metadata cannot be supplied without coordinates'
        using errcode = '22023';
    end if;
  else
    if new.latitude not between -90 and 90
       or new.longitude not between -180 and 180 then
      raise exception 'Incident location coordinates are outside valid latitude/longitude ranges'
        using errcode = '22023';
    end if;

    -- Validate the metadata whenever a pin is first inserted or changed.
    -- Historical pinless rows remain editable without rewriting their location.
    if location_metadata_changed then
      if new.location_source is null or new.location_source not in ('gps', 'manual') then
        raise exception 'Incident location source must be gps or manual'
          using errcode = '22023';
      end if;
      if new.location_recorded_at is null then
        raise exception 'A location timestamp is required with coordinates'
          using errcode = '22023';
      end if;
      if new.location_recorded_at > clock_timestamp() + interval '5 minutes' then
        raise exception 'Location timestamp is in the future'
          using errcode = '22023';
      end if;
      if new.location_recorded_at < clock_timestamp() - interval '15 minutes' then
        raise exception 'Location timestamp is too old; select or capture the location again'
          using errcode = '22023';
      end if;
      if new.location_source = 'manual' and new.accuracy_m is not null then
        raise exception 'A manually selected pin cannot claim GPS accuracy'
          using errcode = '22023';
      end if;
      if new.accuracy_m is not null
         and (new.accuracy_m < 0 or new.accuracy_m > 100000) then
        raise exception 'Location accuracy is outside the supported range'
          using errcode = '22023';
      end if;
    end if;
  end if;

  if new.type = 'other'
     and nullif(pg_catalog.btrim(new.description), '') is null then
    raise exception 'An emergency description is required for the Other type'
      using errcode = '22023';
  end if;

  return new;
end;
$location_guard$;

-- Replace the legacy trigger instead of leaving two triggers bound to the
-- same function. Keep its stable name and cover all location metadata edits.
drop trigger if exists incidents_require_location_before_write on public.incidents;
drop trigger if exists tacresq_require_incident_location on public.incidents;
create trigger incidents_require_location_before_write
before insert or update of
  latitude, longitude, accuracy_m, location_notes, location_recorded_at,
  location_source, type, description
on public.incidents
for each row
execute function public.tacresq_require_incident_location();

-- Requester incident coordinates are mandatory. Landmark/access notes are
-- descriptive references only and must never stand in for a location pin.
-- Preserve accepted idempotent retries from older app versions before applying
-- the new rule to requests that have not already been accepted.
create or replace function public.api_create_incident_v4(
  p_type text,
  p_description text,
  p_latitude double precision,
  p_longitude double precision,
  p_accuracy_m real,
  p_location_notes text,
  p_location_recorded_at timestamptz,
  p_location_source text,
  p_client_request_id uuid
) returns jsonb
language plpgsql
security definer
set search_path = pg_catalog
as $function$
declare
  profile_row public.profiles;
  saved_payload jsonb;
  saved_response jsonb;
  current_payload jsonb;
  saved_key_found boolean := false;
begin
  if auth.uid() is null then
    raise exception 'Authentication required' using errcode = '42501';
  end if;
  select * into profile_row
    from public.profiles
   where auth_user_id = auth.uid()
     and account_status = 'active'
   for update;
  if profile_row.id is null or profile_row.role <> 'requester' then
    raise exception 'Only requesters can submit incidents' using errcode = '42501';
  end if;
  if p_client_request_id is null then
    raise exception 'A request identifier is required' using errcode = 'PT422';
  end if;

  current_payload := jsonb_build_object(
    'type', p_type,
    'description', nullif(trim(p_description), ''),
    'latitude', p_latitude,
    'longitude', p_longitude,
    'accuracy_m', p_accuracy_m,
    'location_notes', nullif(trim(p_location_notes), ''),
    'location_recorded_at', p_location_recorded_at,
    'location_source', p_location_source
  );

  -- An already accepted SOS must remain safely retryable even if it was
  -- submitted by an older app version before pins became mandatory.
  select request_payload, response_payload
    into saved_payload, saved_response
    from public.incident_submission_keys
   where requester_id = profile_row.id
     and client_request_id = p_client_request_id
   for update;
  saved_key_found := found;

  if saved_key_found then
    if saved_payload is distinct from current_payload then
      raise exception 'This request identifier is already tied to a different SOS. Start a new request.' using errcode = 'PT409';
    end if;
    if saved_response is not null then
      return saved_response;
    end if;
  end if;

  if p_latitude is null or p_longitude is null then
    raise exception 'A device location or manually selected map pin is required; landmark notes cannot replace coordinates'
      using errcode = 'PT422';
  end if;
  if not (p_latitude between -90 and 90)
     or not (p_longitude between -180 and 180) then
    raise exception 'Incident location coordinates are outside valid latitude/longitude ranges'
      using errcode = 'PT422';
  end if;
  if p_location_source is null
     or p_location_source not in ('gps', 'manual') then
    raise exception 'Incident location source must be gps or manual'
      using errcode = 'PT422';
  end if;
  if p_location_recorded_at is null then
    raise exception 'A location timestamp is required with coordinates'
      using errcode = 'PT422';
  end if;
  -- Match requester-edit freshness limits while allowing accepted idempotent
  -- retries to replay above without revalidating their original capture time.
  if p_location_recorded_at > clock_timestamp() + interval '5 minutes' then
    raise exception 'Location timestamp is in the future'
      using errcode = 'PT422';
  end if;
  if p_location_recorded_at < clock_timestamp() - interval '15 minutes' then
    raise exception 'Location timestamp is too old; select or capture the location again'
      using errcode = 'PT422';
  end if;
  if p_location_source = 'manual' and p_accuracy_m is not null then
    raise exception 'A manually selected pin cannot claim GPS accuracy'
      using errcode = 'PT422';
  end if;
  if p_accuracy_m is not null
     and (
       p_accuracy_m < 0
       or p_accuracy_m > 100000
       or p_accuracy_m::text in ('NaN', 'Infinity', '-Infinity')
     ) then
    raise exception 'Location accuracy must be finite and between 0 and 100000 metres'
      using errcode = 'PT422';
  end if;

  -- Invalid new requests are rejected before claiming a durable request key.
  if not saved_key_found then
    insert into public.incident_submission_keys(
      requester_id, client_request_id, request_payload
    ) values (
      profile_row.id, p_client_request_id, current_payload
    ) on conflict (requester_id, client_request_id) do nothing;
  end if;

  -- Concurrent retries serialize on the key; this read observes the first
  -- transaction's committed response after the conflicting INSERT waits.
  select request_payload, response_payload
    into saved_payload, saved_response
    from public.incident_submission_keys
   where requester_id = profile_row.id
     and client_request_id = p_client_request_id
   for update;

  if saved_payload is distinct from current_payload then
    raise exception 'This request identifier is already tied to a different SOS. Start a new request.' using errcode = 'PT422';
  end if;
  if saved_response is not null then
    return saved_response;
  end if;

  -- PostgREST maps PT422 to HTTP 422 so the Android client can safely
  -- distinguish a definitive validation rejection from an ambiguous 400.
  -- Preserve the original SQLSTATE/message internally, but expose a typed 422.
  begin
    saved_response := public.api_create_incident_v3(
      p_type, p_description, p_latitude, p_longitude, p_accuracy_m,
      p_location_notes, p_location_recorded_at, p_location_source
    );
  exception
    when sqlstate '22023' then
      raise exception '%', sqlerrm using errcode = 'PT422';
  end;

  update public.incident_submission_keys
     set response_payload = saved_response
   where requester_id = profile_row.id
     and client_request_id = p_client_request_id;

  return saved_response;
end;
$function$;

-- This is an authenticated-client RPC, not a service-role or public entry point.
revoke all on function public.api_create_incident_v4(text, text, double precision, double precision, real, text, timestamptz, text, uuid) from public, anon, service_role;
grant execute on function public.api_create_incident_v4(text, text, double precision, double precision, real, text, timestamptz, text, uuid) to authenticated;

commit;
