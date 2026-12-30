package com.myhobbyislearning.fibersocial

import com.myhobbyislearning.fibersocial.app.ForegroundActivations
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * D19: an activity restart (rotation, dark mode, font size) is not the app coming to the
 * foreground. Its resume must not raise [ForegroundActivations], or the feed runs the dots
 * pass again after every restart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityForegroundSignalTest {
    @Test
    fun `the first resume signals and the resume after a recreation does not`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val before = ForegroundActivations.ticks.value

        controller.setup()
        assertEquals(before + 1, ForegroundActivations.ticks.value)

        controller.recreate()
        assertEquals(before + 1, ForegroundActivations.ticks.value)

        // A real return to the foreground (pause, then resume) still signals.
        controller.pause().resume()
        assertEquals(before + 2, ForegroundActivations.ticks.value)
    }
}
