#!/usr/bin/env python3
"""Static contracts for Admin-controlled terminal soft deletion with retained records."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
migration = (ROOT / "supabase/migrations/20261208110000_account_lifecycle_soft_delete.sql").read_text().lower()
base_lifecycle = (ROOT / "supabase/migrations/20261125020819_account_lifecycle_foundation.sql").read_text().lower()
webauthn = (ROOT / "supabase/migrations/20261129140000_admin_webauthn_step_up.sql").read_text().lower()
admin_ui = (ROOT / "backend/web/src/components/AdminAccountLifecycleControl.tsx").read_text()
admin_console = (ROOT / "backend/web/src/pages/AdminConsole.tsx").read_text()
api = (ROOT / "backend/web/src/lib/supabase.ts").read_text()
public_app = (ROOT / "backend/web/src/App.tsx").read_text()
android_profile = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text()

assert "add column deleted_at timestamptz" in migration
assert "add column deleted_by bigint" in migration
assert "add column deletion_reason text" in migration
assert "account_status in ('active', 'suspended', 'deleted')" in migration
assert "account_soft_deleted" in migration
assert "soft-deleted accounts are terminal and cannot be reactivated or changed" in migration
assert "v_target.account_status = 'deleted' and p_account_status <> 'deleted'" in migration
assert "p_expected_account_status not in ('active', 'suspended', 'deleted')" in migration
assert "private.tacresq_require_admin_mfa()" in migration
assert "for update" in migration
assert "p_expected_account_status" in migration
assert "release or complete active incident assignments" in migration
assert "delete from auth.users" not in migration
assert "delete from public.profiles" not in migration
assert "delete from public.incidents" not in migration
assert "profile and related records are retained" in migration
assert "inactive or soft-deleted accounts cannot perform protected writes" in migration

# Do not replace the public WebAuthn wrapper with a weaker implementation.
assert "create or replace function private.api_admin_set_account_status_webauthn_internal(" in migration
assert "create or replace function public.api_admin_set_account_status(" not in migration
assert "create function public.api_admin_set_account_status(" in webauthn
assert "private.tacresq_require_recent_admin_webauthn_step_up()" in webauthn
assert "private.api_admin_set_account_status_webauthn_internal(" in webauthn
assert "create or replace function public.api_admin_set_user_role(" in migration
assert "soft-deleted accounts cannot be changed through role management" in migration
assert "private.tacresq_require_recent_admin_webauthn_step_up()" in migration

# The Admin UI requires an audit reason and explicit confirmation for terminal deletion.
assert 'setadminaccountstatus(profileid, status, next, reason.trim())' in admin_ui.lower()
assert 'confirmation !== "DELETE"' in admin_ui
assert "Confirm soft deletion" in admin_ui
assert 'mark account deleted' in admin_ui.lower()
assert "database records were retained" in admin_ui.lower()
assert "the auth identity, profile, and related tacresq records remain stored" in admin_ui.lower()
assert "the auth identity and database records were retained" in admin_ui.lower()
assert "was soft-deleted and its auth identity and database records were retained, but the directory could not refresh" in admin_ui.lower()
assert "the auth identity and all tacresq data remain stored" in admin_ui.lower()
assert 'status === "deleted"' in admin_ui
assert "cannot be reactivated here" in admin_ui.lower()
assert "AdminAccountLifecycleControl" in admin_console
assert 'event.event_type === "account_soft_deleted"' in admin_console
assert "Account soft-deleted (records retained)" in admin_console
assert 'user.account_status === "deleted" ? (' in admin_console
assert "Terminal account" in admin_console
assert 'user.account_status === "deleted"' in admin_console
assert '"active" | "suspended" | "deleted"' in api
assert '["active", "suspended", "deleted"]' in api

# There is no requester request route, submission/withdrawal API, or review queue.
for source in (api, public_app, admin_console, android_profile):
    for forbidden in (
        "api_request_account_deletion",
        "api_my_account_deletion_request",
        "api_withdraw_account_deletion_request",
        "api_admin_list_account_deletion_requests",
        "api_admin_review_account_deletion_request",
        "account-deletion=1",
        "AccountDeletionPortal",
        "AdminAccountDeletionRequests",
    ):
        assert forbidden not in source, f"Obsolete request workflow remains: {forbidden}"

# Current-account guards treat every non-active status as untrusted.
assert "select p.account_status = 'active'" in base_lifecycle
assert "not private.tacresq_current_account_active()" in (
    ROOT / "supabase/migrations/20261125020825_account_lifecycle_write_guard_triggers.sql"
).read_text().lower()

local_sanctum_guard = (ROOT / "backend/src/app/Http/Middleware/EnsureLocalAccountIsActive.php").read_text()
local_sanctum_model = (ROOT / "backend/src/app/Models/User.php").read_text()
retention_review = (ROOT / "docs/security/account-deletion-retention-and-processing-review.md").read_text().lower()
assert "separate laravel sanctum identity boundary" in retention_review
assert "not linked to supabase auth profiles" in retention_review
assert "is_suspended" in local_sanctum_guard and "account_status" not in local_sanctum_guard
assert "'is_suspended' => 'boolean'" in local_sanctum_model
print("Admin soft-delete source contract OK.")
