import org.gradle.api.Plugin
import org.gradle.api.Project

/** Compose Multiplatform and its Kotlin compiler plugin. */
class ComposeMultiplatformConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.apply("org.jetbrains.compose")
        target.pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
    }
}
