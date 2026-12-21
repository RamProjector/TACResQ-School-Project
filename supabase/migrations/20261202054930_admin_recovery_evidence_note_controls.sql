BEGIN;

-- Existing operator-attested evidence is preserved. NOT VALID avoids making
-- this forward-only hygiene rule depend on rewriting historical records;
-- PostgreSQL still enforces the CHECK for every new or updated row.
ALTER TABLE public.admin_recovery_evidence
  ADD CONSTRAINT admin_recovery_evidence_note_printable
  CHECK (note !~ '[[:cntrl:]]') NOT VALID;

COMMENT ON CONSTRAINT admin_recovery_evidence_note_printable
  ON public.admin_recovery_evidence IS
  'Rejects control characters in newly inserted or updated operator notes. Historical rows are not rewritten or implicitly certified.';

COMMIT;
