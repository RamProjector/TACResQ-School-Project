import com.android.build.api.dsl.ApplicationExtension

plugins {
    id("org.jetbrains.kotlin.plugin.compose")
}

// Apply AGP from the root buildscript classpath so patched transitive build-tool
// dependencies are used instead of a separately resolved plugin marker classpath.
apply(plugin = "com.android.application")

val useSupabaseInDebug = providers.gradleProperty("useSupabase").orNull == "true"
val allowCleartextForLocalSupabase =
    providers.gradleProperty("allowCleartextSupabase").orNull == "true"
val supabaseUrl = providers.gradleProperty("supabaseUrl").orNull?.trim()?.takeIf(String::isNotEmpty)
    ?: providers.environmentVariable("SUPABASE_URL").orNull?.trim()?.takeIf(String::isNotEmpty)
    ?: "https://kttguamhznoflzagfutr.supabase.co"
val supabasePublishableKey =
    providers.gradleProperty("supabasePublishableKey").orNull?.trim()?.takeIf(String::isNotEmpty)
        ?: providers.environmentVariable("SUPABASE_PUBLISHABLE_KEY").orNull?.trim()?.takeIf(String::isNotEmpty)
        ?: "sb_publishable_1-_oEKiNRWO0tvEOr5Gr3g_USY07s2g"
fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" 
if (allowCleartextForLocalSupabase && !useSupabaseInDebug) {
    error("Cleartext traffic is permitted only for an explicitly configured Supabase debug build.")
}
val firebaseDebugConfig = file("src/debug/google-services.json")
val firebaseReleaseConfig = file("src/release/google-services.json")
val landmarkMapAsset = file("src/main/assets/tacloban_landmarks.geojson")

// Demo debug builds remain Firebase-free. Supabase QA debug and production release
// use the same private Firebase project, with package-specific clients in each source set.
if (firebaseDebugConfig.isFile || firebaseReleaseConfig.isFile) {
    apply(plugin = "com.google.gms.google-services")
    extensions.configure<com.google.gms.googleservices.GoogleServicesPlugin.GoogleServicesPluginConfig>(
        "googleServices",
    ) {
        missingGoogleServicesStrategy =
            com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy.WARN
    }
}

// Do not process a Firebase client for the demo package; it intentionally has no FCM.
tasks.matching { it.name == "processDebugGoogleServices" }.configureEach {
    if (!useSupabaseInDebug) enabled = false
}

// Supabase QA and production builds must never silently omit Firebase initialization.
tasks.matching { it.name == "preDebugBuild" }.configureEach {
    doFirst {
        check(landmarkMapAsset.isFile && landmarkMapAsset.length() > 0L) {
            "Android builds require app/src/main/assets/tacloban_landmarks.geojson. " +
                "Generate it with tools/landmarks/build_tacloban_landmarks.py before building."
        }
        if (useSupabaseInDebug) {
            check(firebaseDebugConfig.isFile) {
                "Supabase debug requires app/src/debug/google-services.json. " +
                    "Provide FIREBASE_ANDROID_CONFIG_BASE64 through the protected build environment."
            }
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        check(landmarkMapAsset.isFile && landmarkMapAsset.length() > 0L) {
            "Production release requires the generated Tacloban GPS map landmark asset."
        }
        check(firebaseReleaseConfig.isFile) {
            "Production release requires app/src/release/google-services.json. " +
                "Provide FIREBASE_ANDROID_CONFIG_BASE64 through the protected build environment."
        }
    }
}

val releaseSigningConfigured = listOf(
    System.getenv("ANDROID_SIGNING_STORE_FILE"),
    System.getenv("ANDROID_SIGNING_STORE_PASSWORD"),
    System.getenv("ANDROID_SIGNING_KEY_ALIAS"),
    System.getenv("ANDROID_SIGNING_KEY_PASSWORD"),
).all { !it.isNullOrBlank() } && System.getenv("ANDROID_RELEASE_SIGNING_CONFIGURED") == "true"
extensions.configure<ApplicationExtension>("android") {
    namespace = "com.tacresq.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.tacresq.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SUPABASE_URL", buildConfigString(supabaseUrl))
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", buildConfigString(supabasePublishableKey))
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(System.getenv("ANDROID_SIGNING_STORE_FILE")!!)
                storePassword = System.getenv("ANDROID_SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_SIGNING_KEY_PASSWORD")
            }
        }
    }

    val useRenderBridgeInDebug = providers.gradleProperty("useRenderBridge").orNull == "true"
    val routePreviewRequested = providers.gradleProperty("tacresqRoutePreviewEnabled").orNull == "true"
    if (useRenderBridgeInDebug && !useSupabaseInDebug) {
        error("The Render bridge canary requires -PuseSupabase=true; demo mode must never call live services.")
    }

    buildTypes {
        debug {
            // Keep demo and Supabase QA installs side-by-side; demo links must not
            // intercept real Supabase confirmation callbacks.
            applicationIdSuffix = if (useSupabaseInDebug) ".supabase" else ".demo"
            manifestPlaceholders["authRedirectScheme"] =
                if (useSupabaseInDebug) "tacresq" else "tacresq-demo"
            manifestPlaceholders["allowCleartextForLocalSupabase"] = allowCleartextForLocalSupabase.toString()
            buildConfigField("boolean", "USE_FAKE_API", (!useSupabaseInDebug).toString())
            buildConfigField("boolean", "FIREBASE_REQUIRED", useSupabaseInDebug.toString())
            buildConfigField("boolean", "USE_RENDER_BRIDGE", useRenderBridgeInDebug.toString())
            buildConfigField("boolean", "ROUTE_PREVIEW_ENABLED", (routePreviewRequested && useSupabaseInDebug).toString())
        }
        release {
            manifestPlaceholders["authRedirectScheme"] = "tacresq"
            manifestPlaceholders["allowCleartextForLocalSupabase"] = "false"
            buildConfigField("boolean", "USE_FAKE_API", "false")
            buildConfigField("boolean", "FIREBASE_REQUIRED", "true")
            // Keep production on the existing direct-Supabase route until canary QA is signed off.
            buildConfigField("boolean", "USE_RENDER_BRIDGE", "false")
            // A release must explicitly opt in after the private OSRM service is configured.
            buildConfigField("boolean", "ROUTE_PREVIEW_ENABLED", routePreviewRequested.toString())
            isMinifyEnabled = false
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}


// Confirms that the Google Services plugin generated the resources FirebaseInitProvider
// uses to create the default FirebaseApp before the production APK is packaged.
tasks.register("verifyReleaseFirebaseConfiguration") {
    group = "verification"
    description = "Verifies required Firebase resources for the production release variant."
    dependsOn("processReleaseGoogleServices")
    doLast {
        val generatedValues = file("$buildDir/generated/res/processReleaseGoogleServices/values/values.xml")
        check(generatedValues.isFile) {
            "Google Services did not generate release Firebase resources."
        }
        val xml = generatedValues.readText()
        listOf("google_app_id", "project_id", "google_api_key", "gcm_defaultSenderId").forEach { key ->
            check(Regex("<string\\s+name=\\\"$key\\\"").containsMatchIn(xml)) {
                "Release Firebase resources are missing required value: $key"
            }
        }
    }
}

tasks.register("verifySupabaseDebugFirebaseConfiguration") {
    group = "verification"
    description = "Verifies required Firebase resources for the Supabase QA debug variant."
    dependsOn("processDebugGoogleServices")
    doLast {
        val generatedValues = file("$buildDir/generated/res/processDebugGoogleServices/values/values.xml")
        check(generatedValues.isFile) {
            "Google Services did not generate Supabase debug Firebase resources."
        }
        val xml = generatedValues.readText()
        listOf("google_app_id", "project_id", "google_api_key", "gcm_defaultSenderId").forEach { key ->
            check(Regex("<string\\s+name=\\\"$key\\\"").containsMatchIn(xml)) {
                "Supabase debug Firebase resources are missing required value: $key"
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    add("implementation", composeBom)

    add("implementation", "androidx.core:core-ktx:1.19.1")
    add("implementation", "androidx.activity:activity-compose:1.13.0")
    add("implementation", "androidx.compose.foundation:foundation")
    add("implementation", "androidx.compose.material:material-icons-core")
    add("implementation", "androidx.compose.material:material-icons-extended")
    add("implementation", "androidx.compose.material3:material3")
    add("implementation", "androidx.compose.material3.adaptive:adaptive:1.3.0")
    add("implementation", "androidx.compose.material3.adaptive:adaptive-layout:1.3.0")
    add("implementation", "androidx.compose.material3.adaptive:adaptive-navigation:1.3.0")
    add("implementation", "androidx.compose.ui:ui")
    add("implementation", "androidx.compose.ui:ui-graphics")
    add("implementation", "androidx.compose.ui:ui-tooling-preview")

    add("implementation", "androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    add("implementation", "androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.0")
    add("implementation", "androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    add("implementation", "androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    add("implementation", "androidx.datastore:datastore-preferences:1.3.0")
    add("implementation", "androidx.work:work-runtime-ktx:2.12.0")

    add("implementation", "com.google.code.gson:gson:2.15.0")
    add("implementation", "com.googlecode.libphonenumber:libphonenumber:9.0.45")
    add("implementation", "com.squareup.retrofit2:retrofit:3.0.0")
    add("implementation", "com.squareup.retrofit2:converter-gson:3.0.0")
    add("implementation", "com.squareup.okhttp3:logging-interceptor:5.5.1")

    add("implementation", "com.google.android.gms:play-services-location:21.4.0")
    add("implementation", "com.google.android.play:integrity:1.6.0")
    // Firebase project configuration is supplied per environment; no credentials are committed.
    add("implementation", "com.google.firebase:firebase-messaging:26.0.1")
    // Open-source vector renderer; OpenFreeMap supplies the Liberty style without an API key.
    add("implementation", "org.maplibre.gl:android-sdk-opengl:13.7.1")
    // Embedded, on-device Valhalla routing. The 0.6.6 POM publishes these API types
    // with runtime scope, so pin the required compile dependencies explicitly.
    add("implementation", "io.github.rallista:valhalla-mobile:0.6.6")
    add("implementation", "io.github.rallista:valhalla-models-config:0.6.0")
    add("implementation", "io.github.rallista:valhalla-models:0.6.0")
    add("implementation", "com.squareup.moshi:moshi-kotlin:1.15.1")
    add("implementation", "com.squareup.moshi:moshi-adapters:1.15.1")
    add("implementation", "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    add("implementation", "org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")

    add("implementation", "androidx.core.locationbutton:locationbutton:1.0.0-alpha01")
    add("implementation", "androidx.core.locationbutton:locationbutton-compose:1.0.0-alpha01")

    add("testImplementation", "junit:junit:4.13.2")
    add("testImplementation", "com.squareup.okhttp3:mockwebserver:5.5.1")
    add("testImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    add("androidTestImplementation", composeBom)
    add("androidTestImplementation", "androidx.compose.ui:ui-test-junit4")
    add("androidTestImplementation", "androidx.test.ext:junit:1.2.1")
    add("androidTestImplementation", "androidx.test.espresso:espresso-core:3.6.1")
    add("debugImplementation", "androidx.compose.ui:ui-tooling")
    add("debugImplementation", "androidx.compose.ui:ui-test-manifest")
}
