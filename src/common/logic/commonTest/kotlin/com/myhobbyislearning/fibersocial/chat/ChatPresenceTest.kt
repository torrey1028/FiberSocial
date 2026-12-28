package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private fun notice(id: Long, who: String, text: String = "has joined the chat") = ChatMessage(
    id = id,
    kind = ChatMessageKind.Presence,
    authorUsername = Username(who),
    avatarUrl = null,
    timeText = "",
    sentAtEpochSeconds = null,
    body = HtmlPostParser.parse("<p><strong>$who</strong> $text</p>"),
)

private fun said(id: Long, who: String) = ChatMessage(
    id = id,
    kind = ChatMessageKind.Message,
    authorUsername = Username(who),
    avatarUrl = null,
    timeText = "4:55 PM",
    sentAtEpochSeconds = null,
    body = HtmlPostParser.parse("<p>hi</p>"),
)

/** Parsing and grouping for the presence features, and the lifecycle counts of page reads. */
class ChatPresenceParsingTest {

    @Test
    fun `the sidebar of the page gives the users in the room`() {
        val page = "<html><body>$CHAT_PAGE_HISTORY_HTML$CHAT_PAGE_INPUT_HTML$CHAT_PAGE_SIDEBAR_HTML</body></html>"
        val history = assertIs<ChatHistory>(ChatPageParser.parseHistory(25058, page))
        assertEquals(listOf(Username("[REDACTED]")), history.presentUsers)
    }

    @Test
    fun `a page with no sidebar lists nobody`() {
        val page = "<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>"
        assertEquals(emptyList(), assertIs<ChatHistory>(ChatPageParser.parseHistory(1, page)).presentUsers)
    }

    @Test
    fun `the users answer gives the ids and the names`() {
        val presence = assertIs<ChatPresence>(ChatPageParser.parseUsersResponse(CHAT_USERS_RESPONSE))
        assertEquals(listOf(1000002L), presence.userIds)
        assertEquals(listOf(Username("[REDACTED]")), presence.users)
    }

    @Test
    fun `a users answer with several users and an empty id list is read`() {
        val script = "R.chat.setActiveUsers([]);\nElement.update(\"chat_users\", " +
            "\"\\u003Cul\\u003E\\u003Cli\\u003E\\u003Ca href=\\\"/people/ann\\\"\\u003Eann\\u003C/a\\u003E" +
            "\\u003C/li\\u003E\\u003Cli\\u003E\\u003Ca href=\\\"/people/bo\\\"\\u003Ebo\\u003C/a\\u003E" +
            "\\u003C/li\\u003E\\u003C/ul\\u003E\");"
        val presence = assertIs<ChatPresence>(ChatPageParser.parseUsersResponse(script))
        assertEquals(emptyList(), presence.userIds)
        assertEquals(listOf(Username("ann"), Username("bo")), presence.users)
    }

    @Test
    fun `a users answer with neither part is not read`() {
        assertNull(ChatPageParser.parseUsersResponse("<html>login</html>"))
    }

    @Test
    fun `a users answer with a broken html string keeps the ids and lists nobody`() {
        val presence = assertIs<ChatPresence>(
            ChatPageParser.parseUsersResponse("R.chat.setActiveUsers([7, x, 8]);\nElement.update(\"chat_users\", \"\\q\");"),
        )
        assertEquals(listOf(7L, 8L), presence.userIds)
        assertEquals(emptyList(), presence.users)
    }

    @Test
    fun `a run of the same notice becomes one row with a count`() {
        val rows = groupChatRows(
            listOf(notice(1, "ann"), notice(2, "ann"), notice(3, "ann"), said(4, "ann"), notice(5, "ann")),
        )
        assertEquals(3, rows.size)
        assertEquals(3, assertIs<ChatRow.Notice>(rows[0]).count)
        assertEquals(1L, rows[0].key)
        assertIs<ChatRow.Line>(rows[1])
        assertEquals(1, assertIs<ChatRow.Notice>(rows[2]).count)
    }

    @Test
    fun `notices of other users or other texts stay apart`() {
        val rows = groupChatRows(
            listOf(notice(1, "ann"), notice(2, "bo"), notice(3, "bo", "has left the chat"), notice(4, "bo")),
        )
        assertEquals(listOf(1, 1, 1, 1), rows.map { assertIs<ChatRow.Notice>(it).count })
    }

    @Test
    fun `member lines are never merged`() {
        val rows = groupChatRows(listOf(said(1, "ann"), said(2, "ann")))
        assertEquals(2, rows.size)
    }
}

private class ScriptedLiveClient : ChatLiveClient {
    val lastEventIds = mutableListOf<String?>()
    val sessions = ArrayDeque<suspend kotlinx.coroutines.flow.FlowCollector<ChatLiveEvent>.() -> Unit>()

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> {
        lastEventIds += lastEventId
        val session = sessions.removeFirstOrNull()
        return flow { if (session != null) session() else awaitCancellation() }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatPresenceViewModelTest {

    private val pageHtml = "<html><body>$CHAT_PAGE_HISTORY_HTML$CHAT_PAGE_INPUT_HTML$CHAT_PAGE_SIDEBAR_HTML</body></html>"

    private fun joinFrame(id: Long) =
        ChatLiveEvent.Line(ChatLiveFrame("${1798322000 + id % 1000}:0", id, liveHtml(id), 1))

    private class Served(val paths: MutableList<String>, val queries: MutableList<String>)

    private fun TestScope.api(usersStatus: HttpStatusCode = HttpStatusCode.OK, served: Served): RavelryApiClient {
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = UnconfinedTestDispatcher(testScheduler)
                addHandler { request ->
                    served.paths += request.url.encodedPath
                    served.queries += request.url.encodedQuery
                    val html = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
                    if (request.url.encodedPath.endsWith("/users")) {
                        respond(CHAT_USERS_RESPONSE, usersStatus, html)
                    } else {
                        respond(pageHtml, HttpStatusCode.OK, html)
                    }
                }
            },
        )
        return RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
    }

    private fun TestScope.vm(api: RavelryApiClient, live: ChatLiveClient) =
        ChatViewModel(api, this, live, { 7_000 })

    private fun Served.pageReads() = paths.count { !it.endsWith("/users") }

    @Test
    fun `the page gives the first list of who is here`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val model = vm(api(served = served), ScriptedLiveClient())
        assertNull(model.presence.value)
        model.load(25058)
        runCurrent()
        assertEquals(listOf(Username("[REDACTED]")), model.presence.value?.users)
    }

    @Test
    fun `a join frame reads who is here and sends the ids of the last answer`() =
        runTest(UnconfinedTestDispatcher()) {
            val served = Served(mutableListOf(), mutableListOf())
            val gate = CompletableDeferred<Unit>()
            val live = ScriptedLiveClient().apply {
                sessions += {
                    emit(ChatLiveEvent.Open)
                    emit(joinFrame(17076900))
                    gate.await()
                    emit(joinFrame(17076901))
                    awaitCancellation()
                }
            }
            val model = vm(api(served = served), live)
            model.load(25058)
            model.startLive(25058)
            runCurrent()
            assertEquals(listOf(1000002L), model.presence.value?.userIds)
            assertEquals(listOf("compare="), served.queries.drop(1))
            // The second frame sends the ids the first answer gave.
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf("compare=", "compare=1000002"), served.queries.drop(1))
            // The page was read once, for the load. A users call posts no line and is not a page read.
            assertEquals(1, served.pageReads())
            model.stopLive()
        }

    @Test
    fun `a frame that is no join does not read who is here`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(ChatLiveEvent.Line(ChatLiveFrame("1:0", 17076900, liveHtml(17076900), 0))); awaitCancellation() }
        }
        val model = vm(api(served = served), live)
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        assertEquals(1, served.paths.size)
        model.stopLive()
    }

    @Test
    fun `a failed users call keeps the list as it was`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(joinFrame(17076900)); awaitCancellation() }
        }
        val model = vm(api(HttpStatusCode.InternalServerError, served), live)
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        assertEquals(listOf(Username("[REDACTED]")), model.presence.value?.users)
        assertEquals(2, served.paths.size)
        model.stopLive()
    }

    @Test
    fun `the list is dropped on a reset and when another room loads`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val model = vm(api(served = served), ScriptedLiveClient())
        model.load(25058)
        runCurrent()
        model.load(25058, refresh = true)
        runCurrent()
        assertEquals(1, model.presence.value?.users?.size)
        model.resetSession()
        assertNull(model.presence.value)
    }

    @Test
    fun `page reads per lifecycle path`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val model = vm(api(served = served), live)
        // Opening the screen: one read.
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        assertEquals(1, served.pageReads())
        // A dropped socket that opens again: no read.
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(1, served.pageReads())
        // Background and foreground: no read.
        model.stopLive()
        model.startLive(25058)
        runCurrent()
        assertEquals(1, served.pageReads())
        // Pull to refresh is the user's own read: one.
        model.load(25058, refresh = true)
        runCurrent()
        assertEquals(2, served.pageReads())
        model.stopLive()
    }

    @Test
    fun `the users call fails with the chat unavailable error on a bad answer`() = runTest {
        val engine = MockEngine { respond("<html>x</html>", HttpStatusCode.OK) }
        val client = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
        assertFailsWith<ChatUnavailableException> { client.getChatUsers(1) }
    }

    @Test
    fun `the users call fails with the chat unavailable error on a server error`() = runTest {
        val engine = MockEngine { respond("no", HttpStatusCode.InternalServerError) }
        val client = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
        assertFailsWith<ChatUnavailableException> { client.getChatUsers(1) }
    }
}
