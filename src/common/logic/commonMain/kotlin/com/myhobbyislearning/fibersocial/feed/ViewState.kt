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

    /** Forgets the saved option id of [choice] on [screen]. A choice never saved stays unsaved. */
    suspend fun remove(screen: String, choice: String)
}

/** My Posts' Show choice that lists unread topics only (any other id means all posts). */
const val MY_POSTS_SHOW_UNREAD = "unread"

/** The My Posts Group choice that names no group: the posts of every group. */
const val MY_POSTS_ALL_GROUPS = "all"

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

    override suspend fun remove(screen: String, choice: String) {
        val key = key(screen, choice)
        require(key in KNOWN_KEYS) { "Add $key to KNOWN_KEYS, so a sign-out and erase removes it." }
        store.remove(key)
    }

    override suspend fun clearAccountData() {
        // Keep the set of used keys in one place, so a sign-out and erase removes every one.
        KNOWN_KEYS.forEach { store.remove(it) }
    }

    private fun key(screen: String, choice: String) = "$screen.$choice"

    companion object {
        /**
         * The group feed's "Show" choice (all topics, unread, or started by me) and its "Sort"
         * choice (newest activity, newest started, oldest started). Each is shared by every group.
         */
        const val FEED_SCREEN = "feed"
        const val SHOW_CHOICE = "show"

        /**
         * My Posts' "Sort" choice (last activity or original post date), "Show" choice (all posts or
         * unread only) and "Group" choice (the forum id of one group). Separate from the feed's.
         */
        const val MY_POSTS_SCREEN = "myposts"
        const val SORT_CHOICE = "sort"
        const val GROUP_CHOICE = "group"

        /** Messages' "Show" choice: all messages, or unread only. Search text is not saved. */
        const val MESSAGES_SCREEN = "messages"

        /** The drawer's "Sort" choice (a [DrawerSort.id]) and "Show" choice (all groups, or unread only). */
        const val DRAWER_SCREEN = "drawer"

        private val KNOWN_KEYS = listOf(
            "$DRAWER_SCREEN.$SORT_CHOICE",
            "$DRAWER_SCREEN.$SHOW_CHOICE",
            "$FEED_SCREEN.$SHOW_CHOICE",
            "$FEED_SCREEN.$SORT_CHOICE",
            "$MESSAGES_SCREEN.$SHOW_CHOICE",
            "$MY_POSTS_SCREEN.$SORT_CHOICE",
            "$MY_POSTS_SCREEN.$SHOW_CHOICE",
            "$MY_POSTS_SCREEN.$GROUP_CHOICE",
        )
    }
}
