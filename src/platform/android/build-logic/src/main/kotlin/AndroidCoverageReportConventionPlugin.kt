import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

/**
 * An ungated Jacoco report of the debug unit tests of an Android module: `debugUnitTestCoverageReport`
 * writes HTML and XML to `build/reports/jacoco/debugUnitTestCoverageReport/`. Nothing reads it
 * as a gate (only :common has a gate); CI uploads it and prints the totals.
 *
 * Apply after the Android plugin. Source directories come from `gradle/source-roots.properties`:
 * every root of the module that is not a test root and not an iOS root.
 *
 * Excluded from the report: generated code that has no logic to test (BuildConfig, R classes,
 * the Compose compiler's `ComposableSingletons`, and the generated Compose Resources accessors (`composeapp/resources`)).
 */
class AndroidCoverageReportConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("jacoco")
            // The same version as :common (see jacoco in src/common/logic/build.gradle.kts).
            extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.16" }
            tasks.withType(Test::class.java).configureEach {
                if (name == "testDebugUnitTest") {
                    extensions.configure<JacocoTaskExtension> {
                        // Robolectric loads the app classes through its own class loader.
                        isIncludeNoLocationClasses = true
                        excludes = listOf("jdk.internal.*")
                    }
                }
            }
            val sourceDirs = SourceRoots.load(this).forModule(name)
                .filterKeys { !it.startsWith("ios") && !it.contains("Test") }
                .values.toList()
            tasks.register<JacocoReport>("debugUnitTestCoverageReport") {
                group = "verification"
                description = "Jacoco report (HTML and XML, no gate) of the debug unit tests."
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
