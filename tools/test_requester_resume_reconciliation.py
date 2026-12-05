from pathlib import Path

source = Path("app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
workflow = Path(".github/workflows/ci.yml").read_text()

# Returning to the requester screen must reconcile both durable uncertain-SOS
# state and server-confirmed incident status.
assert "DisposableEffect(lifecycleOwner, vm, user.id)" in source
resume_effect = source.split("DisposableEffect(lifecycleOwner, vm, user.id)", 1)[1]
resume = resume_effect.split("val observer = LifecycleEventObserver", 1)[1].split(
    "lifecycleOwner.lifecycle.addObserver(observer)", 1
)[0]
assert "Lifecycle.Event.ON_RESUME" in resume
assert "vm.refreshPendingSos()" in resume
assert "vm.refresh()" in resume
assert "vm.retryPendingSos()" not in resume
assert "repo.retryPendingIncident()" not in resume

# An overlapping refresh must result in one trailing authoritative read rather
# than silently dropping the resume/manual refresh request.
refresh = source.split("    fun refresh() {", 1)[1].split(
    "    /** Called only after the user activates", 1
)[0]
assert "refreshRequested = true" in refresh
assert "if (refreshRequested)" in refresh
assert "refreshRequested = false" in refresh
assert "refresh()" in refresh.split("finally", 1)[1]

# Pending-SOS verification uses the same coalescing rule. It checks only the
# existing owner-bound envelope; it never sends or retries it automatically.
pending = source.split("    fun refreshPendingSos() {", 1)[1].split(
    "    fun retryPendingSos()", 1
)[0]
assert "pendingSosCheckRequested = true" in pending
assert "if (pendingSosCheckRequested)" in pending
assert "pendingSosCheckRequested = false" in pending
assert "refreshPendingSos()" in pending.split("finally", 1)[1]
assert "repo.hasPendingIncident()" in pending
assert "repo.retryPendingIncident()" not in pending

# CI must execute this contract alongside the existing SOS verification checks.
assert "python3 tools/test_requester_resume_reconciliation.py" in workflow

print("PASS: requester resume reconciles pending SOS and live status without auto-retry; overlapping reads coalesce safely.")
