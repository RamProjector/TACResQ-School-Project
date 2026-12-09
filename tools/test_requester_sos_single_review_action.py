#!/usr/bin/env python3
"""Guard one deliberate SOS send action on the final requester review screen."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
source = (root / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text(encoding="utf-8")

# The entry point and all three form stages must describe the same required-pin workflow.
assert '"Request emergency help"' in source
assert 'A fresh GPS or map pin is required before sending.' in source
assert 'requesterHistoryIncidents(state.incidents, activeIncident?.id)' in source
assert 'items(historyIncidents, key = { it.id })' in source
assert 'val activeRequestSequence = requesterSequenceNumber(activeIncident.id, state.incidents)' in source
assert 'if (activeIncidents.size > 1) "Other requests" else "Request history"' in source
assert '"Active request"' in source
assert '"Your request #$activeRequestSequence"' in source
assert 'Text("Start request"' in source
assert 'actionLabel = "Retry"' in source
assert 'Last-confirmed request statuses' in source
assert 'LaunchedEffect(state.syncError)' in source
assert 'Toast.makeText(context, message, Toast.LENGTH_LONG).show()' in source
assert 'error = null' in source
assert 'Text("My requests"' not in source
assert 'Need emergency help?' not in source
assert "Device location is optional." not in source
assert 'Text("Confirm your location"' in source
assert 'Text("Review before sending"' in source
assert 'requesterLocationRequirementError(hasFreshPin)' in source
assert 'if (selectedType != null && !(selectedType == IncidentType.OTHER && description.isBlank()))' in source
assert 'else Text("Send SOS", fontWeight = FontWeight.Bold)' in source
assert 'vm.sendSos(type, description, locationNotes, payloads)' in source
assert 'mediaSubmissionBaseline = state.incidents.map { it.id }' in source
assert 'enabled = selectedType != null && freshFix != null && requesterActionsEnabled &&' in source
assert '!state.pendingSosCheckInProgress && state.pendingSosCheckError == null' in source
assert 'This one-time pin is sent; ongoing tracking is not.' in source
assert 'Text("Only send if help is needed now."' in source
assert "locationSharingAcknowledged" not in source
assert "locationAcknowledgementError" not in source
assert "I understand that the one-time pin or landmark" not in source

# The final review is the single explicit confirmation. Keep draft-discard and
# other unrelated dialogs, but do not reopen a second SOS confirmation dialog.
assert "confirmingSos" not in source
assert 'Text("Send emergency request?")' not in source
assert 'Text("Confirm SOS"' not in source
assert source.count("vm.sendSos(type, description, locationNotes, payloads)") == 1

print("Requester SOS review has one explicit, safely gated Send SOS action.")
