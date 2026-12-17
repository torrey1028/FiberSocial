package com.myhobbyislearning.fibersocial.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Pins what the alarm carries: the explicit-component broadcast, its extras and identity, and the
 * inexact fallback. The basic schedule and cancel cases (schedule then cancel leaves no alarm) are in `NotificationInfraTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderSchedulerPendingIntentTest {

    private val app = RuntimeEnvironment.getApplication()
    private val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val scheduler = ReminderScheduler(app)
    private val reminder = ScheduledReminder("cozy-meetup", "Cozy Meetup", 5_000_000L, ReminderKind.SOON)

    @Test
    fun `the alarm broadcasts to ReminderReceiver by explicit component with the event extras`() {
        scheduler.schedule(reminder)

        val operation = shadowOf(alarmManager).scheduledAlarms.single().operation
        assertNotNull(operation)
        val shadow = shadowOf(operation)
        assertTrue(shadow.isBroadcastIntent)
        val intent = shadow.savedIntent
        assertEquals(ReminderReceiver::class.java.name, intent.component?.className)
        assertEquals(app.packageName, intent.component?.packageName)
        assertEquals("cozy-meetup", intent.getStringExtra(EXTRA_EVENT_PERMALINK))
        assertEquals("Cozy Meetup", intent.getStringExtra(ReminderReceiver.EXTRA_EVENT_TITLE))
        assertEquals("SOON", intent.getStringExtra(ReminderReceiver.EXTRA_REMINDER_KIND))
        assertEquals("fibersocial://reminder/cozy-meetup/SOON/5000000", intent.data.toString())
        assertTrue(shadow.flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    @Test
    fun `the request code is the hash of permalink and kind and fire time`() {
        scheduler.schedule(reminder)

        val operation = shadowOf(alarmManager).scheduledAlarms.single().operation
        assertEquals(("cozy-meetup" + "SOON" + 5_000_000L).hashCode(), shadowOf(operation).requestCode)
    }

    @Test
    fun `with the exact alarm permission the reminder is scheduled with the same fire time`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        scheduler.schedule(reminder)

        val alarm = shadowOf(alarmManager).scheduledAlarms.single()
        assertEquals(reminder.fireAtEpochMs, alarm.triggerAtTime)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertTrue(alarm.allowWhileIdle)
    }

    @Test
    fun `without the exact alarm permission the reminder is still scheduled and nothing throws`() {
        // The shadow records an exact and an inexact idle-safe alarm the same way, so this pins
        // the degrade-instead-of-crash behaviour (a revoked SCHEDULE_EXACT_ALARM must not crash
        // a sync or the boot receiver), not which AlarmManager method was used.
        // Robolectric's canScheduleExactAlarms default is false; it is set here so the test does
        // not depend on that default.
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        scheduler.schedule(reminder)

        val alarm = shadowOf(alarmManager).scheduledAlarms.single()
        assertEquals(reminder.fireAtEpochMs, alarm.triggerAtTime)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertTrue(alarm.allowWhileIdle)
    }
}
