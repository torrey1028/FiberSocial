package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.chat.ChatMessage
import com.myhobbyislearning.fibersocial.chat.ChatMessageKind
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.sameUsername
import com.myhobbyislearning.fibersocial.messages.flattenPreview
import com.myhobbyislearning.fibersocial.moderation.containsUsername

/**
 * What a notification for one chat line shows (chat-7c, section 10 of
 * `docs/planning/group-chat.md`). No platform code is here: chat-7e (Android) and chat-7f
 * (iOS) post it.
 *
 * @property title "<author> in #<group name>".
 * @property body The line's text, flattened and cut to [PREVIEW_MAX_CHARS] characters.
 * @property groupKey One key per room, for Android notification grouping and the iOS
 *   `threadIdentifier`. Lines of one room stack under it.
 * @property deepLink Opens the room.
 * @property lineId The line's id, so a platform can give each line its own notification and
 *   lines of one room stack instead of replacing each other.
 */
data class ChatLineNotification(
    val title: String,
    val body: String,
    val groupKey: String,
    val deepLink: DeepLink.Chat,
    val lineId: Long = 0L,
)

/** The group key of a room: the same for every line of [chatId]. */
fun chatGroupKey(chatId: Long): String = "chat_$chatId"

/**
 * The notification for [line], or null when it must not notify.
 *
 * Null for: a line when nobody is signed in ([currentUsername] is null: an own line must never
 * notify, and a joined room needs a session anyway, so failing closed costs nothing); a line of
 * the signed-in user ([currentUsername], compared with [sameUsername] against the line's
 * author from the markup, not the frame's `options.user_id`); a join or leave notice
 * ([ChatMessageKind.Presence]); a line of a blocked user; a line of the room on screen
 * ([visibleChatId]); a replayed line ([newestSeenLineId] is at or above its id); and a line
 * that has no author, because the title needs one.
 *
 * **Which id is compared.** A line id ([ChatMessage.id], the `chatMessageId` of a frame) is a
 * number that increases over time. A frame's `eventId` (`<epoch seconds>:<tag>`) is a text
 * and does not compare with it, so [newestSeenLineId] is the `chatMessageId` of the newest
 * frame already seen, not its `eventId`. A caller that stores the `eventId` for the
 * `last_event_id` resume stores this number next to it, in [JoinedChat.lastLineId] through
 * [JoinedChatsStore.recordLineId]. The caller advances it for every frame, presence frames
 * included, even though this function returns null for them.
 *
 * **Assumptions.** Line ids increase over time (seen in one test room only). An edited line is
 * assumed to keep its id (none was observed), so it is not notified again. A presence notice is
 * recognised by its markup (`div.status_message`, as `ChatPageParser.parseLine` does), not by
 * the frame's `messageType`.
 *
 * Text after flattening that is empty gives a title with an empty body, not null: the line
 * still arrived (for example a line that holds only an image).
 *
 * @param groupName The group name as the app shows it.
 */
fun chatLineNotification(
    line: ChatMessage,
    chatId: Long,
    groupId: GroupId,
    groupName: String,
    currentUsername: Username?,
    blockedUsernames: Set<Username>,
    visibleChatId: Long?,
    newestSeenLineId: Long?,
): ChatLineNotification? {
    val author = line.authorUsername ?: return null
    if (currentUsername == null) return null
    val skip = line.kind == ChatMessageKind.Presence ||
        sameUsername(currentUsername, author) ||
        blockedUsernames.containsUsername(author) ||
        visibleChatId == chatId ||
        (newestSeenLineId != null && line.id <= newestSeenLineId)
    if (skip) return null
    // Same flattener and the same cut as message previews. Whitespace is collapsed before the
    // cut, so the budget counts what is shown.
    val text = flattenPreview(line.body, Int.MAX_VALUE)
    return ChatLineNotification(
        title = "$author in #$groupName",
        body = cutPreview(text),
        groupKey = chatGroupKey(chatId),
        deepLink = DeepLink.Chat(chatId, groupId),
        lineId = line.id,
    )
}
