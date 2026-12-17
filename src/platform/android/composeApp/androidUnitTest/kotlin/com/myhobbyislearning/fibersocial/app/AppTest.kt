package com.myhobbyislearning.fibersocial.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.auth.AuthRepository
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.auth.RavelryOAuthClient
import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.awaitDescription
import com.myhobbyislearning.fibersocial.feed.awaitText
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.settings.CURRENT_TERMS_VERSION
import com.myhobbyislearning.fibersocial.settings.TermsAcceptance
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The shared [App] root over a fake [AppHost] and the real view models with a fake HTTP layer.
 * It pins the order of the branches: the terms gate, then the login screen, then the feed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class AppTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private class MemoryStore : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        override suspend fun getString(key: String) = values[key]
        override suspend fun putString(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) { values.remove(key) }
    }

    private class MemoryTokens(var stored: AuthToken?) : TokenStorage {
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

    private class FakeHost(override val auth: AuthViewModel) : AppHost {
        override val isDebugBuild = false
        override val deviceInfo = "test device"
        override val deepLink: StateFlow<DeepLink?> = MutableStateFlow(null)
        var authenticatedCadence: PollCadence? = null
        override fun consumeDeepLink() {}
        override fun buildAuthUrl() = "https://example.test/authorize"
        override fun handleAuthCode(code: String, state: String?, sessionCookie: String) {}
        override suspend fun onAuthenticated(pollCadence: PollCadence) { authenticatedCadence = pollCadence }
        override fun onPollCadenceChanged(pollCadence: PollCadence) {}
        override fun runEventSync() {}
    }

    private class Fixture(val host: FakeHost, val models: FeedScreenModels, val stores: AppStores)

    private fun fixture(loggedIn: Boolean, termsVersion: Int?): Fixture {
        val token = AuthToken("token", "refresh", Long.MAX_VALUE, "sess=1")
        val tokens = MemoryTokens(if (loggedIn) token else null)
        val authRepository = AuthRepository(
            RavelryOAuthClient(HttpClient(MockEngine { respondOk() }), "id", "secret"),
            tokens,
        )
        val memory = mutableMapOf<String, KeyValueStore>()
        val stores = AppStores { name -> memory.getOrPut(name) { MemoryStore() } }
        if (termsVersion != null) {
            runBlocking { stores.newTermsAcceptance().save(TermsAcceptance(version = termsVersion)) }
        }
        val api = navTestApiClient()
        val models = FeedScreenModels(
            apiClient = api,
            repository = FeedRepository(api),
            authRepository = authRepository,
            tokenStorage = tokens,
            scope = scope,
            stores = stores,
            sessionPlatform = NoopPlatform,
            readImage = { null },
            onAttendanceChanged = {},
        )
        val auth = AuthViewModel(authRepository, scope).also { it.checkStoredAuth() }
        return Fixture(FakeHost(auth), models, stores)
    }

    @Test
    fun `a first launch shows the terms gate and then the login screen`() {
        val f = fixture(loggedIn = false, termsVersion = null)
        compose.setContent { App(f.host, f.models, f.stores) }

        compose.awaitText("Before you continue")
        compose.onNodeWithText("Agree and continue").performClick()

        compose.awaitText("Log in with Ravelry")
        compose.onNodeWithText("Log in with Ravelry").assertIsDisplayed()
    }

    @Test
    fun `accepted terms and no session show the login screen`() {
        val f = fixture(loggedIn = false, termsVersion = CURRENT_TERMS_VERSION)
        compose.setContent { App(f.host, f.models, f.stores) }

        compose.awaitText("Log in with Ravelry")
    }

    @Test
    fun `a logged in user with accepted terms sees the feed and the host is told`() {
        val f = fixture(loggedIn = true, termsVersion = CURRENT_TERMS_VERSION)
        compose.setContent { App(f.host, f.models, f.stores) }

        compose.awaitText("Topic 100")
        compose.awaitDescription("Select group")
        compose.waitUntil(5_000) { f.host.authenticatedCadence != null }
    }

    @Test
    fun `a logged in user with stale terms sees the gate instead of the feed`() {
        val f = fixture(loggedIn = true, termsVersion = 0)
        compose.setContent { App(f.host, f.models, f.stores) }

        compose.awaitText("Before you continue")
        assertTrue(f.host.authenticatedCadence == null)
    }
}
