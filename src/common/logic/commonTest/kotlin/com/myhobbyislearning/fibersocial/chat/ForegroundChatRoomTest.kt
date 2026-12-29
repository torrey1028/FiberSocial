package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.ChatLineNotification
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private class RecordingLiveClient : ChatLiveClient {
    val connects = mutableListOf<Pair<Long, String?>>()
    val sessions = ArrayDeque<suspend FlowCollector<ChatLiveEvent>.() -> Unit>()

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> {
        connects += chatId to lastEventId
        val session = sessions.removeFirstOrNull()
        return flow { if (session != null) session() else awaitCancellation() }
    }
}

/** The open and close rules of the joined room's socket on iOS (chat-7f). */
@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundChatRoomTest {
    private val nowMs = Clock.System.now().toEpochMilliseconds()
    private fun room(id: Long = 7L) = JoinedChat(id, GroupId(3L), "Knitters", nowMs, nowMs, username = "Me")

    private class Rig(scope: CoroutineScope, enabled: () -> Boolean = { true }, lookup: Username? = Username("Me")) {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        val live = RecordingLiveClient()
        val holder = ChatRoomHolder()
        val foreground = MutableStateFlow(true)
        val posted = mutableListOf<ChatLineNotification>()
        val leaveRequests = mutableListOf<Long>()
        var chatMessagesEnabled = true
        val chatRoom = ForegroundChatRoom(
            store = store,
            leaveRequest = { leaveRequests += it },
            holder = holder,
            inputs = ChatRoomSessionInputs({ lookup }, { emptySet() }, { chatMessagesEnabled }),
            sink = ChatLineSink { posted += it },
            scope = scope,
            enabled = enabled,
            foreground = foreground,
            connect = { chatId, resume, expired ->
                JoinedRoomConnection(chatId, live, { _, _ -> null }, scope, resume, { 7_000L }, expired)
            },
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
        rig.store.recordActivity(7L, kotlin.time.Instant.fromEpochMilliseconds(nowMs - 9 * 3_600_000L))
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
        val rig = Rig(backgroundScope, lookup = null)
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
}
