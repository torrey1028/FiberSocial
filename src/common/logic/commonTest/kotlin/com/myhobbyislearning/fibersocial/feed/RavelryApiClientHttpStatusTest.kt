package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.HttpException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.RavelryException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** The JSON API path must throw a typed exception for a non-2xx status (WP4 part 1). */
class RavelryApiClientHttpStatusTest {

    private fun client(
        status: HttpStatusCode,
        body: String,
        contentType: ContentType = ContentType.Application.Json,
        storage: FakeFeedTokenStorage = FakeFeedTokenStorage(),
        refresh: (suspend () -> Unit)? = null,
    ): RavelryApiClient {
        val engine = inlineMockEngine {
            respond(body, status, headersOf("Content-Type", contentType.toString()))
        }
        val http = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(http, storage, refresh)
    }

    private val unitWrites: List<Pair<String, suspend RavelryApiClient.() -> Unit>> = listOf(
        "markTopicRead" to { markTopicRead(TopicId(1L), 2) },
        "markMessageRead" to { markMessageRead(1L) },
        "markMessageUnread" to { markMessageUnread(1L) },
        "archiveMessage" to { archiveMessage(1L) },
        "unarchiveMessage" to { unarchiveMessage(1L) },
        "deleteMessage" to { deleteMessage(1L) },
        "deleteComment" to { deleteComment(1L) },
    )

    @Test
    fun `each unit write throws HttpException on 404 and 500`() = runTest {
        for ((name, call) in unitWrites) {
            for (status in listOf(HttpStatusCode.NotFound, HttpStatusCode.InternalServerError)) {
                val e = assertFailsWith<HttpException>("$name on ${status.value}") {
                    client(status, """{"error":"nope"}""").call()
                }
                assertEquals(status.value, e.status)
            }
        }
    }

    @Test
    fun `each unit write still succeeds on 200`() = runTest {
        for ((_, call) in unitWrites) client(HttpStatusCode.OK, "{}").call()
    }

    @Test
    fun `a paged read throws on a JSON error body with 500 instead of returning an empty page`() = runTest {
        val c = client(HttpStatusCode.InternalServerError, """{"error":"boom"}""")
        assertFailsWith<HttpException> { c.getTopicPosts(TopicId(1L)) }
        assertFailsWith<HttpException> { c.getGroupTopics(ForumId(1L)) }
    }

    @Test
    fun `an HTML 500 body gives HttpException with no decoder text`() = runTest {
        val c = client(HttpStatusCode.InternalServerError, "<html>oops</html>", ContentType.Text.Html)
        val e = assertFailsWith<HttpException> { c.getTopicPosts(TopicId(1L)) }
        assertFalse("JSON" in e.message.orEmpty())
        assertFalse("<html" in e.message.orEmpty())
    }

    @Test
    fun `the HttpException message holds no status digits and no path`() = runTest {
        for (status in listOf(HttpStatusCode.NotFound, HttpStatusCode.InternalServerError)) {
            val e = assertFailsWith<HttpException> { client(status, "{}").getTopicPosts(TopicId(4242L)) }
            val message = e.message.orEmpty()
            assertFalse(status.value.toString() in message)
            assertFalse("4242" in message)
            assertFalse("topics" in message)
            assertTrue(e.path.isNotEmpty())
        }
    }

    @Test
    fun `a 429 is a RateLimitedException whose message holds no status digits`() = runTest {
        val e = assertFailsWith<RateLimitedException> {
            client(HttpStatusCode.TooManyRequests, "{}").getTopicPosts(TopicId(4242L))
        }
        assertFalse("429" in e.message.orEmpty())
        assertFalse("4242" in e.message.orEmpty())
    }

    @Test
    fun `a 403 stays ForbiddenException and is not an HttpException`() = runTest {
        val e = assertFailsWith<RavelryException> {
            client(HttpStatusCode.Forbidden, """{"errors":["no"]}""").markTopicRead(TopicId(1L), 2)
        }
        assertTrue(e is ForbiddenException)
    }

    @Test
    fun `a 401 refreshes and retries and then succeeds`() = runTest {
        var calls = 0
        val engine = inlineMockEngine {
            calls++
            if (calls == 1) respond("", HttpStatusCode.Unauthorized)
            else respond("{}", HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
        }
        val http = HttpClient(engine) { install(ContentNegotiation) { json(Json) } }
        var refreshed = false
        RavelryApiClient(http, FakeFeedTokenStorage(), { refreshed = true }).markMessageRead(1L)
        assertTrue(refreshed)
        assertEquals(2, calls)
    }

    @Test
    fun `a 401 after the retry is still session expiry`() = runTest {
        val c = client(HttpStatusCode.Unauthorized, "", refresh = {})
        assertFailsWith<SessionExpiredException> { c.markMessageRead(1L) }
    }

    @Test
    fun `a non-2xx status after a refresh retry throws HttpException`() = runTest {
        var calls = 0
        val engine = inlineMockEngine {
            calls++
            if (calls == 1) respond("", HttpStatusCode.Unauthorized)
            else respond("{}", HttpStatusCode.InternalServerError)
        }
        val http = HttpClient(engine) { install(ContentNegotiation) { json(Json) } }
        val c = RavelryApiClient(http, FakeFeedTokenStorage(), {})
        assertFailsWith<HttpException> { c.markMessageRead(1L) }
    }

    @Test
    fun `a missing token throws SessionExpiredException`() = runTest {
        val c = client(HttpStatusCode.OK, "{}", storage = FakeFeedTokenStorage(initial = null))
        assertFailsWith<SessionExpiredException> { c.getTopicPosts(TopicId(1L)) }
    }

    @Test
    fun `a missing session cookie throws SessionExpiredException`() = runTest {
        val token = FakeFeedTokenStorage().load()!!.copy(sessionCookie = null)
        val c = client(HttpStatusCode.OK, "<html></html>", storage = FakeFeedTokenStorage(initial = token))
        assertFailsWith<SessionExpiredException> { c.getUserGroups(Username("someone")) }
    }

    @Test
    fun `every Ravelry exception shares one supertype`() {
        val all: List<RavelryException> = listOf(
            SessionExpiredException("x"), ForbiddenException("x"), HttpException(500, "/p"),
        )
        // The list type is the compile-time check. The runtime check: the subtypes stay apart,
        // so a status error can never be taken for an expired session.
        assertTrue(all[2] !is SessionExpiredException)
        assertTrue(all[1] !is SessionExpiredException)
    }
}
