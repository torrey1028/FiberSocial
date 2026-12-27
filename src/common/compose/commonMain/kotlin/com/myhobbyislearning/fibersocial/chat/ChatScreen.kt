package com.myhobbyislearning.fibersocial.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.PostBody
import com.myhobbyislearning.fibersocial.feed.html.PostBlock
import com.myhobbyislearning.fibersocial.feed.html.toPlainText
import com.myhobbyislearning.fibersocial.profile.UsernameLink
import com.myhobbyislearning.fibersocial.ui.BackScaffold
import com.myhobbyislearning.fibersocial.ui.EmptyStateColumn
import com.myhobbyislearning.fibersocial.ui.ErrorState
import com.myhobbyislearning.fibersocial.ui.LoadingBox
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox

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
                PullToRefreshBox(
                    refreshing = state.refreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.weight(1f),
                ) {
                    ChatHistoryContent(state.history.messages)
                }
                ChatInput(draft, sendState, onDraftChange, onSend)
            }
        }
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
private fun ChatHistoryContent(messages: List<ChatMessage>) {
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
        ChatLog(messages)
    }
}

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
                modifier = Modifier.testTag("ChatSendButton"),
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

@Composable
private fun ChatLog(messages: List<ChatMessage>) {
    val listState = rememberLazyListState()
    // Newest line at the bottom: open scrolled to it, and again when a refresh brings a newer one.
    LaunchedEffect(messages.lastOrNull()?.id, messages.size) {
        listState.scrollToItem(messages.lastIndex)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("ChatLog"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(messages, key = { it.id }) { message ->
            when (message.kind) {
                ChatMessageKind.Message -> ChatLine(message)
                ChatMessageKind.Presence -> PresenceLine(message)
            }
        }
    }
}

/**
 * One member's line. Without a profile opener TalkBack reads it as one item: author, time,
 * then the text. In the app the author is a button that opens the profile ([UsernameLink]),
 * and a clickable node is its own TalkBack item, so it reads as two: the author link, then
 * the time and text.
 */
@Composable
private fun ChatLine(message: ChatMessage) {
    Column(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            message.authorUsername?.let { author ->
                UsernameLink(
                    username = author,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
            // The time exactly as the page shows it: no date, no zone conversion.
            if (message.timeText.isNotBlank()) {
                Text(
                    message.timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PostBody(document = message.body)
    }
}

/**
 * A notice such as "has joined the chat": small, italic and muted next to the lines. It is
 * flattened with the app's one plain-text flattener ([toPlainText]), because [PostBody] fixes
 * its own text colour.
 */
@Composable
private fun PresenceLine(message: ChatMessage) {
    val text = message.body.blocks.filterIsInstance<PostBlock.Paragraph>()
        .joinToString(" ") { it.content.toPlainText() }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().testTag("ChatPresenceLine"),
    )
}
