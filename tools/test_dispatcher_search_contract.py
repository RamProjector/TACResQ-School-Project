#!/usr/bin/env python3
"""Source-contract checks for dispatcher-wide search and result visibility."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()

checks = {
    "search input is available in the dispatch queue": 'label = { Text("Search incidents and field units") }' in screen,
    "incident search covers public reference and requester/report details": all(token in screen for token in (
        "incident.publicNumberLabel", "incident.incidentReference", "incident.requesterName",
        "incident.requesterPhone", "incident.description", "incident.locationNotes",
    )),
    "field-unit search covers name, role, phone, and duty status": all(token in screen for token in (
        "unit.name", "unit.role.label", "unit.phone", "unit.dutyStatus?.label",
    )),
    "pending and active queues use the same search result set": "val matchingIncidents = state.incidents.filter" in screen
        and "val pending = matchingIncidents" in screen
        and "val activeIncidents = matchingIncidents" in screen,
    "search can find closed incidents outside the default latest-five view": ".let { if (normalizedSearchQuery.isBlank()) it.take(5) else it }" in screen,
    "field-unit list is filtered without changing assignment eligibility": "val filteredUnits = state.units.filter" in screen
        and "items(filteredUnits.sortedBy" in screen
        and "val availableUnits = if (state.assignmentDataFresh)" in screen,
    "search-specific empty state takes precedence over stale-sync messaging": (
        lambda pending_empty: pending_empty.index('normalizedSearchQuery.isNotBlank() -> "No matching pending incidents."')
        < pending_empty.index("state.syncError != null ->")
    )(screen.split("else if (pending.isEmpty())", 1)[1].split("\\n        }", 1)[0]),
    "clear-search control is available": 'contentDescription = "Clear search"' in screen,
    "empty results are explained in each list": all(token in screen for token in (
        "No matching pending incidents.", "No matching active incidents.",
        "No matching closed incidents.", "No matching field units.",
    )),
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} dispatcher search contract check(s) failed")
print(f"Dispatcher search source contract OK: {len(checks)} checks.")
