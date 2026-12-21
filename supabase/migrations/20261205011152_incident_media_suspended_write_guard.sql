-- Extend the existing suspended-account row-write boundary to the new
-- incident-media metadata table, which was created after the original
-- account-lifecycle trigger inventory migration.

DROP TRIGGER IF EXISTS tacresq_active_account_write_guard
  ON public.incident_media_attachments;

CREATE TRIGGER tacresq_active_account_write_guard
  BEFORE INSERT OR UPDATE OR DELETE
  ON public.incident_media_attachments
  FOR EACH ROW
  EXECUTE FUNCTION private.tacresq_reject_suspended_account_write();
