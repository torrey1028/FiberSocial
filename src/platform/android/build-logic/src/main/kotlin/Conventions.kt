import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.Lint
import java.io.File
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** The version catalog, read by name so the plugins need no generated accessors. */
internal fun Project.catalogVersion(name: String): String =
    extensions.getByType<VersionCatalogsExtension>().named("libs").findVersion(name).get().requiredVersion

/** The Android settings every module shares. Read the SDK levels from the version catalog. */
internal fun Project.configureAndroidCommon(android: CommonExtension) {
    android.apply {
        compileSdk {
            version = release(catalogVersion("compileSdk").toInt()) { minorApiLevel = catalogVersion("compileSdkMinor").toInt() }
        }
        defaultConfig.minSdk = catalogVersion("minSdk").toInt()
        compileOptions.sourceCompatibility = JavaVersion.VERSION_17
        compileOptions.targetCompatibility = JavaVersion.VERSION_17
    }
}

/**
 * The lint settings of every module that runs Android lint (:app, :common and :composeApp): a new issue of
 * any severity fails the build (warningsAsErrors, #613), and known issues are recorded in [baseline].
 */
internal fun CommonExtension.configureFiberSocialLint(baseline: File?) = lint.configureFiberSocialLint(baseline)

/** The same settings for an extension that has its own [Lint] block (the Android multiplatform library). */
internal fun Lint.configureFiberSocialLint(baseline: File?) {
    apply {
        if (baseline != null) this.baseline = baseline
        abortOnError = true
        warningsAsErrors = true
        // These report "a newer version exists". The text changes with each upstream
        // release, so a baseline entry would go stale and fail unrelated PRs. Version bumps
        // are manual for now (#613).
        disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
        // Fires as soon as Google publishes a new API level, so a warning would fail
        // unrelated PRs on that day. Raising targetSdk is a manual decision (#613).
        disable += "OldTargetApi"
        // Date-based: it compares targetSdk with Play's deadline and today's date. It
        // would fail unrelated PRs and tag builds the day Play's window opens. Raising
        // targetSdk stays a manual decision that the owner tracks (#613).
        disable += "ExpiringTargetSdkVersion"
    }
}
