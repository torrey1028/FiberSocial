package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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

/** A [ChatLiveClient] that plays one scripted session per connect, then waits quietly. */
private class FakeChatLiveClient : ChatLiveClient {
    val lastEventIds = mutableListOf<String?>()
    val chatIds = mutableListOf<Long>()
    val sessions = ArrayDeque<suspend kotlinx.coroutines.flow.FlowCollector<ChatLiveEvent>.() -> Unit>()
    var cancelled = false

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> {
        lastEventIds += lastEventId
        chatIds += chatId
        val session = sessions.removeFirstOrNull()
        return flow {
            try {
                if (session != null) session() else awaitCancellation()
            } finally {
                cancelled = true
            }
        }
    }
}

private fun line(id: Long, eventId: String = "${1798322000 + id % 1000}:0") =
    ChatLiveEvent.Line(assertIs<ChatLiveFrame>(ChatLiveFrameParser.parse(liveFrameText(id, eventId))))

@OptIn(ExperimentalCoroutinesApi::class)
class ChatLiveViewModelTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private fun page(vararg extra: Long) = "<html><body>" + CHAT_PAGE_HISTORY_HTML.removeSuffix("</div>") +
        extra.joinToString("") { liveHtml(it, "from page") } + "</div>" +
        "$CHAT_PAGE_INPUT_HTML</body></html>"

    /** Serves [pages] one after the other (the last one repeats); a null entry answers 500. */
    private fun TestScope.api(vararg pages: String?, requests: MutableList<String> = mutableListOf()): RavelryApiClient {
        var n = 0
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = pinToTestScheduler()
                addHandler { request ->
                    requests += request.url.encodedPath
                    val body = pages[minOf(n++, pages.lastIndex)]
                    if (body == null) {
                        respond("no", HttpStatusCode.InternalServerError)
                    } else if (body == UNAUTHORIZED) {
                        respond("no", HttpStatusCode.Unauthorized)
                    } else {
                        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))
                    }
                }
            },
        )
        return RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
    }

    private fun TestScope.viewModel(
        api: RavelryApiClient,
        live: ChatLiveClient,
        delayMs: Long = 7_000,
        refetch: Boolean = false,
    ) = ChatViewModel(api, this, live, { delayMs }, refetch)

    private val UNAUTHORIZED = "401"

    /** The page reads among [requests]: a users call is not one (it posts no line). */
    private fun List<String>.pageReads() = count { !it.endsWith("/users") }

    private fun ChatViewModel.ids() = assertIs<ChatState.Loaded>(state.value).history.messages.map { it.id }

    @Test
    fun `a live line shows in the open room without a refresh`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); emit(line(17076845)); awaitCancellation() } }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        runCurrent()
        assertEquals(listOf(17076843L, 17076844L), vm.ids())
        vm.startLive(25058)
        runCurrent()
        assertEquals(listOf(17076843L, 17076844L, 17076845L), vm.ids())
        assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
        vm.stopLive()
    }

    @Test
    fun `a line that is already in the history shows once and gains its send time`() =
        runTest(UnconfinedTestDispatcher()) {
            val own = ChatLiveEvent.Line(assertIs<ChatLiveFrame>(ChatLiveFrameParser.parse(CHAT_NCHAN_FRAME)))
            val fake = FakeChatLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); emit(own); emit(own) } }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            assertEquals(listOf(17076843L, 17076844L), vm.ids())
            val shown = assertIs<ChatState.Loaded>(vm.state.value).history.messages.last()
            assertEquals(1798322158L, shown.sentAtEpochSeconds)
            vm.stopLive()
        }

    @Test
    fun `a line that arrives before the history loads is kept when it loads`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); emit(line(17076850)) } }
            val vm = viewModel(api(page()), fake)
            vm.startLive(25058)
            runCurrent()
            assertIs<ChatState.Loading>(vm.state.value)
            vm.load(25058)
            runCurrent()
            assertEquals(listOf(17076843L, 17076844L, 17076850L), vm.ids())
            vm.stopLive()
        }

    @Test
    fun `a failed socket keeps the room and shows paused until the delay passes`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); throw IllegalStateException("down") }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            assertEquals(ChatLiveStatus.Paused, vm.liveStatus.value)
            assertEquals(listOf(17076843L, 17076844L, 17076845L), vm.ids())
            advanceTimeBy(6_999)
            assertEquals(1, fake.lastEventIds.size)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf<String?>(null, "100:0"), fake.lastEventIds)
            vm.stopLive()
        }

    @Test
    fun `a reconnect reads the history again and merges what it missed when asked to`() =
        runTest(UnconfinedTestDispatcher()) {
            val requests = mutableListOf<String>()
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            // The first read has no extra line, the second has one the socket never delivered.
            val vm = ChatViewModel(api(page(), page(17076860), requests = requests), this, fake, { 7_000 }, true)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            assertEquals(1, requests.pageReads())
            advanceTimeBy(7_000)
            runCurrent()
            assertEquals(2, requests.pageReads())
            assertTrue(17076860L in vm.ids())
            assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
            vm.stopLive()
        }

    @Test
    fun `a reconnect does not read the page again by default and resumes from the last frame`() =
        runTest(UnconfinedTestDispatcher()) {
            val requests = mutableListOf<String>()
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); throw IllegalStateException("down") }
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076846, "101:0")); awaitCancellation() }
            }
            // The constructor's own default of refetchOnReconnect: flipping it fails this test.
            val vm = ChatViewModel(api(page(), requests = requests), this, fake, { 7_000 })
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            advanceTimeBy(7_000)
            runCurrent()
            // One page read for the whole run: the load. The reconnect asked for the gap by id.
            assertEquals(1, requests.pageReads())
            assertEquals(listOf(null, "100:0"), fake.lastEventIds)
            assertEquals(listOf(17076843L, 17076844L, 17076845L, 17076846L), vm.ids())
            vm.stopLive()
        }

    @Test
    fun `a return before any frame asks the socket for the lines since the page read`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient()
            val vm = ChatViewModel(api(page()), this, fake, { 7_000 }, false, { 1_000L })
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            // Home, screen off: the socket closes before any line came.
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            assertEquals(listOf<String?>(null, "940:0"), fake.lastEventIds)
            vm.stopLive()
        }

    @Test
    fun `a replayed line that the page already shows is not added twice`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient()
            val vm = ChatViewModel(api(page(17076845)), this, fake, { 7_000 }, false, { 1_000L })
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            fake.sessions += { emit(ChatLiveEvent.Open); emit(line(17076845)); awaitCancellation() }
            vm.startLive(25058)
            runCurrent()
            assertEquals("940:0", fake.lastEventIds.last())
            assertEquals(1, vm.ids().count { it == 17076845L })
            vm.stopLive()
        }

    @Test
    fun `a return before a new read ends does not use the time of an older visit`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient()
            val vm = ChatViewModel(api(page(), null), this, fake, { 7_000 }, false, { 1_000L })
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            // The room is opened again and its read has not given a page (it fails here).
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            assertEquals(null, fake.lastEventIds.last())
            vm.stopLive()
        }

    @Test
    fun `a return after a frame still resumes from that frame and not from the page read`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "1500:0")); awaitCancellation() }
            }
            val vm = ChatViewModel(api(page()), this, fake, { 7_000 }, false, { 1_000L })
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            assertEquals(listOf<String?>(null, "1500:0"), fake.lastEventIds)
            vm.stopLive()
        }

    @Test
    fun `a room that is left and opened fresh starts its socket now`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient()
            val vm = ChatViewModel(api(page()), this, fake, { 7_000 }, false, { 1_000L })
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            // Back and in again: a new load, and the id of the read before is not used.
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            assertEquals(listOf<String?>(null, null), fake.lastEventIds)
            vm.stopLive()
        }

    @Test
    fun `a failed refetch leaves the room as it was`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845)); awaitCancellation() }
        }
        val vm = viewModel(api(page(), null), fake, refetch = true)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(listOf(17076843L, 17076844L, 17076845L), vm.ids())
        assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
        vm.stopLive()
    }

    @Test
    fun `an expired session on the refetch follows the re-login path`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val vm = viewModel(api(page(), UNAUTHORIZED), fake, refetch = true)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        advanceTimeBy(7_000)
        runCurrent()
        vm.sessionExpired.awaitSignal()
        assertEquals(listOf(17076843L, 17076844L), vm.ids())
        vm.stopLive()
    }

    @Test
    fun `a refetch with no loaded room changes nothing`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake, refetch = true)
        vm.startLive(25058)
        runCurrent()
        advanceTimeBy(7_000)
        runCurrent()
        assertIs<ChatState.Loading>(vm.state.value)
        vm.stopLive()
    }

    @Test
    fun `a socket that the server closes is opened again`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply { sessions += { emit(ChatLiveEvent.Open) } }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        assertEquals(ChatLiveStatus.Paused, vm.liveStatus.value)
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(2, fake.lastEventIds.size)
        vm.stopLive()
    }

    @Test
    fun `session expiry on the socket follows the re-login path and stops the retries`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply { sessions += { throw SessionExpiredException("401") } }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.sessionExpired.awaitSignal()
            assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
            advanceTimeBy(60_000)
            assertEquals(1, fake.lastEventIds.size)
        }

    @Test
    fun `a 403 on the socket is no session expiry and is not retried`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply { sessions += { throw ForbiddenException("403") } }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        assertEquals(ChatLiveStatus.Refused, vm.liveStatus.value)
        assertIs<ChatState.Loaded>(vm.state.value)
        advanceTimeBy(60_000)
        assertEquals(1, fake.lastEventIds.size)
        assertEquals(ChatLiveStatus.Refused, vm.liveStatus.value)
    }

    @Test
    fun `the first socket shows no notice until it fails`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient()
        val vm = viewModel(api(page()), fake)
        assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
        vm.startLive(25058)
        runCurrent()
        assertEquals(ChatLiveStatus.Connecting, vm.liveStatus.value)
        vm.stopLive()
    }

    @Test
    fun `stopping and starting the same room opens a socket again without reading the room`() =
        runTest(UnconfinedTestDispatcher()) {
            val requests = mutableListOf<String>()
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page(), requests = requests), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            assertEquals(1, requests.pageReads())
            // The app goes to the background and comes back.
            vm.stopLive()
            runCurrent()
            assertTrue(fake.cancelled)
            assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
            vm.startLive(25058)
            runCurrent()
            assertEquals(2, fake.chatIds.size)
            // No page read, so no join line is posted by the return; the socket resumes by id.
            assertEquals(1, requests.pageReads())
            assertEquals(listOf(null, "100:0"), fake.lastEventIds)
            assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
            vm.stopLive()
        }

    @Test
    fun `a resumed socket logs how many frames arrived after it opened and no text`() =
        runTest(UnconfinedTestDispatcher()) {
            val lines = mutableListOf<String>()
            DebugFlags.initDebugBuild(true)
            AppLog.sink = { lines += it }
            try {
                val secret = "secret chat words"
                fun said(id: Long, eventId: String) = ChatLiveEvent.Line(
                    assertIs<ChatLiveFrame>(ChatLiveFrameParser.parse(liveFrameText(id, eventId, secret))),
                )
                val fake = FakeChatLiveClient().apply {
                    sessions += { emit(ChatLiveEvent.Open); emit(said(17076845, "100:0")); awaitCancellation() }
                    sessions += { emit(ChatLiveEvent.Open); emit(said(17076846, "101:0")); awaitCancellation() }
                }
                val vm = viewModel(api(page()), fake)
                vm.load(25058)
                vm.startLive(25058)
                runCurrent()
                vm.stopLive()
                vm.startLive(25058)
                runCurrent()
                advanceTimeBy(2_000)
                runCurrent()
                val resumed = lines.single { "resumed by id" in it }
                assertTrue("1 frame(s)" in resumed, resumed)
                // The text of the lines (and the name) was in the frames and must not be logged.
                assertTrue(secret in vm.state.value.toString(), "the frame text reached the room")
                assertTrue(lines.none { secret in it || "[REDACTED]" in it }, lines.toString())
                vm.stopLive()
            } finally {
                DebugFlags.resetForTest()
                AppLog.sink = { println(it) }
            }
        }

    @Test
    fun `stopping and starting the same room reads the room again when asked to`() =
        runTest(UnconfinedTestDispatcher()) {
            val requests = mutableListOf<String>()
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = ChatViewModel(api(page(), page(17076860), requests = requests), this, fake, { 7_000 }, true)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            assertEquals(2, requests.pageReads())
            assertTrue(17076860L in vm.ids())
            vm.stopLive()
        }

    @Test
    fun `the resume id belongs to its room and is dropped after a reset`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.startLive(99)
        runCurrent()
        vm.startLive(25058)
        runCurrent()
        vm.resetSession()
        vm.startLive(25058)
        runCurrent()
        // The other room asks with no id; the first room resumes where it stopped; a reset forgets.
        assertEquals(listOf<String?>(null, null, "100:0", null), fake.lastEventIds)
        vm.stopLive()
    }

    @Test
    fun `a refused resume id is dropped so the next try opens without it`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                // The server answers the handshake that sends the id with an error.
                sessions += { throw ChatSocketHandshakeException(400, null) }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            assertEquals(ChatLiveStatus.Paused, vm.liveStatus.value)
            advanceTimeBy(7_000)
            runCurrent()
            assertEquals(listOf<String?>(null, "100:0", null), fake.lastEventIds)
            assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
            vm.stopLive()
        }

    @Test
    fun `a network failure before the socket opens keeps the resume id`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                // The phone is offline when the handshake that sends the id runs.
                sessions += { throw IllegalStateException("offline") }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            advanceTimeBy(7_000)
            runCurrent()
            assertEquals(listOf<String?>(null, "100:0", "100:0"), fake.lastEventIds)
            assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
            vm.stopLive()
        }

    @Test
    fun `an id that fails three tries in a row with no refusal is dropped on the fourth`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                repeat(3) { sessions += { throw IllegalStateException("unknown shape") } }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(listOf<String?>(null, "100:0", "100:0", "100:0", null), fake.lastEventIds)
            vm.stopLive()
        }

    @Test
    fun `a long offline spell keeps the resume id and the gap replays once`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                repeat(8) { sessions += { throw ConnectTimeoutException("offline") } }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(listOf<String?>(null) + List(9) { "100:0" }, fake.lastEventIds.take(10))
            assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
            vm.stopLive()
        }

    @Test
    fun `tries with no network are not counted but three unknown failures still drop the resume id`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                repeat(2) { sessions += { throw ConnectTimeoutException("offline") } }
                repeat(3) { sessions += { throw IllegalStateException("unknown shape") } }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(
                listOf<String?>(null) + List(5) { "100:0" } + listOf<String?>(null),
                fake.lastEventIds.take(7),
            )
            vm.stopLive()
        }

    @Test
    fun `a refused handshake wins over a no network cause and drops the resume id at once`() =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeChatLiveClient().apply {
                sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
                sessions += { throw ChatSocketHandshakeException(400, ConnectTimeoutException("offline")) }
                sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            }
            val vm = viewModel(api(page()), fake)
            vm.load(25058)
            vm.startLive(25058)
            runCurrent()
            vm.stopLive()
            vm.startLive(25058)
            runCurrent()
            advanceTimeBy(7_000)
            runCurrent()
            assertEquals(listOf<String?>(null, "100:0", null), fake.lastEventIds)
            vm.stopLive()
        }

    @Test
    fun `a handshake with a 5xx status keeps the resume id`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
            sessions += { throw ChatSocketHandshakeException(502, null) }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.stopLive()
        vm.startLive(25058)
        runCurrent()
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(listOf<String?>(null, "100:0", "100:0"), fake.lastEventIds)
        vm.stopLive()
    }

    @Test
    fun `a handshake error with no status drops the resume id`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
            sessions += { throw ChatSocketHandshakeException(null, null) }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.stopLive()
        vm.startLive(25058)
        runCurrent()
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(listOf<String?>(null, "100:0", null), fake.lastEventIds)
        vm.stopLive()
    }

    @Test
    fun `an id that was accepted is kept after a later drop`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.stopLive()
        vm.startLive(25058)
        runCurrent()
        advanceTimeBy(7_000)
        runCurrent()
        // The resumed socket did open, so its drop does not say the id was refused.
        assertEquals(listOf<String?>(null, "100:0", "100:0"), fake.lastEventIds)
        vm.stopLive()
    }

    @Test
    fun `opening the room fresh sends no id from an earlier visit`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.stopLive()
        // The user leaves the room and opens it again later: a full page read, not a return.
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        assertEquals(listOf<String?>(null, null), fake.lastEventIds)
        vm.stopLive()
    }

    @Test
    fun `a pull to refresh keeps the resume id`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845, "100:0")); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.stopLive()
        vm.load(25058, refresh = true)
        vm.startLive(25058)
        runCurrent()
        assertEquals(listOf<String?>(null, "100:0"), fake.lastEventIds)
        vm.stopLive()
    }

    @Test
    fun `starting another room never shows the lines of the first room`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845)); awaitCancellation() }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val vm = viewModel(api(page(), page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        assertTrue(17076845L in vm.ids())
        // The room changes without a stop in between.
        vm.startLive(25059)
        vm.load(25059)
        runCurrent()
        assertEquals(listOf(25058L, 25059L), fake.chatIds)
        assertEquals(listOf(17076843L, 17076844L), vm.ids())
        vm.stopLive()
    }

    @Test
    fun `five failures in a row read the room once and wait longer`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val fake = FakeChatLiveClient().apply { repeat(8) { sessions += { throw IllegalStateException("down") } } }
        val vm = viewModel(api(page(), page(), requests = requests), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        repeat(4) { advanceTimeBy(7_000) }
        runCurrent()
        assertEquals(5, fake.lastEventIds.size)
        // The fifth failure read the room (once) and doubled the wait.
        assertEquals(2, requests.pageReads())
        advanceTimeBy(13_999)
        assertEquals(5, fake.lastEventIds.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(6, fake.lastEventIds.size)
        advanceTimeBy(27_999)
        assertEquals(6, fake.lastEventIds.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(7, fake.lastEventIds.size)
        assertEquals(2, requests.pageReads())
        vm.stopLive()
    }

    @Test
    fun `the wait after repeated failures stops growing at one minute`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply { repeat(9) { sessions += { throw IllegalStateException("down") } } }
        val vm = viewModel(api(page()), fake, delayMs = 10_000)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        // 4 waits of 10 s, then 20 s and 40 s: the seventh socket is the next one to open.
        advanceTimeBy(4 * 10_000L + 20_000 + 40_000)
        runCurrent()
        assertEquals(7, fake.lastEventIds.size)
        // 80 s would follow; the cap is 60 s.
        advanceTimeBy(59_999)
        assertEquals(7, fake.lastEventIds.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(8, fake.lastEventIds.size)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(9, fake.lastEventIds.size)
        vm.stopLive()
    }

    @Test
    fun `a socket that never opens still finds an expired session`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply { repeat(6) { sessions += { throw IllegalStateException("down") } } }
        val vm = viewModel(api(page(), UNAUTHORIZED), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        repeat(4) { advanceTimeBy(7_000) }
        runCurrent()
        vm.sessionExpired.awaitSignal()
        vm.stopLive()
    }

    @Test
    fun `an open socket resets the count of failures`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val fake = FakeChatLiveClient().apply {
            repeat(4) { sessions += { throw IllegalStateException("down") } }
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            repeat(3) { sessions += { throw IllegalStateException("down") } }
        }
        val vm = viewModel(api(page(), requests = requests), fake, refetch = true)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        repeat(7) { advanceTimeBy(7_000) }
        runCurrent()
        assertEquals(8, fake.lastEventIds.size)
        // The load and the reconnect after the open socket read the room. Eight failures
        // without the reset would have read it a third time.
        assertEquals(2, requests.pageReads())
        vm.stopLive()
    }

    @Test
    fun `leaving the screen cancels the session and the retries`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("x") } }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        vm.stopLive()
        advanceTimeBy(60_000)
        assertEquals(1, fake.lastEventIds.size)
        assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
    }

    @Test
    fun `stopping closes the open socket collector`() = runTest(UnconfinedTestDispatcher()) {
        val opened = CompletableDeferred<Unit>()
        val fake = FakeChatLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); opened.complete(Unit); awaitCancellation() } }
        val vm = viewModel(api(page()), fake)
        vm.startLive(25058)
        runCurrent()
        assertTrue(opened.isCompleted)
        vm.stopLive()
        runCurrent()
        assertTrue(fake.cancelled)
    }

    @Test
    fun `a frame with no line is skipped and the socket goes on`() = runTest(UnconfinedTestDispatcher()) {
        val empty = ChatLiveEvent.Line(ChatLiveFrame("1:0", 9, "<p>nothing</p>", null))
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(empty); emit(line(17076845)); awaitCancellation() }
        }
        val vm = viewModel(api(page()), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        assertEquals(listOf(17076843L, 17076844L, 17076845L), vm.ids())
        vm.stopLive()
    }

    @Test
    fun `a new login drops the live session`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel(api(page()), FakeChatLiveClient())
        vm.startLive(25058)
        runCurrent()
        vm.resetSession()
        assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
    }
}
