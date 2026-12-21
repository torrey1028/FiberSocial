import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

/**
 * A Jacoco report of the debug unit tests of an Android module: `debugUnitTestCoverageReport`
 * writes HTML and XML to `build/reports/jacoco/debugUnitTestCoverageReport/`. The coverage
 * gates read it: `:composeApp` and `:app` (`android-build.yml`) are checked by
 * `scripts/compare_coverage.py`, like `:common`. CI also uploads it and prints the totals.
 *
 * Apply after the Android plugin. Source directories come from `gradle/source-roots.properties`:
 * every root of the module that is not a test root and not an iOS root.
 *
 * Excluded from the report:
 * - The Compose compiler's `ComposableSingletons` classes. They also hold the bodies of static
 *   slot lambdas, so this drops some real UI code. The numbers are an upper bound.
 * - The generated Compose Resources accessors (`composeapp/resources`).
 * - `BuildConfig` and `R` classes. These excludes do nothing today: those classes are not in
 *   `intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes`. They stay, so that adding
 *   a Java class directory later does not put them in the report.
 *
 * Only the unit test task of the debug build has the Jacoco agent: `testDebugUnitTest` of an
 * application module, `testAndroidHostTest` of a module with the Android multiplatform library
 * plugin (it has one variant and no build types). It is off for the other test tasks. The report
 * task has the same name in both cases, so CI and `test.sh` run the same command for each module.
 */
class AndroidCoverageReportConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("jacoco")
            val isApp = pluginManager.hasPlugin("com.android.application")
            val testTask = if (isApp) "testDebugUnitTest" else "testAndroidHostTest"
            // This :app path is an AGP internal (verified on AGP 9.5.3, where built-in Kotlin writes
            // its classes here). The variant API (ScopedArtifact.CLASSES) is public, but it needs a
            // task that merges the classes, wired from onVariants. That is more build code than this
            // report needs. If an AGP update moves the directory, the report shows 0 of 0
            // instructions and the coverage floor fails, so the change cannot go unseen.
            // After an AGP update, check this path first.
            val classesDir = if (isApp) "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes" else "classes/kotlin/android/main"
            // The same version as :common (see jacoco in src/common/logic/build.gradle.kts).
            extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.16" }
            tasks.withType(Test::class.java).configureEach {
                extensions.configure<JacocoTaskExtension> {
                    if (name == testTask) {
                        // Robolectric loads the app classes through its own class loader.
                        isIncludeNoLocationClasses = true
                        excludes = listOf("jdk.internal.*")
                    } else {
                        isEnabled = false
                    }
                }
            }
            val sourceDirs = SourceRoots.load(this).forModule(name)
                .filterKeys { !it.startsWith("ios") && !it.contains("Test") }
                .values.toList()
            tasks.register<JacocoReport>("debugUnitTestCoverageReport") {
                group = "verification"
                description = "Jacoco report (HTML and XML) of the debug unit tests."
                dependsOn(testTask)
                executionData.setFrom(layout.buildDirectory.file("jacoco/$testTask.exec"))
                sourceDirectories.setFrom(sourceDirs)
                classDirectories.setFrom(
                    fileTree(layout.buildDirectory.dir(classesDir)) {
                        exclude(
                            "**/BuildConfig.class",
                            "**/R.class",
                            "**/R\$*.class",
                            "**/*ComposableSingletons*",
                            "**/composeapp/resources/**",
                        )
                    },
                )
                reports {
                    html.required.set(true)
                    xml.required.set(true)
                    xml.outputLocation.set(
                        layout.buildDirectory.file("reports/jacoco/debugUnitTestCoverageReport/report.xml"),
                    )
                }
            }
        }
    }
}
