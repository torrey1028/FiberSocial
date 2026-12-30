package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import com.myhobbyislearning.fibersocial.debug.DebugLog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

// Ktor's HttpClientEngineBase sets coroutineContext = Dispatchers.IO, so even MockEngine
// runs engine calls on real IO threads. advanceUntilIdle() only advances the test
// scheduler and cannot complete those IO-dispatched coroutines.
//
// Fix: UnconfinedTestDispatcher runs launched coroutines eagerly until they first
// suspend (at the IO boundary). We then join() child jobs directly, which suspends
// the test until the real IO work finishes — dispatcher-agnostic.
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    @Test
    fun `initial state is Unauthenticated`() = runTest(UnconfinedTestDispatcher()) {
        val vm = AuthViewModel(AuthRepository(mockOAuthClient(TOKEN_JSON), FakeTokenStorage()), this)
        assertEquals(AuthState.Unauthenticated, vm.state.value)
    }

    @Test
    fun `failLogin surfaces the message as an Error state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = AuthViewModel(AuthRepository(mockOAuthClient(TOKEN_JSON), FakeTokenStorage()), this)
        vm.failLogin("Login could not be verified. Please try again.")
        assertEquals(
            "Login could not be verified. Please try again.",
            assertIs<AuthState.Error>(vm.state.value).message,
        )
    }

    @Test
    fun `onAuthCodeReceived transitions to Authenticated on success`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = AuthViewModel(AuthRepository(mockOAuthClient(TOKEN_JSON), FakeTokenStorage()), this)
            vm.onAuthCodeReceived("code", "verifier", "https://redirect")
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<AuthState.Authenticated>(vm.state.value)
            assertEquals("access123", state.token.accessToken)
        }

    @Test
    fun `onAuthCodeReceived falls back to a default message when the failure has none`() =
        runTest(UnconfinedTestDispatcher()) {
            val failClient = HttpClient(inlineMockEngine {
                throw RuntimeException()
            }) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = AuthViewModel(
                AuthRepository(RavelryOAuthClient(failClient, "id", "secret"), FakeTokenStorage()),
                this,
            )
            vm.onAuthCodeReceived("code", "verifier", "https://redirect")
            awaitChildren(coroutineContext[Job]!!)
            val message = assertIs<AuthState.Error>(vm.state.value).message
            assertEquals("Sign-in failed. Please try again.", message)
            assertFalse("connection" in message)
        }

    @Test
    fun `onAuthCodeReceived transitions to Error on network failure`() =
        runTest(UnconfinedTestDispatcher()) {
            val failClient = HttpClient(inlineMockEngine {
                throw kotlinx.io.IOException("Simulated network failure")
            }) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = AuthViewModel(
                AuthRepository(RavelryOAuthClient(failClient, "id", "secret"), FakeTokenStorage()),
                this,
            )
            vm.onAuthCodeReceived("code", "verifier", "https://redirect")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<AuthState.Error>(vm.state.value)
        }

    @Test
    fun `checkStoredAuth transitions to Authenticated when token exists`() =
        runTest(UnconfinedTestDispatcher()) {
            val storage = FakeTokenStorage()
            val repo = AuthRepository(mockOAuthClient(TOKEN_JSON), storage)
            repo.login("code", "verifier", "https://redirect") // seed storage
            val vm = AuthViewModel(repo, this)
            vm.checkStoredAuth()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<AuthState.Authenticated>(vm.state.value)
        }

    @Test
    fun `checkStoredAuth stays Unauthenticated when no token stored`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = AuthViewModel(AuthRepository(mockOAuthClient(TOKEN_JSON), FakeTokenStorage()), this)
            vm.checkStoredAuth()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(AuthState.Unauthenticated, vm.state.value)
        }

    private val oldLogin = AuthToken("old-access", "old-refresh", Long.MAX_VALUE, "sess=1")

    private fun TestScope.checked(storage: FakeTokenStorage): AuthViewModel {
        // A "launch" is a new view model over the same storage.
        val vm = AuthViewModel(AuthRepository(mockOAuthClient(TOKEN_JSON), storage), this)
        vm.checkStoredAuth()
        return vm
    }

    @Test
    fun `an upgrade with a login from before the message scope asks for one sign in`() =
        runTest(UnconfinedTestDispatcher()) {
            val storage = FakeTokenStorage().apply { seedToken(oldLogin) }
            val vm = checked(storage)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(AuthState.ReloginRequired, vm.state.value)
            // The host signs the user out (this stands for it), then shows the notice.
            storage.clear()
            DebugLog.log("a line of the old session")
            vm.noticeReloginForMessages()
            val shown = assertIs<AuthState.Error>(vm.state.value)
            assertEquals("Please sign in again to turn on Messages.", shown.message)
            assertEquals(true, shown.isNotice)
            assertEquals("", DebugLog.dump())
        }

    @Test
    fun `the launch after the forced sign out does not ask again`() =
        runTest(UnconfinedTestDispatcher()) {
            val storage = FakeTokenStorage().apply { seedToken(oldLogin) }
            checked(storage)
            storage.clear() // the one-time sign-out
            val second = checked(storage)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(AuthState.Unauthenticated, second.state.value)
        }

    @Test
    fun `a fresh install is never signed out`() = runTest(UnconfinedTestDispatcher()) {
        val vm = checked(FakeTokenStorage())
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(AuthState.Unauthenticated, vm.state.value)
    }

    @Test
    fun `a login made after the forced sign out is never signed out again`() =
        runTest(UnconfinedTestDispatcher()) {
            val storage = FakeTokenStorage().apply { seedToken(oldLogin) }
            checked(storage)
            storage.clear()
            val login = AuthViewModel(AuthRepository(mockOAuthClient(TOKEN_JSON), storage), this)
            login.onAuthCodeReceived("code", "verifier", "https://redirect")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<AuthState.Authenticated>(login.state.value)
            // Later launches, including after a normal sign-out and sign-in, and a refresh.
            assertIs<AuthState.Authenticated>(checked(storage).also { awaitChildren(coroutineContext[Job]!!) }.state.value)
            login.logout()
            awaitChildren(coroutineContext[Job]!!)
            login.onAuthCodeReceived("code", "verifier", "https://redirect")
            awaitChildren(coroutineContext[Job]!!)
            AuthRepository(mockOAuthClient(TOKEN_JSON), storage).refreshToken()
            assertIs<AuthState.Authenticated>(checked(storage).also { awaitChildren(coroutineContext[Job]!!) }.state.value)
        }

    @Test
    fun `a later version with any recorded scope does not sign out`() =
        runTest(UnconfinedTestDispatcher()) {
            // A login that recorded an older or a newer scope string than today's.
            for (recorded in listOf("forum-write offline", RavelryAuthManager.SCOPE + " future-scope")) {
                val storage = FakeTokenStorage().apply { seedToken(oldLogin.copy(requestedScope = recorded)) }
                val vm = checked(storage)
                awaitChildren(coroutineContext[Job]!!)
                assertIs<AuthState.Authenticated>(vm.state.value)
            }
        }

    @Test
    fun `logout clears state to Unauthenticated`() =
        runTest(UnconfinedTestDispatcher()) {
            val storage = FakeTokenStorage()
            val repo = AuthRepository(mockOAuthClient(TOKEN_JSON), storage)
            val vm = AuthViewModel(repo, this)

            vm.onAuthCodeReceived("code", "verifier", "https://redirect")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<AuthState.Authenticated>(vm.state.value)

            vm.logout()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(AuthState.Unauthenticated, vm.state.value)
        }
}
