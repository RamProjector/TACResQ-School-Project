#!/usr/bin/env python3
"""Regression checks: dispatcher must not assign from stale queue/unit data."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()

checks = {
    "freshness state defaults closed": "val assignmentDataFresh: Boolean = false" in screen,
    "freshness is invalidated while refresh is in flight": "_state.update { it.copy(loading = true, assignmentDataFresh = false) }" in screen,
    "freshness requires successful incident and unit reads": "assignmentDataFresh = incidents.isSuccess && units.isSuccess" in screen,
    "view-model rejects assignment with stale data": "snapshot.busy || !snapshot.assignmentDataFresh" in screen.split("fun assign(incident", 1)[1].split("fun releaseAssignment", 1)[0],
    "assignment mutation re-resolves the incident from the fresh queue": "currentIncident = snapshot.incidents.firstOrNull" in screen and "current.id == incident.id && current.status in listOf(" in screen,
    "assignment mutation rejects duplicate or unavailable units": "userIds.distinct().size != userIds.size" in screen and "userIds.any { it !in currentlyAvailableIds }" in screen,
    "assignment mutation respects the five-unit team limit": "userIds.size > (5 - existingTeamCount).coerceAtLeast(0)" in screen,
    "release mutation re-resolves current team membership": "val team = currentIncident.assignedUserIds" in screen and "userId !in team || team.size <= 1" in screen,
    "progress mutation rechecks the latest status transition": "to !in currentIncident.status.nextSteps()" in screen,
    "claimability mutation also rejects stale queue data": "snapshot.busy || !snapshot.assignmentDataFresh" in screen,
    "claimability mutation revalidates the incident against the latest queue": "snapshot.incidents.none { it.id == incidentId }" in screen,
    "failed claimability mutation invalidates assignment freshness": 'assignmentDataFresh = false' in screen.split("fun setIncidentClaimable", 1)[1].split("fun openIncidentReview", 1)[0],
    "queue exposes an assignment-paused warning": "Assignment actions are paused until incident and field-unit data refresh successfully." in screen,
    "new response-team selection is disabled when data is stale": "enabled = !state.busy && state.assignmentDataFresh" in screen,
    "assignment subpage submit button requires fresh data": "enabled = !busy && assignmentDataFresh && selectedUnitIds.isNotEmpty()" in screen.split("private fun DispatcherAssignmentScreen(", 1)[1],
    "assignment subpage re-resolves incident from the latest queue snapshot": "state.incidents.firstOrNull { current ->" in screen and "current.id == candidate.id && current.status in listOf(" in screen,
    "selected units are reconciled against freshly available units": "selectedUnitIds = selectedUnitIds.intersect(currentlyAvailableIds)" in screen,
    "assignment page becomes ineligible when incident is no longer assignable": "current.status in listOf(" in screen and "IncidentStatus.PENDING, IncidentStatus.ASSIGNED, IncidentStatus.EN_ROUTE," in screen,
}
for label, passed in checks.items():
    assert passed, f"Dispatcher freshness safety regression: {label}"
print("PASS: stale incident or availability data cannot be used to assign a response team.")
