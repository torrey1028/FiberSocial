package com.myhobbyislearning.fibersocial.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

/**
 * Records the classes and methods of a cold start up to the first screen, for `baseline-prof.txt`.
 *
 * The generator installs its own build of the app (`applicationIdSuffix ".baselineprofile"`, see
 * `app/build.gradle.kts`), so it starts as a fresh install with no login, and the first screen it can
 * reach is the login screen. That is what the profile covers: the process, Application, Activity,
 * Compose and theme start-up that every launch shares, and the login screen. It holds no feed or
 * topic code. Nothing here signs in: no credentials, no tokens.
 *
 * Run it with `./gradlew :app:generateBaselineProfile` on a connected device (see the README).
 */
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun coldStartToFirstScreen() {
        // The Gradle plugin passes the id of the app build under test.
        val packageName = InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: error("targetAppId missing: run through :app:generateBaselineProfile")
        rule.collect(packageName = packageName, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
        }
    }
}
