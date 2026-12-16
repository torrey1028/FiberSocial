package com.myhobbyislearning.fibersocial.notifications

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AndroidSessionPlatformTest {

    private val context = RuntimeEnvironment.getApplication()
    private val platform = AndroidSessionPlatform(context)

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
    }

    @Test
    fun `cancelReminders removes the alarms of the given reminders`() = runBlocking {
        val reminder = ScheduledReminder("cozy-meetup", "Cozy Meetup", 1_800_000_000_000L, ReminderKind.SOON)
        ReminderScheduler(context).schedule(reminder)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)

        platform.cancelReminders(listOf(reminder))

        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
    }

    @Test
    fun `cancelBackgroundSync cancels the periodic sync and the one-time sync`() = runBlocking {
        EventSyncWorker.schedulePeriodic(context, PollCadence.HOURLY)
        EventSyncWorker.runOnce(context)
        val manager = WorkManager.getInstance(context)
        assertEquals(WorkInfo.State.ENQUEUED, manager.getWorkInfosForUniqueWork("event_sync").get().single().state)

        platform.cancelBackgroundSync()

        assertEquals(WorkInfo.State.CANCELLED, manager.getWorkInfosForUniqueWork("event_sync").get().single().state)
        assertEquals(WorkInfo.State.CANCELLED, manager.getWorkInfosForUniqueWork("event_sync_once").get().single().state)
    }

    @Test
    fun `clearDeliveredNotifications removes every notification of the app`() = runBlocking {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel("test", "test", NotificationManager.IMPORTANCE_DEFAULT))
        val notification = Notification.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        manager.notify(1, notification)
        manager.notify(2, notification)
        assertEquals(2, shadowOf(manager).allNotifications.size)

        platform.clearDeliveredNotifications()

        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }
}
