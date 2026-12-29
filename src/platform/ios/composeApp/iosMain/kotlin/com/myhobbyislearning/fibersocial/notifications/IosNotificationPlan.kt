package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * The pure part of [IosSyncNotifier]: which identifier each notification gets. Kept free of
 * UserNotifications types so it is unit-testable and the notifier only does the platform calls.
 */
internal object IosNotificationIds {
    fun newEvent(permalink: String): String = "new-event/$permalink"
    fun replies(topicId: TopicId): String = "topic-replies/$topicId"
    fun messageThread(rootId: Long): String = "message-thread/$rootId"
    fun groupPosts(groupId: GroupId): String = "group-posts/$groupId"
    fun chatLine(chatId: Long, lineId: Long): String = "chat-line/$chatId/$lineId"
    fun chatActivity(chatId: Long): String = "chat-activity/$chatId"
    fun reminder(reminder: ScheduledReminder): String =
        "reminder/${reminder.eventPermalink}/${reminder.kind}/${reminder.fireAtEpochMs}"
}
