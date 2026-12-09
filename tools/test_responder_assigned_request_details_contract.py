#!/usr/bin/env python3
"""Source contract for compact responder incident rows and the shared role-scoped review page."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
responder = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text(encoding="utf-8")
review = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text(encoding="utf-8")
api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text(encoding="utf-8")
role_shell = (ROOT / "app/src/main/java/com/tacresq/app/ui/RoleShell.kt").read_text(encoding="utf-8")
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text(encoding="utf-8")
map_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text(encoding="utf-8")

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
assert "BoxWithConstraints(modifier = Modifier.fillMaxSize())" in review
assert "val contentWidth = 840.dp" in review
assert ".widthIn(max = contentWidth)" in review
assert ".align(androidx.compose.ui.Alignment.TopCenter)" in review
assert "incident.statusFor(user.id)" in responder
assert "ResponderLocationSharingSection(" in responder
assert "Claim incident" in responder
assert "Evidence attachments become available after the incident is assigned to you." in responder
assert "loading = !isClaimable" in responder
assert "claimableIncidents.none" not in responder
assert '@GET("incidents/mine")' in api
assert "Requester: their own requests. Responder/driver: incidents assigned to them." in api
assert "allIncidents()" not in responder
assert "rememberSaveableStateHolder()" in role_shell
assert 'saveableStateHolder.SaveableStateProvider("role-content-${role.name}-${contentStateKey}")' in role_shell
assert "var routeStack by rememberSaveable(role, user.id)" in app_root
assert "ActivityNavigationEngine.push(routeStack, route)" in app_root
assert "ActivityNavigationEngine.selectTopLevel(target)" in app_root
assert "ActivityRoute(AppDestination.MAP, selectedIncidentId = incidentId)" in app_root
assert "onBack = goBack" in app_root
assert "contentStateKey =" in app_root
assert "BackHandler(onBack = handleMapBack)" in map_screen
assert "onClick = handleMapBack" in map_screen
assert "BackHandler { closeAssignment() }" in review
assert "BackHandler(" in requester
assert "requestStep -= 1" in requester
assert "if (hasDraft) showDiscardConfirmation = true" in requester
assert "BackHandler" in map_screen
assert "BackHandler(enabled = true) { selectedReviewIncidentId = null }" in responder
assert "BackHandler(enabled = true) { vm.closeIncidentReview() }" in review
print("PASS: responder incident review, role-specific actions, and review-to-map return state are contract-checked.")
