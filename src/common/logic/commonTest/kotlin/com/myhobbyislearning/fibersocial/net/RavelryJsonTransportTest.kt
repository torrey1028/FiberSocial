package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.HttpException
import com.myhobbyislearning.fibersocial.auth.OAuthRejectedException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** Direct tests for [RavelryJsonTransport]: status mapping, the Bearer header and refresh. */
class RavelryJsonTransportTest {

    private val farFuture = Long.MAX_VALUE

    private fun transport(
        storage: FakeFeedTokenStorage = FakeFeedTokenStorage(),
        refresh: (suspend () -> Unit)? = null,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = RavelryJsonTransport(HttpClient(MockEngine(handler)), storage, refresh)

    @Test
    fun `a 2xx response returns the body`() = runTest {
        val t = transport { respond("""{"ok":true}""", HttpStatusCode.OK) }
        assertEquals("""{"ok":true}""", t.get("/x.json"))
    }

    @Test
    fun `a 429 is a rate limit with its Retry-After and not an HttpException`() = runTest {
        val t = transport {
            respond("slow down", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "7"))
        }
        val e = assertFailsWith<RateLimitedException> { t.get("/x.json") }
        assertEquals(7_000L, e.retryAfterMs)
    }

    @Test
    fun `a write during a pause fails at once and sends nothing while a read waits`() = runTest {
        var clock = 5_000L
        val waits = mutableListOf<Long>()
        val methods = mutableListOf<HttpMethod>()
        var calls = 0
        val t = RavelryJsonTransport(
            HttpClient(
                MockEngine { request ->
                    methods += request.method
                    if (calls++ == 0) {
                        respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "9"))
                    } else {
                        respond("{}", HttpStatusCode.OK)
                    }
                },
            ),
            FakeFeedTokenStorage(),
            backoff = RateLimitBackoff(now = { clock }, pause = { waits += it; clock += it }),
        )
        assertFailsWith<RateLimitedException> { t.get("/x.json") }

        val post = assertFailsWith<RateLimitedException> { t.post("/y.json") }
        val delete = assertFailsWith<RateLimitedException> { t.delete("/y.json") }

        assertEquals(9_000L, post.retryAfterMs)
        assertEquals(9_000L, delete.retryAfterMs)
        assertEquals(listOf(HttpMethod.Get), methods)
        assertEquals(emptyList(), waits)
        assertEquals("{}", t.get("/x.json"))
        assertEquals(listOf(9_000L), waits)
    }

    @Test
    fun `a post with waitForPause waits for the pause like a read and then goes out`() = runTest {
        var clock = 5_000L
        val waits = mutableListOf<Long>()
        val methods = mutableListOf<HttpMethod>()
        var calls = 0
        val t = RavelryJsonTransport(
            HttpClient(
                MockEngine { request ->
                    methods += request.method
                    if (calls++ == 0) {
                        respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "9"))
                    } else {
                        respond("{}", HttpStatusCode.OK)
                    }
                },
            ),
            FakeFeedTokenStorage(),
            backoff = RateLimitBackoff(now = { clock }, pause = { waits += it; clock += it }),
        )
        assertFailsWith<RateLimitedException> { t.get("/x.json") }

        assertEquals("{}", t.post("/y.json", waitForPause = true))

        assertEquals(listOf(9_000L), waits)
        assertEquals(listOf(HttpMethod.Get, HttpMethod.Post), methods)
    }

    @Test
    fun `a write goes out when no pause runs`() = runTest {
        val t = transport { respond("{}", HttpStatusCode.OK) }
        assertEquals("{}", t.post("/y.json"))
        assertEquals("{}", t.delete("/y.json"))
    }

    @Test
    fun `a 429 without a readable Retry-After has no wait in the exception`() = runTest {
        val t = transport { respond("", HttpStatusCode.TooManyRequests) }
        assertEquals(null, assertFailsWith<RateLimitedException> { t.get("/x.json") }.retryAfterMs)
    }

    @Test
    fun `after a 429 the next request waits for the Retry-After and then goes out`() = runTest {
        var clock = 5_000L
        val waits = mutableListOf<Long>()
        var calls = 0
        val t = RavelryJsonTransport(
            HttpClient(
                MockEngine {
                    if (calls++ == 0) {
                        respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "9"))
                    } else {
                        respond("{}", HttpStatusCode.OK)
                    }
                },
            ),
            FakeFeedTokenStorage(),
            backoff = RateLimitBackoff(now = { clock }, pause = { waits += it; clock += it }),
        )
        assertFailsWith<RateLimitedException> { t.get("/x.json") }
        assertEquals(emptyList(), waits)

        assertEquals("{}", t.get("/x.json"))

        assertEquals(listOf(9_000L), waits)
        assertEquals(2, calls)
    }

    @Test
    fun `every request carries the Bearer header and the right method and url`() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val t = transport {
            seen += it
            respond("{}", HttpStatusCode.OK)
        }
        t.get("/a.json") { append("page", "2") }
        t.post("/b.json", query = { append("vote", "1") })
        t.post("/c.json", form = Parameters.build { append("body", "hi there") })
        t.delete("/d.json")
        assertEquals(listOf("/a.json", "/b.json", "/c.json", "/d.json"), seen.map { it.url.encodedPath })
        assertEquals(
            listOf(HttpMethod.Get, HttpMethod.Post, HttpMethod.Post, HttpMethod.Delete),
            seen.map { it.method },
        )
        assertTrue(seen.all { it.url.host == "api.ravelry.com" })
        assertTrue(seen.all { it.headers[HttpHeaders.Authorization] == "Bearer test-token" })
        assertEquals("2", seen[0].url.parameters["page"])
        assertEquals("1", seen[1].url.parameters["vote"])
        assertEquals("body=hi+there", seen[2].body.toByteArray().decodeToString())
        // Free text goes in the body, never the URL.
        assertEquals(null, seen[2].url.parameters["body"])
    }

    @Test
    fun `no stored token is session expiry and sends nothing`() = runTest {
        var calls = 0
        val t = transport(FakeFeedTokenStorage(initial = null)) {
            calls++
            respond("{}", HttpStatusCode.OK)
        }
        assertFailsWith<SessionExpiredException> { t.get("/x.json") }
        assertEquals(0, calls)
    }

    @Test
    fun `a 401 refreshes once and retries with the new token`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
        var refreshes = 0
        val auths = mutableListOf<String?>()
        val t = transport(storage, refresh = {
            refreshes++
            storage.save(AuthToken("new", "r", farFuture))
        }) {
            auths += it.headers[HttpHeaders.Authorization]
            if (it.headers[HttpHeaders.Authorization] == "Bearer old") {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                respond("done", HttpStatusCode.OK)
            }
        }
        assertEquals("done", t.get("/x.json"))
        assertEquals(1, refreshes)
        assertEquals(listOf<String?>("Bearer old", "Bearer new"), auths)
    }

    @Test
    fun `a 401 after the retry is session expiry`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
        var calls = 0
        val t = transport(storage, refresh = { storage.save(AuthToken("new", "r", farFuture)) }) {
            calls++
            respond("", HttpStatusCode.Unauthorized)
        }
        assertFailsWith<SessionExpiredException> { t.get("/x.json") }
        assertEquals(2, calls)
    }

    @Test
    fun `a 401 with no refresh callback is session expiry`() = runTest {
        val t = transport(refresh = null) { respond("", HttpStatusCode.Unauthorized) }
        assertFailsWith<SessionExpiredException> { t.get("/x.json") }
    }

    @Test
    fun `a rejected refresh is session expiry but a transient refresh failure is not`() = runTest {
        val rejected = transport(refresh = { throw OAuthRejectedException(400, "invalid_grant") }) {
            respond("", HttpStatusCode.Unauthorized)
        }
        assertFailsWith<SessionExpiredException> { rejected.get("/x.json") }

        val flaky = transport(refresh = { throw IllegalStateException("network down") }) {
            respond("", HttpStatusCode.Unauthorized)
        }
        val e = assertFailsWith<IllegalStateException> { flaky.get("/x.json") }
        assertEquals("network down", e.message)
    }

    @Test
    fun `a permission 403 is Forbidden and never refreshes`() = runTest {
        var refreshes = 0
        val t = transport(refresh = { refreshes++ }) {
            respond("""{"errors":["no"]}""", HttpStatusCode.Forbidden)
        }
        assertFailsWith<ForbiddenException> { t.get("/x.json") }
        assertEquals(0, refreshes)
    }

    @Test
    fun `an invalid-token gateway 403 refreshes and retries`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
        var refreshes = 0
        val t = transport(storage, refresh = {
            refreshes++
            storage.save(AuthToken("new", "r", farFuture))
        }) {
            if (it.headers[HttpHeaders.Authorization] == "Bearer old") {
                respond("OAuth 2 token is not valid", HttpStatusCode.Forbidden)
            } else {
                respond("ok", HttpStatusCode.OK)
            }
        }
        assertEquals("ok", t.get("/x.json"))
        assertEquals(1, refreshes)
    }

    @Test
    fun `a permission 403 on the retry is Forbidden and an invalid-token 403 is session expiry`() = runTest {
        val cases = listOf("""{"errors":["no"]}""" to false, "OAuth 2 token is not valid" to true)
        for ((retryBody, expectExpired) in cases) {
            val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
            val t = transport(storage, refresh = { storage.save(AuthToken("new", "r", farFuture)) }) {
                if (it.headers[HttpHeaders.Authorization] == "Bearer old") {
                    respond("", HttpStatusCode.Unauthorized)
                } else {
                    respond(retryBody, HttpStatusCode.Forbidden)
                }
            }
            if (expectExpired) assertFailsWith<SessionExpiredException> { t.get("/x.json") }
            else assertFailsWith<ForbiddenException> { t.get("/x.json") }
        }
    }

    @Test
    fun `any other non-2xx status is HttpException with a redacted path`() = runTest {
        for (status in listOf(HttpStatusCode.NotFound, HttpStatusCode.InternalServerError, HttpStatusCode.BadGateway)) {
            val t = transport { respond("<html>no</html>", status) }
            val e = assertFailsWith<HttpException> { t.get("/people/alice/projects.json") }
            assertEquals(status.value, e.status)
            assertEquals("/people/<user>/projects.json", e.path)
        }
    }

    @Test
    fun `a token about to expire is refreshed before the request`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", 0L))
        var refreshes = 0
        val auths = mutableListOf<String?>()
        val t = transport(storage, refresh = {
            refreshes++
            storage.save(AuthToken("new", "r", farFuture))
        }) {
            auths += it.headers[HttpHeaders.Authorization]
            respond("ok", HttpStatusCode.OK)
        }
        t.get("/x.json")
        assertEquals(1, refreshes)
        assertEquals(listOf<String?>("Bearer new"), auths)
    }

    // The handler holds every "Bearer old" request until all [expected] have arrived, then
    // answers 401 to all of them together, so every caller gets a 401 for the stale token.
    // What the barrier does not guarantee is when each caller's 401 is back on the test thread
    // and reaches tryRefresh: that is why slowRefreshWindow below uses real time. Checked by
    // mutation: with refreshMutex.withLock removed, both concurrency tests below fail. With
    // the mutex made per-instance, the cross-instance test fails.
    private class Barrier(private val expected: Int) {
        private val gate = CompletableDeferred<Unit>()
        private val lock = Mutex()
        private var arrived = 0

        suspend fun await() {
            lock.withLock { if (++arrived == expected) gate.complete(Unit) }
            gate.await()
        }
    }

    // Keeps the first refresh in flight for 50 ms of real time. The other callers' 401s arrive
    // from IO threads, so a virtual-time or yield() window could end before a second caller
    // reaches tryRefresh. Real time costs 50 ms and never fails correct code: with the lock in
    // place the window length does not matter. Without it, a second caller almost always still
    // sees the old token and refreshes again.
    private suspend fun slowRefreshWindow() = withContext(Dispatchers.Default) { delay(50) }

    private fun contendedHandler(
        barrier: Barrier,
    ): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = {
        if (it.headers[HttpHeaders.Authorization] == "Bearer old") {
            barrier.await()
            respond("", HttpStatusCode.Unauthorized)
        } else {
            respond("ok", HttpStatusCode.OK)
        }
    }

    @Test
    fun `concurrent 401s run one refresh`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
        var refreshes = 0
        val t = transport(storage, refresh = {
            refreshes++
            slowRefreshWindow()
            storage.save(AuthToken("new", "r", farFuture))
        }, handler = contendedHandler(Barrier(8)))
        val results = (1..8).map { async { t.get("/x$it.json") } }.awaitAll()
        assertEquals(List(8) { "ok" }, results)
        assertEquals(1, refreshes)
    }

    @Test
    fun `the refresh lock is shared across transport instances`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
        var refreshes = 0
        val refresh: suspend () -> Unit = {
            refreshes++
            slowRefreshWindow()
            storage.save(AuthToken("new", "r", farFuture))
        }
        val handler = contendedHandler(Barrier(2))
        val a = transport(storage, refresh, handler)
        val b = transport(storage, refresh, handler)
        listOf(async { a.get("/a.json") }, async { b.get("/b.json") }).awaitAll()
        assertEquals(1, refreshes)
    }

    @Test
    fun `a cancellation from the refresh callback is rethrown and not session expiry`() = runTest {
        val t = transport(refresh = { throw CancellationException("cancelled") }) {
            respond("", HttpStatusCode.Unauthorized)
        }
        assertFailsWith<CancellationException> { t.get("/x.json") }
    }

    @Test
    fun `a cancellation from the proactive refresh is rethrown and sends nothing`() = runTest {
        var calls = 0
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", 0L))
        val t = transport(storage, refresh = { throw CancellationException("cancelled") }) {
            calls++
            respond("ok", HttpStatusCode.OK)
        }
        assertFailsWith<CancellationException> { t.get("/x.json") }
        assertEquals(0, calls)
    }

    @Test
    fun `a failing proactive refresh is swallowed and the request still runs`() = runTest {
        val auths = mutableListOf<String?>()
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", 0L))
        val t = transport(storage, refresh = { throw IllegalStateException("network down") }) {
            auths += it.headers[HttpHeaders.Authorization]
            respond("ok", HttpStatusCode.OK)
        }
        assertEquals("ok", t.get("/x.json"))
        assertEquals(listOf<String?>("Bearer old"), auths)
    }

    @Test
    fun `a non-2xx status on the retried request is HttpException`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("old", "r", farFuture))
        val t = transport(storage, refresh = { storage.save(AuthToken("new", "r", farFuture)) }) {
            if (it.headers[HttpHeaders.Authorization] == "Bearer old") {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                respond("oops", HttpStatusCode.InternalServerError)
            }
        }
        val e = assertFailsWith<HttpException> { t.get("/people/alice/x.json") }
        assertEquals(500, e.status)
        assertEquals("/people/<user>/x.json", e.path)
    }
}
