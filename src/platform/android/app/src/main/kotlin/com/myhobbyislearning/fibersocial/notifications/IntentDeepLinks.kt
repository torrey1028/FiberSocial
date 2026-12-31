package com.myhobbyislearning.fibersocial.notifications

import android.content.Intent
import com.myhobbyislearning.fibersocial.chat.EXTRA_CHAT_ID
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * Reads the notification-tap destination this intent carries, if any (issue #351).
 *
 * The precedence between destinations (most specific first) is explained on
 * [resolveNotificationDeepLink].
 *
 * Only the extras are consulted: the app declares no `fibersocial://` intent-filter, and
 * those URIs exist purely to keep the notifications' PendingIntents distinct under
 * `Intent.filterEquals`, which ignores extras.
 *
 * Lives here rather than on `MainActivity` so it can be unit-tested directly.
 */
internal fun Intent.toDeepLink(): DeepLink? = resolveNotificationDeepLink(
    eventPermalink = getStringExtra(EXTRA_EVENT_PERMALINK),
    // 0 is not a valid Ravelry id, so every Long extra treats it as "absent".
    // Reminder notifications never carry an event group (see DeepLink.Event).
    eventGroupId = getLongExtra(EXTRA_EVENT_GROUP_ID, 0L).takeIf { it != 0L }?.let(::GroupId),
    topicId = getLongExtra(EXTRA_TOPIC_ID, 0L).takeIf { it != 0L }?.let(::TopicId),
    messageThreadId = getLongExtra(EXTRA_MESSAGE_THREAD_ID, 0L).takeIf { it != 0L },
    messageId = getLongExtra(EXTRA_MESSAGE_ID, 0L),
    groupId = getLongExtra(EXTRA_GROUP_ID, 0L).takeIf { it != 0L }?.let(::GroupId),
    openMessages = getBooleanExtra(EXTRA_OPEN_MESSAGES, false),
    openMyPosts = getBooleanExtra(EXTRA_OPEN_MY_POSTS, false),
    chatId = getLongExtra(EXTRA_CHAT_ID, 0L).takeIf { it != 0L },
)
