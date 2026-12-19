plugins {
    // com.android.library, the source roots of :common and :composeApp, the lint settings:
    // build-logic/.../AndroidLintOnlyConventionPlugin.kt
    id("fibersocial.android-lint-only")
}

android {
    namespace = "com.myhobbyislearning.fibersocial.lintshared"
}

// Lint resolves the shared source against this classpath. The project dependencies bring the api
// dependencies of both modules (Compose, Ktor core, kotlinx-datetime, icons, Coil) and the
// generated Compose Resources accessors. The rest list the implementation dependencies of
// :common and :composeApp for commonMain and androidMain (src/common/logic/build.gradle.kts and
// src/common/compose/build.gradle.kts); keep them in step.
dependencies {
    implementation(project(":common"))
    implementation(project(":composeApp"))
    implementation(libs.ksoup)
    implementation(libs.jetbrains.markdown)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.compose.ui.backhandler)
    implementation(libs.androidx.activity.compose)
    // The version :app declares. Without it, Compose pulls lifecycle-runtime 2.9.4, whose lint
    // checks use an API that this lint version lacks, and lint reports ObsoleteLintCustomCheck.
    // :app lint on main sees 2.10.0, so this gives the shared source the same classpath.
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
}
