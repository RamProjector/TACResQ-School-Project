from pathlib import Path

source = Path("app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text()

assert "if (state.syncError != null) item { SyncStatus(state.lastSyncedAtEpochMs, state.syncError) }" in source
assert "canChange = active.isEmpty() && !state.loading && !state.refreshing && state.syncError == null" in source
assert 'state.syncError != null -> "Could not verify assignments. Refresh before changing duty status."' in source

start = source.index("// A failed sync is already explained by SyncStatus")
end = source.index("items(active, key = { it.id })", start)
empty_state = source[start:end]
assert "shouldShowResponderClaimableEmptyState(" in empty_state
empty_state_gate = source.split("internal fun shouldShowResponderClaimableEmptyState(", 1)[1].split("data class ResponderUiState", 1)[0]
for required in ("dutyStatus == DutyStatus.AVAILABLE", "!loading", "claimableError == null", "claimableCount == 0", "activeCount == 0"):
    assert required in empty_state_gate, f"Claimable empty state must be guarded by {required}."
assert 'Text("Assignments unavailable")' not in empty_state
assert 'Text("Refresh before assuming there are no active calls.")' not in empty_state

sharing = source.split("private fun ResponderLocationSharingSection(", 1)[1].split("private fun ResponderRequestDetails(", 1)[0]
for required in (
    "val trackingMessage = state.trackingError.takeIf { sharing }",
    "trackingMessage != null || deliveryDelayed || deliveryTimestampInvalid",
    'trackingMessage != null && !state.trackingStarting -> "Needs attention"',
    'deliveryDelayed -> "Location delayed"',
    'deliveryTimestampInvalid -> "Check device time"',
    "ResponderLocationDeliveryFreshness.WAITING",
    'sharing -> "Updating"',
    'else -> "Off"',
    "GPS sharing reports your location; it does not confirm arrival",
    '"Last confirmed send " + time',
    "over 60 seconds",
    'Text("Stop location sharing")',
    "Location sharing becomes available after dispatch records the team as en route.",
):
    assert required in sharing, f"Location-sharing feedback missing: {required}"
assert "delay(15_000L)" in source
print("Responder sync feedback hierarchy contract passed.")
