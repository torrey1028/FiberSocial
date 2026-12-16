package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.ProjectPhotoPickerHost
import com.myhobbyislearning.fibersocial.feed.TopicDetailRoute
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.blockUserEmailUri
import com.myhobbyislearning.fibersocial.moderation.reportPostEmailUri
import com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A topic's thread view. [groups] and [currentUsername] come from the feed's loaded state
 * (empty / null while it has none). [onClose] clears the caller's selected-topic flag;
 * [muteScope] and [blockScope] outlive this route so a write started just before Back is
 * not cancelled with it.
 */
@Composable
internal fun TopicRoute(
    viewModel: FeedScreenModel,
    topic: FeedItem,
    groups: List<Group>,
    currentUsername: String?,
    mutedTopicsStore: MutedTopicsStore?,
    blockedUsersStore: BlockedUsersStore?,
    muteScope: CoroutineScope,
    blockScope: CoroutineScope,
    onClose: () -> Unit,
) {
    val topicDetailState by viewModel.topicDetail.state.collectAsState()
    val replyState by viewModel.topicDetail.replyState.collectAsState()
    val deleteState by viewModel.topicDetail.deleteState.collectAsState()
    val editState by viewModel.topicDetail.editState.collectAsState()
    val reportState by viewModel.topicDetail.reportState.collectAsState()
    val replyAttachment by viewModel.replyImage.state.collectAsState()
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    val uriHandler = LocalUriHandler.current
    // Best-effort group permalink for the "report to app developer" email's post
    // link (issue #409): neither FeedItem nor Post carries a Ravelry permalink of
    // its own (see reportPostEmailUri), so this resolves it from whichever groups
    // are already loaded in the feed. Null just means the email body falls back to
    // identifying details instead of a clickable link.
    val groupPermalink = remember(topic.groupId, groups) {
        groups.firstOrNull { it.id == topic.groupId }?.permalink
    }
    // Per-topic reply mute (issue #338): load this topic's muted state, then persist a
    // toggle back to the dedicated store. Keyed on topic.id so re-entry reloads it.
    var topicMuted by remember(topic.id) { mutableStateOf(false) }
    LaunchedEffect(topic.id) {
        mutedTopicsStore?.let { topicMuted = topic.id in it.load() }
    }
    TopicDetailRoute(
        topic = topic,
        postsState = topicDetailState,
        isMuted = topicMuted,
        onToggleMute = {
            val store = mutedTopicsStore ?: return@TopicDetailRoute
            val nowMuted = !topicMuted
            topicMuted = nowMuted // optimistic; the store write follows
            muteScope.launch {
                // mutate(), not load()-then-save(): a background sync's retention
                // pruning can run concurrently, and separate load/save calls here
                // could race it and silently lose this toggle (or resurrect a mute
                // the sync just pruned).
                withContext(NonCancellable) {
                    store.mutate { current ->
                        if (nowMuted) current + topic.id else current - topic.id
                    }
                }
            }
        },
        replyState = replyState,
        onVote = { post, type -> viewModel.topicDetail.toggleVote(post, type) },
        onSendReply = { body -> viewModel.topicDetail.sendReply(topic.id, body) },
        onReplySent = { viewModel.topicDetail.acknowledgeReplySent() },
        onBack = {
            // An upload result that lands after leaving must not append into the
            // next topic's draft.
            viewModel.replyImage.reset()
            viewModel.projectPicker.dismiss()
            onClose()
        },
        // A reply bumps its topic to the top of the website's feed; refresh here so
        // the app catches up instead of showing stale ordering/last-reply data until
        // the next natural reload (issue #88). Skipped when the user merely browsed
        // and backed out, to avoid an unnecessary network call/spinner flash.
        onRefreshFeed = { viewModel.feed.refresh() },
        onRefresh = { viewModel.topicDetail.load(topic.id) },
        onLoadMore = { viewModel.topicDetail.loadMore() },
        onLoadUntil = { target -> viewModel.topicDetail.loadUntilPost(target) },
        // Leaving the thread: sync Ravelry's read marker to how far the user scrolled
        // and mirror it in the feed card's unread badge (issue #206).
        onMarkRead = { lastRead ->
            // The "Your Posts" dot re-check is sequenced behind the mark-read (issue
            // #350 part 2), not fired next to it: it is a GET that would race this
            // POST and, on winning, report the pre-read state.
            viewModel.topicDetail.markRead(topic.id, lastRead) {
                viewModel.feed.refreshDrawerUnreadAfterReading(topic.id)
            }
            viewModel.feed.markTopicReadUpTo(topic.id, lastRead)
        },
        currentUsername = currentUsername,
        deleteState = deleteState,
        onDeletePost = { post -> viewModel.topicDetail.deletePost(post) },
        onDeleteErrorShown = { viewModel.topicDetail.acknowledgeDeleteError() },
        editState = editState,
        onEditPost = { post, newBody -> viewModel.topicDetail.editPost(post, newBody) },
        onEditErrorShown = { viewModel.topicDetail.acknowledgeEditError() },
        reportState = reportState,
        onReportPost = { post -> viewModel.topicDetail.openReportDialog(post) },
        onSubmitReport = { reasonId, escalate, comment ->
            viewModel.topicDetail.submitReport(reasonId, escalate, comment)
        },
        onDismissReport = { viewModel.topicDetail.dismissReport() },
        onReportSent = { viewModel.topicDetail.acknowledgeReportSent() },
        // Secondary channel (issue #409): a private, pre-addressed email — same
        // mechanism as AboutScreen's onReportChildSafetyConcern — that the user still
        // has to send themself. Never auto-sent.
        onReportToDeveloper = { post ->
            uriHandler.openUri(reportPostEmailUri(topic, post, groupPermalink))
        },
        // Block a user (issue #410): the per-post overflow menu's second action.
        // blockedUsernames drives the reply list's instant filtering; onBlockUser
        // persists the block (and, if requested, opens the same drafts-only
        // notify-the-developer mailto as onReportToDeveloper above) after the
        // confirmation dialog TopicDetailScreen itself renders.
        blockedUsernames = blockedUsernames,
        onBlockUser = { post, notifyDeveloper ->
            val username = post.user?.username
            if (username != null) {
                blockScope.launch {
                    withContext(NonCancellable) { blockedUsersStore?.block(username) }
                }
                if (notifyDeveloper) {
                    uriHandler.openUri(blockUserEmailUri(username, topic, post, groupPermalink))
                }
            }
        },
        attachment = replyAttachment,
        onImagePicked = { uri -> viewModel.attachReplyImage(uri) },
        onAttachmentInserted = { viewModel.replyImage.acknowledgeInserted() },
        onPickFromProjects = currentUsername?.let { u -> { viewModel.projectPicker.open(u) } },
        // Restores the reply list's scroll position on re-entry (issue #243): opening a
        // project link from within a topic composes the project page over this route,
        // tearing TopicDetailScreen (and its rememberLazyListState) down; the ViewModel's
        // plain field is what survives to seed it back on return.
        initialScrollPosition = viewModel.topicDetail.scrollPositionFor(topic.id),
        onScrollPositionChanged = { index, offset ->
            viewModel.topicDetail.setScrollPosition(topic.id, index, offset)
        },
    )
    ProjectPhotoPickerHost(viewModel, target = viewModel.replyImage)
}
