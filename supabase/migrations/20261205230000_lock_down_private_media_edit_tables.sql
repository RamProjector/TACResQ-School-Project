-- Defense in depth for private incident-media edit state.
-- These tables are accessed only by SECURITY DEFINER RPCs owned by the
-- database role; client roles must never receive direct table privileges.
ALTER TABLE private.incident_media_edit_upload_reservations
  ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.incident_media_edit_events
  ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE
  private.incident_media_edit_upload_reservations,
  private.incident_media_edit_events
FROM PUBLIC, anon, authenticated;
