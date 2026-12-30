package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.auth.AuthRepository
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.RavelryOAuthClient
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.chat.ChatRoomLauncher
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.GroupPreviewState
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.ReminderKind
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

/**
 * The shared session wiring of [FeedScreenModels]. A view model that is left out of the one
 * list would keep the data of the old account, or end its session without the app noticing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FeedScreenModelsTest {

    private class MemoryStore : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        override suspend fun getString(key: String) = values[key]
        override suspend fun putString(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) { values.remove(key) }
    }

    private class MemoryTokens : TokenStorage {
        var stored: AuthToken? = AuthToken("token", "refresh", Long.MAX_VALUE, "sess=1")
        override suspend fun save(token: AuthToken) { stored = token }
        override suspend fun load(): AuthToken? = stored
        override suspend fun clear() { stored = null }
    }

    private object NoopPlatform : SessionPlatform {
        override suspend fun cancelBackgroundSync() {}
        override suspend fun cancelReminders(reminders: List<ScheduledReminder>) {}
        override suspend fun clearDeliveredNotifications() {}
        override suspend fun clearWebSession() {}
    }

    private class RecordingPlatform : SessionPlatform {
        var cancelled: List<ScheduledReminder> = emptyList()
        override suspend fun cancelBackgroundSync() {}
        override suspend fun cancelReminders(reminders: List<ScheduledReminder>) { cancelled = reminders }
        override suspend fun clearDeliveredNotifications() {}
        override suspend fun clearWebSession() {}
    }

    private fun models(
        scope: CoroutineScope,
        tokens: MemoryTokens = MemoryTokens(),
        stores: MutableMap<String, KeyValueStore> = mutableMapOf(),
        platform: SessionPlatform = NoopPlatform,
        launcher: ChatRoomLauncher = ChatRoomLauncher.None,
    ): FeedScreenModels {
        val api = navTestApiClient()
        return FeedScreenModels(
            apiClient = api,
            repository = FeedRepository(api, messagesEnabled = true),
            authRepository = AuthRepository(
                RavelryOAuthClient(HttpClient(MockEngine { respondOk() }), "id", "secret"),
                tokens,
            ),
            tokenStorage = tokens,
            scope = scope,
            stores = AppStores { name -> stores.getOrPut(name) { MemoryStore() } },
            sessionPlatform = platform,
            readImage = { null },
            onAttendanceChanged = {},
            chatRoomLauncher = launcher,
        )
    }

    /** The view models of [FeedScreenModel] that the reset and the expiry merge must cover. */
    private fun screenModelViewModels(models: FeedScreenModels): List<SessionScoped> =
        FeedScreenModel::class.java.methods
            .filter { SessionScoped::class.java.isAssignableFrom(it.returnType) }
            .map { it.invoke(models) as SessionScoped }

    private fun expirySignalOf(viewModel: SessionScoped): SessionExpirySignal =
        viewModel.javaClass.declaredFields
            .single { it.type == SessionExpirySignal::class.java }
            .apply { isAccessible = true }
            .get(viewModel) as SessionExpirySignal

    @Test
    fun `every session scoped view model of the screen model is in the one list`() = runTest {
        val models = models(backgroundScope)
        val expected = screenModelViewModels(models)
        assertTrue(expected.size >= 16, "the screen model has ${expected.size} session-scoped view models")

        val listed = models.sessionViewModels.map { it.viewModel }

        assertEquals(expected.toSet(), listed.toSet(), "view models missing from FeedScreenModels.sessionViewModels")
        assertEquals(listed.size, listed.toSet().size, "a view model is listed twice")
    }

    @Test
    fun `the session expiry of each view model reaches the merged flow`() = runTest(UnconfinedTestDispatcher()) {
        val models = models(backgroundScope)
        val viewModels = screenModelViewModels(models)

        for (viewModel in viewModels) {
            val signal = expirySignalOf(viewModel)
            signal.signal(signal.token())
            // The signal is buffered, so it reaches the merged flow even though nothing collects yet.
            // A view model that is not in the merge makes this time out.
            withTimeout(1_000) { models.sessionExpired.first() }
        }
    }

    @Test
    fun `a feed load of the same account keeps the joined room and another account resets it`() =
        runTest(UnconfinedTestDispatcher()) {
            val models = models(backgroundScope)
            val generation = AccountSelection.generation
            assertTrue(models.onAccountKnown("42", generation))
            models.chatMembership.join(7L, GroupId(3L), "Knitters", { true }, { true })
            models.chatRoomHolder.addMissed()

            // A feed refresh announces the same account again. The screen must never see the room
            // as gone or unread, not even for a moment while the store is read again.
            val seen = mutableListOf<Pair<Long?, Boolean>>()
            backgroundScope.launch {
                combine(models.chatMembership.joined, models.chatMembership.loaded) { joined, loaded ->
                    joined?.chatId to loaded
                }.collect { seen += it }
            }
            seen.clear()
            assertTrue(models.onAccountKnown("42", generation))
            assertEquals(emptyList(), seen.filter { it != (7L to true) })
            assertEquals(7L, models.chatMembership.joined.value?.chatId)
            assertTrue(models.chatMembership.loaded.value)
            assertEquals(1, models.chatRoomHolder.missed.value)

            // Another account has its own store: nothing is joined there.
            assertTrue(models.onAccountKnown("43", generation))
            assertEquals(null, models.chatMembership.joined.value)
            assertTrue(models.chatMembership.loaded.value)
        }

    @Test
    fun `an account switch stops the launcher but the first account and a refresh do not`() =
        runTest(UnconfinedTestDispatcher()) {
            var stops = 0
            val launcher = object : ChatRoomLauncher {
                override fun start(room: JoinedChat) {}
                override fun stop() {
                    stops++
                }
            }
            val models = models(backgroundScope, launcher = launcher)
            val generation = AccountSelection.generation

            assertTrue(models.onAccountKnown("42", generation))
            assertTrue(models.onAccountKnown("42", generation))
            assertEquals(0, stops)

            assertTrue(models.onAccountKnown("43", generation))
            assertEquals(1, stops)
        }

    /** A store whose removals fail while [failRemoves] is set: a leave that cannot clear the room. */
    private class FailingRemoveStore : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        var failRemoves = false
        override suspend fun getString(key: String) = values[key]
        override suspend fun putString(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) {
            if (failRemoves) error("store is busy")
            values.remove(key)
        }
    }

    @Test
    fun `an account switch after a sign out whose leave failed stops the launcher`() =
        runTest(UnconfinedTestDispatcher()) {
            var stops = 0
            val launcher = object : ChatRoomLauncher {
                override fun start(room: JoinedChat) {}
                override fun stop() {
                    stops++
                }
            }
            val failing = FailingRemoveStore()
            val models = models(
                backgroundScope,
                stores = mutableMapOf(StoreNames.NOTIFICATION_STATE to failing),
                launcher = launcher,
            )
            assertTrue(models.onAccountKnown("42", AccountSelection.generation))
            models.chatMembership.join(7L, GroupId(3L), "Knitters", { true }, { true })

            // The leave throws before it clears the room, so it never reaches the launcher and
            // the model keeps the account it knew.
            failing.failRemoves = true
            val finished = CompletableDeferred<Unit>()
            models.sessionEnd.end { finished.complete(Unit) }
            finished.await()
            failing.failRemoves = false
            assertEquals(0, stops)

            // The switch is then the only thing left that can stop what holds the old room.
            assertTrue(models.onAccountKnown("43", AccountSelection.generation))
            assertEquals(1, stops)
        }

    @Test
    fun `an account switch after a sign out whose leave finished stops the launcher only once`() =
        runTest(UnconfinedTestDispatcher()) {
            var stops = 0
            val launcher = object : ChatRoomLauncher {
                override fun start(room: JoinedChat) {}
                override fun stop() {
                    stops++
                }
            }
            val storeMap = mutableMapOf<String, KeyValueStore>()
            val models = models(backgroundScope, stores = storeMap, launcher = launcher)
            assertTrue(models.onAccountKnown("42", AccountSelection.generation))
            models.chatMembership.join(7L, GroupId(3L), "Knitters", { true }, { true })
            // The stored room is gone behind the screen's back, so the leave has no request to
            // make: a request would run on a real dispatcher, and the test clock would time it out
            // before it finished.
            AppStores { name -> storeMap.getOrPut(name) { MemoryStore() } }.newJoinedChats().leave()

            // The leave finishes: it stops the launcher itself and clears chatAccountKey.
            val finished = CompletableDeferred<Unit>()
            models.sessionEnd.end { finished.complete(Unit) }
            finished.await()
            assertEquals(1, stops)

            // The switch finds no previous account, so it does not stop the launcher again.
            assertTrue(models.onAccountKnown("43", AccountSelection.generation))
            assertEquals(1, stops)
        }

    @Test
    fun `a service that stops with no connection makes the screen read the stored room again`() =
        runTest(UnconfinedTestDispatcher()) {
            val storeMap = mutableMapOf<String, KeyValueStore>()
            val models = models(backgroundScope, stores = storeMap)
            assertTrue(models.onAccountKnown("42", AccountSelection.generation))
            models.chatMembership.join(7L, GroupId(3L), "Knitters", { true }, { true })
            assertEquals(7L, models.chatMembership.joined.value?.chatId)
            // A start that failed clears the stored room (here: behind the screen's back), then
            // the service goes. No connection was published, so its stop is the only sign.
            AppStores { name -> storeMap.getOrPut(name) { MemoryStore() } }.newJoinedChats().leave()
            assertEquals(7L, models.chatMembership.joined.value?.chatId)
            models.chatRoomHolder.setServiceExpected(false)
            assertEquals(null, models.chatMembership.joined.value)
        }

    @Test
    fun `sign out resets the view models and clears the token`() = runTest(UnconfinedTestDispatcher()) {
        val tokens = MemoryTokens()
        val models = models(backgroundScope, tokens)
        models.groupPreview.open(Group(id = GroupId(1L), name = "Lace Knitters", permalink = "lace-knitters", forumId = ForumId(11L)))
        models.userProfile.open(Username("friend"))

        // The reset asks Ravelry who is signed in (no account is selected), so it finishes later.
        val finished = CompletableDeferred<Unit>()
        models.sessionEnd.end { finished.complete(Unit) }
        finished.await()

        assertEquals(GroupPreviewState.Hidden, models.groupPreview.state.value)
        assertEquals(UserProfileState.Hidden, models.userProfile.state.value)
        assertEquals(null, tokens.stored)
    }

    @Test
    fun `sign out with no active account cancels the plain reminders and gives the legacy keys to the user of the token`() =
        runTest(UnconfinedTestDispatcher()) {
            val reminder = ScheduledReminder("kal-hub/event-1", "KAL", 1_000L, ReminderKind.SOON)
            val files = mutableMapOf<String, KeyValueStore>()
            val platform = RecordingPlatform()
            // A real dispatcher: the 5 s limit of the account lookup runs on virtual time in a
            // test scope, and the mock network answers on another thread.
            val realScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            try {
                val models = models(realScope, stores = files, platform = platform)
                // The state of the app before the settings were kept for each account: plain keys.
                val plain = files.getOrPut(StoreNames.NOTIFICATION_STATE) { MemoryStore() }
                KeyValueNotificationStateStore(plain).save(NotificationState(scheduledReminders = listOf(reminder)))
                assertEquals(null, models.stores.accountSettings.active())

                val finished = CompletableDeferred<Unit>()
                models.sessionEnd.end { finished.complete(Unit) }
                finished.await()
            } finally {
                realScope.cancel()
            }

            // The test API answers /current_user with id 42, so the legacy keys moved to "42".
            assertEquals(listOf(reminder), platform.cancelled)
            assertEquals(null, files.getValue(StoreNames.NOTIFICATION_STATE).getString("state"))
            val accounts = AccountSettings { name -> files.getOrPut(name) { MemoryStore() } }
            accounts.select("42")
            assertTrue(KeyValueNotificationStateStore(accounts.keyed(StoreNames.NOTIFICATION_STATE)).load() != null)
            accounts.select("43")
            assertEquals(null, KeyValueNotificationStateStore(accounts.keyed(StoreNames.NOTIFICATION_STATE)).load())
        }
}
