#!/usr/bin/env python3
"""Contract checks for Firebase initialization in production Android builds."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
root_gradle = (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
app_gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
application = (ROOT / "app/src/main/java/com/tacresq/app/TacResqApp.kt").read_text(encoding="utf-8")
coordinator = (ROOT / "app/src/main/java/com/tacresq/app/notifications/PushTokenCoordinator.kt").read_text(encoding="utf-8")
workflow = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
setup = (ROOT / "docs/FCM_SETUP.md").read_text(encoding="utf-8")

checks = {
    "Google Services plugin is pinned in the root build classpath":
        'classpath("com.google.gms:google-services:4.6.0")' in root_gradle,
    "Firebase JSON config cannot be committed accidentally":
        "**/google-services.json" in (ROOT / ".gitignore").read_text(encoding="utf-8"),
    "Google Services plugin is applied when the release-only config exists":
        'file("src/release/google-services.json")' in app_gradle
        and 'apply(plugin = "com.google.gms.google-services")' in app_gradle,
    "Firebase-free debug variants remain supported":
        'buildConfigField("boolean", "FIREBASE_REQUIRED", "false")' in app_gradle
        and "PushTokenCoordinator" in setup and "Firebase-free demo and Supabase debug builds safely no-op" in setup,
    "Production release requires Firebase config before packaging":
        'it.name == "preReleaseBuild"' in app_gradle
        and "Production release requires app/src/release/google-services.json" in app_gradle
        and 'buildConfigField("boolean", "FIREBASE_REQUIRED", "true")' in app_gradle,
    "Release Firebase resources have a dedicated verification task":
        'tasks.register("verifyReleaseFirebaseConfiguration")' in app_gradle
        and "processReleaseGoogleServices" in app_gradle
        and all(key in app_gradle for key in ("google_app_id", "project_id", "google_api_key", "gcm_defaultSenderId")),
    "Application startup requires the default Firebase app in production":
        "BuildConfig.FIREBASE_REQUIRED" in application
        and "FirebaseApp.getInstance()" in application,
    "FCM registration still checks initialized Firebase apps":
        "FirebaseApp.getApps(appContext).isNotEmpty()" in coordinator,
    "CI materializes the protected release config without printing it":
        "FIREBASE_ANDROID_RELEASE_CONFIG_BASE64" in workflow
        and "app/src/release/google-services.json" in workflow
        and "base64 --decode" in workflow,
    "CI validates the production application ID in the Firebase config":
        '"com.tacresq.app"' in workflow and "project_info" in workflow,
    "CI verifies generated Firebase resources before release assembly":
        "./gradlew --no-daemon verifyReleaseFirebaseConfiguration" in workflow,
    "CI removes the temporary Firebase config":
        "Remove Firebase Android release config" in workflow
        and "rm -f app/src/release/google-services.json" in workflow,
    "Setup docs distinguish Android config from server credentials":
        "FIREBASE_ANDROID_RELEASE_CONFIG_BASE64" in setup
        and "GOOGLE_APPLICATION_CREDENTIALS" in setup
        and "not the Firebase service-account JSON used by Render's" in setup,
}

failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} Android Firebase configuration contract check(s) failed")
print(f"Android Firebase release configuration contract OK: {len(checks)} checks.")
