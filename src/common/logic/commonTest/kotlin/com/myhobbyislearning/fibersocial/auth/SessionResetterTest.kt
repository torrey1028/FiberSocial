package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.notifications.ReminderKind
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull

class SessionResetterTest {

    private val reminder = ScheduledReminder("kal-hub/event-1", "KAL", 1_000L, ReminderKind.SOON)

    private class RecordingPlatform(private val calls: MutableList<String>) : SessionPlatform {
        var cancelledReminders: List<ScheduledReminder> = emptyList()
        var failOn: String? = null

        private fun record(name: String) {
            calls += name
            if (failOn == name) error("simulated failure in $name")
        }

        override suspend fun cancelBackgroundSync() = record("cancelBackgroundSync")
        override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {
            cancelledReminders = reminders
            record("cancelReminders")
        }
        override suspend fun clearDeliveredNotifications() = record("clearDeliveredNotifications")
        override suspend fun clearWebSession() = record("clearWebSession")
    }

    // Like the real view models: a reset also removes the pending expiry signal.
    private class CountingViewModel(
        private val calls: MutableList<String>,
        private val signal: SessionExpirySignal,
    ) : SessionScoped {
        var resets = 0
        override fun resetSession() {
            resets++
            signal.drain()
            calls += "viewModel"
        }
    }

    private class Fixture {
        val calls = mutableListOf<String>()
        val platform = RecordingPlatform(calls)
        val tokenStorage = FakeTokenStorage().apply {
            seedToken(AuthToken("access", "refresh", Long.MAX_VALUE, "sess=1"))
        }
        val keyValues = FakeKeyValueStore()
        val stateStore = KeyValueNotificationStateStore(keyValues)
        val muted = KeyValueMutedTopicsStore(keyValues)
        val subscribed = KeyValueSubscribedGroupsStore(keyValues)
        val settings = KeyValueNotificationSettingsStore(FakeKeyValueStore())
        val blocked = KeyValueBlockedUsersStore(keyValues)
        val signal = SessionExpirySignal()
        val viewModel = CountingViewModel(calls, signal)
        var apiCacheClears = 0

        val resetter = SessionResetter(
            authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), tokenStorage),
            viewModels = listOf(viewModel),
            accountStores = listOf(stateStore, muted, subscribed),
            accountScopedStores = listOf(blocked),
            notificationState = stateStore,
            platform = platform,
            clearApiCache = { apiCacheClears++; calls += "apiCache" },
        )
    }

    private suspend fun Fixture.seed(reminder: ScheduledReminder) {
        stateStore.save(NotificationState(scheduledReminders = listOf(reminder)))
        muted.save(setOf(5L))
        subscribed.setSubscribed(7L, true)
        settings.save(NotificationSettings(pollCadence = PollCadence.HOURLY))
    }

    @Test
    fun `resetSession clears the account data and keeps the device settings`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.signal.signal(f.signal.token())

        f.resetter.resetSession()

        assertNull(f.tokenStorage.load())
        assertNull(f.stateStore.load())
        assertEquals(emptySet(), f.muted.load())
        assertEquals(emptySet(), f.subscribed.subscribedGroupIds.value)
        assertEquals(1, f.viewModel.resets)
        assertEquals(1, f.apiCacheClears)
        assertEquals(PollCadence.HOURLY, f.settings.load().pollCadence)
        // Nothing is left for the next account to receive.
        assertNull(withTimeoutOrNull(1) { f.signal.flow.first() })
    }

    @Test
    fun `resetSession forgets the groups still waiting for an event seed`() = runTest {
        val f = Fixture()
        f.stateStore.save(NotificationState(knownEvents = mapOf("a" to 1L), unseededEventGroups = setOf(2L)))

        f.resetter.resetSession()

        // The next account starts with no baseline and no unseeded groups.
        assertNull(f.stateStore.load())
    }

    @Test
    fun `resetSession cancels the reminders listed in the state before it clears the state`() = runTest {
        val f = Fixture()
        f.seed(reminder)

        f.resetter.resetSession()

        assertEquals(listOf(reminder), f.platform.cancelledReminders)
        assertEquals(
            listOf("cancelBackgroundSync", "cancelReminders", "clearDeliveredNotifications"),
            f.calls.take(3),
        )
        assertTrue("clearWebSession" in f.calls)
    }

    @Test
    fun `a failing step does not skip the other steps and its failure is rethrown`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.platform.failOn = "cancelReminders"

        val error = assertFailsWith<IllegalStateException> { f.resetter.resetSession() }

        assertEquals("simulated failure in cancelReminders", error.message)
        assertNull(f.tokenStorage.load())
        assertNull(f.stateStore.load())
        assertEquals(1, f.viewModel.resets)
        assertTrue("clearWebSession" in f.calls)
    }

    @Test
    fun `resetSession keeps the blocked list of each account on disk and shows none to the next one`() = runTest {
        val f = Fixture()
        f.blocked.selectAccount("Alice")
        f.blocked.block("someone")

        f.resetter.resetSession()

        assertEquals(emptySet(), f.blocked.blockedUsernames.value)
        val next = KeyValueBlockedUsersStore(f.keyValues)
        next.load()
        assertEquals(emptySet(), next.blockedUsernames.value)
        next.selectAccount("alice")
        assertEquals(setOf("someone"), next.blockedUsernames.value)
    }

    @Test
    fun `resetSession can run twice when a logout follows an expiry`() = runTest {
        val f = Fixture()
        f.seed(reminder)

        f.resetter.resetSession()
        f.resetter.resetSession()

        assertEquals(2, f.viewModel.resets)
        assertNull(f.tokenStorage.load())
    }
}
