package com.myhobbyislearning.fibersocial.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.ui.AppIcons
import com.myhobbyislearning.fibersocial.ui.UiStrings

/**
 * The feed's floating action buttons: a small notification-subscribe bell (issue #510) and
 * a small calendar button for the selected group's events (issue #179), stacked above the
 * new-topic button. Both small buttons act on a group, so they render only when
 * [selectedGroup] is non-null; at the FeedScreen call site that is the currently-viewed
 * group, which is null both when the user belongs to no groups and while viewing the
 * cross-group My Posts feed.
 *
 * @param subscribedGroupIds The groups the user gets forum-activity notifications for, or
 *   null to hide the bell entirely — which is what happens when the settings-level
 *   "New posts in subscribed groups" switch is off. A hidden control is deliberate rather than a
 *   disabled one: with the kind off the toggle would record a preference nothing acts on.
 * @param onGroupChatClick Opens the group's chat. Null hides the chat button: the group has no
 *   chat (the group page showed no chat box).
 * @param chatDisconnected True when the group's chat room is not joined: the chat button then
 *   carries a small "disconnected" mark (chat-7d). The missed-lines count that joined rooms
 *   will show comes with the live connection (chat-7e, chat-7f).
 * @param chatMissed How many lines of the joined room arrived while its screen was not shown
 *   (chat-7e). Above zero the chat button shows the count; zero shows nothing. Not shown with
 *   [chatDisconnected], which means the room is not joined.
 * @param onToggleSubscribe Invoked with the group and its new subscribed state.
 */
@Composable
internal fun FeedFabs(
    selectedGroup: Group?,
    onGroupEventsClick: (Group) -> Unit,
    onNewTopicClick: () -> Unit,
    subscribedGroupIds: Set<GroupId>? = null,
    onGroupChatClick: ((Group) -> Unit)? = null,
    chatDisconnected: Boolean = false,
    chatMissed: Int = 0,
    onToggleSubscribe: (Group, Boolean) -> Unit = { _, _ -> },
) {
    Column(horizontalAlignment = Alignment.End) {
        selectedGroup?.let { group ->
            if (subscribedGroupIds != null) {
                val subscribed = group.id in subscribedGroupIds
                SmallFloatingActionButton(
                    onClick = { onToggleSubscribe(group, !subscribed) },
                    modifier = Modifier.testTag("SubscribeFab"),
                ) {
                    // Filled bell subscribed, hollow bell not — the same filled/outline
                    // pair Material uses for favourite toggles. The state also has to reach
                    // a screen reader, hence a contentDescription that names the action
                    // rather than the glyph.
                    Icon(
                        imageVector = if (subscribed) Icons.Default.Notifications else AppIcons.NotificationsNone,
                        contentDescription = if (subscribed) {
                            "Stop notifying me about new posts in ${group.name}"
                        } else {
                            "Notify me about new posts in ${group.name}"
                        },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
            if (onGroupChatClick != null) {
                SmallFloatingActionButton(
                    onClick = { onGroupChatClick(group) },
                    modifier = Modifier.testTag("ChatFab"),
                ) {
                    if (chatDisconnected) {
                        BadgedBox(
                            badge = {
                                // A filled circle in the error colours, so the mark stays legible on
                                // the bubble and on the button's own colour.
                                Box(
                                    Modifier.size(18.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .testTag("ChatDisconnected"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        AppIcons.CloudOff,
                                        contentDescription = "Not joined",
                                        modifier = Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            },
                        ) {
                            Icon(AppIcons.Chat, contentDescription = "Group chat")
                        }
                    } else if (chatMissed > 0) {
                        BadgedBox(
                            badge = {
                                Badge(Modifier.testTag("ChatMissed")) {
                                    val shown = if (chatMissed > MISSED_SHOWN_MAX) "$MISSED_SHOWN_MAX+" else "$chatMissed"
                                    Text(shown)
                                }
                            },
                        ) {
                            Icon(AppIcons.Chat, contentDescription = "Group chat, $chatMissed missed")
                        }
                    } else {
                        Icon(AppIcons.Chat, contentDescription = "Group chat")
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            SmallFloatingActionButton(onClick = { onGroupEventsClick(group) }) {
                Icon(Icons.Default.DateRange, contentDescription = "Group events")
            }
            Spacer(Modifier.height(16.dp))
        }
        FloatingActionButton(onClick = onNewTopicClick) {
            Icon(Icons.Default.Edit, contentDescription = UiStrings.NEW_TOPIC)
        }
    }
}

/** The largest missed count the chat button shows as a number; above it the button shows "99+". */
private const val MISSED_SHOWN_MAX = 99
