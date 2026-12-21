package com.myhobbyislearning.fibersocial.notifications

import android.content.Intent
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * Reads the notification-tap destination this intent carries, if any (issue #351).
 *
 * Checked most-specific first: a reply-notification child carries a topic id and must
 * open that thread, while the group summary carries only the My Posts flag — so an
 * intent that somehow had both would still open the more specific destination. New-message
 * notifications follow the same shape (a conversation id on children, the bare
 * [EXTRA_OPEN_MESSAGES] flag on the summary) and sit in the same order. The fall-through
 * to [EXTRA_OPEN_MY_POSTS] alone is also what keeps a reply notification posted by a
 * pre-#351 build working if it's still in the shade across an upgrade.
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
)
