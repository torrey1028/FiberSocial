package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class KeyValueTokenStorageTest {
    @Test
    fun `load returns null when nothing saved`() = runTest {
        assertNull(KeyValueTokenStorage(FakeKeyValueStore(), TokenHolder()).load())
    }

    @Test
    fun `save then load round-trips all fields`() = runTest {
        val storage = KeyValueTokenStorage(FakeKeyValueStore(), TokenHolder())
        val token = AuthToken("access-abc", "refresh-xyz", 99999L, "session=abc")
        storage.save(token)
        assertEquals(token, storage.load())
    }

    @Test
    fun `save overwrites previous token`() = runTest {
        val storage = KeyValueTokenStorage(FakeKeyValueStore(), TokenHolder())
        storage.save(AuthToken("old", "old-r", 1L))
        val newer = AuthToken("new", "new-r", 2L)
        storage.save(newer)
        assertEquals(newer, storage.load())
    }

    @Test
    fun `clear removes saved token`() = runTest {
        val storage = KeyValueTokenStorage(FakeKeyValueStore(), TokenHolder())
        storage.save(AuthToken("access", "refresh", 1000L))
        storage.clear()
        assertNull(storage.load())
    }

    @Test
    fun `clear is idempotent`() = runTest {
        val storage = KeyValueTokenStorage(FakeKeyValueStore(), TokenHolder())
        storage.save(AuthToken("access", "refresh", 1000L))
        storage.clear()
        storage.clear()
        assertNull(storage.load())
    }

    @Test
    fun `corrupt data degrades to null`() = runTest {
        val store = FakeKeyValueStore()
        store.putString("token", "not json")
        assertNull(KeyValueTokenStorage(store, TokenHolder()).load())
    }

    /** A store that counts reads and can answer `null` once, like a busy Keystore. */
    private class CountingStore : KeyValueStore {
        private val inner = FakeKeyValueStore()
        var reads = 0
        var busyReads = 0
        var failRemove = false

        override suspend fun getString(key: String): String? {
            reads++
            if (busyReads > 0) {
                busyReads--
                return null
            }
            return inner.getString(key)
        }

        override suspend fun putString(key: String, value: String) = inner.putString(key, value)

        override suspend fun remove(key: String) {
            if (failRemove) error("remove failed")
            inner.remove(key)
        }
    }

    private val token = AuthToken("access", "refresh", 1000L)

    @Test
    fun `a second load does not read the store`() = runTest {
        val store = CountingStore()
        val holder = TokenHolder()
        KeyValueTokenStorage(store, holder).save(token)
        val storage = KeyValueTokenStorage(store, TokenHolder())
        // A new holder starts empty: the first load reads, the next ones do not.
        assertEquals(token, storage.load())
        assertEquals(token, storage.load())
        assertEquals(token, storage.load())
        assertEquals(1, store.reads)
    }

    @Test
    fun `a null read is not cached so the next load reads the store again`() = runTest {
        val store = CountingStore()
        KeyValueTokenStorage(store, TokenHolder()).save(token)
        val storage = KeyValueTokenStorage(store, TokenHolder())
        store.busyReads = 1
        assertNull(storage.load())
        assertEquals(token, storage.load())
        assertEquals(2, store.reads)
    }

    @Test
    fun `a missing token is read again on every load`() = runTest {
        val store = CountingStore()
        val storage = KeyValueTokenStorage(store, TokenHolder())
        assertNull(storage.load())
        assertNull(storage.load())
        assertEquals(2, store.reads)
    }

    @Test
    fun `save refills the holder so the next load needs no store read`() = runTest {
        val store = CountingStore()
        val storage = KeyValueTokenStorage(store, TokenHolder())
        storage.save(token)
        assertEquals(token, storage.load())
        assertEquals(0, store.reads)
    }

    @Test
    fun `clear empties the holder for every storage object`() = runTest {
        val store = CountingStore()
        val holder = TokenHolder()
        val a = KeyValueTokenStorage(store, holder)
        val b = KeyValueTokenStorage(store, holder)
        a.save(token)
        assertEquals(token, b.load())
        a.clear()
        assertNull(b.load())
    }

    @Test
    fun `a token refreshed through one storage object is seen by another`() = runTest {
        val store = CountingStore()
        val holder = TokenHolder()
        val a = KeyValueTokenStorage(store, holder)
        val b = KeyValueTokenStorage(store, holder)
        a.save(token)
        assertEquals(token, b.load())
        val refreshed = AuthToken("access2", "refresh2", 2000L)
        a.save(refreshed)
        assertEquals(refreshed, b.load())
        assertEquals(0, store.reads)
    }

    @Test
    fun `a new login replaces the previous account token for every storage object`() = runTest {
        val store = CountingStore()
        val holder = TokenHolder()
        val a = KeyValueTokenStorage(store, holder)
        val b = KeyValueTokenStorage(store, holder)
        a.save(token)
        b.clear()
        assertNull(a.load())
        val other = AuthToken("other", "other-r", 3000L)
        b.save(other)
        assertEquals(other, a.load())
    }

    @Test
    fun `clear empties the holder even when the store removal fails`() = runTest {
        val store = CountingStore()
        val storage = KeyValueTokenStorage(store, TokenHolder())
        storage.save(token)
        store.failRemove = true
        assertFailsWith<IllegalStateException> { storage.clear() }
        // The holder is empty, so this load must read the store, which still holds the token.
        assertEquals(token, storage.load())
        assertEquals(1, store.reads)
    }

    @Test
    fun `a read that finishes after a save cannot put the old token back`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val reading = CompletableDeferred<Unit>()
        val inner = FakeKeyValueStore()
        val oldToken = AuthToken("old", "old-r", 1L)
        KeyValueTokenStorage(inner, TokenHolder()).save(oldToken)
        val slow = object : KeyValueStore {
            override suspend fun getString(key: String): String? {
                val value = inner.getString(key)
                reading.complete(Unit)
                gate.await()
                return value
            }

            override suspend fun putString(key: String, value: String) = inner.putString(key, value)

            override suspend fun remove(key: String) = inner.remove(key)
        }
        val storage = KeyValueTokenStorage(slow, TokenHolder())
        val load = async(start = CoroutineStart.UNDISPATCHED) { storage.load() }
        reading.await()
        val newer = AuthToken("new", "new-r", 2L)
        val save = async(start = CoroutineStart.UNDISPATCHED) { storage.save(newer) }
        gate.complete(Unit)
        load.await()
        save.await()
        assertEquals(newer, storage.load())
    }

    @Test
    fun `a read that finishes after a clear cannot put the old token back`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val reading = CompletableDeferred<Unit>()
        val inner = FakeKeyValueStore()
        KeyValueTokenStorage(inner, TokenHolder()).save(token)
        val slow = object : KeyValueStore {
            override suspend fun getString(key: String): String? {
                val value = inner.getString(key)
                reading.complete(Unit)
                gate.await()
                return value
            }

            override suspend fun putString(key: String, value: String) = inner.putString(key, value)

            override suspend fun remove(key: String) = inner.remove(key)
        }
        val storage = KeyValueTokenStorage(slow, TokenHolder())
        val load = async(start = CoroutineStart.UNDISPATCHED) { storage.load() }
        reading.await()
        val clear = async(start = CoroutineStart.UNDISPATCHED) { storage.clear() }
        gate.complete(Unit)
        load.await()
        clear.await()
        assertNull(storage.load())
    }

    @Test
    fun `a failed save keeps the held token`() = runTest {
        val failing = object : KeyValueStore {
            var fail = false
            private val inner = FakeKeyValueStore()
            override suspend fun getString(key: String) = inner.getString(key)
            override suspend fun putString(key: String, value: String) {
                if (fail) error("write failed")
                inner.putString(key, value)
            }
            override suspend fun remove(key: String) = inner.remove(key)
        }
        val storage = KeyValueTokenStorage(failing, TokenHolder())
        storage.save(token)
        failing.fail = true
        assertFailsWith<IllegalStateException> { storage.save(AuthToken("x", "y", 1L)) }
        assertEquals(token, storage.load())
    }

    @Test
    fun `reset empties the holder without touching the store`() = runTest {
        val store = CountingStore()
        val holder = TokenHolder()
        val storage = KeyValueTokenStorage(store, holder)
        storage.save(token)
        holder.reset()
        assertEquals(token, storage.load())
        assertEquals(1, store.reads)
    }
}
