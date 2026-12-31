package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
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
    fun `a users answer with a broken html string is not read`() {
        // The ids are fine, but the list cannot be read: a caller keeps the list it has.
        assertNull(
            ChatPageParser.parseUsersResponse("R.chat.setActiveUsers([7, x, 8]);\nElement.update(\"chat_users\", \"\\q\");"),
        )
    }

    @Test
    fun `a users answer with ids and no html part lists nobody`() {
        val presence = assertIs<ChatPresence>(ChatPageParser.parseUsersResponse("R.chat.setActiveUsers([7, 8]);"))
        assertEquals(listOf(7L, 8L), presence.userIds)
        assertEquals(emptyList(), presence.users)
    }

    private fun liveLine(html: String) = ChatPageParser.parseLiveLine(ChatLiveFrame("1798322000:0", 1, html, 0))

    @Test
    fun `a live fragment with no chat message line gives nothing`() {
        assertNull(liveLine("<p>nothing here</p>"))
    }

    @Test
    fun `a line whose id has no message prefix or no number gives nothing`() {
        assertNull(liveLine("<div class=\"chat_message\" id=\"other_5\"><div class=\"message\"></div></div>"))
        assertNull(liveLine("<div class=\"chat_message\" id=\"chat_message_x\"><div class=\"message\"></div></div>"))
    }

    @Test
    fun `a line with neither a status nor a message block gives nothing`() {
        assertNull(liveLine("<div class=\"chat_message\" id=\"chat_message_5\"><span>x</span></div>"))
    }

    @Test
    fun `a member line with no name time or body is still a line`() {
        val line = assertIs<ChatMessage>(
            liveLine("<div class=\"chat_message\" id=\"chat_message_5\"><div class=\"message\"></div></div>"),
        )
        assertNull(line.authorUsername)
        assertEquals("", line.timeText)
        assertEquals(ChatMessageKind.Message, line.kind)
    }

    @Test
    fun `a notice with no strong name has no author`() {
        val line = assertIs<ChatMessage>(
            liveLine("<div class=\"chat_message\" id=\"chat_message_6\"><div class=\"status_message\">gone</div></div>"),
        )
        assertEquals(ChatMessageKind.Presence, line.kind)
        assertNull(line.authorUsername)
    }

    @Test
    fun `a blank name is no author`() {
        val line = assertIs<ChatMessage>(
            liveLine(
                "<div class=\"chat_message\" id=\"chat_message_7\"><div class=\"message\">" +
                    "<div class=\"name\">  </div></div></div>",
            ),
        )
        assertNull(line.authorUsername)
    }

    @Test
    fun `a users answer with only the html part and a blank link is read`() {
        val script = "Element.update(\"chat_users\", \"\\u003Cul\\u003E\\u003Cli\\u003E\\u003Ca href=\\\"/p\\\"\\u003E \\u003C/a\\u003E" +
            "\\u003C/li\\u003E\\u003C/ul\\u003E\");"
        val presence = assertIs<ChatPresence>(ChatPageParser.parseUsersResponse(script))
        assertEquals(emptyList(), presence.userIds)
        assertEquals(emptyList(), presence.users)
    }

    @Test
    fun `a page with a title that is blank has no title`() {
        val page = "<html><body><div id=\"chat_title\">  </div>$CHAT_PAGE_HISTORY_HTML</body></html>"
        assertNull(assertIs<ChatHistory>(ChatPageParser.parseHistory(1, page)).title)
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
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private val pageHtml = "<html><body>$CHAT_PAGE_HISTORY_HTML$CHAT_PAGE_INPUT_HTML$CHAT_PAGE_SIDEBAR_HTML</body></html>"

    private fun joinFrame(id: Long) =
        ChatLiveEvent.Line(ChatLiveFrame("${1798322000 + id % 1000}:0", id, liveHtml(id), 1))

    private class Served(val paths: MutableList<String>, val queries: MutableList<String>)

    private fun TestScope.api(
        usersStatus: HttpStatusCode = HttpStatusCode.OK,
        served: Served,
        usersBody: String = CHAT_USERS_RESPONSE,
        usersBodyOf: () -> String = { usersBody },
        usersGate: CompletableDeferred<Unit>? = null,
    ): RavelryApiClient {
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = pinToTestScheduler()
                addHandler { request ->
                    served.paths += request.url.encodedPath
                    served.queries += request.url.encodedQuery
                    val html = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
                    if (request.url.encodedPath.endsWith("/users")) {
                        usersGate?.await()
                        respond(usersBodyOf(), usersStatus, html)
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

    private fun Served.usersCalls() = paths.count { it.endsWith("/users") }

    private val settle = 500L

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
            advanceTimeBy(settle)
            runCurrent()
            assertEquals(listOf(1000002L), model.presence.value?.userIds)
            assertEquals(listOf("compare="), served.queries.drop(1))
            // The second frame sends the ids the first answer gave.
            gate.complete(Unit)
            advanceTimeBy(settle)
            runCurrent()
            assertEquals(listOf("compare=", "compare=1000002"), served.queries.drop(1))
            // The page was read once, for the load. A users call posts no line and is not a page read.
            assertEquals(1, served.pageReads())
            model.stopLive()
        }

    @Test
    fun `the poll sends every id the site gave`() = runTest(UnconfinedTestDispatcher()) {
        // The screen hides a blocked user's name, but the view model never sees the block list:
        // what goes back as compare is exactly the ids of the last answer.
        val served = Served(mutableListOf(), mutableListOf())
        val gate = CompletableDeferred<Unit>()
        val two = "R.chat.setActiveUsers([1000002,1000003]);\n" +
            "Element.update(\"chat_users\", \"<ul><li><a href=\\\"https://www.ravelry.com/people/sam\\\">sam</a></li>" +
            "<li><a href=\\\"https://www.ravelry.com/people/bo\\\">bo</a></li></ul>\");"
        val live = ScriptedLiveClient().apply {
            sessions += {
                emit(ChatLiveEvent.Open)
                emit(joinFrame(17076900))
                gate.await()
                emit(joinFrame(17076901))
                awaitCancellation()
            }
        }
        val model = vm(api(served = served, usersBody = two), live)
        model.load(25058)
        model.startLive(25058)
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(listOf(1000002L, 1000003L), model.presence.value?.userIds)
        assertEquals(listOf(Username("sam"), Username("bo")), model.presence.value?.users)
        gate.complete(Unit)
        advanceTimeBy(settle)
        runCurrent()
        assertEquals("compare=1000002,1000003", served.queries.last())
        model.stopLive()
    }

    @Test
    fun `an empty users answer keeps the list and the ids of the real answer`() =
        runTest(UnconfinedTestDispatcher()) {
            val served = Served(mutableListOf(), mutableListOf())
            val gate = CompletableDeferred<Unit>()
            val gate2 = CompletableDeferred<Unit>()
            var body = CHAT_USERS_RESPONSE
            val live = ScriptedLiveClient().apply {
                sessions += {
                    emit(ChatLiveEvent.Open)
                    emit(joinFrame(17076900))
                    gate.await()
                    emit(joinFrame(17076901))
                    gate2.await()
                    emit(joinFrame(17076902))
                    awaitCancellation()
                }
            }
            val model = vm(api(served = served, usersBodyOf = { body }), live)
            model.load(25058)
            model.startLive(25058)
            advanceTimeBy(settle)
            runCurrent()
            assertEquals(listOf(1000002L), model.presence.value?.userIds)
            // The second answer is empty: nothing changed, so list and ids stay.
            body = ""
            gate.complete(Unit)
            advanceTimeBy(settle)
            runCurrent()
            assertEquals(listOf(Username("[REDACTED]")), model.presence.value?.users)
            assertEquals(listOf(1000002L), model.presence.value?.userIds)
            // The next compare still sends the ids of the real answer.
            gate2.complete(Unit)
            advanceTimeBy(settle)
            runCurrent()
            assertEquals("compare=1000002", served.queries.last())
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
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(listOf(Username("[REDACTED]")), model.presence.value?.users)
        assertEquals(2, served.paths.size)
        model.stopLive()
    }

    @Test
    fun `three join frames in a burst send one users request`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += {
                emit(ChatLiveEvent.Open)
                emit(joinFrame(17076900))
                emit(joinFrame(17076901))
                emit(joinFrame(17076902))
                awaitCancellation()
            }
        }
        val model = vm(api(served = served), live)
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        // Nothing is sent while frames may still come.
        assertEquals(0, served.usersCalls())
        advanceTimeBy(settle - 1)
        assertEquals(0, served.usersCalls())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, served.usersCalls())
        model.stopLive()
    }

    @Test
    fun `frames far apart each send their own users request`() = runTest(UnconfinedTestDispatcher()) {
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
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(1, served.usersCalls())
        gate.complete(Unit)
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(2, served.usersCalls())
        model.stopLive()
    }

    @Test
    fun `a socket that opens again reads who is here once`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(ChatLiveEvent.Line(ChatLiveFrame("100:0", 17076900, liveHtml(17076900), 0))); awaitCancellation() }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val model = vm(api(served = served), live)
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        // The first open of a fresh screen has the list from the page.
        assertEquals(0, served.usersCalls())
        model.stopLive()
        model.startLive(25058)
        runCurrent()
        // A return resumed by id: the list is as old as the gap, so it is read once, at once.
        assertEquals(1, served.usersCalls())
        assertEquals(listOf(1000002L), model.presence.value?.userIds)
        assertEquals(1, served.pageReads())
        model.stopLive()
    }

    @Test
    fun `a return with no frame seen before still reads who is here`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val model = vm(api(served = served), live)
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        model.stopLive()
        model.startLive(25058)
        runCurrent()
        assertEquals(1, served.usersCalls())
        model.stopLive()
    }

    @Test
    fun `while the socket is live who is here is asked every minute and no line is posted`() =
        runTest(UnconfinedTestDispatcher()) {
            val served = Served(mutableListOf(), mutableListOf())
            val live = ScriptedLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); awaitCancellation() } }
            val model = vm(api(served = served), live)
            model.load(25058)
            model.startLive(25058)
            runCurrent()
            advanceTimeBy(59_999)
            runCurrent()
            assertEquals(0, served.usersCalls())
            advanceTimeBy(1)
            runCurrent()
            assertEquals(1, served.usersCalls())
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(2, served.usersCalls())
            // Only the users call: the page is not read again, so no join line can be posted.
            assertEquals(1, served.pageReads())
            assertEquals(listOf(1000002L), model.presence.value?.userIds)
            model.stopLive()
        }

    @Test
    fun `the heartbeat stops with the screen`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); awaitCancellation() } }
        val model = vm(api(served = served), live)
        model.load(25058)
        model.startLive(25058)
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, served.usersCalls())
        model.stopLive()
        advanceTimeBy(300_000)
        runCurrent()
        assertEquals(1, served.usersCalls())
    }

    @Test
    fun `the heartbeat stops when the socket drops and starts again when it opens`() =
        runTest(UnconfinedTestDispatcher()) {
            val served = Served(mutableListOf(), mutableListOf())
            val live = ScriptedLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val model = vm(api(served = served), live)
            model.load(25058)
            model.startLive(25058)
            runCurrent()
            // The first socket is already down: its heartbeat is gone.
            assertEquals(ChatLiveStatus.Paused, model.liveStatus.value)
            advanceTimeBy(6_999)
            runCurrent()
            assertEquals(0, served.usersCalls())
            // The second socket opens at 7 s (one call, a resume check) and beats 60 s later.
            advanceTimeBy(1)
            runCurrent()
            val afterOpen = served.usersCalls()
            advanceTimeBy(59_999)
            runCurrent()
            assertEquals(afterOpen, served.usersCalls())
            advanceTimeBy(1)
            runCurrent()
            assertEquals(afterOpen + 1, served.usersCalls())
            model.stopLive()
        }

    @Test
    fun `a users answer that cannot be read keeps the list`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(joinFrame(17076900)); awaitCancellation() }
        }
        val broken = "R.chat.setActiveUsers([7]);\nElement.update(\"chat_users\", \"\\q\");"
        val model = vm(api(served = served, usersBody = broken), live)
        model.load(25058)
        model.startLive(25058)
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(1, served.usersCalls())
        assertEquals(listOf(Username("[REDACTED]")), model.presence.value?.users)
        model.stopLive()
    }

    @Test
    fun `an empty users answer means nothing changed and keeps the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val served = Served(mutableListOf(), mutableListOf())
            val live = ScriptedLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(joinFrame(17076900)); awaitCancellation() }
            }
            val model = vm(api(served = served, usersBody = ""), live)
            model.load(25058)
            model.startLive(25058)
            advanceTimeBy(settle)
            runCurrent()
            assertEquals(1, served.usersCalls())
            assertEquals(listOf(Username("[REDACTED]")), model.presence.value?.users)
            model.stopLive()
        }

    @Test
    fun `the users call gives null for an empty or blank answer and the list for a real one`() = runTest {
        suspend fun call(body: String): ChatPresence? {
            val engine = inlineMockEngine { respond(body, HttpStatusCode.OK) }
            return RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage()).getChatUsers(1, listOf(1000002L))
        }
        assertNull(call(""))
        assertNull(call(" \n\t "))
        assertEquals(listOf(1000002L), call(CHAT_USERS_RESPONSE)?.userIds)
    }

    @Test
    fun `the shape of an answer keeps its punctuation and hides names and numbers`() {
        assertEquals("length 0, start ``", ChatPageParser.describeShape(""))
        val shape = ChatPageParser.describeShape("R.chat.setActiveUsers([1000002]);\nElement.update(\"x_y\", \"<ul>\"")
        assertEquals("length 62, start `a.a.a([9]); a.a(\"a\", \"<a>\"`", shape)
        assertTrue(ChatPageParser.describeShape("a".repeat(500)).startsWith("length 500, "))
    }

    @Test
    fun `an expired session on the users call follows the re-login path`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(joinFrame(17076900)); awaitCancellation() }
        }
        val model = vm(api(HttpStatusCode.Unauthorized, served), live)
        model.load(25058)
        model.startLive(25058)
        advanceTimeBy(settle)
        runCurrent()
        model.sessionExpired.awaitSignal()
        assertTrue(served.usersCalls() >= 1)
        model.stopLive()
    }

    @Test
    fun `an answer that arrives after a reset is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val gate = CompletableDeferred<Unit>()
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(joinFrame(17076900)); awaitCancellation() }
        }
        val model = vm(api(served = served, usersGate = gate), live)
        model.load(25058)
        model.startLive(25058)
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(1, served.usersCalls())
        // A new login while the call is out.
        model.resetSession()
        gate.complete(Unit)
        runCurrent()
        assertNull(model.presence.value)
    }

    @Test
    fun `an answer for a room that is no longer open is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val served = Served(mutableListOf(), mutableListOf())
        val gate = CompletableDeferred<Unit>()
        val live = ScriptedLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(joinFrame(17076900)); awaitCancellation() }
        }
        val model = vm(api(served = served, usersGate = gate), live)
        model.load(25058)
        model.startLive(25058)
        advanceTimeBy(settle)
        runCurrent()
        assertEquals(1, served.usersCalls())
        // The screen moves to another room while the call is out.
        model.startLive(99)
        gate.complete(Unit)
        runCurrent()
        // The page's list stays (it has no ids); the answer for room 25058 was not applied.
        assertEquals(emptyList(), model.presence.value?.userIds)
        model.stopLive()
    }

    @Test
    fun `a model with an idle live client never opens a socket and never fails`() =
        runTest(UnconfinedTestDispatcher()) {
            val served = Served(mutableListOf(), mutableListOf())
            val model = ChatViewModel.withIdleLiveClient(api(served = served), this)
            model.load(25058)
            model.startLive(25058)
            runCurrent()
            // Waits for ever: no retry after any time, so no second page read after five failures.
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(ChatLiveStatus.Connecting, model.liveStatus.value)
            assertEquals(1, served.pageReads())
            model.stopLive()
            assertEquals(ChatLiveStatus.Off, model.liveStatus.value)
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
        val engine = inlineMockEngine { respond("<html>x</html>", HttpStatusCode.OK) }
        val client = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
        assertFailsWith<ChatUnavailableException> { client.getChatUsers(1) }
    }

    @Test
    fun `the users call fails with the chat unavailable error on a server error`() = runTest {
        val engine = inlineMockEngine { respond("no", HttpStatusCode.InternalServerError) }
        val client = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
        assertFailsWith<ChatUnavailableException> { client.getChatUsers(1) }
    }
}
