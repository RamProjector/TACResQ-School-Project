#!/usr/bin/env python3
"""Static contract checks for the Android in-app notification inbox."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


models = read("app/src/main/java/com/tacresq/app/data/model/Models.kt")
for required in (
    "data class UserNotification(",
    '@SerializedName("incident_id") val incidentId: Long?',
    '@SerializedName("event_type") val eventType: String',
    '@SerializedName("created_at") val createdAt: String?',
    '@SerializedName("read_at") val readAt: String?',
):
    assert required in models, f"Notification model missing field contract: {required}"

api = read("app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt")
for required in (
    "TacApi, TacNotificationApi",
    'rest/v1/rpc/api_my_notifications',
    'rest/v1/rpc/api_my_unread_notifications_page',
    'rest/v1/rpc/api_my_notification',
    'rest/v1/rpc/api_mark_notification_read',
    "NotificationsLimitRpc(limit)",
    "UnreadNotificationsPageRpc(limit, beforeCreatedAt, beforeId)",
    "rpc.myUnreadNotificationsPage(",
    "UnreadNotificationsPageRpc(limit, beforeCreatedAt, beforeId)",
    "NotificationByIdRpc(notificationId)",
    "rpc.myNotification(NotificationByIdRpc(notificationId))",
    "MarkNotificationReadRpc(notificationId)",
    "limit in 1..100",
):
    assert required in api, f"Supabase notification RPC contract missing: {required}"

notification_contract = read("app/src/main/java/com/tacresq/app/data/repo/NotificationRepository.kt")
for required in (
    "suspend fun myNotifications(limit: Int = 50)",
    "suspend fun myNotification(notificationId: Long)",
    "suspend fun markNotificationRead(notificationId: Long)",
):
    assert required in notification_contract, f"Notification interface contract missing: {required}"

repository = read("app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt")
for required in (
    "override suspend fun myNotifications(limit: Int)",
    "suspend fun myUnreadNotificationsPage(",
    "override suspend fun myNotification(notificationId: Long)",
    "override suspend fun markNotificationRead(notificationId: Long)",
    "suspend fun acknowledgeRealtimeNotification(notificationId: Long, token: String)",
    "api as? TacNotificationApi",
    "Notification page size must be between 1 and 100.",
):
    assert required in repository, f"Notification repository contract missing: {required}"

notification_api = read("app/src/main/java/com/tacresq/app/data/remote/TacApi.kt")
assert "suspend fun myUnreadNotificationsPage(" in notification_api
assert "suspend fun acknowledgeRealtimeNotification(notificationId: Long, token: String): Boolean" in notification_api
supabase_api = read("app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt")
assert 'rest/v1/rpc/api_ack_notification_realtime' in supabase_api
assert "RealtimeNotificationAckRpc(notificationId, token)" in supabase_api
repository_source = read("app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt")
assert "notificationApi.acknowledgeRealtimeNotification(notificationId, token)" in repository_source
push_tokens = read("app/src/main/java/com/tacresq/app/notifications/PushTokenCoordinator.kt")
assert "registeredTokensForRealtimeAck" in push_tokens

fake = read("app/src/main/java/com/tacresq/app/data/remote/FakeTacApi.kt")
for required in (
    "TacApi, TacNotificationApi",
    "override suspend fun myNotifications(limit: Int)",
    "override suspend fun myUnreadNotificationsPage(",
    "override suspend fun myNotification(notificationId: Long)",
    "it.recipientId == me.id",
    "it.value.id == notificationId && it.recipientId == me.id",
    "emitAssignmentNotifications(id, body.userIds)",
    "emitStatusNotifications(result, me.id)",
):
    assert required in fake, f"Demo notification behavior missing: {required}"

screen = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt")
for required in (
    "class NotificationsViewModel",
    "collectAsStateWithLifecycle()",
    "delay(30_000)",
    "catch (cancelled: kotlinx.coroutines.CancellationException)",
    "catch (_: Exception)",
    "Could not load notifications. Try again.",
    "LazyColumn(",
    "groupBy { notificationDateGroup(it.createdAt, today) }",
    "notificationGroups[group]",
    "Today",
    "Yesterday",
    "Earlier",
    "Mark read",
    "Open incident",
    "Open conversation",
    "Notifications unavailable",
    "All caught up",
    "Loading your notifications…",
    "$unreadCount unread",
    "Try again",
    "fun markLoadedAsRead(notifications: List<UserNotification>)",
    "vm.markLoadedAsRead(state.items)",
    "Mark loaded as read",
    "Last successful sync",
    "Live updates reconnecting",
    "Periodic sync active",
    "IconButton(onClick = { searchQuery = \"\" })",
    "surfaceContainerLow",
    "INCIDENT UPDATE",
    "ACCOUNT ALERT",
    "HorizontalDivider(",
    "primaryContainer",
    "No notifications yet",
    "No matching notifications",
    "Clear search and filters",
    "Avoids flooding the API with up to 50 parallel writes.",
):
    assert required in screen, f"Notification UI/lifecycle contract missing: {required}"

# Follow LifeLink's isolated full-screen feed presentation while preserving
# TACResQ's authenticated Realtime hints and HTTP refresh fallback.
assert "Surface(" in screen and "Modifier.fillMaxSize()" in screen
assert "val screenOwnsRealtime = user.role == Role.REQUESTER" in screen
assert "if (screenOwnsRealtime) vm.startRealtime()" in screen
assert "if (screenOwnsRealtime) vm.stopRealtime()" in screen
assert "animateScrollToItem" not in screen and "rememberLazyListState" not in screen

assert screen.count("catch (cancelled: kotlinx.coroutines.CancellationException)") >= 2, (
    "Both notification refresh and mark-read actions must preserve coroutine cancellation."
)
assert screen.count("catch (_: Exception)") >= 2, (
    "Both notification refresh and mark-read actions must handle unexpected repository exceptions."
)
for required in (
    'val title = notification.title.orEmpty().ifBlank { "Notification" }',
    'val body = notification.body.orEmpty().ifBlank { "Open TACResQ to view this update." }',
    "val eventType = notification.eventType.orEmpty()",
):
    assert required in screen, f"Notification rendering must safely normalize untrusted payload text: {required}"

root = read("app/src/main/java/com/tacresq/app/ui/AppRoot.kt")
requester = read("app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt")
responder = read("app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt")
dispatcher = read("app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt")
for required in (
    "NotificationsViewModel",
    "NotificationsAndSafetyScreen(notificationsVm, user, logout, onOpenIncident, onOpenChat, incidents = incidents)",
    "destination == AppDestination.ALERTS",
    "navigate(ActivityRoute(AppDestination.CHAT, selectedChatIncidentId = incidentId))",
    "focusedIncidentId = selectedIncidentId",
    "IncidentHistoryAdaptiveScaffold(",
    "LaunchedEffect(selectedIncidentId)",
    "val incidentId = selectedIncidentId ?: return@LaunchedEffect",
    "navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, incidentId)",
    "onIncidentSelectionConsumed()",
    "navigator.currentDestination?.contentKey",
    "Incident not in the current list",
    "vm.refresh(); openIncident(incidentId)",
    "onRefreshIncidents = vm::refresh",
):
    assert required in root, f"Notification screen routing missing: {required}"

gps = read("app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt")
assert "GpsMapActionControls(" in gps and "onLocate = {" in gps, "GPS map must retain one map-side current-location control"
assert 'contentDescription = "Locate me or refresh my current location"' in gps, "map-side locator must describe its actual action"
assert "fun showAllVisiblePoints()" in gps and "onShowAll = ::showAllVisiblePoints" in gps, "map overview action must remain available in the consolidated map controls"
assert "if (role != Role.REQUESTER && isLocationRequestInProgress)" not in gps, "GPS map must not duplicate the locator in the top header"
assert "LocationButton(" in gps and "onPrecisePermissionResult = { granted ->" in gps, "secure precise-location entry point must remain in the map controls"
shell = read("app/src/main/java/com/tacresq/app/ui/RoleShell.kt")
assert 'MAP("GPS Map")' in shell, "GPS Map must remain a top-level destination"
assert "GpsMapNavigationItem(selected, onDestinationSelected)" in shell
assert shell.count("NavigationItem(destinations[") >= 4, "The four non-map destinations must remain"
assert "GPS Map" in shell, "GPS Map must remain visible in the central navigation item"
assert 'ALERTS("Notifications")' in shell, "notifications remain available as a dedicated top-app-bar destination"
assert 'title = "Notifications"' in screen, "notifications must have a focused notification-center title"
assert 'label = { Text("Search notifications") }' in screen, "notification inbox must provide searchable alerts"
assert 'listOf("All", "Unread", "Incidents", "Account")' in screen, "notification inbox must provide category and unread filters"
assert 'Last successful sync · ${formatNotificationSyncTime(it)}' in screen, "notification inbox must expose last successful sync time"
assert "Showing the last successfully loaded notifications" in screen, "refresh failures must preserve and identify stale inbox data"
assert "BorderStroke(" in screen and "CardDefaults.cardElevation" in screen, "notification cards must have a clear card hierarchy"
presentation = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationPresentation.kt")
assert "notificationPresentation(notification)" in screen, "inbox cards must render concise event-focused presentation copy"
for required in (
    '"incident_request_created"',
    '"incident_cancelled"',
    '"incident_assigned"',
    '"incident_status_changed"',
    '"incident_request_updated"',
    '"incident_message"',
    '"A new emergency request was submitted."',
    '"The requester cancelled this emergency request."',
):
    assert required in presentation, f"Concise notification presentation mapping missing: {required}"
assert "formatNotificationTime(notification.createdAt)" in screen, "notification cards must retain the event timestamp"
assert "incidentNumberLabel" not in screen, "incident identifiers belong on the incident detail page, not inbox cards"
assert '"Acknowledged"' not in screen, "acknowledged state must not duplicate the primary notification action"
profile_screen = read("app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt")
assert "ProfileScreen(" in root and "ProfileScreen(" in profile_screen, "Profile destination must use its dedicated screen"
assert "profileSubpage" not in root, "legacy in-page Profile content switching must be removed"
assert "destination == AppDestination.CHAT || destination == AppDestination.PROFILE" in root, "Profile navigation must own its scroll container"
assert "rememberListDetailPaneScaffoldNavigator<String>" in profile_screen, "Profile subpages must use independent adaptive navigation destinations"
assert "NavigableListDetailPaneScaffold(" in profile_screen, "Profile must render a real list-detail navigation scaffold"
assert "BackNavigationBehavior.PopUntilContentChange" in profile_screen, "Profile subpages must support system Back"
assert "navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, page.key)" in profile_screen, "Profile navigation items must open detail destinations"
assert "navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)" in profile_screen, "Compact Profile detail screens must return to the Profile overview"
for page in ("Account", "Security", "App settings", "Privacy & account", "Safety & guidance"):
    assert f'ProfilePage("{page}"' in profile_screen, f"Profile navigation missing {page} destination"
for safety_item in ("Emergency help", "Confirm your location", "Location sharing", "Personal information"):
    assert safety_item in profile_screen, f"Profile safety guidance missing: {safety_item}"
assert 'Text("Sign out")' in profile_screen and 'Text("Cancel")' in profile_screen
assert 'Text("Your emergency requests will remain active.' in profile_screen, "logout confirmation must explain active-request behavior"

components = read("app/src/main/java/com/tacresq/app/ui/common/Components.kt")
assert "fun ScreenHeader(title: String, subtitle: String = \"\", onOpenNotifications: (() -> Unit)? = null)" in components
assert "Text(\"Sign out\")" not in components, "sign-out must not appear in the shared screen header"
app_root = read("app/src/main/java/com/tacresq/app/ui/AppRoot.kt")
profile_screen = read("app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt")
assert 'Text("Sign out")' in profile_screen and 'Text("Cancel")' in profile_screen
assert 'Text("Your emergency requests will remain active.' in profile_screen, "logout confirmation must explain active-request behavior"
logout_start = app_root.index("val logout: () -> Unit = {")
logout_end = app_root.index("\n    // Reconcile notification permission", logout_start)
logout_block = app_root[logout_start:logout_end]
assert "context.stopService(EmergencyNotificationService.stopIntent(context))" in logout_block
assert logout_block.index("stopService") < logout_block.index("scope.launch"), "Emergency monitoring must stop before network-dependent token cleanup"
assert "showSignOutConfirmation = true" in profile_screen

assert "onOpenNotifications: (() -> Unit)? = null" in components
assert 'contentDescription = "Open notifications"' in components
assert "val openNotifications: () -> Unit = {" in app_root
assert "navigate(ActivityRoute(AppDestination.ALERTS))" in app_root, "Opening Alerts must push a new activity route"
assert "if (currentRoute.destination == AppDestination.CHAT) goBack()" in app_root, "Back from a conversation must restore its prior route"
assert "selectedChatIncidentId = null" not in app_root, "The activity stack must retain the conversation route beneath Alerts"
assert app_root.count("onOpenNotifications = { chatVm.closeConversation(); openNotifications() }") == 3, (
    "Requester, responder/driver, and dispatcher chats must close their conversation before opening Alerts"
)
assert "onOpenNotifications = openNotifications" in app_root
assert "onOpenNotifications = onOpenNotifications" in requester
assert "onOpenNotifications = onOpenNotifications" in responder
assert "onOpenNotifications = onOpenNotifications" in dispatcher
assert "IconButton(onClick = onOpenNotifications)" in read("app/src/main/java/com/tacresq/app/ui/chat/IncidentChatScreen.kt")
assert root.count("onOpenNotifications = openNotifications") >= 3, "requester, responder/driver, and dispatcher incident chats must expose the notification action"


# The foreground monitor owns Realtime; the screen must not stop it on navigation.
monitor = read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")
publisher = read("app/src/main/java/com/tacresq/app/notifications/NotificationAlertPublisher.kt")
manifest = read("app/src/main/AndroidManifest.xml")
for required in (
    "container.notificationRealtime.start()",
    "notificationHints.collect",
    "refreshAndPublish(container, user.id, user.role)",
    "container.repository.acknowledgeRealtimeNotification(notification.id, fcmToken)",
    "KEY_BASELINE_ESTABLISHED",
    "NotificationAlertPublisher.wasDisplayed(this, notification.id.toString())",
    "notifications.forEach notificationLoop@ { notification ->",
    "val isImmediateEmergencyAlert =",
    'role == Role.DISPATCHER && notification.eventType == "incident_request_created"',
    'notification.eventType == "incident_assigned"',
    "if (isImmediateEmergencyAlert)",
    "currentUser.role == Role.DISPATCHER",
    "registeredTokensForRealtimeAck()",
    "role in setOf(Role.DISPATCHER, Role.RESPONDER, Role.DRIVER)",
):
    assert required in monitor, f"App-wide Realtime service contract missing: {required}"
for required in (
    "fun rememberAsExisting(context: Context, notificationId: String)",
    "if (notificationId in displayed) return",
    "NotificationManagerCompat.from(context).notify(",
    "PushNotificationChannels.channelFor(eventType, role)",
):
    assert required in publisher, f"Shared notification publisher contract missing: {required}"
assert 'android:foregroundServiceType="specialUse"' in manifest
assert "FOREGROUND_SERVICE_SPECIAL_USE" in manifest
assert "PROPERTY_SPECIAL_USE_FGS_SUBTYPE" in manifest
assert "ContextCompat.startForegroundService(context, EmergencyNotificationService.startIntent(context, user.id))" in root
assert "user.role == Role.DISPATCHER" in root, "Dispatchers need app-wide request-arrival monitoring."
assert "AppConfig.USE_SUPABASE_API" in root
assert "screenOwnsRealtime" in screen and "vm.startRealtime()" in screen and "vm.stopRealtime()" in screen
assert "val screenOwnsRealtime = user.role == Role.REQUESTER" in screen, (
    "Dispatcher Realtime ownership must stay with the app-wide emergency monitor."
)

# Client code must consume the protected RPCs, not read/write the private table directly.
for path in (
    "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt",
    "app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt",
):
    source = read(path)
    assert "user_notifications" not in source, f"{path} must not directly access the private table"

dispatcher = read("app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt")
for required in (
    "focusedIncidentId: Long? = null",
    "focusedIncidentId: Long? = null",
    "queueListState.animateScrollToItem(targetIndex)",
    "selected = focusedIncidentId == incident.id",
):
    assert required in dispatcher, f"Dispatcher alert target handling missing: {required}"

behavior_tests = read("app/src/test/java/com/tacresq/app/ui/notifications/NotificationsViewModelTest.kt")
for required in (
    "refreshThrownExceptionUsesGenericErrorAndClearsProgress",
    "refreshResultFailurePreservesRepositoryMessageAndClearsProgress",
    "refreshCancellationPropagatesWithoutShowingErrorAndClearsProgress",
    "markReadUpdatesFocusedNotificationOutsideInboxPage",
    "markReadThrownExceptionUsesGenericErrorAndClearsBusyId",
    "markReadResultFailurePreservesRepositoryMessageAndClearsBusyId",
    "markReadCancellationPropagatesWithoutShowingErrorAndClearsBusyId",
):
    assert required in behavior_tests, f"Focused notification ViewModel behavior test missing: {required}"

focused_notifications = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt")
focused_tests = read("app/src/test/java/com/tacresq/app/ui/notifications/NotificationsViewModelTest.kt")
for required in (
    "val focusedNotificationId: Long? = null",
    "fun focusNotification(notificationId: Long, acknowledge: Boolean = false)",
    "refreshNotifications(limit = 50, force = true)",
    "repo.myNotification(notificationId)",
    "val focusedNotification: UserNotification? = null",
    "focusedNotificationMissing",
    "displayedNotifications",
    "focused = notification.id == state.focusedNotificationId",
    '"Selected alert"',
):
    assert required in focused_notifications, f"Push-tap inbox focus contract missing: {required}"
for required in (
    "pushTapLoadsExactNotificationAndRefreshesTheInbox",
    "pushTapFindsOlderOwnedNotificationOutsideTheNewestInboxPage",
    "lookupForRemovedOrUnownedNotificationReturnsSafeNotFoundState",
    "lookupExceptionUsesGenericMessageWithoutBackendDetails",
    "invalidPushTapDoesNotStartAnInboxRequest",
):
    assert required in focused_tests, f"Push-tap inbox focus test missing: {required}"

print("PASS: Android notifications use caller-scoped RPCs, app-wide Realtime ownership, inbox-only polling, selected-alert focus, explicit loading/empty/error/retry states, and preserve GPS Map navigation.")

notification_lookup_sql = read("supabase/migrations/20261112170112_add_my_notification_lookup.sql")
for required in (
    "CREATE OR REPLACE FUNCTION public.api_my_notification(p_notification_id bigint)",
    "SECURITY DEFINER",
    "SET search_path = pg_catalog",
    "WHERE n.id = p_notification_id",
    "AND n.recipient_user_id = actor_profile_id",
    "REVOKE ALL ON FUNCTION public.api_my_notification(bigint) FROM PUBLIC, anon",
    "GRANT EXECUTE ON FUNCTION public.api_my_notification(bigint) TO authenticated",
):
    assert required in notification_lookup_sql, f"Caller-scoped notification lookup security contract missing: {required}"



# FCM callbacks persist only routing IDs and defer authenticated lookup to WorkManager.
push_service = read("app/src/main/java/com/tacresq/app/notifications/TacResqFirebaseMessagingService.kt")
for required in (
    'message.data["notification_id"]',
    'message.data["recipient_profile_id"]',
    "enqueueReconciliation(notificationId, recipientProfileId, message.priority)",
    "WorkManager.getInstance(applicationContext).enqueueUniqueWork(",
    "ExistingWorkPolicy.KEEP",
    "setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)",
    "PushNotificationRecipientPolicy.shouldDisplay(recipientProfileId.toString(), sessionState)",
    "NotificationAlertPublisher.publishFallbackPrompt(",
    "!NotificationAlertPublisher.wasDisplayed(this, notificationId.toString())",
):
    assert required in push_service, f"Durable FCM callback contract missing: {required}"
for forbidden in ("runBlocking", "withTimeoutOrNull", "SESSION_RESTORE_TIMEOUT_MILLIS"):
    assert forbidden not in push_service, f"FCM callback must not block or display unverified content: {forbidden}"

fcm_worker = read("app/src/main/java/com/tacresq/app/notifications/FcmNotificationReconciliationWorker.kt")
for required in (
    "class FcmNotificationReconciliationWorker",
    "MAX_PENDING_AGE_MILLIS",
    "SessionState.Loading, SessionState.RestoreFailed, SessionState.LoggedOut -> return Result.retry()",
    "PushNotificationRecipientPolicy.shouldDisplay",
    "repository.myNotification(notificationId)",
    "notification.id != notificationId || notification.readAt != null",
    "NotificationAlertPublisher.publish(applicationContext, notification, role)",
    "Result.retry()",
):
    assert required in fcm_worker, f"Authenticated FCM reconciliation contract missing: {required}"
for forbidden in ("access_token", "fcm_token", "notification.title", "notification.body"):
    assert forbidden not in push_service, f"FCM WorkManager input must not persist credentials or content: {forbidden}"
fcm_lookup_index = fcm_worker.index("repository.myNotification(notificationId)")
fcm_identity_recheck_index = fcm_worker.index("val verifiedSessionState")
fcm_empty_result_index = fcm_worker.index("lookup.getOrNull() ?: return Result.success()")
assert fcm_lookup_index < fcm_identity_recheck_index < fcm_empty_result_index, (
    "The intended account must be re-verified after the inbox RPC, including empty results."
)

identity = read("app/src/main/java/com/tacresq/app/notifications/PushNotificationIdentity.kt")
for required in (
    'data["notification_id"]',
    'fun notificationManagerTag(notificationId: String): String',
    'UUID.randomUUID()',
):
    assert required in identity, f"Stable notification identity contract missing: {required}"

identity_tests = read("app/src/test/java/com/tacresq/app/notifications/PushNotificationIdentityTest.kt")
for required in (
    "serverNotificationIdWinsOverIncidentAndMessageIdentity",
    "malformedServerIdFallsBackToFcmMessageId",
    "missingIdsUseGeneratedFallback",
    "managerTagPreservesTheFullNotificationIdentity",
    "notificationManagerTagRejectsMalformedIds",
):
    assert required in identity_tests, f"Push identity behavior test missing: {required}"


# A notification tap is retained by the Activity and routed only inside an authenticated role shell.
tap_model = read("app/src/main/java/com/tacresq/app/notifications/PushNotificationTap.kt")
activity = read("app/src/main/java/com/tacresq/app/MainActivity.kt")
root = read("app/src/main/java/com/tacresq/app/ui/AppRoot.kt")
for required in (
    "getStringExtra(TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID)",
    "PushNotificationIdentity::isValidNotificationId",
):
    assert required in tap_model, f"Notification tap parser validation missing: {required}"
for required in (
    "notificationTap = PushNotificationTap.from(intent)",
    "state.getString(STATE_NOTIFICATION_ID)",
    "onNotificationTapConsumed = { consumeNotificationTap() }",
):
    assert required in activity, f"Activity notification lifecycle handoff missing: {required}"
incoming_tap_index = activity.index("notificationTap = PushNotificationTap.from(intent)")
restored_tap_index = activity.index("state.getString(STATE_NOTIFICATION_ID)")
assert incoming_tap_index < restored_tap_index, (
    "A fresh notification intent must take precedence over an older restored tap."
)
for required in (
    "notificationTap: PushNotificationTap? = null",
    "LaunchedEffect(notificationTap)",
    "openNotifications()",
    "onNotificationTapConsumed()",
    "notificationsVm.focusNotification(",
    "notificationTap = notificationTap",
):
    assert required in root, f"Authenticated notification inbox routing missing: {required}"


pending_intent_tests = read("app/src/androidTest/java/com/tacresq/app/notifications/PushNotificationPendingIntentTest.kt")
for required in (
    "notificationDataUriSeparatesPendingIntentsEvenWithSameRequestCode",
    "assertNotEquals(first, second)",
    "assertEquals(first, firstAgain)",
    "notificationTapParserRejectsMalformedAndOversizedIds",
    "PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE",
):
    assert required in pending_intent_tests, f"PendingIntent identity instrumentation test missing: {required}"


for required in (
    "state.getString(STATE_NOTIFICATION_ID)",
    "onSaveInstanceState(outState: Bundle)",
    "outState.putString(STATE_NOTIFICATION_ID, it.notificationId)",
    "private fun consumeNotificationTap()",
    "intent?.removeExtra(com.tacresq.app.notifications.TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID)",
):
    assert required in activity, f"Notification tap recreation/consumption contract missing: {required}"


# Notification permission remains optional; its entry point lives under Profile > App settings.
app_root = read("app/src/main/java/com/tacresq/app/ui/AppRoot.kt")
profile_screen = read("app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt")
inbox_screen = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt")
for required in (
    "Settings.ACTION_APP_NOTIFICATION_SETTINGS",
    '"Notifications"',
):
    assert required in app_root, f"Profile notification settings integration missing: {required}"
for required in (
    'onRequestNotificationPermission()',
    'onOpenNotificationSettings()',
    '"App settings"',
    '"Enable notifications"',
    '"Manage notification permission"',
):
    assert required in profile_screen, f"Profile notification settings entry missing: {required}"
assert "androidx.compose.material3.Switch(" not in profile_screen, (
    "Profile must not present Android notification permission as a persistent in-app switch."
)
# The inbox no longer repeats the optional-push explanation; notification settings live under Profile > App settings.
assert "Manage Android notification settings" not in inbox_screen, "Settings shortcut must not remain in the notification inbox"
assert "LifecycleEventEffect(Lifecycle.Event.ON_RESUME)" in app_root, "Notification switch must refresh after returning from Android settings"
assert "notificationsEnabled = notificationsEnabled" in app_root, "Current OS permission state must flow into Profile settings"


# Dedicated emergency notification channel: field-unit assignments and new dispatcher requests are urgent.
push_channels = read("app/src/main/java/com/tacresq/app/notifications/PushTokenCoordinator.kt")
push_service = read("app/src/main/java/com/tacresq/app/notifications/TacResqFirebaseMessagingService.kt")
for required in (
    'const val EMERGENCY_CHANNEL = "tacresq_emergency_v2"',
    'const val ALERTS_CHANNEL = "tacresq_alerts"',
    'eventType == EVENT_INCIDENT_ASSIGNED',
    'eventType == EVENT_INCIDENT_REQUEST_CREATED',
    'Role.DISPATCHER',
    'NotificationManager.IMPORTANCE_HIGH',
    'setSound(emergencySound, alarmAudioAttributes)',
    'enableVibration(true)',
):
    assert required in push_channels or required in push_service, f"Emergency channel contract missing: {required}"
publisher = read("app/src/main/java/com/tacresq/app/notifications/NotificationAlertPublisher.kt")
assert "val emergency = PushNotificationChannels.isEmergencyEvent(eventType, role)" in publisher
assert "PushNotificationChannels.isNewRequestForDispatcher(eventType, role)" in publisher
assert '"New emergency request"' in publisher
assert '"A new emergency request was submitted."' in publisher
assert '"A new emergency request is waiting in the dispatch queue.' not in publisher
assert "setVisibility(NotificationCompat.VISIBILITY_PRIVATE)" in publisher, "Incident-specific notification text must stay private on the lock screen."
assert ".setPublicVersion(" in publisher, "Lock-screen rendering must use a sanitized public notification."
assert '"TACResQ emergency alert"' in publisher
assert '"Open TACResQ to view emergency details."' in publisher
assert "setVisibility(NotificationCompat.VISIBILITY_PUBLIC)" in publisher
assert "val role = (sessionState as? SessionState.LoggedIn)?.session?.user?.role" in push_service
assert "NotificationAlertPublisher.publish(" in read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")
assert "KEY_DISPLAYED_IDS" in publisher and "notificationId in displayed" in publisher
assert "displayed_notification_ids_ordered" in publisher
assert "org.json.JSONArray(ordered)" in publisher
assert "trimOldest(displayed)" in publisher
assert "remove(LEGACY_KEY_DISPLAYED_IDS)" in publisher
assert "return PushNotificationChannels.emergencyAlertsAudible(appContext)" in publisher
assert "notifications.forEach { notification ->" in publisher
assert "runCatching { publishEmergencyAlarm(appContext, notification, role) }" in publisher
assert "notifications.all { publishEmergencyAlarm" not in publisher
assert "notification.addAction(0, \"Acknowledge\", acknowledgePendingIntent)" in publisher
assert "PushNotificationTap.EXTRA_ACKNOWLEDGE_ALERT, true" in publisher
assert "getStringSet(LEGACY_KEY_DISPLAYED_IDS" in publisher, "Legacy deduplication history must migrate without losing existing IDs."
assert "container.notificationRealtime.start()" in read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")
assert "notificationHints.collect" in read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")

realtime_transport = read("app/src/main/java/com/tacresq/app/data/realtime/SupabaseNotificationRealtime.kt")
for required in (
    "fun refreshAccessToken(webSocket: WebSocket)",
    'topic = channelTopic',
    'event = "access_token"',
    "Listener(token, profileId, channelTopic)",
    "userIdProvider() != profileId",
    "private var activeProfileId: Long? = null",
    "val requestedProfileId = userIdProvider()",
    "activeProfileId = requestedProfileId",
    "val profileId = activeProfileId",
    "joinRef = activeJoinRef",
    'addProperty("join_ref", joinRef)',
    "messageRef = joinRef",
    'message.get("ref")?.asString != activeJoinRef',
    '"phx_error"',
    '"phx_close"',
    '"system"',
    "scheduleReconnect(webSocket)",
    "failedSocket.cancel()",
    "socket !== webSocket",
):
    assert required in realtime_transport, f"Realtime auth/reconnect recovery contract missing: {required}"

assert "ContextCompat.startForegroundService(context, EmergencyNotificationService.startIntent(context, user.id))" in root
manifest = read("app/src/main/AndroidManifest.xml")
assert 'android:foregroundServiceType="specialUse"' in manifest
assert "android.permission.FOREGROUND_SERVICE_SPECIAL_USE" in manifest
assert "getNotificationChannel(PushNotificationChannels.ALERTS_CHANNEL)" not in push_channels, (
    "Routine-channel settings must not gate app-wide FCM eligibility."
)
assert "manager.areNotificationsEnabled()" in push_channels
assert "Manifest.permission.POST_NOTIFICATIONS" in push_channels
assert "if (emergency) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT" in publisher
assert '"android.resource://${context.packageName}/raw/tacresq_emergency_alarm"' in push_channels
print("PASS: field-unit assignments and new dispatcher requests use the versioned emergency channel and custom sound; routine events stay ordinary.")

alarm_asset = ROOT / "app/src/main/res/raw/tacresq_emergency_alarm.mp3"
assert alarm_asset.is_file(), "Emergency channel must reference a bundled raw sound asset."
assert alarm_asset.read_bytes().startswith(b"ID3"), "Emergency sound must start with an ID3 tag."

# Emergency sound must use the alarm stream and hold audio focus while active.
monitor_source = read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")
assert "AudioAttributes.USAGE_ALARM" in push_channels
assert "AudioAttributes.USAGE_ALARM" in monitor_source
assert "AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)" in monitor_source
assert "manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED" in monitor_source
assert "manager.abandonAudioFocusRequest(request)" in monitor_source
assert "emergencyAlarmShouldPlay && hasEmergencyAudioFocus" in monitor_source

notification_icon = read("app/src/main/res/drawable/ic_tacresq_emergency_launcher.xml")
assert 'android:fillColor="#FFFFFFFF"' in notification_icon
assert 'android:fillType="evenOdd"' in notification_icon
assert 'android:fillColor="#0B2035"' not in notification_icon, (
    "Notification small icon must remain a transparent monochrome silhouette, not a launcher-style background."
)

profile_section = profile_screen
assert '"App settings"' in profile_section, "Profile must group preferences under App settings"
assert '"Enable notifications"' in profile_section and '"Manage notification permission"' in profile_section, (
    "Profile must expose explicit actions for Android notification permission state."
)
inbox = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt")
assert "Manage Android notification settings" not in inbox, "Notification settings shortcut must not remain in the inbox"
