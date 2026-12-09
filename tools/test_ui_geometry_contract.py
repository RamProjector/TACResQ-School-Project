#!/usr/bin/env python3
"""Keep TACResQ card geometry and outline treatment aligned with the auth reference."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    return (ROOT / path).read_text()

theme = read("app/src/main/java/com/tacresq/app/ui/theme/Theme.kt")
auth = read("app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt")
requester = read("app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt")
responder = read("app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt")
components = read("app/src/main/java/com/tacresq/app/ui/common/Components.kt")
notifications = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt")
dispatcher = read("app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt")
gps_map = read("app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt")
chat = read("app/src/main/java/com/tacresq/app/ui/chat/IncidentChatScreen.kt")
devices = read("app/src/main/java/com/tacresq/app/ui/MyDevicesPanel.kt")
app_root = read("app/src/main/java/com/tacresq/app/ui/AppRoot.kt")

# Authentication remains the geometry reference: 28dp cards, 14dp controls,
# one-pixel quiet outline. The shared theme owns those values.
assert "val TACResQCardShape = RoundedCornerShape(28.dp)" in theme
assert "val TACResQControlShape = RoundedCornerShape(14.dp)" in theme
assert "BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f))" in theme
assert "large = TACResQCardShape" in theme
assert "AuthControlShape = TACResQControlShape" in auth
assert "AuthCardShape = TACResQCardShape" in auth
assert "shape = AuthCardShape" in auth

# All incident and history cards use the large shared radius. Compact icon
# tiles and controls intentionally retain the 14dp medium radius.
assert "shape = MaterialTheme.shapes.large" in requester
assert "shape = MaterialTheme.shapes.large" in components
assert "shape = MaterialTheme.shapes.large" in responder
assert "shape = MaterialTheme.shapes.large" in notifications
assert "border = tacResQCardStroke()" in requester
assert "outlineVariant.copy(alpha = 0.72f)" in components
assert "outlineVariant.copy(alpha = 0.72f)" in responder
assert "outlineVariant.copy(alpha = 0.72f)" in notifications

# Standard cards are flat; only the auth hero and floating map overlays keep
# deliberate elevation. Selected/error states may use semantic accent strokes.
assert "CardDefaults.cardElevation(defaultElevation = 0.dp)" in requester
assert "CardDefaults.cardElevation(defaultElevation = 0.dp)" in components
assert "CardDefaults.cardElevation(defaultElevation = 0.dp)" in notifications

# Remaining role destinations and supporting pages must follow the same card
# contract rather than silently falling back to Material defaults.
for source in (dispatcher, gps_map, chat, devices, app_root):
    assert "shape = MaterialTheme.shapes.large" in source
    assert "outlineVariant.copy(alpha = 0.72f)" in source
    assert "CardDefaults.cardElevation(defaultElevation = 0.dp)" in source or "cardElevation(defaultElevation = 0.dp)" in source

# Dispatcher incident/unit/history/attachment cards must not use the compact
# medium radius reserved for controls and icon tiles.
assert "shape = MaterialTheme.shapes.medium" not in dispatcher
assert "shape = MaterialTheme.shapes.medium" not in gps_map
assert "shape = MaterialTheme.shapes.large" in devices
assert "shape = MaterialTheme.shapes.large" in app_root
