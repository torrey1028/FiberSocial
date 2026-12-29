package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

private val T0 = Instant.fromEpochMilliseconds(1_800_000_000_000L)

private fun room(chatId: Long = 10L, groupId: Long = 1L, name: String = "Knit Along") = JoinedChat(
    chatId = chatId,
    groupId = GroupId(groupId),
    groupName = name,
    joinedAtMs = T0.toEpochMilliseconds(),
    lastActivityMs = T0.toEpochMilliseconds(),
)

class IsJoinExpiredTest {
    @Test
    fun `not expired just under 8 hours`() {
        assertFalse(isJoinExpired(T0, T0 + 8.hours - 1.minutes))
    }

    @Test
    fun `expired at exactly 8 hours`() {
        assertTrue(isJoinExpired(T0, T0 + 8.hours))
    }

    @Test
    fun `expired after more than 8 hours`() {
        assertTrue(isJoinExpired(T0, T0 + 30.hours))
    }

    @Test
    fun `not expired when the clock moved back`() {
        assertFalse(isJoinExpired(T0, T0 - 2.hours))
    }

    @Test
    fun `the stored room expires by its last activity`() {
        assertFalse(room().isExpired(T0 + 7.hours))
        assertTrue(room().isExpired(T0 + 8.hours))
    }
}

class KeyValueJoinedChatsStoreTest {
    @Test
    fun `nothing is joined before anything is saved`() = runTest {
        assertNull(KeyValueJoinedChatsStore(FakeKeyValueStore()).load())
    }

    @Test
    fun `join then load round-trips every field`() = runTest {
        val backing = FakeKeyValueStore()
        val chat = room().copy(lastFrameId = "1800000000:4")
        assertNull(KeyValueJoinedChatsStore(backing).join(chat))
        assertEquals(chat, KeyValueJoinedChatsStore(backing).load())
    }

    @Test
    fun `joining another room replaces the first and returns it`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        val first = room(chatId = 10L)
        store.join(first)
        val second = room(chatId = 20L, groupId = 2L, name = "Spinners")

        assertEquals(first, store.join(second))
        assertEquals(second, store.load())
    }

    @Test
    fun `joining the same room again replaces nothing`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        assertNull(store.join(room().copy(joinedAtMs = 5L)))
        assertEquals(5L, store.load()?.joinedAtMs)
    }

    @Test
    fun `recording activity moves the last activity of the joined room`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordActivity(10L, T0 + 3.hours)

        val joined = store.load()
        assertEquals(T0 + 3.hours, joined?.lastActivity)
        assertEquals(T0.toEpochMilliseconds(), joined?.joinedAtMs)
    }

    @Test
    fun `recording the newest frame id keeps it`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        assertEquals("1800000100:2", store.load()?.lastFrameId)
    }

    @Test
    fun `activity and frame ids of another room are ignored`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room(chatId = 10L))
        store.recordActivity(99L, T0 + 3.hours)
        store.recordFrameId(99L, "1:1")
        assertEquals(room(chatId = 10L), store.load())
    }

    @Test
    fun `activity and frame ids with no room joined store nothing`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueJoinedChatsStore(backing)
        store.recordActivity(10L, T0)
        store.recordFrameId(10L, "1:1")
        assertNull(store.load())
        assertTrue(backing.keysOrEmpty().isEmpty())
    }

    @Test
    fun `leave clears the room and returns it`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        assertEquals(room(), store.leave())
        assertNull(store.load())
        assertNull(store.leave())
    }

    @Test
    fun `clearAccountData removes the joined room`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.clearAccountData()
        assertNull(store.load())
    }

    @Test
    fun `a corrupt stored value reads as not joined`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore(mapOf("joined_chat" to "{not json")))
        assertNull(store.load())
    }

    @Test
    fun `a stored value with only the ids decodes with defaults`() = runTest {
        val backing = FakeKeyValueStore(mapOf("joined_chat" to """{"chatId":7,"groupId":3}"""))
        val joined = KeyValueJoinedChatsStore(backing).load()
        assertEquals(JoinedChat(chatId = 7L, groupId = GroupId(3L)), joined)
    }

    @Test
    fun `the cold start clears the joined room and returns it`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        assertEquals(room(), clearJoinedChatOnColdStart(store))
        assertNull(store.load())
    }

    @Test
    fun `the cold start with no joined room does nothing`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        assertNull(clearJoinedChatOnColdStart(store))
        assertNull(store.load())
    }
}
