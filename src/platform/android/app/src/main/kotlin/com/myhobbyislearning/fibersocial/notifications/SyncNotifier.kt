package com.myhobbyislearning.fibersocial.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import com.myhobbyislearning.fibersocial.MainActivity
import com.myhobbyislearning.fibersocial.R
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/** Intent extra carrying an event permalink; MainActivity deep-links to its detail. */
const val EXTRA_EVENT_PERMALINK = NotificationPayloadKeys.EVENT_PERMALINK

/**
 * Intent extra: the group that listed the deep-linked event, so its events list can sit
 * under the opened detail and back-back reaches the feed (issue #351). Absent on reminder
 * notifications, which don't know a group — see `DeepLink.Event`.
 */
const val EXTRA_EVENT_GROUP_ID = NotificationPayloadKeys.EVENT_GROUP_ID

/** Intent extra: a tapped reply notification opens the cross-group My Posts feed. */
const val EXTRA_OPEN_MY_POSTS = NotificationPayloadKeys.OPEN_MY_POSTS

/**
 * Intent extra carrying the topic a reply-notification child is about; MainActivity
 * deep-links straight into that thread. The group summary spans topics and so carries
 * [EXTRA_OPEN_MY_POSTS] instead.
 */
const val EXTRA_TOPIC_ID = NotificationPayloadKeys.TOPIC_ID

/**
 * Intent extra carrying the conversation a new-message notification is about (issue #375).
 * Paired with [EXTRA_MESSAGE_ID], which names the exact message that arrived — see
 * `DeepLink.Message` for why both travel.
 */
const val EXTRA_MESSAGE_THREAD_ID = NotificationPayloadKeys.MESSAGE_THREAD_ID

/** Intent extra: the specific message a new-message notification announced. */
const val EXTRA_MESSAGE_ID = NotificationPayloadKeys.MESSAGE_ID

/** Intent extra: a tapped new-message summary opens the Messages destination. */
const val EXTRA_OPEN_MESSAGES = NotificationPayloadKeys.OPEN_MESSAGES

/**
 * Intent extra carrying the group a group-posts notification is about (issue #510); a
 * tap selects that group's feed. Distinct from [EXTRA_EVENT_GROUP_ID], which qualifies an
 * event deep link rather than being the destination itself.
 */
const val EXTRA_GROUP_ID = NotificationPayloadKeys.GROUP_ID

private const val CHANNEL_REMINDERS = "event_reminders"
private const val CHANNEL_NEW_EVENTS = "new_events"
private const val CHANNEL_MY_POSTS = "my_posts_replies"
private const val CHANNEL_NEW_MESSAGES = "new_messages"
private const val CHANNEL_GROUP_POSTS = "group_posts"

/** One notification channel. The id is what the user's system settings key on — never change it. */
private class ChannelSpec(
    val id: String,
    val name: String,
    val importance: Int,
    val description: String,
)

/**
 * Every channel the app owns. Group posts has its own channel, not the replies one: a
 * public group's forum is a different (and potentially much noisier) firehose than
 * threads the user posted in, so the system settings have to let them be silenced
 * independently. DEFAULT rather than HIGH for the same reason — this is opt-in ambient
 * activity, not mail.
 */
private val CHANNELS = listOf(
    ChannelSpec(
        CHANNEL_REMINDERS, "Event reminders", NotificationManager.IMPORTANCE_HIGH,
        "Reminders for events you've RSVP'd to",
    ),
    ChannelSpec(
        CHANNEL_NEW_EVENTS, "New group events", NotificationManager.IMPORTANCE_DEFAULT,
        "New events added to your groups",
    ),
    ChannelSpec(
        CHANNEL_MY_POSTS, "Replies to your topics", NotificationManager.IMPORTANCE_DEFAULT,
        "New replies in topics you've posted in",
    ),
    ChannelSpec(
        CHANNEL_NEW_MESSAGES, "New messages", NotificationManager.IMPORTANCE_HIGH,
        "New private messages sent to you",
    ),
    ChannelSpec(
        CHANNEL_GROUP_POSTS, "New posts in subscribed groups", NotificationManager.IMPORTANCE_DEFAULT,
        "New forum posts in groups you subscribed to",
    ),
)

/** Notification group collecting the per-topic reply children under one summary. */
private const val GROUP_MY_POSTS_REPLIES = "my_posts_replies_group"

/** Notification group collecting the per-conversation message children under one summary. */
private const val GROUP_NEW_MESSAGES = "new_messages_group"

/** Tag of the single group-summary notification (its id is a constant 0). */
internal const val MY_POSTS_SUMMARY_TAG = "my-posts-summary"

/**
 * Tag of the new-message group summary. Shares id 0 with [MY_POSTS_SUMMARY_TAG] — that is
 * safe because `notify(tag, id)` keys on the pair, and the distinct tag is what keeps the
 * two summaries from replacing each other.
 */
internal const val MESSAGES_SUMMARY_TAG = "messages-summary"

/** Child-notification extras key: its unread reply count, read back when summing. */
internal const val EXTRA_REPLY_COUNT = "reply_count"

/** Child-notification extras key: its unread message count, read back when summing. */
internal const val EXTRA_MESSAGE_COUNT = "message_count"

/** PendingIntent request code for the summary's tap (children use their own ids). */
private const val SUMMARY_REQUEST_CODE = -1

/**
 * Posts every notification the app raises (event reminders, new events, topic replies,
 * private messages and group posts) and owns their channels.
 *
 * Event notification IDs are derived from the event permalink so a reminder replaces its
 * earlier sibling for the same event (the T-15m notification supersedes the T-24h one)
 * while different events stack.
 */
class SyncNotifier(private val context: Context) {

    /** Creates the notification channels; safe to call repeatedly. */
    fun ensureChannels() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        CHANNELS.forEach { spec ->
            manager.createNotificationChannel(
                NotificationChannel(spec.id, spec.name, spec.importance)
                    .apply { description = spec.description },
            )
        }
    }

    /** Posts a reminder for an RSVP'd event. */
    fun showReminder(eventPermalink: String, eventTitle: String, kind: ReminderKind) {
        post(
            channel = CHANNEL_REMINDERS,
            id = EventNotificationContent.reminderNotificationId(eventPermalink),
            title = EventNotificationContent.reminderTitle(kind),
            text = eventTitle,
            eventPermalink = eventPermalink,
            // Reminders are planned from the RSVP'd-events scrape, which records no
            // group — so back from the opened event goes straight to the feed.
            eventGroupId = null,
        )
    }

    /** Announces an event newly added to one of the user's groups. */
    fun showNewEvent(notification: NewEventNotification) {
        post(
            channel = CHANNEL_NEW_EVENTS,
            id = EventNotificationContent.newEventNotificationId(notification.eventPermalink),
            title = EventNotificationContent.newEventTitle(notification.groupName),
            text = EventNotificationContent.newEventText(notification.eventTitle, notification.whenText),
            eventPermalink = notification.eventPermalink,
            eventGroupId = notification.groupId,
        )
    }

    /**
     * Announces new replies in the topics the user posted in, as a notification group:
     * one child per topic (tag = the topic id, so a later batch for the same topic
     * replaces its earlier child with a fresh count while different topics stack) under
     * a summary notification ("9 new replies in 4 topics") that Android renders as an
     * expandable stack. Tapping a child opens that topic's thread over the My Posts feed
     * (so back lands there); tapping the summary opens the My Posts feed itself, since a
     * summary spans topics and has no single right one to open (issue #351).
     */
    fun showNewReplies(batch: List<NewReplyNotification>) {
        if (!canPostBatch(batch.size, "reply")) return
        batch.forEach { showNewReply(it) }
        postReplySummary(batch)
    }

    private fun showNewReply(notification: NewReplyNotification) {
        val id = MyPostsNotificationContent.replyNotificationId(notification.topicId)
        val built = NotificationCompat.Builder(context, CHANNEL_MY_POSTS)
            .setSmallIcon(R.drawable.ic_notification_reply)
            .setContentTitle(MyPostsNotificationContent.replyTitle(notification))
            .setContentText(MyPostsNotificationContent.replyText(notification))
            .setContentIntent(topicTapIntent(id, notification.topicId))
            .setAutoCancel(true)
            .setGroup(GROUP_MY_POSTS_REPLIES)
            // Carried so the summary can total the WHOLE visible stack later, including
            // children posted by earlier syncs that this batch doesn't know about.
            .addExtras(android.os.Bundle().apply { putInt(EXTRA_REPLY_COUNT, notification.newReplyCount) })
            .build()
        NotificationManagerCompat.from(context).notify("topic-${notification.topicId}", id, built)
    }

    /**
     * (Re)posts a group summary. Totals are computed over the union of the currently
     * visible children of [group] and this batch ([batchCounts], tag to count) — an earlier
     * sync's still-showing children keep counting, and a batch that re-notifies a visible
     * child overrides its stale count.
     */
    private fun postSummary(
        channel: String,
        group: String,
        countExtra: String,
        icon: Int,
        title: String,
        batchCounts: Map<String, Int>,
        summaryText: (total: Int, groups: Int) -> String,
        summaryTag: String,
        summaryIntent: PendingIntent,
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val countsByTag = manager.activeNotifications
            .filter { active ->
                active.notification.group == group &&
                    active.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY == 0
            }
            .associate { active -> active.tag.orEmpty() to active.notification.extras.getInt(countExtra, 0) }
            .toMutableMap()
        countsByTag.putAll(batchCounts)
        val summary = NotificationCompat.Builder(context, channel)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(summaryText(countsByTag.values.sum(), countsByTag.size))
            .setContentIntent(summaryIntent)
            .setAutoCancel(true)
            .setGroup(group)
            .setGroupSummary(true)
            .build()
        NotificationManagerCompat.from(context).notify(summaryTag, 0, summary)
    }

    private fun postReplySummary(batch: List<NewReplyNotification>) = postSummary(
        channel = CHANNEL_MY_POSTS,
        group = GROUP_MY_POSTS_REPLIES,
        countExtra = EXTRA_REPLY_COUNT,
        icon = R.drawable.ic_notification_reply,
        title = "New replies",
        batchCounts = batch.associate { "topic-${it.topicId}" to it.newReplyCount },
        summaryText = MyPostsNotificationContent::summaryText,
        summaryTag = MY_POSTS_SUMMARY_TAG,
        summaryIntent = myPostsTapIntent(SUMMARY_REQUEST_CODE),
    )

    /**
     * Announces new private messages, as a notification group shaped exactly like the
     * reply group: one child per CONVERSATION (tag = the thread root, so a later batch in
     * the same conversation replaces its earlier child while different conversations
     * stack) under a summary ("5 new messages in 2 conversations").
     *
     * The batch arrives as one entry per message ([NewMessageNotification]), so several
     * messages in one conversation collapse into that conversation's single child, showing
     * the newest one and a count rather than N separate banners (issue #375's grouping
     * requirement). Tapping a child opens that conversation; tapping the summary opens the
     * Messages destination, since a summary spans conversations and has no single right
     * one to open.
     */
    fun showNewMessages(batch: List<NewMessageNotification>) {
        if (!canPostBatch(batch.size, "message")) return
        val conversations = collapseMessageBatch(batch)
        conversations.forEach { showNewMessage(it.newest, it.count) }
        postMessagesSummary(conversations)
    }

    private fun showNewMessage(notification: NewMessageNotification, count: Int) {
        val id = MessageNotificationContent.messageNotificationId(notification.threadRootId)
        val built = NotificationCompat.Builder(context, CHANNEL_NEW_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle(MessageNotificationContent.messageTitle(notification))
            .setContentText(MessageNotificationContent.messageText(notification, count))
            .setContentIntent(messageTapIntent(id, notification))
            .setAutoCancel(true)
            .setGroup(GROUP_NEW_MESSAGES)
            // Carried so the summary can total the WHOLE visible stack later, including
            // children posted by earlier syncs that this batch doesn't know about.
            .addExtras(android.os.Bundle().apply { putInt(EXTRA_MESSAGE_COUNT, count) })
            .build()
        NotificationManagerCompat.from(context)
            .notify(messageTag(notification.threadRootId), id, built)
    }

    private fun postMessagesSummary(conversations: List<MessageConversation>) = postSummary(
        channel = CHANNEL_NEW_MESSAGES,
        group = GROUP_NEW_MESSAGES,
        countExtra = EXTRA_MESSAGE_COUNT,
        icon = R.drawable.ic_notification_message,
        title = "New messages",
        batchCounts = conversations.associate { messageTag(it.rootId) to it.count },
        summaryText = MessageNotificationContent::summaryText,
        summaryTag = MESSAGES_SUMMARY_TAG,
        summaryIntent = messagesTapIntent(SUMMARY_REQUEST_CODE),
    )

    /**
     * Announces new forum posts in the groups the user subscribed to (issue #510), one
     * banner per GROUP: the tag is the group id, so a later sync replaces that group's
     * earlier banner with a current summary instead of stacking a running log, while
     * different groups stack.
     *
     * No group summary (unlike the replies and messages legs): those fan out one child per
     * topic or conversation and can produce a dozen at once, whereas this leg posts at most
     * one per subscribed group — a set the user opted into one at a time. Tapping a banner
     * selects that group's feed.
     */
    fun showGroupPosts(batch: List<NewGroupPostsNotification>) {
        if (!canPostBatch(batch.size, "group-posts")) return
        batch.forEach { notification ->
            val id = GroupPostsNotificationContent.groupPostsNotificationId(notification.groupId)
            val built = NotificationCompat.Builder(context, CHANNEL_GROUP_POSTS)
                .setSmallIcon(R.drawable.ic_notification_group)
                .setContentTitle(GroupPostsNotificationContent.groupPostsTitle(notification))
                .setContentText(GroupPostsNotificationContent.groupPostsText(notification))
                .setContentIntent(groupTapIntent(id, notification.groupId))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(groupTag(notification.groupId), id, built)
        }
    }

    private fun groupTag(groupId: GroupId): String = "group-$groupId"

    private fun messageTag(threadRootId: Long): String = "message-$threadRootId"

    /**
     * Explicit-component tap intent into [MainActivity]. The data [uri] must be distinct per
     * destination: PendingIntents are matched by Intent.filterEquals, which ignores extras,
     * so a shared URI would let two destinations collide onto one PendingIntent and
     * FLAG_UPDATE_CURRENT would silently rewrite the first one's extras.
     */
    private fun tapIntent(requestCode: Int, uri: String, extras: Intent.() -> Unit): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = uri.toUri()
            extras()
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun groupTapIntent(requestCode: Int, groupId: GroupId) =
        tapIntent(requestCode, "fibersocial://group/$groupId") { putExtra(EXTRA_GROUP_ID, groupId.value) }

    // The shared URI is fine here: the only caller is the messages group summary, and there
    // is exactly one of those. It is distinct from the other summary's URI so the two
    // PendingIntents don't collapse under Intent.filterEquals.
    private fun messagesTapIntent(requestCode: Int) =
        tapIntent(requestCode, "fibersocial://messages") { putExtra(EXTRA_OPEN_MESSAGES, true) }

    private fun messageTapIntent(requestCode: Int, notification: NewMessageNotification) =
        tapIntent(requestCode, "fibersocial://message/${notification.threadRootId}") {
            putExtra(EXTRA_MESSAGE_THREAD_ID, notification.threadRootId)
            putExtra(EXTRA_MESSAGE_ID, notification.messageId)
        }

    // Shared URI, same reasoning as [messagesTapIntent]: its only caller is the My Posts summary.
    private fun myPostsTapIntent(requestCode: Int) =
        tapIntent(requestCode, "fibersocial://my-posts") { putExtra(EXTRA_OPEN_MY_POSTS, true) }

    private fun topicTapIntent(requestCode: Int, topicId: TopicId) =
        tapIntent(requestCode, "fibersocial://topic/$topicId") { putExtra(EXTRA_TOPIC_ID, topicId.value) }

    private fun eventTapIntent(requestCode: Int, eventPermalink: String, eventGroupId: GroupId?) =
        tapIntent(requestCode, "fibersocial://event/$eventPermalink") {
            putExtra(EXTRA_EVENT_PERMALINK, eventPermalink)
            eventGroupId?.let { putExtra(EXTRA_EVENT_GROUP_ID, it.value) }
        }

    private fun post(
        channel: String,
        id: Int,
        title: String,
        text: String,
        eventPermalink: String,
        eventGroupId: GroupId?,
    ) {
        if (!canNotify()) {
            AppLog.d("SyncNotifier skipping \"$title\" — notifications not permitted")
            return
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_event)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(eventTapIntent(id, eventPermalink, eventGroupId))
            .setAutoCancel(true)
            .build()
        // The permalink tag scopes replacement to the same event: the SOON reminder
        // still replaces DAY_BEFORE (same tag + id), but an id hash collision between
        // two different events can no longer replace the wrong notification.
        NotificationManagerCompat.from(context).notify(eventPermalink, id, notification)
    }

    /** The one gate for a batch: false when it is empty or notifications are not permitted. */
    private fun canPostBatch(size: Int, kind: String): Boolean {
        if (size == 0) return false
        if (!canNotify()) {
            AppLog.d("SyncNotifier skipping $size $kind notifications — not permitted")
            return false
        }
        return true
    }

    private fun canNotify(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

    companion object {
        /** Set on every new-event ID, cleared on every reminder ID — the two
         *  notification kinds can never collide. Internal for the invariant test. */
        internal const val NEW_EVENT_ID_MASK = EventNotificationContent.NEW_EVENT_ID_MASK

        /** Set on every new-message ID and cleared on both event kinds; together with
         *  [NEW_EVENT_ID_MASK] this forms the two-bit kind field. Internal for the test. */
        internal const val NEW_MESSAGE_ID_MASK = EventNotificationContent.NEW_MESSAGE_ID_MASK
    }
}
