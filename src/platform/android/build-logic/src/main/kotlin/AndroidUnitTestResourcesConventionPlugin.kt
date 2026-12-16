import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

/** Let Robolectric tests read the module's Android resources. Apply after an Android plugin. */
class AndroidUnitTestResourcesConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val android = target.extensions.getByName("android") as CommonExtension<*, *, *, *, *, *>
        android.testOptions.unitTests.isIncludeAndroidResources = true
    }
}
