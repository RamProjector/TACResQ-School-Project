#!/usr/bin/env python3
"""Source contract for compact responder incident rows and the shared role-scoped review page."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
responder = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text(encoding="utf-8")
review = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text(encoding="utf-8")
api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text(encoding="utf-8")

assert 'val active = state.incidents.filter { it.status.isActive }' in responder
assert 'title = "Field response"' in responder
assert 'SectionHeading("Incident history", "Resolved and cancelled assignments"' in responder
assert "IncidentOverviewItem(" in responder
assert 'supportingText = "Available for field claiming"' in responder
assert 'supportingText = "Read-only response history"' in responder
assert "selectedReviewIncidentId = incident.id" in responder
assert "IncidentReviewScreen(" in responder
assert "onRespondAssign = null" in responder
assert 'backLabel = "Back to field response"' in responder
for field in (
    "incident.requesterName", "incident.requesterPhone", "incident.latitude",
    "incident.longitude", "incident.accuracyM", "incident.locationRecordedAt",
    "incident.locationSource", "incident.requesterEditCount", "incident.requesterLastEditedAt",
):
    assert field in review, f"Shared incident review must include {field}."
assert "incident.statusFor(user.id)" in responder
assert "ResponderLocationSharingSection(" in responder
assert "Claim incident" in responder
assert "Evidence attachments become available after the incident is assigned to you." in responder
assert "loading = !isClaimable" in responder
assert "claimableIncidents.none" not in responder
assert '@GET("incidents/mine")' in api
assert "Requester: their own requests. Responder/driver: incidents assigned to them." in api
assert "allIncidents()" not in responder
print("PASS: responder incident rows open the shared full report; only responder-specific claim and location controls are shown.")
