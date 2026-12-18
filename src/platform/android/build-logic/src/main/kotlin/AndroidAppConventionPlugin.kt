import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/** SDK levels, Java 17 and the Compose compiler for the :app module. */
class AndroidAppConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            pluginManager.apply("org.jetbrains.kotlin.android")
            pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
            pluginManager.apply("fibersocial.android-unit-test-resources")
            extensions.configure<ApplicationExtension> {
                configureAndroidCommon(this)
                // Matches compileSdk: targeting 36 opts into edge-to-edge enforcement (Android 15+,
                // no opt-out), handled in MainActivity/SystemBarStyle. Predictive back is NOT opted
                // into (no android:enableOnBackInvokedCallback, no custom OnBackPressedCallback to
                // migrate) - this bump only affects edge-to-edge.
                defaultConfig.targetSdk = catalogVersion("targetSdk").toInt()
                // Lint runs on :app and, through checkDependencies, on the androidMain source of
                // :common and :composeApp, with their commonMain source (see KmpLibraryConventionPlugin).
                // Known issues are recorded in lint-baseline.xml. A new error-severity issue fails the
                // build, and so does a new warning (warningsAsErrors, #613).
                // checkDependencies also applies to lintVitalRelease, so a new fatal issue in those
                // modules blocks a release build. Regenerate the baseline with
                // `./gradlew :app:updateLintBaselineDebug` only to drop fixed entries.
                lint {
                    baseline = file("lint-baseline.xml")
                    abortOnError = true
                    warningsAsErrors = true
                    checkDependencies = true
                    // These report "a newer version exists". The text changes with each upstream
                    // release, so a baseline entry would go stale and fail unrelated PRs. Version bumps
                    // are manual for now (#613).
                    disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
                    // Fires as soon as Google publishes a new API level, so a warning would fail
                    // unrelated PRs on that day. Raising targetSdk is a manual decision (#613).
                    disable += "OldTargetApi"
                    // Date-based: it compares targetSdk with Play's deadline and today's date. It
                    // would fail unrelated PRs and tag builds the day Play's window opens. Raising
                    // targetSdk stays a manual decision that the owner tracks (#613).
                    disable += "ExpiringTargetSdkVersion"
                    // Lint cannot read Kotlin 2.4 metadata ("metadata is 2.4.0, expected version is
                    // 2.2.0"). It cannot resolve top-level functions from the stdlib or :common, so it
                    // flags correct `remember` blocks as returning Unit. Enable this check again when the
                    // lint of the AGP in use reads the Kotlin metadata of the project's Kotlin
                    // version. Check this in WP12(g) step 1b or 2, not in the AGP 9 bump (#613).
                    disable += "RememberReturnType"
                }
        }
        extensions.getByType<KotlinAndroidProjectExtension>().compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}
