from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text(encoding="utf-8")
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

print("Android icon/navigation contract OK: semantic vector controls and deduplicated device refresh.")
