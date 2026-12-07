"""Contracts for the authenticated Android self-service account editing path."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (ROOT / "supabase/migrations/20261207120000_self_service_profile_updates.sql").read_text()
PHONE_MIGRATION = (ROOT / "supabase/migrations/20261207150000_require_verified_phone_for_profile.sql").read_text()
REMOTE = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
API = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text()
REPOSITORY = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
SCREEN = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text()
REPLAY = (ROOT / "tools/test_supabase_migration_replay.sh").read_text()
APP_AUDIT_REPLAY = (ROOT / "tools/test_app_action_audit.sql").read_text()

# Direct profile identity writes remain blocked; only a trusted Auth trigger can project them.
assert "pg_trigger_depth() = 1" in MIGRATION
assert "private.tacresq_profile_identity_projection_permits" in MIGRATION
assert "ENABLE ROW LEVEL SECURITY" in MIGRATION
assert "transaction_id = txid_current()" in MIGRATION
assert "ON CONFLICT (transaction_id, auth_user_id) DO NOTHING" in MIGRATION
assert "tacresq_sync_auth_identity_to_profile_trigger" in MIGRATION
assert "AFTER UPDATE OF email, email_change, raw_user_meta_data ON auth.users" in MIGRATION
assert "NEW.email_change IS DISTINCT FROM OLD.email_change" in MIGRATION
assert "email_change text" in REPLAY
assert "NEW.id IS DISTINCT FROM OLD.id" in MIGRATION
assert "NEW.auth_user_id IS DISTINCT FROM OLD.auth_user_id" in MIGRATION

# Name edits are validated server-side; phone ownership is established only by Auth OTP.
assert "api_update_my_profile" in MIGRATION
assert "GRANT EXECUTE ON FUNCTION public.api_update_my_profile(text, text) TO authenticated" in " ".join(MIGRATION.split())
assert "profile_updated" in MIGRATION
assert "'changed_fields'" in MIGRATION
assert "raw_user_meta_data" in MIGRATION
assert "Name must contain between 1 and 120 characters" in MIGRATION
assert "An active account is required to change account identity" in MIGRATION
assert "'email_change_requested'" in MIGRATION
assert "NEW.email_change IS NOT NULL" in MIGRATION
assert "pg_catalog.btrim(NEW.email_change) <> ''" in MIGRATION
assert "Confirmed Auth email was not projected to the profile" in (ROOT / "tools/test_account_lifecycle_foundation.sql").read_text()
assert "Pending email-change request did not create a privacy-safe audit event" in (ROOT / "tools/test_account_lifecycle_foundation.sql").read_text()
assert "Pending phone-change request did not create a privacy-safe audit event" in (ROOT / "tools/test_account_lifecycle_foundation.sql").read_text()
assert "Unverified user metadata phone unexpectedly changed the trusted profile phone" in (ROOT / "tools/test_account_lifecycle_foundation.sql").read_text()
assert "Confirmed phone change did not create a privacy-safe audit event" in (ROOT / "tools/test_account_lifecycle_foundation.sql").read_text()
assert "FOR UPDATE" in MIGRATION
assert "v_profile.account_status IS DISTINCT FROM 'active'" in MIGRATION
assert "REVOKE ALL ON FUNCTION public.api_update_my_profile(text, text) FROM PUBLIC, anon" in " ".join(MIGRATION.split())

# Android uses the RPC for name only; Supabase Auth owns email and phone confirmation.
assert "interface TacAccountApi" in API
assert "api_update_my_profile" in REMOTE
assert 'auth.updateUser(UpdateAuthEmailRequest(normalized), AppConfig.AUTH_REDIRECT_URL)' in REMOTE
assert "requestAccountEmailChange" in REPOSITORY
assert "pendingAccountEmailChange" in REPOSITORY
assert "updateAccountProfile" in REPOSITORY
assert "pendingEmailChange" in REMOTE
assert "new_email" in REMOTE
assert "Request email change" in SCREEN
assert "Refresh after email verification" in SCREEN
assert "import androidx.compose.foundation.text.KeyboardOptions" in SCREEN
assert "KeyboardType.Phone" in SCREEN
assert "KeyboardType.Email" in SCREEN
assert "normalizedName != user.name" in SCREEN
assert "Mobile verification" in SCREEN
assert "Send SMS verification code" in SCREEN
assert "Verify mobile number" in SCREEN
assert "repository.supportsAccountEditing && !accountBusy" in SCREEN
assert "account audit log" in SCREEN
assert "'profile_updated'" in APP_AUDIT_REPLAY

# Phone changes remain pending in Auth until a phone_change OTP is verified.
assert "NEW.phone_change IS DISTINCT FROM OLD.phone_change" in PHONE_MIGRATION
assert "pg_advisory_xact_lock" in PHONE_MIGRATION
assert "hashtextextended" in PHONE_MIGRATION
assert "This mobile number cannot be used for verification" in PHONE_MIGRATION
assert "Duplicate pending phone-change number was unexpectedly accepted" in (ROOT / "tools/test_account_lifecycle_foundation.sql").read_text()
assert "phone_change_requested" in PHONE_MIGRATION
assert "NEW.phone_confirmed_at IS NULL" in PHONE_MIGRATION
assert "NEW.phone IS DISTINCT FROM OLD.phone" in PHONE_MIGRATION
assert "Mobile number changes require SMS verification" in PHONE_MIGRATION
assert "IF v_phone IS DISTINCT FROM pg_catalog.btrim(coalesce(v_profile.phone, ''))" in PHONE_MIGRATION
assert "'{name}'" in PHONE_MIGRATION
assert "'{phone}'" not in PHONE_MIGRATION
assert "raw_user_meta_data.phone" in PHONE_MIGRATION
assert "phone_confirmed_at" in PHONE_MIGRATION
assert "[89][0-9]{9}" in PHONE_MIGRATION
assert "[89][0-9]{9}" in REMOTE
assert "phone_change" in PHONE_MIGRATION
assert "phone_change text" in REPLAY
assert "phone_confirmed_at timestamptz" in REPLAY
assert "suspend fun requestPhoneChange(phone: String)" in API
assert "suspend fun verifyPhoneChange(phone: String, code: String)" in API
assert "suspend fun resendPhoneChange(phone: String)" in API
assert 'type: String = "phone_change"' in REMOTE
assert "VerifyPhoneChangeRequest(normalized, code)" in REMOTE
assert "verifiedSession.accessToken" in REMOTE
assert "originalAuthUserId" in REMOTE
assert "current.authUserId != originalAuthUserId" in REMOTE
assert "phoneConfirmedAt" in REMOTE
assert "val accessToken: String? = null" in API
assert "val refreshedToken = verified.accessToken ?: current.token" in REPOSITORY
assert "saveElevatedSession(refreshedToken)" in REPOSITORY
assert "tokenHolder.value = updated.token" in REPOSITORY
assert "sessionPublicationGate.transitionIfCurrent(checkedRevision)" in REPOSITORY
assert "verifyAccountPhoneChange" in REPOSITORY
assert "requestAccountPhoneChange" in REPOSITORY
