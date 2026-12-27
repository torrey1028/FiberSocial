package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.storage.KeyValueStore

/**
 * The saved filter-and-sort choices of a screen (issue #779). A choice is stored as the id of
 * its option, never its label, so a change of wording does not lose it. The screen decides
 * what an id means: an id that names no option counts as the default there.
 *
 * Choices belong to the signed-in account (the store is opened through `AccountSettings`).
 * [screen] and [choice] are stable names that the screen owns, for example `feed` and `show`.
 */
interface ViewStateStore {
    /** The saved option id of [choice] on [screen], or `null` when none was saved. */
    suspend fun load(screen: String, choice: String): String?

    suspend fun save(screen: String, choice: String, optionId: String)
}

/**
 * [KeyValueStore]-backed [ViewStateStore]. The stored key is `<screen>.<choice>`.
 *
 * Each key a screen saves must be in [KNOWN_KEYS], or a sign-out and erase leaves it behind.
 * [save] rejects a pair that is not in the list, so a missing entry fails at once in a test.
 */
class KeyValueViewStateStore(private val store: KeyValueStore) : ViewStateStore, AccountDataStore {
    override suspend fun load(screen: String, choice: String): String? = store.getString(key(screen, choice))

    override suspend fun save(screen: String, choice: String, optionId: String) {
        val key = key(screen, choice)
        require(key in KNOWN_KEYS) { "Add $key to KNOWN_KEYS, so a sign-out and erase removes it." }
        store.putString(key, optionId)
    }

    override suspend fun clearAccountData() {
        // The keys are not listed here: the list of screens grows with each screen. Keep the
        // set of used keys in one place, so a sign-out and erase removes every one.
        KNOWN_KEYS.forEach { store.remove(it) }
    }

    private fun key(screen: String, choice: String) = "$screen.$choice"

    companion object {
        /** The feed's "Show" choice: all topics, or unread only. Shared by every group. */
        const val FEED_SCREEN = "feed"
        const val SHOW_CHOICE = "show"

        internal val KNOWN_KEYS = listOf("$FEED_SCREEN.$SHOW_CHOICE")
    }
}
