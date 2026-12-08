#!/usr/bin/env python3
"""Source contract for assigned responder request-detail visibility."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
responder = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text(encoding="utf-8")
api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text(encoding="utf-8")

assert 'val active = state.incidents.filter { it.status.isActive }' in responder
assert 'title = "Field response"' in responder, "Responder screen title must describe the complete field workflow, not imply a current active call."
assert 'SectionHeading("Incident history", "Resolved and cancelled assignments"' in responder, "Terminal history includes cancelled incidents and must not be labelled only as completed."
active_items = responder.split('items(active, key = { it.id })', 1)[1].split('if (history.isNotEmpty())', 1)[0]
assert 'Text(if (requestDetailsExpanded) "Hide request details" else "View request details")' in active_items, (
    "Each active assigned incident must expose an explicit request-details action."
)
assert 'if (requestDetailsExpanded) {\n                    ResponderRequestDetails(incident)' in active_items
for field in (
    "incident.requesterName",
    "incident.requesterPhone",
    "incident.latitude",
    "incident.longitude",
    "incident.accuracyM",
    "incident.locationRecordedAt",
    "incident.locationSource",
    "incident.requesterEditCount",
    "incident.requesterLastEditedAt",
):
    assert field in responder, f"Assigned responder details must include {field}."
assert 'incident.statusFor(user.id)' in active_items, (
    "The active assignment card must continue to show this responder's own assignment status."
)
assert '@GET("incidents/mine")' in api
assert "Requester: their own requests. Responder/driver: incidents assigned to them." in api
assert "allIncidents()" not in responder, (
    "Responder details must not switch to the dispatcher-wide incident queue."
)
print("PASS: responders can expand complete operational details only on their role-scoped active assignments.")
