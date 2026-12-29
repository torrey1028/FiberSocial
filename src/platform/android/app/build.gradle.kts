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
// release tag - see release-android.yml), use that as the real version instead of the
// dev git-hash scheme above, and derive a versionCode that increases
// release-over-release so in-place upgrade installs work.
fun releaseTagVersion(): Pair<String, Int>? {
    val describe = providers.exec {
        commandLine("git", "describe", "--tags", "--exact-match", "--match", "v[0-9]*.[0-9]*.[0-9]*")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
    // Only a final tag (vX.Y.Z) or a both-platform candidate (vX.Y.Z-rc.N) is an Android
    // release. The iOS-only candidate (vX.Y.Z-rc.N-ios) builds like an ordinary dev build.
    if (!Regex("""^v\d+\.\d+\.\d+(-rc\.\d+)?$""").matches(describe)) return null
    // scripts/release_version.sh is the one place that packs the tag into a build
    // number (MAJOR*1_000_000 + MINOR*10_000 + PATCH*100 + RC) and rejects out-of-range
    // parts, so Android, iOS and CI cannot disagree. It exits non-zero on a bad tag.
    val script = rootProject.projectDir.resolve("../../../scripts/release_version.sh").canonicalPath
    val result = providers.exec {
        commandLine("bash", script, describe)
        isIgnoreExitValue = true
    }
    val exitCode = result.result.get().exitValue
    if (exitCode != 0) {
        // A tag from before the new scheme (v1.0.2 and older) checks out and builds as an
        // ordinary dev build. A release run cannot get here: verify-release-tag runs the
        // same script first and fails the run.
        logger.warn("Not using release tag $describe: ${result.standardError.asText.get().trim()}")
        return null
    }
    val fields = result.standardOutput.asText.get().lines()
        .mapNotNull { line -> line.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
        .toMap()
    return fields.getValue("marketing_version") to fields.getValue("build_number").toInt()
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
        versionCode = releaseTag?.second ?: 1
        versionName = releaseTag?.first ?: gitVersionName()
        // True only in the `perf` build type below: turns the `perf ...` timing logs on in a build
        // that is otherwise like release. Never set in debug or release.
        buildConfigField("boolean", "PERF_BUILD", "false")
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
        // A release-like build for measuring start-up and load times (docs/planning/performance.md).
        // It must stay below `release { }`: `initWith` copies the values the release type has at
        // that point, so above it the copy would hold AGP defaults and not be minified. The two
        // R8 properties are also set here, so the copy cannot silently lose them. Like release:
        // minified and resource-shrunk, not debuggable, `profileable` (src/perf manifest). Unlike
        // release: signed with the debug key, installs as the `.debug` id, and turns on the
        // `perf ...` timing lines (`DebugFlags.initPerfLogging`). It turns on nothing else: debug
        // tools, feature flags and all other log lines stay as in release. Not published: no
        // workflow builds it.
        create("perf") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".debug"
            isMinifyEnabled = true
            isShrinkResources = true
            versionNameSuffix = "-perf"
            signingConfig = ciDebugSigningConfig ?: signingConfigs.getByName("debug")
            buildConfigField("boolean", "PERF_BUILD", "true")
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
    // MockEngine for the joined chat room's runtime test: no real Ravelry request.
    testImplementation(libs.ktor.client.core)
    testImplementation(libs.ktor.client.mock)
}
