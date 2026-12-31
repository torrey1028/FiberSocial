plugins {
    // Kotlin Multiplatform, Android library settings, source roots: build-logic/.../KmpLibraryConventionPlugin.kt
    id("fibersocial.kmp-library")
    id("fibersocial.compose-multiplatform")
    // Jacoco report of the debug unit tests (android-build.yml gates it): debugUnitTestCoverageReport.
    id("fibersocial.android-coverage-report")
}

kotlin {
    android {
        namespace = "com.myhobbyislearning.fibersocial.composeapp"
        // Compose Resources ship as Android assets, and its context provider comes from a merged manifest.
        androidResources { enable = true }
    }

    // The framework the Xcode project (src/platform/ios) embeds via the
    // embedAndSignAppleFrameworkForXcode build phase. Static: single consumer, no
    // dynamic-framework embedding needed. :common links in transitively.
    fiberSocial.iosFramework("ComposeApp")

    sourceSets {
        // Source directories: gradle/source-roots.properties (added by the convention plugin).
        commonMain {
            dependencies {
                api(project(":common"))
                api(libs.compose.runtime)
                api(libs.compose.foundation)
                api(libs.compose.material3)
                api(libs.compose.ui)
                implementation(libs.compose.components.resources)
                // The shared back handler (ui/AppBackHandler.kt).
                implementation(libs.navigationevent.compose)
                // Final release of the KMP icons artifact (discontinued upstream; the icons
                // are plain ImageVectors, independent of the Compose version). Newer
                // material3 no longer pulls icons in transitively. api: the app module's
                // MainActivity also renders icons.
                api(libs.compose.material.icons.core)
                api(libs.coil.compose)
            }
        }
        androidMain {
            dependencies {
                // Image picker actual (rememberLauncherForActivityResult).
                implementation(libs.androidx.activity.compose)
            }
        }
        iosMain {
            dependencies {
                // Coil has no built-in network fetcher; on iOS it rides the Ktor 3 Darwin
                // engine :common already uses (Android keeps its OkHttp fetcher in :app).
                implementation(libs.coil.network.ktor3)
            }
        }
        commonTest {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        androidHostTest {
            dependencies {
                implementation(libs.junit)
                implementation(libs.robolectric)
                // Test-only: FeedScreenNavTest builds a real RavelryApiClient over a
                // MockEngine so it can drive FeedScreen with the real view models.
                implementation(libs.ktor.client.mock)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                // androidx version matching the Compose version CMP 1.13.0 pins.
                implementation(libs.compose.ui.test.junit4)
                // Registers the test ComponentActivity that createAndroidComposeRule launches.
                implementation(libs.compose.ui.test.manifest)
            }
        }
    }
}

compose.resources {
    packageOfResClass = "com.myhobbyislearning.fibersocial.composeapp.resources"
    // Compose's resource-file discovery is hardcoded to <projectDir>/src/<sourceSet>/
    // composeResources — it isn't derived from kotlin.srcDirs at all, so the source
    // roots in gradle/source-roots.properties don't help here.
    // customDirectory is the plugin's own escape hatch for a relocated source set.
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(provider { file("commonMain/composeResources") }),
    )
}

tasks.withType<Test>().configureEach {
    // Gradle starts a test JVM with a 512 MB heap unless told otherwise. One JVM runs every test
    // class of the module, and Robolectric keeps one sandbox per SDK it has seen: it loads that
    // SDK's framework resources (ShadowArscApkAssets9) and does not release them while the JVM
    // lives. The live heap at the end of a full run was about 420 MB of the 512 MB, so a run that
    // saw one more SDK or one more big sandbox ran out of memory, in whichever class came
    // next (FontScaleFitTest, which loads four SDKs, hit it twice in CI).
    maxHeapSize = "2g"
    // robolectric.properties pins the Robolectric SDK to 26. The tests ran on SDK 26 (the minSdk)
    // under AGP 8, which set the unit-test targetSdk to the minSdk. AGP 9 sets it to the compileSdk
    // (37), which Robolectric cannot run on Java 17, and tests that pass on 26 fail on 33 and above.
    // The KMP androidHostTest source set does not put a resources directory on the test classpath,
    // so add it here.
    // AGP sets the classpath after this block runs, so add the directory when the task starts.
    val robolectricConfig = files("../../platform/android/composeApp/androidUnitTest/resources")
    doFirst { classpath += robolectricConfig }
    // The doFirst above runs after Gradle fingerprints the inputs, so declare the file as an input
    // too. Then editing sdk= re-runs the tests and invalidates the build cache.
    inputs.files(robolectricConfig)
        .withPropertyName("robolectricConfig")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// A passing Kotlin/Native test prints nothing by default, so the "SKIPPED (no keychain)"
// lines the keychain tests write (IosKeyValueStoresTest) would never reach the CI log.
// All :composeApp K/N test stdout now reaches the public CI log, so iosTest must never
// print real-looking user data.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging { showStandardStreams = true }
}
