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
        'file("src/debug/google-services.json")' in app_gradle
        and 'file("src/release/google-services.json")' in app_gradle
        and 'apply(plugin = "com.google.gms.google-services")' in app_gradle,
    "Demo debug remains Firebase-free while Supabase debug requires Firebase":
        'buildConfigField("boolean", "FIREBASE_REQUIRED", useSupabaseInDebug.toString())' in app_gradle
        and 'it.name == "processDebugGoogleServices"' in app_gradle
        and 'it.name == "preDebugBuild"' in app_gradle
        and "Demo debug builds remain Firebase-free" in app_gradle
        and "Supabase QA debug" in setup,
    "Production release requires Firebase config before packaging":
        'it.name == "preReleaseBuild"' in app_gradle
        and "Production release requires app/src/release/google-services.json" in app_gradle
        and 'buildConfigField("boolean", "FIREBASE_REQUIRED", "true")' in app_gradle,
    "Release Firebase resources have a dedicated verification task":
        'tasks.register("verifyReleaseFirebaseConfiguration")' in app_gradle
        and "processReleaseGoogleServices" in app_gradle
        and 'tasks.register("verifySupabaseDebugFirebaseConfiguration")' in app_gradle
        and "processDebugGoogleServices" in app_gradle
        and all(key in app_gradle for key in ("google_app_id", "project_id", "google_api_key", "gcm_defaultSenderId")),
    "Application startup requires the default Firebase app in production":
        "BuildConfig.FIREBASE_REQUIRED" in application
        and "FirebaseApp.getInstance()" in application,
    "FCM registration still checks initialized Firebase apps":
        "FirebaseApp.getApps(appContext).isNotEmpty()" in coordinator,
    "CI materializes the protected config for both Firebase-enabled variants":
        "FIREBASE_ANDROID_CONFIG_BASE64" in workflow
        and "app/src/debug/google-services.json" in workflow
        and "app/src/release/google-services.json" in workflow
        and "base64 --decode" in workflow,
    "CI validates Supabase QA and production application IDs in the Firebase config":
        '"com.tacresq.app"' in workflow
        and '"com.tacresq.app.supabase"' in workflow
        and "project_info" in workflow,
    "CI verifies generated Firebase resources in the grouped Supabase and release Gradle invocations":
        "./gradlew --build-cache assembleDebug verifySupabaseDebugFirebaseConfiguration -PuseSupabase=true" in workflow
        and "./gradlew --build-cache verifyReleaseFirebaseConfiguration assembleRelease" in workflow,
    "CI removes both temporary Firebase source-set configs":
        "Remove temporary Firebase Android configs" in workflow
        and "rm -f app/src/debug/google-services.json app/src/release/google-services.json" in workflow,
    "Setup docs distinguish Android config from server credentials":
        "FIREBASE_ANDROID_CONFIG_BASE64" in setup
        and "GOOGLE_APPLICATION_CREDENTIALS" in setup
        and "not the Firebase service-account JSON used by Render's" in setup,
}

failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} Android Firebase configuration contract check(s) failed")
print(f"Android Firebase release configuration contract OK: {len(checks)} checks.")
