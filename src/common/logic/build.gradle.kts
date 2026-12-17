import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    // Kotlin Multiplatform, Android library settings, source roots: build-logic/.../KmpLibraryConventionPlugin.kt
    id("fibersocial.kmp-library")
    id("fibersocial.kotlin-serialization")
    id("jacoco")
}

kotlin {
    jvm()
    androidTarget()

    // Exported as an XCFramework for the Xcode project (#117). Static linking:
    // a single consumer, no dynamic-framework embedding needed.
    val xcFramework = XCFramework("FiberSocialCommon")
    fiberSocial.iosFramework("FiberSocialCommon") { xcFramework.add(this) }

    sourceSets {
        // Source directories: gradle/source-roots.properties (added by the convention plugin).
        commonMain {
            dependencies {
                implementation(libs.ksoup)
                implementation(libs.jetbrains.markdown)
                // api: ravelryHttpClient()/ravelryAuthRepository()/ravelryApiClient() expose
                // HttpClient in their signatures, so it must resolve on consumers' classpath.
                api(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                // api: EventSummary/EventDetail expose kotlinx.datetime.LocalDateTime to consumers.
                // 0.7.1 to match the version Compose Multiplatform's material3 pulls in —
                // a lower pin here leaves the iOS framework link with two datetime klibs
                // whose Instant declarations collide (class in 0.6, typealias in 0.7).
                api(libs.kotlinx.datetime)
            }
        }
        commonTest {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
            }
        }
        androidMain {
            dependencies {
                implementation(libs.ktor.client.android)
            }
        }
        iosMain {
            dependencies {
                implementation(libs.ktor.client.darwin)
            }
        }
        jvmMain {
            dependencies {
                // Only used by the jvm() target's `ravelryHttpClient()` actual, which
                // exists solely so :common:jvmTest can compile — the jvm() target isn't
                // shipped. The Android app gets the Android-engine actual below.
                implementation(libs.ktor.client.cio)
            }
        }
    }
}

android {
    namespace = "com.myhobbyislearning.fibersocial.common"
    buildTypes {
        debug {
            enableUnitTestCoverage = true
        }
    }
}

// Jacoco 0.8.13 (the Gradle 8.14 default) misreads the suspend-lambda bytecode of Kotlin 2.5
// and counts its state-machine branches as missed. A newer Jacoco knows that bytecode.
jacoco {
    toolVersion = "0.8.16"
}

// Generates HTML + XML reports.
// CI compares the XML against the last successful main-branch run and fails if coverage dropped.
tasks.register<JacocoReport>("jvmCoverageReport") {
    dependsOn("jvmTest")
    executionData.setFrom(layout.buildDirectory.file("jacoco/jvmTest.exec"))
    sourceDirectories.setFrom(files(fiberSocial.sourceRoot("commonMain")))
    classDirectories.setFrom(
        fileTree(layout.buildDirectory.dir("classes/kotlin/jvm/main")) {
            exclude("**/*\$\$serializer.class")
        }
    )
    reports {
        html.required.set(true)
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jvmCoverageReport/report.xml"))
    }
}
