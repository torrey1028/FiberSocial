package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class KeyValueGroupStoresTest {

    @Test
    fun `last-viewed load returns null before anything is saved`() = runTest {
        // Distinct from "saved an empty map": null tells resolveGroupDots that every group
        // is unseen and should seed silently.
        assertNull(KeyValueGroupLastViewedStore(FakeKeyValueStore()).load())
    }

    @Test
    fun `last-viewed round-trips and a later save replaces the map`() = runTest {
        val s = KeyValueGroupLastViewedStore(FakeKeyValueStore())
        s.save(mapOf(1L to 100L, 99L to 100L).mapKeys { GroupId(it.key) })
        assertEquals(mapOf(GroupId(1L) to 100L, GroupId(99L) to 100L), s.load())
        // Pruning a departed group must shrink what is stored, not merge into it.
        s.save(mapOf(1L to 200L).mapKeys { GroupId(it.key) })
        assertEquals(mapOf(GroupId(1L) to 200L), s.load())
    }

    @Test
    fun `last-viewed corrupt or wrong-shape json decodes to null`() = runTest {
        val store = FakeKeyValueStore()
        store.putString("last_viewed", "{not json")
        assertNull(KeyValueGroupLastViewedStore(store).load())
        store.putString("last_viewed", "[1,2,3]")
        assertNull(KeyValueGroupLastViewedStore(store).load())
    }

    @Test
    fun `order round-trips and clearAccountData removes it`() = runTest {
        val s = KeyValueGroupOrderStore(FakeKeyValueStore())
        s.save(listOf(3L, 1L, 2L).map(::GroupId))
        assertEquals(listOf(GroupId(3L), GroupId(1L), GroupId(2L)), s.load())
        s.clearAccountData()
        assertNull(s.load())
    }

    @Test
    fun `order corrupt json decodes to null`() = runTest {
        val store = FakeKeyValueStore()
        store.putString("order", "{not json")
        assertNull(KeyValueGroupOrderStore(store).load())
    }
}
