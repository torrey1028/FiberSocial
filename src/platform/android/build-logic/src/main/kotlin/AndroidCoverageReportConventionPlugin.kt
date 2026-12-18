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
 *   `tmp/kotlin-classes/debug`. They stay, so that adding a Java class directory later
 *   does not put them in the report.
 *
 * Only `testDebugUnitTest` has the Jacoco agent. It is off for the other test tasks.
 */
class AndroidCoverageReportConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("jacoco")
            // The same version as :common (see jacoco in src/common/logic/build.gradle.kts).
            extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.16" }
            tasks.withType(Test::class.java).configureEach {
                extensions.configure<JacocoTaskExtension> {
                    if (name == "testDebugUnitTest") {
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
                dependsOn("testDebugUnitTest")
                executionData.setFrom(layout.buildDirectory.file("jacoco/testDebugUnitTest.exec"))
                sourceDirectories.setFrom(sourceDirs)
                classDirectories.setFrom(
                    fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) {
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
