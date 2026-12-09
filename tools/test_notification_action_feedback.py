from pathlib import Path
import re

source = Path(
    "app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt"
).read_text(encoding="utf-8")

start = source.index("state.actionError?.let")
end = source.index("state.error?.let", start)
action_error = source[start:end]

assert "Banner(" in action_error, "Transient notification action errors should use the shared feedback banner."
assert "Card(" not in action_error, "Transient action feedback should not be presented as persistent content."
assert "isError = true" in action_error, "Action failure must retain error styling."
assert "vm::dismissActionError" in action_error, "Action feedback must remain dismissible."

# A failed inbox load is persistent screen state. Keep the error card explicit,
# but direct users to the single shared Refresh control rather than duplicating it.
load_error = source[end:source.index("if (state.loading", end)]
assert "Card(" in load_error, "Persistent notification loading failure should remain a content state."
assert "Try again using Refresh above." in load_error, "Persistent notification loading failure must clearly direct users to the shared retry action."
assert "Button(onClick = vm::refresh" not in load_error, "Persistent error content must not duplicate the shared refresh action."
refresh_controls = re.findall(r"(?:OutlinedButton|FilledTonalButton)\(\s*onClick\s*=\s*vm::refresh", source)
assert len(refresh_controls) == 1, (
    "The inbox must retain exactly one shared OutlinedButton refresh action in its controls."
)

print("Notification action feedback hierarchy contract passed.")
