package com.myhobbyislearning.fibersocial.feed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.projects.ProjectPhotoPickerDialog

/**
 * Wraps [TopicDetailScreen] with tracking of whether a reply was successfully sent during
 * this visit to the topic. If so, navigating back also invokes [onRefreshFeed] so the feed
 * catches up with the new latest-reply/bump-to-top the website would show (issue #88).
 *
 * The refresh is skipped when the user only browsed the thread and backed out without
 * replying, so a plain back-navigation doesn't trigger an unnecessary network call/spinner
 * flash on the feed.
 */
@Composable
internal fun TopicDetailRoute(
    topic: FeedItem,
    postsState: TopicDetailState,
    replyState: ReplyState,
    onVote: (Post, VoteType) -> Unit,
    onSendReply: (String) -> Unit,
    onReplySent: () -> Unit,
    onBack: () -> Unit,
    onRefreshFeed: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit = {},
    onLoadUntil: (Int) -> Unit = {},
    onMarkRead: (Int) -> Unit = {},
    isMuted: Boolean = false,
    onToggleMute: () -> Unit = {},
    currentUsername: Username? = null,
    deleteState: DeleteState = DeleteState.Idle,
    onDeletePost: (Post) -> Unit = {},
    onDeleteErrorShown: () -> Unit = {},
    editState: EditState = EditState.Idle,
    onEditPost: (Post, String) -> Unit = { _, _ -> },
    onEditErrorShown: () -> Unit = {},
    reportState: ReportState = ReportState.Idle,
    onReportPost: (Post) -> Unit = {},
    onSubmitReport: (reasonId: String, escalate: Boolean, comment: String) -> Unit = { _, _, _ -> },
    onDismissReport: () -> Unit = {},
    onReportSent: () -> Unit = {},
    onReportToDeveloper: (Post) -> Unit = {},
    blockedUsernames: Set<Username> = emptySet(),
    onBlockUser: (post: Post, notifyDeveloper: Boolean) -> Unit = { _, _ -> },
    attachment: ImageAttachmentState = ImageAttachmentState.Idle,
    onImagePicked: (String) -> Unit = {},
    onAttachmentInserted: () -> Unit = {},
    onPickFromProjects: (() -> Unit)? = null,
    initialScrollPosition: ScrollPosition = ScrollPosition.TOP,
    initialReplyDraft: String = "",
    onReplyDraftChanged: (String) -> Unit = {},
    onScrollPositionChanged: (index: Int, offset: Int) -> Unit = { _, _ -> },
) {
    // ReplyState is transient — it flips Sent -> Idle again as soon as the composer
    // acknowledges it (see ReplyComposer/acknowledgeReplySent) — so whether a reply went
    // out has to be latched here rather than read directly off replyState at onBack time.
    // Updated inline during composition, not via LaunchedEffect: an effect only runs in a
    // later apply-changes phase, leaving a window where onBack (composed in the same pass
    // that observed Sent) could read the not-yet-updated latch if back-navigation happens
    // before that effect gets a chance to run.
    var repliedThisVisit by remember { mutableStateOf(false) }
    repliedThisVisit = trackReplySent(repliedThisVisit, replyState)
    TopicDetailScreen(
        topic = topic,
        postsState = postsState,
        onBack = {
            if (repliedThisVisit) onRefreshFeed()
            onBack()
        },
        onVote = onVote,
        replyState = replyState,
        onSendReply = onSendReply,
        onReplySent = onReplySent,
        onRefresh = onRefresh,
        onLoadMore = onLoadMore,
        onLoadUntil = onLoadUntil,
        onMarkRead = onMarkRead,
        isMuted = isMuted,
        onToggleMute = onToggleMute,
        currentUsername = currentUsername,
        deleteState = deleteState,
        onDeletePost = onDeletePost,
        onDeleteErrorShown = onDeleteErrorShown,
        editState = editState,
        onEditPost = onEditPost,
        onEditErrorShown = onEditErrorShown,
        reportState = reportState,
        onReportPost = onReportPost,
        onSubmitReport = onSubmitReport,
        onDismissReport = onDismissReport,
        onReportSent = onReportSent,
        onReportToDeveloper = onReportToDeveloper,
        blockedUsernames = blockedUsernames,
        onBlockUser = onBlockUser,
        attachment = attachment,
        onImagePicked = onImagePicked,
        onAttachmentInserted = onAttachmentInserted,
        onPickFromProjects = onPickFromProjects,
        initialScrollPosition = initialScrollPosition,
        initialReplyDraft = initialReplyDraft,
        onReplyDraftChanged = onReplyDraftChanged,
        onScrollPositionChanged = onScrollPositionChanged,
    )
}

/**
 * Renders the pick-a-project-photo dialog for whichever composer is on screen and
 * routes the picked photo's markdown into that composer's attachment flow ([target]).
 * The dialog state lives in [FeedScreenModel.projectPicker]; only one composer
 * is ever visible at a time, so a single picker instance is safe to share.
 */
@Composable
internal fun ProjectPhotoPickerHost(viewModel: FeedScreenModel, target: ImageAttachmentViewModel) {
    val pickerState by viewModel.projectPicker.state.collectAsState()
    ProjectPhotoPickerDialog(
        state = pickerState,
        onProjectSelected = { viewModel.projectPicker.selectProject(it) },
        onPhotoPicked = { project, photo ->
            viewModel.projectPicker.markdownFor(project, photo)?.let { target.insertExisting(it) }
            viewModel.projectPicker.dismiss()
        },
        onBackToProjects = { viewModel.projectPicker.backToProjects() },
        onDismiss = { viewModel.projectPicker.dismiss() },
    )
}

/**
 * Pure decision function backing [TopicDetailRoute]'s latch: once a reply has been sent
 * during a visit, it stays "true" regardless of later [replyState] transitions (e.g. the
 * Sent -> Idle flip that follows acknowledgement) until the composable is torn down.
 */
internal fun trackReplySent(repliedThisVisit: Boolean, replyState: ReplyState): Boolean =
    repliedThisVisit || replyState is ReplyState.Sent
