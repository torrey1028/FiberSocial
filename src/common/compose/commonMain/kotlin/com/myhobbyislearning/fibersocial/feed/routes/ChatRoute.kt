package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.chat.ChatScreen
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.Group

/** A group's chat: the history of room [chatId], its live lines and the box to send a line. */
@Composable
internal fun ChatRoute(
    viewModel: FeedScreenModel,
    group: Group,
    chatId: Long,
    onBack: () -> Unit,
) {
    val chatState by viewModel.chat.state.collectAsState()
    val sendState by viewModel.chat.sendState.collectAsState()
    val draft by viewModel.chat.draft.collectAsState()
    val liveStatus by viewModel.chat.liveStatus.collectAsState()
    // Live only while this screen is open: leaving it closes the socket session.
    DisposableEffect(chatId) {
        viewModel.chat.startLive(chatId)
        onDispose { viewModel.chat.stopLive() }
    }
    ChatScreen(
        liveStatus = liveStatus,
        state = chatState,
        fallbackTitle = "${group.name} chat",
        onBack = onBack,
        onRefresh = { viewModel.chat.load(chatId, refresh = true) },
        draft = draft,
        sendState = sendState,
        onDraftChange = viewModel.chat::setDraft,
        onSend = { viewModel.chat.send(chatId) },
    )
}
