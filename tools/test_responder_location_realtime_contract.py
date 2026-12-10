from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

def check(label: str, passed: bool) -> bool:
    print(f"{'PASS' if passed else 'FAIL'} {label}")
    return passed

migration = read("supabase/migrations/20261210022300_responder_location_realtime_broadcast.sql")
notification_migration = read("supabase/migrations/20261107234752_notification_realtime_broadcast.sql")
location_reader = read("supabase/migrations/20261112215554_isolate_multi_responder_location_reader.sql")
transport = read("app/src/main/java/com/tacresq/app/data/realtime/SupabaseNotificationRealtime.kt")
realtime_contract = read("app/src/main/java/com/tacresq/app/data/realtime/NotificationRealtime.kt")
noop = read("app/src/main/java/com/tacresq/app/data/realtime/NoopNotificationRealtime.kt")
dispatcher = read("app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt")
factory = read("app/src/main/java/com/tacresq/app/ui/VmFactory.kt")

checks = [
    check("Android Realtime exposes a separate responder-location hint stream", all(token in realtime_contract for token in (
        "val notificationHints: SharedFlow<Unit>",
        "val responderLocationHints: SharedFlow<Unit>",
    )) and "override val responderLocationHints" in noop),
    check("Android transport consumes only validated metadata-only location hints", all(token in transport for token in (
        '"responder_location_updated"',
        '"incident_id"',
        '"responder_user_id"',
        '"location_log_id"',
        "_responderLocationHints.tryEmit(Unit)",
    )) and all(token not in transport for token in ("latitude", "longitude"))),
    check("dispatcher reloads authoritative locations on Realtime hints", all(token in dispatcher for token in (
        "realtime.responderLocationHints",
        "collectLatest",
        "delay(300)",
        "refresh()",
        "repo.activeResponderLocations()",
    )) and "DispatcherViewModel(container.repository, container.notificationRealtime)" in factory),
    check("location broadcast uses private Supabase Realtime broadcast", all(token in migration for token in (
        "realtime.messages", "realtime.send", "'responder_location_updated'", "true",
    ))),
    check("location hints are sent only to active dispatcher profiles", all(token in migration for token in (
        "p.role = 'dispatcher'", "p.account_status = 'active'", "'user:' || dispatcher_profile_id::text",
    ))),
    check("private topic read policy binds the channel to the authenticated active profile", all(token in migration for token in (
        "extension = 'broadcast'", "realtime.topic()", "p.auth_user_id = (SELECT auth.uid())",
        "p.account_status = 'active'",
    ))),
    check("broadcast payload excludes coordinates and contains only refresh metadata", all(token in migration for token in (
        "'incident_id', NEW.incident_id", "'responder_user_id', NEW.user_id",
        "'location_log_id', NEW.id", "'received_at', receipt_time",
    )) and all(token not in migration for token in (
        "'latitude'", "'longitude'", "NEW.latitude", "NEW.longitude",
    ))),
    check("only active en-route assignment inserts produce live hints", all(token in migration for token in (
        "JOIN public.incident_assignments", "i.status = 'en_route'",
        "a.responder_status = 'en_route'", "a.user_id = NEW.user_id",
    ))),
    check("existing notification topic contract remains compatible", all(token in notification_migration for token in (
        "'user:' || NEW.recipient_user_id::text", "'notification_created'",
    )) and "tacresq_authenticated_notification_broadcast_read" in migration),
    check("location RPC remains authoritative and dispatcher-only", all(token in location_reader for token in (
        "private.tacresq_active_responder_locations()", "Only dispatchers can view responder locations",
        "COALESCE(l.received_at, l.recorded_at)",
    ))),
    check("migration safely skips environments without Supabase Realtime", all(token in migration for token in (
        "to_regclass('realtime.messages')", "to_regprocedure('realtime.send(jsonb,text,text,boolean)')",
    ))),
]
if not all(checks):
    raise SystemExit(1)
print(f"Responder location Realtime contract OK: {len(checks)} checks.")
