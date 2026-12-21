package com.myhobbyislearning.fibersocial.storage

import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.feed.LastDestination
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class AccountDataStoresTest {

    @Test
    fun `clearing the last destination removes the stored value`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueLastDestinationStore(backing)
        store.save(LastDestination.Messages)

        store.clearAccountData()

        assertNull(store.load())
    }
}
