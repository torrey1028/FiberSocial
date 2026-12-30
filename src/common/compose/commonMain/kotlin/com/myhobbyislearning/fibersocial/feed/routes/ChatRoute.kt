package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleStartEffect
import com.myhobbyislearning.fibersocial.chat.ChatJoinControls
import com.myhobbyislearning.fibersocial.chat.ChatJoinTexts
import com.myhobbyislearning.fibersocial.chat.ChatScreen
import com.myhobbyislearning.fibersocial.chat.JoinResult
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.chat.ChatLineActions
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import kotlinx.coroutines.launch

/** A group's chat: the history of room [chatId], its live lines and the box to send a line. */
@Composable
internal fun ChatRoute(
    viewModel: FeedScreenModel,
    group: Group,
    chatId: Long,
    onBack: () -> Unit,
    blockedUsersStore: BlockedUsersStore? = null,
    currentUsername: Username? = null,
    moderation: ModerationViewModel? = null,
    notificationSettingsStore: NotificationSettingsStore? = null,
    ensureNotificationPermission: suspend () -> Boolean = { true },
    chatJoinEnabled: Boolean = false,
) {
    val membership = viewModel.chatMembership
    val joinedChat by membership.joined.collectAsState()
    // Join and Leave run in the app-lifetime scope: a Back right after a tap must not cancel the
    // leave request half way, and the stored room must match what the user chose.
    val membershipScope = viewModel.persistenceScope
    var notice by remember(chatId) { mutableStateOf<String?>(null) }
    var busy by remember(chatId) { mutableStateOf(false) }
    val chatState by viewModel.chat.state.collectAsState()
    val sendState by viewModel.chat.sendState.collectAsState()
    val draft by viewModel.chat.draft.collectAsState()
    val liveStatus by viewModel.chat.liveStatus.collectAsState()
    val presence by viewModel.chat.presence.collectAsState()
    val sentCount by viewModel.chat.sentCount.collectAsState()
    // The store's flow: a block or unblock changes the room at once, with no read of the page.
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    // The long-press menu on another member's line: Report, and Block through the moderation
    // view model (the same write as the profile's Block). With no view model there is no menu.
    val lineActions = remember(group.name, currentUsername, moderation) {
        moderation?.let { ChatLineActions(group.name, currentUsername, it::block) }
    }
    // Live only while this screen is open and the app is in the foreground: the socket is
    // closed when the route leaves composition and when the app stops (home, lock), and opened
    // again on start. The socket resumes from the last frame it saw; it does not read the page
    // again, because that read can post a "has joined the chat" line to the whole room.
    // One socket per room while joined (plan section 8): the screen of the joined room shows the
    // connection that the service holds, and opens none of its own. Any other room, or a joined
    // room with no service running, keeps the screen's own socket. The effect restarts when the
    // service publishes its connection (a Join on this screen) or withdraws it (a Leave).
    val holder = viewModel.chatRoomHolder
    val publishedFeed by holder.active.collectAsState()
    val sharedFeed = publishedFeed?.takeIf { chatJoinEnabled && it.chatId == chatId }
    // A joined room whose connection is on its way (the service is starting on Android; on iOS
    // the app just came back to the foreground, and the holder opens the room a turn of the main
    // loop later, because its collector runs on Dispatchers.Main) waits for it: the screen's own
    // socket in that gap would be a second presence. The wait ends when the connection is
    // published, or when the join ends (a failed start or an expired room sets the flag false).
    val serviceExpected by holder.serviceExpected.collectAsState()
    val waitForFeed = chatJoinEnabled && sharedFeed == null && serviceExpected &&
        joinedChat?.chatId == chatId
    // Set when the user leaves this room while the screen is shown (the Leave tap, the ongoing
    // notification's Leave action, the 8 h expiry): the screen stays open with the lines it has,
    // but opens no socket and runs no presence poll of its own. A socket opened right after the
    // leave request would put the user back in "here now" for minutes. Only a successful Join of
    // this room on this screen clears it, and opening the screen again starts it unset (a screen
    // of a room that is not joined is a presence). It survives a recreation of the activity.
    // The signal is the holder's "room left" event, which [ChatMembership.leave] sets before the
    // service stops and the connection is withdrawn, so no composition sees the withdrawn feed
    // without it. A room cleared without a leave (a refused or failed start of the service, the
    // cold-start clear) is no event, so the screen goes live as a screen of a room not joined.
    var leftHere by rememberSaveable(chatId) { mutableStateOf(false) }
    // The collected copy is enough for the order: the holder sets the leave before it withdraws
    // the feed, and both collectors run in order on the main dispatcher, so a composition that
    // sees the withdrawn feed has seen the leave too.
    val lastLeft by holder.lastLeft.collectAsState()
    var seenLeft by remember(chatId) { mutableLongStateOf(lastLeft?.sequence ?: 0L) }
    lastLeft?.let { left ->
        if (left.sequence > seenLeft) {
            seenLeft = left.sequence
            if (left.chatId == chatId) leftHere = true
        }
    }
    LifecycleStartEffect(chatId, chatJoinEnabled, sharedFeed, waitForFeed, leftHere) {
        if (leftHere && sharedFeed == null) {
            // Detaches a shared feed or a socket that an earlier run of this effect set up.
            viewModel.chat.stopLive()
        } else if (sharedFeed != null) {
            viewModel.chat.attachFeed(sharedFeed)
        } else if (!waitForFeed) {
            viewModel.chat.startLive(chatId)
        }
        // The room is on screen: its lines are seen, so they do not notify and the count is gone.
        holder.setVisible(chatId)
        if (holder.active.value?.chatId == chatId) holder.clearMissed()
        // Opening (or returning to) the joined room is activity, and an expired room is left
        // here (the leave request goes out once, in the membership).
        if (chatJoinEnabled) {
            membershipScope.launch {
                if (membership.onRoomShown(chatId)) notice = ChatJoinTexts.AUTO_LEFT
            }
        }
        onStopOrDispose {
            viewModel.chat.stopLive()
            holder.setVisible(null)
        }
    }
    // A line the user sent in this visit is activity too. The count at the start is not: the
    // opening was counted above, and a count from an earlier visit must not revive an expired room.
    val firstSentCount = remember(chatId) { sentCount }
    LaunchedEffect(sentCount, chatJoinEnabled) {
        if (chatJoinEnabled && sentCount > firstSentCount) membership.recordActivity(chatId)
    }
    val join = if (!chatJoinEnabled) {
        null
    } else {
        ChatJoinControls(
            joined = joinedChat?.chatId == chatId,
            notice = notice,
            busy = busy,
            onJoin = {
                if (!busy) {
                    busy = true
                    notice = null
                    membershipScope.launch {
                        val result = membership.join(
                            chatId = chatId,
                            groupId = group.id,
                            groupName = group.name,
                            askPermission = ensureNotificationPermission,
                            chatMessagesEnabled = {
                                notificationSettingsStore?.load()?.chatMessagesEnabled ?: true
                            },
                            username = currentUsername?.value,
                        )
                        if (result is JoinResult.Joined) leftHere = false
                        notice = when (result) {
                            JoinResult.PermissionRefused -> ChatJoinTexts.PERMISSION_REFUSED
                            is JoinResult.Joined -> ChatJoinTexts.CHAT_MESSAGES_OFF.takeIf { result.chatMessagesOff }
                        }
                        busy = false
                    }
                }
            },
            onLeave = {
                if (!busy) {
                    busy = true
                    notice = null
                    leftHere = true
                    membershipScope.launch {
                        membership.leave()
                        busy = false
                    }
                }
            },
        )
    }
    ChatScreen(
        liveStatus = liveStatus,
        presence = presence,
        sentCount = sentCount,
        blockedUsernames = blockedUsernames,
        lineActions = lineActions,
        state = chatState,
        fallbackTitle = "${group.name} chat",
        onBack = onBack,
        onRefresh = { viewModel.chat.load(chatId, refresh = true) },
        draft = draft,
        sendState = sendState,
        onDraftChange = viewModel.chat::setDraft,
        onSend = { viewModel.chat.send(chatId) },
        join = join,
    )
}
