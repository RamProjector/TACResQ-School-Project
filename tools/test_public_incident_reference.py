#!/usr/bin/env python3
"""Regression contract for public incident references and internal-ID separation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (ROOT / "supabase/migrations/20261207080000_public_incident_references.sql").read_text()
MODEL = (ROOT / "app/src/main/java/com/tacresq/app/data/model/Models.kt").read_text()
COMPONENTS = (ROOT / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text()
REQUESTER = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
DISPATCHER = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()
RESPONDER = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text()
MAP = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text()
NOTIFY = (ROOT / "supabase/functions/tacresq-notify/index.ts").read_text()

assert "ADD COLUMN IF NOT EXISTS incident_reference text NOT NULL" in MIGRATION
assert "incidents_incident_reference_uidx" in MIGRATION
assert "incidents_incident_reference_format_check" in MIGRATION
assert MIGRATION.count("'incident_reference', i.incident_reference") >= 2
assert "'incident_reference',i.incident_reference" in MIGRATION
assert '@SerializedName("incident_reference") val incidentReference: String?' in MODEL
assert "Incident number syncing" in MODEL
assert "incident_reference" in NOTIFY and "Incident #${incidentId}" not in NOTIFY
assert "incident.publicNumberLabel" in COMPONENTS
assert "incident.publicNumberLabel" in DISPATCHER
assert "incident.publicNumberLabel" in RESPONDER
assert "publicNumberLabel" in MAP
for source in (COMPONENTS, REQUESTER, DISPATCHER, RESPONDER, MAP):
    assert "Incident #${incident.id}" not in source
    assert "reference #${incidentId}" not in source
assert "Request reference #${cached.incidentId}" not in REQUESTER
print("Public incident reference source contract passed.")
