package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.auth.AuthRepository
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.auth.RavelryAuthManager
import com.myhobbyislearning.fibersocial.auth.RavelryOAuthClient
import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.awaitDescription
import com.myhobbyislearning.fibersocial.feed.awaitText
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.notifications.ScheduledReminder
import com.myhobbyislearning.fibersocial.settings.CURRENT_TERMS_VERSION
import com.myhobbyislearning.fibersocial.settings.TermsAcceptance
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import com.myhobbyislearning.fibersocial.auth.AuthState
import com.myhobbyislearning.fibersocial.feed.awaitNoText
import com.myhobbyislearning.fibersocial.feed.awaitState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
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
        override val appVersion = "Version test (build 1)"
        override val deepLink: StateFlow<DeepLink?> = MutableStateFlow(null)
        var authenticatedCadence: PollCadence? = null
        override fun consumeDeepLink() {}
        override fun buildAuthUrl() = "https://example.test/authorize"
        override fun handleAuthCode(code: String, state: String?, sessionCookie: String) {}
        override suspend fun onAuthenticated(pollCadence: PollCadence) { authenticatedCadence = pollCadence }
        override suspend fun ensureNotificationPermission() = true
        override fun onPollCadenceChanged(pollCadence: PollCadence) {}
        override fun runNotificationSync() {}
    }

    /** A store that counts its reads and, when [gate] is set, holds each read until it opens. */
    private class ProbeStore(private val gate: CompletableDeferred<Unit>?) : KeyValueStore {
        private val inner = MemoryStore()
        var reads = 0
        override suspend fun getString(key: String): String? {
            reads++
            gate?.await()
            return inner.getString(key)
        }
        override suspend fun putString(key: String, value: String) = inner.putString(key, value)
        override suspend fun remove(key: String) = inner.remove(key)
    }

    private class Fixture(
        val host: FakeHost,
        val models: FeedScreenModels,
        val stores: AppStores,
        val probes: Map<String, ProbeStore>,
        val tokens: MemoryTokens,
    )

    private fun fixture(
        loggedIn: Boolean,
        termsVersion: Int?,
        termsGate: CompletableDeferred<Unit>? = null,
        sessionExpired: () -> Boolean = { false },
        loginPredatesMessageScope: Boolean = false,
        sessionPlatform: SessionPlatform = NoopPlatform,
    ): Fixture {
        val token = AuthToken(
            "token", "refresh", Long.MAX_VALUE, "sess=1",
            requestedScope = if (loginPredatesMessageScope) null else RavelryAuthManager.SCOPE,
        )
        val tokens = MemoryTokens(if (loggedIn) token else null)
        val authRepository = AuthRepository(
            RavelryOAuthClient(HttpClient(MockEngine { respondOk() }), "id", "secret"),
            tokens,
        )
        val probes = mutableMapOf<String, ProbeStore>()
        val stores = AppStores { name ->
            probes.getOrPut(name) {
                ProbeStore(if (name == StoreNames.TERMS_ACCEPTANCE) termsGate else null)
            }
        }
        if (termsVersion != null) {
            runBlocking { stores.newTermsAcceptance().save(TermsAcceptance(version = termsVersion)) }
        }
        val api = navTestApiClient(sessionExpired = sessionExpired)
        val models = FeedScreenModels(
            apiClient = api,
            repository = FeedRepository(api, messagesEnabled = true),
            authRepository = authRepository,
            tokenStorage = tokens,
            scope = scope,
            stores = stores,
            sessionPlatform = sessionPlatform,
            readImage = { null },
            onAttendanceChanged = {},
        )
        val auth = AuthViewModel(authRepository, scope).also { it.checkStoredAuth() }
        return Fixture(FakeHost(auth), models, stores, probes, tokens)
    }

    @Test
    fun `a first launch shows the terms gate and then the login screen`() {
        val f = fixture(loggedIn = false, termsVersion = null)
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Before you continue")
        compose.onNodeWithText("Agree and continue").performClick()

        compose.awaitText("Log in with Ravelry")
        compose.onNodeWithText("Log in with Ravelry").assertIsDisplayed()
    }

    @Test
    fun `accepted terms and no session show the login screen`() {
        val f = fixture(loggedIn = false, termsVersion = CURRENT_TERMS_VERSION)
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Log in with Ravelry")
    }

    @Test
    fun `a logged in user with accepted terms sees the feed and the host is told`() {
        val f = fixture(loggedIn = true, termsVersion = CURRENT_TERMS_VERSION)
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Topic 100")
        compose.awaitDescription("Select group")
        compose.awaitState { f.host.authenticatedCadence != null }
    }

    @Test
    fun `a login from before the message scope is signed out once with a message`() {
        val f = fixture(loggedIn = true, termsVersion = CURRENT_TERMS_VERSION, loginPredatesMessageScope = true)
        // The settings of the signed-in account (the test user has id 42).
        runBlocking {
            f.stores.selectAccount("42", AccountSelection.generation)
            f.stores.newGroupOrder().save(listOf(3L, 1L, 2L).map(::GroupId))
        }
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Please sign in again to turn on Messages.")
        compose.awaitText("Log in with Ravelry")
        compose.onAllNodesWithText("Topic 100").assertCountEquals(0)
        assertEquals(null, f.tokens.stored)
        // The forced sign out keeps the user settings, here the group order. Nobody is signed
        // in, so nothing reads them; the account gets them back at its next login.
        assertEquals(null, runBlocking { f.stores.newGroupOrder().load() })
        assertEquals(
            listOf(GroupId(3L), GroupId(1L), GroupId(2L)),
            runBlocking {
                f.stores.selectAccount("42", AccountSelection.generation)
                f.stores.newGroupOrder().load()
            },
        )
        assertTrue(f.host.authenticatedCadence == null)
    }

    @Test
    fun `the forced sign out leaves the spinner when another reset is already running`() {
        val gate = CompletableDeferred<Unit>()
        val busy = object : SessionPlatform by NoopPlatform {
            override suspend fun clearWebSession() { gate.await() }
        }
        val f = fixture(
            loggedIn = true, termsVersion = CURRENT_TERMS_VERSION,
            loginPredatesMessageScope = true, sessionPlatform = busy,
        )
        // A reset (for example an expiry) is in flight when the launch check finds the old login.
        f.models.sessionEnd.end {}

        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Please sign in again to turn on Messages.")
        compose.awaitText("Log in with Ravelry")
        gate.complete(Unit)
    }

    @Test
    fun `a login that recorded its scope sees the feed and no message`() {
        val f = fixture(loggedIn = true, termsVersion = CURRENT_TERMS_VERSION)
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Topic 100")
        compose.onAllNodesWithText("Please sign in again to turn on Messages.").assertCountEquals(0)
    }

    @Test
    fun `a logged in user with stale terms sees the gate instead of the feed`() {
        val f = fixture(loggedIn = true, termsVersion = 0)
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Before you continue")
        assertTrue(f.host.authenticatedCadence == null)
    }

    @Test
    fun `nothing shows while the terms store is still loading`() {
        val gate = CompletableDeferred<Unit>()
        val f = fixture(loggedIn = true, termsVersion = CURRENT_TERMS_VERSION, termsGate = gate)
        compose.setContent { App(f.host, f.models) }

        // The session is known and the effects have run, but the terms read is held.
        compose.awaitState { f.host.auth.state.value is AuthState.Authenticated }
        compose.waitForIdle()
        compose.onAllNodesWithText("Topic 100").assertCountEquals(0)
        compose.onAllNodesWithText("Log in with Ravelry").assertCountEquals(0)
        compose.onAllNodesWithText("Before you continue").assertCountEquals(0)
        assertTrue(f.host.authenticatedCadence == null)

        gate.complete(Unit)
        compose.awaitText("Topic 100")
        compose.awaitState { f.host.authenticatedCadence != null }
    }

    @Test
    fun `the login web view takes the place of the login screen`() {
        val f = fixture(loggedIn = false, termsVersion = CURRENT_TERMS_VERSION)
        compose.setContent { App(f.host, f.models) }

        compose.awaitText("Log in with Ravelry")
        compose.onNodeWithText("Log in with Ravelry").performClick()

        compose.awaitNoText("Log in with Ravelry")
    }

    @Test
    fun `an expired session on the feed opens the login web view and logs out`() {
        var expired = false
        val f = fixture(loggedIn = true, termsVersion = CURRENT_TERMS_VERSION, sessionExpired = { expired })
        compose.setContent { App(f.host, f.models) }
        compose.awaitText("Topic 100")

        expired = true
        // load() skips a loaded feed (D19); the drawer's reload is the full path.
        f.models.feed.refreshGroups()

        compose.awaitState { f.host.auth.state.value is AuthState.Unauthenticated }
        compose.waitForIdle()
        compose.onAllNodesWithText("Topic 100").assertCountEquals(0)
        // The web view, not the login screen, takes over.
        compose.onAllNodesWithText("Log in with Ravelry").assertCountEquals(0)
    }

    @Test
    fun `theme and terms survive a recreation without a second read`() {
        val f = fixture(loggedIn = false, termsVersion = CURRENT_TERMS_VERSION)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { App(f.host, f.models) }
        compose.awaitText("Log in with Ravelry")
        val theme = f.probes.getValue(StoreNames.THEME_SETTINGS)
        val terms = f.probes.getValue(StoreNames.TERMS_ACCEPTANCE)
        compose.awaitState { theme.reads == 1 }
        val termsReads = terms.reads

        restoration.emulateSavedInstanceStateRestore()

        compose.awaitText("Log in with Ravelry")
        compose.waitForIdle()
        assertEquals(1, theme.reads)
        assertEquals(termsReads, terms.reads)
    }
}
