import androidx.baselineprofile.gradle.consumer.BaselineProfileConsumerExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * The app side of the baseline profile (:app): applies the `androidx.baselineprofile` consumer
 * plugin. The profile file is `src/main/baseline-prof.txt`, committed, so the normal build packs it
 * with no device. Regenerate it with `:app:generateBaselineProfile` (needs a device, see the
 * `:baselineprofile` module). Apply after the Android application plugin.
 */
class BaselineProfileConsumerConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("androidx.baselineprofile")
            // Generated on a connected device, never in a managed device or in CI.
            extensions.configure<BaselineProfileConsumerExtension> {
                // The profile is written to src/main/baseline-prof.txt and merged into every variant.
                saveInSrc = true
                // Stay off: the commit holds the profile, so a build never starts the generator.
                automaticGenerationDuringBuild = false
                // A dex layout optimisation is on by default for release; keep that default.
            }
        }
    }
}
