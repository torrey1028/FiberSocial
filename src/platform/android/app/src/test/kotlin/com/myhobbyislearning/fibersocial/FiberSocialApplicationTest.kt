package com.myhobbyislearning.fibersocial

import android.app.AlarmManager
import android.content.Context
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.ReminderKind
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_STATE_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FiberSocialApplicationTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun installKeyStore() = FakeAndroidKeyStore.install()

    @Test
    fun `the manifest application is FiberSocialApplication`() {
        assertIs<FiberSocialApplication>(app)
    }

    @Test
    fun `onCreate sets the debug gate from the build type so background logs work`() {
        // This unit-test source set only builds the debug variant, so it guards the debug side of
        // the gate. A release build is not covered by it.
        // A WorkManager start has no Activity; onCreate is the only place the gate is set.
        assertEquals(BuildConfig.DEBUG, DebugFlags.debugToolsAvailable)
    }

    @Test
    fun `the image loader is built without reading the token store`() {
        assertNotNull((app as FiberSocialApplication).newImageLoader(app))
    }

    @Test
    fun `onCreate arms the future reminders again from the persisted state`() = runTest {
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fireAt = System.currentTimeMillis() + 60_000
        val accounts = AccountSettings { name ->
            plainKeyValueStore(app, name)
        }
        accounts.select("1")
        KeyValueNotificationStateStore(
            accounts.keyed(NOTIFICATION_STATE_PREFS_NAME),
        ).save(
            NotificationState(
                scheduledReminders = listOf(
                    ScheduledReminder(
                        "cozy-meetup", "Cozy Meetup", fireAt,
                        ReminderKind.SOON,
                    ),
                ),
            ),
        )
        val shadow = shadowOf(alarmManager)

        app.onCreate()

        // The re-arm runs on Dispatchers.IO, so poll for the alarm.
        val deadline = System.currentTimeMillis() + 5_000
        while (shadow.scheduledAlarms.isEmpty()) {
            check(System.currentTimeMillis() < deadline) { "no reminder was armed at start" }
            Thread.yield()
        }
        assertEquals(fireAt, shadow.scheduledAlarms.single().triggerAtMs)
    }
}
