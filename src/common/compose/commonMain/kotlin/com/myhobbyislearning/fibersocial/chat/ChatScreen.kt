package com.myhobbyislearning.fibersocial.chat

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.PostBody
import com.myhobbyislearning.fibersocial.feed.html.PostBlock
import com.myhobbyislearning.fibersocial.feed.html.toPlainText
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.sameUsername
import com.myhobbyislearning.fibersocial.moderation.BlockUserConfirmDialog
import com.myhobbyislearning.fibersocial.moderation.blockUserEmailUri
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.profile.UsernameLink
import com.myhobbyislearning.fibersocial.ui.BackScaffold
import com.myhobbyislearning.fibersocial.ui.EmptyStateColumn
import com.myhobbyislearning.fibersocial.ui.ErrorState
import com.myhobbyislearning.fibersocial.ui.LoadingBox
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/**
 * The chat screen: the history of one group chat room, newest line at the bottom, and below it
 * (only when the history is loaded) the box to send a line. No live updates.
 *
 * @param fallbackTitle The title shown until the page's own chat title is known (or when it has none).
 * @param onRefresh Pull-to-refresh and Retry both call it.
 * @param draft The text in the input box.
 * @param sendState Whether a line is being sent, or the last send failed (the text stays in the box).
 * @param onDraftChange Called with the new text on every edit.
 * @param onSend Called by the Send button and by the keyboard's Send action.
 * @param liveStatus Whether live lines arrive. While it is [ChatLiveStatus.Paused] or
 *   [ChatLiveStatus.Refused] a notice shows above the lines, which stay as they were.
 * @param presence Who is in the room, or null when unknown. A count shows above the lines when it
 *   is not empty, and opens the list of names.
 * @param sentCount How many sends of the user have succeeded. When it grows the log scrolls to the
 *   end, even when it was scrolled up. A tap on Send that fails does not count.
 * @param blockedUsernames The user's block list. The lines and notices of these users are left
 *   out of the log (before the rows are built), and their names are left out of the shown "here
 *   now" names and count. [presence] itself is not changed: its ids go back to the site as they
 *   came. A change of the set applies at once, with no read of the room, and raises no chip.
 * @param lineActions What the user can do with another member's line: a long press (or the
 *   "Report or block" accessibility action) opens a menu with Report and Block. Null for no menu.
 * @param join The Join room and Leave chat controls above the lines, or null for none (the
 *   feature switch is off).
 */
@Composable
fun ChatScreen(
    state: ChatState,
    fallbackTitle: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    draft: String = "",
    sendState: ChatSendState = ChatSendState.Idle,
    onDraftChange: (String) -> Unit = {},
    onSend: () -> Unit = {},
    liveStatus: ChatLiveStatus = ChatLiveStatus.Off,
    presence: ChatPresence? = null,
    sentCount: Int = 0,
    blockedUsernames: Set<Username> = emptySet(),
    lineActions: ChatLineActions? = null,
    join: ChatJoinControls? = null,
) {
    val title = (state as? ChatState.Loaded)?.history?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
    BackScaffold(title = title, onBack = onBack, singleLineTitle = true) { padding ->
        when (state) {
            ChatState.Loading -> LoadingBox(Modifier.padding(padding))

            is ChatState.Error -> PullToRefreshBox(
                refreshing = false,
                onRefresh = onRefresh,
                modifier = Modifier.padding(padding),
            ) {
                ErrorState(message = state.message, onRetry = onRefresh)
            }

            is ChatState.Loaded -> Column(
                // Scaffold's default insets already include the keyboard, so its padding is
                // consumed here: imePadding() alone would add the keyboard height twice.
                Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
            ) {
                when (liveStatus) {
                    ChatLiveStatus.Paused -> LiveNotice(ChatViewModel.CHAT_LIVE_PAUSED_MESSAGE, "ChatLivePaused")
                    ChatLiveStatus.Refused -> LiveNotice(ChatViewModel.CHAT_LIVE_REFUSED_MESSAGE, "ChatLiveRefused")
                    ChatLiveStatus.Off, ChatLiveStatus.Connecting, ChatLiveStatus.Live -> Unit
                }
                if (join != null) JoinBar(join)
                val shownUsers = remember(presence, blockedUsernames) {
                    filterBlockedPresenceUsers(presence?.users.orEmpty(), blockedUsernames)
                }
                if (shownUsers.isNotEmpty()) HereNow(shownUsers)
                PullToRefreshBox(
                    refreshing = state.refreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.weight(1f),
                ) {
                    val shownMessages = remember(state.history.messages, blockedUsernames) {
                        filterBlockedChatMessages(state.history.messages, blockedUsernames)
                    }
                    ChatHistoryContent(shownMessages, sentCount, blockedUsernames, state.history.chatId, lineActions)
                }
                ChatInput(draft, sendState, onDraftChange, onSend)
            }
        }
    }
}

/**
 * Purely client-side block filter for a chat room, like `filterBlockedPosts`: removes every line
 * and every join or leave notice whose author is on the block list, compared case-insensitively
 * by [containsUsername]. It runs before [groupChatRows], so a run of notices is counted without
 * the blocked user's notices. A line with no author name is never removed. No placeholder is left.
 */
internal fun filterBlockedChatMessages(
    messages: List<ChatMessage>,
    blockedUsernames: Set<Username>,
): List<ChatMessage> =
    if (blockedUsernames.isEmpty()) messages
    else messages.filterNot { blockedUsernames.containsUsername(it.authorUsername) }

/** The names "here now" shows: [users] without the blocked ones. The site's own list is not touched. */
internal fun filterBlockedPresenceUsers(users: List<Username>, blockedUsernames: Set<Username>): List<Username> =
    if (blockedUsernames.isEmpty()) users else users.filterNot { blockedUsernames.containsUsername(it) }

/**
 * What the chat screen needs to show Join and Leave (chat-7d).
 *
 * @property joined True when this room is the joined one: "Leave chat" shows. False: "Join room".
 * @property notice One short line under the button (the permission was refused, chat
 *   notifications are off in Settings, or the room was left after 8 hours), or null.
 * @property busy True while a join or leave runs: the button does nothing then.
 */
class ChatJoinControls(
    val joined: Boolean,
    val notice: String?,
    val busy: Boolean,
    val onJoin: () -> Unit,
    val onLeave: () -> Unit,
)

/** The words of the Join and Leave controls. They are used here and in the route, so they live together. */
object ChatJoinTexts {
    const val JOIN = "Join room"
    const val LEAVE = "Leave chat"

    /** Shown when the notification permission was refused and so nothing was joined. */
    const val PERMISSION_REFUSED = "Not joined: allow notifications to join this room."

    /** Shown after a join while the "Chat messages" switch in Settings is off. */
    const val CHAT_MESSAGES_OFF = "Joined. Chat notifications are off in Settings."

    /** Shown when the room was left because 8 hours passed with no activity. */
    const val AUTO_LEFT = "You left this room after 8 hours with no activity."
}

@Composable
private fun JoinBar(join: ChatJoinControls) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (join.joined) {
            OutlinedButton(
                onClick = join.onLeave,
                enabled = !join.busy,
                modifier = Modifier.fillMaxWidth().testTag("ChatLeave"),
            ) { Text(ChatJoinTexts.LEAVE) }
        } else {
            FilledTonalButton(
                onClick = join.onJoin,
                enabled = !join.busy,
                modifier = Modifier.fillMaxWidth().testTag("ChatJoin"),
            ) { Text(ChatJoinTexts.JOIN) }
        }
        join.notice?.let { LiveNotice(it, "ChatJoinNotice") }
    }
}

/** A thin, non-blocking notice: the lines stay readable and the input stays usable. */
@Composable
private fun LiveNotice(message: String, tag: String) {
    Text(
        message,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(tag),
    )
}

@Composable
private fun ChatHistoryContent(
    messages: List<ChatMessage>,
    sentCount: Int,
    blockedUsernames: Set<Username>,
    chatId: Long,
    lineActions: ChatLineActions?,
) {
    if (messages.isEmpty()) {
        // Scrollable, so pull-to-refresh still engages on the empty room.
        EmptyStateColumn {
            Text(
                "No messages in this chat yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    } else {
        ChatLog(messages, sentCount, blockedUsernames, chatId, lineActions)
    }
}

/**
 * The "here now" count. It is a button (at least 48 dp tall) that opens a sheet with the names,
 * each a link to the profile.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun HereNow(users: List<Username>) {
    var open by remember { mutableStateOf(false) }
    TextButton(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ChatHereNow")
            .semantics { contentDescription = hereNowDescription(users.size) },
    ) {
        Text("${users.size} here now", style = MaterialTheme.typography.labelLarge)
    }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) { HereNowSheetContent(users) }
    }
}

/**
 * What the "here now" sheet shows: a heading and the names, each a link to the profile. Public
 * so a render test can draw it (a sheet sits in its own window, which a screenshot of the
 * screen leaves out).
 */
@Composable
fun HereNowSheetContent(users: List<Username>) {
    Column {
        Text(
            "Here now",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                .semantics { heading() },
        )
        LazyColumn(Modifier.testTag("ChatHereList"), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(users, key = { it.value }) { user ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UsernameLink(username = user, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

private fun hereNowDescription(count: Int) =
    "${if (count == 1) "1 person is" else "$count people are"} here now. Show who."

/**
 * The input row: a text box and the Send button. The button is off while the text is blank
 * or a send is in flight. A failed send shows its message under the box and keeps the text.
 */
@Composable
private fun ChatInput(
    draft: String,
    sendState: ChatSendState,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    val sending = sendState is ChatSendState.Sending
    val canSend = draft.isNotBlank() && !sending
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (sendState is ChatSendState.Failed) {
            Text(
                sendState.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("ChatSendError"),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f).testTag("ChatInput"),
                label = { Text("Message") },
                maxLines = 4,
                isError = sendState is ChatSendState.Failed,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
            )
            IconButton(
                onClick = onSend,
                enabled = canSend,
                modifier = Modifier.size(48.dp).testTag("ChatSendButton"),
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp).semantics { contentDescription = "Sending" },
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send message")
                }
            }
        }
    }
}

/**
 * The log. It opens at the newest line. When rows are added: at the bottom (or when the user's
 * own send has just succeeded) the list follows them; scrolled up it stays where it is and a
 * "New messages" chip appears, which jumps to the end. Whether the list was at the bottom is
 * judged by the last visible row against the row count of the run before, because the layout
 * may already hold the new rows when this effect runs. A follow animation that the next line
 * cancels is still a follow: [followPending] stays set until an animation ends or the user drags,
 * so a burst of lines never reads as "scrolled up". A line that only grows a collapsed run of
 * join notices does not raise the chip.
 *
 * The chip needs a new line: the newest line's id has grown since the run before. A change of
 * the block list ([blockedUsernames]) adds or removes rows without a new line, so it never raises
 * the chip and does not move a list that is scrolled up; at the bottom the list follows. A new
 * line that arrives in the same run as a block change still counts.
 *
 * Report and block from a line: the menu is anchored in the line's item, but the dialogs belong
 * to the log, outside the [LazyColumn]. An item that scrolls out of the composed window is
 * disposed, and a dialog inside it would close with it. The target (line id and which dialog)
 * is saved state of the log, keyed by the line id, so a dialog survives a rotation and is never
 * reopened by scrolling back. The follow scroll does not pause while a dialog is open: it moves
 * the list behind the dialog, and the dialog does not depend on the list. If the target line
 * leaves the log (its author got blocked), the dialog closes.
 */
@Composable
private fun ChatLog(
    messages: List<ChatMessage>,
    sentCount: Int,
    blockedUsernames: Set<Username>,
    chatId: Long,
    lineActions: ChatLineActions?,
) {
    val rows = remember(messages) { groupChatRows(messages) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var unseen by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    var followedSends by remember { mutableIntStateOf(sentCount) }
    var shownRows by remember { mutableIntStateOf(0) }
    var followPending by remember { mutableStateOf(false) }
    var seenBlocked by remember { mutableStateOf(blockedUsernames) }
    var seenNewestId by remember { mutableStateOf<Long?>(null) }
    var atEnd by remember { mutableStateOf(true) }
    var targetId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The dialog is saved as its ordinal: an enum is not a type every platform can save.
    var targetDialogOrdinal by rememberSaveable { mutableIntStateOf(0) }
    val targetDialog = LineDialog.entries[targetDialogOrdinal]
    val newest = messages.lastOrNull()
    LaunchedEffect(newest?.id, rows.size, sentCount, blockedUsernames) {
        if (rows.isEmpty()) return@LaunchedEffect
        // The layout may or may not include the new rows by now, so the end is judged against
        // the row count of the previous run, not against the layout's own item count.
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        // A block change can shrink the layout before this run, so the last visible index no
        // longer fits the row count of the run before: the end flag, kept from the layout of
        // rows already processed, is used then.
        val blockChanged = seenBlocked != blockedUsernames
        val atBottom = if (blockChanged) {
            atEnd || followPending
        } else {
            wasAtBottom(shownRows, lastVisible, followPending)
        }
        val previousRows = shownRows
        shownRows = rows.size
        val own = followedSends != sentCount
        followedSends = sentCount
        val toggled = (seenBlocked + blockedUsernames) - (seenBlocked intersect blockedUsernames)
        seenBlocked = blockedUsernames
        // New means the newest id grew (ids increase), so a block that removes the newest line
        // is not a new line. An unblock that brings the newest line back is not one either: when
        // the block list changed, a newest line by a user whose block was toggled is not new.
        val isNewLine = newest != null && (seenNewestId == null || newest.id > seenNewestId!!) &&
            !(blockChanged && toggled.containsUsername(newest.authorUsername))
        seenNewestId = maxOf(seenNewestId ?: Long.MIN_VALUE, newest?.id ?: Long.MIN_VALUE)
        when {
            !opened -> {
                opened = true
                listState.scrollToItem(rows.lastIndex)
            }
            // A block or unblock changes the rows with no new line: nothing to announce, and a
            // list scrolled up stays where it is. A chip that a real new line raised before stays.
            // At the bottom the follow below runs, so the list keeps the end explicitly.
            blockChanged && !own && !isNewLine && !atBottom -> Unit
            atBottom || own -> {
                unseen = false
                followPending = true
                listState.animateScrollToItem(rows.lastIndex)
                // Not reached when the next line cancels this run: the flag then carries over.
                followPending = false
            }
            // A repeated join that only grows the run on screen is not news.
            rows.size == previousRows && newest?.kind == ChatMessageKind.Presence -> Unit
            // Rows changed but the newest line is the one seen before: nothing new arrived.
            !isNewLine -> Unit
            else -> unseen = true
        }
    }
    // A target whose line is gone from the log (blocked) is forgotten, so it cannot come back.
    LaunchedEffect(targetId, messages) {
        if (targetId != null && messages.none { it.id == targetId }) {
            targetId = null
            targetDialogOrdinal = LineDialog.None.ordinal
        }
    }
    // A drag by the user ends any follow, and arriving at the end by hand clears the chip.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) followPending = false
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward }.collect { if (!it) unseen = false }
    }
    // Whether the end is on screen, as of the last layout that holds exactly the rows already
    // processed by the effect above (a layout with other rows is a change not yet processed).
    LaunchedEffect(listState) {
        // shownRows is read inside the flow: a layout seen while it lagged is judged again
        // when it catches up, so the flag cannot stay stale.
        snapshotFlow {
            Triple(listState.canScrollForward, listState.layoutInfo.totalItemsCount, shownRows)
        }.collect { (forward, total, rows) -> if (total == rows) atEnd = !forward }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().testTag("ChatLog"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(rows, key = { it.key }) { row ->
                when (row) {
                    is ChatRow.Line -> ChatLine(row.message, lineActions) { dialog ->
                        targetId = row.message.id
                        targetDialogOrdinal = dialog.ordinal
                    }
                    is ChatRow.Notice -> NoticeLine(row)
                }
            }
        }
        val target = targetId?.let { id -> messages.firstOrNull { it.id == id } }
        val targetAuthor = target?.authorUsername
        if (lineActions != null && target != null && targetAuthor != null && targetDialog != LineDialog.None) {
            val close = {
                targetId = null
                targetDialogOrdinal = LineDialog.None.ordinal
            }
            when (targetDialog) {
                LineDialog.Report -> ReportChatLineDialog(
                    line = target,
                    author = targetAuthor,
                    groupName = lineActions.groupName,
                    chatId = chatId,
                    onBlock = lineActions.onBlock,
                    onDismiss = close,
                    canBlock = lineActions.currentUsername != null,
                )
                LineDialog.Block -> {
                    val linkOpener = rememberLinkOpener()
                    BlockUserConfirmDialog(
                        username = targetAuthor,
                        onConfirm = { notifyDeveloper ->
                            lineActions.onBlock(targetAuthor)
                            if (notifyDeveloper) linkOpener.openSafely(blockUserEmailUri(targetAuthor))
                        },
                        onDismiss = close,
                    )
                }
                LineDialog.None -> Unit
            }
        }
        if (unseen) {
            FilledTonalButton(
                onClick = {
                    unseen = false
                    scope.launch { listState.animateScrollToItem(rows.lastIndex) }
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Jump to new messages"
                        liveRegion = LiveRegionMode.Polite
                    }
                    .testTag("ChatNewMessages"),
            ) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                Text("New messages")
            }
        }
    }
}

/**
 * Whether the list was at the bottom before the rows changed: nothing was shown yet, the last
 * visible row was the last row of the run before ([shownRows] rows), or a follow animation is
 * still running ([followPending], a follow that the next line cancelled before it ended). A
 * burst of lines then never reads as "scrolled up".
 */
internal fun wasAtBottom(shownRows: Int, lastVisible: Int, followPending: Boolean): Boolean =
    shownRows == 0 || lastVisible >= shownRows - 1 || followPending

/** Which dialog of a chat line is open: kept by the log, outside the list items. */
private enum class LineDialog { None, Report, Block }

/**
 * One member's line. Without a profile opener TalkBack reads it as one item: author, time,
 * then the text. In the app the author is a button that opens the profile ([UsernameLink]),
 * and a clickable node is its own TalkBack item, so it reads as two: the author link, then
 * the time and text.
 *
 * With [lineActions] a long press on the line (the name included) opens a menu with Report and
 * "Block @name" (no Block while the signed-in name is unknown). The same menu opens from the
 * custom accessibility action [CHAT_LINE_ACTIONS_LABEL], and TalkBack also gets the platform
 * long-press action. There is no menu on the user's own lines, on a line with no author name,
 * or without [lineActions]. A choice calls [onOpenDialog]: the dialogs are not drawn here (see
 * [ChatLog]).
 */
@Composable
private fun ChatLine(message: ChatMessage, lineActions: ChatLineActions?, onOpenDialog: (LineDialog) -> Unit) {
    val author = message.authorUsername
    val actionable = lineActions != null && author != null &&
        !sameUsername(author, lineActions.currentUsername)
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .testTag("ChatLine-${message.id}")
                .then(
                    if (actionable) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures(
                                onLongPress = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menuOpen = true
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .semantics(mergeDescendants = true) {
                    if (actionable) {
                        onLongClick(CHAT_LINE_ACTIONS_LABEL) {
                            menuOpen = true
                            true
                        }
                        customActions = listOf(
                            CustomAccessibilityAction(CHAT_LINE_ACTIONS_LABEL) {
                                menuOpen = true
                                true
                            },
                        )
                    }
                },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                author?.let {
                    UsernameLink(
                        username = it,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        minTouchHeight = 48.dp,
                        onLongClick = if (actionable) ({ menuOpen = true }) else null,
                        onLongClickLabel = CHAT_LINE_ACTIONS_LABEL,
                    )
                }
                // A live line: its send time in the device zone. A history line: the page's
                // clock time as it is, with no date and no zone conversion (see displayTime).
                val shownTime = message.displayTime(TimeZone.currentSystemDefault())
                if (shownTime.isNotBlank()) {
                    Text(
                        shownTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            PostBody(document = message.body)
        }
        if (actionable) {
            // Menu items are at least 48 dp tall.
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Report") },
                    modifier = Modifier.testTag("ChatLineReport"),
                    onClick = {
                        menuOpen = false
                        onOpenDialog(LineDialog.Report)
                    },
                )
                // Blocking while the signed-in name is unknown could hide the user's own lines.
                if (lineActions.currentUsername != null) {
                    DropdownMenuItem(
                        text = { Text("Block @$author") },
                        modifier = Modifier.testTag("ChatLineBlock"),
                        onClick = {
                            menuOpen = false
                            onOpenDialog(LineDialog.Block)
                        },
                    )
                }
            }
        }
    }
}

/**
 * A system notice such as "has joined the chat": small, italic, centred and muted, with no avatar
 * or time. A run of the same notice shows once with its count. It is flattened with the app's one
 * plain-text flattener ([toPlainText]), because [PostBody] fixes its own text colour. TalkBack
 * reads it as one item marked as a notice.
 */
@Composable
private fun NoticeLine(row: ChatRow.Notice) {
    val text = row.message.body.blocks.filterIsInstance<PostBlock.Paragraph>()
        .joinToString(" ") { it.content.toPlainText() }
    val shown = if (row.count > 1) "$text \u00B7 ${row.count} times" else text
    Text(
        text = shown,
        style = MaterialTheme.typography.labelMedium,
        fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().testTag("ChatPresenceLine")
            .semantics { contentDescription = "Notice: $shown" },
    )
}
