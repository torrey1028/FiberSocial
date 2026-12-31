package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

private val T0 = Instant.fromEpochMilliseconds(1_800_000_000_000L)

/** The leave request of [ChatApi.leave]: its shape, and that no failure escapes. */
class ChatLeaveRequestTest {
    private class Seen(val method: HttpMethod, val url: String, val headers: Map<String, String?>)

    private fun client(engine: MockEngine) = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())

    @Test
    fun `leave sends a GET to the leave_onunload path with the session cookie and the XHR headers`() = runTest {
        val seen = requestRecorder<Seen>()
        val api = client(
            inlineMockEngine { request ->
                seen += Seen(
                    request.method,
                    request.url.toString(),
                    mapOf(
                        "cookie" to request.headers[HttpHeaders.Cookie],
                        "xhr" to request.headers["X-Requested-With"],
                    ),
                )
                respond("", HttpStatusCode.OK)
            },
        )
        api.leaveChat(25058)
        val request = seen.single { it.url.contains("/chats/") }
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("https://www.ravelry.com/chats/25058/leave_onunload", request.url)
        assertEquals("sess=test", request.headers["cookie"])
        assertEquals("XMLHttpRequest", request.headers["xhr"])
    }

    /** Runs one leave against [handler] and returns the number of leave requests it made. */
    private suspend fun leaveRequestsFor(handler: MockRequestHandler): Int {
        var count = 0
        client(
            inlineMockEngine { request ->
                if (request.url.encodedPath.contains("/leave_onunload")) count++
                handler(this, request)
            },
        ).leaveChat(7)
        return count
    }

    @Test
    fun `a server error on leave is swallowed after one request`() = runTest {
        assertEquals(1, leaveRequestsFor { respond("no", HttpStatusCode.InternalServerError) })
    }

    @Test
    fun `an expired session on leave is swallowed after one request`() = runTest {
        assertEquals(1, leaveRequestsFor { respond("", HttpStatusCode.Unauthorized) })
    }

    @Test
    fun `a network failure on leave is swallowed after one request`() = runTest {
        assertEquals(1, leaveRequestsFor { throw RuntimeException("offline") })
    }

    @Test
    fun `a cancelled leave request is rethrown and not swallowed`() = runTest {
        assertFailsWith<CancellationException> {
            leaveRequestsFor { throw CancellationException("cancelled") }
        }
    }
}

/** Join, leave, activity and the 8 h rule of [ChatMembership], over the real store and a fake clock. */
class ChatMembershipTest {
    private var clock = T0
    private val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
    private val leaves = mutableListOf<Long>()
    private var failLeave = false

    private val started = mutableListOf<Long>()
    private var stops = 0
    private val leftRooms = mutableListOf<Long>()
    private var leftSeenByStop = mutableListOf<Long>()

    private val membership = ChatMembership(
        store,
        leaveRequest = { id ->
            leaves += id
            if (failLeave) error("offline")
        },
        onJoined = { started += it.chatId },
        onLeft = {
            stops++
            leftSeenByStop += leftRooms
        },
        now = { clock },
        onRoomLeft = { leftRooms += it },
    )

    private suspend fun join(chatId: Long = 10, groupName: String = "Knit Along", allowed: Boolean = true, on: Boolean = true) =
        membership.join(chatId, GroupId(1), groupName, askPermission = { allowed }, chatMessagesEnabled = { on })

    @Test
    fun `join stores the room with the join time and the activity time now`() = runTest {
        assertEquals(JoinResult.Joined(chatMessagesOff = false), join())
        val room = store.load()
        assertEquals(10L, room?.chatId)
        assertEquals(GroupId(1), room?.groupId)
        assertEquals("Knit Along", room?.groupName)
        assertEquals(T0.toEpochMilliseconds(), room?.joinedAtMs)
        assertEquals(T0.toEpochMilliseconds(), room?.lastActivityMs)
        assertEquals(10L, membership.joined.value?.chatId)
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `join starts the service for the room and a refused join starts nothing`() = runTest {
        join(allowed = false)
        assertEquals(emptyList(), started)
        join(chatId = 10)
        join(chatId = 20)
        assertEquals(listOf(10L, 20L), started)
    }

    @Test
    fun `a leave stops the service once and a sign-out leave resets what was read`() = runTest {
        join(chatId = 10)
        membership.leave()
        assertEquals(1, stops)
        join(chatId = 10)
        membership.leaveForSignOut()
        assertEquals(2, stops)
        assertNull(membership.joined.value)
        assertEquals(false, membership.loaded.value)
    }

    @Test
    fun `reset forgets the room and the loaded state until the next refresh`() = runTest {
        join(chatId = 10)
        membership.reset()
        assertNull(membership.joined.value)
        assertEquals(false, membership.loaded.value)
        membership.refresh()
        assertEquals(10L, membership.joined.value?.chatId)
        assertEquals(true, membership.loaded.value)
    }

    @Test
    fun `join keeps the signed-in username in the stored room`() = runTest {
        membership.join(10, GroupId(1), "Knit Along", askPermission = { true }, chatMessagesEnabled = { true }, username = "Yarnie")
        assertEquals("Yarnie", store.load()?.username)
        // Joining the same room again with no username keeps the stored one.
        membership.join(10, GroupId(1), "Knit Along", askPermission = { true }, chatMessagesEnabled = { true })
        assertEquals("Yarnie", store.load()?.username)
    }

    @Test
    fun `join with the permission refused stores nothing and makes no request`() = runTest {
        assertEquals(JoinResult.PermissionRefused, join(allowed = false))
        assertNull(store.load())
        assertNull(membership.joined.value)
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `join with chat messages off in Settings still joins and says so`() = runTest {
        assertEquals(JoinResult.Joined(chatMessagesOff = true), join(on = false))
        assertEquals(10L, store.load()?.chatId)
    }

    @Test
    fun `join asks for the permission before it stores anything`() = runTest {
        var storedWhenAsked: Boolean? = null
        membership.join(
            10,
            GroupId(1),
            "Knit Along",
            askPermission = {
                storedWhenAsked = store.load() != null
                true
            },
            chatMessagesEnabled = { true },
        )
        assertEquals(false, storedWhenAsked)
    }

    @Test
    fun `a slow permission prompt does not leave the join time before the prompt`() = runTest {
        membership.join(
            10,
            GroupId(1),
            "Knit Along",
            askPermission = {
                clock = T0 + 90.seconds
                true
            },
            chatMessagesEnabled = { true },
        )
        // Stamped after the prompt. The join sends no request of its own: the room's own join line
        // comes from the socket subscribe that onJoined starts, after this stamp.
        assertEquals((T0 + 90.seconds).toEpochMilliseconds(), store.load()?.joinedAtMs)
        assertEquals((T0 + 90.seconds).toEpochMilliseconds(), store.load()?.lastActivityMs)
    }

    @Test
    fun `joining a second room leaves the first with one leave request`() = runTest {
        join(chatId = 10)
        join(chatId = 20, groupName = "Spin Along")
        assertEquals(20L, store.load()?.chatId)
        assertEquals(listOf(10L), leaves)
    }

    @Test
    fun `joining the room that is already joined makes no leave request`() = runTest {
        join(chatId = 10)
        join(chatId = 10)
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `a refused second join keeps the first room and makes no request`() = runTest {
        join(chatId = 10)
        join(chatId = 20, allowed = false)
        assertEquals(10L, store.load()?.chatId)
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `leave clears the room and makes one leave request`() = runTest {
        join()
        membership.leave()
        assertNull(store.load())
        assertNull(membership.joined.value)
        assertEquals(listOf(10L), leaves)
    }

    @Test
    fun `a leave signals the room that was left before the stop`() = runTest {
        join(chatId = 10)
        membership.leave()
        assertEquals(listOf(10L), leftRooms)
        // The signal was already made when the platform was told to stop.
        assertEquals(listOf(10L), leftSeenByStop)
    }

    @Test
    fun `a leave with no room stored and a join signal nothing`() = runTest {
        membership.leave()
        join(chatId = 10)
        join(chatId = 20, groupName = "Spin Along")
        assertEquals(emptyList(), leftRooms)
    }

    @Test
    fun `the 8 h expiry and a sign-out leave signal the room`() = runTest {
        join(chatId = 10)
        clock = T0 + 8.hours
        membership.onRoomShown(10)
        join(chatId = 20)
        membership.leaveForSignOut()
        assertEquals(listOf(10L, 20L), leftRooms)
    }

    @Test
    fun `leave with no room joined makes no request`() = runTest {
        membership.leave()
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `the room is not known to be loaded until the store was read`() = runTest {
        assertEquals(false, membership.loaded.value)
        membership.refresh()
        assertEquals(true, membership.loaded.value)
        assertNull(membership.joined.value)
    }

    @Test
    fun `a change made here also marks the room as loaded`() = runTest {
        join()
        assertEquals(true, membership.loaded.value)
    }

    @Test
    fun `a failed leave request still clears the room`() = runTest {
        join()
        failLeave = true
        membership.leave()
        assertNull(store.load())
        assertEquals(listOf(10L), leaves)
    }

    @Test
    fun `a failed request for the replaced room does not stop the new join`() = runTest {
        join(chatId = 10)
        failLeave = true
        join(chatId = 20)
        assertEquals(20L, store.load()?.chatId)
    }

    @Test
    fun `leave for sign out leaves like leave`() = runTest {
        join()
        membership.leaveForSignOut()
        assertNull(store.load())
        assertEquals(listOf(10L), leaves)
    }

    @Test
    fun `activity moves the activity time of the joined room only`() = runTest {
        join()
        clock = T0 + 1.hours
        membership.recordActivity(10)
        assertEquals((T0 + 1.hours).toEpochMilliseconds(), store.load()?.lastActivityMs)
        clock = T0 + 2.hours
        membership.recordActivity(99)
        assertEquals((T0 + 1.hours).toEpochMilliseconds(), store.load()?.lastActivityMs)
    }

    @Test
    fun `showing the joined room counts as activity`() = runTest {
        join()
        clock = T0 + 7.hours
        assertEquals(false, membership.onRoomShown(10))
        assertEquals(clock.toEpochMilliseconds(), store.load()?.lastActivityMs)
        // Seven hours later again: not expired, because the open above moved the time.
        clock = T0 + 14.hours
        assertEquals(false, membership.onRoomShown(10))
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `showing the room after 8 hours with no activity leaves it with one request`() = runTest {
        join()
        clock = T0 + 8.hours
        assertEquals(true, membership.onRoomShown(10))
        assertNull(store.load())
        assertNull(membership.joined.value)
        assertEquals(listOf(10L), leaves)
    }

    @Test
    fun `showing the room just under 8 hours keeps it`() = runTest {
        join()
        clock = T0 + 8.hours - 1.hours
        assertEquals(false, membership.onRoomShown(10))
        assertEquals(10L, store.load()?.chatId)
    }

    @Test
    fun `showing a room that is not the joined one changes nothing even when the joined one expired`() = runTest {
        join(chatId = 10)
        clock = T0 + 20.hours
        assertEquals(false, membership.onRoomShown(99))
        assertEquals(10L, store.load()?.chatId)
        assertEquals(emptyList(), leaves)
    }

    @Test
    fun `refresh reads the stored room`() = runTest {
        join()
        val other = ChatMembership(store, {}, { clock })
        assertNull(other.joined.value)
        other.refresh()
        assertEquals(10L, other.joined.value?.chatId)
    }

    @Test
    fun `a cancelled leave request is not swallowed`() = runTest {
        join()
        val cancelling = ChatMembership(store, { throw kotlin.coroutines.cancellation.CancellationException("x") }, { clock })
        assertFailsWith<kotlin.coroutines.cancellation.CancellationException> { cancelling.leave() }
        // The room is cleared before the request, so a cancel cannot leave it stored.
        assertNull(store.load())
        assertIs<JoinResult>(join())
    }
}
