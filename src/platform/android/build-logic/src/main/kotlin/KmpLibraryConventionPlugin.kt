import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import java.io.File
import java.util.Properties
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.Framework

/**
 * One list of source roots: `gradle/source-roots.properties` of the Gradle build (see that file).
 * This class is the only code that reads it; Jacoco asks it through [FiberSocialExtension.sourceRoot].
 */
internal class SourceRoots(private val repoRoot: File, private val roots: Map<String, String>) {
    /** Every key of the file. */
    val keys: Set<String> get() = roots.keys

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

/**
 * Fail for an incorrect key of `gradle/source-roots.properties`. A key is `<module>.<source set>`.
 * It is incorrect if:
 *  - it has no dot, or an empty module or source-set part;
 *  - the module is no project of this build (the names come from `settings.gradle.kts`, so the
 *    check also works with configuration on demand);
 *  - the module is `:app` and the source set is not `main`. `:app` is not a multiplatform module,
 *    so nothing checks its source sets. The list of its source sets is short and fixed here.
 * Nobody reads such a key, so its source set would silently lose its root.
 * Runs once per build, from the first multiplatform module that asks.
 */
private fun checkKeys(project: Project, roots: SourceRoots) {
    val root = project.rootProject
    if (root.extensions.extraProperties.has("fiberSocialKeysChecked")) return
    root.extensions.extraProperties["fiberSocialKeysChecked"] = true
    val modules = root.subprojects.map { it.name }.toSet()
    val nonMultiplatformSourceSets = mapOf("app" to setOf("main"))
    val incorrect = roots.keys.filter { key ->
        val module = key.substringBefore('.')
        val sourceSet = key.substringAfter('.', "")
        module.isEmpty() || sourceSet.isEmpty() || module !in modules ||
            nonMultiplatformSourceSets[module]?.let { sourceSet !in it } == true
    }
    if (incorrect.isNotEmpty()) {
        throw GradleException(
            "gradle/source-roots.properties has the incorrect keys ${incorrect.joinToString()}. " +
                "A key is <module>.<source set>. The modules are ${modules.sorted().joinToString()}; " +
                "for app, the only source set is main. Check the spelling of the key.",
        )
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
 * and stays empty: the plugin fails if the module has a `src/` directory. It also fails for a listed
 * key that names no source set of any compilation. It also fails for an incorrect key in the file:
 * no dot, an empty part, a module that is no project, or a source set of `app` other than `main`
 * (see [checkKeys]).
 */
class KmpLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("org.jetbrains.kotlin.multiplatform")
            pluginManager.apply("com.android.kotlin.multiplatform.library")
            val module = name
            if (file("src").exists()) {
                throw GradleException(
                    "$path has a src/ directory. A multiplatform module keeps its Kotlin in the roots of " +
                        "gradle/source-roots.properties, not in src/<set>/kotlin. Move the files there.",
                )
            }
            val sourceRoots = SourceRoots.load(this)
            val roots = sourceRoots.forModule(module)
            extensions.create("fiberSocial", FiberSocialExtension::class.java, this, roots)
            // Android Lint reads only the source directories of the Android variant, so it would
            // never see commonMain (#612). Add the commonMain root to the variant's Kotlin sources.
            // The variant API is the way to do it: a directory added to the Android DSL source set
            // makes the Kotlin compiler read each commonMain file twice, and the build fails.
            roots["commonMain"]?.let { dir ->
                extensions.configure<KotlinMultiplatformAndroidComponentsExtension> {
                    onVariants { it.sources.kotlin?.addStaticSourceDirectory(dir.path) }
                }
            }
            extensions.getByType<KotlinMultiplatformExtension>().apply {
                (this as org.gradle.api.plugins.ExtensionAware).extensions
                    .configure<KotlinMultiplatformAndroidLibraryExtension>("android") {
                        compileSdk = catalogVersion("compileSdk").toInt()
                        minSdk = catalogVersion("minSdk").toInt()
                        // The Android host test source set (androidHostTest) is the unit test of the module.
                        withHostTest { isIncludeAndroidResources = true }
                    }
                targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).configureEach {
                    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
                }
                sourceSets.configureEach {
                    roots[name]?.let { dir -> kotlin.srcDir(dir) }
                }
                // KGP creates the intermediate iOS sets (iosMain, iosTest) only when something asks
                // for them. Ask once the module declared its targets, so every listed root lands.
                afterEvaluate { roots.keys.forEach { sourceSets.maybeCreate(it) } }
                // An incorrect key would make an orphan source set: no compilation builds it, so
                // its tests would never run. Fail instead. KGP links the source sets (dependsOn)
                // late, so check once every project is evaluated.
                gradle.projectsEvaluated {
                    val used = targets.flatMap { it.compilations }.flatMap { it.allKotlinSourceSets }.map { it.name }.toSet()
                    val unused = roots.keys.filter { it !in used }
                    if (unused.isNotEmpty()) {
                        throw GradleException(
                            "gradle/source-roots.properties lists ${unused.joinToString { "$module.$it" }}, " +
                                "but no compilation of $path uses a source set with that name. " +
                                "Check the spelling of the key.",
                        )
                    }
                    checkKeys(target, sourceRoots)
                }
            }
        }
    }
}
