package com.myhobbyislearning.fibersocial.moderation

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.sameUsername
import com.myhobbyislearning.fibersocial.auth.AccountScopedStore
import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.storage.JsonKeyValueEntry
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Local blocked-users list (issue #410 — Apple Guideline 1.2's "block abusive users"
 * mechanism). Ravelry has no block/mute API of its own (confirmed during the direct-
 * messages epic, #365), so this is entirely client-side: a set of Ravelry usernames whose
 * content this app hides everywhere it renders — feed cards, topic replies, and
 * conversations.
 *
 * Unlike the plain load/save stores elsewhere in this module (e.g.
 * [com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore]), this store exposes a
 * reactive [blockedUsernames] that updates the instant [block]/[unblock] is called. Apple's
 * requirement is that a blocked user's content disappear *instantly*, not on the next
 * screen refresh or app restart, so every surface that renders user content collects this
 * flow directly rather than reading a one-shot snapshot — see `filterBlocked` in
 * `FeedScreen.kt` and the post-list filtering in `TopicDetailScreen.kt`.
 *
 * A single instance must be shared across the whole authenticated app tree (the same
 * convention `MutedTopicsStore`/`NotificationSettingsStore` already follow — constructed
 * once via `remember` in `MainActivity`/`MainViewController` and threaded down through
 * `FeedScreen`) for that reactivity to reach every screen; a fresh instance per call site
 * would each hold its own, independently-loaded copy of [blockedUsernames].
 *
 * The list belongs to the account: see [selectAccount]. A logout keeps every list on disk
 * (it is the only copy) and only empties what is in memory.
 */
interface BlockedUsersStore {
    /**
     * The currently blocked usernames. Empty until [load] completes — callers must call
     * [load] once, early (mirroring how `ThemeSettingsStore` callers call `load()` before
     * anything depends on the result), typically right after constructing the store.
     */
    val blockedUsernames: StateFlow<Set<Username>>

    /**
     * Loads the persisted set of the account that was selected last into [blockedUsernames].
     * Safe to call more than once. Before the first [selectAccount] after an update, this
     * shows the old list that no account owns yet.
     */
    suspend fun load()

    /**
     * Makes [accountKey] the account whose list is shown and changed, and loads its list into
     * [blockedUsernames]. Ravelry has no block API: the list exists only on this device, so
     * every account keeps its own list on disk, also while another account is logged in. The
     * key is `RavelryUser.accountKey`, the user id, so a rename does not orphan the list.
     * The caller must select the account before it shows any content, or the content shows
     * once without the filter (so `FeedViewModel` calls this before it publishes the feed).
     *
     * A list from before the lists were per account is given once to the first account that
     * is selected. The default does nothing, for stores with only one list.
     */
    suspend fun selectAccount(accountKey: String) {}

    /** Adds [username] to the blocked set: updates [blockedUsernames] immediately, then persists. */
    suspend fun block(username: Username)

    /** Removes [username] from the blocked set: updates [blockedUsernames] immediately, then persists. */
    suspend fun unblock(username: Username)
}

/**
 * True if this set of blocked usernames contains [username]. Compared case-insensitively —
 * Ravelry usernames are case-preserving but not case-distinct (the same convention
 * `MessageThreads.kt` documents for sender/recipient identity). `null` (e.g. a post whose
 * author Ravelry omitted) is never contained. The single shared implementation of the
 * blocked-username check — every surface that filters blocked content (feed cards, topic
 * replies, project comments, messages) goes through this, not its own `any { equals }`.
 */
fun Set<Username>.containsUsername(username: Username?): Boolean =
    username != null && any { sameUsername(it, username) }

/**
 * True if [username] is currently blocked, per this store's latest known state. See
 * [containsUsername] for the comparison rules.
 */
fun BlockedUsersStore.isBlocked(username: Username?): Boolean =
    blockedUsernames.value.containsUsername(username)

/** [BlockedUsersStore] backed by a [KeyValueStore]. */
class KeyValueBlockedUsersStore(private val store: KeyValueStore) : BlockedUsersStore, AccountScopedStore {
    private val _blockedUsernames = MutableStateFlow<Set<Username>>(emptySet())
    override val blockedUsernames: StateFlow<Set<Username>> = _blockedUsernames.asStateFlow()

    // The key of the account selected last, as stored on disk (`RavelryUser.accountKey`),
    // so a store built later (the sync, the next launch) shows the same list. Cleared by
    // [detachAccount] on logout.
    private val activeAccountEntry = JsonKeyValueEntry(store, ACTIVE_ACCOUNT_KEY, String.serializer())

    // The list from before the lists were per account. Given to the first account that
    // is selected, then removed.
    private val legacyEntry = JsonKeyValueEntry(store, LEGACY_KEY, SetSerializer(Username.serializer()))

    private fun accountEntry(account: String) =
        JsonKeyValueEntry(store, ACCOUNT_KEY_PREFIX + account, SetSerializer(Username.serializer()))

    // The list that block/unblock change: that of the selected account, or the old list
    // while no account is selected yet.
    private suspend fun currentEntry() =
        activeAccountEntry.load()?.let { accountEntry(it) } ?: legacyEntry

    override suspend fun load() {
        mutex.withLock {
            _blockedUsernames.value = currentEntry().load() ?: emptySet()
        }
    }

    /** Call it through [AccountSelection.selectIf]: a direct call is not refused after a sign-out. */
    override suspend fun selectAccount(accountKey: String) {
        val account = accountKey.lowercase()
        mutex.withLock {
            val entry = accountEntry(account)
            val legacy = legacyEntry.load()
            val own = entry.load() ?: emptySet()
            val merged = if (legacy == null) own else own + legacy.filterNot { own.containsUsername(it) }
            if (legacy != null) {
                // Written before the old list is removed: a crash in between loses nothing.
                entry.save(merged)
                legacyEntry.clear()
            }
            activeAccountEntry.save(account)
            _blockedUsernames.value = merged
        }
    }

    // Logout: nothing may show the list of this account to the next one, but the list stays
    // on disk, because Ravelry has no copy of it.
    override suspend fun detachAccount() {
        AccountSelection.endSession {
            mutex.withLock {
                _blockedUsernames.value = emptySet()
                activeAccountEntry.clear()
            }
        }
    }

    override suspend fun eraseActiveAccount() {
        AccountSelection.endSession {
            mutex.withLock {
                activeAccountEntry.load()?.let { accountEntry(it).clear() }
                _blockedUsernames.value = emptySet()
            }
        }
    }

    // Ravelry usernames are case-preserving but not case-distinct (see isBlocked's doc):
    // the casing a post's author renders with can differ from the casing a later profile
    // fetch echoes back for the same account. Set's default equals()/hashCode() is
    // case-sensitive, so block/unblock must compare case-insensitively themselves rather
    // than delegate to plain Set +/-, or unblock() from a differently-cased call site
    // would silently no-op instead of removing the stored entry.
    override suspend fun block(username: Username) = mutate { current ->
        if (current.containsUsername(username)) current else current + username
    }

    override suspend fun unblock(username: Username) = mutate { current ->
        current.filterNot { sameUsername(it, username) }.toSet()
    }

    // Process-wide (not per-instance), mirroring KeyValueMutedTopicsStore.mutate's
    // reasoning: guards the load-modify-save sequence against two rapid block/unblock taps
    // (or a concurrent load()) racing each other and silently losing one. Re-reads from
    // the backing store rather than transforming this instance's in-memory
    // _blockedUsernames — the app only ever shares ONE instance in practice (see the class
    // KDoc), but a stale in-memory read would silently lose a concurrent instance's write
    // even though the mutex correctly serializes the two calls in time, since "serialized"
    // isn't "merged" when each side transforms its own stale snapshot.
    private suspend fun mutate(transform: (Set<Username>) -> Set<Username>) {
        mutex.withLock {
            val entry = currentEntry()
            val current = entry.load() ?: emptySet()
            val updated = transform(current)
            // Published before the persistence write completes, so every collector
            // (feed, topic detail, messages, the blocked-users list) reacts to this call
            // directly rather than waiting on a disk round-trip — the "instant" half of
            // Apple's requirement.
            _blockedUsernames.value = updated
            if (updated != current) entry.save(updated)
        }
    }

    private companion object {
        /** The key of the list from before the lists were per account. */
        const val LEGACY_KEY = "blocked_usernames"
        const val ACCOUNT_KEY_PREFIX = "blocked_usernames:"
        const val ACTIVE_ACCOUNT_KEY = "blocked_active_account"
        val mutex = Mutex()
    }
}
