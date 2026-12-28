package com.myhobbyislearning.fibersocial.messages

import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.PostBody
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.relativeTimeSince
import com.myhobbyislearning.fibersocial.profile.UsernameLink
import com.myhobbyislearning.fibersocial.ui.BackScaffold
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.ui.UiStrings
import com.myhobbyislearning.fibersocial.ui.UserAvatar

/** Label an outbound message is attributed to, in place of the signed-in user's own name. */
private const val SELF_LABEL = "You"

/** Shown in place of a relative timestamp when a message has no parseable `sent_at`. */
private const val UNKNOWN_TIME = "—"

/**
 * How wide a message bubble may grow. Short of full width so the leftover gutter — on the
 * left for a sent message, the right for a received one — carries the sent/received
 * distinction even where colour can't (high-contrast modes, greyscale, a colour-blind
 * reader). [PostBody] fills whatever width it is given, so this is a hard bound rather
 * than a maximum the content shrinks inside.
 */
private const val BUBBLE_WIDTH_FRACTION = 0.88f

/** Margin Material 3's Scaffold keeps around a floating action button. */
private val FAB_MARGIN = 16.dp

/**
 * One conversation, read top to bottom (issue #371, epic #365).
 *
 * ## Bodies render through the shared [PostBody], entered at the HTML parser
 *
 * PMs read back as `content_html` and nothing else — Ravelry's `content` is write-only
 * (reads never return it). So a body is
 * parsed with [HtmlPostParser], the project's single HTML→`PostDocument` converter, and
 * handed to the same [PostBody] the forum uses. Adding a second HTML path is an explicit
 * project trap; this adds none.
 *
 * Two assumptions [PostBody]'s forum callers make DO NOT hold here, and both are handled
 * by entering the pipeline at the parser rather than at the post-shaped helpers above it:
 *
 * - **There is no Markdown source.** `Post.parseBodyDocument()` prefers the Markdown
 *   `body` and only falls back to `body_html`; a PM has no `body` at all, so that helper
 *   is inapplicable (and is a `Post` extension besides). `HtmlPostParser.parse` directly is
 *   the correct entry point, exactly as `messagePreviewText` already does it.
 * - **There is no `:shortcode:` emoji harvesting step.** That splice lives in
 *   `MarkdownPostParser`, and exists to put emoji back into a body parsed from *Markdown*
 *   source. Server-rendered `content_html` already carries emoji as `<img>` tags, which
 *   `HtmlPostParser` turns into `Inline.Image`s that `Inline.Image.isInlineEmoji` sizes at
 *   text height. Nothing is missing.
 *
 * Unknown tags need no special handling: [HtmlPostParser] is lenient by design — unknown
 * blocks unwrap in place, unknown inline tags degrade to their children and log — so a PM
 * containing markup the forum never produces degrades to its text instead of breaking.
 *
 * `LocalProjectLinkOpener` is not provided over this screen, so a Ravelry project link in a
 * PM opens in the browser rather than the in-app project page. That is [PostBody]'s
 * documented fallback for every caller that doesn't set it, and wiring it here would mean
 * pushing a project page over a screen that is itself pushed over the messages list.
 *
 * @param state The open conversation and its body-backfill status. Its
 *   [OpenThreadState.currentUsername] tells sent from received; blank makes everything read
 *   as received — see [messageDirection].
 * @param onBack Returns to the conversation list. Wired to BOTH the top-bar arrow and the
 *   system back gesture, and the read state is already applied by the time it fires: the
 *   mark-read POSTs are issued on open, not on exit (unlike `TopicDetailScreen`, whose
 *   read marker is a scroll high-water mark that can only be known when leaving).
 * @param onReply Opens the reply composer (issue #374). `null` hides the affordance entirely,
 *   which is what a caller with no composer wired up should pass. Note the button is shown
 *   even for a conversation that turns out to have nothing repliable — Ravelry only allows a
 *   reply to a message someone sent *you*, so a thread the user started and nobody answered
 *   has no target. That is reported by [MessagesViewModel.sendReply] as composer copy
 *   explaining why, rather than by a silently missing button: an absent control tells the
 *   user nothing, and the case is rare enough not to be worth a third state on this screen.
 * @param onToggleMute Placeholder hook for per-thread muting. `null` — the current state —
 *   renders the menu item disabled rather than hiding it, so the affordance is visibly
 *   coming rather than silently absent. Issue #377 owns the behaviour and only needs to
 *   pass a real lambda here.
 * @param isMuted Whether this thread is muted; drives the menu item's wording once #377
 *   supplies it.
 * @param refreshing Whether a pull-to-refresh is in flight ([MessagesState.Loaded.refreshing]).
 *   The messages stay on screen while it is true.
 * @param onRefresh Called by the pull gesture (issue #403). `null` switches the gesture off.
 *
 * ## Where the list rests
 *
 * The list opens at the NEWEST message (owner decision, 2026-12-15) and keeps reading order
 * oldest to newest, top to bottom. When the newest message changes later (a refresh or a
 * sent reply), the list follows it only if the reader was already looking at the previous
 * newest message. A reader who has scrolled up to older messages stays where they are.
 */
@Composable
fun MessageThreadScreen(
    state: OpenThreadState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onReply: (() -> Unit)? = null,
    onToggleMute: (() -> Unit)? = null,
    isMuted: Boolean = false,
    actions: MessageThreadActions? = null,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    val thread = state.thread
    // Height of the Reply button in pixels, measured once it is laid out. The Scaffold floats
    // the button over the list and reserves no room for it, so the list pads itself by this
    // amount (issue #401). Stays 0 when there is no button, so a thread with no composer
    // gets no extra gap. Keyed on whether the button exists, so the height resets to 0 when the
    // button goes away and a stale measurement never pads the list.
    var fabHeightPx by remember(onReply != null) { mutableIntStateOf(0) }
    val fabClearance = with(LocalDensity.current) { fabHeightPx.toDp() }
    val listState = rememberLazyListState()
    FollowNewestMessage(listState = listState, messages = thread.messages, bottomClearanceKey = fabHeightPx)
    BackScaffold(
        modifier = modifier.testTag("MessageThreadScreen"),
        title = thread.subject.takeIf { it.isNotBlank() } ?: NO_SUBJECT_LABEL,
        onBack = onBack,
        singleLineTitle = true,
        actions = {
            ThreadOverflowMenu(
                isMuted = isMuted,
                onToggleMute = onToggleMute,
                actions = actions,
                // Username known: the report target is then final for this conversation.
                reportSettled = state.currentUsername.value.isNotBlank(),
            )
        },
        floatingActionButton = {
            onReply?.let {
                ExtendedFloatingActionButton(
                    onClick = it,
                    modifier = Modifier
                        .onSizeChanged { size -> fabHeightPx = size.height }
                        .testTag("ReplyFab"),
                    icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    text = { Text(UiStrings.REPLY) },
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (state.loadingBodies) ThreadBodyNotice(loading = true)
            if (state.bodyError != null) ThreadBodyNotice(loading = false)
            PullToRefreshBox(
                refreshing = refreshing,
                onRefresh = onRefresh ?: {},
                enabled = onRefresh != null,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    // Not reversed: the thread is read OLDEST → NEWEST. It is scrolled to the
                    // end on open by the effect above instead, which keeps the order simple.
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("MessageThreadList"),
                    // The bottom reserves the button's measured height plus the Scaffold's own
                    // margin around it (FAB_MARGIN) and the usual 8.dp, so the newest message
                    // scrolls clear of the button. The navigation-bar inset is already part of
                    // the Scaffold's `padding`, which the button also sits above.
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        top = 8.dp,
                        end = 12.dp,
                        bottom = 8.dp + if (fabHeightPx > 0) fabClearance + FAB_MARGIN else 0.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(thread.messages, key = { it.id }) { message ->
                        MessageBubble(
                            message = message,
                            direction = messageDirection(message, state.currentUsername),
                            counterpartName = thread.counterpart?.username?.value?.takeIf { it.isNotBlank() },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Opens the list at the newest message, and keeps the newest message in view when a newer one
 * arrives, but only if the reader had the previous newest message on screen. Someone reading
 * older messages is not moved.
 *
 * It scrolls to the true end of the last message, not to its top, so a tall newest message is
 * not left with its bottom off screen.
 *
 * [bottomClearanceKey] changes when the space reserved under the list changes (the Reply
 * button is measured after the first frame). The list keeps its first item when its padding
 * grows, so without a second scroll the newest message would stay where the small padding put
 * it, under the button. The second scroll runs only for a reader who has the newest message
 * on screen.
 */
@Composable
private fun FollowNewestMessage(
    listState: LazyListState,
    messages: List<Message>,
    bottomClearanceKey: Int,
) {
    val newestId = messages.lastOrNull()?.id
    // Saved, so recreation (rotation) does not look like an open and throw a reader who
    // scrolled up to the end. The list state itself is saved by rememberLazyListState.
    var previousNewestId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(newestId) {
        val previous = previousNewestId
        previousNewestId = newestId
        if (newestId == null) return@LaunchedEffect
        val lastIndex = messages.lastIndex
        if (previous == null) {
            listState.scrollToEnd(lastIndex)
        } else if (previous != newestId &&
            listState.layoutInfo.visibleItemsInfo.any { it.key == previous }
        ) {
            listState.animateScrollToItem(lastIndex)
            listState.scrollToEnd(lastIndex)
        }
    }
    LaunchedEffect(bottomClearanceKey) {
        if (bottomClearanceKey == 0 || newestId == null) return@LaunchedEffect
        // Let the new padding be measured first.
        withFrameNanos { }
        if (listState.layoutInfo.visibleItemsInfo.any { it.key == newestId }) {
            listState.scrollToEnd(messages.lastIndex)
        }
    }
}

/** Scrolls so the bottom of the item at [lastIndex] sits at the end of the list. */
private suspend fun LazyListState.scrollToEnd(lastIndex: Int) {
    scrollToItem(lastIndex)
    // Past the item's top, clamped at the end of the list.
    scrollBy(SCROLL_TO_END_PX)
}

private const val SCROLL_TO_END_PX = 1_000_000f

/**
 * The top-bar overflow, modelled on `TopicDetailScreen`'s.
 *
 * Always present. Its first items are the conversation actions (save or move to inbox, mark
 * unread, report, delete). Its last item, mute, is currently inert, so the mute affordance
 * lands in a place users have already learned rather than appearing from nowhere with #377.
 */
@Composable
private fun ThreadOverflowMenu(
    isMuted: Boolean,
    onToggleMute: (() -> Unit)?,
    actions: MessageThreadActions?,
    reportSettled: Boolean,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Saveable, so the open report dialog survives a rotation.
    var reportOpen by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { menuOpen = true }) {
        Icon(Icons.Default.MoreVert, contentDescription = UiStrings.MORE_OPTIONS)
    }
    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        if (actions != null) {
            MessageThreadActionItems(
                actions = actions,
                onDismissMenu = { menuOpen = false },
                onRequestDelete = { confirmDelete = true },
                onRequestReport = { reportOpen = true },
            )
        }
        DropdownMenuItem(
            text = { Text(if (isMuted) UiStrings.UNMUTE_NOTIFICATIONS else UiStrings.MUTE_NOTIFICATIONS) },
            // Disabled rather than absent while #377 is unbuilt: an enabled item wired to
            // nothing would read as a broken control, which is worse than a greyed one.
            enabled = onToggleMute != null,
            onClick = {
                menuOpen = false
                onToggleMute?.invoke()
            },
        )
    }
    if (confirmDelete && actions != null) {
        ConfirmDeleteConversation(
            onShown = { menuOpen = false },
            onConfirm = {
                confirmDelete = false
                actions.onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    // Read only while the dialog is open, so a closed menu does not build the target.
    val report = if (reportOpen) actions?.report else null
    // Whether a report target has shown up since the dialog opened. Not saved: after
    // process death the restored dialog flag may meet a target that has not loaded yet
    // (the username arrives later), and that must wait, not close the dialog.
    var reportSeen by remember { mutableStateOf(false) }
    if (reportOpen && report != null) {
        ReportMessageFromMenu(
            target = report,
            onShown = { menuOpen = false },
            onDismiss = { reportOpen = false },
        )
    }
    LaunchedEffect(reportOpen, report != null, reportSettled) {
        when {
            !reportOpen -> reportSeen = false
            report != null -> reportSeen = true
            // No target: it went away after it had been there, or the load has settled
            // without one. Close the dialog for good, so that it does not come back when
            // a target appears later (a Retry, a refresh), possibly for another message.
            reportSeen || reportSettled -> reportOpen = false
        }
    }
}

/** One-line status strip above the thread while bodies are being fetched, or after they failed. */
@Composable
private fun ThreadBodyNotice(loading: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag(if (loading) "MessageBodiesLoading" else "MessageBodiesError"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = if (loading) "Loading messages…" else "Some messages couldn't be loaded.",
            style = MaterialTheme.typography.labelMedium,
            color = if (loading) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
}

/**
 * One message.
 *
 * Sent and received are distinguished FOUR ways, not one: which side of the screen the
 * bubble sits on, its background colour, the corner that is squared off, and the
 * attribution line ("You" versus the sender's name). Colour alone would carry none of that
 * to a greyscale or high-contrast reader, and side alone none of it to a screen reader.
 *
 * [MessageDirection.UNKNOWN] is rendered as received — it is the same "not from me" the
 * unread rule already declines to guess about, and putting it on the sent side would
 * attribute someone else's words to the user.
 */
@Composable
private fun MessageBubble(
    message: Message,
    direction: MessageDirection,
    counterpartName: String?,
) {
    val outbound = direction == MessageDirection.OUTBOUND
    // Null for "You" and for an unnamed sender: neither is a profile to open (#400).
    val senderUsername = when {
        outbound -> null
        !message.sender?.username?.value.isNullOrBlank() -> message.sender!!.username
        !counterpartName.isNullOrBlank() -> Username(counterpartName)
        else -> null
    }
    val timestamp = message.sentAt
        ?.let { relativeTimeSince(it.toEpochMilliseconds()) }
        ?: UNKNOWN_TIME

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (outbound) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(BUBBLE_WIDTH_FRACTION)
                .testTag(if (outbound) "MessageSent-${message.id}" else "MessageReceived-${message.id}"),
            color = if (outbound) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            // The squared-off corner points at its author's side of the screen.
            shape = if (outbound) {
                RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp)
            } else {
                RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp)
            },
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Only the other party gets an avatar: a column of the user's own
                    // face down the sent side adds nothing the "You" label doesn't.
                    if (!outbound) {
                        UserAvatar(user = message.sender, size = 24.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    val senderStyle = MaterialTheme.typography.labelLarge
                        .copy(fontWeight = FontWeight.SemiBold)
                    if (senderUsername != null) {
                        // Weight on a wrapper: the link covers only the name (#400).
                        Box(modifier = Modifier.weight(1f)) {
                            UsernameLink(
                                username = senderUsername,
                                style = senderStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = if (outbound) SELF_LABEL else UiStrings.UNKNOWN_USER_LABEL,
                            style = senderStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(6.dp))
                MessageBodyView(message = message)
            }
        }
    }
}

/**
 * A message body, or an honest placeholder when there isn't one.
 *
 * A missing body is ROUTINE rather than broken (the same contract the conversation list
 * works to): the list shape omits `content_html`, the backfill that fills it in can fail,
 * and either way the message's author, time and place in the conversation are still worth
 * showing. Saying so beats a blank bubble that reads as a rendering bug.
 */
@Composable
private fun MessageBodyView(message: Message) {
    if (message.contentHtml.isNullOrBlank()) {
        Text(
            text = "(no message body)",
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    // Parsed off the main thread when the message was loaded (`Message.parsedBody`), so
    // composing a bubble does not parse; `messageDocument` parses only for a message that
    // arrived without one.
    val document = remember(message.contentHtml, message.parsedBody) { message.messageDocument() }
    Box {
        // interactive = true (the default): unlike a feed card, a bubble is not itself a
        // tap target, so a link in a PM should behave like a link.
        PostBody(document = document)
    }
}
