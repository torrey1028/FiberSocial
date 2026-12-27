package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.testing.awaitSignal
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
    val sessions = ArrayDeque<suspend kotlinx.coroutines.flow.FlowCollector<ChatLiveEvent>.() -> Unit>()
    var cancelled = false

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> {
        lastEventIds += lastEventId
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
    private fun page(vararg extra: Long) = "<html><body>" + CHAT_PAGE_HISTORY_HTML.removeSuffix("</div>") +
        extra.joinToString("") { liveHtml(it, "from page") } + "</div>" +
        "$CHAT_PAGE_INPUT_HTML</body></html>"

    /** Serves [pages] one after the other (the last one repeats); a null entry answers 500. */
    private fun TestScope.api(vararg pages: String?, requests: MutableList<String> = mutableListOf()): RavelryApiClient {
        var n = 0
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = UnconfinedTestDispatcher(testScheduler)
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

    private fun TestScope.viewModel(api: RavelryApiClient, live: ChatLiveClient, delayMs: Long = 7_000) =
        ChatViewModel(api, this, live, { delayMs })

    private val UNAUTHORIZED = "401"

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
    fun `a reconnect reads the history again and merges what it missed`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        // The first read has no extra line, the second has one the socket never delivered.
        val vm = viewModel(api(page(), page(17076860), requests = requests), fake)
        vm.load(25058)
        vm.startLive(25058)
        runCurrent()
        assertEquals(1, requests.size)
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(2, requests.size)
        assertTrue(17076860L in vm.ids())
        assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
        vm.stopLive()
    }

    @Test
    fun `a failed refetch leaves the room as it was`() = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeChatLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); throw IllegalStateException("down") }
            sessions += { emit(ChatLiveEvent.Open); emit(line(17076845)); awaitCancellation() }
        }
        val vm = viewModel(api(page(), null), fake)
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
        val vm = viewModel(api(page(), UNAUTHORIZED), fake)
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
        val vm = viewModel(api(page()), fake)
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
        assertEquals(ChatLiveStatus.Paused, vm.liveStatus.value)
        assertIs<ChatState.Loaded>(vm.state.value)
        advanceTimeBy(60_000)
        assertEquals(1, fake.lastEventIds.size)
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
