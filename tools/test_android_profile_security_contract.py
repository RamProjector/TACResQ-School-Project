#!/usr/bin/env python3
"""Static contract checks for Android Profile Security and App settings."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
profile = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
totp = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/TotpSettingsSection.kt").read_text()
password_ui = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/PasswordSettingsSection.kt").read_text()
supabase = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
soft_delete_migration = (ROOT / "supabase/migrations/20261208211825_account_lifecycle_soft_delete.sql").read_text()
admin_lifecycle_ui = (ROOT / "backend/web/src/components/AdminAccountLifecycleControl.tsx").read_text()

security = profile.split('"Security" -> {', 1)[1].split('"App settings" ->', 1)[0]
app_settings = profile.split('"App settings" -> {', 1)[1].split('"Privacy & account" ->', 1)[0]
privacy = profile.split('"Privacy & account" -> {', 1)[1].split('"Safety & guidance" ->', 1)[0]
safety = profile.split('"Safety & guidance" -> {', 1)[1].split("if (showPrivacyPolicyDialog)", 1)[0]
privacy_notice = profile.split("if (showPrivacyPolicyDialog)", 1)[1].split("if (showHelpGuideDialog)", 1)[0]
security_overview = security.split("if (repository.supportsPasswordChange)", 1)[0]
appearance_settings = app_settings.split('"Notifications"', 1)[0]

checks = {
    "Profile Security uses a dedicated Material 3 overview and grouped sign-in controls": (
        '"Sign-in methods"' in security
        and '"Authenticator"' in security
        and '"Password"' in security
        and "SecurityCapabilityRow(" in security
        and "PasswordSettingsSection(repository = repository, accountId = user.id)" in security
        and "TotpSettingsSection(repository = repository, accountId = user.id)" in security
    ),
    "Safety and guidance sections use a flat reading hierarchy": (
        '"Safety & guidance" -> {' in profile
        and 'ProfileInfoCard {' not in profile.split('"Safety & guidance" -> {', 1)[1].split('\n                            }', 1)[0]
        and 'Text("Emergency response"' in profile
        and 'Text("Location awareness"' in profile
        and 'Text("Protect personal information"' in profile
        and 'Text("Open emergency operation guide")' in profile
    ),
    "Profile overview identity header is not wrapped in a decorative card": (
        "Card(" not in profile
        and "CardDefaults" not in profile
        and "private fun ProfileInfoCard" not in profile
        and "StatusPill(user.role.label" in profile
        and "Text(user.email" in profile
    ),
    "Account and App settings use flat section grouping instead of full-page cards": (
        'ProfileInfoCard {' not in profile.split('"Account" -> {', 1)[1].split('"Security" -> {', 1)[0]
        and 'ProfileInfoCard {' not in app_settings
        and 'HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)' in app_settings
        and '.selectable(' in app_settings
        and "Role.RadioButton" in app_settings
        and "ThemeMode.entries" in app_settings
        and "Surface(" in app_settings
        and 'notificationsEnabled' in app_settings
    ),
    "Security capability summary and appearance guidance avoid nested cards": (
        "SecurityCapabilityRow(" in security_overview
        and "ProfileInfoCard(" not in security_overview
        and "MaterialTheme.typography.bodySmall" in appearance_settings
        and "ThemeMode.entries" in appearance_settings
        and "Surface(" in appearance_settings
        and ".selectable(" in appearance_settings
    ),
    "signed-in password changes use the current session and provider MFA assurance": (
        "val supportsPasswordChange: Boolean get() = api is TacPasswordRecoveryApi" in repository
        and "suspend fun updateSignedInPassword(password: String): Result<Unit>" in repository
        and "mfaApi.requiresMfaForSession(accessToken)" in repository
        and "passwordApi.updatePassword(accessToken, password)" in repository
        and "override suspend fun updatePassword(accessToken: String, password: String)" in supabase
        and '@PUT("auth/v1/user")' in supabase
    ),
    "password UI validates confirmation and clears secrets after success": (
        "password.length >= 8" in password_ui
        and "confirmation == password" in password_ui
        and 'feedback = "Password updated successfully."' in password_ui
        and 'password = ""' in password_ui
        and "rememberSaveable" not in password_ui
    ),
    "account and phone verification feedback is announced to accessibility services": (
        profile.count("modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }") >= 2
        and "phoneFeedback?.let" in profile
        and "accountFeedback?.let" in profile
    ),
    "password and authenticator feedback is announced to accessibility services": (
        "LiveRegionMode.Polite" in password_ui
        and "LiveRegionMode.Assertive" in totp
        and "LiveRegionMode.Polite" in totp
    ),
    "TOTP settings are shown only when the configured backend supports them": (
        "if (repository.supportsTotp)" in security
        and "TotpSettingsSection(repository = repository, accountId = user.id)" in security
        and "val supportsTotp: Boolean get() = api is TacMfaApi" in repository
    ),
    "Security overview uses Material 3 theme roles and accurate backend capability labels": (
        "MaterialTheme.typography.titleMedium" in security
        and "MaterialTheme.colorScheme.secondaryContainer" in profile
        and '"Supported"' in profile
        and '"Unavailable"' in profile
        and '"Change your TACResQ sign-in password."' in security
        and '"Add or manage an authenticator app for two-step verification."' in security
    ),
    "password form uses persistent inline guidance without decorative card framing": (
        "Card(" not in password_ui
        and "CardDefaults" not in password_ui
        and "Icons.Outlined.Security" not in password_ui
        and '"Use at least 8 characters."' in password_ui
        and '"Re-enter the new password to confirm."' in password_ui
    ),
    "password and authenticator settings use the same flat security hierarchy": (
        "Card(" not in password_ui
        and "Card(" not in totp
        and "CardDefaults" not in password_ui
        and "CardDefaults" not in totp
        and "Authenticator verification" in totp
        and "Change password" in password_ui
    ),
    "authenticator state and setup key use Material 3 tonal surfaces": (
        "TotpStatusChip(\"Enabled\"" in totp
        and "TotpStatusChip(\"Disabled\"" in totp
        and "TotpStatusChip(\"Setup incomplete\"" in totp
        and "MaterialTheme.colorScheme.surfaceContainerHigh" in totp
        and "MaterialTheme.shapes.medium" in totp
    ),
    "TOTP retains verified-factor and pending-factor safeguards": (
        "pendingTotpFactorToCancel" in totp
        and "selectedVerifiedTotpFactor" in totp
        and "verified.size == 1" in totp
        and "No authenticator is preselected when multiple are linked." in totp
        and "Keep this key private" in totp
    ),
    "multiple authenticators use an accessible single-selection control": (
        "Modifier" in totp
        and ".selectable(" in totp
        and "Role.RadioButton" in totp
        and "RadioButton(" in totp
        and "selectedVerifiedFactorId = factor.id" in totp
    ),
    "password visibility uses accessible icon controls": (
        "IconButton(" in password_ui
        and "Icons.Outlined.Visibility" in password_ui
        and "Icons.Outlined.VisibilityOff" in password_ui
        and '"Show new password"' in password_ui
        and '"Hide password confirmation"' in password_ui
    ),
    "notification controls remain in App settings, not Profile Security": (
        '"App settings" -> {' in profile
        and "onRequestNotificationPermission()" in profile
        and "notificationsEnabled" in profile
        and "notificationsEnabled" not in security
        and "onRequestNotificationPermission" not in security
    ),
    "App settings use Material 3 appearance guidance and truthful notification permission actions": (
        '"Appearance"' in app_settings
        and '"Choose how TACResQ looks on this device."' in app_settings
        and '"Follows your Android display theme."' in app_settings
        and '"Keeps the app in light appearance."' in app_settings
        and '"Keeps the app in dark appearance."' in app_settings
        and ".selectable(" in app_settings
        and "Role.RadioButton" in app_settings
        and "ThemeMode.entries" in app_settings
        and "Surface(" in appearance_settings
        and "FilterChip(" not in app_settings
        and '"Allowed"' in app_settings
        and '"Blocked"' in app_settings
        and '"Manage notification permission"' in app_settings
        and '"Enable notifications"' in app_settings
        and "onOpenNotificationSettings()" in app_settings
        and "onRequestNotificationPermission()" in app_settings
        and "androidx.compose.material3.Switch(" not in app_settings
        and '"Android is blocking notifications. Enable permission to receive response and account updates."' in app_settings
        and '"Notification access is controlled by Android. TACResQ cannot override a permission denied in system settings."' not in app_settings
        and "Surface(" not in app_settings.split('"Notifications"', 1)[1]
    ),
    "Profile destinations retain adaptive list-detail navigation and Back behavior": (
        "NavigableListDetailPaneScaffold(" in profile
        and "rememberListDetailPaneScaffoldNavigator<String>" in profile
        and "defaultBackBehavior = BackNavigationBehavior.PopUntilContentChange" in profile
        and "navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, page.key)" in profile
        and "navigator.navigateTo(ListDetailPaneScaffoldRole.List, null)" in profile
        and '"Back to Profile"' in profile
        and "val wideWindow = windowSizeClass.minWidthDp >= 840 && !compactHeight" in profile
    ),
    "Profile subpages use a compact navigation and privacy hierarchy": (
        '"PROFILE", style = MaterialTheme.typography.labelMedium' not in profile
        and "selectedPage," in profile
        and "style = MaterialTheme.typography.titleLarge" in profile
        and 'style = MaterialTheme.typography.titleLarge' in privacy
        and "MaterialTheme.colorScheme.primaryContainer" not in privacy
        and '"Your information in TACResQ"' in privacy
        and "modifier = Modifier.size(44.dp)" not in privacy
        and '"Choose a section to view its settings."' not in profile
        and "private fun PrivacySummaryRow" in profile
        and "icon: androidx.compose.ui.graphics.vector.ImageVector" in profile
    ),
    "Privacy information rows avoid nested card and icon surfaces": (
        "private fun PrivacySummaryRow" in profile
        and "private fun GuidanceItem" in profile
        and "Surface(" not in profile.split("private fun PrivacySummaryRow", 1)[1].split("private fun SecurityCapabilityRow", 1)[0]
        and "androidx.compose.material3.Icon(" in profile.split("private fun PrivacySummaryRow", 1)[1].split("private fun GuidanceItem", 1)[0]
    ),
    "Privacy and account explains Admin-controlled soft deletion without requester submission": (
        '"Account access"' in privacy
        and 'An authorized TACRU administrator can mark an account as deleted' in privacy
        and 'Auth identity, profile, and related TACResQ records remain in the database' in privacy
        and 'terminal in the Admin lifecycle workflow' in privacy
        and 'Request account deletion' not in profile
        and 'Submit request' not in profile
        and 'Withdraw request' not in profile
        and 'AccountDeletionRequest' not in profile
        and 'supportsAccountDeletionRequests' not in repository
        and 'TacAccountDeletionApi' not in supabase
        and 'api_request_account_deletion' not in supabase
        and 'api_my_account_deletion_request' not in supabase
        and 'api_withdraw_account_deletion_request' not in supabase
    ),
    "soft deletion is terminal, access-blocking, audited, and retains database records": (
        "ADD COLUMN deleted_at timestamptz" in soft_delete_migration
        and "ADD COLUMN deleted_by bigint" in soft_delete_migration
        and "ADD COLUMN deletion_reason text" in soft_delete_migration
        and "account_status IN ('active', 'suspended', 'deleted')" in soft_delete_migration
        and "account_soft_deleted" in soft_delete_migration
        and "private.tacresq_require_admin_mfa()" in soft_delete_migration
        and "NOT private.tacresq_current_account_active()" in soft_delete_migration
        and "DELETE FROM auth.users" not in soft_delete_migration
        and "DELETE FROM public.profiles" not in soft_delete_migration
        and "Soft-deleted accounts are terminal and cannot be reactivated" in soft_delete_migration
        and "profile and related records are retained" in soft_delete_migration
        and 'setAdminAccountStatus(profileId, status, next, reason.trim())' in admin_lifecycle_ui
        and 'confirmation !== "DELETE"' in admin_lifecycle_ui
        and "database records were retained" in admin_lifecycle_ui
    ),
    "privacy notice contains no public deletion-request route or submission control": (
        "account-deletion=1" not in profile
        and "Open deletion webpage" not in profile
        and "submit and track a request" not in privacy_notice
        and "Retention and account status" in privacy_notice
        and "Soft deletion disables account access without physically deleting" in privacy_notice
    ),
    "privacy notice explains data purposes, location, rights, and gaps without unsupported retention or encryption claims": (
        '"Information TACResQ handles"' in privacy_notice
        and '"Why this information is used"' in privacy_notice
        and '"Location awareness"' in privacy_notice
        and '"Your privacy rights"' in privacy_notice
        and '"Retention and account status"' in privacy_notice
        and '"This in-app notice does not publish a specific retention period' in privacy_notice
        and 'The applicable lawful basis and any additional uses must be explained' in privacy_notice
        and 'Soft deletion disables account access without physically deleting' in privacy_notice
        and '"Data is transmitted over encrypted channels"' not in privacy_notice
        and '"retained strictly for official emergency response logs and audit compliance."' not in privacy_notice
    ),
    "Safety guidance covers emergency, requester, responder, location, privacy, and support topics": (
        '"Emergency and app guidance"' in safety
        and '"Emergency response"' in safety
        and '"Location awareness"' in safety
        and '"Protect personal information"' in safety
        and '"Immediate danger"' in safety
        and '"Confirm your location"' in safety
        and '"Location sharing"' in safety
        and '"Personal information"' in safety
        and '"Open emergency operation guide"' in safety
        and "showHelpGuideDialog = true" in safety
        and '"Using emergency requests"' in profile
        and '"After submitting"' in profile
        and '"Location accuracy and sharing"' in profile
        and '"Responder and driver use"' in profile
        and '"Getting assistance"' in profile
        and '"Safety & guidance"' in profile
        and '"Safety & help"' not in profile
    ),
    "Profile identity uses a tonal Material 3 surface and accessible visual hierarchy": (
        "shape = MaterialTheme.shapes.extraLarge" in profile
        and "MaterialTheme.colorScheme.surfaceContainerHigh" in profile
        and "modifier = Modifier.size(56.dp)" in profile
        and "StatusPill(user.role.label" in profile
    ),
    "Profile detail headings pair Material 3 icon treatment with section descriptions": (
        "val selectedPageDetails = profilePages.firstOrNull { it.key == selectedPage }" in profile
        and "MaterialTheme.colorScheme.secondaryContainer" in profile
        and "MaterialTheme.typography.titleLarge" in profile
        and "selectedPageDetails?.description" in profile
    ),
    "Account edit actions adapt to compact screens and preserve provider verification": (
        "private fun ProfileEditAction(" in profile
        and "compact: Boolean" in profile
        and "modifier = Modifier.size(48.dp)" in profile
        and "IconButton(" in profile
        and "TextButton(" in profile
        and "compact = windowSizeClass.minWidthDp < 600" in profile
        and 'label = "Edit mobile"' in profile
        and 'label = "Edit email"' in profile
        and "phoneEditOriginal" in profile
        and "phoneEditMode" in profile
        and "emailEditMode" in profile
        and "repository.requestAccountPhoneChange(normalizedPhone.orEmpty())" in profile
        and "repository.verifyAccountPhoneChange(pendingPhone.orEmpty(), phoneOtpCode)" in profile
        and "repository.requestAccountEmailChange(accountEmail.trim())" in profile
        and "pendingEmail == null" in profile
    ),
    "Safety guidance covers connectivity, field-unit use, and account security without inventing location controls": (
        'Text("Notifications and connection"' in profile
        and 'Text("Responder and driver use"' in profile
        and 'GuidanceItem("Account safety"' in profile
        and "Sharing depends on the active response flow and Android permission state." in profile
        and "Stop sharing when it is no longer needed." not in profile
    ),
    "device-security inventory is not included in Profile Security": (
        "MyDevicesPanel" not in security
        and "Registered devices" not in security
        and "supportsDeviceSecurity" not in security
        and "MyDevicesPanel" not in profile
    ),
}

for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")

failed = [name for name, passed in checks.items() if not passed]
if failed:
    raise SystemExit(f"{len(failed)} Android Profile Security contract check(s) failed")

print(f"Android Profile Security source contract OK: {len(checks)} checks.")
