package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AuthRepository
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.RavelryOAuthClient
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.GroupPreviewState
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

/**
 * The shared session wiring of [FeedScreenModels]. A view model that is left out of the one
 * list would keep the data of the old account, or end its session without the app noticing.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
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

    private fun models(scope: kotlinx.coroutines.CoroutineScope, tokens: MemoryTokens = MemoryTokens()): FeedScreenModels {
        val api = navTestApiClient()
        val stores = mutableMapOf<String, KeyValueStore>()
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
            sessionPlatform = NoopPlatform,
            readImage = { null },
            onAttendanceChanged = {},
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
            // A view model that is not in the merge makes this time out.
            withTimeout(1_000) { models.sessionExpired.first() }
        }
    }

    @Test
    fun `sign out resets the view models and clears the token`() = runTest(UnconfinedTestDispatcher()) {
        val tokens = MemoryTokens()
        val models = models(backgroundScope, tokens)
        models.groupPreview.open(Group(id = 1L, name = "Lace Knitters", permalink = "lace-knitters", forumId = 11L))
        models.userProfile.open("friend")

        // The reset asks Ravelry who is signed in (no account is selected), so it finishes later.
        val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
        models.sessionEnd.end { finished.complete(Unit) }
        finished.await()

        assertEquals(GroupPreviewState.Hidden, models.groupPreview.state.value)
        assertEquals(UserProfileState.Hidden, models.userProfile.state.value)
        assertEquals(null, tokens.stored)
    }
}
