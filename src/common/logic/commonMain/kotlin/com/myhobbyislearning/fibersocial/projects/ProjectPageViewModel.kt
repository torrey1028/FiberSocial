package com.myhobbyislearning.fibersocial.projects

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Ravelry project's full detail, as returned by `projects/{username}/{id}.json`.
 * Only the fields the in-app project page renders (issue #103).
 */
@Serializable
data class ProjectDetail(
    val id: Long = 0,
    val name: String = "",
    val permalink: String = "",
    @SerialName("pattern_name") val patternName: String? = null,
    @SerialName("status_name") val statusName: String? = null,
    @SerialName("craft_name") val craftName: String? = null,
    /** Percent complete, 0–100, or null when the owner doesn't track it. */
    val progress: Int? = null,
    val started: String? = null,
    val completed: String? = null,
    @SerialName("made_for") val madeFor: String? = null,
    val size: String? = null,
    /** ID of the linked Ravelry database pattern, or null for a free-text pattern name. */
    @SerialName("pattern_id") val patternId: Long? = null,
    /** Public project notes as raw Markdown source (canonical, like post bodies). */
    val notes: String? = null,
    /** Ravelry's HTML rendering of [notes]; used for emoji resolution. */
    @SerialName("notes_html") val notesHtml: String? = null,
    @SerialName("tag_names") val tagNames: List<String> = emptyList(),
    val photos: List<ProjectPhoto> = emptyList(),
)

/**
 * A Ravelry database pattern, enough to link a project's pattern to its library page and
 * name the designer (issue #103).
 */
@Serializable
data class PatternInfo(
    val id: Long = 0,
    val name: String = "",
    val permalink: String = "",
    @SerialName("pattern_author") val author: PatternAuthor? = null,
) {
    /** The pattern's library page URL. */
    val webUrl: String get() = "https://www.ravelry.com/patterns/library/$permalink"
}

/** A pattern's designer. */
@Serializable
data class PatternAuthor(
    val id: Long = 0,
    val name: String = "",
    val permalink: String = "",
)

/**
 * A comment on a project. Ravelry serves the body only as rendered HTML ([commentHtml]);
 * there's no Markdown source field for comments.
 */
@Serializable
data class ProjectComment(
    val id: Long = 0,
    @SerialName("comment_html") val commentHtml: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    val user: com.myhobbyislearning.fibersocial.feed.models.RavelryUser? = null,
)

/** State of the in-app project page. [Hidden] until a project link is tapped. */
sealed class ProjectPageState {
    /** No project page open. */
    object Hidden : ProjectPageState()

    /** Fetching [link]'s project. */
    data class Loading(val link: ProjectLink) : ProjectPageState()

    /**
     * Project loaded and displayable. The linked pattern (if any) loads separately.
     * @property scroll Vertical scroll offset, in pixels, to show the page at. It is nonzero
     * only when Back returns to a page the user left scrolled (issue #580).
     */
    data class Loaded(val link: ProjectLink, val project: ProjectDetail, val scroll: Int = 0) : ProjectPageState()

    /**
     * The fetch failed — commonly a private/deleted project or a permissions wall.
     * The page offers retry and the open-on-Ravelry escape hatch.
     * @property message Human-readable error description.
     */
    data class Error(val link: ProjectLink, val message: String) : ProjectPageState()
}

/** State of a project's comment thread, loaded after the project itself. */
sealed class ProjectCommentsState {
    /** Fetching comments (or none loaded yet). */
    object Loading : ProjectCommentsState()

    /** Comments loaded, oldest first. */
    data class Loaded(val comments: List<ProjectComment>) : ProjectCommentsState()

    /** Comments couldn't be loaded; the rest of the page still shows. */
    data class Error(val message: String) : ProjectCommentsState()
}

/** State of an in-flight comment submission. */
sealed class CommentPostState {
    /** No comment in flight. */
    object Idle : CommentPostState()

    /** A comment is being posted. */
    object Sending : CommentPostState()

    /**
     * The comment posted; the composer clears its text and acknowledges via
     * [ProjectPageViewModel.acknowledgePosted]. Clearing on this signal (not eagerly on
     * tap) is what keeps the text if the post instead fails.
     */
    object Posted : CommentPostState()

    /**
     * Submission failed; the composer keeps its text so nothing is lost.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : CommentPostState()
}

/**
 * Drives the in-app project page (issue #103): a tapped
 * `ravelry.com/projects/{username}/{permalink}` link opens here instead of the browser.
 *
 * @param apiClient Used to fetch the project detail.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class ProjectPageViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<ProjectPageState>(ProjectPageState.Hidden)
    private val _pattern = MutableStateFlow<PatternInfo?>(null)
    private val _commentsState = MutableStateFlow<ProjectCommentsState>(ProjectCommentsState.Loading)
    private val _postState = MutableStateFlow<CommentPostState>(CommentPostState.Idle)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Observable page state. */
    val state: StateFlow<ProjectPageState> = _state.asStateFlow()

    /** The linked pattern's info once resolved (best-effort), or null. */
    val pattern: StateFlow<PatternInfo?> = _pattern.asStateFlow()

    /** Observable comment-thread state. */
    val commentsState: StateFlow<ProjectCommentsState> = _commentsState.asStateFlow()

    /** Observable state of the current comment submission. */
    val postState: StateFlow<CommentPostState> = _postState.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /** A monotonically increasing token; results from a dismissed page may not surface. */
    private var generation = 0

    /**
     * Counts login sessions. [resetSession] bumps it. A comment change that ends after
     * the user left its page is applied only if this has not changed, so one account's
     * late result never reaches another account's view.
     */
    private var sessionEpoch = 0

    /** Comment ids with a delete in flight, to drop a double-tapped repeat delete. */
    private val deletingIds = mutableSetOf<Long>()

    /**
     * Opened project links, oldest first; the last one is on screen. Back pops one
     * (issue #539). Holds at most [MAX_STACK_DEPTH] links.
     */
    private val stack = ArrayDeque<StackEntry>()

    /** One page on the stack, with what it showed when the user left it. */
    private class StackEntry(val link: ProjectLink) {
        /** The loaded page as the user left it, or null if it never finished loading. */
        var snapshot: Snapshot? = null

        /** The scroll offset the page had when the user last scrolled it. */
        var scroll = 0
    }

    private class Snapshot(
        val project: ProjectDetail,
        val pattern: PatternInfo?,
        var comments: ProjectCommentsState,
    )

    /**
     * Opens the page for [link] and fetches its project (then pattern + comments). The
     * previous page stays on the stack, with a copy of what it showed, so [dismiss]
     * returns to it without a fetch. If [link] is the page on top, nothing happens. The
     * user name is compared without case, as Ravelry ignores it.
     */
    fun open(link: ProjectLink) {
        val top = stack.lastOrNull()
        if (top != null && top.link.sameProjectAs(link)) return
        top?.snapshot = snapshotOfScreen()
        stack.addLast(StackEntry(link))
        while (stack.size > MAX_STACK_DEPTH) stack.removeFirst()
        load(link)
    }

    private fun ProjectLink.sameProjectAs(other: ProjectLink) =
        username.equals(other.username, ignoreCase = true) && permalink == other.permalink

    private fun snapshotOfScreen(): Snapshot? {
        val loaded = _state.value as? ProjectPageState.Loaded ?: return null
        return Snapshot(loaded.project, _pattern.value, _commentsState.value)
    }

    /**
     * Records [offset] as the scroll position of the page for [link]. It applies only if
     * that page is on top of the stack, so a page that is leaving cannot overwrite the
     * offset of another page that shows the same project.
     */
    fun saveScroll(link: ProjectLink, offset: Int) {
        val top = stack.lastOrNull() ?: return
        if (top.link.sameProjectAs(link)) top.scroll = offset
    }

    /** Shows [entry] again from its [snapshot]. Fetches only what the snapshot lacks. */
    private fun restore(entry: StackEntry, snapshot: Snapshot) {
        val gen = ++generation
        _state.value = ProjectPageState.Loaded(entry.link, snapshot.project, entry.scroll)
        _pattern.value = snapshot.pattern
        _commentsState.value = snapshot.comments
        _postState.value = CommentPostState.Idle
        if (snapshot.pattern == null) loadPattern(snapshot.project, gen)
        if (snapshot.comments !is ProjectCommentsState.Loaded) {
            _commentsState.value = ProjectCommentsState.Loading
            loadComments(entry.link, snapshot.project.id, gen, sessionExpirySignal.token())
        }
    }

    /**
     * Applies a comment change that Ravelry accepted after the user left the page. The
     * generation guard drops such a result from the live state, so it is applied here
     * instead: to the page if it is on screen again, and to every saved copy of the
     * project. A saved copy is updated, not reloaded on Back, so Back stays instant and
     * the result is kept even if Back comes before the request ends.
     */
    private fun applyLateCommentChange(projectId: Long, epoch: Int, change: (List<ProjectComment>) -> List<ProjectComment>) {
        if (epoch != sessionEpoch) return
        val live = _state.value as? ProjectPageState.Loaded
        val liveComments = _commentsState.value
        if (live?.project?.id == projectId && liveComments is ProjectCommentsState.Loaded) {
            _commentsState.value = ProjectCommentsState.Loaded(change(liveComments.comments))
        }
        for (entry in stack) {
            val snapshot = entry.snapshot ?: continue
            val saved = snapshot.comments
            if (snapshot.project.id == projectId && saved is ProjectCommentsState.Loaded) {
                snapshot.comments = ProjectCommentsState.Loaded(change(saved.comments))
            }
        }
    }

    private fun load(link: ProjectLink) {
        _state.value = ProjectPageState.Loading(link)
        _pattern.value = null
        _commentsState.value = ProjectCommentsState.Loading
        _postState.value = CommentPostState.Idle
        val gen = ++generation
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                val project = apiClient.getProjectDetail(link.username, link.permalink)
                AppLog.d("ProjectPageViewModel loaded ${link.username}/${link.permalink}")
                if (gen != generation) return@launch
                _state.value = ProjectPageState.Loaded(link, project)
                // Pattern info and comments are secondary: their failure must not fail
                // the page, so they load after (and independently of) the project.
                loadPattern(project, gen)
                loadComments(link, project.id, gen, expiryToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("ProjectPageViewModel.load session expired")
                if (gen == generation) {
                    close()
                    sessionExpirySignal.signal(expiryToken)
                }
            } catch (e: Exception) {
                AppLog.error("ProjectPageViewModel.load error", e)
                if (gen == generation) {
                    _state.value = ProjectPageState.Error(link, e.message ?: "Couldn't load the project")
                }
            }
        }
    }

    private fun loadPattern(project: ProjectDetail, gen: Int) {
        val patternId = project.patternId ?: return
        scope.launch {
            try {
                val pattern = apiClient.getPatternInfo(patternId)
                if (gen == generation) _pattern.value = pattern
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Best-effort: leave the pattern name unlinked (issue #103).
                AppLog.error("ProjectPageViewModel.loadPattern($patternId) failed", e)
            }
        }
    }

    private fun loadComments(
        link: ProjectLink,
        projectId: Long,
        gen: Int,
        expiryToken: SessionExpirySignal.Token,
    ) {
        scope.launch {
            try {
                val comments = apiClient.getProjectComments(link.username, projectId)
                if (gen == generation) _commentsState.value = ProjectCommentsState.Loaded(comments)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (gen == generation) {
                    _commentsState.value = ProjectCommentsState.Loading
                    sessionExpirySignal.signal(expiryToken)
                }
            } catch (e: Exception) {
                AppLog.error("ProjectPageViewModel.loadComments($projectId) failed", e)
                if (gen == generation) {
                    _commentsState.value = ProjectCommentsState.Error(e.message ?: "Couldn't load comments")
                }
            }
        }
    }

    /**
     * Posts [body] as a comment on the loaded project. On success the comment is appended
     * to the thread. Blank bodies and double-submits are ignored. A 403 (older token
     * without the `message-write` scope) surfaces a re-login prompt.
     */
    fun postComment(body: String) {
        val trimmed = body.trim()
        val current = _state.value
        if (trimmed.isEmpty() || current !is ProjectPageState.Loaded) return
        if (_postState.value is CommentPostState.Sending) return
        _postState.value = CommentPostState.Sending
        val gen = generation
        val expiryToken = sessionExpirySignal.token()
        val epoch = sessionEpoch
        scope.launch {
            try {
                val comment = apiClient.postProjectComment(current.project.id, trimmed)
                if (gen != generation) {
                    applyLateCommentChange(current.project.id, epoch) { list ->
                        if (list.any { it.id == comment.id }) list else list + comment
                    }
                    return@launch
                }
                val comments = _commentsState.value
                if (comments is ProjectCommentsState.Loaded) {
                    _commentsState.value = ProjectCommentsState.Loaded(comments.comments + comment)
                } else {
                    _commentsState.value = ProjectCommentsState.Loaded(listOf(comment))
                }
                _postState.value = CommentPostState.Posted
            } catch (e: CancellationException) {
                throw e
            } catch (e: ForbiddenException) {
                // Older tokens predate the message-write scope; a fresh login grants it.
                AppLog.error("ProjectPageViewModel.postComment forbidden", e)
                if (gen == generation) _postState.value = CommentPostState.Error(COMMENT_PERMISSION_MESSAGE)
            } catch (e: SessionExpiredException) {
                AppLog.d("ProjectPageViewModel.postComment session expired")
                if (gen == generation) {
                    _postState.value = CommentPostState.Idle
                    sessionExpirySignal.signal(expiryToken)
                }
            } catch (e: Exception) {
                AppLog.error("ProjectPageViewModel.postComment error", e)
                if (gen == generation) {
                    _postState.value = CommentPostState.Error(e.message ?: "Couldn't post your comment")
                }
            }
        }
    }

    /**
     * Deletes the signed-in user's own [comment] from the thread. Pessimistic: the
     * comment is removed from the list only after Ravelry confirms the deletion, so a
     * failure leaves the thread intact. A 403 (older token, or not the user's comment)
     * surfaces the cause-neutral [COMMENT_DELETE_FORBIDDEN_MESSAGE] — re-login only fixes
     * the scope case, not the ownership one (issue #197); other errors surface their message.
     */
    fun deleteComment(comment: ProjectComment) {
        // Deletion is pessimistic (the row stays until the server confirms), so a
        // double-tap could fire two DELETEs for the same id — the second 403s on an
        // already-gone comment and shows a misleading permission error. Ignore a repeat
        // while one is in flight for that id.
        if (!deletingIds.add(comment.id)) return
        val gen = generation
        val expiryToken = sessionExpirySignal.token()
        val epoch = sessionEpoch
        val projectId = (_state.value as? ProjectPageState.Loaded)?.project?.id
        scope.launch {
            // Failure message set by the catch blocks; applied once, gen-guarded, below —
            // so the "did this outlive its page" check lives in a single place.
            var failure: String? = null
            try {
                apiClient.deleteComment(comment.id)
                if (gen != generation) {
                    if (projectId != null) {
                        applyLateCommentChange(projectId, epoch) { list -> list.filterNot { it.id == comment.id } }
                    }
                    return@launch
                }
                val comments = _commentsState.value
                if (comments is ProjectCommentsState.Loaded) {
                    _commentsState.value =
                        ProjectCommentsState.Loaded(comments.comments.filterNot { it.id == comment.id })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ForbiddenException) {
                // Unlike posting (which 403s only for a missing message-write scope),
                // delete also 403s when the comment isn't the user's to remove — the
                // server disagreeing with the client-side ownership gate. Re-login won't
                // fix that case, so a neutral permission message is safer here (issue #197).
                AppLog.error("ProjectPageViewModel.deleteComment forbidden", e)
                failure = COMMENT_DELETE_FORBIDDEN_MESSAGE
            } catch (e: SessionExpiredException) {
                AppLog.d("ProjectPageViewModel.deleteComment session expired")
                if (gen == generation) sessionExpirySignal.signal(expiryToken)
            } catch (e: Exception) {
                AppLog.error("ProjectPageViewModel.deleteComment error", e)
                failure = e.message ?: "Couldn't delete the comment"
            } finally {
                deletingIds.remove(comment.id)
            }
            if (failure != null && gen == generation) _postState.value = CommentPostState.Error(failure)
        }
    }

    /** Clears a [CommentPostState.Error] after the UI has shown it. */
    fun acknowledgePostError() {
        if (_postState.value is CommentPostState.Error) _postState.value = CommentPostState.Idle
    }

    /** Resets [CommentPostState.Posted] to Idle once the composer has cleared its text. */
    fun acknowledgePosted() {
        if (_postState.value is CommentPostState.Posted) _postState.value = CommentPostState.Idle
    }

    /** Refetches after an [ProjectPageState.Error]. No-op in other states. */
    fun retry() {
        val current = _state.value
        if (current is ProjectPageState.Error) load(current.link)
    }

    /**
     * Goes back one page. If an earlier project is on the stack, it shows again as the
     * user left it, with no fetch. If that page never finished loading, it loads. If no
     * page is left, the page closes. In-flight loads are ignored when they land.
     */
    fun dismiss() {
        generation++
        if (stack.isNotEmpty()) stack.removeLast()
        val previous = stack.lastOrNull()
        val snapshot = previous?.snapshot
        when {
            previous == null -> _state.value = ProjectPageState.Hidden
            snapshot != null -> restore(previous, snapshot)
            else -> load(previous.link)
        }
    }

    /** Closes the page and drops every stacked page. Use this for a deep link or logout. */
    fun close() {
        stack.clear()
        generation++
        _state.value = ProjectPageState.Hidden
    }

    override fun resetSession() {
        sessionExpirySignal.drain()
        sessionEpoch++
        close()
        _pattern.value = null
        _commentsState.value = ProjectCommentsState.Loading
        _postState.value = CommentPostState.Idle
        deletingIds.clear()
    }

    companion object {
        /** The most project pages kept for Back. The oldest are dropped past this. */
        const val MAX_STACK_DEPTH = 20

        /** Shown when a comment POST 403s — the token lacks the message-write scope. */
        const val COMMENT_PERMISSION_MESSAGE =
            "Log out and back in to enable commenting (your session predates comment permission)."

        /**
         * Shown when a comment DELETE 403s. Deliberately cause-neutral: a delete 403 can
         * mean either a missing scope or that the comment isn't the user's to remove, and
         * only the former is fixable by re-login (issue #197).
         */
        const val COMMENT_DELETE_FORBIDDEN_MESSAGE =
            "You don't have permission to delete this comment."
    }
}
