from pathlib import Path

source = Path("app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text()

# When claimable requests fail to load, the error card's Retry button calls
# the same full refresh operation. Do not render a second full-width action.
assert "if (state.dutyStatus != DutyStatus.AVAILABLE || state.claimableError == null)" in source
assert "OutlinedButton(\n                    onClick = vm::refresh," in source

retry_start = source.index('Text("Claimable requests unavailable"')
retry_end = source.index('if (state.dutyStatus == DutyStatus.AVAILABLE && state.claimableIncidents.isNotEmpty())', retry_start)
retry_card = source[retry_start:retry_end]
assert "TextButton(onClick = vm::refresh" in retry_card

# Keep the retry available only in the existing eligible role state; this is
# a presentation-only deduplication and does not change refresh behavior.
assert "state.dutyStatus == DutyStatus.AVAILABLE && state.claimableError != null" in source
assert "enabled = !state.refreshing && !state.loading" in source

print("Responder refresh action deduplication contract passed.")
