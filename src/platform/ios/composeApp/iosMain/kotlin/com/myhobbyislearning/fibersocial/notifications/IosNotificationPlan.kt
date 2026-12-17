package com.myhobbyislearning.fibersocial.notifications

/**
 * The pure part of [IosSyncNotifier]: which identifier and userInfo each notification
 * gets, and how a batch of messages collapses into banners. Kept free of UserNotifications
 * types so it is unit-testable and the notifier only does the platform calls.
 */
internal object IosNotificationIds {
    fun newEvent(permalink: String): String = "new-event/$permalink"
    fun replies(topicId: Long): String = "topic-replies/$topicId"
    fun messageThread(rootId: Long): String = "message-thread/$rootId"
    fun groupPosts(groupId: Long): String = "group-posts/$groupId"
    fun reminder(reminder: ScheduledReminder): String =
        "reminder/${reminder.eventPermalink}/${reminder.kind}/${reminder.fireAtEpochMs}"
}

internal fun newEventUserInfo(notification: NewEventNotification): Map<Any?, String> = mapOf(
    NOTIFICATION_EVENT_PERMALINK_KEY to notification.eventPermalink,
    NOTIFICATION_EVENT_GROUP_ID_KEY to notification.groupId.toString(),
)

internal fun reminderUserInfo(reminder: ScheduledReminder): Map<Any?, String> =
    mapOf(NOTIFICATION_EVENT_PERMALINK_KEY to reminder.eventPermalink)

internal fun replyUserInfo(notification: NewReplyNotification): Map<Any?, String> =
    mapOf(NOTIFICATION_TOPIC_ID_KEY to notification.topicId.toString())

internal fun groupPostsUserInfo(notification: NewGroupPostsNotification): Map<Any?, String> =
    mapOf(NOTIFICATION_GROUP_ID_KEY to notification.groupId.toString())

/** One message banner: the conversation, its newest message and how many messages it covers. */
internal data class MessageBanner(
    val rootId: Long,
    val newest: NewMessageNotification,
    val count: Int,
) {
    val userInfo: Map<Any?, String>
        get() = mapOf(
            NOTIFICATION_MESSAGE_THREAD_ID_KEY to rootId.toString(),
            NOTIFICATION_MESSAGE_ID_KEY to newest.messageId.toString(),
        )
}

/**
 * One banner per conversation, in order of first appearance. The newest message is the
 * banner's face (message ids are monotonic on Ravelry, so the max id is the newest) and
 * the count covers every message of the conversation in [batch].
 */
internal fun planMessageBanners(batch: List<NewMessageNotification>): List<MessageBanner> =
    batch.groupBy { it.threadRootId }.map { (rootId, messages) ->
        MessageBanner(rootId, messages.maxBy { it.messageId }, messages.size)
    }
