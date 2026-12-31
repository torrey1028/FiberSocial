package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** A live client that plays one scripted session per connect and records each connect. */
private class CountingLiveClient : ChatLiveClient {
    val connects = mutableListOf<Pair<Long, String?>>()
    val sessions = ArrayDeque<suspend kotlinx.coroutines.flow.FlowCollector<ChatLiveEvent>.() -> Unit>()

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> {
        connects += chatId to lastEventId
        val session = sessions.removeFirstOrNull()
        return flow { if (session != null) session() else awaitCancellation() }
    }
}

private fun frameEvent(id: Long) = ChatLiveEvent.Line(sessionFrame(id, "Ann"))

@OptIn(ExperimentalCoroutinesApi::class)
class JoinedRoomConnectionTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private fun TestScope.connection(
        live: ChatLiveClient,
        resume: String? = null,
        expired: () -> Unit = {},
        readUsers: suspend (Long, List<Long>) -> ChatPresence? = { _, _ -> null },
    ) = JoinedRoomConnection(
        chatId = 7L,
        liveClient = live,
        readUsers = readUsers,
        scope = this,
        resumeFrom = resume,
        reconnectDelayMillis = { 7_000L },
        onSessionExpired = expired,
        nowSeconds = { 1_798_322_500L },
    )

    @Test
    fun `starting twice opens one socket and it resumes from the stored frame id`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient()
        val connection = connection(live, resume = "1798322000:0")
        connection.start()
        connection.start()
        assertEquals(listOf<Pair<Long, String?>>(7L to "1798322000:0"), live.connects)
        connection.stop()
    }

    @Test
    fun `frames reach every subscriber and the status is live once open`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(frameEvent(10)); awaitCancellation() }
        }
        val connection = connection(live)
        val first = mutableListOf<Long>()
        val second = mutableListOf<Long>()
        val a = launch { connection.frames.collect { first += it.chatMessageId } }
        val b = launch { connection.frames.collect { second += it.chatMessageId } }
        connection.start()
        assertEquals(listOf(10L), first)
        assertEquals(listOf(10L), second)
        assertEquals(ChatLiveStatus.Live, connection.status.value)
        a.cancel()
        b.cancel()
        connection.stop()
        assertEquals(ChatLiveStatus.Off, connection.status.value)
    }

    @Test
    fun `a subscriber that comes late gets the recent frames and no more than 64`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply {
            sessions += {
                emit(ChatLiveEvent.Open)
                for (id in 1L..70L) emit(frameEvent(id))
                awaitCancellation()
            }
        }
        val connection = connection(live)
        connection.start()
        val late = mutableListOf<Long>()
        val job = launch { connection.frames.collect { late += it.chatMessageId } }
        assertEquals(64, late.size)
        assertEquals(7L, late.first())
        assertEquals(70L, late.last())
        job.cancel()
        connection.stop()
    }

    @Test
    fun `a dropped socket reconnects after the delay from the newest frame id`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(frameEvent(10)) }
        }
        val connection = connection(live)
        connection.start()
        assertEquals(1, live.connects.size)
        assertEquals(ChatLiveStatus.Paused, connection.status.value)
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(listOf<Pair<Long, String?>>(7L to null, 7L to "1798322010:0"), live.connects)
        connection.stop()
    }

    @Test
    fun `a quiet room that drops reconnects from the time of its first connect`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                // Open, no frame, then the server closes it.
                sessions += { emit(ChatLiveEvent.Open) }
                sessions += { emit(ChatLiveEvent.Open); emit(frameEvent(30)) }
            }
            val connection = connection(live)
            connection.start()
            // The first connect starts at the present: it replays nothing from before the join.
            assertEquals(listOf<Pair<Long, String?>>(7L to null), live.connects)
            assertEquals("1798322500:0", connection.resumeId)
            advanceTimeBy(7_001)
            runCurrent()
            // The lines sent while the socket was away are asked for by time, from the first connect.
            assertEquals(
                listOf<Pair<Long, String?>>(7L to null, 7L to "1798322500:0"),
                live.connects,
            )
            // A frame replaces the time: the next reconnect resumes from it.
            assertEquals("1798322030:0", connection.resumeId)
            advanceTimeBy(7_001)
            runCurrent()
            assertEquals("1798322030:0", live.connects.last().second)
            connection.stop()
        }

    @Test
    fun `a handshake the server answers with an error retries once without the time id`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                sessions += { throw IllegalStateException("first handshake") }
                sessions += { throw ChatSocketHandshakeException(400, null) }
            }
            val connection = connection(live)
            connection.start()
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(
                listOf<Pair<Long, String?>>(7L to null, 7L to "1798322500:0", 7L to null),
                live.connects.take(3),
            )
            connection.stop()
        }

    @Test
    fun `a network failure keeps the time id for the next try`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                // The first connect opens and drops; the phone is offline for the two retries.
                sessions += { emit(ChatLiveEvent.Open) }
                sessions += { throw IllegalStateException("offline") }
                sessions += { throw IllegalStateException("still offline") }
                sessions += { emit(ChatLiveEvent.Open); emit(frameEvent(30)) }
            }
            val connection = connection(live)
            connection.start()
            advanceTimeBy(60_000)
            runCurrent()
            // The id survives both failed tries: the gap replays once the network is back.
            assertEquals(
                listOf<Pair<Long, String?>>(
                    7L to null,
                    7L to "1798322500:0",
                    7L to "1798322500:0",
                    7L to "1798322500:0",
                ),
                live.connects.take(4),
            )
            connection.stop()
        }

    @Test
    fun `an expired session ends the connection and tells the owner once`() = runTest(UnconfinedTestDispatcher()) {
        var expired = 0
        val live = CountingLiveClient().apply { sessions += { throw SessionExpiredException("gone") } }
        val connection = connection(live, expired = { expired++ })
        connection.start()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, expired)
        assertEquals(1, live.connects.size)
        assertEquals(ChatLiveStatus.Off, connection.status.value)
    }

    @Test
    fun `a failed handshake that sent an id retries without it`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply { sessions += { throw ChatSocketHandshakeException(400, null) } }
        val connection = connection(live, resume = "1798322000:0")
        connection.start()
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(listOf<Pair<Long, String?>>(7L to "1798322000:0", 7L to null), live.connects)
        connection.stop()
    }

    @Test
    fun `an id that fails three tries in a row with no refusal is dropped on the fourth`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                repeat(3) { sessions += { throw IllegalStateException("unknown shape") } }
            }
            val connection = connection(live, resume = "1798322000:0")
            connection.start()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(
                listOf<String?>("1798322000:0", "1798322000:0", "1798322000:0", null),
                live.connects.take(4).map { it.second },
            )
            connection.stop()
        }

    @Test
    fun `an id that opened between failures is not counted as failed in a row`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                sessions += { throw IllegalStateException("offline") }
                sessions += { throw IllegalStateException("offline") }
                sessions += { emit(ChatLiveEvent.Open) }
                sessions += { throw IllegalStateException("offline") }
                sessions += { throw IllegalStateException("offline") }
            }
            val connection = connection(live, resume = "1798322000:0")
            connection.start()
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(List(5) { "1798322000:0" }, live.connects.take(5).map { it.second })
            connection.stop()
        }

    @Test
    fun `a long offline spell keeps the id and the gap replays once`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                repeat(8) { sessions += { throw ConnectTimeoutException("offline") } }
                sessions += { emit(ChatLiveEvent.Open); emit(frameEvent(30)) }
            }
            val connection = connection(live, resume = "1798322000:0")
            connection.start()
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(List(9) { "1798322000:0" }, live.connects.take(9).map { it.second })
            connection.stop()
        }

    @Test
    fun `tries with no network are not counted but three unknown failures still drop the id`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                repeat(2) { sessions += { throw ConnectTimeoutException("offline") } }
                repeat(3) { sessions += { throw IllegalStateException("unknown shape") } }
            }
            val connection = connection(live, resume = "1798322000:0")
            connection.start()
            advanceTimeBy(600_000)
            runCurrent()
            assertEquals(
                List(5) { "1798322000:0" } + listOf<String?>(null),
                live.connects.take(6).map { it.second },
            )
            connection.stop()
        }

    @Test
    fun `a refused handshake wins over a no network cause and drops the id at once`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply {
                sessions += { throw ChatSocketHandshakeException(400, ConnectTimeoutException("offline")) }
            }
            val connection = connection(live, resume = "1798322000:0")
            connection.start()
            advanceTimeBy(7_001)
            runCurrent()
            assertEquals(listOf<Pair<Long, String?>>(7L to "1798322000:0", 7L to null), live.connects.take(2))
            connection.stop()
        }

    @Test
    fun `a handshake with a 5xx status keeps the id`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply { sessions += { throw ChatSocketHandshakeException(502, null) } }
        val connection = connection(live, resume = "1798322000:0")
        connection.start()
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(listOf("1798322000:0", "1798322000:0"), live.connects.map { it.second })
        connection.stop()
    }

    @Test
    fun `a handshake error with no status drops the id`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply { sessions += { throw ChatSocketHandshakeException(null, null) } }
        val connection = connection(live, resume = "1798322000:0")
        connection.start()
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(listOf<String?>("1798322000:0", null), live.connects.map { it.second })
        connection.stop()
    }

    private fun presenceFrameEvent(id: Long) = ChatLiveEvent.Line(sessionFrame(id, "Ann", presence = true))

    @Test
    fun `stopping a connection that never started is harmless and stopping twice too`() = runTest(UnconfinedTestDispatcher()) {
        val connection = connection(CountingLiveClient())
        connection.stop()
        connection.start()
        connection.stop()
        connection.stop()
        assertEquals(ChatLiveStatus.Off, connection.status.value)
    }

    @Test
    fun `the users poll runs every 60 seconds while the socket is open`() = runTest(UnconfinedTestDispatcher()) {
        val reads = mutableListOf<List<Long>>()
        val live = CountingLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); awaitCancellation() } }
        val connection = connection(live, readUsers = { _, compare ->
            reads += compare
            ChatPresence(listOf(Username("Ann")), listOf(5L))
        })
        connection.start()
        assertEquals(0, reads.size)
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(1, reads.size)
        assertEquals(listOf(5L), connection.presence.value?.userIds)
        advanceTimeBy(60_000)
        runCurrent()
        // The second call sends the ids of the first answer.
        assertEquals(listOf(emptyList(), listOf(5L)), reads)
        connection.stop()
    }

    @Test
    fun `a join frame reads who is in the room once after a short settle`() = runTest(UnconfinedTestDispatcher()) {
        var reads = 0
        val live = CountingLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open); emit(presenceFrameEvent(11)); emit(presenceFrameEvent(12)); awaitCancellation() }
        }
        val connection = connection(live, readUsers = { _, _ -> reads++.let { null } })
        connection.start()
        assertEquals(0, reads)
        advanceTimeBy(501)
        runCurrent()
        // Two frames in a row make one call: the second replaced the wait of the first.
        assertEquals(1, reads)
        connection.stop()
    }

    @Test
    fun `a stop made by a frame subscriber leaves no poll behind`() = runTest(UnconfinedTestDispatcher()) {
        var reads = 0
        val live = CountingLiveClient().apply {
            // The frame comes after start() returned, so that stop() finds the running job.
            sessions += { emit(ChatLiveEvent.Open); delay(1_000); emit(presenceFrameEvent(11)); awaitCancellation() }
        }
        val connection = connection(live, readUsers = { _, _ -> reads++.let { null } })
        // The subscriber runs inline in the socket's collector (an unconfined dispatcher), so the
        // stop comes before the socket's own code that follows the frame starts the poll.
        val subscriber = launch { connection.frames.collect { connection.stop() } }
        connection.start()
        advanceTimeBy(1_000)
        advanceTimeBy(ChatViewModel.PRESENCE_HEARTBEAT_MILLIS * 2)
        runCurrent()
        assertEquals(0, reads)
        subscriber.cancel()
        // Nothing of the connection is left running (the subscriber is cancelled above).
        assertEquals(emptyList(), coroutineContext[kotlinx.coroutines.Job]!!.children.toList())
    }

    @Test
    fun `an unchanged answer keeps the list and a failed read is not fatal`() = runTest(UnconfinedTestDispatcher()) {
        var call = 0
        val live = CountingLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); awaitCancellation() } }
        val connection = connection(live, readUsers = { _, _ ->
            when (call++) {
                0 -> ChatPresence(listOf(Username("Ann")), listOf(5L))
                1 -> null
                2 -> throw SessionExpiredException("gone")
                else -> throw IllegalStateException("offline")
            }
        })
        connection.start()
        repeat(4) {
            advanceTimeBy(60_000)
            runCurrent()
        }
        assertEquals(4, call)
        assertEquals(listOf(5L), connection.presence.value?.userIds)
        assertEquals(ChatLiveStatus.Live, connection.status.value)
        connection.stop()
    }

    @Test
    fun `a refused handshake ends the connection with no retry`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply { sessions += { throw ForbiddenException("no") } }
        val connection = connection(live)
        connection.start()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(1, live.connects.size)
        assertEquals(ChatLiveStatus.Refused, connection.status.value)
    }

    @Test
    fun `a socket that opens again reads who is in the room at once`() = runTest(UnconfinedTestDispatcher()) {
        var reads = 0
        val live = CountingLiveClient().apply {
            sessions += { emit(ChatLiveEvent.Open) }
            sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        }
        val connection = connection(live, readUsers = { _, _ -> reads++.let { null } })
        connection.start()
        assertEquals(0, reads)
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(1, reads)
        connection.stop()
    }

    @Test
    fun `five failures in a row make the waits grow`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply { repeat(8) { sessions += { throw IllegalStateException("down") } } }
        val connection = connection(live)
        connection.start()
        // Four tries at 7 s, then the wait doubles (14 s) after the fifth failure.
        advanceTimeBy(7_001L * 4)
        runCurrent()
        assertEquals(5, live.connects.size)
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(5, live.connects.size)
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(6, live.connects.size)
        connection.stop()
    }
}

/** The chat screen shows the one connection of the joined room and opens no socket of its own. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenSharedFeedTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    private val page = "<html><body>" + CHAT_PAGE_HISTORY_HTML + CHAT_PAGE_INPUT_HTML + "</body></html>"

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private fun TestScope.api() = RavelryApiClient(
        HttpClient(
            MockEngine(
                MockEngineConfig().apply {
                    dispatcher = pinToTestScheduler()
                    addHandler { respond(page, HttpStatusCode.OK, headersOf("Content-Type", "text/html")) }
                },
            ),
        ),
        FakeFeedTokenStorage(),
    )

    @Test
    fun `a joined room opens exactly one socket and the screen opens none`() = runTest(UnconfinedTestDispatcher()) {
        val live = CountingLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); emit(frameEvent(17_076_900)); awaitCancellation() } }
        val screenLive = CountingLiveClient()
        val connection = JoinedRoomConnection(7L, live, { _, _ -> null }, this, null, { 7_000L }, {})
        val vm = ChatViewModel(api(), this, screenLive, { 7_000L })
        vm.load(7L)
            runCurrent()
        vm.attachFeed(connection)
        connection.start()
        // The one socket is the service's. Attaching the screen opened no second one.
        assertEquals(1, live.connects.size)
        assertEquals(0, screenLive.connects.size)
        val loaded = assertIs<ChatState.Loaded>(vm.state.value)
        assertEquals(true, loaded.history.messages.any { it.id == 17_076_900L })
        assertEquals(ChatLiveStatus.Live, vm.liveStatus.value)
        vm.stopLive()
        connection.stop()
    }

    @Test
    fun `leaving the screen stops following the feed and opening a plain room uses the own socket`() =
        runTest(UnconfinedTestDispatcher()) {
            val live = CountingLiveClient().apply { sessions += { emit(ChatLiveEvent.Open); awaitCancellation() } }
            val screenLive = CountingLiveClient()
            val connection = JoinedRoomConnection(7L, live, { _, _ -> null }, this, null, { 7_000L }, {})
            val vm = ChatViewModel(api(), this, screenLive, { 7_000L })
            vm.load(7L)
            runCurrent()
            vm.attachFeed(connection)
            vm.stopLive()
            assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
            vm.startLive(8L)
            assertEquals(listOf(8L), screenLive.connects.map { it.first })
            vm.stopLive()
        }

    private class MirrorFeed(override val chatId: Long) : ChatRoomFeed {
        val pushed = kotlinx.coroutines.flow.MutableSharedFlow<ChatLiveFrame>(extraBufferCapacity = 8)
        override val frames: kotlinx.coroutines.flow.SharedFlow<ChatLiveFrame> = pushed
        val statusFlow = kotlinx.coroutines.flow.MutableStateFlow(ChatLiveStatus.Connecting)
        override val status: kotlinx.coroutines.flow.StateFlow<ChatLiveStatus> = statusFlow
        val presenceFlow = kotlinx.coroutines.flow.MutableStateFlow<ChatPresence?>(null)
        override val presence: kotlinx.coroutines.flow.StateFlow<ChatPresence?> = presenceFlow
    }

    @Test
    fun `the screen follows the status and the presence of the feed and drops them on stop`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = ChatViewModel(api(), this, CountingLiveClient(), { 7_000L })
            vm.load(7L)
            runCurrent()
            val feed = MirrorFeed(7L)
            vm.attachFeed(feed)
            assertEquals(ChatLiveStatus.Connecting, vm.liveStatus.value)
            feed.statusFlow.value = ChatLiveStatus.Paused
            assertEquals(ChatLiveStatus.Paused, vm.liveStatus.value)
            feed.presenceFlow.value = ChatPresence(listOf(Username("Ann")), listOf(5L))
            assertEquals(listOf(Username("Ann")), vm.presence.value?.users)
            // A second attach replaces the first: frames of the old feed are not followed.
            val second = MirrorFeed(7L)
            vm.attachFeed(second)
            feed.pushed.tryEmit(sessionFrame(17_076_901, "sam", "old feed"))
            second.pushed.tryEmit(sessionFrame(17_076_902, "sam", "new feed"))
            val ids = assertIs<ChatState.Loaded>(vm.state.value).history.messages.map { it.id }
            assertEquals(false, 17_076_901L in ids)
            assertEquals(true, 17_076_902L in ids)
            vm.stopLive()
            second.statusFlow.value = ChatLiveStatus.Live
            assertEquals(ChatLiveStatus.Off, vm.liveStatus.value)
        }

    @Test
    fun `a live start replaces a followed feed`() = runTest(UnconfinedTestDispatcher()) {
        val screenLive = CountingLiveClient()
        val vm = ChatViewModel(api(), this, screenLive, { 7_000L })
        vm.load(7L)
            runCurrent()
        val feed = MirrorFeed(7L)
        vm.attachFeed(feed)
        vm.startLive(7L)
        feed.pushed.tryEmit(sessionFrame(17_076_903, "sam", "ignored"))
        val ids = assertIs<ChatState.Loaded>(vm.state.value).history.messages.map { it.id }
        assertEquals(false, 17_076_903L in ids)
        assertEquals(1, screenLive.connects.size)
        vm.stopLive()
    }
}
