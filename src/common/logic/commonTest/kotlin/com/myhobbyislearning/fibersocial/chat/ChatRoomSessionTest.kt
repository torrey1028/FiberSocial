package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.ChatLineNotification
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private val SESSION_T0 = Instant.fromEpochMilliseconds(1_800_000_000_000L)
private const val ROOM = 7L

/** A feed the test pushes frames into. */
private class PushFeed(override val chatId: Long = ROOM) : ChatRoomFeed {
    val pushed = MutableSharedFlow<ChatLiveFrame>(extraBufferCapacity = 16)
    override val frames: SharedFlow<ChatLiveFrame> = pushed
    override val status: StateFlow<ChatLiveStatus> = MutableStateFlow(ChatLiveStatus.Live)
    override val presence: StateFlow<ChatPresence?> = MutableStateFlow(null)
}

/** A raw frame for a line by [author], or for a join notice when [presence] is set. */
internal fun sessionFrame(id: Long, author: String, text: String = "hello", presence: Boolean = false): ChatLiveFrame {
    val inner = if (presence) {
        "<div class=\"chat_message\" id=\"chat_message_$id\"><div class=\"status_message\">" +
            "<strong>$author</strong> has joined the chat</div></div>"
    } else {
        "<div class=\"chat_message\" id=\"chat_message_$id\"><div class=\"message\">" +
            "<div class=\"name\">$author</div><div class=\"time\"> 5:00 PM</div>" +
            "<div class=\"message_body markdown\"><p>$text</p></div></div></div>"
    }
    val type = if (presence) 1 else 0
    val raw = "id: ${1_798_322_000 + id}:0\ncontent-type: application/x-www-form-urlencoded\n\n" +
        "{\"timestamp\":\"0-x\",\"chatMessageId\":$id,\"message\":\"" + inner.replace("\"", "\\\"") +
        "\",\"options\":\"{\\\"messageType\\\":$type}\"}"
    return assertIs<ChatLiveFrame>(ChatLiveFrameParser.parse(raw))
}

/** What [ChatRoomSession] does to a frame, the store, the holder and the sink. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatRoomSessionTest {
    private class Rig(scope: TestScope, workContext: CoroutineContext = EmptyCoroutineContext) {
        var now = SESSION_T0
        val feed = PushFeed()
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        val holder = ChatRoomHolder()
        val posted = mutableListOf<ChatLineNotification>()
        val leaveRequests = mutableListOf<Long>()
        var ended = 0
        var blocked = emptySet<Username>()
        var me: Username? = Username("Me")
        var onUsernameRead: suspend () -> Unit = {}
        val inputContexts = mutableListOf<ContinuationInterceptor?>()
        val blockedContexts = mutableListOf<ContinuationInterceptor?>()
        val enabledContexts = mutableListOf<ContinuationInterceptor?>()
        var leaveGate: CompletableDeferred<Unit>? = null
        val leaveFinished = mutableListOf<Long>()
        var enabled = true
        var loads = 0
        private val counting = object : JoinedChatsStore by store {
            override suspend fun load(): JoinedChat? {
                loads++
                return store.load()
            }
        }
        val membership = ChatMembership(store, {
            leaveRequests += it
            leaveGate?.await()
            leaveFinished += it
        }, now = { now })
        val session = ChatRoomSession(
            room = JoinedChat(ROOM, GroupId(3L), "Knitters", SESSION_T0.toEpochMilliseconds(), SESSION_T0.toEpochMilliseconds()),
            feed = feed,
            store = counting,
            membership = membership,
            holder = holder,
            inputs = ChatRoomSessionInputs(
                {
                    inputContexts += currentCoroutineContext()[ContinuationInterceptor]
                    onUsernameRead()
                    me
                },
                {
                    blockedContexts += currentCoroutineContext()[ContinuationInterceptor]
                    blocked
                },
                {
                    enabledContexts += currentCoroutineContext()[ContinuationInterceptor]
                    enabled
                },
            ),
            sink = ChatLineSink { posted += it },
            scope = scope,
            onEnded = { ended++ },
            now = { now },
            expiryCheckInterval = 5.minutes,
            workContext = workContext,
        )

        suspend fun join() {
            store.join(JoinedChat(ROOM, GroupId(3L), "Knitters", now.toEpochMilliseconds(), now.toEpochMilliseconds()))
        }
    }

    private fun TestScope.rig(workContext: CoroutineContext = EmptyCoroutineContext) = Rig(this, workContext)

    @Test
    fun `a line from another user posts one notification and counts as missed`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(100, "Ann", "hi all"))
        val n = rig.posted.single()
        assertEquals("Ann in #Knitters", n.title)
        assertEquals("hi all", n.body)
        assertEquals(1, rig.holder.missed.value)
        rig.session.stop()
    }

    @Test
    fun `the reads of a frame run on the work context and the post stays with the caller`() =
        runTest(UnconfinedTestDispatcher()) {
            val work = UnconfinedTestDispatcher(testScheduler)
            val rig = rig(work).also { it.join(); it.session.start() }
            rig.feed.pushed.emit(sessionFrame(100, "Ann", "hi all"))
            assertEquals(listOf("hi all"), rig.posted.map { it.body })
            assertEquals(1, rig.holder.missed.value)
            // All three reads of the inputs run on the work context, not only the username.
            assertEquals(listOf<ContinuationInterceptor?>(work), rig.inputContexts.distinct())
            assertEquals(listOf<ContinuationInterceptor?>(work), rig.blockedContexts.distinct())
            assertEquals(listOf<ContinuationInterceptor?>(work), rig.enabledContexts.distinct())
            rig.session.stop()
        }

    // The tests below run the session on a real background dispatcher, as the app does: the
    // work of a frame suspends and resumes on another thread.

    @Test
    fun `on a background dispatcher a line posts one notification and counts as missed`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig(Dispatchers.Default).also { it.join() }
            rig.session.handleFrame(sessionFrame(100, "Ann", "hi all"))
            assertEquals(listOf("hi all"), rig.posted.map { it.body })
            assertEquals(1, rig.holder.missed.value)
            assertEquals(100L, rig.store.load()?.lastLineId)
        }

    @Test
    fun `on a background dispatcher a join notice and a muted switch post nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig(Dispatchers.Default).also { it.join() }
            rig.session.handleFrame(sessionFrame(101, "Ann", presence = true))
            rig.enabled = false
            rig.session.handleFrame(sessionFrame(102, "Ann", "hi"))
            assertEquals(emptyList(), rig.posted)
            // The muted line still counts for the chat button.
            assertEquals(1, rig.holder.missed.value)
            assertEquals(102L, rig.store.load()?.lastLineId)
        }

    @Test
    fun `on a background dispatcher an expired room leaves and another stored room only stops`() =
        runTest(UnconfinedTestDispatcher()) {
            val expired = rig(Dispatchers.Default).also { it.join() }
            expired.now = SESSION_T0 + 8.hours
            expired.session.handleFrame(sessionFrame(100, "Ann"))
            assertEquals(listOf(ROOM), expired.leaveRequests)
            assertEquals(1, expired.ended)

            val switched = rig(Dispatchers.Default).also { it.join() }
            switched.store.join(JoinedChat(99L, GroupId(4L), "Other", SESSION_T0.toEpochMilliseconds(), SESSION_T0.toEpochMilliseconds()))
            switched.session.handleFrame(sessionFrame(100, "Ann"))
            assertEquals(0, switched.ended)
            assertEquals(emptyList(), switched.leaveRequests)
        }

    @Test
    fun `on a background dispatcher the timer check leaves an expired room`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig(Dispatchers.Default).also { it.join() }
            rig.now = SESSION_T0 + 8.hours
            rig.session.checkExpiry()
            assertEquals(listOf(ROOM), rig.leaveRequests)
            assertEquals(1, rig.ended)
        }

    @Test
    fun `a leave that comes while a frame is being read stops that frame from posting`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig(Dispatchers.Default).also { it.join() }
            // The username is read during the work of the frame: the Leave button comes then.
            rig.onUsernameRead = { rig.session.leave() }
            rig.session.handleFrame(sessionFrame(100, "Ann", "hi all"))
            assertEquals(emptyList(), rig.posted)
            assertEquals(0, rig.holder.missed.value)
            assertEquals(1, rig.ended)
        }

    @Test
    fun `every frame stores the frame id and the line id`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(100, "Ann"))
        val stored = rig.store.load()!!
        assertEquals("1798322100:0", stored.lastFrameId)
        assertEquals(100L, stored.lastLineId)
        rig.session.stop()
    }

    @Test
    fun `every frame records its time as seen activity`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.now = SESSION_T0 + 5.minutes
        rig.feed.pushed.emit(sessionFrame(100, "Ann"))
        assertEquals((SESSION_T0 + 5.minutes).toEpochMilliseconds(), rig.store.load()?.lastSeenActivityMs)
        // A join notice, the own line and a frame with no line count too: the user sees them all.
        rig.now = SESSION_T0 + 6.minutes
        rig.feed.pushed.emit(sessionFrame(101, "Me", presence = true))
        assertEquals((SESSION_T0 + 6.minutes).toEpochMilliseconds(), rig.store.load()?.lastSeenActivityMs)
        rig.now = SESSION_T0 + 7.minutes
        rig.feed.pushed.emit(sessionFrame(102, "Me"))
        assertEquals((SESSION_T0 + 7.minutes).toEpochMilliseconds(), rig.store.load()?.lastSeenActivityMs)
        rig.session.stop()
    }

    @Test
    fun `a frame after the room was left records nothing`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.store.leave()
        rig.feed.pushed.emit(sessionFrame(100, "Ann"))
        assertNull(rig.store.load())
    }

    @Test
    fun `a join notice posts nothing counts nothing and still advances both ids`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(101, "Ann", presence = true))
        assertEquals(emptyList(), rig.posted)
        assertEquals(0, rig.holder.missed.value)
        val stored = rig.store.load()!!
        assertEquals(101L, stored.lastLineId)
        assertEquals("1798322101:0", stored.lastFrameId)
        rig.session.stop()
    }

    @Test
    fun `the own line posts nothing and counts nothing but advances the ids`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(102, "me"))
        assertEquals(emptyList(), rig.posted)
        assertEquals(0, rig.holder.missed.value)
        assertEquals(102L, rig.store.load()!!.lastLineId)
        rig.session.stop()
    }

    @Test
    fun `a blocked user posts nothing and counts nothing`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.blocked = setOf(Username("ann")); it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(103, "Ann"))
        assertEquals(emptyList(), rig.posted)
        assertEquals(0, rig.holder.missed.value)
        rig.session.stop()
    }

    @Test
    fun `the room on screen posts nothing and counts nothing`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.holder.setVisible(ROOM)
        rig.feed.pushed.emit(sessionFrame(104, "Ann"))
        assertEquals(emptyList(), rig.posted)
        assertEquals(0, rig.holder.missed.value)
        rig.holder.setVisible(null)
        rig.feed.pushed.emit(sessionFrame(105, "Ann"))
        assertEquals(1, rig.posted.size)
        assertEquals(1, rig.holder.missed.value)
        rig.session.stop()
    }

    @Test
    fun `with Chat messages off nothing posts but the service keeps running and the count grows`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig().also { it.enabled = false; it.join(); it.session.start() }
            rig.feed.pushed.emit(sessionFrame(106, "Ann"))
            assertEquals(emptyList(), rig.posted)
            assertEquals(1, rig.holder.missed.value)
            assertEquals(0, rig.ended)
            rig.session.stop()
        }

    @Test
    fun `a replayed line does not notify again`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(110, "Ann"))
        rig.feed.pushed.emit(sessionFrame(110, "Ann"))
        rig.feed.pushed.emit(sessionFrame(109, "Ann"))
        assertEquals(1, rig.posted.size)
        assertEquals(1, rig.holder.missed.value)
        rig.session.stop()
    }

    @Test
    fun `with no signed-in username nothing posts`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.me = null; it.join(); it.session.start() }
        rig.feed.pushed.emit(sessionFrame(111, "Ann"))
        assertEquals(emptyList(), rig.posted)
        rig.session.stop()
    }

    @Test
    fun `a frame after 8 hours with no activity leaves with the request and ends`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.now = SESSION_T0 + 8.hours
        rig.feed.pushed.emit(sessionFrame(112, "Ann"))
        assertEquals(emptyList(), rig.posted)
        assertNull(rig.store.load())
        assertEquals(listOf(ROOM), rig.leaveRequests)
        assertEquals(1, rig.ended)
    }

    @Test
    fun `the timer leaves after 8 hours with no frame at all`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.now = SESSION_T0 + 8.hours
        advanceTimeBy(5.minutes.inWholeMilliseconds + 1)
        runCurrent()
        assertNull(rig.store.load())
        assertEquals(listOf(ROOM), rig.leaveRequests)
        assertEquals(1, rig.ended)
    }

    @Test
    fun `the timer keeps a room that is still inside the 8 hours`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.now = SESSION_T0 + 7.hours
        advanceTimeBy(5.minutes.inWholeMilliseconds + 1)
        runCurrent()
        assertEquals(ROOM, rig.store.load()?.chatId)
        assertEquals(0, rig.ended)
        rig.session.stop()
    }

    @Test
    fun `the Leave button clears the room makes one request and ends once`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.session.leave()
        rig.session.leave()
        assertNull(rig.store.load())
        assertEquals(listOf(ROOM), rig.leaveRequests)
        assertEquals(1, rig.ended)
    }

    @Test
    fun `a room left from the screen ends the session with no second request`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.store.leave()
        rig.feed.pushed.emit(sessionFrame(113, "Ann"))
        assertEquals(emptyList(), rig.posted)
        assertEquals(emptyList(), rig.leaveRequests)
        assertEquals(1, rig.ended)
    }

    @Test
    fun `a frame with no line still advances both ids and posts nothing`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        val noLine = ChatLiveFrame("1798322200:0", 120L, "<p>not a chat line</p>", 0)
        rig.feed.pushed.emit(noLine)
        assertEquals(emptyList(), rig.posted)
        assertEquals(0, rig.holder.missed.value)
        assertEquals(120L, rig.store.load()!!.lastLineId)
        assertEquals("1798322200:0", rig.store.load()!!.lastFrameId)
        rig.session.stop()
    }

    @Test
    fun `the timer ends the session when the stored room is gone`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.store.leave()
        advanceTimeBy(5.minutes.inWholeMilliseconds + 1)
        runCurrent()
        assertEquals(emptyList(), rig.leaveRequests)
        assertEquals(1, rig.ended)
    }

    @Test
    fun `a frame of the old room after a switch stops the session without ending the service`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig().also { it.join(); it.session.start() }
            rig.store.join(JoinedChat(99L, GroupId(4L), "Other", SESSION_T0.toEpochMilliseconds(), SESSION_T0.toEpochMilliseconds()))
            rig.feed.pushed.emit(sessionFrame(121, "Ann"))
            assertEquals(emptyList(), rig.posted)
            // A switch is not a leave: onEnded would stop the service that moves to the new room.
            assertEquals(0, rig.ended)
            assertEquals(emptyList(), rig.leaveRequests)
            // The other room is still joined: this session did not leave it, and it is now deaf.
            assertEquals(99L, rig.store.load()?.chatId)
            rig.feed.pushed.emit(sessionFrame(122, "Ann"))
            assertEquals(emptyList(), rig.posted)
            assertNull(rig.store.load()?.lastLineId)
        }

    @Test
    fun `the timer after a switch stops the session without ending the service`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig().also { it.join(); it.session.start() }
            rig.store.join(JoinedChat(99L, GroupId(4L), "Other", SESSION_T0.toEpochMilliseconds(), SESSION_T0.toEpochMilliseconds()))
            advanceTimeBy(5.minutes.inWholeMilliseconds + 1)
            runCurrent()
            assertEquals(0, rig.ended)
            assertEquals(emptyList(), rig.leaveRequests)
            assertEquals(99L, rig.store.load()?.chatId)
        }

    @Test
    fun `a stopped session ignores later frames`() = runTest(UnconfinedTestDispatcher()) {
        val rig = rig().also { it.join(); it.session.start() }
        rig.session.stop()
        rig.feed.pushed.emit(sessionFrame(122, "Ann"))
        assertEquals(emptyList(), rig.posted)
        assertNull(rig.store.load()?.lastLineId)
    }

    @Test
    fun `a frame that comes after the leave posts nothing and stores nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig().also { it.join() }
            rig.session.leave()
            val loadsAfterLeave = rig.loads
            rig.session.handleFrame(sessionFrame(130, "Ann", "too late"))
            // The frame is dropped before any read of the store.
            assertEquals(loadsAfterLeave, rig.loads)
            assertEquals(emptyList(), rig.posted)
            assertEquals(0, rig.holder.missed.value)
            assertEquals(1, rig.ended)
            assertEquals(listOf(ROOM), rig.leaveRequests)
        }

    @Test
    fun `a stored room with an empty group name notifies with the name of the joined room`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            val at = SESSION_T0.toEpochMilliseconds()
            rig.store.join(JoinedChat(ROOM, GroupId(3L), "", at, at))
            rig.session.handleFrame(sessionFrame(131, "Ann", "hi"))
            assertEquals("Ann in #Knitters", rig.posted.single().title)
        }

    @Test
    fun `the timer check keeps another stored room and ends nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig()
            val at = SESSION_T0.toEpochMilliseconds()
            // Another room, long expired: it is not this session's room, so nothing leaves.
            rig.store.join(JoinedChat(99L, GroupId(4L), "Other", at, at))
            rig.now = SESSION_T0 + 9.hours
            rig.session.checkExpiry()
            assertEquals(0, rig.ended)
            assertEquals(emptyList(), rig.leaveRequests)
            assertEquals(99L, rig.store.load()?.chatId)
        }

    @Test
    fun `a stop while the timer leave request is in flight does not cancel the request`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = rig().also { it.join(); it.session.start() }
            rig.leaveGate = CompletableDeferred()
            rig.now = SESSION_T0 + 8.hours
            advanceTimeBy(5.minutes.inWholeMilliseconds + 1)
            runCurrent()
            // The request went out and waits for the answer.
            assertEquals(listOf(ROOM), rig.leaveRequests)
            // The app closes the room (a background): the session stops, the request goes on.
            rig.session.stop()
            rig.leaveGate!!.complete(Unit)
            runCurrent()
            assertEquals(listOf(ROOM), rig.leaveFinished)
        }
}
