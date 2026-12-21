import java.util.Properties

plugins {
    // SDK levels, Java 17, the Kotlin and Compose plugins: build-logic/.../AndroidAppConventionPlugin.kt
    id("fibersocial.android-app")
    // Jacoco report of the debug unit tests (android-build.yml gates it): debugUnitTestCoverageReport.
    id("fibersocial.android-coverage-report")
}

fun gitVersionName(): String {
    val hash = providers.exec { commandLine("git", "rev-parse", "--short", "HEAD") }.standardOutput.asText.get().trim()
    val dirty = providers.exec { commandLine("git", "status", "--porcelain") }.standardOutput.asText.get().trim().isNotEmpty()
    return if (dirty) "1.0.$hash.dirty" else "1.0.$hash"
}

// When the current commit is exactly tagged vMAJOR.MINOR.PATCH (a pushed
// release tag - see release.yml), use that as the real version instead of the
// dev git-hash scheme above, and derive a versionCode that increases
// release-over-release so in-place upgrade installs work.
fun releaseTagVersion(): Triple<Int, Int, Int>? {
    val describe = providers.exec {
        commandLine("git", "describe", "--tags", "--exact-match", "--match", "v[0-9]*.[0-9]*.[0-9]*")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
    val match = Regex("""^v(\d+)\.(\d+)\.(\d+)$""").matchEntire(describe) ?: return null
    val (major, minor, patch) = match.destructured.toList().map {
        it.toIntOrNull() ?: error("Release tag $describe has a component out of Int range")
    }
    // The versionCode packing below gives minor/patch three digits each, so
    // out-of-range components would silently collide with a neighboring
    // version's code (v1.2.1000 == v1.3.0), major >= 2147 overflows Int, and
    // v0.0.0 packs to versionCode 0 which Android rejects. Fail the build
    // instead of shipping a colliding code.
    require(major in 0..2146 && minor in 0..999 && patch in 0..999 && major + minor + patch > 0) {
        "Release tag $describe doesn't fit the versionCode scheme (major <= 2146, minor/patch <= 999, above v0.0.0)"
    }
    return Triple(major, minor, patch)
}

val releaseTag = releaseTagVersion()

val localProps = Properties().also { props ->
    rootProject.file("local.properties").takeIf { it.exists() }
        ?.inputStream()?.use { props.load(it) }
}

android {
    namespace = "com.myhobbyislearning.fibersocial"

    defaultConfig {
        applicationId = "com.myhobbyislearning.fibersocial"
        versionCode = releaseTag?.let { (major, minor, patch) -> major * 1_000_000 + minor * 1_000 + patch } ?: 1
        versionName = releaseTag?.let { (major, minor, patch) -> "$major.$minor.$patch" } ?: gitVersionName()
        buildConfigField("String", "RAVELRY_CLIENT_ID", "\"${localProps.getProperty("ravelry.client_id", "")}\"")
        buildConfigField("String", "RAVELRY_CLIENT_SECRET", "\"${localProps.getProperty("ravelry.client_secret", "")}\"")
    }

    val releaseStoreFile = localProps.getProperty("release.store.file")
    val releaseSigningConfig = if (!releaseStoreFile.isNullOrBlank()) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(releaseStoreFile)
            storePassword = localProps.getProperty("release.store.password")
            keyAlias = localProps.getProperty("release.key.alias")
            keyPassword = localProps.getProperty("release.key.password")
        }
    } else null

    // CI debug builds all share one committed, non-secret debug key, so a newer
    // app-debug artifact updates the installed one (a fresh runner would
    // otherwise generate a new ~/.android/debug.keystore every run). A debug key
    // protects nothing: anyone can sign a debug build. Local builds keep the
    // developer's own ~/.android/debug.keystore, so their installs are unaffected.
    // GitHub Actions sets CI=true. Never reuse this for release signing.
    val ciDebugSigningConfig = if (System.getenv("CI") == "true") {
        signingConfigs.getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    } else null

    buildTypes {
        debug {
            ciDebugSigningConfig?.let { signingConfig = it }
            // A distinct applicationId, so a debug build installs alongside the
            // Play Store build instead of replacing it. Android scopes every
            // per-app store to the applicationId, so this alone isolates all of
            // the debug build's data — its own /data/data directory (both the
            // plain and the Keystore-encrypted prefs files, the Android Keystore key
            // behind them, WorkManager's database), its own notification
            // channels, its own permission grants. Nothing is shared with the
            // store build; the two are unrelated apps as far as the OS cares,
            // and each has to be logged in separately.
            //
            // Safe because nothing in this app hard-codes the package name:
            // the OAuth redirect (fibersocial://auth/callback) is intercepted
            // inside the login WebView rather than by an intent-filter, so it
            // needs no per-app scheme, and the notification deep links are
            // explicit-component PendingIntents. The `namespace` above is
            // deliberately NOT suffixed — it names the Kotlin/R/BuildConfig
            // package, which stays the same in both builds.
            applicationIdSuffix = ".debug"
            // Surfaces in the feedback form's device context (DeviceContext.kt),
            // so a report from the side-by-side debug install says so.
            versionNameSuffix = "-debug"
        }
        release {
            // R8 shrinks, optimises and obfuscates; resource shrinking drops unused resources.
            // Release only: debug stays unminified so logcat and stack traces stay readable.
            // Keep rules: proguard-rules.pro. The mapping file (build/outputs/mapping/release)
            // must ship with every release; release-android.yml uploads it.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Signs both ./gradlew assembleRelease (APK) and bundleRelease (the .aab Play
            // requires) — the Android application plugin wires bundleRelease to whatever
            // signingConfig is set on this buildType automatically, no separate bundle{}
            // signing config needed.
            releaseSigningConfig?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":common"))
    // Compose ui/material3/coil arrive as api() from :composeApp so both modules
    // stay on the single version set the multiplatform Compose plugin pins.
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)
    // OkHttp-backed fetcher for the app-wide Coil ImageLoader (session-cookie interceptor).
    implementation(libs.coil.network.okhttp)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.work.testing)
}
