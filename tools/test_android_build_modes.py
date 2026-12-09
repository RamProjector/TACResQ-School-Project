#!/usr/bin/env python3
"""Contract checks that CI publishes unmistakably separate demo and real-backend APKs."""
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
gradle = (ROOT / "app/build.gradle.kts").read_text()
config = (ROOT / "app/src/main/java/com/tacresq/app/AppConfig.kt").read_text()
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
debug_manifest = (ROOT / "app/src/debug/AndroidManifest.xml").read_text()
workflow = (ROOT / ".github/workflows/ci.yml").read_text()
real_backend_workflow = (ROOT / ".github/workflows/build-real-backend-apk.yml").read_text()
test_apk_workflow = (ROOT / ".github/workflows/build-test-apk.yml").read_text()
readme = (ROOT / "README.md").read_text()
app_root = (ROOT / "app/src/main/java/com/tacresq/app/ui/AppRoot.kt").read_text()
requester = (ROOT / "app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
qa_guide = ROOT / "docs/SUPABASE_TESTING.md"

checks = {
    "debug demo mode is the default unless Supabase is requested":
        'providers.gradleProperty("useSupabase").orNull == "true"' in gradle
        and 'buildConfigField("boolean", "USE_FAKE_API", (!useSupabaseInDebug).toString())' in gradle,
    "Supabase URL and publishable key are configurable without editing source": 
        'providers.gradleProperty("supabaseUrl")' in gradle
        and 'providers.gradleProperty("supabasePublishableKey")' in gradle
        and 'BuildConfig.SUPABASE_URL' in config
        and 'BuildConfig.SUPABASE_PUBLISHABLE_KEY' in config,
    "local HTTP is opt-in only for Supabase debug builds": 
        'providers.gradleProperty("allowCleartextSupabase")' in gradle
        and 'if (allowCleartextForLocalSupabase && !useSupabaseInDebug)' in gradle
        and 'android:usesCleartextTraffic="${allowCleartextForLocalSupabase}"' in manifest
        and 'manifestPlaceholders["allowCleartextForLocalSupabase"] = "false"' in gradle
        and 'usesCleartextTraffic="true"' not in debug_manifest,
    "adaptive history scopes focus and keyboard handling and chooses role-aware headers": 
        'val focusManager = LocalFocusManager.current' in app_root
        and 'val keyboardController = LocalSoftwareKeyboardController.current' in app_root
        and 'eyebrow = if (role == Role.REQUESTER) "REQUEST HISTORY" else "INCIDENT HISTORY"' in app_root
        and 'title = if (role == Role.REQUESTER) "Your requests" else "Your responses"' in app_root
        and 'onIncidentSelectionConsumed()' in app_root,
    "requester location-pin details retain their card and accessibility label": 
        'import androidx.compose.ui.semantics.contentDescription' in requester
        and 'private fun LocationFixCard' in requester
        and 'contentDescription = if (activeIncidentHasValidPin)' in requester,
    "release always disables the fake backend":
        'buildConfigField("boolean", "USE_FAKE_API", "false")' in gradle,
    "demo and Supabase debug APKs can be installed side by side":
        'applicationIdSuffix = if (useSupabaseInDebug) ".supabase" else ".demo"' in gradle,
    "demo build uses a distinct callback scheme":
        'if (useSupabaseInDebug) "tacresq" else "tacresq-demo"' in gradle
        and 'android:scheme="${authRedirectScheme}"' in (ROOT / "app/src/main/AndroidManifest.xml").read_text(),
    "Supabase debug and release retain the configured callback scheme":
        'manifestPlaceholders["authRedirectScheme"] = "tacresq"' in gradle,
    "CI builds demo debug APK and runs all debug verification tasks in one Gradle invocation":
        "Build demo APK and run debug verification tasks" in workflow
        and "./gradlew --build-cache assembleDebug testDebugUnitTest assembleDebugAndroidTest lintDebug" in workflow,
    "CI separately builds and verifies the Supabase debug APK":
        "Build and verify Supabase-mode debug APK" in workflow
        and "./gradlew --build-cache assembleDebug verifySupabaseDebugFirebaseConfiguration -PuseSupabase=true" in workflow,
    "CI verifies production Firebase resources before building the release APK":
        "Verify production Firebase resources and build release APK" in workflow
        and "./gradlew --build-cache verifyReleaseFirebaseConfiguration assembleRelease" in workflow,
    "manual APK workflows install the compileSdk 37.2 platform only when missing":
        all('platforms;android-37.2' in source and 'Install missing Android SDK components' in source for source in (real_backend_workflow, test_apk_workflow)),
    "manual APK workflows generate the required GPS map asset and preserve incremental build outputs":
        all('build_tacloban_landmarks.py' in source and 'tacloban_landmarks.geojson' in source and 'clean assembleDebug' not in source for source in (real_backend_workflow, test_apk_workflow)),
    "real-backend manual APK validates and cleans protected Firebase configuration":
        'secrets.FIREBASE_ANDROID_CONFIG_BASE64' in real_backend_workflow
        and 'com.tacresq.app.supabase' in real_backend_workflow
        and 'Remove temporary Firebase Android configuration' in real_backend_workflow,
    "manual demo APK remains separate from live Supabase":
        './gradlew --build-cache assembleDebug' in test_apk_workflow
        and 'FakeTacApi' in test_apk_workflow,
    "CI publishes distinct artifact names":
        "tacresq-demo-debug.apk" in workflow and "tacresq-supabase-debug.apk" in workflow,
    "release artifact remains clearly labeled":
        "tacresq-release.apk" in workflow,
    "unsigned release output is collected when signing is not configured":
        "app-release-unsigned.apk" in workflow and "if [ ! -f \"$RELEASE_APK\" ]" in workflow,
    "README explains how to build real-backend debug mode":
        "./gradlew --no-daemon assembleDebug -PuseSupabase=true" in readme,
    "README links the real Supabase QA guide":
        "[Real Supabase testing and QA account setup](docs/SUPABASE_TESTING.md)" in readme and qa_guide.is_file(),
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"{len(failed)} Android build-mode contract check(s) failed")
print(f"Android build-mode contract OK: {len(checks)} checks.")
# Keep the bridge canary contract inside this established CI step so it is
# exercised on pull requests even before workflow-file changes reach main.
subprocess.run([sys.executable, str(ROOT / "tools/test_render_bridge_canary.py")], check=True)
