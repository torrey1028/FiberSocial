package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.chat.ChatBoxActivity
import com.myhobbyislearning.fibersocial.debug.AppLog
import kotlin.time.Instant

/**
 * What the iOS background check does for the joined room, from the group page's chat box
 * (chat-7g; "How A decides new" in `docs/planning/group-chat.md`, section 9).
 *
 * @property notification The notification to post, or null for none.
 * @property seenAtMs The time to record with [JoinedChatsStore.recordSeenActivity], or null when
 *   nothing is recorded. It is set exactly when [notification] is.
 */
data class ChatActivityPlan(val notification: ChatLineNotification?, val seenAtMs: Long?) {
    companion object {
        val NONE = ChatActivityPlan(null, null)
    }
}

/** Decides from the chat box whether the joined room has new activity. Pure: no store, no request. */
object ChatActivityPlanner {

    /** The notification title, "New activity in #<group name>". It shows no line text and no name. */
    fun title(groupName: String): String =
        if (groupName.isBlank()) "New activity in your chat room" else "New activity in #$groupName"

    /**
     * The plan for [room] from [activity] (read from the group page at [now]), where [pageChatId]
     * is the chat id that page showed.
     *
     * The time of the last event is `now - ago`, and it is rounded. It notifies when that time is
     * later than the baseline by more than the resolution of the text. The baseline is the later of
     * [JoinedChat.lastSeenActivityMs] (what an earlier check saw, so one event notifies once) and
     * [JoinedChat.lastActivityMs] (the join, the last visit to the room in this app, or a line the
     * user sent, so those do not notify). A time that is later by less than the resolution is the
     * same event read with another rounding: the text only gets coarser with age, so the error of
     * two reads of one event stays within the coarser resolution.
     *
     * Known limits: a line within one resolution of the baseline is missed (after about 45
     * minutes the text has a resolution of an hour), a join or leave notice of any user also moves
     * the box (check A2), and "chat room is empty" (about 30 minutes after the last user left,
     * check A3) shows no age, so nothing notifies then.
     *
     * Nothing notifies when [pageChatId] is not the room's id: the page is not the room's page.
     */
    fun plan(room: JoinedChat, pageChatId: Long?, activity: ChatBoxActivity, now: Instant): ChatActivityPlan {
        if (pageChatId != room.chatId) {
            AppLog.d("chat activity: the group page shows another chat room or none")
            return ChatActivityPlan.NONE
        }
        val ago = when (activity) {
            is ChatBoxActivity.Ago -> activity
            ChatBoxActivity.Empty -> {
                AppLog.d("chat activity: the chat room is empty, no age to read")
                return ChatActivityPlan.NONE
            }
            ChatBoxActivity.Unknown -> {
                AppLog.d("chat activity: the chat box text is of an unknown form")
                return ChatActivityPlan.NONE
            }
        }
        val lastMs = now.toEpochMilliseconds() - ago.ago.inWholeMilliseconds
        val baselineMs = maxOf(room.lastSeenActivityMs ?: 0L, room.lastActivityMs)
        if (lastMs <= baselineMs + ago.resolution.inWholeMilliseconds) return ChatActivityPlan.NONE
        val notification = ChatLineNotification(
            title = title(room.groupName),
            body = "",
            groupKey = chatGroupKey(room.chatId),
            deepLink = DeepLink.Chat(room.chatId, room.groupId),
        )
        return ChatActivityPlan(notification, lastMs)
    }
}
