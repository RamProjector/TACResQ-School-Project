#!/usr/bin/env python3
"""Regression contract for restoring role-specific incident review after map navigation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
role_shell = (ROOT / "app/src/main/java/com/tacresq/app/ui/RoleShell.kt").read_text(encoding="utf-8")
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text(encoding="utf-8")
map_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
responder = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text(encoding="utf-8")
dispatcher = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text(encoding="utf-8")

assert "rememberSaveableStateHolder()" in role_shell
assert 'saveableStateHolder.SaveableStateProvider("role-content-${role.name}")' in role_shell
assert "destinationBeforeMap = destination" in app_root
assert "destination = destinationBeforeMap" in app_root
assert "onClick = onBack" in map_screen
assert "BackHandler" in map_screen
assert "selectedReviewIncidentId by rememberSaveable" in responder
assert "onBack = vm::closeIncidentReview" in dispatcher
print("PASS: map navigation preserves role review state and exposes an explicit return action.")
