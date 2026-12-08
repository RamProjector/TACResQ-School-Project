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
    "responder role and duty status are visible": "unit.role.label" in assignment and "unit.dutyStatus?.label" in assignment,
    "responder connection and last presence are visible": "unit.isOnline" in assignment and "unit.lastSeenAt" in assignment,
    "responder contact number is visible when provided": "unit.phone" in assignment and "Not provided" in assignment,
    "team selection remains bounded by available slots": "selectedUnitIds.size < maxTeamSelection" in assignment
        and "selectedUnitIds.size <= maxTeamSelection" in assignment,
    "assignment stays disabled until fresh data and a selection exist": "!busy && assignmentDataFresh && selectedUnitIds.isNotEmpty()" in assignment,
    "assignment still calls the existing view-model repository workflow": "vm.assign(candidate, ids)" in screen,
    "stale availability can be refreshed from the assignment page": '"Refresh availability"' in assignment and "onRefresh = vm::refresh" in screen,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} dispatcher assignment contract check(s) failed")
print(f"Dispatcher assignment source contract OK: {len(checks)} checks.")
