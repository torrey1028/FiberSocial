plugins {
    `kotlin-dsl`
}

dependencies {
    // A plugin on this classpath is visible to a module script only through a convention plugin
    // that applies it (so build-logic registers one for each plugin a module needs).
    // Every plugin the modules use is on this one classpath, so the modules apply them by id
    // with no version and all plugin classes load in the same class loader.
    implementation(libs.android.gradlePlugin)
    implementation(libs.kotlin.gradlePlugin)
    implementation(libs.kotlin.composeGradlePlugin)
    implementation(libs.kotlin.serializationGradlePlugin)
    implementation(libs.compose.gradlePlugin)
    implementation(libs.baselineprofile.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("kmpLibrary") {
            id = "fibersocial.kmp-library"
            implementationClass = "KmpLibraryConventionPlugin"
        }
        register("androidApp") {
            id = "fibersocial.android-app"
            implementationClass = "AndroidAppConventionPlugin"
        }
        register("kotlinSerialization") {
            id = "fibersocial.kotlin-serialization"
            implementationClass = "KotlinSerializationConventionPlugin"
        }
        register("composeMultiplatform") {
            id = "fibersocial.compose-multiplatform"
            implementationClass = "ComposeMultiplatformConventionPlugin"
        }
        register("androidUnitTestResources") {
            id = "fibersocial.android-unit-test-resources"
            implementationClass = "AndroidUnitTestResourcesConventionPlugin"
        }
        register("baselineProfileConsumer") {
            id = "fibersocial.baseline-profile-consumer"
            implementationClass = "BaselineProfileConsumerConventionPlugin"
        }
        register("baselineProfileProducer") {
            id = "fibersocial.baseline-profile-producer"
            implementationClass = "BaselineProfileProducerConventionPlugin"
        }
        register("androidCoverageReport") {
            id = "fibersocial.android-coverage-report"
            implementationClass = "AndroidCoverageReportConventionPlugin"
        }
    }
}
