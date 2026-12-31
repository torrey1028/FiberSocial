package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/** A [FakeKeyValueStore] that counts its writes. */
private class CountingStore(private val inner: FakeKeyValueStore = FakeKeyValueStore()) :
    KeyValueStore by inner {
    var writes = 0
        private set

    override suspend fun putString(key: String, value: String) {
        writes++
        inner.putString(key, value)
    }
}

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
    fun `joining the same room again replaces nothing and keeps its state`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        store.recordLineId(10L, 55L)

        val again = room(name = "Renamed").copy(
            joinedAtMs = 5L,
            lastActivityMs = (T0 + 1.hours).toEpochMilliseconds(),
        )
        assertNull(store.join(again))

        val joined = store.load()
        assertEquals("1800000100:2", joined?.lastFrameId)
        assertEquals(55L, joined?.lastLineId)
        assertEquals(T0.toEpochMilliseconds(), joined?.joinedAtMs)
        assertEquals("Renamed", joined?.groupName)
        assertEquals(T0 + 1.hours, joined?.lastActivity)
    }

    @Test
    fun `joining the same room again never moves the last activity back`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room().copy(lastActivityMs = (T0 + 2.hours).toEpochMilliseconds()))
        store.join(room())
        assertEquals(T0 + 2.hours, store.load()?.lastActivity)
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
    fun `an older frame id leaves the newer one`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        store.recordFrameId(10L, "1800000050:9")
        assertEquals("1800000100:2", store.load()?.lastFrameId)
        store.recordFrameId(10L, "1800000100:1")
        assertEquals("1800000100:2", store.load()?.lastFrameId)
        store.recordFrameId(10L, "1800000100:2")
        assertEquals("1800000100:2", store.load()?.lastFrameId)
    }

    @Test
    fun `a newer frame id replaces the stored one`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        store.recordFrameId(10L, "1800000100:3")
        assertEquals("1800000100:3", store.load()?.lastFrameId)
        store.recordFrameId(10L, "1800000101:0")
        assertEquals("1800000101:0", store.load()?.lastFrameId)
    }

    @Test
    fun `frame ids compare as numbers not as text`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:9")
        store.recordFrameId(10L, "1800000100:10")
        assertEquals("1800000100:10", store.load()?.lastFrameId)
        store.recordFrameId(10L, "999999999:5")
        assertEquals("1800000100:10", store.load()?.lastFrameId)
    }

    @Test
    fun `a newer line id replaces and a smaller one never does`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        assertNull(store.load()?.lastLineId)
        store.recordLineId(10L, 50L)
        assertEquals(50L, store.load()?.lastLineId)
        store.recordLineId(10L, 49L)
        store.recordLineId(10L, 50L)
        assertEquals(50L, store.load()?.lastLineId)
        store.recordLineId(10L, 51L)
        assertEquals(51L, store.load()?.lastLineId)
    }

    @Test
    fun `the seen activity keeps the largest value`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        assertNull(store.load()?.lastSeenActivityMs)
        store.recordSeenActivity(10L, 500L)
        assertEquals(500L, store.load()?.lastSeenActivityMs)
        store.recordSeenActivity(10L, 400L)
        assertEquals(500L, store.load()?.lastSeenActivityMs)
        store.recordSeenActivity(10L, 500L)
        assertEquals(500L, store.load()?.lastSeenActivityMs)
        store.recordSeenActivity(10L, 600L)
        assertEquals(600L, store.load()?.lastSeenActivityMs)
    }

    @Test
    fun `the seen activity of another room or with no room is ignored and a rejoin keeps it`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueJoinedChatsStore(backing)
        store.recordSeenActivity(10L, 5L)
        assertTrue(backing.keysOrEmpty().isEmpty())
        store.join(room(chatId = 10L))
        store.recordSeenActivity(99L, 5L)
        assertNull(store.load()?.lastSeenActivityMs)
        store.recordSeenActivity(10L, 7L)
        assertNull(store.join(room(chatId = 10L)))
        assertEquals(7L, store.load()?.lastSeenActivityMs)
    }

    @Test
    fun `a line id is independent of the frame id`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        store.recordLineId(10L, 7L)
        val joined = store.load()
        assertEquals("1800000100:2", joined?.lastFrameId)
        assertEquals(7L, joined?.lastLineId)
    }

    @Test
    fun `a line id of another room or with no room is ignored`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueJoinedChatsStore(backing)
        store.recordLineId(10L, 5L)
        assertTrue(backing.keysOrEmpty().isEmpty())
        store.join(room(chatId = 10L))
        store.recordLineId(99L, 5L)
        assertEquals(room(chatId = 10L), store.load())
    }

    @Test
    fun `a malformed frame id is ignored`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        for (bad in listOf("", "abc", "1800000200", "1800000200:x", "x:1", "1:2:3", ":")) {
            store.recordFrameId(10L, bad)
        }
        assertEquals("1800000100:2", store.load()?.lastFrameId)
    }

    @Test
    fun `a malformed frame id is not stored when none was seen`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        store.recordFrameId(10L, "nonsense")
        assertNull(store.load()?.lastFrameId)
    }

    @Test
    fun `a frame id replaces a stored one that does not parse`() = runTest {
        val backing = FakeKeyValueStore(
            mapOf("joined_chat" to """{"chatId":10,"groupId":1,"lastFrameId":"junk"}"""),
        )
        val store = KeyValueJoinedChatsStore(backing)
        store.recordFrameId(10L, "1800000100:2")
        assertEquals("1800000100:2", store.load()?.lastFrameId)
    }

    @Test
    fun `recording a value that changes nothing does not write`() = runTest {
        val backing = CountingStore()
        val store = KeyValueJoinedChatsStore(backing)
        store.join(room())
        store.recordFrameId(10L, "1800000100:2")
        store.recordActivity(10L, T0 + 1.hours)
        store.recordLineId(10L, 5L)
        val writes = backing.writes

        store.recordFrameId(10L, "1800000100:2")
        store.recordActivity(10L, T0 + 1.hours)
        store.recordLineId(10L, 5L)
        store.recordLineId(10L, 4L)
        assertEquals(writes, backing.writes)

        store.recordFrameId(10L, "1800000100:3")
        assertEquals(writes + 1, backing.writes)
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
        assertNull(joined?.lastLineId)
    }

    @Test
    fun `the cold start clears the joined room and returns it`() = runTest {
        val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
        store.join(room())
        assertEquals(room(), clearJoinedChatOnColdStart(store))
        assertNull(store.load())
    }

    @Test
    fun `the cold start with no active account does nothing`() = runTest {
        val stores = mutableMapOf<String, FakeKeyValueStore>()
        val accounts = AccountSettings { name -> stores.getOrPut(name) { FakeKeyValueStore() } }
        val store = KeyValueJoinedChatsStore(accounts.keyed(StoreNames.NOTIFICATION_STATE))
        accounts.select("alice")
        store.join(room())

        accounts.detachAccount()
        assertNull(clearJoinedChatOnColdStart(store))

        accounts.select("alice")
        assertEquals(room(), store.load())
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
