package com.myhobbyislearning.fibersocial.notifications

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.myhobbyislearning.fibersocial.BuildConfig
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.auth.TokenHolder
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_SETTINGS_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import com.myhobbyislearning.fibersocial.testing.FakeAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Pins what [EventSyncWorker] returns for each outcome, and the persisted work names and
 * constraints it schedules with. The work names are stored by WorkManager across app
 * updates, so renaming one would leave the old periodic job running next to the new one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EventSyncWorkerTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        // The process-wide token holder outlives a test while Robolectric resets the stores.
        runBlocking { TokenHolder.process.reset() }
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    private fun saveToken(token: AuthToken) = runBlocking {
        KeyValueTokenStorage(encryptedKeyValueStore(app, AUTH_PREFS_NAME)).save(token)
    }

    private fun worker(context: Context = app, attempt: Int = 0) =
        TestListenableWorkerBuilder<EventSyncWorker>(context).setRunAttemptCount(attempt).build()

    /** A context whose notification settings file cannot be opened: a storage failure inside the sync. */
    private fun contextWithBrokenSettingsStore(): Context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            check(name != NOTIFICATION_SETTINGS_PREFS_NAME) { "settings store unavailable" }
            return super.getSharedPreferences(name, mode)
        }
    }

    @Test
    fun `a worker run seeds the debug flag before it reads a feature flag`() = runBlocking {
        // WorkManager can start an overdue worker before Application.onCreate seeds DebugFlags.
        // Seed the opposite of the build type, so only the worker's own seed can fix it.
        DebugFlags.initDebugBuild(!BuildConfig.DEBUG)
        worker().doWork()
        assertEquals(BuildConfig.DEBUG, DebugFlags.debugToolsAvailable)
        assertEquals(BuildConfig.DEBUG, FeatureFlags.activityFeedEnabled)
    }

    @Test
    fun `a logged out user gets success without any work`() = runBlocking {
        assertEquals(Result.success(), worker().doWork())
    }

    @Test
    fun `a logged out user gets success even when the settings store cannot open`() = runBlocking {
        // The stores open only after the login check, so a logged out user never touches them.
        assertEquals(Result.success(), worker(contextWithBrokenSettingsStore(), attempt = 2).doWork())
    }

    @Test
    fun `an expired session is success so the poll resumes after the next login`() = runBlocking {
        // Only the reminders leg is on, so the saved events scrape is the only leg that runs. With
        // no session cookie it throws SessionExpiredException before any request is sent. With
        // the default settings the other legs would start real requests to the Ravelry API.
        runBlocking {
            KeyValueNotificationSettingsStore(plainKeyValueStore(app, NOTIFICATION_SETTINGS_PREFS_NAME)).save(
                NotificationSettings(
                    eventRemindersEnabled = true,
                    newGroupEventsEnabled = false,
                    topicRepliesEnabled = false,
                    newMessagesEnabled = false,
                    groupPostsEnabled = false,
                ),
            )
        }
        saveToken(AuthToken(accessToken = "a", refreshToken = "r", expiresAt = Long.MAX_VALUE, sessionCookie = null))
        assertEquals(Result.success(), worker().doWork())
    }

    @Test
    fun `a transient failure on the first attempt is retry`() = runBlocking {
        saveToken(AuthToken("a", "r", Long.MAX_VALUE, "cookie"))
        assertEquals(Result.retry(), worker(contextWithBrokenSettingsStore(), attempt = 0).doWork())
    }

    @Test
    fun `a transient failure on the second attempt is still retry`() = runBlocking {
        saveToken(AuthToken("a", "r", Long.MAX_VALUE, "cookie"))
        assertEquals(Result.retry(), worker(contextWithBrokenSettingsStore(), attempt = 1).doWork())
    }

    @Test
    fun `a transient failure after the retry limit is failure`() = runBlocking {
        saveToken(AuthToken("a", "r", Long.MAX_VALUE, "cookie"))
        assertEquals(Result.failure(), worker(contextWithBrokenSettingsStore(), attempt = 2).doWork())
    }

    @Test
    fun `the periodic sync is unique work named event_sync with a network constraint`() {
        EventSyncWorker.schedulePeriodic(app, PollCadence.A_FEW_TIMES_A_DAY)

        val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync").get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
        assertEquals(NetworkType.CONNECTED, infos.single().constraints.requiredNetworkType)
        assertEquals(TimeUnit.HOURS.toMillis(6), infos.single().periodicityInfo?.repeatIntervalMillis)
    }

    @Test
    fun `each cadence maps to its periodic interval`() {
        val expected = mapOf(
            PollCadence.HOURLY to 1L,
            PollCadence.A_FEW_TIMES_A_DAY to 6L,
            PollCadence.ONCE_A_DAY to 24L,
        )
        for ((cadence, hours) in expected) {
            EventSyncWorker.schedulePeriodic(app, cadence)
            val info = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync").get().single()
            assertEquals(TimeUnit.HOURS.toMillis(hours), info.periodicityInfo?.repeatIntervalMillis, "$cadence")
        }
    }

    @Test
    fun `scheduling again replaces the interval and keeps one work item`() {
        EventSyncWorker.schedulePeriodic(app, PollCadence.HOURLY)
        val first = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync").get().single().id
        EventSyncWorker.schedulePeriodic(app, PollCadence.ONCE_A_DAY)

        val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync").get()
        assertEquals(1, infos.size)
        // UPDATE keeps the work id and its run history; REPLACE would cancel it and issue a new id.
        assertEquals(first, infos.single().id)
        assertEquals(TimeUnit.HOURS.toMillis(24), infos.single().periodicityInfo?.repeatIntervalMillis)
    }

    @Test
    fun `runOnce is unique work named event_sync_once with a network constraint`() {
        EventSyncWorker.runOnce(app)

        val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync_once").get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos.single().constraints.requiredNetworkType)
        assertEquals(null, infos.single().periodicityInfo)
    }

    @Test
    fun `runOnce queues a full sync`() {
        assertEquals(false, EventSyncWorker.onceRequest(savedEventsOnly = false).workSpec.input.getBoolean(EventSyncWorker.KEY_SAVED_EVENTS_ONLY, true))
    }

    @Test
    fun `the saved events only request carries the flag`() {
        assertEquals(true, EventSyncWorker.onceRequest(savedEventsOnly = true).workSpec.input.getBoolean(EventSyncWorker.KEY_SAVED_EVENTS_ONLY, false))
    }

    @Test
    fun `runSavedEventsOnce is the one-time work with a network constraint`() {
        EventSyncWorker.runSavedEventsOnce(app)

        val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync_once").get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos.single().constraints.requiredNetworkType)
    }

    @Test
    fun `runOnce replaces a queued one-time sync`() {
        EventSyncWorker.runOnce(app)
        val first = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync_once").get().single().id
        EventSyncWorker.runOnce(app)

        val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork("event_sync_once").get()
        assertEquals(1, infos.size)
        assertNotEquals(first, infos.single().id)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
    }

    @Test
    fun `cancelAll cancels both the periodic and the one-time sync`() {
        EventSyncWorker.schedulePeriodic(app, PollCadence.HOURLY)
        EventSyncWorker.runOnce(app)

        EventSyncWorker.cancelAll(app)

        val manager = WorkManager.getInstance(app)
        for (name in listOf("event_sync", "event_sync_once")) {
            val infos = manager.getWorkInfosForUniqueWork(name).get()
            assertTrue(infos.isNotEmpty() && infos.all { it.state == WorkInfo.State.CANCELLED }, name)
        }
    }
}
