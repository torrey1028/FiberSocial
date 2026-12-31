package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.html.PostBlock
import com.myhobbyislearning.fibersocial.feed.html.toPlainText
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class ChatHistoryTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }


    private val page = "<html><body>$CHAT_PAGE_HISTORY_HTML$CHAT_PAGE_INPUT_HTML$CHAT_PAGE_SIDEBAR_HTML" +
        "</body></html>"

    private fun client(engine: MockEngine) = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.html(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))

    private fun clientFor(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        client(inlineMockEngine { html(body, status) })

    private fun ChatMessage.text(): String =
        body.blocks.filterIsInstance<PostBlock.Paragraph>().joinToString("\n") { it.content.toPlainText() }

    // --- chat id on the group page ---------------------------------------------------

    @Test
    fun `group page chat box yields the chat id`() {
        val html = "<html><body>$GROUP_PAGE_CHAT_BOX_HTML</body></html>"
        assertEquals(25058L, ChatPageParser.parseChatId(html))
    }

    @Test
    fun `group page without a chat box has no chat id`() {
        val html = "<html><body><div class=\"box\" id=\"upcoming_events\"></div></body></html>"
        assertNull(ChatPageParser.parseChatId(html))
    }

    @Test
    fun `a chat link outside the chat box is not taken for the group chat`() {
        val html = "<html><body><a href=\"https://www.ravelry.com/chats/99\">x</a></body></html>"
        assertNull(ChatPageParser.parseChatId(html))
    }

    @Test
    fun `getGroupPage reports the chat id from the same fetch`() = runTest {
        val requests = requestRecorder<Url>()
        val api = client(inlineMockEngine { request ->
            requests += request.url
            html("<html><body>$GROUP_PAGE_CHAT_BOX_HTML</body></html>")
        })
        assertEquals(25058L, api.getGroupPage("some-group").chatId)
        assertEquals(1, requests.size)
    }

    @Test
    fun `getGroupPage reports no chat id when the group has no chat box`() = runTest {
        assertNull(clientFor("<html><body></body></html>").getGroupPage("some-group").chatId)
    }

    // --- history ---------------------------------------------------------------------

    @Test
    fun `history requests the chat page with the session cookie`() = runTest {
        val requests = requestRecorder<Url>()
        val cookies = requestRecorder<String?>()
        val api = client(inlineMockEngine { request ->
            requests += request.url
            cookies += request.headers[HttpHeaders.Cookie]
            html(page)
        })
        api.getChatHistory(25058)
        assertEquals("/chats/25058", requests.single().encodedPath)
        assertEquals("www.ravelry.com", requests.single().host)
        assertEquals("sess=test", cookies.single())
    }

    @Test
    fun `history holds the title and both lines in page order`() = runTest {
        val history = clientFor(page).getChatHistory(25058)
        assertEquals(25058L, history.chatId)
        assertEquals("FiberSocial App Test Group - super long name on purpose Chat", history.title)
        assertEquals(listOf(17076843L, 17076844L), history.messages.map { it.id })
    }

    @Test
    fun `a status line is a presence notice with the joined user`() = runTest {
        val join = clientFor(page).getChatHistory(25058).messages.first()
        assertEquals(ChatMessageKind.Presence, join.kind)
        assertTrue(join.body.blocks.first() is PostBlock.Paragraph)
        assertEquals(Username("[REDACTED]"), join.authorUsername)
        assertEquals("[REDACTED] has joined the chat", join.text())
        assertEquals("", join.timeText)
    }

    @Test
    fun `a message line has author time text and a flattened body`() = runTest {
        val line = clientFor(page).getChatHistory(25058).messages.last()
        assertEquals(ChatMessageKind.Message, line.kind)
        assertEquals(Username("[REDACTED]"), line.authorUsername)
        assertEquals("4:55 PM", line.timeText)
        assertEquals("4:55 PM", line.displayTime(ChatPageParser.RAVELRY_ZONE))
        assertNull(line.avatarUrl)
        assertEquals("FiberSocial QA - please ignore", line.text())
    }

    @Test
    fun `history gives a line the instant of its page time before the read time`() = runTest {
        // Read at 22:00 UTC on 31 December 2026 (5:00 PM in the Ravelry zone): "4:55 PM" that day
        // is 21:55 UTC.
        val api = ChatApi(
            RavelryWebTransport(HttpClient(inlineMockEngine { html(page) }), FakeFeedTokenStorage()),
            now = { Instant.fromEpochSeconds(1_798_754_400L) },
        )
        val line = api.history(25058).messages.last()
        assertEquals(1_798_754_100L, line.sentAtEpochSeconds)
    }

    @Test
    fun `an empty room has no lines and is not an error`() = runTest {
        val history = clientFor("<html><body><div id=\"talk_messages\"></div></body></html>").getChatHistory(7)
        assertEquals(emptyList(), history.messages)
        assertNull(history.title)
    }

    @Test
    fun `a line without a numeric id is skipped`() = runTest {
        val html = "<div id=\"talk_messages\"><div class=\"chat_message\" id=\"chat_message_x\">" +
            "<div class=\"message\"></div></div></div>"
        assertEquals(emptyList(), ChatPageParser.parseHistory(1, html)!!.messages)
    }

    // --- errors ----------------------------------------------------------------------

    @Test
    fun `a logged-out redirect to login is session expiry`() = runTest {
        val api = client(inlineMockEngine { request ->
            if (request.url.encodedPath.startsWith("/chats/")) {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
            } else {
                html("<html><body>please log in</body></html>")
            }
        })
        assertFailsWith<SessionExpiredException> { api.getChatHistory(25058) }
    }

    @Test
    fun `a 403 is a permission error and never session expiry`() = runTest {
        val e = assertFailsWith<ForbiddenException> {
            clientFor("no", HttpStatusCode.Forbidden).getChatHistory(25058)
        }
        assertEquals(false, (e.message ?: "").contains("403"))
    }

    @Test
    fun `a missing chat is a typed error`() = runTest {
        assertFailsWith<ChatUnavailableException> {
            clientFor("not found", HttpStatusCode.NotFound).getChatHistory(1)
        }
    }

    @Test
    fun `a cancelled history load stays a cancellation`() = runTest {
        val started = CompletableDeferred<Unit>()
        val client = client(MockEngine { started.complete(Unit); awaitCancellation() })
        var outcome: Throwable? = null
        val load = launch(Dispatchers.Default) {
            try {
                client.getChatHistory(1)
            } catch (e: Throwable) {
                outcome = e
                throw e
            }
        }
        started.await()
        load.cancelAndJoin()
        assertTrue(outcome is CancellationException, "got $outcome")
    }

    @Test
    fun `a chat link must be a chat path on the Ravelry host`() {
        fun id(href: String) =
            ChatPageParser.parseChatId("<div id=\"chat\"><a href=\"$href\">x</a></div>")
        assertEquals(25058L, id("https://www.ravelry.com/chats/25058"))
        assertEquals(25058L, id("/chats/25058"))
        assertNull(id("/chats/25058abc"))
        assertNull(id("https://example.com/chats/25058"))
        assertNull(id("/groups/x/chats/25058"))
    }

    @Test
    fun `a page without the log is a typed error`() = runTest {
        assertFailsWith<ChatUnavailableException> {
            clientFor("<html><body><p>Something else</p></body></html>").getChatHistory(1)
        }
    }
}
