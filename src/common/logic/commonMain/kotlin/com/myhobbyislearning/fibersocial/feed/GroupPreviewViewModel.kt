package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the group preview is showing. */
sealed class GroupPreviewState {
    /** No group is being previewed. */
    object Hidden : GroupPreviewState()

    /** [group]'s topics are loading. */
    data class Loading(val group: Group) : GroupPreviewState()

    /**
     * [group]'s topics are on screen.
     *
     * @property page Highest page loaded.
     * @property hasMore Whether another page exists.
     * @property loadingMore Whether that next page is in flight.
     */
    data class Loaded(
        val group: Group,
        val items: List<FeedItem>,
        val page: Int,
        val hasMore: Boolean,
        val loadingMore: Boolean = false,
    ) : GroupPreviewState()

    /** Loading [group] failed; [message] is safe to show. */
    data class Error(val group: Group, val message: String) : GroupPreviewState()
}

/**
 * Reads a group the user has **not** joined — opened from a group-search result so a
 * group can be looked at before committing to it (issue #232).
 *
 * Deliberately separate from [FeedViewModel] rather than routing a non-member group
 * through `selectGroup`. The feed is membership-shaped: `fetchFeed` re-reads the user's
 * groups and resolves the selected one against that list, so a non-member group would
 * disappear on the next refresh; `selectGroup` also marks the group viewed and persists it
 * as the relaunch destination, neither of which is true of a group being browsed. Topic
 * fetching itself is shared — this calls the same [FeedRepository.getFeedItemsPage] the
 * feed uses, so a previewed group renders exactly like a joined one.
 *
 * Threading: [open], [retry], [close], [loadMore] and [resetSession] must run on one
 * thread, the caller's (Main in production). Only the late results of a load, which can
 * resume on another thread, go through the compare-and-set in [land]. A result from an
 * earlier preview is dropped. One case stays possible and is harmless: if the same group
 * is closed and reopened between the check and the write, the state compares equal by
 * data-class equality, so the old page 1 of that group can land on the new preview.
 */
class GroupPreviewViewModel(
    private val repository: FeedRepository,
    private val scope: CoroutineScope,
    private val sessionExpirySignal: SessionExpirySignal = SessionExpirySignal(),
) : SessionScoped {
    private val _state = MutableStateFlow<GroupPreviewState>(GroupPreviewState.Hidden)

    /** Observable preview state. */
    val state: StateFlow<GroupPreviewState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * Identifies the current preview. Bumped by every [open], [retry] and [close], so a
     * load or page fetch started for an earlier preview can tell it is stale. The bump comes
     * before the state write: a late result then fails either the generation check or the
     * compare-and-set in [land].
     */
    @Volatile
    private var generation = 0

    /** Opens [group] and loads its first page of topics. */
    fun open(group: Group) {
        val gen = ++generation
        val expiryToken = sessionExpirySignal.token()
        _state.value = GroupPreviewState.Loading(group)
        scope.launch { load(group, page = 1, gen, expiryToken) }
    }

    /** Retries the first page after an error. */
    fun retry() {
        val group = when (val s = _state.value) {
            is GroupPreviewState.Error -> s.group
            is GroupPreviewState.Loading -> s.group
            is GroupPreviewState.Loaded -> s.group
            GroupPreviewState.Hidden -> return
        }
        val gen = ++generation
        val expiryToken = sessionExpirySignal.token()
        _state.value = GroupPreviewState.Loading(group)
        scope.launch { load(group, page = 1, gen, expiryToken) }
    }

    /**
     * Applies [transform] to the state only if preview [gen] is still current.
     *
     * [MutableStateFlow.update] is a compare-and-set. A [close] on another thread cannot
     * slip between the check and the write. A plain `if` and `_state.value = x` could let a
     * late result overwrite `Hidden`.
     */
    private fun land(gen: Int, transform: (GroupPreviewState) -> GroupPreviewState) {
        _state.update { if (gen == generation) transform(it) else it }
    }

    private suspend fun load(group: Group, page: Int, gen: Int, expiryToken: SessionExpirySignal.Token) {
        try {
            val result = repository.getFeedItemsPage(group, page)
            // Dropped if the user closed the preview (or opened another group) while this
            // was in flight — landing it would reopen a screen they already left.
            land(gen) {
                if (it is GroupPreviewState.Loading && it.group.id == group.id) {
                    GroupPreviewState.Loaded(
                        group = group,
                        items = result.items,
                        page = page,
                        hasMore = result.hasMore,
                    )
                } else {
                    it
                }
            }
        } catch (e: SessionExpiredException) {
            if (gen == generation) sessionExpirySignal.signal(expiryToken)
            // Leave Loading behind: nothing else will ever resolve it. Retry works after sign-in.
            land(gen) {
                if (it is GroupPreviewState.Loading && it.group.id == group.id) {
                    GroupPreviewState.Error(group, "Your session expired. Sign in again, then retry.")
                } else {
                    it
                }
            }
        } catch (e: CancellationException) {
            // Same rethrow-before-generic-catch the sibling GroupSearchViewModel and
            // FeedViewModel use: CancellationException is an Exception, so the catch below
            // would render a scope teardown as a load failure, and swallowing it breaks
            // structured concurrency for the enclosing scope.
            throw e
        } catch (e: Exception) {
            AppLog.error("group preview failed", e)
            // Same guard as success: a closed or replaced preview must not reopen as an error.
            land(gen) {
                if (it is GroupPreviewState.Loading && it.group.id == group.id) {
                    GroupPreviewState.Error(
                        group,
                        "Couldn't load ${group.name}. Check your connection and try again.",
                    )
                } else {
                    it
                }
            }
        }
    }

    /** Appends the next page. Ignored unless there is one and none is already loading. */
    fun loadMore() {
        val loaded = _state.value as? GroupPreviewState.Loaded ?: return
        if (!loaded.hasMore || loaded.loadingMore) return
        val gen = generation
        var started = false
        _state.update {
            started = gen == generation && it === loaded
            if (started) {
                loaded.copy(loadingMore = true)
            } else {
                it
            }
        }
        if (!started) return
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                val next = repository.getFeedItemsPage(loaded.group, loaded.page + 1)
                // Re-read: the user may have closed the preview or opened a different
                // group while this was in flight, and appending then would splice one
                // group's topics onto another's.
                land(gen) {
                    if (it is GroupPreviewState.Loaded && it.group.id == loaded.group.id) {
                        it.copy(
                            items = it.items + next.items,
                            page = loaded.page + 1,
                            hasMore = next.hasMore,
                            loadingMore = false,
                        )
                    } else {
                        it
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is SessionExpiredException) {
                    if (gen == generation) sessionExpirySignal.signal(expiryToken)
                } else {
                    AppLog.error("group preview page ${loaded.page + 1} failed", e)
                }
                // Every exit that keeps the preview clears the footer spinner.
                land(gen) {
                    if (it is GroupPreviewState.Loaded && it.group.id == loaded.group.id) {
                        it.copy(loadingMore = false)
                    } else {
                        it
                    }
                }
            }
        }
    }

    override fun resetSession() {
        close()
        sessionExpirySignal.drain()
    }

    /** Closes the preview. */
    fun close() {
        generation++
        _state.value = GroupPreviewState.Hidden
    }
}
