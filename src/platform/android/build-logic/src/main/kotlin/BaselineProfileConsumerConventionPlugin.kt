import androidx.baselineprofile.gradle.consumer.BaselineProfileConsumerExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * The app side of the baseline profile (:app): applies the `androidx.baselineprofile` consumer
 * plugin. The profile files are committed in `src/release/generated/baselineProfiles`, so the
 * normal release build packs them with no device (the `perf` build type reads the same directory,
 * see `app/build.gradle.kts`; debug has no profile). Regenerate them with
 * `:app:generateReleaseBaselineProfile` (needs a device, see the `:baselineprofile` module).
 * Apply after the Android application plugin.
 */
class BaselineProfileConsumerConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("androidx.baselineprofile")
            // Generated on a connected device, never in a managed device or in CI.
            extensions.configure<BaselineProfileConsumerExtension> {
                // The profile is written to src/release/generated/baselineProfiles, the release variant's
                // own source set, so only the release build (and perf, which reads it) packs it.
                saveInSrc = true
                // Stay off: the commit holds the profile, so a build never starts the generator.
                automaticGenerationDuringBuild = false
                // A dex layout optimisation is on by default for release; keep that default.
            }
        }
    }
}
