import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/**
 * A module that only runs Android lint over the main Kotlin source of :common and :composeApp.
 *
 * The Android multiplatform library plugin of those two modules has no lint task, so
 * `:app:lintDebug` no longer reads their source. This module applies `com.android.library` and
 * lists the commonMain and androidMain roots of both modules (from `gradle/source-roots.properties`)
 * as its own Kotlin source. It ships nothing, and no other module depends on it. Its compile
 * tasks are off: `expect` and `actual` declarations in one plain Android module would not compile,
 * and lint reads the source, not compiled classes of it.
 *
 * Lint settings are the same as :app: [configureFiberSocialLint].
 */
class AndroidLintOnlyConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.library")
            pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
            val roots = SourceRoots.load(this)
            val lintedModules = listOf("common", "composeApp")
            val lintedSets = listOf("commonMain", "androidMain")
            extensions.configure<LibraryExtension> {
                configureAndroidCommon(this)
                configureFiberSocialLint(project.file("lint-baseline.xml"))
                val main = sourceSets.getByName("main")
                lintedModules.forEach { module ->
                    val moduleRoots = roots.forModule(module)
                    lintedSets.forEach { set ->
                        main.kotlin.srcDir(moduleRoots.getValue(set))
                    }
                }
            }
            // lintDebug depends on compileDebugKotlin, which would fail: plain Android Kotlin
            // compilation rejects the expect/actual pairs. Lint reads the source, so turn the
            // compile tasks off. Nothing reads their output.
            tasks.matching { it.name.matches(Regex("compile(Debug|Release)(Kotlin|JavaWithJavac)")) }
                .configureEach { enabled = false }
            extensions.getByType<KotlinAndroidProjectExtension>().compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}
