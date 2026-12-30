package com.myhobbyislearning.fibersocial.baselineprofile

/**
 * The id of the app build the generator and the benchmark install and start: the `nonMinifiedRelease`
 * and `benchmarkRelease` variants of `:app`, which get this id in `app/build.gradle.kts`. It is a fixed
 * name because the Gradle plugin's `targetAppId` argument does not reach the tests when the id is set
 * through the variant API.
 */
internal const val TARGET_APP_ID = "com.myhobbyislearning.fibersocial.profilegen"
