plugins {
    // SDK levels, Java 17, the baseline profile producer plugin: build-logic/.../BaselineProfileProducerConventionPlugin.kt
    id("fibersocial.baseline-profile-producer")
}

android {
    namespace = "com.myhobbyislearning.fibersocial.baselineprofile"
    // The app whose profile this module generates and whose start-up it measures.
    targetProjectPath = ":app"
    defaultConfig {
        // Profile generation needs Android 9 (API 28); Macrobenchmark itself needs 23.
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.junit)
}
