package com.myhobbyislearning.fibersocial.net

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
        MockEngine { request ->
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
}
