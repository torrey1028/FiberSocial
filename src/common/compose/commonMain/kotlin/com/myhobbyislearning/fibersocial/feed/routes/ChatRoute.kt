package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.chat.ChatScreen
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.Group

/** A group's chat: the history of room [chatId], read-only. */
@Composable
internal fun ChatRoute(
    viewModel: FeedScreenModel,
    group: Group,
    chatId: Long,
    onBack: () -> Unit,
) {
    val chatState by viewModel.chat.state.collectAsState()
    ChatScreen(
        state = chatState,
        fallbackTitle = "${group.name} chat",
        onBack = onBack,
        onRefresh = { viewModel.chat.load(chatId, refresh = true) },
    )
}
