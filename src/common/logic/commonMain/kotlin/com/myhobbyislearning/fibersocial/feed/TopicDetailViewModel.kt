package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionScoped

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.PerfLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionJobs
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.feed.models.hasVoted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * Represents the state of a loaded topic's reply thread.
 */
sealed class TopicDetailState {
    /** Fetching posts from the API. */
    object Loading : TopicDetailState()

    /**
     * Posts successfully loaded.
     *
     * The thread pages in oldest-first (issue #202): [posts] holds every post fetched so
     * far, starting from the first, and grows as the user scrolls. [hasMore] is false only
     * once the newest post is loaded — the UI shows an "all caught up" marker then.
     *
     * @property posts Replies loaded so far, ordered oldest-first (a contiguous prefix of
     *   the thread from post 1).
     * @property hasMore Whether further (newer) pages remain to be loaded.
     * @property isLoadingMore Whether the next page is currently being fetched (drives the
     *   bottom loading spinner and guards against overlapping load-more requests).
     * @property refreshing Whether a pull-to-refresh is in flight over this content: the
     *   thread stays on screen under the pull spinner until the new first page lands.
     *   Paging is paused while it is set.
     */
    data class Loaded(
        val posts: List<Post>,
        val hasMore: Boolean = false,
        val isLoadingMore: Boolean = false,
        val refreshing: Boolean = false,
    ) : TopicDetailState()

    /**
     * Failed to load posts.
     * @property message Human-readable error description.
     * @property stale The thread a failed refresh was showing, if it was one. The screen
     *   shows the error, not this; a retry puts it back on screen under the spinner.
     */
    data class Error(val message: String, val stale: Loaded? = null) : TopicDetailState()
}

/**
 * State of an in-flight reply submission, separate from the thread itself so a
 * failed send never disturbs the loaded posts.
 */
sealed class ReplyState {
    /** No reply in flight. */
    object Idle : ReplyState()

    /** Reply is being submitted. */
    object Sending : ReplyState()

    /**
     * Reply was accepted; UI should clear its composer.
     * @property offscreen True when the reply is not in the loaded list yet because
     *   later pages are unloaded. The UI should say so, so the user does not send again.
     */
    data class Sent(val offscreen: Boolean = false) : ReplyState()

    /**
     * Submission failed; the composer should keep its text so nothing is lost.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : ReplyState()
}

/**
 * State of an in-flight own-post deletion.
 */
sealed class DeleteState {
    /** No deletion in flight. */
    object Idle : DeleteState()

    /** The post with [postId] is being deleted. */
    data class Deleting(val postId: Long) : DeleteState()

    /**
     * Deletion failed; the post remains in the thread.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : DeleteState()
}

/**
 * State of an in-flight own-post edit.
 */
sealed class EditState {
    /** No edit in flight. */
    object Idle : EditState()

    /** The post with [postId] is being saved. */
    data class Saving(val postId: Long) : EditState()

    /**
     * Save failed; the post keeps its original body.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : EditState()
}

/**
 * State of an in-flight post report (issue #409 — Apple Guideline 1.2's "flag
 * objectionable content" mechanism), driven by [TopicDetailViewModel.openReportDialog].
 *
 * Every non-[Idle]/[Sent] variant carries the [Post] being reported (not just its ID) so
 * the dialog — and its "report to app developer" fallback — can reference the post's
 * author/content without a separate lookup, and so it survives even if the post scrolls
 * out of [TopicDetailState.Loaded.posts] mid-flow.
 */
sealed class ReportState {
    /** No report in flight. */
    data object Idle : ReportState()

    /** [FlagPostForm] is being fetched for [post]. */
    data class LoadingForm(val post: Post) : ReportState()

    /**
     * Flag form loaded; the report dialog is showing its reason options.
     * @property submitting Whether a submission is in flight.
     * @property error A rejected submission's message. Cleared on retry.
     */
    data class Ready(
        val post: Post,
        val form: FlagPostForm,
        val submitting: Boolean = false,
        val error: String? = null,
    ) : ReportState()

    /** The report was submitted successfully; UI should show a confirmation. */
    data object Sent : ReportState()

    /** Couldn't load the flag form for [post] — the "report to developer" fallback still applies. */
    data class LoadError(val post: Post, val message: String) : ReportState()
}

/**
 * A remembered scroll position within a topic's reply thread, in
 * `androidx.compose.foundation.lazy.LazyListState` terms (first visible item index + its
 * pixel scroll offset).
 */
data class ScrollPosition(val index: Int, val offset: Int) {
    companion object {
        /** The top of the thread — used when nothing has been recorded for a topic yet. */
        val TOP = ScrollPosition(index = 0, offset = 0)
    }
}

/**
 * Loads and exposes the reply thread for a single Ravelry forum topic.
 *
 * @param apiClient Used to fetch posts.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class TopicDetailViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<TopicDetailState>(TopicDetailState.Loading)
    private val sessionExpirySignal = SessionExpirySignal()
    private val _topicDeleted = Channel<Unit>(Channel.BUFFERED)

    // Plain (non-Compose-state) storage for each topic's scroll position, keyed by topic ID
    // (issue #243). Tapping a project link from within a topic shows the project page via
    // an early-return branch in FeedScreen, which stops TopicDetailScreen from being
    // composed at all — destroying any `remember`/`rememberSaveable` state, including a
    // plain `rememberLazyListState()`, along with it. This ViewModel is reused across the
    // whole feed session (see [load]) and outlives that teardown, so a plain field here is
    // what survives to restore the position once the screen is composed again.
    private val scrollPositions = mutableMapOf<TopicId, ScrollPosition>()

    /** The last-recorded scroll position for [topicId], or [ScrollPosition.TOP] if none yet. */
    fun scrollPositionFor(topicId: TopicId): ScrollPosition = scrollPositions[topicId] ?: ScrollPosition.TOP

    /** Records [topicId]'s current scroll position so re-entering the thread can restore it. */
    fun setScrollPosition(topicId: TopicId, index: Int, offset: Int) {
        scrollPositions[topicId] = ScrollPosition(index, offset)
    }

    // Plain storage for the reply text typed in each topic, keyed by topic ID, for the same
    // reason as [scrollPositions]: a profile or project page shown over the topic stops
    // TopicDetailScreen from being composed, and its `rememberSaveable` draft is forgotten.
    private val replyDrafts = mutableMapOf<TopicId, String>()

    /** The reply text last recorded for [topicId], or an empty string if none. */
    fun replyDraftFor(topicId: TopicId): String = replyDrafts[topicId].orEmpty()

    /** Records [topicId]'s reply text so it survives the screen leaving composition. */
    fun setReplyDraft(topicId: TopicId, text: String) {
        if (text.isEmpty()) replyDrafts.remove(topicId) else replyDrafts[topicId] = text
    }

    /** Forgets every stored reply text, for exits that skip the topic's own Back. */
    fun clearReplyDrafts() = replyDrafts.clear()

    private val _replyState = MutableStateFlow<ReplyState>(ReplyState.Idle)
    private val _deleteState = MutableStateFlow<DeleteState>(DeleteState.Idle)
    private val _editState = MutableStateFlow<EditState>(EditState.Idle)
    private val _reportState = MutableStateFlow<ReportState>(ReportState.Idle)

    /** Observable reply thread state. */
    val state: StateFlow<TopicDetailState> = _state.asStateFlow()

    /** Observable state of the current reply submission. */
    val replyState: StateFlow<ReplyState> = _replyState.asStateFlow()

    /** Observable state of the current own-post deletion. */
    val deleteState: StateFlow<DeleteState> = _deleteState.asStateFlow()

    /** Observable state of the current own-post edit. */
    val editState: StateFlow<EditState> = _editState.asStateFlow()

    /** Observable state of the current post report (issue #409). */
    val reportState: StateFlow<ReportState> = _reportState.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * Emits [Unit] when [deletePost] removes the topic's opening post — on Ravelry,
     * deleting post #1 deletes the whole topic (issue #247), not just that one reply.
     * Nothing else in this ViewModel notices on its own: [state] just loses one more
     * post like any other deletion. The host screen collects this to close the topic
     * detail view and refresh the feed list immediately, instead of leaving a stale
     * card visible until the next manual pull-to-refresh. Each emission is consumed
     * exactly once — no replay on re-subscription, matching [sessionExpired].
     */
    val topicDeleted: Flow<Unit> = _topicDeleted.receiveAsFlow()

    /**
     * Fetches all posts for [topicId], replacing any previously loaded state.
     *
     * @param topicId Ravelry topic ID to load replies for.
     * @param refresh `true` for a pull-to-refresh of the topic already loaded: its posts
     *   stay in the state with [TopicDetailState.Loaded.refreshing] set while the first
     *   page is fetched. Otherwise (a different topic, or nothing loaded) the state is
     *   [TopicDetailState.Loading]. A failed refresh ends in [TopicDetailState.Error], which
     *   shows the error instead of the stale thread but keeps it for a retry
     *   ([TopicDetailState.Error.stale]).
     */
    fun load(topicId: TopicId, refresh: Boolean = false) {
        // The ViewModel is reused across topics: a new topic invalidates any leftover
        // composer state AND any in-flight send's right to touch state (topicGeneration).
        // A reload of the SAME topic — pull-to-refresh — must not: sendReply/deletePost/
        // editPost all capture topicGeneration before their network call and check it on
        // the way back in, so bumping it here on every refresh silently dropped their
        // outcome (success or failure) whenever a refresh landed while one was in flight.
        val isSameTopic = topicId == loadedTopicId
        loadedTopicId = topicId
        if (!isSameTopic) {
            topicGeneration++
            _replyState.value = ReplyState.Idle
            _editState.value = EditState.Idle
            _deleteState.value = DeleteState.Idle
            _reportState.value = ReportState.Idle
        }
        pendingReply = null
        val generation = topicGeneration
        // A loadMore that started before this load must not append onto the fresh first page.
        loadId++
        val expiry = sessionExpirySignal.token()
        val stale = if (refresh && isSameTopic) {
            when (val current = _state.value) {
                is TopicDetailState.Loaded -> current
                is TopicDetailState.Error -> current.stale
                TopicDetailState.Loading -> null
            }
        } else {
            null
        }
        // Synchronously, not inside the coroutine: a host whose scope dispatches later (iOS)
        // must not show one frame without the pull spinner.
        _state.value = stale?.copy(isLoadingMore = false, refreshing = true) ?: TopicDetailState.Loading
        launchInSession {
            AppLog.d("TopicDetailViewModel.load(topicId=$topicId)")
            PerfLog.event("topic.load.start")
            try {
                val firstPage = apiClient.getTopicPosts(topicId, page = 1)
                if (generation != topicGeneration) return@launchInSession
                loadedPage = firstPage.page
                PerfLog.event("topic.load.end")
                AppLog.d("TopicDetailViewModel loaded ${firstPage.posts.size} posts (hasMore=${firstPage.hasMore})")
                // The read marker is NOT advanced here (issue #206): "read" means the
                // furthest post actually shown to the user, not merely the first page the
                // app happened to fetch. The screen tracks how far the user scrolls and
                // calls [markRead] on the way out, so a long thread the user only skims
                // isn't marked fully read.
                _state.value = TopicDetailState.Loaded(posts = firstPage.posts, hasMore = firstPage.hasMore)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("TopicDetailViewModel session expired")
                sessionExpirySignal.signal(expiry)
                // Another topic owns the state now: this old load must not touch it.
                if (generation != topicGeneration) return@launchInSession
                _state.value = TopicDetailState.Loading
            } catch (e: Exception) {
                AppLog.error("TopicDetailViewModel.load error", e)
                // Another topic owns the state now: this old error would put the old thread
                // into it as `stale`.
                if (generation != topicGeneration) return@launchInSession
                _state.value = TopicDetailState.Error(
                    e.message ?: "Failed to load replies",
                    stale?.copy(refreshing = false),
                )
            }
        }
    }

    /**
     * Loads the next page of posts and appends it to the loaded thread (issue #202).
     * No-ops unless the thread is loaded, has more pages, and isn't already fetching one.
     * A failure just clears the loading flag so the UI can retry on the next scroll; only
     * session expiry is surfaced (the thread the user is reading stays intact).
     */
    fun loadMore() {
        val current = _state.value as? TopicDetailState.Loaded ?: return
        if (current.refreshing || !current.hasMore || current.isLoadingMore) return
        val topicId = loadedTopicId ?: return
        val generation = topicGeneration
        val startedLoadId = loadId
        val nextPage = loadedPage + 1
        val expiry = sessionExpirySignal.token()
        _state.value = current.copy(isLoadingMore = true)
        launchInSession {
            try {
                val page = apiClient.getTopicPosts(topicId, page = nextPage)
                if (generation != topicGeneration || startedLoadId != loadId) return@launchInSession
                val loaded = _state.value as? TopicDetailState.Loaded ?: return@launchInSession
                // A refresh started meanwhile owns the thread: this page belongs to the old one.
                if (loaded.refreshing) return@launchInSession
                loadedPage = page.page
                // Dedup by id: a post inserted between page fetches can shift Ravelry's
                // paging window and repeat a post across two pages.
                val existing = loaded.posts.mapTo(HashSet()) { it.id }
                val appended = withPendingReply(
                    loaded.posts + page.posts.filter { it.id !in existing },
                    page.hasMore,
                )
                _state.value = loaded.copy(
                    posts = appended,
                    hasMore = page.hasMore,
                    isLoadingMore = false,
                )
            } catch (e: CancellationException) {
                // Scope teardown: not a failure. Swallowing it would also hide the cancel.
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("TopicDetailViewModel.loadMore session expired")
                if (generation == topicGeneration) clearLoadingMore()
                sessionExpirySignal.signal(expiry)
            } catch (e: Exception) {
                AppLog.error("TopicDetailViewModel.loadMore error", e)
                if (generation == topicGeneration) clearLoadingMore()
            }
        }
    }

    /**
     * Loads forward pages until post number [target] is present, or the thread ends
     * (issue #205). Backs "jump to last read" on a long thread: the target post can sit
     * pages beyond what's loaded, and the button waits on this before scrolling. No-ops if
     * the target is already loaded, a load is already in flight, or there's nothing more to
     * fetch — so [TopicDetailState.Loaded.isLoadingMore] reliably flips back to false once
     * the jump target is reachable. Re-reads the latest state each iteration so a
     * concurrent vote/reply isn't clobbered mid-jump.
     */
    fun loadUntilPost(target: Int) {
        val current = _state.value as? TopicDetailState.Loaded ?: return
        if (current.refreshing || current.isLoadingMore || !current.hasMore || current.posts.size >= target) return
        val topicId = loadedTopicId ?: return
        val generation = topicGeneration
        val startedLoadId = loadId
        val expiry = sessionExpirySignal.token()
        _state.value = current.copy(isLoadingMore = true)
        launchInSession {
            try {
                while (true) {
                    val loaded = _state.value as? TopicDetailState.Loaded ?: return@launchInSession
                    if (loaded.refreshing) return@launchInSession
                    if (!loaded.hasMore || loaded.posts.size >= target) break
                    val page = apiClient.getTopicPosts(topicId, page = loadedPage + 1)
                    if (generation != topicGeneration || startedLoadId != loadId) {
                        return@launchInSession
                    }
                    loadedPage = page.page
                    val existing = loaded.posts.mapTo(HashSet()) { it.id }
                    val appended = withPendingReply(
                        loaded.posts + page.posts.filter { it.id !in existing },
                        page.hasMore,
                    )
                    _state.value = loaded.copy(posts = appended, hasMore = page.hasMore, isLoadingMore = true)
                    // Yield between pages so a long deep-load doesn't monopolize the main
                    // thread — keeps scrolling smooth while the jump loads in (issue #205).
                    yield()
                }
                clearLoadingMore()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("TopicDetailViewModel.loadUntilPost session expired")
                if (generation == topicGeneration) clearLoadingMore()
                sessionExpirySignal.signal(expiry)
            } catch (e: Exception) {
                AppLog.error("TopicDetailViewModel.loadUntilPost error", e)
                if (generation == topicGeneration) clearLoadingMore()
            }
        }
    }

    /**
     * A reply the server accepted while later pages were unloaded. It belongs after the
     * last page, so [withPendingReply] appends it once a page lands with no more pages.
     * This covers a page fetch that was already in flight when the reply succeeded: that
     * page may predate the reply.
     */
    private var pendingReply: Post? = null

    /** Appends [pendingReply] to [posts] when the last page has loaded; skips duplicates by id. */
    private fun withPendingReply(posts: List<Post>, hasMore: Boolean): List<Post> {
        val reply = pendingReply
        if (hasMore || reply == null) return posts
        pendingReply = null
        return if (posts.any { it.id == reply.id }) posts else posts + reply
    }

    /** Clears [TopicDetailState.Loaded.isLoadingMore] if the thread is still loaded. */
    private fun clearLoadingMore() {
        val loaded = _state.value as? TopicDetailState.Loaded ?: return
        _state.value = loaded.copy(isLoadingMore = false)
    }

    /**
     * Advances Ravelry's read marker for [topicId] to [lastRead] — the furthest post the
     * user actually scrolled to (issue #206). Fire-and-forget on the VM scope (which
     * outlives leaving the screen), so it still syncs after the user backs out. No-ops for
     * a non-positive [lastRead] (nothing was seen). Ravelry only advances the marker, so
     * re-marking a lower value than the server already has is harmless.
     *
     * @param onMarked Invoked once the marker has actually advanced server-side (not on
     *   failure). Anything that re-reads unread state from Ravelry has to be sequenced
     *   behind this rather than fired alongside it: the POST and a concurrent GET race,
     *   and a GET that wins reports the *pre-read* state (issue #350 part 2).
     */
    fun markRead(topicId: TopicId, lastRead: Int, onMarked: () -> Unit = {}) {
        if (lastRead <= 0) return
        val expiry = sessionExpirySignal.token()
        launchInSession { if (markReadBestEffort(topicId, lastRead, expiry)) onMarked() }
    }

    /** The calls of this session that are still running; [resetSession] cancels them. */
    private val sessionJobs = SessionJobs()

    /**
     * Launches [block] on [scope] as a job that [resetSession] can cancel: loads, votes,
     * replies, edits, deletes, reports and mark-read. A call that still waits on a 429
     * pause when the account changes would otherwise send after the wait with the next
     * account's token. The generation checks drop a result, not the request.
     */
    private fun launchInSession(block: suspend CoroutineScope.() -> Unit) {
        sessionJobs.launch(scope, block)
    }

    /**
     * Advances Ravelry's read marker for [topicId] to [lastRead]; swallows failures.
     * @return Whether the marker actually advanced.
     */
    private suspend fun markReadBestEffort(
        topicId: TopicId,
        lastRead: Int,
        expiry: SessionExpirySignal.Token,
    ): Boolean {
        try {
            apiClient.markTopicRead(topicId, lastRead)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            // A best-effort read must not block the thread, but a genuine expiry still has
            // to route to login rather than be silently swallowed — now that this runs in a
            // detached coroutine, load()'s own catch no longer covers it (matches the
            // session-expiry handling in sendReply/deletePost/editPost).
            AppLog.d("markTopicRead($topicId) session expired")
            // A request that outlives logout must not log out the next session.
            sessionExpirySignal.signal(expiry)
        } catch (e: Exception) {
            AppLog.error("markTopicRead($topicId) failed", e)
        }
        return false
    }

    /**
     * Submits [body] as a new reply to [topicId]. On success the created post is appended
     * to the loaded thread when its last page is loaded (otherwise later pages bring it in
     * order) and [replyState] becomes [ReplyState.Sent] (the UI acknowledges
     * via [acknowledgeReplySent]). Blank bodies and double-submits are ignored. On failure
     * the thread state is untouched so the composer can retry without losing text.
     *
     * @param topicId Topic being replied to.
     * @param body Plain-text reply content.
     */
    fun sendReply(topicId: TopicId, body: String) {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || _replyState.value is ReplyState.Sending) return
        // A send that outlives its topic (user navigated away mid-flight) must not
        // touch state: the reply would append into whichever topic is now loaded, and
        // a stale Sent/Error could wipe the next topic's half-typed draft (enforced by
        // runPostOp's generation guard).
        runPostOp(
            logLabel = "sendReply",
            onInFlight = { _replyState.value = ReplyState.Sending },
            operation = { apiClient.postReply(topicId, trimmed) },
            onSuccess = { post ->
                val current = _state.value
                // Place the reply only when the last page is loaded. While later pages
                // are still unloaded, the reply belongs after them: appending now would
                // show it mid-topic. The server has it, so loadMore brings it in order.
                val offscreen = current is TopicDetailState.Loaded && current.hasMore
                if (current is TopicDetailState.Loaded && !current.hasMore &&
                    current.posts.none { it.id == post.id }
                ) {
                    _state.value = current.copy(posts = current.posts + post)
                }
                pendingReply = if (offscreen) post else null
                _replyState.value = ReplyState.Sent(offscreen)
            },
            onSessionExpired = { _replyState.value = ReplyState.Idle },
            onError = { message -> _replyState.value = ReplyState.Error(message ?: "Failed to post reply") },
        )
    }

    /** Monotonic token: a send from a previous topic may not touch the current one's state. */
    private var topicGeneration = 0

    /** Bumped by every [load]: a page fetch that started before it belongs to the old first page. */
    private var loadId = 0

    /**
     * Monotonic token guarding [openReportDialog]'s in-flight form fetch, separately from
     * [topicGeneration]: dismissing the dialog (or opening it again for a different post)
     * doesn't advance the topic, so [topicGeneration] alone can't stop a fetch that's still
     * in flight when the dialog closes from later resurrecting it — or, if a second post's
     * dialog was opened in the meantime, from clobbering that post's state instead.
     */
    private var reportRequestGeneration = 0

    /**
     * Forgets the open topic and every composer state. Cancels the calls that still run
     * ([sessionJobs]). Bumping both generations makes a send, an edit, a delete or a report
     * fetch that is still in flight drop its result.
     */
    override fun resetSession() {
        sessionJobs.cancelAll()
        topicGeneration++
        reportRequestGeneration++
        loadedTopicId = null
        pendingReply = null
        scrollPositions.clear()
        replyDrafts.clear()
        _state.value = TopicDetailState.Loading
        _replyState.value = ReplyState.Idle
        _editState.value = EditState.Idle
        _deleteState.value = DeleteState.Idle
        _reportState.value = ReportState.Idle
        sessionExpirySignal.drain()
    }

    /** The topic [load] most recently targeted; distinguishes a new topic from a refresh. */
    private var loadedTopicId: TopicId? = null

    /** Highest post page fetched so far for [loadedTopicId]; [loadMore] fetches the next. */
    private var loadedPage: Int = 1

    /** Resets [replyState] from [ReplyState.Sent] back to [ReplyState.Idle] after the UI has reacted. */
    fun acknowledgeReplySent() {
        if (_replyState.value is ReplyState.Sent) _replyState.value = ReplyState.Idle
    }

    /**
     * Deletes the current user's own [post] from the thread. Pessimistic: the post is
     * removed from [state] only after Ravelry confirms the deletion. Double-submits are
     * ignored while a deletion is in flight. On failure the thread is untouched and
     * [deleteState] reports the error; session expiry routes through [sessionExpired].
     *
     * Deleting the opening post (post #1) deletes the whole topic on Ravelry, not just
     * that one reply (issue #247): [state]'s [TopicDetailState.Loaded.posts] is always a
     * contiguous prefix starting from post 1 (see [load]/[loadMore]), so the opening post
     * — if still present — is always [TopicDetailState.Loaded.posts]'s first element.
     * When that's the post being deleted, [topicDeleted] is signaled after Ravelry
     * confirms the deletion.
     *
     * @param post The post to delete (must be authored by the signed-in user; the server
     *   rejects deletions of others' posts).
     */
    fun deletePost(post: Post) {
        if (_deleteState.value is DeleteState.Deleting) return
        // Same in-flight-outlives-its-topic contract as sendReply: after navigating
        // away, this coroutine may not touch the new topic's thread or dialogs.
        runPostOp(
            logLabel = "deletePost",
            onInFlight = { _deleteState.value = DeleteState.Deleting(post.id) },
            operation = { apiClient.deletePost(post.id) },
            onSuccess = {
                val current = _state.value
                if (current is TopicDetailState.Loaded) {
                    val wasOpeningPost = current.posts.firstOrNull()?.id == post.id
                    _state.value = current.copy(posts = current.posts.filterNot { it.id == post.id })
                    if (wasOpeningPost) _topicDeleted.trySend(Unit)
                }
                _deleteState.value = DeleteState.Idle
            },
            onSessionExpired = { _deleteState.value = DeleteState.Idle },
            onError = { message -> _deleteState.value = DeleteState.Error(message ?: "Failed to delete post") },
        )
    }

    /** Clears a [DeleteState.Error] after the UI has shown it. */
    fun acknowledgeDeleteError() {
        if (_deleteState.value is DeleteState.Error) _deleteState.value = DeleteState.Idle
    }

    /**
     * Saves an edit to the current user's own [post]. On success the post's body is replaced
     * in [state] with Ravelry's returned version. Blank bodies and double-submits are ignored.
     * On failure the thread is untouched and [editState] reports the error; session expiry
     * routes through [sessionExpired].
     *
     * @param post The post being edited.
     * @param newBody New body text.
     */
    fun editPost(post: Post, newBody: String) {
        val trimmed = newBody.trim()
        if (trimmed.isEmpty() || _editState.value is EditState.Saving) return
        runPostOp(
            logLabel = "editPost",
            onInFlight = { _editState.value = EditState.Saving(post.id) },
            operation = { apiClient.editPost(post.id, trimmed) },
            onSuccess = { updated ->
                updatePost(post.id) { it.copy(body = updated.body, bodyHtml = updated.bodyHtml, parsedBody = updated.parsedBody) }
                _editState.value = EditState.Idle
            },
            onSessionExpired = { _editState.value = EditState.Idle },
            onError = { message -> _editState.value = EditState.Error(message ?: "Failed to save edit") },
        )
    }

    /** Clears an [EditState.Error] after the UI has shown it. */
    fun acknowledgeEditError() {
        if (_editState.value is EditState.Error) _editState.value = EditState.Idle
    }

    /**
     * Opens the report dialog for [post] and fetches Ravelry's flag form (issue #409).
     * Replaces any previously open report dialog — only one is shown at a time. On
     * failure, [reportState] becomes [ReportState.LoadError] rather than dropping back
     * to [ReportState.Idle], so the dialog stays open with the "report to app developer"
     * fallback still reachable (the plan's fallback tiers: the in-app flag first, an
     * email report always available alongside or instead of it).
     */
    fun openReportDialog(post: Post) {
        // runPostOp's topic-generation guard stops a topic switch mid-fetch from
        // resurrecting a dialog for a post that's no longer on screen — and separately,
        // isStale stops a dismiss (or opening the dialog again for a different post)
        // mid-fetch from resurrecting/clobbering it, even though the topic hasn't changed.
        val requestGeneration = ++reportRequestGeneration
        runPostOp(
            logLabel = "openReportDialog",
            onInFlight = { _reportState.value = ReportState.LoadingForm(post) },
            operation = { apiClient.getFlagPostForm(post.id) },
            onSuccess = { form -> _reportState.value = ReportState.Ready(post, form) },
            onSessionExpired = { _reportState.value = ReportState.Idle },
            onError = { message ->
                _reportState.value = ReportState.LoadError(post, message ?: "Couldn't load the report form")
            },
            isStale = { requestGeneration != reportRequestGeneration },
        )
    }

    /**
     * Submits the currently open report with [reasonId] (a [FlagPostForm.reasons] ID),
     * whether to [escalate] to Ravelry staff, and an optional free-text [comment] for the
     * moderators (sent only when Ravelry's form has a comment field). No-op unless
     * [reportState] is [ReportState.Ready] and idle.
     */
    fun submitReport(reasonId: String, escalate: Boolean, comment: String = "") {
        val ready = _reportState.value as? ReportState.Ready ?: return
        if (ready.submitting) return
        val requestGeneration = reportRequestGeneration
        runPostOp(
            logLabel = "submitReport",
            onInFlight = { _reportState.value = ready.copy(submitting = true, error = null) },
            operation = { apiClient.flagPost(ready.form, reasonId, escalate, comment.trim()) },
            onSuccess = { flagResult ->
                _reportState.value = when (flagResult) {
                    is FlagPostResult.Success -> ReportState.Sent
                    is FlagPostResult.ValidationFailed ->
                        ready.copy(submitting = false, error = flagResult.errors.joinToString("; "))
                }
            },
            // error = null: session expiry isn't a validation failure, so `ready`'s
            // already-cleared error (captured above) must not reappear here — every
            // other branch sets its own fresh error instead of falling back to it.
            onSessionExpired = { _reportState.value = ready.copy(submitting = false, error = null) },
            onError = { message ->
                _reportState.value = ready.copy(submitting = false, error = message ?: "Failed to report post")
            },
            isStale = { requestGeneration != reportRequestGeneration },
        )
    }

    /** Closes the report dialog. No-op while a submission is in flight. */
    fun dismissReport() {
        val current = _reportState.value
        if (current is ReportState.Ready && current.submitting) return
        // Invalidates a still-in-flight openReportDialog fetch so its late response can't
        // resurrect the just-dismissed dialog.
        reportRequestGeneration++
        _reportState.value = ReportState.Idle
    }

    /** Resets [reportState] from [ReportState.Sent] back to [ReportState.Idle] after the UI has acknowledged it. */
    fun acknowledgeReportSent() {
        if (_reportState.value is ReportState.Sent) _reportState.value = ReportState.Idle
    }

    /**
     * Toggles the current user's vote of [type] on [post]: applies an optimistic local
     * update immediately, then confirms it against the server. On failure, the optimistic
     * update is reverted (by applying the inverse of the optimistic change to whatever
     * post is then in state); on session expiry, [sessionExpired] is also signaled.
     *
     * @param post Identifies which post to vote on ([Post.id]). The toggle direction and
     *   all reverts are computed from the post's current value in [state], not from this
     *   parameter, so a stale [post] (e.g. from a rapid double-tap) can't send the wrong
     *   `voted` value or clobber a concurrent local update.
     * @param type Which reaction to toggle.
     */
    fun toggleVote(post: Post, type: VoteType) {
        val wantsVoted = !(currentPost(post.id) ?: post).hasVoted(type)
        updatePost(post.id) { optimisticVote(it, type, wantsVoted) }

        val expiry = sessionExpirySignal.token()
        launchInSession {
            try {
                val result = apiClient.voteOnPost(post.id, type, voted = wantsVoted)
                updatePost(post.id) { it.copy(voteTotals = result.voteTotals, userVotes = result.userVotes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("TopicDetailViewModel.toggleVote session expired")
                updatePost(post.id) { optimisticVote(it, type, !wantsVoted) }
                sessionExpirySignal.signal(expiry)
            } catch (e: Exception) {
                AppLog.error("TopicDetailViewModel.toggleVote error", e)
                updatePost(post.id) { optimisticVote(it, type, !wantsVoted) }
            }
        }
    }

    /** The post with [postId] in the current loaded state, or `null` if not loaded. */
    private fun currentPost(postId: Long): Post? {
        val current = _state.value
        return (current as? TopicDetailState.Loaded)?.posts?.find { it.id == postId }
    }

    /** Applies [transform] to the post with [postId] in the current loaded state, if any. */
    private fun updatePost(postId: Long, transform: (Post) -> Post) {
        val current = _state.value
        if (current is TopicDetailState.Loaded) {
            _state.value = current.copy(posts = current.posts.map { if (it.id == postId) transform(it) else it })
        }
    }

    /**
     * Runs a post-affecting network operation, sharing the launch/generation-guard/
     * session-expiry contract that [sendReply], [deletePost], and [editPost] each
     * hand-rolled identically (issue #269).
     *
     * [onInFlight] sets the operation's "in flight" state before launching. [operation]
     * makes the network call. The generation is captured right after [onInFlight] — same
     * ordering the three call sites already used — so a result landing after the user has
     * navigated to a different topic ([topicGeneration] having since advanced) is dropped:
     * neither [onSuccess] nor [onError]/[onSessionExpired] touches state in that case,
     * matching the original in-flight-outlives-its-topic contract. Session expiry signals
     * [sessionExpired] regardless of the topic generation, but not when the user has logged
     * out since the call started (the signal checks its own token).
     *
     * [isStale] is an extra per-operation staleness check, ANDed with the topic-generation
     * guard: the report dialog's open/dismiss lifecycle doesn't advance the topic, so
     * [openReportDialog]/[submitReport] thread their own [reportRequestGeneration]
     * comparison through here. Defaults to never-stale for the plain post operations.
     *
     * Cancellation is rethrown, not treated as a failure: without the [CancellationException]
     * rethrow, tearing down [scope] mid-flight would surface a bogus [onError] instead of
     * cancelling quietly.
     */
    private inline fun <R> runPostOp(
        logLabel: String,
        onInFlight: () -> Unit,
        crossinline operation: suspend () -> R,
        crossinline onSuccess: (R) -> Unit,
        crossinline onSessionExpired: () -> Unit,
        crossinline onError: (String?) -> Unit,
        crossinline isStale: () -> Boolean = { false },
    ) {
        onInFlight()
        val generation = topicGeneration
        val expiry = sessionExpirySignal.token()
        launchInSession {
            try {
                val result = operation()
                if (generation != topicGeneration || isStale()) return@launchInSession
                onSuccess(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("TopicDetailViewModel.$logLabel session expired")
                if (generation == topicGeneration && !isStale()) onSessionExpired()
                sessionExpirySignal.signal(expiry)
            } catch (e: Exception) {
                AppLog.error("TopicDetailViewModel.$logLabel error", e)
                if (generation == topicGeneration && !isStale()) onError(e.message)
            }
        }
    }
}

/**
 * Returns a copy of [post] with its [type] vote totals/user votes optimistically updated.
 *
 * A count that drops to zero removes the map entry entirely (rather than keeping a
 * `type -> 0` entry) so that applying this twice with opposite [voted] values exactly
 * restores the original post — needed for reverting a failed optimistic update.
 */
private fun optimisticVote(post: Post, type: VoteType, voted: Boolean): Post {
    val currentCount = post.voteTotals[type.wireValue] ?: 0
    val newCount = if (voted) currentCount + 1 else (currentCount - 1).coerceAtLeast(0)
    val newVoteTotals = if (newCount > 0) {
        post.voteTotals + (type.wireValue to newCount)
    } else {
        post.voteTotals - type.wireValue
    }
    val newUserVotes = if (voted) post.userVotes + type.wireValue else post.userVotes - type.wireValue
    return post.copy(
        voteTotals = newVoteTotals,
        userVotes = newUserVotes,
    )
}
