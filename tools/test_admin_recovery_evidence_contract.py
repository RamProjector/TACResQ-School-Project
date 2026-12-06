#!/usr/bin/env python3
"""Regression contract for the Admin recovery-evidence entry form."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "backend/web/src/components/AdminRecoveryEvidence.tsx").read_text(encoding="utf-8")
STYLES = (ROOT / "backend/web/src/components/AdminRecoveryEvidence.css").read_text(encoding="utf-8")

for field in (
    '<select value={evidenceType} disabled={saving}',
    '<select value={provider} disabled={saving}',
    '<input value={reference} disabled={saving}',
    '<input type="datetime-local" value={observedAt} disabled={saving}',
    '<input value={sha256} disabled={saving}',
    '<textarea value={note} disabled={saving}',
):
    assert field in SOURCE, f"Recovery evidence draft field remains editable during submission: {field}"

assert 'if (submitInFlight.current || saving || exportInFlight.current) return;' in SOURCE
assert 'setSaving(true)' in SOURCE and 'setSaving(false)' in SOURCE
assert '.admin-recovery-evidence__fields :where(input, select, textarea):focus-visible' in STYLES
assert '.admin-recovery-evidence__fields :where(input, select, textarea):disabled' in STYLES

print("Admin recovery-evidence draft remains stable during submission and keeps visible keyboard focus.")
