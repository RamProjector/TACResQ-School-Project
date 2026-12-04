from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
read = lambda path: (ROOT / path).read_text(encoding="utf-8")

api = read("app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt")
api_contract = read("app/src/main/java/com/tacresq/app/data/remote/TacApi.kt")
fake = read("app/src/main/java/com/tacresq/app/data/remote/FakeTacApi.kt")
repository = read("app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt")
service = read("app/src/main/java/com/tacresq/app/notifications/EmergencyNotificationService.kt")
reconciler = read("app/src/main/java/com/tacresq/app/notifications/NotificationPageReconciler.kt")
migration = read("supabase/migrations/20261205130000_notification_unread_keyset_pagination.sql")
sql_test = read("tools/test_notification_rpc_security.sql")
unit_test = read("app/src/test/java/com/tacresq/app/notifications/NotificationPageReconcilerTest.kt")
wire_test = read("app/src/test/java/com/tacresq/app/data/remote/SupabaseNotificationPaginationTest.kt")

assert "api_my_unread_notifications_page" in api
assert "UnreadNotificationsPageRpc(limit, beforeCreatedAt, beforeId)" in api
assert "suspend fun myUnreadNotificationsPage(" in api_contract
assert "override suspend fun myUnreadNotificationsPage(" in fake
assert "suspend fun myUnreadNotificationsPage(" in repository
assert "reconcileUnreadNotificationPages(" in service
assert "container.repository.myUnreadNotificationsPage(limit, beforeCreatedAt, beforeId)" in service
assert "container.repository.myNotifications(limit = 100)" not in service

for required in (
    "NOTIFICATION_RECONCILIATION_PAGE_SIZE = 100",
    "beforeCreatedAt: String?",
    "beforeId: Long?",
    "if (page.isEmpty()) return true",
    "if (page.size < pageSize) return true",
    "last.createdAt?.takeIf { it.isNotBlank() }",
    "if (beforeCreatedAt == nextCreatedAt && beforeId == nextId) return false",
    "catch (cancelled: CancellationException)",
):
    assert required in reconciler, f"Notification page reconciler is missing: {required}"

for required in (
    "p_before_created_at timestamptz DEFAULT NULL",
    "p_before_id bigint DEFAULT NULL",
    "n.recipient_user_id = actor_profile_id",
    "n.read_at IS NULL",
    "(n.created_at, n.id) < (p_before_created_at, p_before_id)",
    "ORDER BY n.created_at DESC, n.id DESC",
    "LIMIT p_limit",
    "SECURITY DEFINER",
    "SET search_path = pg_catalog",
    "REVOKE ALL ON FUNCTION public.api_my_unread_notifications_page",
    "TO authenticated",
):
    assert required.lower() in migration.lower(), f"Unread page migration is missing: {required}"

for required in (
    "api_my_unread_notifications_page(1, NULL, NULL)",
    "first_page_created_at",
    "second_page_created_at",
    "third_page",
    "A different authenticated profile must not see another profile unread notifications",
    "page_oid",
):
    assert required in sql_test, f"Notification RPC security test is missing: {required}"

assert "scansOlderUnreadPagesUsingCompositeCursor" in unit_test
assert "incompletePageScanDoesNotReportBaselineComplete" in unit_test
assert "repeatedCompositeCursorFailsClosed" in unit_test
assert "unreadPageUsesCallerScopedKeysetRpcAndCompositeCursor" in wire_test
assert "incompleteCursorIsRejectedBeforeNetworkRequest" in wire_test

print("Unread notification keyset pagination contract passed.")
