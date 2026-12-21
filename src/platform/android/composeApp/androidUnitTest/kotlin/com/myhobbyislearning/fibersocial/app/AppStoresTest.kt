package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class AppStoresTest {

    private class MemoryStore : KeyValueStore {
        val values = mutableMapOf<String, String>()
        override suspend fun getString(key: String) = values[key]
        override suspend fun putString(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) { values.remove(key) }
    }

    /** A store whose first write waits for [gate]: the account select is then stopped half way. */
    private class GatedStore(private val gate: CompletableDeferred<Unit>, private val reached: CompletableDeferred<Unit>) : KeyValueStore {
        val inner = MemoryStore()
        override suspend fun getString(key: String) = inner.getString(key)
        override suspend fun putString(key: String, value: String) {
            reached.complete(Unit)
            gate.await()
            inner.putString(key, value)
        }
        override suspend fun remove(key: String) = inner.remove(key)
    }

    @Test
    fun `a sign out while the account select is running leaves no account selected in any store`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val reached = CompletableDeferred<Unit>()
            val files = mutableMapOf<String, KeyValueStore>()
            val accountMeta = GatedStore(gate, reached)
            val stores = AppStores { name ->
                if (name == StoreNames.ACCOUNT_SETTINGS) accountMeta else files.getOrPut(name) { MemoryStore() }
            }
            val blockedFile = files.getValue(StoreNames.BLOCKED_USERS) as MemoryStore

            // The first feed load selects the account and stops inside the account settings.
            val select = launch { stores.selectAccount("alice", AccountSelection.generation) }
            reached.await()
            // The sign-out resets the stores in the order of the session reset.
            val reset = launch { stores.accountScopedStores().forEach { it.detachAccount() } }
            gate.complete(Unit)
            select.join()
            reset.join()

            assertNull(stores.accountSettings.active())
            assertNull(stores.accountSettings.selected.value)
            assertNull(blockedFile.values["blocked_active_account"])
            assertEquals(emptySet(), stores.blockedUsers.blockedUsernames.value)
        }

    @Test
    fun `an account select that started before a sign out is refused after it`() = runTest {
        val files = mutableMapOf<String, KeyValueStore>()
        val stores = AppStores { name -> files.getOrPut(name) { MemoryStore() } }
        val blockedFile = files.getOrPut(StoreNames.BLOCKED_USERS) { MemoryStore() } as MemoryStore

        // The caller read the generation, then waited for Ravelry to name the user (a slow request).
        val generation = AccountSelection.generation
        stores.accountScopedStores().forEach { it.detachAccount() }
        val selected = stores.selectAccount("alice", generation)

        assertFalse(selected)
        assertNull(stores.accountSettings.active())
        assertNull(blockedFile.values["blocked_active_account"])
        // A select that starts after the sign-out is a new login and goes through.
        assertTrue(stores.selectAccount("bob", AccountSelection.generation))
        assertEquals("bob", stores.accountSettings.active())
    }
}
