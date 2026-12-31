package com.myhobbyislearning.fibersocial.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

/**
 * Records the classes and methods of a cold start up to the first screen, for `baseline-prof.txt`.
 *
 * The generator installs its own build of the app (id `...fibersocial.profilegen`, see
 * `app/build.gradle.kts`), so it starts as a fresh install with no login, and the first screen it can
 * reach is the login screen. That is what the profile covers: the process, Application, Activity,
 * Compose and theme start-up that every launch shares, and the login screen. It holds no feed or
 * topic code. Nothing here signs in: no credentials, no tokens.
 *
 * Run it with `./gradlew :app:generateReleaseBaselineProfile` on a connected device (see the README).
 */
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun coldStartToFirstScreen() {
        rule.collect(packageName = TARGET_APP_ID, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
        }
    }
}
