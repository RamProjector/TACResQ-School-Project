BEGIN;

-- Defense in depth: restore-drill claims must include enough context to
-- identify an isolated restore target and the review performed. NOT VALID
-- preserves any historical evidence rows while enforcing this rule for all
-- new inserts and updates (the table is otherwise append-only).
ALTER TABLE public.admin_recovery_evidence
  ADD CONSTRAINT admin_recovery_evidence_restore_drill_context
  CHECK (
    evidence_type NOT IN ('restore_drill_passed', 'restore_drill_failed')
    OR (
      length(btrim(note)) >= 40
      AND note ~* 'isolat'
      AND note ~* 'review'
    )
  ) NOT VALID;

COMMENT ON CONSTRAINT admin_recovery_evidence_restore_drill_context
  ON public.admin_recovery_evidence IS
  'New restore-drill evidence must identify an isolated target and review context. This is an operator-attestation quality gate, not provider verification.';

COMMIT;
