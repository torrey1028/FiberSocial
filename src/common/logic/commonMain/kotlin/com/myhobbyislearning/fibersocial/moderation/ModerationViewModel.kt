package com.myhobbyislearning.fibersocial.moderation

import com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the block, unblock and mute writes that the feed screen used to launch from composition.
 *
 * [scope] must be an app-lifetime scope (the one the other view models of the app use), not a
 * composition scope. Each write also runs under [NonCancellable], so a write that has started
 * finishes even when [scope] is cancelled at that moment. Together they keep a write alive
 * when the user leaves the screen that started it.
 *
 * A store that is null (previews and tests) turns its writes into no-ops.
 */
class ModerationViewModel(
    private val scope: CoroutineScope,
    private val blockedUsersStore: BlockedUsersStore? = null,
    private val mutedTopicsStore: MutedTopicsStore? = null,
) {
    private val _mutedTopicIds = MutableStateFlow<Set<Long>>(emptySet())

    /** The topic ids whose reply notifications are muted, as last loaded or changed here. */
    val mutedTopicIds: StateFlow<Set<Long>> = _mutedTopicIds.asStateFlow()

    /** Blocks [username]. */
    fun block(username: String) {
        val store = blockedUsersStore ?: return
        scope.launch { withContext(NonCancellable) { store.block(username) } }
    }

    /** Unblocks [username]. */
    fun unblock(username: String) {
        val store = blockedUsersStore ?: return
        scope.launch { withContext(NonCancellable) { store.unblock(username) } }
    }

    /** Reads the muted topics from the store into [mutedTopicIds]. */
    suspend fun loadMuted() {
        mutedTopicsStore?.let { _mutedTopicIds.value = it.load() }
    }

    /**
     * Mutes or unmutes [topicId]. [mutedTopicIds] changes at once, then the store is changed.
     * The store call is `mutate`, not `load` then `save`: a background sync can prune the set
     * at the same time, and two separate calls could lose this change or bring back a mute
     * that the sync just removed.
     */
    fun setMuted(topicId: Long, muted: Boolean) {
        val store = mutedTopicsStore ?: return
        _mutedTopicIds.value = if (muted) _mutedTopicIds.value + topicId else _mutedTopicIds.value - topicId
        scope.launch {
            withContext(NonCancellable) {
                store.mutate { current -> if (muted) current + topicId else current - topicId }
            }
        }
    }
}
