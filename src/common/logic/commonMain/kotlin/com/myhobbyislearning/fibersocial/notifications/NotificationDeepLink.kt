package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * Picks the destination of a tapped notification from values the platform already read.
 *
 * Checked most-specific first: Event, Topic, Message, Chat, Group, Messages, My Posts. A reply
 * child carries a topic id and must open that thread, while the group summary carries only
 * a bare flag, so a notification with both opens the more specific one. The bare My Posts flag
 * last also keeps a reply notification from a pre-#351 build working.
 *
 * A null argument means "absent". Each platform maps its own absent values (for example,
 * Android treats 0 as absent) before it calls this.
 *
 * @param eventGroupId Group of the event, passed through as given.
 * @param messageId Message in the thread. Null means 0.
 * @param openMessages Bare "open Messages" flag. iOS posts no summary, so it passes false.
 * @param openMyPosts Bare "open My Posts" flag.
 * @param chatId The chat room of a chat line notification. It needs [groupId], the room's group;
 *   a chat id with no group is dropped (the screen needs both).
 */
fun resolveNotificationDeepLink(
    eventPermalink: String?,
    eventGroupId: GroupId?,
    topicId: TopicId?,
    messageThreadId: Long?,
    messageId: Long?,
    groupId: GroupId?,
    openMessages: Boolean,
    openMyPosts: Boolean,
    chatId: Long? = null,
): DeepLink? = when {
    eventPermalink != null -> DeepLink.Event(eventPermalink, eventGroupId)
    topicId != null -> DeepLink.Topic(topicId)
    messageThreadId != null -> DeepLink.Message(messageThreadId, messageId ?: 0L)
    chatId != null && groupId != null -> DeepLink.Chat(chatId, groupId)
    groupId != null -> DeepLink.Group(groupId)
    openMessages -> DeepLink.Messages
    openMyPosts -> DeepLink.MyPosts
    else -> null
}
