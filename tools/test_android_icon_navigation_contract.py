from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text(encoding="utf-8")
profile = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text(encoding="utf-8")
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text(encoding="utf-8")
map_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt").read_text(encoding="utf-8")
devices = (ROOT / "app/src/main/java/com/tacresq/app/ui/MyDevicesPanel.kt").read_text(encoding="utf-8")
notifications = (ROOT / "app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt").read_text(encoding="utf-8")
dispatcher = (ROOT / "app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text(encoding="utf-8")
components = (ROOT / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text(encoding="utf-8")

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

# Incident map actions retain clear labels and add matching vector cues.
map_focus = map_screen.split("private fun IncidentMapFocusButton(", 1)[1].split("@Composable", 1)[0]
map_navigation = map_screen.split("private fun IncidentMapNavigateButton(", 1)[1].split("@Composable", 1)[0]
assert "Icons.Filled.LocationOn" in map_focus
assert 'Text("Show on map")' in map_focus
assert "Icons.Filled.Map" in map_navigation
assert 'Text(if (needsConfirmation) "Review location" else "Open Google Maps")' in map_navigation

# Notification destinations distinguish conversation and incident navigation
# visually while preserving the full action labels.
notification_navigation = notifications.split("if (incidentId != null) TextButton(", 1)[1].split("if (canAcknowledge)", 1)[0]
assert "Icons.Filled.ChatBubbleOutline" in notification_navigation
assert "Icons.Filled.LocationOn" in notification_navigation
assert 'Text(if (eventType == "incident_message") "Open conversation" else "Open incident")' in notification_navigation

# Shared incident detail actions use consistent vector cues in both adaptive
# layouts while keeping their explicit action labels.
assert "Icons.Outlined.Place" in components
assert "Icons.Outlined.Edit" in components
assert "Icons.Outlined.Cancel" in components
assert components.count('Icon(Icons.Outlined.ChatBubbleOutline') == 2
assert components.count('Text("Open conversation")') == 2
location_action = components.split("if (onOpenMap != null && incidentHasValidCoordinates)", 1)[1].split("if (onEditRequest != null)", 1)[0]
assert "Icon(Icons.Outlined.Place" in location_action
assert 'Text("View location on map")' in location_action
status_refresh_action = components.split("if (onRefreshStatus != null)", 1)[1].split("HistoryDetailField(", 1)[0]
assert "Icons.Filled.Refresh" in status_refresh_action
assert 'Text("Refresh status")' in status_refresh_action

# Device history and revocation controls keep their labels with action-specific icons.
device_history_action = devices.split('TextButton(onClick = { loadHistory(device) })', 1)[1].split('if (device.trustStatus != "revoked")', 1)[0]
assert "Icons.Filled.History" in device_history_action
assert 'Text("View history")' in device_history_action
device_revoke_action = devices.split('if (device.trustStatus != "revoked")', 1)[1].split('if (device.revokedAt != null)', 1)[0]
assert "Icons.Filled.Block" in device_revoke_action
assert 'Text("Revoke")' in device_revoke_action
device_retry_action = devices.split('TextButton(onClick = { historyDevice?.let { loadHistory(it) } })', 1)[1].split('} else if (history.isEmpty())', 1)[0]
assert "Icons.Filled.Refresh" in device_retry_action
assert 'Text("Retry history")' in device_retry_action

privacy_action = profile.split('onClick = { showPrivacyPolicyDialog = true }', 1)[1].split('Column(', 1)[0]
assert "Icons.Outlined.PrivacyTip" in privacy_action
assert 'Text("View full privacy notice")' in privacy_action

# The inbox exposes one refresh operation; the error card points users to it
# instead of duplicating the same action with a second retry button.
assert notifications.count("onClick = vm::refresh") == 1
assert "Icons.Filled.Refresh" in notifications
assert 'Text("Try again")' not in notifications

# Dispatcher assignment navigation keeps its label and adds a back vector.
assignment_footer = dispatcher.split("Text(\"Assignments are checked again", 1)[1].split("@Composable", 1)[0]
assert "Icon(Icons.Filled.ArrowBack, contentDescription = null" in assignment_footer
assert 'Text("Back")' in assignment_footer

# Requester location-step back navigation keeps its label and adds a vector.
requester_location_step = requester.split('OutlinedButton(onClick = { requestStep = 1 }', 1)[1].split("Button(", 1)[0]
assert "Icons.AutoMirrored.Filled.ArrowBack" in requester_location_step
assert 'Text("Back")' in requester_location_step

# Settings recovery and the profile operation guide use recognizable icons.
assert map_screen.count('Text("Open settings")') == 2
assert map_screen.count("Icons.Filled.Settings") == 2
assert 'Icons.Outlined.HelpOutline' in profile
assert 'Text("Open emergency operation guide")' in profile

# SOS review keeps clear text labels for safety-critical actions, but uses a
# semantic remove icon for each selected evidence attachment.
review_start = requester.index('Text("Review your SOS"')
review_end = requester.index("// Show one primary operation message.", review_start)
sos_review = requester[review_start:review_end]
assert 'Text("Edit location")' in sos_review
assert 'contentDescription = "Remove ${uri.lastPathSegment ?: "selected evidence"}"' in sos_review
assert 'Text("Send SOS", fontWeight = FontWeight.Bold)' in sos_review

# Shared dismissible banners use a single accessible close icon instead of a
# text redirect-style control.
banner = components.split("fun Banner(", 1)[1].split("@Composable", 1)[0]
assert "IconButton(" in banner
assert 'contentDescription = "Dismiss message"' in banner
assert 'Text("Dismiss")' not in banner

# Chat error actions use accessible refresh/dismiss icons instead of generic text links.
chat = (ROOT / "app/src/main/java/com/tacresq/app/ui/chat/IncidentChatScreen.kt").read_text(encoding="utf-8")
chat_error_actions = chat.split("state.error?.let { message ->", 1)[1].split("if (state.loading && state.items.isEmpty())", 1)[0]
assert 'contentDescription = "Retry loading conversation"' in chat_error_actions
assert 'contentDescription = "Dismiss conversation error"' in chat_error_actions
assert "TextButton(onClick = { vm.refresh(incidentId) })" not in chat_error_actions
assert "TextButton(onClick = vm::dismissError)" not in chat_error_actions

# Responder recovery remains clearly labelled, with a matching refresh vector.
responder = (ROOT / "app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text(encoding="utf-8")
responder_retry = responder.split('Text("Claimable requests unavailable")', 1)[1].split("if (state.dutyStatus == DutyStatus.AVAILABLE && state.claimableIncidents.isNotEmpty())", 1)[0]
assert "Icons.Filled.Refresh" in responder_retry
assert 'Text("Retry")' in responder_retry

print("Android icon/navigation contract OK: semantic vector controls, accessible back navigation, and deduplicated refresh.")
