package com.myhobbyislearning.fibersocial.settings

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExactAlarmAccessAndroidTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun `blocked when the platform does not allow exact alarms`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertTrue(exactAlarmsBlocked(app))
    }

    @Test
    fun `not blocked when the platform allows exact alarms`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        assertFalse(exactAlarmsBlocked(app))
    }

    @Test
    @Config(sdk = [30])
    fun `never blocked below Android 12`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(exactAlarmsBlocked(app))
    }

    @Test
    fun `the button opens the alarms and reminders page of this app`() {
        openExactAlarmSettings(app)

        val intent = shadowOf(app).nextStartedActivity
        assertEquals("android.settings.REQUEST_SCHEDULE_EXACT_ALARM", intent.action)
        assertEquals("package:${app.packageName}", intent.data.toString())
    }
}
