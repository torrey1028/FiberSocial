package com.myhobbyislearning.fibersocial

import android.app.AlarmManager
import android.content.Context
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.ReminderKind
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_STATE_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import com.myhobbyislearning.fibersocial.testing.NoNetworkRule
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FiberSocialApplicationTest {

    private val app = RuntimeEnvironment.getApplication()

    @get:Rule
    val noNetwork = NoNetworkRule()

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
        // Opening the encrypted store runs the old-file migration, which wipes a file that is not
        // valid prefs. So a surviving junk file shows that the loader did not open the store.
        val legacy = File(app.applicationInfo.dataDir, "shared_prefs/$AUTH_PREFS_NAME.xml")
        legacy.parentFile!!.mkdirs()
        legacy.writeText("not xml at all")

        assertNotNull((app as FiberSocialApplication).newImageLoader(app))

        assertTrue(legacy.exists(), "building the image loader opened the token store")
        // The same junk file is gone after a real open, so the check above can detect an open.
        encryptedKeyValueStore(app, AUTH_PREFS_NAME)
        assertFalse(legacy.exists())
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
