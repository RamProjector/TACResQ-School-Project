#!/usr/bin/env python3
"""Protect the dispatcher active-incident action hierarchy and safe progress gating."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()

active = screen.split('items(activeIncidents, key = { "active-" + it.id })', 1)[1].split(
    'if (recentClosedIncidents.isNotEmpty()', 1
)[0]

checks = {
    "review and location are secondary incident actions": 'Text("Incident actions"' in active
        and 'Text("Review")' in active and 'Text("Location")' in active,
    "progress controls are grouped under a clear heading": 'Text("Update dispatch progress"' in active,
    "a single next milestone receives primary button emphasis": "if (nextSteps.size == 1)" in active
        and "Button(" in active,
    "alternative milestones remain separate outlined choices": "else {\n                            OutlinedButton(" in active,
    "every progress action uses the existing view-model transition": active.count("vm.advanceIncident(incident, next)") == 2,
    "progress remains gated by fresh assignment data and busy state": active.count("!state.busy && state.assignmentDataFresh") >= 2,
    "only valid model next steps are rendered": "val nextSteps = incident.status.nextSteps()" in active
        and "if (nextSteps.isNotEmpty())" in active,
    "member names are de-duplicated in the team summary": "state.units.filter { it.id in teamIds.distinct() }" in active,
    "no per-member status pill is introduced": "StatusPill(memberStatus.status)" not in active
        and "memberStatus" not in active,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} dispatcher action hierarchy check(s) failed")
print(f"Dispatcher action hierarchy source contract OK: {len(checks)} checks.")
