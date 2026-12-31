package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.ChatLineNotification
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private class RecordingLiveClient : ChatLiveClient {
    val connects = mutableListOf<Pair<Long, String?>>()
    val sessions = ArrayDeque<suspend FlowCollector<ChatLiveEvent>.() -> Unit>()

    /**
     * Frames the fake server holds. A connect that sends an id, with no queued session, gets
     * the frames sent after that second, as the real server does.
     */
    val serverLog = mutableListOf<ChatLiveFrame>()

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> {
        connects += chatId to lastEventId
        val session = sessions.removeFirstOrNull()
        return flow {
            when {
                session != null -> session()
                lastEventId != null && serverLog.isNotEmpty() -> {
                    emit(ChatLiveEvent.Open)
                    val after = lastEventId.substringBefore(':').toLong()
                    serverLog.filter { it.eventId.substringBefore(':').toLong() > after }
                        .forEach { emit(ChatLiveEvent.Line(it)) }
                    awaitCancellation()
                }
                else -> awaitCancellation()
            }
        }
    }
}

/** The open and close rules of the joined room's socket on iOS (chat-7f). */
@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundChatRoomTest {
    private val nowMs = Clock.System.now().toEpochMilliseconds()
    private fun room(id: Long = 7L) = JoinedChat(id, GroupId(3L), "Knitters", nowMs, nowMs, username = "Me")

    /** A store whose read waits for [gate] while one is set (a read that really suspends). */
    private class GatedStore(private val inner: JoinedChatsStore) : JoinedChatsStore by inner {
        var gate: CompletableDeferred<Unit>? = null

        /** Runs once, right after the next read returned (a write that lands between two reads). */
        var afterNextLoad: (suspend () -> Unit)? = null

        /** True: a frame id is not stored (the write lags behind the connection). */
        var dropFrameIds = false
        override suspend fun recordFrameId(chatId: Long, frameId: String) {
            if (!dropFrameIds) inner.recordFrameId(chatId, frameId)
        }
        override suspend fun load(): JoinedChat? {
            gate?.await()
            val room = inner.load()
            afterNextLoad?.let {
                afterNextLoad = null
                it()
            }
            return room
        }
    }

    private class Rig(
        scope: CoroutineScope,
        enabled: () -> Boolean = { true },
        lookup: suspend () -> Username? = { Username("Me") },
    ) {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        val gated = GatedStore(store)
        var leaveGate: CompletableDeferred<Unit>? = null
        val live = RecordingLiveClient()
        val holder = ChatRoomHolder()
        val joinedHere = JoinedInProcess()
        val foreground = MutableStateFlow(true)
        val posted = mutableListOf<ChatLineNotification>()
        val leaveRequests = mutableListOf<Long>()
        var chatMessagesEnabled = true
        val chatRoom = ForegroundChatRoom(
            store = gated,
            leaveRequest = {
                leaveRequests += it
                leaveGate?.await()
            },
            holder = holder,
            inputs = ChatRoomSessionInputs(lookup, { emptySet() }, { chatMessagesEnabled }),
            sink = ChatLineSink { posted += it },
            scope = scope,
            enabled = enabled,
            foreground = foreground,
            connect = { chatId, resume, expired ->
                JoinedRoomConnection(chatId, live, { _, _ -> null }, scope, resume, { 7_000L }, expired, { 1_798_322_500L })
            },
            workContext = EmptyCoroutineContext,
            joinedHere = joinedHere,
        )

        /** Joins [room] as the app does: the store first, then the launcher hook. */
        suspend fun join(room: JoinedChat) {
            store.join(room)
            holder.setServiceExpected(true)
            chatRoom.start(room)
        }
    }

    private fun TestScope.rig(enabled: () -> Boolean = { true }) = Rig(backgroundScope, enabled)

    @Test
    fun `a join in the foreground opens one socket and publishes it`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
        rig.join(room())
        runCurrent()
        assertEquals(listOf<Pair<Long, String?>>(7L to null), rig.live.connects)
        assertEquals(7L, rig.holder.active.value?.chatId)
        assertEquals(ChatLiveStatus.Live, rig.holder.active.value?.status?.value)
        // The same room again (a second Join tap) holds the one socket.
        rig.chatRoom.start(room())
        assertEquals(1, rig.live.connects.size)
    }

    @Test
    fun `the background closes the socket and the foreground resumes from the stored frame id`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.live.sessions += {
                emit(ChatLiveEvent.Open)
                emit(ChatLiveEvent.Line(sessionFrame(17L, "Ann")))
                awaitCancellation()
            }
            rig.join(room())
            runCurrent()
            val first = assertNotNull(rig.holder.active.value)

            rig.foreground.value = false
            runCurrent()
            assertEquals(ChatLiveStatus.Off, first.status.value)
            assertNull(rig.holder.active.value)
            // Joined all the same: nothing was left, and the app still expects the room.
            assertEquals(7L, rig.store.load()?.chatId)
            assertEquals(true, rig.holder.serviceExpected.value)
            assertEquals(emptyList<Long>(), rig.leaveRequests)

            rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            rig.foreground.value = true
            runCurrent()
            assertEquals(listOf<Pair<Long, String?>>(7L to null, 7L to "1798322017:0"), rig.live.connects)
            assertEquals(7L, rig.holder.active.value?.chatId)
        }

    @Test
    fun `a quiet room resumes by time after a return and delivers the missed lines once`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            // No frame comes before the app goes away: the room has no stored frame id.
            rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            rig.join(room())
            runCurrent()
            val first = assertNotNull(rig.holder.active.value)
            assertNull(rig.store.load()?.lastFrameId)

            rig.foreground.value = false
            runCurrent()
            assertEquals(ChatLiveStatus.Off, first.status.value)

            // The server replays the two lines of the gap, one of them twice.
            rig.live.sessions += {
                emit(ChatLiveEvent.Open)
                emit(ChatLiveEvent.Line(sessionFrame(18L, "Ann", "gap one")))
                emit(ChatLiveEvent.Line(sessionFrame(18L, "Ann", "gap one")))
                emit(ChatLiveEvent.Line(sessionFrame(19L, "Ann", "gap two")))
                awaitCancellation()
            }
            rig.foreground.value = true
            runCurrent()

            // The id is the time of the first connect, with no margin: nothing from before it.
            assertEquals(listOf<Pair<Long, String?>>(7L to null, 7L to "1798322500:0"), rig.live.connects)
            assertEquals(ChatLiveStatus.Live, assertNotNull(rig.holder.active.value).status.value)
            assertEquals(listOf("gap one", "gap two"), rig.posted.map { it.body })
        }

    @Test
    fun `a second return resumes from the newest frame seen and not from the old time`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            rig.join(room())
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            rig.live.sessions += {
                emit(ChatLiveEvent.Open)
                emit(ChatLiveEvent.Line(sessionFrame(600L, "Ann", "gap")))
                awaitCancellation()
            }
            rig.foreground.value = true
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            rig.foreground.value = true
            runCurrent()
            assertEquals(
                listOf<Pair<Long, String?>>(7L to null, 7L to "1798322500:0", 7L to "1798322600:0"),
                rig.live.connects,
            )
        }

    @Test
    fun `a stored frame id newer than the carried time id is the one sent on return`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            rig.join(room())
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            // The background read stored a frame id newer than the time the room was joined.
            rig.store.recordFrameId(7L, "1798322900:0")
            rig.foreground.value = true
            runCurrent()
            assertEquals("1798322900:0", rig.live.connects.last().second)
        }

    @Test
    fun `a carried frame id newer than the stored one is the one sent on return`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.gated.dropFrameIds = true
            rig.live.sessions += {
                emit(ChatLiveEvent.Open)
                emit(ChatLiveEvent.Line(sessionFrame(600L, "Ann", "seen")))
                awaitCancellation()
            }
            rig.join(room())
            runCurrent()
            // An older id is stored; the write of frame 600 did not land.
            rig.store.recordFrameId(7L, "1798322100:0")
            rig.foreground.value = false
            runCurrent()
            rig.foreground.value = true
            runCurrent()
            assertEquals("1798322600:0", rig.live.connects.last().second)
        }

    @Test
    fun `a line sent shortly before the join is not replayed or counted after a return`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            // Sent 20 s before the join (the join connects at second 500): the user saw it in the
            // history of the join screen.
            rig.live.serverLog += sessionFrame(480L, "Ann", "before the join")
            rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            rig.join(room())
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            rig.foreground.value = true
            runCurrent()
            assertEquals("1798322500:0", rig.live.connects.last().second)
            assertEquals(emptyList<String>(), rig.posted.map { it.body })
            assertEquals(0, rig.holder.missed.value)
        }

    @Test
    fun `a room left and joined again starts at the present`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room())
        runCurrent()
        rig.store.leave()
        rig.chatRoom.stop()
        rig.join(room())
        runCurrent()
        assertEquals(listOf<Pair<Long, String?>>(7L to null, 7L to null), rig.live.connects)
    }

    @Test
    fun `a leave made in the background opens nothing on the return`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room())
        runCurrent()
        rig.foreground.value = false
        runCurrent()
        rig.store.leave()
        rig.chatRoom.stop()
        rig.foreground.value = true
        runCurrent()
        assertEquals(1, rig.live.connects.size)
        assertNull(rig.holder.active.value)
    }

    @Test
    fun `a join while in the background opens nothing until the foreground`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.foreground.value = false
        rig.join(room())
        runCurrent()
        assertEquals(emptyList<Pair<Long, String?>>(), rig.live.connects)
        assertNull(rig.holder.active.value)
        rig.foreground.value = true
        runCurrent()
        assertEquals(1, rig.live.connects.size)
    }

    @Test
    fun `a leave closes the socket and makes no request of its own`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room())
        runCurrent()
        val feed = assertNotNull(rig.holder.active.value)
        rig.chatRoom.stop()
        assertEquals(ChatLiveStatus.Off, feed.status.value)
        assertNull(rig.holder.active.value)
        // The request belongs to ChatMembership.leave; the launcher only closes.
        assertEquals(emptyList<Long>(), rig.leaveRequests)
        // A return to the foreground opens nothing: the room is not joined any more.
        rig.foreground.value = false
        rig.foreground.value = true
        runCurrent()
        assertEquals(1, rig.live.connects.size)
    }

    @Test
    fun `a stored room opens nothing after a process death`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        // What a kill leaves behind: the stored room, and a new process that was never told.
        rig.store.join(room())
        rig.foreground.value = false
        rig.foreground.value = true
        runCurrent()
        assertEquals(emptyList<Pair<Long, String?>>(), rig.live.connects)
        assertNull(rig.holder.active.value)
        // The cold-start clear (account known) then removes it.
        val cleared = ColdStartChatClear(rig.store, rig.holder).onAccountSelected("42")
        assertEquals(7L, cleared?.chatId)
        assertNull(rig.store.load())
    }

    @Test
    fun `the feature switch off opens nothing`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig(enabled = { false })
        rig.join(room())
        runCurrent()
        assertEquals(emptyList<Pair<Long, String?>>(), rig.live.connects)
        assertNull(rig.holder.active.value)
    }

    @Test
    fun `an expired room is left with the request when the app comes back`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room())
        runCurrent()
        rig.foreground.value = false
        runCurrent()
        // 8 h pass with no activity while the app is away.
        rig.store.recordActivity(7L, Instant.fromEpochMilliseconds(nowMs - 9 * 3_600_000L))
        rig.foreground.value = true
        runCurrent()
        assertEquals(listOf(7L), rig.leaveRequests)
        assertNull(rig.store.load())
        assertNull(rig.holder.active.value)
        assertEquals(false, rig.holder.serviceExpected.value)
        // No socket was opened for the expired room (the one connect is from the first open).
        assertEquals(1, rig.live.connects.size)
    }

    @Test
    fun `a room left from another place ends without a socket`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room())
        runCurrent()
        rig.foreground.value = false
        runCurrent()
        rig.store.leave()
        rig.foreground.value = true
        runCurrent()
        assertEquals(1, rig.live.connects.size)
        assertEquals(false, rig.holder.serviceExpected.value)
        assertNull(rig.holder.active.value)
    }

    @Test
    fun `joining another room closes the first socket and opens the second`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room(7L))
        runCurrent()
        val first = assertNotNull(rig.holder.active.value)
        rig.join(room(8L))
        runCurrent()
        assertEquals(ChatLiveStatus.Off, first.status.value)
        assertEquals(8L, rig.holder.active.value?.chatId)
        assertEquals(listOf(7L, 8L), rig.live.connects.map { it.first })
    }

    @Test
    fun `a line from another user posts one notification and counts as missed`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.live.sessions += {
            emit(ChatLiveEvent.Open)
            emit(ChatLiveEvent.Line(sessionFrame(21L, "Ann", "hello there")))
            emit(ChatLiveEvent.Line(sessionFrame(22L, "Me", "my own line")))
            emit(ChatLiveEvent.Line(sessionFrame(23L, "Bob", "joined", presence = true)))
            awaitCancellation()
        }
        rig.join(room())
        runCurrent()
        val line = rig.posted.single()
        assertEquals("Ann in #Knitters", line.title)
        assertEquals("hello there", line.body)
        assertEquals("chat_7", line.groupKey)
        assertEquals(1, rig.holder.missed.value)
    }

    @Test
    fun `the username stored at the join is used when the lookup finds none`() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(backgroundScope, lookup = { null })
        rig.live.sessions += {
            emit(ChatLiveEvent.Open)
            emit(ChatLiveEvent.Line(sessionFrame(21L, "Me", "my own line")))
            emit(ChatLiveEvent.Line(sessionFrame(22L, "Ann", "hello")))
            awaitCancellation()
        }
        rig.join(room())
        runCurrent()
        assertEquals(listOf("hello"), rig.posted.map { it.body })
    }

    @Test
    fun `chat messages off counts the line and posts nothing`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.chatMessagesEnabled = false
        rig.live.sessions += {
            emit(ChatLiveEvent.Open)
            emit(ChatLiveEvent.Line(sessionFrame(21L, "Ann")))
            awaitCancellation()
        }
        rig.join(room())
        runCurrent()
        assertEquals(emptyList<ChatLineNotification>(), rig.posted)
        assertEquals(1, rig.holder.missed.value)
    }

    @Test
    fun `a line of the room on screen does not notify`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.holder.setVisible(7L)
        rig.live.sessions += {
            emit(ChatLiveEvent.Open)
            emit(ChatLiveEvent.Line(sessionFrame(21L, "Ann")))
            awaitCancellation()
        }
        rig.join(room())
        runCurrent()
        assertEquals(emptyList<ChatLineNotification>(), rig.posted)
        assertEquals(0, rig.holder.missed.value)
    }

    @Test
    fun `an expired session makes the leave request and ends the room`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.live.sessions += { throw SessionExpiredException("expired") }
        rig.join(room())
        runCurrent()
        assertEquals(listOf(7L), rig.leaveRequests)
        assertNull(rig.store.load())
        assertNull(rig.holder.active.value)
        assertEquals(false, rig.holder.serviceExpected.value)
    }

    // --- the room joined in this process (chat-7g) ----------------------------------------

    @Test
    fun `a join marks the room as joined in this process and a leave clears it`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            assertEquals(false, rig.joinedHere.isJoinedHere(7L))
            rig.join(room())
            runCurrent()
            assertEquals(true, rig.joinedHere.isJoinedHere(7L))
            // The background closes the socket, and the room is still joined.
            rig.foreground.value = false
            runCurrent()
            assertEquals(true, rig.joinedHere.isJoinedHere(7L))
            rig.chatRoom.stop()
            assertEquals(false, rig.joinedHere.isJoinedHere(7L))
        }

    @Test
    fun `a stored room that nobody joined in this process is not marked`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        // What a kill leaves behind: the stored room, and a new process that was never told.
        rig.store.join(room())
        rig.foreground.value = false
        rig.foreground.value = true
        runCurrent()
        assertEquals(false, rig.joinedHere.isJoinedHere(7L))
    }

    @Test
    fun `another room replaces the mark and an ended room clears it`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        rig.join(room(7L))
        runCurrent()
        rig.join(room(8L))
        runCurrent()
        assertEquals(false, rig.joinedHere.isJoinedHere(7L))
        assertEquals(true, rig.joinedHere.isJoinedHere(8L))
        // The session ends (it expires on the server): nothing is joined any more.
        rig.live.sessions += { throw SessionExpiredException("expired") }
        rig.foreground.value = false
        runCurrent()
        rig.foreground.value = true
        runCurrent()
        assertEquals(false, rig.joinedHere.isJoinedHere(8L))
    }

    @Test
    fun `a session that ended by finding another stored room is never published`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.store.join(JoinedChat(7L, GroupId(3L), "Knitters", nowMs, nowMs - 9 * 3_600_000L, username = "Me"))
            // The expiry check reads the store a second time: another room was stored by then.
            var reads = 0
            rig.gated.afterNextLoad = {
                reads++
                rig.store.join(room(8L))
            }
            rig.chatRoom.start(room(7L))
            runCurrent()
            assertEquals(1, reads)
            assertEquals(emptyList<Pair<Long, String?>>(), rig.live.connects)
            assertNull(rig.holder.active.value)
        }

    // --- an open that is overtaken while it reads the store -------------------------------

    @Test
    fun `a background while the open reads the store opens no socket and publishes nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.gated.gate = CompletableDeferred()
            rig.join(room())
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            rig.gated.gate!!.complete(Unit)
            runCurrent()
            assertEquals(emptyList<Pair<Long, String?>>(), rig.live.connects)
            assertNull(rig.holder.active.value)
        }

    @Test
    fun `a leave while the open reads the store opens no socket and publishes nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.gated.gate = CompletableDeferred()
            rig.join(room())
            runCurrent()
            rig.chatRoom.stop()
            rig.gated.gate!!.complete(Unit)
            runCurrent()
            assertEquals(emptyList<Pair<Long, String?>>(), rig.live.connects)
            assertNull(rig.holder.active.value)
        }

    @Test
    fun `another room while the open reads the store leaves only the second socket`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.gated.gate = CompletableDeferred()
            rig.join(room(7L))
            runCurrent()
            rig.join(room(8L))
            runCurrent()
            rig.gated.gate!!.complete(Unit)
            runCurrent()
            assertEquals(listOf(8L), rig.live.connects.map { it.first })
            assertEquals(8L, rig.holder.active.value?.chatId)
        }

    @Test
    fun `a second start for the room that is still opening makes no second open`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.gated.gate = CompletableDeferred()
            rig.join(room())
            rig.chatRoom.start(room())
            runCurrent()
            rig.gated.gate!!.complete(Unit)
            runCurrent()
            assertEquals(1, rig.live.connects.size)
        }

    // --- an expired room is never published ----------------------------------------------

    @Test
    fun `an expired room on return is never published`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig()
        val seen = mutableListOf<ChatRoomFeed?>()
        backgroundScope.launch { rig.holder.active.collect { seen += it } }
        rig.join(room())
        runCurrent()
        rig.foreground.value = false
        runCurrent()
        rig.store.recordActivity(7L, Instant.fromEpochMilliseconds(nowMs - 9 * 3_600_000L))
        seen.clear()
        rig.foreground.value = true
        runCurrent()
        assertEquals(listOf(7L), rig.leaveRequests)
        // The holder never held a connection of the expired room, not even for a moment.
        assertEquals(emptyList<ChatRoomFeed?>(), seen.filterNotNull())
    }

    @Test
    fun `an expired room is not published while its leave request is in flight`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.join(room())
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            rig.store.recordActivity(7L, Instant.fromEpochMilliseconds(nowMs - 9 * 3_600_000L))
            rig.leaveGate = CompletableDeferred()
            rig.foreground.value = true
            runCurrent()
            // The request is out and not answered yet: the screen must not see a dead connection.
            assertEquals(listOf(7L), rig.leaveRequests)
            assertNull(rig.holder.active.value)
            rig.leaveGate!!.complete(Unit)
            runCurrent()
            assertNull(rig.holder.active.value)
        }

    @Test
    fun `a room used while the expiry is checked is published and not left`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.live.sessions += { emit(ChatLiveEvent.Open); awaitCancellation() }
            rig.join(room())
            runCurrent()
            rig.foreground.value = false
            runCurrent()
            rig.store.recordActivity(7L, Instant.fromEpochMilliseconds(nowMs - 9 * 3_600_000L))
            // The open reads the room as expired. A line is sent before the expiry check reads again.
            rig.gated.afterNextLoad = { rig.store.recordActivity(7L, Instant.fromEpochMilliseconds(nowMs)) }
            rig.foreground.value = true
            runCurrent()
            assertEquals(emptyList<Long>(), rig.leaveRequests)
            assertEquals(7L, rig.holder.active.value?.chatId)
            assertEquals(7L, rig.store.load()?.chatId)
        }

    // --- a session that ends after its open was closed -----------------------------------

    @Test
    fun `an expired session whose leave ends after a background clears the room`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.live.sessions += { throw SessionExpiredException("expired") }
            rig.leaveGate = CompletableDeferred()
            rig.join(room())
            runCurrent()
            // The leave request is in flight when the app goes to the background.
            assertEquals(listOf(7L), rig.leaveRequests)
            rig.foreground.value = false
            runCurrent()
            rig.leaveGate!!.complete(Unit)
            runCurrent()
            assertNull(rig.store.load())
            assertEquals(false, rig.holder.serviceExpected.value)
            // The return opens nothing: the room is not joined any more.
            rig.foreground.value = true
            runCurrent()
            assertEquals(1, rig.live.connects.size)
        }

    @Test
    fun `the end of an old room after a switch leaves the new room joined`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            rig.live.sessions += { throw SessionExpiredException("expired") }
            rig.leaveGate = CompletableDeferred()
            rig.join(room(7L))
            runCurrent()
            rig.join(room(8L))
            runCurrent()
            rig.leaveGate!!.complete(Unit)
            runCurrent()
            assertEquals(true, rig.holder.serviceExpected.value)
            assertEquals(8L, rig.holder.active.value?.chatId)
        }

    // --- the username lookup ------------------------------------------------------------

    @Test
    fun `the first good username lookup is kept for the next frames`() = runTest(UnconfinedTestDispatcher()) {
        var lookups = 0
        val rig = Rig(backgroundScope, lookup = {
            lookups++
            if (lookups == 1) null else Username("Me")
        })
        rig.live.sessions += {
            emit(ChatLiveEvent.Open)
            emit(ChatLiveEvent.Line(sessionFrame(21L, "Ann", "one")))
            emit(ChatLiveEvent.Line(sessionFrame(22L, "Me", "mine")))
            emit(ChatLiveEvent.Line(sessionFrame(23L, "Ann", "two")))
            emit(ChatLiveEvent.Line(sessionFrame(24L, "Ann", "three")))
            awaitCancellation()
        }
        rig.join(room().copy(username = null))
        runCurrent()
        // A failed lookup gives null at first (nothing posts), the second one is kept.
        assertEquals(listOf("two", "three"), rig.posted.map { it.body })
        assertEquals(2, lookups)
    }
}
