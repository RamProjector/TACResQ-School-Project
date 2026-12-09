from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text(encoding="utf-8")
profile = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text(encoding="utf-8")
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text(encoding="utf-8")
map_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
devices = (ROOT / "app/src/main/java/com/tacresq/app/ui/MyDevicesPanel.kt").read_text(encoding="utf-8")

# Profile destination cards use a real vector icon instead of a text glyph,
# while retaining a spoken destination description for screen readers.
assert 'Icons.AutoMirrored.Filled.ArrowForward' in app_root
assert 'contentDescription = "Open $title"' in app_root
assert 'Text("›"' not in app_root

# Map navigation and selection-dismissal controls are icon buttons with
# explicit semantics; no ambiguous text-only redirect remains in the sheet.
assert 'contentDescription = "Return to previous screen"' in map_screen
assert 'contentDescription = "Clear selected map location"' in map_screen
assert 'contentDescription = "Dismiss location choices"' in map_screen
assert 'onClick = handleMapBack' in map_screen
assert 'TextButton(\n                            onClick = handleMapBack' not in map_screen

# The device inventory exposes one refresh action, not an error retry plus a
# second refresh button that perform the same operation.
assert 'Text("Retry device inventory")' not in devices
assert devices.count('Text("Refresh devices")') == 1
assert 'Icons.Default.Refresh' in devices

# Narrow-window profile and incident-detail destinations use accessible back
# icons rather than text-only navigation links.
assert 'contentDescription = "Back to Profile"' in profile
assert 'contentDescription = "Back to incident list"' in app_root

# SOS review keeps clear text labels for safety-critical actions, but uses a
# semantic remove icon for each selected evidence attachment.
review_start = requester.index('Text("Review your SOS"')
review_end = requester.index("// Show one primary operation message.", review_start)
sos_review = requester[review_start:review_end]
assert 'Text("Edit location")' in sos_review
assert 'contentDescription = "Remove ${uri.lastPathSegment ?: "selected evidence"}"' in sos_review
assert 'Text("Send SOS", fontWeight = FontWeight.Bold)' in sos_review

print("Android icon/navigation contract OK: semantic vector controls, accessible back navigation, and deduplicated refresh.")
