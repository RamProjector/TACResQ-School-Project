#!/usr/bin/env python3
"""Regression checks: pending, active-response, and closed queues stay disjoint."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()

assert """val activeAssignmentStatuses = setOf(
        IncidentStatus.ASSIGNED,
        IncidentStatus.EN_ROUTE,
        IncidentStatus.ON_SCENE,
        IncidentStatus.TRANSPORTING,
    )
    val activeIncidents = matchingIncidents.filter { it.status in activeAssignmentStatuses }""" in screen, (
    "The shared active-response lifecycle filter must exclude pending requests and terminal incidents."
)
assert 'items(activeIncidents, key = { "active-" + it.id })' in screen, (
    "The Active incidents section must render the filtered active collection."
)
assert "val recentClosedIncidents = allClosedIncidents" in screen and "val allClosedIncidents = matchingIncidents" in screen, (
    "Resolved/cancelled incidents should be handled separately from active incidents."
)
assert ".filter { it.status == IncidentStatus.RESOLVED || it.status == IncidentStatus.CANCELLED }" in screen, (
    "The closed-history collection must explicitly contain only terminal statuses."
)
assert "count = activeIncidents.size" in screen, (
    "The overview active count must derive from the same active collection as the list."
)

active_start = screen.index('SectionHeading(\n                "Active incidents"')
active_end = screen.index('if (recentClosedIncidents.isNotEmpty() || normalizedSearchQuery.isNotBlank())', active_start)
active_section = screen[active_start:active_end]
pending_start = screen.index('items(pending, key = { "pending-" + it.id })')
pending_end = screen.index('SectionHeading(\n                "Active incidents"', pending_start)
pending_section = screen[pending_start:pending_end]
assert "IncidentOverviewItem(" in pending_section and "vm.openIncidentReview(incident.id)" in pending_section, (
    "Pending incidents must open their full review page before dispatch actions are offered."
)
assert "assignmentCandidate = incident" not in pending_section and 'Text("Respond")' not in pending_section, (
    "The compact pending row must not expose assignment actions directly."
)

assignment_start = screen.index("private fun DispatcherAssignmentScreen(")
assignment_end = screen.index("private fun SummaryCard", assignment_start)
assignment_page = screen[assignment_start:assignment_end]
assert "enabled = !busy && assignmentDataFresh && selectedUnitIds.isNotEmpty()" in assignment_page, (
    "Team submission must still require fresh assignment data and a non-empty selection."
)
assert "onAssign = { vm.assign(candidate, selectedUnitIds.toList()) }" in screen, (
    "Respond must continue through the existing repository/backend assignment path."
)
assert "assignmentCompletedIncidentId = updated.id" in screen, (
    "The assignment page must wait for confirmed backend success before closing."
)


# Shared incident cards must render one lifecycle label and keep the status rail
# spanning the full content height rather than a short decorative segment.
components = (ROOT / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text()
card_start = components.index("fun IncidentCard(")
card_end = components.index("/** Compact incident overview", card_start)
incident_card = components[card_start:card_end]
assert incident_card.count("StatusPill(") == 1, (
    "Incident cards must show exactly one status label."
)
assert "height(IntrinsicSize.Min)" in incident_card and "fillMaxHeight()" in incident_card, (
    "The status accent rail must span the complete incident card height."
)
assert "StatusPill(resolvedStatusLabel, incident.status)" in incident_card, (
    "Custom card status labels must use the same lifecycle color mapping."
)
assert "additionalActions()" in screen and "SectionHeading(\"Update dispatch progress\")" in screen, (
    "Dispatcher response actions must remain on the full review page after the compact list refactor."
)
assert 'Text(if (incident.status == IncidentStatus.PENDING) "Respond" else "Manage response team")' in screen

print("PASS: terminal incidents are excluded from the active dispatcher list and handled as closed history.")


# Dispatcher notification targets must remain reachable in the current bounded
# all-incidents snapshot, and terminal incidents must stay read-only.
dispatcher = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()
root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text()
api = (ROOT / "backend/src/routes/api.php").read_text()

closed_start = dispatcher.index("if (recentClosedIncidents.isNotEmpty() || normalizedSearchQuery.isNotBlank())")
closed_end = dispatcher.index('SectionHeading(\n                "Field units"', closed_start)
closed_history = dispatcher[closed_start:closed_end]
assert "items(recentClosedIncidents" in closed_history
assert "IncidentOverviewItem(" in closed_history, "Closed history must use the same compact review-first row."
assert "View assignment history" not in closed_history
for forbidden in ("vm.advanceIncident(", "assignmentCandidate =", "releaseCandidate =", "onOpenChat("):
    assert forbidden not in closed_history, (
        f"Closed incident history must remain read-only; found active action: {forbidden}"
    )

assert '"Opened from alert"' not in dispatcher, (
    "Notification focus must not insert a duplicate incident card above the queues."
)
assert "rememberLazyListState()" in dispatcher
assert "queueListState.animateScrollToItem(targetIndex)" in dispatcher
assert "private fun dispatcherQueueItemIndex(" in dispatcher
assert dispatcher.count("selected = focusedIncidentId == incident.id") == 3, (
    "A notification target must highlight its existing row in pending, active, or closed history."
)
assert "LaunchedEffect(focusedIncidentId)" in dispatcher, (
    "Notification focus must clear a prior queue search so the target remains visible."
)
assert "recent + focusedClosedIncident" in dispatcher, (
    "An older closed notification target must be included even when it is outside the latest-five preview."
)
assert "vm.refresh(); openIncident(incidentId)" in root

route_start = api.index("Route::get('/incidents',")
route_end = api.index("Route::get('/units',", route_start)
dispatcher_route = api[route_start:route_end]
assert "$onlyRoles($request, ['dispatcher'])" in dispatcher_route
assert "Incident::orderByDesc('created_at')->orderByDesc('id')->limit($limit)->get()" in dispatcher_route
assert "whereIn('status'" not in dispatcher_route and "where('status'" not in dispatcher_route
assert "Latest 5 by request date" in dispatcher

print("PASS: dispatcher notification targets, closed history, and read-only terminal state are contract-checked.")

overview_start = components.index("fun IncidentOverviewItem(")
overview_end = components.index("/** Compact, selectable row", overview_start)
overview = components[overview_start:overview_end]
assert "Icons.Outlined.MedicalServices" in overview and "Icons.Outlined.LocalFireDepartment" in overview
assert "Text(location" in overview and "supportingText" in overview

assert "selected: Boolean = false" in overview
assert "if (selected) MaterialTheme.colorScheme.secondaryContainer" in overview

