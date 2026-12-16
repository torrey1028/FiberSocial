import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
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
    // 36 required by Coil 3.5; 35+ by the Compose 1.11 artifacts that Compose Multiplatform 1.11 pins.
    compileSdk = 36

    defaultConfig {
        applicationId = "com.myhobbyislearning.fibersocial"
        minSdk = 26
        // Matches compileSdk: targeting 36 opts into edge-to-edge enforcement (Android 15+,
        // no opt-out), handled in MainActivity/SystemBarStyle. Predictive back is NOT opted
        // into (no android:enableOnBackInvokedCallback, no custom OnBackPressedCallback to
        // migrate) — this bump only affects edge-to-edge.
        targetSdk = 36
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

    buildTypes {
        debug {
            // A distinct applicationId, so a debug build installs alongside the
            // Play Store build instead of replacing it. Android scopes every
            // per-app store to the applicationId, so this alone isolates all of
            // the debug build's data — its own /data/data directory (both the
            // plain and the EncryptedSharedPreferences files, the Tink keyset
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
            isMinifyEnabled = false
            // Signs both ./gradlew assembleRelease (APK) and bundleRelease (the .aab Play
            // requires) — the Android application plugin wires bundleRelease to whatever
            // signingConfig is set on this buildType automatically, no separate bundle{}
            // signing config needed.
            releaseSigningConfig?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":common"))
    // Compose ui/material3/coil arrive as api() from :composeApp so both modules
    // stay on the single version set the multiplatform Compose plugin pins.
    implementation(project(":composeApp"))
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.1")
    implementation("androidx.security:security-crypto:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    // OkHttp-backed fetcher for the app-wide Coil ImageLoader (session-cookie interceptor).
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.5.0")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("androidx.work:work-testing:2.9.1")
}
// proof
