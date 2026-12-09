#!/usr/bin/env python3
"""Source-level regression contract for the requester Requests destination."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP_ROOT = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text()
COMMON = (ROOT / "app/src/main/java/com/tacresq/app/ui/common/Components.kt").read_text()
REQUESTER = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()

checks = {
    "request history avoids duplicate page titles while retaining notification access": all(
        token in APP_ROOT for token in (
            'ScreenHeader(title = "", subtitle = "", onOpenNotifications = onOpenNotifications)',
            'AdaptivePaneHeader(',
        )
    ) and 'if (title.isNotBlank())' in COMMON and 'if (onOpenNotifications != null)' in COMMON,
    "requester history header uses request-specific wording": all(
        token in APP_ROOT for token in (
            'eyebrow = if (role == Role.REQUESTER) "REQUEST HISTORY" else "INCIDENT HISTORY"',
            'countLabel = if (role == Role.REQUESTER) "request" else "incident"',
            'if (count == 1) countLabel else "${countLabel}s"',
        )
    ),
    "request history remains an adaptive list-detail destination": (
        "IncidentHistoryAdaptiveScaffold(" in APP_ROOT
        and "NavigableListDetailPaneScaffold(" in APP_ROOT
        and "onIncidentSelectionConsumed" in APP_ROOT
    ),
    "requesters can search by type, reference, description, and location": all(
        token in APP_ROOT for token in (
            'label = { Text("Search requests") }',
            "incident.type.label",
            "incident.publicNumberLabel",
            "incident.description.orEmpty()",
            "incident.locationNotes.orEmpty()",
            "incidentLocationText(incident)",
        )
    ),
    "request search exposes an accessible 48dp clear control when text is entered": all(
        token in APP_ROOT for token in (
            'trailingIcon = {',
            'onClick = { historyQuery = "" }',
            'modifier = Modifier.size(48.dp)',
            'contentDescription = "Clear request search"',
        )
    ),
    "adaptive request pane titles expose heading semantics": all(
        token in APP_ROOT for token in (
            "import androidx.compose.ui.semantics.heading",
            "import androidx.compose.ui.semantics.semantics",
            "modifier = Modifier.semantics { heading() }",
        )
    ),
    "requesters can filter all, active, and completed requests": all(
        token in APP_ROOT for token in (
            '"all" to "All (${sortedIncidents.size})"',
            '"active" to "Active ($activeCount)"',
            '"completed" to "Completed ($completedCount)"',
            "incident.status.isActive",
            "!incident.status.isActive",
        )
    ),
    "empty search results can reset search and status filters": all(
        token in APP_ROOT for token in (
            '"No matching requests"',
            '"Clear search and filters"',
            'historyQuery = ""',
            'historyFilter = "all"',
        )
    ),
    "filtered request count is visible when narrowing the list": all(
        token in APP_ROOT for token in (
            '"Showing ',
            'filteredIncidents.size',
            '"Active ($activeCount)"',
            '"Completed ($completedCount)"',
        )
    ),
    "opening a request detail dismisses the search keyboard": all(
        token in APP_ROOT for token in (
            "import androidx.compose.ui.platform.LocalSoftwareKeyboardController",
            "val keyboardController = LocalSoftwareKeyboardController.current",
            "keyboardController?.hide()",
            "import androidx.compose.ui.platform.LocalFocusManager",
            "val focusManager = LocalFocusManager.current",
            "focusManager.clearFocus()",
        )
    ),
    "search and filters operate on stable incident IDs": "items(filteredIncidents, key = { it.id })" in APP_ROOT,
    "requester list and detail keep local sequence separate from public reference": all(
        token in APP_ROOT for token in (
            "requesterSequenceNumber(incident.id, incidents)",
            "requesterSequenceNumber(detailIncident.id, incidents)",
        )
    ) and '"Your request #$sequence"' in COMMON and '"Your request #$requesterSequence"' in COMMON and "incident.publicNumberLabel" in COMMON,
    "requester detail uses a flat hierarchy with clear request identity and location": all(
        token in COMMON for token in (
            '"Your request #$requesterSequence"',
            '"STATUS NOT CONFIRMED"',
            '"SUBMITTED"',
            '"LOCATION"',
            'RequesterLocationDetails(incident)',
            '"LANDMARK / ACCESS NOTES"',
            '"Device GPS location"',
            '"Map pin selected"',
            '"Location pin needs verification"',
            'hasValidIncidentLocationPin(incident)',
            'java.time.Instant.parse(it)',
            '"gps" -> incident.accuracyM == null ||',
            'incident.accuracyM.let { it.isFinite() && it in 0f..100000f }',
            'incidentLocationText(incident)',
            '"EMERGENCY DETAILS"',
            'FilledTonalButton(',
        )
    ),
    "selected requester detail handles a request missing from refreshed history with request-specific recovery": all(
        token in APP_ROOT for token in (
            '"Request no longer available"',
            '"This request is no longer present in your latest request list.',
            '"Refresh requests"',
            '"Return to requests"',
            'navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)',
            '"Incident not in the current list"',
            '"Refresh list"',
        )
    ),
    "selected request remains recoverable when hidden by active filters": all(
        token in APP_ROOT for token in (
            '"Hidden by current filters"',
            '"Show request in list"',
            "filteredIncidents.none { it.id == detailIncident.id }",
            'historyQuery = ""',
            'historyFilter = "all"',
        )
    ),
    "detail status warning provides a direct refresh action without duplicate warning cards": all(
        token in APP_ROOT for token in (
            "statusWarning = historyStatusMessage",
            "onRefreshStatus = onRefresh",
        )
    ) and all(
        token in COMMON for token in (
            '"STATUS NOT CONFIRMED"',
            '"Refresh status"',
            "onRefreshStatus: (() -> Unit)? = null",
        )
    ),
    "opening a request location returns to the page it came from": all(
        token in APP_ROOT for token in (
            "val openMapIncident: (Long) -> Unit = { incidentId ->",
            "navigate(ActivityRoute(AppDestination.MAP, selectedIncidentId = incidentId))",
            "onBack = goBack",
        )
    ),
    "requester can open a verified request pin in the existing map destination": all(
        token in APP_ROOT for token in (
            "onOpenMapIncident = openMapIncident",
            "detailIncident.latitude?.isFinite() == true",
            "detailIncident.longitude?.isFinite() == true",
        )
    ) and '"View location on map"' in COMMON,
    "requester location detail separates pin quality, GPS metadata, and access notes": all(
        token in COMMON for token in (
            '"GPS accuracy not provided"',
            '"Capture time unavailable"',
            'it in 0f..100000f',
            'runCatching { java.time.Instant.parse(it) }.isSuccess',
            '"Selected manually on the map"',
            '"LANDMARK / ACCESS NOTES"',
            'incident.locationNotes',
            'incident.latitude?.let { it in -90.0..90.0 } == true',
            'incident.longitude?.let { it in -180.0..180.0 } == true',
        )
    ),
    "GPS accuracy may be absent but malformed reported accuracy is rejected": all(
        token in COMMON for token in (
            '"gps" -> incident.accuracyM == null ||',
            'incident.accuracyM.let { it.isFinite() && it in 0f..100000f }',
        )
    ),
    "requester history does not offer map navigation without valid coordinates or duplicate access notes": all(
        token in COMMON for token in (
            "onOpenMap != null && incidentHasValidCoordinates",
            "it.isNotEmpty() && hasValidCoordinates",
        )
    ),
    "requester list previews emergency details without replacing the full detail view": all(
        token in COMMON for token in (
            'if (requesterSequence != null)',
            'maxLines = 2',
            'overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis',
        )
    ),
    "requester detail header avoids repeating the public reference": all(
        token in APP_ROOT for token in (
            'eyebrow = if (role == Role.REQUESTER) "YOUR REQUEST"',
            'title = if (role == Role.REQUESTER) "Request details"',
        )
    ),
    "history ordering is deterministic when submission timestamps tie": all(
        token in APP_ROOT for token in (
            "compareByDescending<Incident> { it.createdAt.orEmpty() }",
            ".thenByDescending { it.id }",
        )
    ),
    "conversation action opens the selected incident conversation": "onClick = onOpenConversation" in COMMON and "onOpenChat(detailIncident.id)" in APP_ROOT,
    "pending edit and cancellation reject stale or non-pending incident snapshots before calling the API": all(
        token in REQUESTER for token in (
            "val current = _state.value",
            "val latest = current.incidents.firstOrNull { it.id == incident.id }",
            "val latest = current.incidents.firstOrNull { it.id == id }",
            "This request is no longer confirmed as pending. Refresh its status before editing.",
            "This request is no longer confirmed as pending. Refresh its status before cancelling.",
            "latest?.status != IncidentStatus.PENDING",
            "refresh()",
        )
    ),
    "home cancellation confirmation disables repeat taps while a mutation is active": all(
        token in REQUESTER for token in (
            'title = { Text("Cancel emergency request?") }',
            "enabled = !state.sending && requesterActionsEnabled",
            'Text("Confirm cancellation")',
        )
    ),
    "pending requester cancellation is guarded by live status and confirmation": all(
        token in APP_ROOT for token in (
            "requesterActionsEnabled = vmState.hasCurrentIncidentStatus",
            "onCancelRequesterRequest = vm::cancelPendingIncident",
            "detailIncident.status == com.tacresq.app.data.model.IncidentStatus.PENDING",
            'AlertDialog(',
            '"Cancel this request?"',
            "requesterSending",
        )
    ) and all(
        token in COMMON for token in (
            "onCancelRequest: (() -> Unit)? = null",
            "cancelEnabled: Boolean = false",
            '"Cancel pending request"',
        )
    ),
    "pending request can open the existing requester editor from Requests": all(
        token in APP_ROOT for token in (
            "onEditRequesterRequest = openRequesterEdit",
            "requestedEditIncidentId = requestedEditIncidentId",
            "onRequesterEditOpened = clearRequesterEdit",
            "detailIncident.status == com.tacresq.app.data.model.IncidentStatus.PENDING",
        )
    ) and all(
        token in COMMON for token in (
            '"Edit pending request"',
            "onEditRequest: (() -> Unit)? = null",
            "editEnabled: Boolean = false",
        )
    ) and all(
        token in REQUESTER for token in (
            "requestedEditIncidentId: Long? = null",
            "vm.loadIncidentMediaForEdit(editing.id)",
            "incidentToEdit = editing",
            "onRequesterEditOpened()",
        )
    ),
    "queued status refresh coalesces follow-up reads and pauses requester mutations": (
        "if (refreshJob?.isActive == true)" in REQUESTER
        and "refreshRequested = true" in REQUESTER
        and "if (refreshRequested)" in REQUESTER
        and "refreshRequested = false" in REQUESTER
        and "it.copy(refreshInProgress = true)" in REQUESTER
        and "requesterActionsEnabled = canUseCurrentRequesterActions" in REQUESTER
        and "enabled = requesterActionsEnabled && editingStillPending" in REQUESTER
        and "enabled = requesterActionsEnabled && !state.sending" in REQUESTER
        and "requesterActionsEnabled = vmState.hasCurrentIncidentStatus &&" in APP_ROOT
        and "!vmState.refreshInProgress && !vmState.isShowingCachedIncidentStatuses" in APP_ROOT
    ),
    "request detail edit and cancellation remain disabled while status is unconfirmed or no longer pending": all(
        token in APP_ROOT for token in (
            "editEnabled = requesterActionsEnabled && !requesterSending",
            "cancelEnabled = requesterActionsEnabled && !requesterSending",
            "onEditRequesterRequest = openRequesterEdit",
            "onCancelRequesterRequest = vm::cancelPendingIncident",
        )
    ) and all(
        token in REQUESTER for token in (
            "latest?.status != IncidentStatus.PENDING",
            "requesterActionsEnabled && editingStillPending",
            "incidentToCancel?.let { id -> state.incidents.any { it.id == id && it.status == IncidentStatus.PENDING } } == true",
        )
    ),
    "request edit modal uses a structured Material 3 hierarchy with bounded scrolling": all(
        token in REQUESTER for token in (
            'title = { Text("Edit " + requesterRequestLabel(editing.id, state.incidents)) }',
            'val editingStillPending = state.incidents.any {',
            '"Before assignment, your first correction is immediate. Further changes wait 60 seconds and require review."',
            '"Correct map pin"',
            'SectionHeading("Photos and videos")',
            '"Attachment changes save immediately. Add, replace, or remove up to five files while this request is pending and unassigned."',
            'MaterialTheme.colorScheme.onSurfaceVariant',
            'heightIn(max = 520.dp).verticalScroll(rememberScrollState())',
        )
    ),
    "request edit modal exposes field limits and preserves the one-pin correction flow": all(
        token in REQUESTER for token in (
            'supportingText = { Text("${editDescription.length}/2000") }',
            'supportingText = { Text("${editLocationNotes.length}/500") }',
            '"Correct map pin"',
            'showEditMapPicker = true',
            'editLatitude',
            'editLongitude',
            'editAccuracyM',
            'editLocationRecordedAt',
        )
    ),
    "request edit attachments use accessible actions and retain upload and cooldown guards": all(
        token in REQUESTER for token in (
            'enabled = requesterActionsEnabled && editingStillPending && !state.editMediaBusy && !state.editMediaLoading',
            'vm.removeIncidentMediaForEdit(editing.id, attachment.attachmentId)',
            'vm.loadIncidentMediaForEdit(editing.id)',
            'state.editMediaBusy',
            'requesterActionsEnabled && editingStillPending && !state.editMediaBusy && !state.editMediaLoading',
            'modifier = Modifier.heightIn(min = 48.dp)',
            'editCooldownSeconds == 0L || urgentLocationCorrection',
        )
    ),
    "request edit retains an explicit review before writing": all(
        token in REQUESTER for token in (
            'else "Review changes")',
            'confirmingEdit = true',
            'if (confirmingEdit && incidentToEdit != null)',
            'Text("Review your correction")',
            'Text("Confirm and save")',
            'editLocationSource, true,',
        )
    ),
    "Home shows a live server-timestamp-based edit cooldown": all(
        token in REQUESTER for token in (
            'LaunchedEffect(activeIncident?.id, activeIncident?.requesterLastEditedAt)',
            'activeEditLastAtMillis',
            'activeEditCooldownSeconds',
            '"Next edit available"',
            '"Editing available"',
            'activeEditCooldownSeconds / 60',
            'activeEditCooldownSeconds % 60',
        )
    )
}

failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} requester Requests screen check(s) failed")
print(f"Requester Requests screen source contract OK: {len(checks)} checks.")
