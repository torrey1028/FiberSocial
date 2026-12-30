package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest

/** Direct tests for [RavelryWebTransport]: POST outcomes, XHR headers and the CSRF cache. */
class RavelryWebTransportTest {

    private val pageWithToken = """<html><head><meta name="authenticity-token" content="tok-1"></head></html>"""

    private fun storageWithCookie(cookie: String) =
        FakeFeedTokenStorage(AuthToken("test-token", "test-refresh", Long.MAX_VALUE, cookie))

    private fun transport(
        storage: FakeFeedTokenStorage = FakeFeedTokenStorage(),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = RavelryWebTransport(
        HttpClient(inlineMockEngine(handler)) { followRedirects = false },
        storage,
    )

    private suspend fun RavelryWebTransport.post(xhr: WebXhr? = null) =
        postWebForm("https://www.ravelry.com/x", Parameters.build { append("a", "b") }, "Test action", xhr)

    @Test
    fun `a scrape that gets a 429 is a rate limit and holds the next scrape back`() = runTest {
        var clock = 1_000L
        val waits = mutableListOf<Long>()
        var calls = 0
        val t = RavelryWebTransport(
            HttpClient(
                inlineMockEngine {
                    if (calls++ == 0) {
                        respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "4"))
                    } else {
                        respond("<html>ok</html>", HttpStatusCode.OK)
                    }
                },
            ) { followRedirects = false },
            storageWithCookie("c=1"),
            RateLimitBackoff(now = { clock }, pause = { waits += it; clock += it }),
        )
        val limited = assertFailsWith<RateLimitedException> {
            t.scrapeHtml("https://www.ravelry.com/groups/x", "/groups", "Group page")
        }
        assertEquals(4_000L, limited.retryAfterMs)

        t.scrapeHtml("https://www.ravelry.com/groups/x", "/groups", "Group page")

        assertEquals(listOf(4_000L), waits)
    }

    @Test
    fun `a redirect to the login page is session expiry`() = runTest {
        val t = transport {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
        }
        val e = assertFailsWith<SessionExpiredException> { t.post() }
        assertEquals("Test action redirected to login", e.message)
    }

    @Test
    fun `a redirect to the account pages is session expiry`() = runTest {
        val t = transport {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/account/login"))
        }
        assertFailsWith<SessionExpiredException> { t.post() }
    }

    @Test
    fun `a 401 is session expiry`() = runTest {
        val t = transport { respond("no", HttpStatusCode.Unauthorized) }
        assertFailsWith<SessionExpiredException> { t.post() }
    }

    @Test
    fun `a 403 is forbidden and never session expiry`() = runTest {
        val t = transport { respond("no", HttpStatusCode.Forbidden) }
        val e = assertFailsWith<ForbiddenException> { t.post() }
        // The literal status code stays out of the message (FeedErrorState matches it).
        assertTrue("403" !in e.message.orEmpty())
    }

    @Test
    fun `a redirect elsewhere is a Redirected outcome`() = runTest {
        // A permalink that merely contains "login" must not read as a login redirect.
        val t = transport {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/groups/login-fanatics"))
        }
        val outcome = assertIs<WebFormOutcome.Redirected>(t.post())
        assertEquals(HttpStatusCode.Found, outcome.status)
        assertEquals("/groups/login-fanatics", outcome.location)
    }

    @Test
    fun `a redirect with no location is a Redirected outcome`() = runTest {
        val t = transport { respond("", HttpStatusCode.Found) }
        assertNull(assertIs<WebFormOutcome.Redirected>(t.post()).location)
    }

    @Test
    fun `a 422 is a Rejected outcome with its body`() = runTest {
        val t = transport { respond("bad form", HttpStatusCode.UnprocessableEntity) }
        val outcome = assertIs<WebFormOutcome.Rejected>(t.post())
        assertEquals(HttpStatusCode.UnprocessableEntity, outcome.status)
        assertEquals("bad form", outcome.body)
    }

    @Test
    fun `a 500 is a Rejected outcome`() = runTest {
        val t = transport { respond("oops", HttpStatusCode.InternalServerError) }
        assertIs<WebFormOutcome.Rejected>(t.post())
    }

    @Test
    fun `a 200 is an Ok outcome with its body`() = runTest {
        val t = transport { respond("done", HttpStatusCode.OK) }
        val outcome = assertIs<WebFormOutcome.Ok>(t.post())
        assertEquals("done", outcome.body)
        assertEquals(HttpStatusCode.OK, outcome.status)
    }

    @Test
    fun `no stored cookie is session expiry and sends nothing`() = runTest {
        var calls = 0
        val t = transport(FakeFeedTokenStorage(AuthToken("t", "r", Long.MAX_VALUE, null))) {
            calls++
            respond("", HttpStatusCode.OK)
        }
        assertFailsWith<SessionExpiredException> { t.post() }
        assertFailsWith<SessionExpiredException> { t.scrapeHtml("https://www.ravelry.com/groups/x", "/groups/", "Group") }
        assertEquals(0, calls)
    }

    @Test
    fun `a plain post sends the cookie and a form body and no XHR headers`() = runTest {
        var seen: HttpRequestData? = null
        val t = transport {
            seen = it
            respond("", HttpStatusCode.OK)
        }
        t.post()
        val request = seen!!
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("sess=test", request.headers[HttpHeaders.Cookie])
        assertEquals("a=b", request.body.toByteArray().decodeToString())
        assertNull(request.headers["X-Requested-With"])
        assertNull(request.headers["X-CSRF-Token"])
    }

    @Test
    fun `an XHR post sends the Prototype headers the CSRF token and the referer`() = runTest {
        var seen: HttpRequestData? = null
        val t = transport {
            seen = it
            respond("", HttpStatusCode.OK)
        }
        t.post(WebXhr(referer = "https://www.ravelry.com/events/new", csrfToken = "csrf-9"))
        val headers = seen!!.headers
        assertEquals("XMLHttpRequest", headers["X-Requested-With"])
        assertTrue(headers[HttpHeaders.Accept].orEmpty().startsWith("text/javascript"))
        assertEquals("csrf-9", headers["X-CSRF-Token"])
        assertEquals("https://www.ravelry.com", headers[HttpHeaders.Origin])
        assertEquals("https://www.ravelry.com/events/new", headers[HttpHeaders.Referrer])
    }

    @Test
    fun `an XHR post without a token sends no CSRF header`() = runTest {
        var seen: HttpRequestData? = null
        val t = transport {
            seen = it
            respond("", HttpStatusCode.OK)
        }
        t.post(WebXhr(referer = "https://www.ravelry.com/x"))
        assertNull(seen!!.headers["X-CSRF-Token"])
    }

    @Test
    fun `scrapeHtml maps 403 to forbidden and 401 to session expiry`() = runTest {
        val forbidden = transport { respond("no", HttpStatusCode.Forbidden) }
        assertFailsWith<ForbiddenException> {
            forbidden.scrapeHtml("https://www.ravelry.com/groups/x", "/groups/", "Group")
        }
        val unauthorized = transport { respond("no", HttpStatusCode.Unauthorized) }
        assertFailsWith<SessionExpiredException> {
            unauthorized.scrapeHtml("https://www.ravelry.com/groups/x", "/groups/", "Group")
        }
    }

    @Test
    fun `scrapeHtml fails with a plain error on a 500`() = runTest {
        val t = transport { respond("no", HttpStatusCode.InternalServerError) }
        assertFailsWith<IllegalStateException> {
            t.scrapeHtml("https://www.ravelry.com/groups/x", "/groups/", "Group")
        }
    }

    @Test
    fun `scrapeHtml sends the XHR headers only when asked`() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val t = transport {
            seen += it
            respond("ok", HttpStatusCode.OK)
        }
        assertEquals("ok", t.scrapeHtml("https://www.ravelry.com/groups/x", "/groups/", "Group"))
        t.scrapeHtml("https://www.ravelry.com/groups/x", "/groups/", "Group", ajax = true)
        assertEquals("text/html", seen[0].headers[HttpHeaders.Accept])
        assertNull(seen[0].headers["X-Requested-With"])
        assertEquals("XMLHttpRequest", seen[1].headers["X-Requested-With"])
    }

    @Test
    fun `the CSRF token is scraped once and then served from the cache`() = runTest {
        var gets = 0
        val t = transport {
            gets++
            respond(pageWithToken, HttpStatusCode.OK)
        }
        assertEquals("tok-1", t.authenticityToken())
        assertEquals("tok-1", t.authenticityToken())
        assertEquals(1, gets)
    }

    @Test
    fun `a page with no CSRF token is an error and is not cached`() = runTest {
        var gets = 0
        val t = transport {
            gets++
            respond("<html></html>", HttpStatusCode.OK)
        }
        assertFailsWith<IllegalStateException> { t.authenticityToken() }
        assertFailsWith<IllegalStateException> { t.authenticityToken() }
        assertEquals(2, gets)
    }

    @Test
    fun `a login redirect on the token page is session expiry and nothing is cached`() = runTest {
        var gets = 0
        var dead = true
        val t = transport {
            gets++
            if (dead) {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
            } else {
                respond(pageWithToken, HttpStatusCode.OK)
            }
        }
        assertFailsWith<SessionExpiredException> { t.authenticityToken() }
        dead = false
        assertEquals("tok-1", t.authenticityToken())
        // The failed attempt cached nothing. The good one did.
        assertEquals("tok-1", t.authenticityToken())
        assertEquals(2, gets)
    }

    @Test
    fun `a followed redirect that lands on the login page is session expiry and nothing is cached`() = runTest {
        var gets = 0
        var dead = true
        val loginPage = """<meta name="authenticity-token" content="login-page-tok">"""
        val client = HttpClient(
            inlineMockEngine { request ->
                gets++
                when {
                    dead && request.url.encodedPath != "/login" ->
                        respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
                    dead && request.url.encodedPath == "/login" -> respond(loginPage, HttpStatusCode.OK)
                    else -> respond(pageWithToken, HttpStatusCode.OK)
                }
            },
        ) { followRedirects = true }
        val t = RavelryWebTransport(client, storageWithCookie("sess=one"))

        assertFailsWith<SessionExpiredException> { t.authenticityToken() }
        dead = false
        val getsBefore = gets
        assertEquals("tok-1", t.authenticityToken())
        // The login page's token was never cached: the second call went to the network.
        assertEquals(true, gets > getsBefore)
    }

    @Test
    fun `a 403 on the token page is forbidden and nothing is cached`() = runTest {
        var gets = 0
        val t = transport {
            gets++
            respond(pageWithToken, HttpStatusCode.Forbidden)
        }
        assertFailsWith<ForbiddenException> { t.authenticityToken() }
        assertFailsWith<ForbiddenException> { t.authenticityToken() }
        assertEquals(2, gets)
    }

    @Test
    fun `a good token page is cached across calls`() = runTest {
        var gets = 0
        val t = transport {
            gets++
            respond(pageWithToken, HttpStatusCode.OK)
        }
        assertEquals("tok-1", t.authenticityToken())
        assertEquals("tok-1", t.authenticityToken())
        assertEquals(1, gets)
    }

    @Test
    fun `a 401 on the token page is session expiry`() = runTest {
        val t = transport { respond(pageWithToken, HttpStatusCode.Unauthorized) }
        assertFailsWith<SessionExpiredException> { t.authenticityToken() }
    }

    @Test
    fun `a server error on the token page is an error and its token is not cached`() = runTest {
        var gets = 0
        val t = transport {
            gets++
            respond(pageWithToken, HttpStatusCode.InternalServerError)
        }
        assertFailsWith<IllegalStateException> { t.authenticityToken() }
        assertFailsWith<IllegalStateException> { t.authenticityToken() }
        assertEquals(2, gets)
    }

    @Test
    fun `a changed session cookie gets its own CSRF token`() = runTest {
        val storage = storageWithCookie("sess=one")
        val cookiesSeen = mutableListOf<String?>()
        val t = transport(storage) {
            cookiesSeen += it.headers[HttpHeaders.Cookie]
            respond(
                """<meta name="authenticity-token" content="tok-for-${it.headers[HttpHeaders.Cookie]}">""",
                HttpStatusCode.OK,
            )
        }
        assertEquals("tok-for-sess=one", t.authenticityToken())
        storage.save(AuthToken("test-token", "r", Long.MAX_VALUE, "sess=two"))
        assertEquals("tok-for-sess=two", t.authenticityToken())
        // Back on the first cookie: the old token is not served for the new session.
        assertEquals(listOf<String?>("sess=one", "sess=two"), cookiesSeen)
    }

    @Test
    fun `clearing the session cache forces a new scrape`() = runTest {
        var gets = 0
        val t = transport {
            gets++
            respond(pageWithToken, HttpStatusCode.OK)
        }
        t.authenticityToken()
        t.clearSessionCache()
        t.authenticityToken()
        assertEquals(2, gets)
    }

    @Test
    fun `concurrent callers share one CSRF scrape`() = runTest {
        var gets = 0
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val t = transport {
            gets++
            entered.complete(Unit)
            gate.await()
            respond(pageWithToken, HttpStatusCode.OK)
        }
        val first = async { t.authenticityToken() }
        // The first caller is now inside the scrape and holds the cache lock.
        entered.await()
        val others = List(3) { async { t.authenticityToken() } }
        gate.complete(Unit)
        assertEquals(List(4) { "tok-1" }, (listOf(first) + others).awaitAll())
        assertEquals(1, gets)
    }

    @Test
    fun `a token post appends the token after the given parameters`() = runTest {
        val bodies = mutableListOf<String>()
        val t = transport {
            if (it.method == HttpMethod.Get) {
                respond(pageWithToken, HttpStatusCode.OK)
            } else {
                bodies += it.body.toByteArray().decodeToString()
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/groups/x"))
            }
        }
        val outcome = t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") { append("_method", "put") }
        assertIs<WebFormOutcome.Redirected>(outcome)
        assertEquals(listOf("_method=put&authenticity_token=tok-1"), bodies)
    }

    @Test
    fun `a token post that is rejected drops the cached token`() = runTest {
        var gets = 0
        val t = transport {
            if (it.method == HttpMethod.Get) {
                gets++
                respond(pageWithToken, HttpStatusCode.OK)
            } else {
                respond("stale", HttpStatusCode.UnprocessableEntity)
            }
        }
        assertIs<WebFormOutcome.Rejected>(t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") {})
        assertIs<WebFormOutcome.Rejected>(t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") {})
        assertEquals(2, gets)
    }

    @Test
    fun `a token post that bounces to login drops the cached token and expires the session`() = runTest {
        var gets = 0
        val t = transport {
            if (it.method == HttpMethod.Get) {
                gets++
                respond(pageWithToken, HttpStatusCode.OK)
            } else {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/login"))
            }
        }
        assertFailsWith<SessionExpiredException> { t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") {} }
        assertFailsWith<SessionExpiredException> { t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") {} }
        assertEquals(2, gets)
    }

    @Test
    fun `a token post that is forbidden keeps the cached token`() = runTest {
        var gets = 0
        val t = transport {
            if (it.method == HttpMethod.Get) {
                gets++
                respond(pageWithToken, HttpStatusCode.OK)
            } else {
                respond("no", HttpStatusCode.Forbidden)
            }
        }
        assertFailsWith<ForbiddenException> { t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") {} }
        assertFailsWith<ForbiddenException> { t.postWithAuthenticityToken("https://www.ravelry.com/x", "Act") {} }
        assertEquals(1, gets)
    }
}
