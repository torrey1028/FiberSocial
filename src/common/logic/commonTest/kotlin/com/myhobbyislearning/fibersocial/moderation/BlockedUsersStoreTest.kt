package com.myhobbyislearning.fibersocial.moderation

import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyValueBlockedUsersStoreTest {
    @Test
    fun `blockedUsernames is empty before load`() {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `load returns empty when nothing saved`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.load()
        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `block updates blockedUsernames immediately`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("someone"))
        assertEquals(setOf(Username("someone")), store.blockedUsernames.value)
    }

    @Test
    fun `block then load round-trips through persistence`() = runTest {
        val backing = FakeKeyValueStore()
        KeyValueBlockedUsersStore(backing).block(Username("someone"))

        val reloaded = KeyValueBlockedUsersStore(backing)
        reloaded.load()

        assertEquals(setOf(Username("someone")), reloaded.blockedUsernames.value)
    }

    @Test
    fun `unblock removes a username and updates immediately`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("someone"))
        store.block(Username("someone-else"))

        store.unblock(Username("someone"))

        assertEquals(setOf(Username("someone-else")), store.blockedUsernames.value)
    }

    @Test
    fun `unblocking a username that was never blocked is a no-op`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.unblock(Username("nobody"))
        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `unblock removes a stored entry even when the casing differs from how it was blocked`() = runTest {
        // Ravelry usernames are case-preserving but not case-distinct (see isBlocked's
        // doc) — a post's author casing and a later profile fetch's casing can differ
        // for the same account. unblock() must find the stored entry by case-insensitive
        // match rather than delegate to Set's case-sensitive equals/hashCode, or a
        // differently-cased unblock call silently leaves the entry stuck forever.
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("SomeUser"))

        store.unblock(Username("someuser"))

        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `blocking an already-blocked username under different casing does not add a duplicate entry`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("SomeUser"))

        store.block(Username("someuser"))

        assertEquals(setOf(Username("SomeUser")), store.blockedUsernames.value)
    }

    @Test
    fun `corrupt data degrades to empty on load`() = runTest {
        val fake = FakeKeyValueStore()
        fake.putString("blocked_usernames", "not json")
        val store = KeyValueBlockedUsersStore(fake)
        store.load()
        assertEquals(emptySet(), store.blockedUsernames.value)
    }

    @Test
    fun `mutate serializes concurrent block calls across separate store instances`() = runTest {
        // Two screens (e.g. a post's overflow menu and the profile screen) each construct
        // their own KeyValueBlockedUsersStore over the same backing store. A
        // YieldingKeyValueStore forces a real suspension point between the read and the
        // write inside block()/unblock(), so without the companion-object-wide mutex both
        // coroutines would read the pre-mutation set and the second save would silently
        // clobber the first (mirrors KeyValueMutedTopicsStore's own concurrency test).
        val backing = YieldingKeyValueStore(FakeKeyValueStore())
        val storeA = KeyValueBlockedUsersStore(backing)
        val storeB = KeyValueBlockedUsersStore(backing)

        coroutineScope {
            launch { storeA.block(Username("alice")) }
            launch { storeB.block(Username("bob")) }
        }

        val reloaded = KeyValueBlockedUsersStore(backing)
        reloaded.load()
        assertEquals(setOf(Username("alice"), Username("bob")), reloaded.blockedUsernames.value)
    }
}

class BlockedUsersStoreIsBlockedTest {
    @Test
    fun `isBlocked is true for an exact username match`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("someone"))
        assertTrue(store.isBlocked(Username("someone")))
    }

    @Test
    fun `isBlocked compares case-insensitively`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("Someone"))
        assertTrue(store.isBlocked(Username("someone")))
        assertTrue(store.isBlocked(Username("SOMEONE")))
    }

    @Test
    fun `isBlocked is false for a null username`() {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        assertFalse(store.isBlocked(null))
    }

    @Test
    fun `isBlocked is false for someone not on the list`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        store.block(Username("someone"))
        assertFalse(store.isBlocked(Username("someone-else")))
    }
}

class ContainsUsernameTest {
    @Test
    fun `containsUsername is true for an exact match`() {
        assertTrue(setOf(Username("someone")).containsUsername(Username("someone")))
    }

    @Test
    fun `each account has its own list and a logout keeps every list`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueBlockedUsersStore(backing)

        store.selectAccount("Alice")
        store.block(Username("x"))
        store.detachAccount()
        assertEquals(emptySet(), store.blockedUsernames.value)

        // B logs in: A's block is not applied to B.
        store.selectAccount("bob")
        assertEquals(emptySet(), store.blockedUsernames.value)
        store.block(Username("y"))
        store.detachAccount()

        // A logs in again: the block is back, B's block is not.
        store.selectAccount("ALICE")
        assertEquals(setOf(Username("x")), store.blockedUsernames.value)
    }

    @Test
    fun `a rename does not orphan the list when the account is keyed by the user id`() = runTest {
        val store = KeyValueBlockedUsersStore(FakeKeyValueStore())
        val before = RavelryUser(username = Username("OldName"), id = 7L)
        val renamed = RavelryUser(username = Username("NewName"), id = 7L)

        store.selectAccount(before.accountKey)
        store.block(Username("x"))
        store.detachAccount()
        store.selectAccount(renamed.accountKey)

        assertEquals(setOf(Username("x")), store.blockedUsernames.value)
    }

    @Test
    fun `the account key is the id and falls back to the lowercased username`() {
        assertEquals("7", RavelryUser(username = Username("Alice"), id = 7L).accountKey)
        assertEquals("alice", RavelryUser(username = Username("Alice")).accountKey)
    }

    @Test
    fun `load shows the list of the account that was selected last`() = runTest {
        val backing = FakeKeyValueStore()
        KeyValueBlockedUsersStore(backing).run {
            selectAccount("alice")
            block(Username("x"))
        }

        val later = KeyValueBlockedUsersStore(backing)
        later.load()
        assertEquals(setOf(Username("x")), later.blockedUsernames.value)

        later.detachAccount()
        val afterLogout = KeyValueBlockedUsersStore(backing)
        afterLogout.load()
        assertEquals(emptySet(), afterLogout.blockedUsernames.value)
    }

    @Test
    fun `a list from before the update goes to the first account that signs in and to no other`() = runTest {
        val backing = FakeKeyValueStore()
        // The old version stored one list without an account.
        KeyValueBlockedUsersStore(backing).block(Username("old-block"))

        val store = KeyValueBlockedUsersStore(backing)
        store.load()
        assertEquals(setOf(Username("old-block")), store.blockedUsernames.value)

        store.selectAccount("Alice")
        assertEquals(setOf(Username("old-block")), store.blockedUsernames.value)
        store.detachAccount()
        store.selectAccount("bob")
        assertEquals(emptySet(), store.blockedUsernames.value)
        store.detachAccount()
        store.selectAccount("alice")
        assertEquals(setOf(Username("old-block")), store.blockedUsernames.value)
    }

    @Test
    fun `a list from before the update is merged into an account list that already exists`() = runTest {
        val backing = FakeKeyValueStore()
        KeyValueBlockedUsersStore(backing).run {
            selectAccount("alice")
            block(Username("new"))
            detachAccount()
        }
        // An old list appears again (for example a restored backup).
        backing.putString("blocked_usernames", "[\"Old\",\"NEW\"]")

        val store = KeyValueBlockedUsersStore(backing)
        store.selectAccount("alice")

        assertEquals(setOf(Username("new"), Username("Old")), store.blockedUsernames.value)
    }

    @Test
    fun `containsUsername compares case-insensitively`() {
        assertTrue(setOf(Username("Someone")).containsUsername(Username("sOMEONE")))
    }

    @Test
    fun `containsUsername is false for a null username`() {
        assertFalse(setOf(Username("someone")).containsUsername(null))
    }

    @Test
    fun `containsUsername is false for someone not on the list`() {
        assertFalse(setOf(Username("someone")).containsUsername(Username("someone-else")))
    }

    @Test
    fun `containsUsername is false on an empty set`() {
        assertFalse(emptySet<Username>().containsUsername(Username("someone")))
    }
}

/** Wraps a [KeyValueStore], yielding before every call to force real interleaving in tests. */
private class YieldingKeyValueStore(private val delegate: KeyValueStore) : KeyValueStore {
    override suspend fun getString(key: String): String? {
        yield()
        return delegate.getString(key)
    }

    override suspend fun putString(key: String, value: String) {
        yield()
        delegate.putString(key, value)
    }

    override suspend fun remove(key: String) {
        yield()
        delegate.remove(key)
    }
}
