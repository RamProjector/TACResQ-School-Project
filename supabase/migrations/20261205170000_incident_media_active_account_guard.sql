-- Keep direct incident-media metadata reads unavailable to suspended accounts.
-- The permissive incident-participant policy still decides which incident a
-- user may read; this restrictive policy independently requires an active account.

DROP POLICY IF EXISTS tacresq_active_account_required
  ON public.incident_media_attachments;

CREATE POLICY tacresq_active_account_required
  ON public.incident_media_attachments
  AS RESTRICTIVE
  FOR ALL TO authenticated
  USING ((SELECT private.tacresq_current_account_active_read()))
  WITH CHECK ((SELECT private.tacresq_current_account_active_read()));
