from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def check(label: str, passed: bool) -> bool:
    print(f"{'PASS' if passed else 'FAIL'} {label}")
    return passed

transport = read("app/src/main/java/com/tacresq/app/data/realtime/SupabaseNotificationRealtime.kt")
contract = read("app/src/main/java/com/tacresq/app/data/realtime/NotificationRealtime.kt")
noop = read("app/src/main/java/com/tacresq/app/data/realtime/NoopNotificationRealtime.kt")
migration = read("supabase/migrations/20261107234752_notification_realtime_broadcast.sql")
container = read("app/src/main/java/com/tacresq/app/AppContainer.kt")
factory = read("app/src/main/java/com/tacresq/app/ui/VmFactory.kt")
screen = read("app/src/main/java/com/tacresq/app/ui/notifications/NotificationsScreen.kt")
monitor = read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")
root = read("app/src/main/java/com/tacresq/app/ui/AppRoot.kt")

checks = [
    check("transport uses authenticated Supabase WebSocket", all(token in transport for token in (
        "realtime/v1/websocket", "SUPABASE_PUBLISHABLE_KEY", "access_token", "phx_join",
    ))),
    check("transport joins a private profile topic", "addProperty(\"private\", true)" in transport and 'val channelTopic = "user:$profileId"' in transport and "topic = channelTopic" in transport),
    check("transport has explicit lifecycle and reconnect states", all(token in contract for token in (
        "UNAVAILABLE", "CONNECTING", "CONNECTED", "RECONNECTING", "FALLBACK_SYNC", "ERROR",
    )) and all(token in transport for token in ("fun start()", "fun stop()", "scheduleReconnect"))),
    check("synchronous socket setup failures fall back without escaping screen entry", all(token in transport for token in (
        "connectSafely(isReconnect = false)",
        "private fun connectSafely(isReconnect: Boolean)",
        "catch (_: IllegalArgumentException)",
        "RealtimeConnectionState.FALLBACK_SYNC",
        "connectSafely(isReconnect = true)",
        "reconnectJob = null",
    ))),
    check("OkHttp WebSocket URL retains a supported HTTP(S) scheme", (
        "AppConfig.SUPABASE_URL.toHttpUrl().newBuilder()" in transport
        and '.scheme("wss")' not in transport
        and "client.newWebSocket(" in transport
    )),
    check("transport emits only allowlisted notification hints", all(token in transport for token in (
        "notification_id", "incident_assigned", "incident_status_changed", "incident_message",
        "incident_request_updated", "incident_cancelled", "incident_request_created", "notification_created",
    )) and "user_notifications" not in transport),
    check("initial join and reconnect trigger authoritative inbox reconciliation", (
        'if (status == "ok")' in transport
        and "_state.value = RealtimeConnectionState.CONNECTED" in transport
        and "_notificationHints.tryEmit(Unit)" in transport
        and "authenticated inbox RPC" in transport
    )),
    check("Realtime v1 joins and refreshes tokens on the active private channel", all(token in transport for token in (
        'addProperty("join_ref", joinRef)',
        "messageRef = joinRef",
        'topic = channelTopic',
        'event = "access_token"',
        "Listener(token, profileId, channelTopic)",
        'val channelTopic = "user:$profileId"',
        "userIdProvider() != profileId",
        "private var activeProfileId: Long? = null",
        "val requestedProfileId = userIdProvider()",
        "activeProfileId = requestedProfileId",
        "val profileId = activeProfileId",
        "joinRef = activeJoinRef",
        'message.get("ref")?.asString != activeJoinRef',
        'message.get("join_ref")?.asString != activeJoinRef',
        'message.getAsJsonObject("payload")?.get("status")?.asString',
        "delay(20_000L)",
    )) and 'message("phoenix", "heartbeat", JsonObject())' in transport),
    check("Realtime channel errors and closes enter bounded reconnect handling", all(token in transport for token in (
        '"phx_error" ->', '"phx_close" ->', '"system" ->',
        'scheduleReconnect(webSocket)', 'retryCount = (retryCount + 1).coerceAtMost(6)',
    ))),
    check("database broadcast payload is minimized", all(token in migration for token in (
        "realtime.send", "notification_id", "event_type", "true",
    )) and "'title', NEW" not in migration and "'body', NEW" not in migration),
    check("database topic authorization is profile scoped and matches the Android join topic", all(token in migration for token in (
        "realtime.topic()", "TO authenticated", "p.auth_user_id = auth.uid()",
        "'user:' || NEW.recipient_user_id::text",
    )) and 'val channelTopic = "user:$profileId"' in transport),
    check("migration does not require local realtime schema", "to_regclass('realtime.messages')" in migration and "to_regprocedure('realtime.send" in migration),
    check("app wires live and demo-safe transports", all(token in container for token in (
        "SupabaseNotificationRealtime", "NoopNotificationRealtime", "notificationRealtime",
    )) and "container.notificationRealtime" in factory),
    check("foreground service owns app-wide Realtime and reconciles inbox hints", all(token in monitor for token in (
        "container.notificationRealtime.start()",
        "notificationHints.collect",
        "reconcileUnreadNotificationPages(",
        "container.repository.myUnreadNotificationsPage(limit, beforeCreatedAt, beforeId)",
        "container.repository.acknowledgeRealtimeNotification", "delay(30_000)",
    )) and "EmergencyNotificationService.startIntent(context, user.id)" in root),
    check("foreground service only establishes first-install baseline after a complete unread sweep", all(token in monitor for token in (
        "val completed = reconcileUnreadNotificationPages(",
        "if (completed && !baselineEstablished)",
        "preferences.edit().putBoolean(baselineKey, true).apply()",
        "NotificationAlertPublisher.rememberAsExisting",
    ))),
    check("foreground service retries initial Realtime unavailability", all(token in monitor for token in (
        "container.notificationRealtime.state.value",
        "RealtimeConnectionState.UNAVAILABLE",
        "RealtimeConnectionState.FALLBACK_SYNC",
        "container.notificationRealtime.start()",
    ))),
    check("foreground service stops when session or duty eligibility changes", all(token in monitor for token in (
        "container.repository.sessionState.first",
        "currentUser != null",
        "currentUser.id == user.id",
        "currentUser.role == user.role",
        "currentUser.dutyStatus != DutyStatus.OFF_DUTY",
        "stopSelf()",
    ))),
    check("dispatcher and on-duty field users use app-wide notification service", all(token in monitor for token in (
        "val isDispatcher = user.role == Role.DISPATCHER",
        "val isFieldUnit = user.role == Role.RESPONDER || user.role == Role.DRIVER",
        "isDispatcher || (isFieldUnit",
        "user.dutyStatus != DutyStatus.OFF_DUTY",
    )) and all(token in root for token in (
        "user.role == Role.DISPATCHER", "user.role == Role.RESPONDER", "user.role == Role.DRIVER",
        "EmergencyNotificationService.startIntent(context, user.id)",
    ))),
    check("only requesters retain screen-scoped Realtime", all(token in screen for token in (
        "notificationHints.collectLatest", "vm.refresh()", "delay(30_000)",
        "val screenOwnsRealtime = user.role == Role.REQUESTER",
        "if (screenOwnsRealtime) vm.startRealtime()",
        "if (screenOwnsRealtime) vm.stopRealtime()",
    ))),
]
if not all(checks):
    raise SystemExit(1)
print(f"Notification realtime contract OK: {len(checks)} checks.")
