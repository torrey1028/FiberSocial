package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.messages.MessageReportTarget
import com.myhobbyislearning.fibersocial.messages.MessageThread
import com.myhobbyislearning.fibersocial.messages.MessageThreadActions
import com.myhobbyislearning.fibersocial.messages.NewMessageScreen
import com.myhobbyislearning.fibersocial.messages.MessageThreadScreen
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.OpenThreadState
import com.myhobbyislearning.fibersocial.messages.ReplyContext
import com.myhobbyislearning.fibersocial.messages.matchesRoot
import com.myhobbyislearning.fibersocial.messages.replySubject
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel

/**
 * The message composer (issue #374): a new conversation ([replyingToRootId] null) or a
 * reply. It sits ABOVE the open thread in FeedScreen's order on purpose, because a reply is
 * composed from inside a thread. [onLeave] clears the caller's composer flags; the compose
 * state reset follows it.
 */
@Composable
internal fun MessageComposerRoute(
    viewModel: FeedScreenModel,
    openMessageThread: OpenThreadState?,
    replyingToRootId: Long?,
    lockedRecipient: UserSearchResult?,
    onLeave: () -> Unit,
) {
    val sendState by viewModel.messages.sendState.collectAsState()
    val recipientSearch by viewModel.messages.recipientSearch.collectAsState()
    // matchesRoot: a regroup while the composer is open can give the conversation an
    // older root, and the composer still holds the rootId it opened with.
    val replyThread = replyingToRootId?.let { rootId ->
        openMessageThread?.thread?.takeIf { it.matchesRoot(rootId) }
    }
    // Leaves the composer without sending; the reply case lands back on its thread,
    // which is still open behind this.
    val leaveComposer = {
        onLeave()
        viewModel.messages.resetCompose()
    }
    NewMessageScreen(
        sendState = sendState,
        searchState = recipientSearch,
        onQueryChange = { viewModel.messages.searchRecipients(it) },
        onSend = { recipient, subject, bodyText ->
            if (replyingToRootId != null) {
                // reply.json, never create.json — see MessagesViewModel.sendReply.
                viewModel.messages.sendReply(replyingToRootId, bodyText)
            } else {
                // Non-null by construction: Send is disabled until a recipient is
                // committed from the picker, and a typed name is never a recipient.
                recipient?.let { viewModel.messages.sendNewMessage(it.username, subject, bodyText) }
            }
        },
        onSent = {
            leaveComposer()
            viewModel.messages.acknowledgeSent()
        },
        onBack = leaveComposer,
        // Null for the FAB entry, which searches; non-null only for the profile entry
        // (issue #373). Ignored in reply mode, which fixes the recipient its own way.
        lockedRecipient = lockedRecipient,
        replyTo = replyThread?.let {
            ReplyContext(
                counterpartName = it.counterpart?.username?.value?.takeIf { name -> name.isNotBlank() }
                    ?: "this conversation",
                subject = replySubject(it.subject),
            )
        },
    )
}

/**
 * An open conversation (issue #371): a pushed sub-screen with its own back arrow, one level
 * down from the Messages list.
 */
@Composable
internal fun MessageThreadRoute(
    viewModel: FeedScreenModel,
    threadState: OpenThreadState,
    moderation: ModerationViewModel,
    onReply: (rootId: Long) -> Unit,
) {
    val listState by viewModel.messages.state.collectAsState()
    MessageThreadScreen(
        // The signed-in user comes from this state, not the feed: the feed's user is null for a
        // frame after rotation, so sent messages looked received (#406).
        state = threadState,
        // The same refresh model as the conversation list (issue #403).
        refreshing = (listState as? MessagesState.Loaded)?.refreshing == true,
        onRefresh = { viewModel.messages.refresh() },
        // Read state is already applied by the time this fires: openThread() marked the
        // thread read when it opened it.
        onBack = { viewModel.messages.closeThread() },
        onReply = {
            viewModel.messages.resetCompose()
            onReply(threadState.thread.rootId)
        },
        // Left null on purpose — the mute affordance renders disabled until issue #377
        // supplies the behaviour. See MessageThreadScreen.
        onToggleMute = null,
        actions = openThreadActions(viewModel, threadState.thread, moderation),
    )
}

/**
 * [messageThreadActions] for the open conversation. A block from Report also closes the
 * conversation: blocked people's messages are hidden at once (the list drops the
 * conversation, see filterBlockedThreads).
 */
internal fun openThreadActions(
    viewModel: FeedScreenModel,
    thread: MessageThread,
    moderation: ModerationViewModel,
): MessageThreadActions = messageThreadActions(
    viewModel,
    thread,
    moderation,
    onSenderBlocked = { viewModel.messages.closeThread() },
)

/**
 * The actions of [thread], shared by the list row menu and the thread overflow menu. Each
 * Ravelry action re-probes the drawer's Messages dot once its requests returned, for the
 * same race `openThread` documents: the probe must not run next to the POSTs.
 *
 * Report's block option blocks the sender through [moderation], then calls
 * [onSenderBlocked].
 */
internal fun messageThreadActions(
    viewModel: FeedScreenModel,
    thread: MessageThread,
    moderation: ModerationViewModel,
    onSenderBlocked: () -> Unit = {},
): MessageThreadActions {
    val refreshDot = { viewModel.feed.refreshMessagesUnreadAfterReading() }
    // From the conversation, not from the list's view: an open conversation can belong to
    // the view the list does not show.
    val saved = viewModel.messages.isSaved(thread)
    return MessageThreadActions(
        saved = saved,
        onToggleSaved = {
            if (saved) {
                viewModel.messages.moveThreadToInbox(thread.rootId, refreshDot)
            } else {
                viewModel.messages.saveThread(thread.rootId, refreshDot)
            }
        },
        canToggleSaved = viewModel.messages.canToggleSaved(thread),
        canMarkUnread = viewModel.messages.canMarkUnread(thread),
        onMarkUnread = { viewModel.messages.markThreadUnread(thread.rootId, refreshDot) },
        onDelete = { viewModel.messages.deleteThread(thread.rootId, refreshDot) },
        report = viewModel.messages.reportableMessage(thread)?.let { message ->
            // A received message without a sender was matched on its recipient (us). A
            // Ravelry message has exactly one sender and one recipient, and a conversation
            // groups the messages between us and one counterpart (see groupIntoThreads),
            // so that counterpart is the sender.
            val sender = message.sender?.username ?: thread.counterpart?.username
            MessageReportTarget(
                message = message,
                sender = sender,
                onBlockSender = {
                    if (sender != null) {
                        moderation.block(sender)
                        onSenderBlocked()
                    }
                },
            )
        },
    )
}
