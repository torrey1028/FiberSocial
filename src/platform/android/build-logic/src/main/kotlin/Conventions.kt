import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** The version catalog, read by name so the plugins need no generated accessors. */
internal fun Project.catalogVersion(name: String): String =
    extensions.getByType<VersionCatalogsExtension>().named("libs").findVersion(name).get().requiredVersion

/** The Android settings every module shares. Read the SDK levels from the version catalog. */
internal fun Project.configureAndroidCommon(android: CommonExtension<*, *, *, *, *, *>) {
    android.apply {
        compileSdk = catalogVersion("compileSdk").toInt()
        defaultConfig.minSdk = catalogVersion("minSdk").toInt()
        compileOptions.sourceCompatibility = JavaVersion.VERSION_17
        compileOptions.targetCompatibility = JavaVersion.VERSION_17
    }
}
