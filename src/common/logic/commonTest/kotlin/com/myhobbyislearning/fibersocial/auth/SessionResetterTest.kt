package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.feed.LastDestination
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.KnownTopicActivity
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.notifications.ReminderKind
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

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
        val device = TestDevice()
        val settings = KeyValueNotificationSettingsStore(device.raw(StoreNames.NOTIFICATION_SETTINGS))
        val signal = SessionExpirySignal()
        val viewModel = CountingViewModel(calls, signal)
        var apiCacheClears = 0

        val resetter = SessionResetter(
            authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), tokenStorage),
            viewModels = listOf(viewModel),
            accountStores = device.accountStores,
            accountScopedStores = device.scopedStores,
            notificationState = device.state,
            platform = platform,
            clearApiCache = { apiCacheClears++; calls += "apiCache" },
            leaveJoinedChat = { leaveJoinedChat() },
        )

        /** What the leave step does in a test; each test sets it. */
        var leaveJoinedChat: suspend () -> Unit = {}
    }

    // Alice is signed in with every kind of per-account setting.
    private suspend fun Fixture.seed(reminder: ScheduledReminder) {
        device.logIn("alice")
        device.state.save(
            NotificationState(
                knownTopics = mapOf(TopicId(3L) to KnownTopicActivity(4, 5L)),
                scheduledReminders = listOf(reminder),
                unseededEventGroups = setOf(2L).map(::GroupId).toSet(),
            ),
        )
        device.muted.save(setOf(TopicId(5L)))
        device.subscribed.setSubscribed(GroupId(7L), true)
        device.groupOrder.save(listOf(2L, 1L).map(::GroupId))
        device.lastViewed.save(mapOf(1L to 3L).mapKeys { GroupId(it.key) })
        device.lastDestination.save(LastDestination.MyPosts)
        device.throttle.recordSuccess()
        device.blocked.block(Username("someone"))
        settings.save(NotificationSettings(pollCadence = PollCadence.HOURLY))
    }

    @Test
    fun `sign out clears the session and keeps the settings of the account`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.signal.signal(f.signal.token())

        f.resetter.signOut()

        assertNull(f.tokenStorage.load())
        assertEquals(1, f.viewModel.resets)
        assertEquals(1, f.apiCacheClears)
        assertEquals(PollCadence.HOURLY, f.settings.load().pollCadence)
        // Nothing is left for the next account to receive.
        assertNull(withTimeoutOrNull(1) { f.signal.flow.first() })
        // Nothing reads the settings of alice any more ...
        assertNull(f.device.groupOrder.load())
        assertEquals(emptySet(), f.device.blocked.blockedUsernames.value)
        // ... and she gets all of them back.
        f.device.logIn("alice")
        assertEquals(listOf(GroupId(2L), GroupId(1L)), f.device.groupOrder.load())
        assertEquals(setOf(TopicId(5L)), f.device.muted.load())
        assertEquals(setOf(GroupId(7L)), f.device.subscribed.subscribedGroupIds.value)
        assertEquals(mapOf(GroupId(1L) to 3L), f.device.lastViewed.load())
        assertEquals(LastDestination.MyPosts, f.device.lastDestination.load())
        assertEquals(setOf(Username("someone")), f.device.blocked.blockedUsernames.value)
        assertEquals(false, f.device.throttle.isDue())
        // The baselines stay. The reminders were cancelled with the OS, so the list is empty
        // and the next sync plans them again.
        val state = f.device.state.load()
        assertEquals(setOf(TopicId(3L)), state?.knownTopics?.keys)
        assertEquals(emptyList(), state?.scheduledReminders)
        assertEquals(setOf(GroupId(2L)), state?.unseededEventGroups)
        assertEquals(listOf(reminder), f.platform.cancelledReminders)
    }

    @Test
    fun `sign out and erase deletes the settings of the account and no one else's`() = runTest {
        val f = Fixture()
        f.device.logIn("bob")
        f.device.groupOrder.save(listOf(9L).map(::GroupId))
        f.device.blocked.block(Username("bobsblock"))
        f.device.accounts.detachAccount()
        f.device.blocked.detachAccount()
        f.seed(reminder)

        f.resetter.signOutAndErase()

        assertNull(f.tokenStorage.load())
        assertEquals(PollCadence.HOURLY, f.settings.load().pollCadence)
        f.device.logIn("alice")
        assertNull(f.device.groupOrder.load())
        assertNull(f.device.state.load())
        assertEquals(emptySet(), f.device.muted.load())
        assertEquals(emptySet(), f.device.subscribed.subscribedGroupIds.value)
        assertNull(f.device.lastViewed.load())
        assertNull(f.device.lastDestination.load())
        assertEquals(true, f.device.throttle.isDue())
        assertEquals(emptySet(), f.device.blocked.blockedUsernames.value)
        f.device.accounts.detachAccount()
        f.device.blocked.detachAccount()
        f.device.logIn("bob")
        assertEquals(listOf(GroupId(9L)), f.device.groupOrder.load())
        assertEquals(setOf(Username("bobsblock")), f.device.blocked.blockedUsernames.value)
    }

    @Test
    fun `sign out and erase leaves no key of the account on disk`() = runTest {
        val f = Fixture()
        f.seed(reminder)

        f.resetter.signOutAndErase()

        val left = f.device.files
            .filterKeys { it != StoreNames.NOTIFICATION_SETTINGS }
            .flatMap { (name, store) -> store.keysOrEmpty().map { name to it } }
        // Only the pointer files stay: which account was the owner of the old settings.
        assertEquals(listOf(StoreNames.ACCOUNT_SETTINGS to "migrated", StoreNames.ACCOUNT_SETTINGS to "migration_owner"), left.sortedBy { it.second })
    }

    @Test
    fun `sign out cancels the reminders listed in the state before it empties the list`() = runTest {
        val f = Fixture()
        f.seed(reminder)

        f.resetter.signOut()

        assertEquals(listOf(reminder), f.platform.cancelledReminders)
        assertEquals(
            listOf("cancelBackgroundSync", "viewModel", "cancelReminders", "clearDeliveredNotifications"),
            f.calls.take(4),
        )
        assertTrue("clearWebSession" in f.calls)
    }

    @Test
    fun `a failing step does not skip the other steps and its failure is rethrown`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.platform.failOn = "cancelReminders"

        val error = assertFailsWith<IllegalStateException> { f.resetter.signOut() }

        assertEquals("simulated failure in cancelReminders", error.message)
        assertNull(f.tokenStorage.load())
        assertEquals(1, f.viewModel.resets)
        assertNull(f.device.accounts.active())
        assertTrue("clearWebSession" in f.calls)
    }

    @Test
    fun `sign out can run twice when a sign out follows an expiry`() = runTest {
        val f = Fixture()
        f.seed(reminder)

        f.resetter.signOut()
        f.resetter.signOut()

        assertEquals(2, f.viewModel.resets)
        assertNull(f.tokenStorage.load())
        f.device.logIn("alice")
        assertEquals(listOf(GroupId(2L), GroupId(1L)), f.device.groupOrder.load())
    }

    private fun Fixture.resetterWith(
        identifyAccount: suspend () -> Unit,
        legacyReminders: suspend () -> List<ScheduledReminder>,
        scoped: List<AccountScopedStore> = device.scopedStores,
        stores: List<AccountDataStore> = device.accountStores,
    ) = SessionResetter(
        authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), tokenStorage),
        viewModels = listOf(viewModel),
        accountStores = stores,
        accountScopedStores = scoped,
        notificationState = device.state,
        platform = platform,
        clearApiCache = {},
        identifyAccount = identifyAccount,
        legacyReminders = legacyReminders,
    )

    @Test
    fun `the account is detached before the token is cleared`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        val tokenPresentAtDetach = mutableListOf<Boolean>()
        val probe = object : AccountScopedStore {
            override suspend fun detachAccount() {
                tokenPresentAtDetach += f.tokenStorage.load() != null
            }
        }

        f.resetterWith({}, { emptyList() }, scoped = f.device.scopedStores + probe).signOut()

        // A process that dies after the first detach leaves a token with no account, never the
        // reverse. The second pass runs after the token is cleared.
        assertEquals(listOf(true, false), tokenPresentAtDetach)
        assertNull(f.tokenStorage.load())
        assertNull(f.device.accounts.active())
    }

    @Test
    fun `the erase clears the account stores while the account is active and the token is present`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        val windows = mutableListOf<Pair<String?, Boolean>>()
        val probe = object : AccountDataStore {
            override suspend fun clearAccountData() {
                windows += f.device.accounts.active() to (f.tokenStorage.load() != null)
            }
        }

        f.resetterWith({}, { emptyList() }, stores = f.device.accountStores + probe).signOutAndErase()

        // A store reads the active account to find its keys, so a clear after the detach would
        // miss them. The token goes last: a process that dies in between still has a session.
        assertEquals(listOf<Pair<String?, Boolean>>("alice" to true), windows)
        assertNull(f.tokenStorage.load())
        assertNull(f.device.accounts.active())
    }

    @Test
    fun `a sign out that keeps the settings never clears the account stores`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        var cleared = 0
        val probe = object : AccountDataStore {
            override suspend fun clearAccountData() { cleared++ }
        }

        f.resetterWith({}, { emptyList() }, stores = f.device.accountStores + probe).signOut()

        assertEquals(0, cleared)
    }

    @Test
    fun `a select whose count was read between the first detach and the token clear is refused`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        var lateGeneration = -1L
        val probe = object : AccountScopedStore {
            override suspend fun detachAccount() {
                // The first pass has bumped the count already; this reader started after it.
                if (lateGeneration < 0) lateGeneration = AccountSelection.generation
            }
        }

        f.resetterWith({}, { emptyList() }, scoped = f.device.scopedStores + probe).signOut()
        val selected = AccountSelection.selectIf(lateGeneration) { f.device.accounts.select("alice") }

        assertTrue(!selected)
        assertNull(f.device.accounts.active())
    }

    @Test
    fun `a sync cycle that passes its checks early in the reset is refused`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        // The cycle read the count before the sign-out and acts while the reset clears the
        // delivered notifications, before any detach.
        val cycleGeneration = AccountSelection.generation
        var cycleActed = false
        val platform = object : SessionPlatform {
            override suspend fun cancelBackgroundSync() {}
            override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {}
            override suspend fun clearDeliveredNotifications() {
                cycleActed = AccountSelection.selectIf(cycleGeneration) {}
            }
            override suspend fun clearWebSession() {}
        }
        val resetter = SessionResetter(
            authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), f.tokenStorage),
            viewModels = listOf(f.viewModel),
            accountStores = f.device.accountStores,
            accountScopedStores = f.device.scopedStores,
            notificationState = f.device.state,
            platform = platform,
            clearApiCache = {},
        )

        resetter.signOut()

        assertEquals(false, cycleActed)
    }

    @Test
    fun `the background sync is stopped before the sign out count is bumped`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        val before = AccountSelection.generation
        var generationWhenStopped = -1L
        val platform = object : SessionPlatform {
            override suspend fun cancelBackgroundSync() {
                // A stopper that waits for the running cycle, like the iOS cancelAll.
                yield()
                generationWhenStopped = AccountSelection.generation
            }
            override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {}
            override suspend fun clearDeliveredNotifications() {}
            override suspend fun clearWebSession() {}
        }
        val resetter = SessionResetter(
            authRepository = AuthRepository(mockOAuthClient(TOKEN_JSON), f.tokenStorage),
            viewModels = listOf(f.viewModel),
            accountStores = f.device.accountStores,
            accountScopedStores = f.device.scopedStores,
            notificationState = f.device.state,
            platform = platform,
            clearApiCache = {},
        )

        resetter.signOut()

        // The cycle that the stopper waited for could still pass its generation check.
        assertEquals(before, generationWhenStopped)
        assertTrue(AccountSelection.generation > before)
    }

    @Test
    fun `the erase still runs while the account is active and the token is cleared after`() = runTest {
        val f = Fixture()
        f.seed(reminder)

        f.resetter.signOutAndErase()

        assertNull(f.tokenStorage.load())
        assertNull(f.device.accounts.active())
        f.device.logIn("alice")
        assertNull(f.device.groupOrder.load())
        assertEquals(emptySet(), f.device.blocked.blockedUsernames.value)
    }

    @Test
    fun `the forced sign out of issue 392 on the update launch keeps the old settings for the account that was signed in`() = runTest {
        val f = Fixture()
        // The settings of the old version: plain keys, and nobody is active yet.
        val plainState = KeyValueNotificationStateStore(f.device.raw(StoreNames.NOTIFICATION_STATE))
        plainState.save(NotificationState(scheduledReminders = listOf(reminder)))
        f.device.raw(StoreNames.GROUP_ORDER).putString("order", "[2,1]")
        assertNull(f.device.accounts.active())

        f.resetterWith(
            identifyAccount = { f.device.accounts.select("alice") },
            legacyReminders = { emptyList() },
        ).signOut()

        // The reminders of the old state were cancelled, from the state of the account.
        assertEquals(listOf(reminder), f.platform.cancelledReminders)
        assertNull(f.tokenStorage.load())
        assertNull(f.device.accounts.active())
        assertNull(f.device.raw(StoreNames.GROUP_ORDER).getString("order"))
        // The same account logs in again and has its settings. Another account does not.
        f.device.logIn("bob")
        assertNull(f.device.groupOrder.load())
        f.device.logIn("alice")
        assertEquals(listOf(GroupId(2L), GroupId(1L)), f.device.groupOrder.load())
    }

    @Test
    fun `the forced sign out cancels the reminders of the plain state when the account cannot be found`() = runTest {
        val f = Fixture()
        val plainState = KeyValueNotificationStateStore(f.device.raw(StoreNames.NOTIFICATION_STATE))
        plainState.save(NotificationState(scheduledReminders = listOf(reminder)))

        f.resetterWith(
            identifyAccount = { error("offline") },
            legacyReminders = { plainState.load()?.scheduledReminders.orEmpty() },
        ).signOut()

        assertEquals(listOf(reminder), f.platform.cancelledReminders)
        assertNull(f.tokenStorage.load())
        // The plain keys wait for the next login, as before.
        assertTrue(f.device.raw(StoreNames.NOTIFICATION_STATE).getString("state") != null)
    }

    @Test
    fun `a slow account lookup does not hold the sign out for more than five seconds`() = runTest {
        val f = Fixture()
        val plainState = KeyValueNotificationStateStore(f.device.raw(StoreNames.NOTIFICATION_STATE))
        plainState.save(NotificationState(scheduledReminders = listOf(reminder)))

        f.resetterWith(
            identifyAccount = { delay(60_000) },
            legacyReminders = { plainState.load()?.scheduledReminders.orEmpty() },
        ).signOut()

        // The lookup timed out and took the failure path of an account that cannot be found.
        assertEquals(5_000L, currentTime)
        assertEquals(listOf(reminder), f.platform.cancelledReminders)
        assertNull(f.tokenStorage.load())
    }

    // --- leaving a joined chat room (chat-7d) ------------------------------------------

    @Test
    fun `sign out leaves the joined room while the token is still there`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        var tokenSeenByLeave: AuthToken? = null
        f.leaveJoinedChat = {
            tokenSeenByLeave = f.tokenStorage.load()
            f.calls += "leaveChat"
        }

        f.resetter.signOut()

        assertEquals("access", tokenSeenByLeave?.accessToken)
        assertNull(f.tokenStorage.load())
        assertTrue(f.calls.indexOf("leaveChat") in 0 until f.calls.indexOf("clearWebSession"))
    }

    @Test
    fun `sign out and erase leaves the joined room too`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.leaveJoinedChat = { f.calls += "leaveChat" }

        f.resetter.signOutAndErase()

        assertEquals(1, f.calls.count { it == "leaveChat" })
    }

    @Test
    fun `a leave step that fails does not block the sign out and is not a failure`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.leaveJoinedChat = { error("offline") }

        f.resetter.signOut()

        assertNull(f.tokenStorage.load())
        assertTrue("clearWebSession" in f.calls)
    }

    @Test
    fun `a leave step that never finishes is cut off and the sign out goes on`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.leaveJoinedChat = { delay(Long.MAX_VALUE) }

        f.resetter.signOut()

        assertNull(f.tokenStorage.load())
        assertTrue(currentTime >= LEAVE_CHAT_TIMEOUT_MS)
    }

    @Test
    fun `a joined room is stored for the account and is gone after the sign out leave`() = runTest {
        val f = Fixture()
        f.seed(reminder)
        f.device.joinedChats.join(
            com.myhobbyislearning.fibersocial.notifications.JoinedChat(chatId = 10, groupId = GroupId(1)),
        )
        f.leaveJoinedChat = {
            com.myhobbyislearning.fibersocial.chat.ChatMembership(f.device.joinedChats, {}).leaveForSignOut()
        }

        f.resetter.signOut()

        // A plain sign-out keeps the settings of the account, but the joined room must not stay.
        f.device.logIn("alice")
        assertNull(f.device.joinedChats.load())
    }
}
