#!/usr/bin/env python3
"""Static contract checks for the Android Profile > Security workspace."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
profile = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/ProfileScreen.kt").read_text()
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()
devices = (ROOT / "app/src/main/java/com/tacresq/app/ui/MyDevicesPanel.kt").read_text()
totp = (ROOT / "app/src/main/java/com/tacresq/app/ui/profile/TotpSettingsSection.kt").read_text()

security = profile.split('"Security" -> {', 1)[1].split('"App settings" ->', 1)[0]

checks = {
    "Profile Security has a dedicated account-protection overview": (
        '"Account protection"' in security
        and '"Authenticator verification"' in security
        and '"Registered devices"' in security
        and "SecurityCapabilityRow(" in security
    ),
    "TOTP settings are shown only when the configured backend supports them": (
        "if (repository.supportsTotp)" in security
        and "TotpSettingsSection(repository = repository, accountId = user.id)" in security
        and "val supportsTotp: Boolean get() = api is TacMfaApi" in repository
    ),
    "registered-device management is integrated into Profile Security": (
        "if (repository.supportsDeviceSecurity)" in security
        and "MyDevicesPanel(repository = repository, userId = user.id)" in security
        and "val supportsDeviceSecurity: Boolean get() = (api as? TacDeviceSecurityApi)?.supportsDeviceSecurity == true" in repository
        and "val supportsDeviceSecurity: Boolean get() = false" in (ROOT / "app/src/main/java/com/tacresq/app/data/remote/FakeTacApi.kt").read_text()
        and "import com.tacresq.app.ui.MyDevicesPanel" in profile
    ),
    "device management remains backed by owner-scoped repository operations": (
        "repository.myDevices()" in devices
        and "repository.myDeviceEvents(device.deviceId)" in devices
        and "repository.revokeMyDevice(device.deviceId, reason)" in devices
        and "repository.recoverLostDevices(recoveryReason)" in devices
    ),
    "device revocation is not misrepresented as Supabase Auth session termination": (
        "does not end its Supabase Auth session" in security
        and "Sign out in Profile to end the current app session" in security
        and "Supabase Auth sessions were not terminated" in devices
    ),
    "new device registration pause is communicated without implying SOS is blocked": (
        "New device registration is currently paused" in devices
        and "This does not affect SOS or emergency dispatch." in devices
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
}

for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")

failed = [name for name, passed in checks.items() if not passed]
if failed:
    raise SystemExit(f"{len(failed)} Android Profile Security contract check(s) failed")

print(f"Android Profile Security source contract OK: {len(checks)} checks.")
