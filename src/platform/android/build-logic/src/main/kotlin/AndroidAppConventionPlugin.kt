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
        }
        extensions.getByType<KotlinAndroidProjectExtension>().compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}
