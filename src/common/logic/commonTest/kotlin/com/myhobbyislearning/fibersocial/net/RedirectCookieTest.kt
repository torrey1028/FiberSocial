package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/**
 * Pins the client's redirect behaviour (tech-debt API-F15): the shared client follows
 * redirects, and a hand-set Cookie header never travels to another host on a hop.
 */
class RedirectCookieTest {

    private fun client(seen: MutableList<Pair<String, String?>>) = HttpClient(
        inlineMockEngine { request ->
            seen += request.url.host to request.headers[HttpHeaders.Cookie]
            if (request.url.host == "www.ravelry.com") {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://cdn.example.net/img"))
            } else {
                respond("final", HttpStatusCode.OK)
            }
        },
    ) { installRavelryDefaults() }

    @Test
    fun `a redirect to another host does not carry the session cookie`() = runTest {
        val seen = mutableListOf<Pair<String, String?>>()
        val body = client(seen).get("https://www.ravelry.com/start") {
            header(HttpHeaders.Cookie, "_ravelry_session=secret")
        }.bodyAsText()

        assertEquals("final", body)
        assertEquals(listOf("www.ravelry.com", "cdn.example.net"), seen.map { it.first })
        assertEquals("_ravelry_session=secret", seen[0].second)
        assertNull(seen[1].second)
    }

    /** Serves a 302 per `host/path` key (never by arrival order) and records each hop's Cookie. */
    private fun scrapeClient(
        redirects: Map<String, String>,
        seen: MutableList<Pair<String, String?>>,
    ) = HttpClient(
        inlineMockEngine { request ->
            val key = request.url.host + request.url.encodedPath
            seen += key to request.headers[HttpHeaders.Cookie]
            val target = redirects[key]
            if (target != null) {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, target))
            } else {
                respond("final", HttpStatusCode.OK)
            }
        },
    ) { installRavelryDefaults() }

    private val storage = FakeFeedTokenStorage(AuthToken("t", "r", Long.MAX_VALUE, "_ravelry_session=secret"))

    @Test
    fun `scrapeHtml keeps the session cookie on a same-host redirect`() = runTest {
        val seen = mutableListOf<Pair<String, String?>>()
        val transport = RavelryWebTransport(
            scrapeClient(mapOf("www.ravelry.com/a" to "https://www.ravelry.com/b"), seen),
            storage,
        )

        val body = transport.scrapeHtml("https://www.ravelry.com/a", "/b", "Test page")

        assertEquals("final", body)
        assertEquals(listOf("www.ravelry.com/a", "www.ravelry.com/b"), seen.map { it.first })
        assertEquals("_ravelry_session=secret", seen[0].second)
        assertEquals("_ravelry_session=secret", seen[1].second)
    }

    @Test
    fun `scrapeHtml does not send the session cookie to another host on a redirect`() = runTest {
        val seen = mutableListOf<Pair<String, String?>>()
        val transport = RavelryWebTransport(
            scrapeClient(mapOf("www.ravelry.com/a" to "https://cdn.example.net/b"), seen),
            storage,
        )

        transport.scrapeHtml("https://www.ravelry.com/a", "/b", "Test page")

        assertEquals(listOf("www.ravelry.com/a", "cdn.example.net/b"), seen.map { it.first })
        assertEquals("_ravelry_session=secret", seen[0].second)
        assertNull(seen[1].second)
    }
}
