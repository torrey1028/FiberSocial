package com.myhobbyislearning.fibersocial.storage

import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.feed.LastDestination
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class AccountDataStoresTest {

    @Test
    fun `clearing the blocked users empties the flow and the stored value`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueBlockedUsersStore(backing)
        store.block("someone")

        store.clearAccountData()

        assertEquals(emptySet(), store.blockedUsernames.value)
        val reloaded = KeyValueBlockedUsersStore(backing).also { it.load() }
        assertEquals(emptySet(), reloaded.blockedUsernames.value)
    }

    @Test
    fun `clearing the last destination removes the stored value`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueLastDestinationStore(backing)
        store.save(LastDestination.Messages)

        store.clearAccountData()

        assertNull(store.load())
    }
}
