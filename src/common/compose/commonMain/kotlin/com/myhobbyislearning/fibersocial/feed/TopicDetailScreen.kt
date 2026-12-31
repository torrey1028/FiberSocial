package com.myhobbyislearning.fibersocial.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.html.bodyDocument
import com.myhobbyislearning.fibersocial.feed.html.summaryDocument
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.feed.models.hasVoted
import com.myhobbyislearning.fibersocial.feed.models.sameUsername
import com.myhobbyislearning.fibersocial.feed.models.voteCount
import com.myhobbyislearning.fibersocial.moderation.BlockUserConfirmDialog
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.ui.AppBackHandler
import com.myhobbyislearning.fibersocial.ui.AuthorRow
import com.myhobbyislearning.fibersocial.ui.BackScaffold
import com.myhobbyislearning.fibersocial.ui.DeleteConfirmDialog
import com.myhobbyislearning.fibersocial.ui.DiscardDraftDialog
import com.myhobbyislearning.fibersocial.ui.ErrorText
import com.myhobbyislearning.fibersocial.ui.LoadMoreEffect
import com.myhobbyislearning.fibersocial.ui.MessageComposer
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.ui.SendingSpinner
import com.myhobbyislearning.fibersocial.ui.UiStrings
import kotlinx.coroutines.launch
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicDetailScreen(
    topic: FeedItem,
    postsState: TopicDetailState,
    onBack: () -> Unit,
    onVote: (Post, VoteType) -> Unit,
    currentUsername: Username? = null,
    deleteState: DeleteState = DeleteState.Idle,
    onDeletePost: (Post) -> Unit = {},
    onDeleteErrorShown: () -> Unit = {},
    editState: EditState = EditState.Idle,
    onEditPost: (Post, String) -> Unit = { _, _ -> },
    onEditErrorShown: () -> Unit = {},
    // Report a post (issue #409): the flag dialog's state, opening it for a post, its
    // reason-picker submission, dismissal, acknowledging a successful send, and the
    // secondary "report to app developer" email fallback.
    reportState: ReportState = ReportState.Idle,
    onReportPost: (Post) -> Unit = {},
    onSubmitReport: (reasonId: String, escalate: Boolean, comment: String) -> Unit = { _, _, _ -> },
    onDismissReport: () -> Unit = {},
    onReportSent: () -> Unit = {},
    onReportToDeveloper: (Post) -> Unit = {},
    // Block a user (issue #410): the per-post overflow menu's second action, offered
    // alongside Report (see the KDoc on ReplyItem.onBlock for why the menu was built to
    // make room for exactly this). onBlockUser fires after the confirmation dialog, with
    // whether the user also asked to notify the developer.
    blockedUsernames: Set<Username> = emptySet(),
    onBlockUser: (post: Post, notifyDeveloper: Boolean) -> Unit = { _, _ -> },
    replyState: ReplyState = ReplyState.Idle,
    onSendReply: (String) -> Unit = {},
    onReplySent: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    // Loads forward pages until the given post number is present, so "jump to last read"
    // can reach a target deep in a long thread that isn't loaded yet (issue #205).
    onLoadUntil: (Int) -> Unit = {},
    // Called with the furthest post number the user scrolled to, as they leave the thread
    // (issue #206) — drives the read-marker sync and the feed card's unread badge.
    onMarkRead: (Int) -> Unit = {},
    // Whether reply notifications for this topic are muted, and a toggle for it (issue
    // #338). Muting silences the notification only — the topic still shows in My Posts
    // with unread badges. The overflow item is offered regardless of unread state.
    isMuted: Boolean = false,
    onToggleMute: () -> Unit = {},
    attachment: ImageAttachmentState = ImageAttachmentState.Idle,
    onImagePicked: (String) -> Unit = {},
    onAttachmentInserted: () -> Unit = {},
    onPickFromProjects: (() -> Unit)? = null,
    // Where to seed the reply list's scroll position on (re)entry, and where to report it
    // as the user scrolls (issue #243). Sourced from TopicDetailViewModel, which survives
    // this composable being torn down and recomposed — e.g. while a tapped project link's
    // page is shown over it — unlike a plain `rememberLazyListState()` here would.
    initialScrollPosition: ScrollPosition = ScrollPosition.TOP,
    initialReplyDraft: String = "",
    onReplyDraftChanged: (String) -> Unit = {},
    onScrollPositionChanged: (index: Int, offset: Int) -> Unit = { _, _ -> },
) {
    var pendingDelete by remember { mutableStateOf<Post?>(null) }
    pendingDelete?.let { post ->
        DeleteConfirmDialog(
            itemLabel = "post",
            container = "topic",
            onConfirm = { onDeletePost(post) },
            onDismiss = { pendingDelete = null },
        )
    }
    if (deleteState is DeleteState.Error) {
        PostActionErrorDialog(
            title = "Couldn't delete the post",
            message = deleteState.message,
            onDismiss = onDeleteErrorShown,
        )
    }
    // Report a post (issue #409): the report dialog covers Loading/Ready/LoadError (see
    // ReportPostDialog); a successful send instead shows a separate one-shot confirmation,
    // matching PostActionErrorDialog's shape for the failure side of other post actions.
    val reportedPost = when (val r = reportState) {
        is ReportState.LoadingForm -> r.post
        is ReportState.Ready -> r.post
        is ReportState.LoadError -> r.post
        else -> null
    }
    if (reportedPost != null) {
        ReportPostDialog(
            state = reportState,
            onSubmit = onSubmitReport,
            onReportToDeveloper = { onReportToDeveloper(reportedPost) },
            onDismiss = onDismissReport,
        )
    }
    if (reportState is ReportState.Sent) {
        ReportSentDialog(onDismiss = onReportSent)
    }
    // Block a user (issue #410): local dialog state, mirroring pendingDelete above —
    // blocking has no network call and no loading/error states of its own, unlike Report,
    // so it doesn't need a ViewModel-driven state machine the way ReportPostDialog does.
    var pendingBlockPost by remember { mutableStateOf<Post?>(null) }
    pendingBlockPost?.let { post ->
        val username = post.user?.username
        if (username != null) {
            BlockUserConfirmDialog(
                username = username,
                onConfirm = { notifyDeveloper -> onBlockUser(post, notifyDeveloper) },
                onDismiss = { pendingBlockPost = null },
            )
        }
    }

    // Pull-to-refresh calls onRefresh(); the view model keeps the loaded posts in its state
    // with `refreshing` set, so the reply thread stays on screen under the compact pull
    // spinner instead of giving way to the mid-list loading indicator.

    // Read-marker and jump state (issues #206, #257, #309). The list state is hoisted here, not
    // created inside the Scaffold, because the back handlers below read the furthest-seen mark.
    // Seeded from the ViewModel (issue #243) so a re-entry after the composable was torn down
    // (e.g. a project page shown over it) lands back where the user left off instead of at the
    // top. rememberLazyListState only reads these initial* values on first composition.
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollPosition.index,
        initialFirstVisibleItemScrollOffset = initialScrollPosition.offset,
    )
    val loaded = postsState as? TopicDetailState.Loaded
    val jump = rememberTopicJumpState(listState, topic, loaded, onLoadUntil)
    // Every way out of the thread (system back, top-bar arrow) syncs the marker first.
    val handleBack: () -> Unit = {
        onMarkRead(jump.furthestSeen)
        onBack()
    }
    // Hoisted: the editor replaces the whole thread (and its ReplyComposer), and leaving
    // the composition disposes its state (rememberSaveable does not restore across
    // leave/re-enter) — an in-progress reply draft must survive a quick edit.
    // Seeded from the host (initialReplyDraft) because a profile or project page shown over
    // the topic also leaves the composition, and the host's copy is what survives that.
    var replyDraft by rememberSaveable(topic.id) { mutableStateOf(initialReplyDraft) }
    // After process death the saved text returns but the host's copy does not: report it
    // once, so a profile page opened before the next keystroke does not lose it.
    LaunchedEffect(topic.id) {
        if (replyDraft != initialReplyDraft) onReplyDraftChanged(replyDraft)
    }
    var showDiscardConfirm by rememberSaveable { mutableStateOf(false) }
    // Typed text is a draft; a reply that is going out or has gone out is not (Sent is the
    // frame before the composer clears its text), so Sending and Sent skip the ask.
    val attemptBack: () -> Unit = {
        if (replyDraft.isNotBlank() &&
            replyState !is ReplyState.Sending && replyState !is ReplyState.Sent
        ) {
            showDiscardConfirm = true
        } else {
            handleBack()
        }
    }
    // The system back button must mirror the top-bar back arrow instead of
    // finishing the activity (issue #38).
    AppBackHandler(onBack = attemptBack)

    // The post currently being edited, if any. Drives the full-screen editor (below)
    // instead of a modal dialog. Saveable as an ID so the editor (and its draft) survives
    // rotation; resolving through the loaded posts also auto-dismisses it if the post
    // vanishes. A refresh keeps the loaded state (see above), so it doesn't yank the open
    // editor off screen.
    var editingPostId by rememberSaveable { mutableStateOf<Long?>(null) }
    val editingPost = (postsState as? TopicDetailState.Loaded)
        ?.posts?.firstOrNull { it.id == editingPostId }

    // A reply to a partly loaded topic is not in the list yet. Without a message the user
    // sees only an empty composer and may send it again. The message is launched in its own
    // scope: replyState flips to Idle at once, which would cancel an effect keyed on it.
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    LaunchedEffect(replyState) {
        if (replyState is ReplyState.Sent && replyState.offscreen) {
            snackbarScope.launch { snackbarHostState.showSnackbar(REPLY_OFFSCREEN_MESSAGE) }
        }
    }

    // Editing takes the whole screen (below the top bar, above the keyboard) instead of a
    // bar docked at the bottom. The thread is left out of the composition, so its reply
    // field is not reachable while editing. Its scroll position (listState) and the reply
    // draft are hoisted above, so both come back when the edit closes. The editor registers
    // its own back handler, so Back closes the edit first.
    val editing = editingPost
    if (editing != null) {
        EditPostScreen(
            post = editing,
            editState = editState,
            onSave = { newBody -> onEditPost(editing, newBody) },
            onClose = {
                onEditErrorShown()
                editingPostId = null
            },
        )
        return
    }

    if (showDiscardConfirm) {
        DiscardDraftDialog(
            title = UiStrings.DISCARD_REPLY_TITLE,
            message = UiStrings.DRAFT_WILL_BE_LOST,
            onDiscard = { showDiscardConfirm = false; handleBack() },
            onKeepEditing = { showDiscardConfirm = false },
            modifier = Modifier.testTag(REPLY_DISCARD_TAG),
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(topic.groupName) },
                navigationIcon = {
                    IconButton(onClick = attemptBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = UiStrings.BACK)
                    }
                },
                actions = {
                    var menuOpen by remember { mutableStateOf(false) }
                    // "Mark all as read" (issue #227) is only offered while something is
                    // still unread and not already cleared; the mute toggle (issue #338)
                    // is always offered, so the overflow button is always present.
                    val showMarkAllRead = topic.unreadCount > 0 && !jump.markedAllRead
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = UiStrings.MORE_OPTIONS)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (showMarkAllRead) {
                            DropdownMenuItem(
                                text = { Text("Mark all as read") },
                                onClick = {
                                    menuOpen = false
                                    onMarkRead(topic.postCount)
                                    jump.markedAllRead = true
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (isMuted) UiStrings.UNMUTE_NOTIFICATIONS else UiStrings.MUTE_NOTIFICATIONS) },
                            onClick = {
                                menuOpen = false
                                onToggleMute()
                            },
                        )
                    }
                },
            )
        },
        bottomBar = {
            ReplyComposer(
                text = replyDraft,
                onTextChange = {
                    replyDraft = it
                    onReplyDraftChanged(it)
                },
                replyState = replyState,
                onSend = onSendReply,
                onSent = onReplySent,
                attachment = attachment,
                onImagePicked = onImagePicked,
                onAttachmentInserted = onAttachmentInserted,
                onPickFromProjects = onPickFromProjects,
            )
        },
    ) { padding ->
        LaunchedEffect(listState) {
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .collect { (index, offset) -> onScrollPositionChanged(index, offset) }
        }
        // Load the next page as the user nears the end of the thread (issue #202). The
        // ViewModel no-ops unless there's actually more to load and none is already in
        // flight, so firing a little early (within a few items) just keeps scrolling smooth.
        LoadMoreEffect(
            listState = listState,
            hasMore = loaded?.hasMore == true,
            loading = loaded?.isLoadingMore != false,
            threshold = 2,
            onLoadMore = onLoadMore,
            requireItems = true,
        )
        // Whether the FAB below is showing its two-way chooser (issue #309 follow-up:
        // "last read" and "newest" are distinct destinations, both potentially useful
        // regardless of read state — a single entry point that expands into a choice keeps
        // only one control on screen at once rather than two competing floating buttons).
        var jumpMenuExpanded by remember(topic.id) { mutableStateOf(false) }
        val showJump = jump.showJump
        val showJumpToNewest = jump.showJumpToNewest
        Box(modifier = Modifier.padding(padding)) {
        PullToRefreshBox(
            refreshing = loaded?.refreshing == true,
            onRefresh = onRefresh,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // Extra bottom room while either jump FAB floats over the list (issue #255
                // follow-up): without it, the FAB visually sits on top of the last couple
                // of posts, and a scroll gesture starting on that overlapped area doesn't
                // reach the LazyColumn — it can register as a tap on the FAB instead,
                // firing an unwanted jump back to the target mid-scroll.
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = if (showJump || showJumpToNewest) 96.dp else 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item(key = "header") {
                    Text(topic.title, style = MaterialTheme.typography.titleLarge)
                    // The topic's author-written summary belongs with the title.
                    if (topic.bodySummaryHtml.isNotBlank() || topic.bodySummary.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        PostBody(document = remember(topic) { topic.summaryDocument() })
                    }
                    Spacer(Modifier.height(12.dp))
                    AuthorRow(
                        avatarUrl = topic.author.avatarUrl,
                        username = topic.author.username.takeUnless { it == UNKNOWN_AUTHOR_USERNAME },
                        nameStyle = MaterialTheme.typography.labelMedium,
                        avatarSize = 32.dp,
                        timestamp = topic.lastPostAt,
                    )
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "💬 ${topic.postCount} ${if (topic.postCount == 1) "post" else "posts"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }

                when (postsState) {
                    is TopicDetailState.Loading -> item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }
                    is TopicDetailState.Error -> item(key = "error") {
                        Text(
                            text = "Couldn't load replies. Check your connection and try again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                    // Blocked authors' posts are filtered out here — fully hidden, not
                    // greyed or collapsed, per Apple's "removed from view" requirement
                    // (issue #410). blockedUsernames is collected from BlockedUsersStore's
                    // StateFlow at the call site, so a block/unblock while this thread is
                    // open takes effect on the very next recomposition, no refresh needed.
                    // Not `remember`-cached: the LazyListScope content block this sits in
                    // (like item/items' own list/key arguments) is a plain, non-@Composable
                    // lambda — LazyColumn defers actual composition to the per-item lambdas
                    // below — so a memoizing composable call isn't reachable here, and
                    // isn't needed either: filtering a post page is cheap enough to just
                    // recompute on every recomposition of this block.
                    is TopicDetailState.Loaded -> {
                    val visiblePosts = filterBlockedPosts(postsState.posts, blockedUsernames)
                    items(visiblePosts, key = { it.id }) { post ->
                        val mine = sameUsername(post.user?.username, currentUsername)
                        ReplyItem(
                            post = post,
                            onVote = { type -> onVote(post, type) },
                            canDelete = mine,
                            deleting = (deleteState as? DeleteState.Deleting)?.postId == post.id,
                            onDelete = { pendingDelete = post },
                            // Optimistic: show edit when Ravelry says editable OR hasn't decided
                            // yet (null on a just-created post). Only an explicit false hides it.
                            // See Post.editable and issue #82 for the non-editable-null 403 gap.
                            canEdit = mine && post.editable != false,
                            saving = (editState as? EditState.Saving)?.postId == post.id,
                            // One delete at a time (the ViewModel enforces it): while a
                            // delete is in flight, other posts' actions are disabled
                            // instead of silently dropping taps.
                            actionsEnabled = deleteState !is DeleteState.Deleting,
                            onEdit = {
                                // Opening (or switching) the bar consumes any stale error —
                                // post A's failure must not render inside post B's bar.
                                onEditErrorShown()
                                editingPostId = post.id
                            },
                            onReport = { onReportPost(post) },
                            // Only offered when the post actually has an author to block (an
                            // unattributed post has no username BlockedUsersStore could ever
                            // act on) and isn't the viewer's own post — blocking yourself
                            // would hide every topic/reply you've ever posted from your own
                            // feed, the same self-block gate UserProfileScreen applies.
                            onBlock = if (!mine) post.user?.username?.let { { pendingBlockPost = post } } else null,
                        )
                        HorizontalDivider()
                    }
                    }
                }

                // Bottom-of-thread affordance (issue #202): a spinner while the next page
                // loads, then a one-time "all caught up" marker once the newest post is in.
                if (postsState is TopicDetailState.Loaded && postsState.posts.isNotEmpty()) {
                    item(key = "footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                postsState.isLoadingMore ->
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                !postsState.hasMore -> Text(
                                    text = UiStrings.ALL_CAUGHT_UP,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        // Single entry point for both jump destinations (issue #309 follow-up): tapping it
        // opens a chooser rather than jumping directly, so only one control ever floats
        // over the list — "last read" and "newest" only ever differ for the WHOLE time
        // you're catching up on a thread, not occasionally, so two simultaneously-visible
        // buttons read as permanently cluttered/competing rather than clarifying anything.
        if (showJump || showJumpToNewest) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
            ) {
                // isJumping is included (not just the two pending flags) so the menu can't
                // be reopened while either destination's "scroll now" branch is still
                // animating — that branch never sets pendingJump/pendingJumpToNewest, only
                // isJumping, so without this a second tap mid-animation could still race
                // the first jump's scroll on the same LazyListState.
                val pending = jump.isBusy
                FloatingActionButton(
                    onClick = { if (!pending) jumpMenuExpanded = true },
                    // The spinner shown while pending has no contentDescription of its own
                    // (it's not a distinct action, just a busy state of this one button),
                    // so a stable tag is what lets a test find/tap this FAB reliably
                    // regardless of which of the two states it's currently rendering.
                    modifier = Modifier.testTag("JumpFab"),
                ) {
                    if (pending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Jump")
                    }
                }
                DropdownMenu(
                    expanded = jumpMenuExpanded,
                    onDismissRequest = { jumpMenuExpanded = false },
                    // DropdownMenu's default position starts flush with its anchor's LEFT
                    // edge and grows rightward, so anchored to the (56.dp-wide) FAB alone
                    // it renders well off to the right of it rather than centered. Nudges
                    // it left by roughly (typical menu width − FAB width) / 2 so it reads
                    // as centered under the arrow instead. Static/approximate rather than
                    // measured — the two menu items are fixed, known strings, not
                    // arbitrary-length content, so a tuned constant is a reasonable
                    // trade-off against the complexity of measuring the popup's actual
                    // rendered width. Re-tune if the item labels ever change meaningfully.
                    offset = DpOffset(x = (-40).dp, y = 0.dp),
                ) {
                    if (showJump) {
                        DropdownMenuItem(
                            text = { Text("Jump to last read") },
                            onClick = {
                                jumpMenuExpanded = false
                                jump.jumpToLastRead()
                            },
                        )
                    }
                    if (showJumpToNewest) {
                        DropdownMenuItem(
                            text = { Text("Jump to newest") },
                            onClick = {
                                jumpMenuExpanded = false
                                jump.jumpToNewest()
                            },
                        )
                    }
                }
            }
        }
        }
    }
}

/**
 * Purely client-side block filter (issue #410), mirroring the feed's block filter: no new
 * API call, just hides posts whose author is on the local blocked-users list. Compared
 * case-insensitively via [containsUsername]. A post with no known author ([Post.user]
 * `null`) is never filtered — there's no username to have blocked.
 */
internal fun filterBlockedPosts(posts: List<Post>, blockedUsernames: Set<Username>): List<Post> =
    posts.filterNot { blockedUsernames.containsUsername(it.user?.username) }

@Composable
internal fun ReplyItem(
    post: Post,
    onVote: (VoteType) -> Unit,
    canDelete: Boolean = false,
    deleting: Boolean = false,
    onDelete: () -> Unit = {},
    canEdit: Boolean = false,
    saving: Boolean = false,
    actionsEnabled: Boolean = true,
    onEdit: () -> Unit = {},
    // Report a post (issue #409): a minimal per-post overflow menu, offered on every
    // post (own or not — objectionable content isn't limited to other people's posts,
    // and Apple's requirement is a flag mechanism, not one gated on authorship). Built
    // as a DropdownMenu rather than a bare icon so #410 (block user) can add a second
    // item to the same menu later instead of accumulating more inline icon buttons.
    onReport: () -> Unit = {},
    // Block a user (issue #410): the second item in that same overflow menu. Null (not a
    // false/no-op lambda) when the post has no known author to block, so there's no way
    // to render an enabled item with nothing behind it — see the call site.
    onBlock: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                AuthorRow(
                    avatarUrl = post.user?.avatarUrl,
                    username = post.user?.username,
                    nameStyle = MaterialTheme.typography.labelMedium,
                    avatarSize = 32.dp,
                    timestamp = post.createdAt,
                )
            }
            if (deleting || saving) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                if (canEdit) {
                    IconButton(onClick = onEdit, enabled = actionsEnabled) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = UiStrings.EDIT_POST,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (canDelete) {
                    IconButton(onClick = onDelete, enabled = actionsEnabled) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete post",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                var overflowOpen by remember { mutableStateOf(false) }
                IconButton(onClick = { overflowOpen = true }, enabled = actionsEnabled) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "More post options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(UiStrings.REPORT_POST) },
                        onClick = {
                            overflowOpen = false
                            onReport()
                        },
                    )
                    onBlock?.let { block ->
                        DropdownMenuItem(
                            text = { Text("Block user") },
                            onClick = {
                                overflowOpen = false
                                block()
                            },
                        )
                    }
                }
            }
        }
        if (post.body.isNotBlank() || post.bodyHtml.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            PostBody(document = remember(post) { post.bodyDocument() })
        }
        Spacer(Modifier.height(8.dp))
        VoteRow(post = post, onVote = onVote)
    }
}

/**
 * Full-screen editor for one of the user's own posts, shown in place of the topic while a
 * post is being edited. A top bar (below the status bar) carries back and save, and the text field
 * fills the rest of the screen above the keyboard, so a long post is readable and the
 * selection toolbar has room below the status bar. This is the layout of
 * [NewTopicScreen]. Auto-closes once the save for this post succeeds; on failure it stays
 * open with the edited text preserved and an inline error.
 */
@Composable
private fun EditPostScreen(
    post: Post,
    editState: EditState,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var text by rememberSaveable(post.id) { mutableStateOf(post.body) }
    val saving = editState is EditState.Saving && editState.postId == post.id
    val error = editState is EditState.Error
    val saveFailedText = "Couldn't save your edit. Try again."
    val focusRequester = remember { FocusRequester() }

    // Close only when this post's save completes (Saving -> Idle). An Error keeps
    // the screen open. Keyed by post: leftover true from post A's in-flight save would
    // otherwise instantly close post B's freshly-opened screen (and A's later completion
    // would close whatever screen is open).
    val wasSaving = remember(post.id) { mutableStateOf(false) }
    LaunchedEffect(saving, error) {
        if (wasSaving.value && !saving && !error) onClose()
        if (saving) wasSaving.value = true
    }
    LaunchedEffect(post.id) { runCatching { focusRequester.requestFocus() } }

    var showDiscardConfirm by rememberSaveable { mutableStateOf(false) }
    // Only a real change is a draft: opening the editor and leaving, or putting the text back
    // as it was, loses nothing. An emptied field is not a draft either (Save is off for it).
    val hasDraft = text.isNotBlank() && text.trim() != post.body.trim()
    val attemptBack = { if (hasDraft) showDiscardConfirm = true else onClose() }

    if (showDiscardConfirm) {
        DiscardDraftDialog(
            title = "Discard this edit?",
            message = UiStrings.DRAFT_WILL_BE_LOST,
            onDiscard = { showDiscardConfirm = false; onClose() },
            onKeepEditing = { showDiscardConfirm = false },
            modifier = Modifier.testTag(EDIT_DISCARD_TAG),
        )
    }

    BackScaffold(
        title = UiStrings.EDIT_POST,
        onBack = attemptBack,
        backEnabled = !saving,
        actions = {
            if (saving) {
                SendingSpinner()
            } else {
                IconButton(
                    onClick = { onSave(text) },
                    // Also gated on the global Saving state: the ViewModel runs one
                    // edit at a time and would silently drop a second post's save.
                    enabled = text.isNotBlank() && text.trim() != post.body.trim() &&
                        editState !is EditState.Saving,
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Save edit")
                }
            }
        },
    ) { padding ->
        // imePadding after the scaffold padding, as on the new-topic screen: the field
        // shrinks above the keyboard instead of the whole screen being pushed up.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (error) {
                ErrorText(
                    text = (editState as? EditState.Error)?.message
                        ?.ifBlank { saveFailedText }
                        ?: saveFailedText,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Editing") },
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .testTag(EDIT_FIELD_TAG),
            )
        }
    }
}

/** Test tag of the discard confirmation on the topic screen (an unsent reply). */
internal const val REPLY_DISCARD_TAG = "ReplyDiscardConfirm"

/** Test tag of the discard confirmation on the edit screen. */
internal const val EDIT_DISCARD_TAG = "EditDiscardConfirm"

/** Test tag of the text field on the edit screen. */
internal const val EDIT_FIELD_TAG = "EditPostField"

/** One-shot modal for a failed post operation; shows the real failure reason. */
@Composable
private fun PostActionErrorDialog(title: String, message: String, onDismiss: () -> Unit) {
    OneShotDialog(
        title = title,
        message = message.ifBlank { "Check your connection and try again." },
        onDismiss = onDismiss,
    )
}

@Composable
private fun VoteRow(post: Post, onVote: (VoteType) -> Unit) {
    // Declutter (issue #219): only reactions that already have votes are shown; the rest
    // hide behind a [+] that expands them so the user can add a new reaction type. Order
    // is always VoteType.entries, so the visible reactions keep their usual arrangement.
    // When every type already has votes there's nothing to hide, so no [+] appears.
    var expanded by remember(post.id) { mutableStateOf(false) }
    val hasHidden = VoteType.entries.any { post.voteCount(it) == 0 }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VoteType.entries.forEach { type ->
            val count = post.voteCount(type)
            if (count > 0 || expanded) {
                VoteButton(
                    emoji = VOTE_TYPE_EMOJI.getValue(type),
                    name = voteTypeLabel(type),
                    count = count,
                    voted = post.hasVoted(type),
                    onClick = {
                        onVote(type)
                        // A freshly added reaction becomes a visible one — collapse the
                        // picker so the row settles back to just the used reactions + [+].
                        if (count == 0) expanded = false
                    },
                )
            }
        }
        if (hasHidden) {
            AddReactionButton(expanded = expanded, onClick = { expanded = !expanded })
        }
    }
}

/** The [+]/[×] pill that reveals or hides the not-yet-used reactions (issue #219). */
@Composable
private fun AddReactionButton(expanded: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Icon(
            imageVector = if (expanded) Icons.Default.Close else Icons.Default.Add,
            contentDescription = if (expanded) "Hide reactions" else "Add a reaction",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Reaction name for screen readers, e.g. "Love" for [VoteType.LOVE]. */
internal fun voteTypeLabel(type: VoteType): String =
    type.name.lowercase().replaceFirstChar { it.uppercase() }

@Composable
private fun VoteButton(emoji: String, name: String, count: Int, voted: Boolean, onClick: () -> Unit) {
    val background = if (voted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val contentColor = if (voted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            // The emoji alone says nothing to a screen reader: name the reaction and give the count.
            .semantics {
                contentDescription = if (count > 0) "$name, $count" else name
                selected = voted
            }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text = emoji, style = MaterialTheme.typography.labelMedium)
        if (count > 0) {
            Spacer(Modifier.width(4.dp))
            Text(text = count.toString(), style = MaterialTheme.typography.labelSmall, color = contentColor)
        }
    }
}

/**
 * Text field + send button pinned below the reply thread. Keeps its text on failure
 * so nothing is lost; clears it only once the reply is confirmed [ReplyState.Sent].
 */
@Composable
internal fun ReplyComposer(
    replyState: ReplyState,
    onSend: (String) -> Unit,
    onSent: () -> Unit,
    // Hoisted by the screen so the draft survives the composer being swapped out
    // for the editor (swapping the thread out disposes composition state).
    text: String,
    onTextChange: (String) -> Unit,
    attachment: ImageAttachmentState = ImageAttachmentState.Idle,
    onImagePicked: (String) -> Unit = {},
    onAttachmentInserted: () -> Unit = {},
    onPickFromProjects: (() -> Unit)? = null,
) {
    val sending = replyState is ReplyState.Sending

    LaunchedEffect(replyState) {
        if (replyState is ReplyState.Sent) {
            onTextChange("")
            onSent()
        }
    }

    InsertAttachmentEffect(
        attachment = attachment,
        onInsert = { onTextChange(appendImageMarkdown(text, it)) },
        onInserted = onAttachmentInserted,
    )

    Surface(tonalElevation = 3.dp) {
        MessageComposer(
            text = text,
            onTextChange = onTextChange,
            sending = sending,
            placeholder = "Write a reply…",
            sendContentDescription = "Send reply",
            onSend = { onSend(text) },
            // imePadding keeps the composer above the on-screen keyboard while typing.
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            errorTexts = listOfNotNull(
                (replyState as? ReplyState.Error)?.message?.ifBlank { "Couldn't post your reply. Try again." },
                (attachment as? ImageAttachmentState.Error)?.message,
            ),
            // Gated on the upload too: sending mid-upload would post without the image
            // and the markdown would land in the cleared draft.
            sendEnabled = text.isNotBlank() && attachment !is ImageAttachmentState.Uploading,
            leading = {
                AttachImageButton(
                    attachment = attachment,
                    enabled = !sending,
                    onImagePicked = onImagePicked,
                    onPickFromProjects = onPickFromProjects,
                )
            },
        )
    }
}

/** Snackbar text for a reply that went out but is not in the loaded list yet. */
internal const val REPLY_OFFSCREEN_MESSAGE = "Reply posted. It appears at the end of the topic."
