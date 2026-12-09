#!/usr/bin/env python3
"""Protect the dispatcher assignment subpage, responder information, and review navigation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()

assignment = screen.split("private fun DispatcherAssignmentScreen(", 1)[1].split("@Composable\nprivate fun SummaryCard", 1)[0]
review = screen.split("fun IncidentReviewScreen(", 1)[1]

checks = {
    "assignment is a dedicated screen rather than an alert dialog": "DispatcherAssignmentScreen(" in screen
        and 'title = { Text("Build response team") }' not in screen,
    "assignment screen has an accessible back-arrow control": 'Icons.Filled.ArrowBack' in assignment
        and 'contentDescription = "Back to dispatch queue"' in assignment,
    "review page exposes a direct Respond action": 'Text(if (incident.status == IncidentStatus.PENDING) "Respond" else "Manage response team")' in review,
    "returning from assignment opened by review restores that review": "assignmentReturnToReviewId" in screen
        and "vm.openIncidentReview(reviewId)" in screen,
    "available roster is sourced from the fresh availability-filtered list": "availableUnits: List<User>" in assignment
        and "val availableUnits = if (state.assignmentDataFresh)" in screen,
    "responder role and duty status are visible": "member.role.label" in assignment and "member.dutyStatus?.label" in assignment,
    "responder connection and last presence are visible": "when (member.isOnline)" in assignment and "unit.lastSeenAt" in assignment
        and "it.isOnline == true" in screen,
    "responder contact number is visible when provided": "unit.phone" in assignment and "Not provided" in assignment,
    "team selection remains bounded by available slots": "selectedUnitIds.size < maxTeamSelection" in assignment
        and "selectedUnitIds.size <= maxTeamSelection" in assignment,
    "assignment stays disabled until fresh data and a selection exist": "!busy && assignmentDataFresh && selectedUnitIds.isNotEmpty()" in assignment,
    "assignment still calls the existing view-model repository workflow": "vm.assign(candidate, selectedUnitIds.toList())" in screen
        and "repo.assignIncident(currentIncident.id, userIds)" in screen,
    "stale availability can be refreshed from the assignment page": '"Refresh availability"' in assignment and "onRefresh = { vm.dismissMessages(); vm.refresh() }" in screen,
}
checks.update({
    "assignment remains open while the save is in progress": "onAssign = { vm.assign(candidate, selectedUnitIds.toList()) }" in screen
        and "assignmentCompletedIncidentId = updated.id" in screen,
    "assignment action stays anchored while the responder list scrolls": "Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())" in assignment
        and "Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp)" in assignment
        and 'Text(if (busy) "Saving…" else "Assign team · ${selectedUnitIds.size}")' in assignment,
    "assignment page only closes after confirmed success": "LaunchedEffect(state.assignmentCompletedIncidentId, assignmentCandidate?.id)" in screen
        and "completedId == assignmentCandidate?.id" in screen,
    "validation failures are surfaced instead of silently ignored": "One or more selected responders are no longer available" in screen
        and "error = state.error" in screen and "if (error != null) Banner(error, isError = true)" in assignment,
    "new assignment attempts clear stale completion state": "fun prepareAssignment()" in screen
        and screen.count("vm.prepareAssignment()") >= 1
        and "assignmentCompletedIncidentId = null" in screen,
    "responder roster can be searched by name role and phone": "matchesAssignmentResponderSearch(it, responderQuery)" in assignment
        and 'label = { Text("Search available responders") }' in assignment,
    "incident details are visible before dispatch": all(token in assignment for token in (
        'SectionHeading("Incident details"', "incident.type.label", "incident.requesterName",
        "incident.requesterPhone", "incident.locationNotes",
    )),
    "availability refresh shows progress instead of a false empty-roster message": "loading = state.loading" in screen
        and "if (loading)" in assignment and "Refreshing responder availability" in assignment,
    "current response-team members are shown before adding units": "currentTeam: List<User>" in assignment
        and 'SectionHeading("Already assigned"' in assignment and "member.phone" in assignment,
    "five-member cap includes members already assigned to pending incidents": "val existingTeamCount = currentIncident.assignedUserIds" in screen
        and "val existingTeamCount = currentAssignmentCandidate?.let" in screen
        and "candidate.status == IncidentStatus.PENDING) 0" not in screen,


})
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} dispatcher assignment contract check(s) failed")
print(f"Dispatcher assignment source contract OK: {len(checks)} checks.")
