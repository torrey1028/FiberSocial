package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * The keys a notification carries to say where a tap should go, shared by Android
 * (intent extras) and iOS (`userInfo`). One set of strings, so the two producers and the
 * two tap handlers cannot drift apart.
 */
object NotificationPayloadKeys {
    /** An event permalink; the tap opens that event. */
    const val EVENT_PERMALINK = "event_permalink"

    /**
     * The group that listed the deep-linked event, so its events list can sit under the
     * opened detail (issue #351). Absent on reminders, which know no group.
     */
    const val EVENT_GROUP_ID = "event_group_id"

    /** Presence means true: the tap opens the My Posts feed. */
    const val OPEN_MY_POSTS = "open_my_posts"

    /** The topic a reply notification is about. */
    const val TOPIC_ID = "topic_id"

    /** The conversation a new-message notification is about (issue #375). */
    const val MESSAGE_THREAD_ID = "message_thread_id"

    /** The exact message that arrived, next to its conversation. */
    const val MESSAGE_ID = "message_id"

    /** Presence means true: the tap opens the Messages destination (Android summary only). */
    const val OPEN_MESSAGES = "open_messages"

    /** The group a group-posts notification is about (issue #510). */
    const val GROUP_ID = "group_id"

    /**
     * The chat room a chat line notification is about (chat-7e). It travels with [GROUP_ID],
     * which names the group the room belongs to.
     */
    const val CHAT_ID = "chat_id"
}

/**
 * The string payload iOS puts in a notification's `userInfo`, and the tap-side reader.
 *
 * Ids are decimal STRINGS: `userInfo` round-trips through `NSDictionary`, where a Kotlin
 * `Long` becomes an `NSNumber` whose Kotlin type on the way back depends on its
 * `objCType`. A string reads back as exactly what was written. Android keeps typed intent
 * extras under the same [NotificationPayloadKeys].
 */
object NotificationPayload {
    fun newEvent(notification: NewEventNotification): Map<Any?, String> = mapOf(
        NotificationPayloadKeys.EVENT_PERMALINK to notification.eventPermalink,
        NotificationPayloadKeys.EVENT_GROUP_ID to notification.groupId.toString(),
    )

    fun reminder(reminder: ScheduledReminder): Map<Any?, String> =
        mapOf(NotificationPayloadKeys.EVENT_PERMALINK to reminder.eventPermalink)

    fun reply(notification: NewReplyNotification): Map<Any?, String> =
        mapOf(NotificationPayloadKeys.TOPIC_ID to notification.topicId.toString())

    fun groupPosts(notification: NewGroupPostsNotification): Map<Any?, String> =
        mapOf(NotificationPayloadKeys.GROUP_ID to notification.groupId.toString())

    fun message(conversation: MessageConversation): Map<Any?, String> = mapOf(
        NotificationPayloadKeys.MESSAGE_THREAD_ID to conversation.rootId.toString(),
        NotificationPayloadKeys.MESSAGE_ID to conversation.newest.messageId.toString(),
    )

    /** The room and its group, for a chat line notification (chat-7f). */
    fun chatLine(notification: ChatLineNotification): Map<Any?, String> = mapOf(
        NotificationPayloadKeys.CHAT_ID to notification.deepLink.chatId.toString(),
        NotificationPayloadKeys.GROUP_ID to notification.deepLink.groupId.value.toString(),
    )

    /**
     * Reads a tapped notification's destination, most-specific first. The bare My Posts
     * key is honoured last so a reply notification from a pre-#351 build keeps working.
     * iOS posts no summary, so it has no bare "open Messages" key.
     */
    fun toDeepLink(payload: Map<*, *>): DeepLink? = resolveNotificationDeepLink(
        eventPermalink = payload[NotificationPayloadKeys.EVENT_PERMALINK] as? String,
        eventGroupId = payload.long(NotificationPayloadKeys.EVENT_GROUP_ID)?.let(::GroupId),
        topicId = payload.long(NotificationPayloadKeys.TOPIC_ID)?.let(::TopicId),
        messageThreadId = payload.long(NotificationPayloadKeys.MESSAGE_THREAD_ID),
        messageId = payload.long(NotificationPayloadKeys.MESSAGE_ID),
        groupId = payload.long(NotificationPayloadKeys.GROUP_ID)?.let(::GroupId),
        openMessages = false,
        openMyPosts = payload[NotificationPayloadKeys.OPEN_MY_POSTS] != null,
        chatId = payload.long(NotificationPayloadKeys.CHAT_ID),
    )

    private fun Map<*, *>.long(key: String): Long? = (this[key] as? String)?.toLongOrNull()
}

/** One conversation of a message batch: its newest message and how many messages it covers. */
data class MessageConversation(
    val rootId: Long,
    val newest: NewMessageNotification,
    val count: Int,
)

/**
 * Collapses a batch of per-message notifications to one entry per conversation, in order
 * of first appearance. The newest message is the entry's face (message ids are monotonic
 * on Ravelry, so the max id is the newest) and the count covers every message of the
 * conversation in the batch. Both platforms' notifiers use this.
 */
fun collapseMessageBatch(batch: List<NewMessageNotification>): List<MessageConversation> =
    batch.groupBy { it.threadRootId }.map { (rootId, messages) ->
        MessageConversation(rootId, messages.maxBy { it.messageId }, messages.size)
    }
