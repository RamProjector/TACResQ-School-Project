#!/usr/bin/env python3
"""Static contract checks for the Android Profile > Security screen."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
profile = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
totp = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/TotpSettingsSection.kt").read_text()

security = profile.split('"Security" -> {', 1)[1].split('"App settings" ->', 1)[0]

checks = {
    "Profile Security presents a dedicated account-protection overview": (
        '"Account protection"' in security
        and '"Authenticator verification"' in security
        and "Manage the authenticator verification used to protect your sign-in." in security
    ),
    "TOTP settings are shown only when the configured backend supports them": (
        "if (repository.supportsTotp)" in security
        and "TotpSettingsSection(repository = repository, accountId = user.id)" in security
        and "val supportsTotp: Boolean get() = api is TacMfaApi" in repository
    ),
    "TOTP retains verified-factor and pending-factor safeguards": (
        "pendingTotpFactorToCancel" in totp
        and "selectedVerifiedTotpFactor" in totp
        and "Keep this key private" in totp
    ),
    "notification controls remain in App settings, not Profile Security": (
        '"App settings" -> {' in profile
        and "onRequestNotificationPermission()" in profile
        and "notificationsEnabled" in profile
        and "notificationsEnabled" not in security
        and "onRequestNotificationPermission" not in security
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
