package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.testing.RequestCounter
import io.ktor.client.engine.mock.respond
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class AuthRepositoryTest {

    private fun makeRepo(
        responseJson: String = TOKEN_JSON,
        storage: FakeTokenStorage = FakeTokenStorage(),
    ) = AuthRepository(mockOAuthClient(responseJson), storage)

    @Test
    fun `login exchanges code and returns token`() = runTest {
        val token = makeRepo().login("code", "verifier", "https://redirect")
        assertEquals("access123", token.accessToken)
        assertEquals("refresh456", token.refreshToken)
    }

    @Test
    fun `login saves token to storage`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        val token = repo.login("code", "verifier", "https://redirect")
        assertEquals(token, storage.load())
    }

    @Test
    fun `login records the requested scope and a refresh keeps it`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        assertEquals(RavelryAuthManager.SCOPE, repo.login("code", "verifier", "https://redirect").requestedScope)
        assertEquals(RavelryAuthManager.SCOPE, repo.refreshToken().requestedScope)
        assertEquals(RavelryAuthManager.SCOPE, storage.load()?.requestedScope)
    }

    @Test
    fun `a refresh does not add a scope to a login that predates it`() = runTest {
        val storage = FakeTokenStorage().apply { seedToken(AuthToken("a", "r", 0L)) }
        assertNull(makeRepo(storage = storage).refreshToken().requestedScope)
    }

    @Test
    fun `getStoredToken returns null when storage is empty`() = runTest {
        assertNull(makeRepo().getStoredToken())
    }

    @Test
    fun `getStoredToken returns previously saved token`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        val token = repo.login("code", "verifier", "https://redirect")
        assertEquals(token, repo.getStoredToken())
    }

    @Test
    fun `refreshToken loads stored token and exchanges it`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        repo.login("code", "verifier", "https://redirect")

        val refreshJson =
            """{"access_token":"new-access","refresh_token":"new-refresh","expires_in":3600}"""
        val refreshRepo = AuthRepository(mockOAuthClient(refreshJson), storage)
        val refreshed = refreshRepo.refreshToken()

        assertEquals("new-access", refreshed.accessToken)
        assertEquals("new-access", storage.load()?.accessToken)
    }

    @Test
    fun `refreshToken throws SessionExpired when no stored token`() = runTest {
        assertFailsWith<SessionExpiredException> {
            makeRepo().refreshToken()
        }
    }

    @Test
    fun `logout clears storage`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        repo.login("code", "verifier", "https://redirect")
        repo.logout()
        assertNull(storage.load())
    }

    @Test
    fun `login stores sessionCookie alongside token`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        repo.login("code", "verifier", "https://redirect", sessionCookie = "sess=abc")
        assertEquals("sess=abc", storage.load()?.sessionCookie)
    }

    @Test
    fun `login with null sessionCookie stores null`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        repo.login("code", "verifier", "https://redirect", sessionCookie = null)
        assertNull(storage.load()?.sessionCookie)
    }

    @Test
    fun `refreshToken preserves sessionCookie from stored token`() = runTest {
        val storage = FakeTokenStorage()
        val repo = makeRepo(storage = storage)
        repo.login("code", "verifier", "https://redirect", sessionCookie = "sess=abc")

        val refreshJson =
            """{"access_token":"new-access","refresh_token":"new-refresh","expires_in":3600}"""
        val refreshed = AuthRepository(mockOAuthClient(refreshJson), storage).refreshToken()

        assertEquals("sess=abc", refreshed.sessionCookie)
        assertEquals("sess=abc", storage.load()?.sessionCookie)
    }

    @Test
    fun `a refresh that finishes after logout does not re-save the token`() = runTest {
        val storage = FakeTokenStorage()
        storage.seedToken(AuthToken("old", "old-refresh", 1L))
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val reached = kotlinx.coroutines.CompletableDeferred<Unit>()
        val client = RavelryOAuthClient(
            io.ktor.client.HttpClient(io.ktor.client.engine.mock.MockEngine {
                reached.complete(Unit)
                release.await()
                respond(
                    content = TOKEN_JSON,
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf("Content-Type", "application/json"),
                )
            }) {
                install(io.ktor.client.plugins.contentnegotiation.ContentNegotiation) {
                    json(kotlinx.serialization.json.Json { ignoreUnknownKeys = true })
                }
            },
            "client-id",
            "client-secret",
        )
        val repo = AuthRepository(client, storage)

        val refresh = kotlinx.coroutines.CompletableDeferred<Result<AuthToken>>()
        val job = launch(kotlinx.coroutines.Dispatchers.Default) {
            refresh.complete(runCatching { repo.refreshToken() })
        }
        // Let the refresh reach the network call, then log out and let it finish.
        reached.await()
        repo.logout()
        release.complete(Unit)
        job.join()

        assertNull(storage.load())
        assertTrue(refresh.await().exceptionOrNull() is SessionExpiredException)
    }

    @Test
    fun `a logout on one repository instance is not undone by a refresh on another`() = runTest {
        // The app builds one AuthRepository per screen model, so logout and refresh run on
        // different instances over the same storage. Hold the refresh inside its locked
        // check-then-save, run logout on the other instance, then let the refresh go on.
        val inner = FakeTokenStorage()
        inner.seedToken(AuthToken("old", "old-refresh", 1L))
        val insideLock = kotlinx.coroutines.CompletableDeferred<Unit>()
        val proceed = kotlinx.coroutines.CompletableDeferred<Unit>()
        val loads = RequestCounter()
        val storage = object : TokenStorage {
            override suspend fun save(token: AuthToken) = inner.save(token)
            override suspend fun clear() = inner.clear()
            override suspend fun load(): AuthToken? {
                val value = inner.load()
                // Load 1 is the refresh's own read; load 2 is the check inside the lock.
                if (loads.increment() == 2) {
                    insideLock.complete(Unit)
                    proceed.await()
                }
                return value
            }
        }
        val refresher = AuthRepository(mockOAuthClient(TOKEN_JSON), storage)
        val loggerOut = AuthRepository(mockOAuthClient(TOKEN_JSON), storage)

        val refresh = launch(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { refresher.refreshToken() }
        }
        insideLock.await()
        val logout = launch(kotlinx.coroutines.Dispatchers.Default) { loggerOut.logout() }
        // Give the logout real time to run if nothing makes it wait for the refresh.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.delay(200)
        }
        proceed.complete(Unit)
        refresh.join()
        logout.join()

        assertNull(inner.load())
    }
}
