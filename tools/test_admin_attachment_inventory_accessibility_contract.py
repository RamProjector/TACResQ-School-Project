#!/usr/bin/env python3
"""Accessibility contract for the Admin incident-attachment inventory."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "backend/web/src/components/AdminAttachmentInventory.tsx").read_text(encoding="utf-8")

assert 'aria-busy={loading || uploadLoading || deletionLoading || downloadLoading}' in SOURCE
assert 'role="group" aria-label="Inventory warning breakdown"' in SOURCE
for label in ("Upload event pages", "Deletion event pages", "Download response pages"):
    assert f'role="navigation" aria-label="{label}"' in SOURCE, f"Missing semantic navigation landmark: {label}"

print("Admin attachment inventory loading and pagination semantics are accessible.")
