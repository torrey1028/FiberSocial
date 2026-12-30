import androidx.baselineprofile.gradle.producer.BaselineProfileProducerExtension
import com.android.build.api.dsl.TestExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/**
 * The generator side of the baseline profile (:baselineprofile, a `com.android.test` module): SDK
 * levels and Java 17 like the other modules, and the `androidx.baselineprofile` producer plugin,
 * which runs on a connected device only (never in CI).
 */
class BaselineProfileProducerConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.test")
            extensions.configure<TestExtension> { configureAndroidCommon(this) }
            // Kotlin is built into AGP 9: no kotlin-android plugin. The extension is `kotlin`.
            extensions.getByType<KotlinAndroidProjectExtension>().compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
            pluginManager.apply("androidx.baselineprofile")
            extensions.configure<BaselineProfileProducerExtension> {
                // A real device (the plugin's other choice is a Gradle managed device, which needs
                // an emulator image and has no place in this project).
                useConnectedDevices = true
            }
        }
    }
}
