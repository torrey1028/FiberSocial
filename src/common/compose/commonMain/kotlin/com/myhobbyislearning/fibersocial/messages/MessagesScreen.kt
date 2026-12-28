package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.UiStrings
import com.myhobbyislearning.fibersocial.ui.UnreadDot
import com.myhobbyislearning.fibersocial.ui.ListFooter
import com.myhobbyislearning.fibersocial.ui.LoadMoreEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.myhobbyislearning.fibersocial.ui.EmptyStateColumn
import com.myhobbyislearning.fibersocial.ui.LoadingBox
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.relativeTimeSince
import com.myhobbyislearning.fibersocial.profile.UsernameLink
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.ui.UserAvatar

/** Shown in place of a relative timestamp when a thread has no parseable `sent_at`. */
private const val UNKNOWN_TIME = "—"

/** How close to the end of the list the user must scroll before the next page is asked for. */
private const val LOAD_MORE_THRESHOLD = 3

/**
 * The Messages conversation list (issue #370, epic #365).
 *
 * Renders every [MessagesState] arm: a spinner while loading, "No messages yet" for an
 * empty mailbox, an error with a working retry, and the conversation list itself. All four
 * are wrapped in [PullToRefreshBox] so the pull gesture is available everywhere, including
 * on the error and empty screens — those two are `verticalScroll`ed for exactly that
 * reason, since pull-to-refresh only engages on a nested-scrolling child and neither fills
 * a screen on its own.
 *
 * @param state Current conversation-list state.
 * @param onRefresh Pull-to-refresh over loaded content.
 * @param onRetry Recovery from [MessagesState.Error]. Deliberately a SEPARATE callback
 *   from [onRefresh]: issue #330 is the open bug where the events screen wired its error
 *   recovery to a refresh that no-ops unless already loaded, stranding the user on
 *   "Couldn't load events" until the app was restarted. Both the Retry button and the
 *   error screen's pull gesture route here.
 * @param onLoadMore Requests the next page; fired by scroll proximity to the end.
 * @param onThreadClick Opens a conversation (the detail screen arrives with #371).
 * @param listState Hoisted so scroll position survives the caller recomposing.
 * @param onViewChange Switches between the inbox and Saved. `null` hides the chips.
 * @param actionsFor The actions of one conversation, for its long-press menu. `null` turns
 *   the menu off.
 * @param filter The filter in force, to word the empty list: no unread messages, or no match.
 */
@Composable
fun MessagesScreen(
    state: MessagesState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onThreadClick: (MessageThread) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onViewChange: ((MessageListView) -> Unit)? = null,
    actionsFor: ((MessageThread) -> MessageThreadActions)? = null,
    filter: MessagesFilter = MessagesFilter(),
) {
    when (state) {
        MessagesState.Loading -> LoadingBox(modifier.testTag("MessagesLoading"))

        is MessagesState.Error -> PullToRefreshBox(
            refreshing = false,
            onRefresh = onRetry,
            modifier = modifier,
        ) {
            MessagesErrorState(
                rawMessage = state.message,
                signInAgain = state.signInAgain,
                onRetry = onRetry,
            )
        }

        is MessagesState.Loaded -> PullToRefreshBox(
            refreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = modifier,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (onViewChange != null) {
                    MessageViewChips(selected = state.view, onSelect = onViewChange)
                }
                if (state.threads.isEmpty()) {
                    MessagesEmptyState(
                        saved = state.view == MessageListView.SAVED,
                        filter = filter,
                    )
                } else {
                    MessageThreadList(
                        threads = state.threads,
                        hasMore = state.hasMore,
                        loadingMore = state.loadingMore,
                        onLoadMore = onLoadMore,
                        onThreadClick = onThreadClick,
                        listState = listState,
                        actionsFor = actionsFor,
                    )
                }
            }
        }
    }
}

/**
 * The scrolling list of conversations, with the feed's scroll-proximity paging (it pre-fetches
 * through the shared `LoadMoreEffect`, as `FeedList` does, so both lists load the next page
 * before the user hits the true end).
 */
@Composable
private fun MessageThreadList(
    threads: List<MessageThread>,
    hasMore: Boolean,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
    onThreadClick: (MessageThread) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    actionsFor: ((MessageThread) -> MessageThreadActions)? = null,
) {
    LoadMoreEffect(listState, hasMore, loadingMore, LOAD_MORE_THRESHOLD, onLoadMore)

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag("MessagesList"),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(threads, key = { it.rootId }) { thread ->
            var menuOpen by remember { mutableStateOf(false) }
            var confirmDelete by remember { mutableStateOf(false) }
            // Saveable, so the open report dialog survives a rotation.
            var reportOpen by rememberSaveable { mutableStateOf(false) }
            Box(modifier = Modifier.padding(horizontal = 8.dp)) {
                MessageThreadRow(
                    thread = thread,
                    onClick = { onThreadClick(thread) },
                    onLongClick = actionsFor?.let { { menuOpen = true } },
                )
                if (actionsFor != null) {
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        MessageThreadActionItems(
                            actions = actionsFor(thread),
                            onDismissMenu = { menuOpen = false },
                            onRequestDelete = { confirmDelete = true },
                            onRequestReport = { reportOpen = true },
                        )
                    }
                    if (confirmDelete) {
                        ConfirmDeleteConversation(
                            onShown = { menuOpen = false },
                            onConfirm = {
                                confirmDelete = false
                                actionsFor(thread).onDelete()
                            },
                            onDismiss = { confirmDelete = false },
                        )
                    }
                    // Read only while the dialog is open: not for every visible row.
                    val report = if (reportOpen) actionsFor(thread).report else null
                    if (reportOpen && report != null) {
                        ReportMessageFromMenu(
                            target = report,
                            onShown = { menuOpen = false },
                            onDismiss = { reportOpen = false },
                        )
                    }
                    // The row exists, so the list has loaded and the target is final. With
                    // none (a restored dialog, or one that went away), close the dialog for
                    // good: a target that appears later must not open it by itself.
                    LaunchedEffect(reportOpen, report == null) {
                        if (reportOpen && report == null) reportOpen = false
                    }
                }
            }
        }
        if (loadingMore) {
            item(key = "messages-loading-more") { ListFooter(loadingMore = true, strokeWidth = 2.dp) }
        }
    }
}

/**
 * One conversation: who it is with, what it is about, how the newest message starts, when
 * it was last active, and an unread dot when anything inbound is unread.
 *
 * The subject is emphasized on an unread thread — the dot alone is a 9dp target for
 * "there is something new here", and weight makes the row scannable at a glance.
 */
@Composable
internal fun MessageThreadRow(
    thread: MessageThread,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val counterpartUsername = thread.counterpart?.username?.takeIf { it.value.isNotBlank() }
    // lastActivityAt is Long? — null means NO message in the thread had a parseable
    // timestamp. Rendering that through an epoch-millis formatter would print "56y ago"
    // (i.e. 1970), so it gets its own placeholder instead.
    val timestamp = thread.lastActivityAt?.let { relativeTimeSince(it) } ?: UNKNOWN_TIME
    // The newest message is the last one: groupIntoThreads orders each thread oldest →
    // newest. Bodies are absent whenever the list call didn't carry them, which
    // messagePreviewText renders as "" and the row then omits entirely.
    val preview = remember(thread.rootId, thread.messages) {
        messagePreviewLine(thread.messages.lastOrNull())
    }

    ElevatedCard(
        // The overload without `onClick`: a card's own `onClick` cannot take a long press.
        modifier = modifier
            .fillMaxWidth()
            .testTag("MessageThreadRow-${thread.rootId}")
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            // The name link is its own accessibility node, so say who the row is with.
            // A content description replaces the row's text for TalkBack, so it must also
            // carry the subject, the preview, the time and the unread state.
            .semantics {
                if (counterpartUsername != null) {
                    contentDescription = buildList {
                        add("Conversation with $counterpartUsername")
                        add(thread.subject.takeIf { it.isNotBlank() } ?: NO_SUBJECT_LABEL)
                        if (preview.isNotEmpty()) add(preview)
                        add(timestamp)
                        if (thread.hasUnread) add(UiStrings.UNREAD_MESSAGES)
                    }.joinToString(", ")
                }
            },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            UserAvatar(user = thread.counterpart, size = 40.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val nameStyle = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (thread.hasUnread) FontWeight.Bold else FontWeight.Medium,
                    )
                    // The only weighted child, so a long name ellipsizes into the space the
                    // dot and timestamp don't need rather than pushing them off the row.
                    if (counterpartUsername != null) {
                        // Tapping the name opens the profile; the rest of the card opens the
                        // thread (#400).
                        // The weight sits on a wrapper so the link is only as wide as the
                        // name; a weighted link would make the blank space a profile tap.
                        Box(modifier = Modifier.weight(1f)) {
                            UsernameLink(
                                username = counterpartUsername,
                                style = nameStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        // No counterpart: plain text, not a link to nothing.
                        Text(
                            text = UiStrings.UNKNOWN_USER_LABEL,
                            style = nameStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (thread.hasUnread) {
                        Spacer(modifier = Modifier.width(6.dp))
                        // With a counterpart the row description already says "Unread messages".
                        val dotText = UiStrings.UNREAD_MESSAGES
                            .takeIf { counterpartUsername == null }
                        UnreadDot(description = dotText)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = thread.subject.takeIf { it.isNotBlank() } ?: NO_SUBJECT_LABEL,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (thread.hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (preview.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Empty mailbox. Scrollable so the surrounding [PullToRefreshBox] keeps a nested-scrolling
 * child to engage on — a user with no messages is exactly the one who wants to pull for
 * new ones.
 */
@Composable
internal fun MessagesEmptyState(
    modifier: Modifier = Modifier,
    saved: Boolean = false,
    filter: MessagesFilter = MessagesFilter(),
) {
    // Unread only is a choice of the inbox view; a search applies to both.
    val text = when {
        filter.query.isNotBlank() -> "No messages match \"${filter.query}\""
        filter.unreadOnly && !saved -> "No unread messages"
        saved -> "No saved messages"
        else -> "No messages yet"
    }
    EmptyStateColumn(modifier = modifier.testTag("MessagesEmpty")) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

/**
 * Messages failed to load, with a Retry that actually re-runs the load (see [MessagesScreen]
 * on issue #330). Scrollable for the same pull-to-refresh reason as [MessagesEmptyState].
 */
@Composable
internal fun MessagesErrorState(
    rawMessage: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    signInAgain: Boolean = false,
) {
    // Mirrors FeedErrorState: an auth-shaped failure gets the "sign in again" wording,
    // everything else the connection wording. Note this is a DISPLAY heuristic on an error
    // string only — a 403 is never treated as session expiry in the data layer (issue #82),
    // where only SessionExpiredException logs the user out.
    val message = if (signInAgain) {
        // A stale token scope (#396): the text names the one fix, a new sign-in.
        rawMessage
    } else if (rawMessage.contains("403") || rawMessage.contains("401")) {
        UiStrings.SESSION_EXPIRED
    } else {
        "Couldn't load your messages. Check your connection and try again."
    }
    EmptyStateColumn(modifier = modifier.testTag("MessagesError")) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(UiStrings.RETRY) }
    }
}

/** The Inbox | Saved switch above the conversation list. */
@Composable
private fun MessageViewChips(selected: MessageListView, onSelect: (MessageListView) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == MessageListView.INBOX,
            onClick = { onSelect(MessageListView.INBOX) },
            label = { Text(UiStrings.INBOX) },
            modifier = Modifier.testTag("MessagesChipInbox"),
        )
        FilterChip(
            selected = selected == MessageListView.SAVED,
            onClick = { onSelect(MessageListView.SAVED) },
            label = { Text(UiStrings.SAVED) },
            modifier = Modifier.testTag("MessagesChipSaved"),
        )
    }
}
