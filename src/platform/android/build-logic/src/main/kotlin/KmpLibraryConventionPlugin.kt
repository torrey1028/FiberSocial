import java.io.File
import java.util.Properties
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

/**
 * One list of source roots: `gradle/source-roots.properties` of the Gradle build (see that file).
 * This class is the only code that reads it; Jacoco asks it through [FiberSocialExtension.sourceRoot].
 */
internal class SourceRoots(private val repoRoot: File, private val roots: Map<String, String>) {
    fun forModule(module: String): Map<String, File> =
        roots.filterKeys { it.startsWith("$module.") }
            .mapKeys { it.key.removePrefix("$module.") }
            .mapValues { File(repoRoot, it.value) }

    companion object {
        fun load(project: Project): SourceRoots {
            val file = project.rootProject.file("gradle/source-roots.properties")
            val props = Properties().also { p -> file.inputStream().use { p.load(it) } }
            // The Gradle build lives in src/platform/android, three levels below the repository root.
            val repoRoot = project.rootProject.projectDir.resolve("../../..").canonicalFile
            return SourceRoots(repoRoot, props.stringPropertyNames().associateWith { props.getProperty(it) })
        }
    }
}

/** The `fiberSocial` extension of a multiplatform module. */
open class FiberSocialExtension internal constructor(
    private val project: Project,
    private val roots: Map<String, File>,
) {
    /** The directory of the named source set, as `gradle/source-roots.properties` lists it. */
    fun sourceRoot(sourceSet: String): File =
        roots[sourceSet] ?: error("No source root for ${project.name}.$sourceSet in gradle/source-roots.properties")

    /**
     * Add static iOS arm64 and simulator frameworks named [baseName].
     * [onFramework] runs for each one (for example, to add it to an XCFramework).
     */
    fun iosFramework(baseName: String, onFramework: Framework.() -> Unit = {}) {
        val kotlin = project.extensions.getByType<KotlinMultiplatformExtension>()
        listOf(kotlin.iosArm64(), kotlin.iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                this.baseName = baseName
                isStatic = true
                onFramework()
            }
        }
    }
}

/**
 * Kotlin Multiplatform library with an Android target: the Android library settings, Java 17,
 * and every source set's directory added from `gradle/source-roots.properties`.
 *
 * The rule is `kotlin.srcDir(...)`, never `setSrcDirs(...)`. `srcDir` adds a directory. `setSrcDirs`
 * replaces the whole list, and that wipes the directories other plugins register on the same
 * source set (the Compose Resources plugin does). The default `src/<set>/kotlin` stays on the list
 * and stays empty, because no module has a `src/` directory of its own.
 */
class KmpLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.multiplatform")
            pluginManager.apply("fibersocial.android-library")
            val module = name
            val roots = SourceRoots.load(this).forModule(module)
            extensions.create("fiberSocial", FiberSocialExtension::class.java, this, roots)
            extensions.getByType<KotlinMultiplatformExtension>().apply {
                androidTarget { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
                sourceSets.configureEach {
                    roots[name]?.let { dir -> kotlin.srcDir(dir) }
                }
                // KGP creates the intermediate iOS sets (iosMain, iosTest) only when something asks
                // for them. Ask once the module declared its targets, so every listed root lands.
                afterEvaluate { roots.keys.forEach { sourceSets.maybeCreate(it) } }
            }
        }
    }
}
