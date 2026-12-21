package com.myhobbyislearning.fibersocial.notifications

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.myhobbyislearning.fibersocial.MainActivity
import com.myhobbyislearning.fibersocial.R
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins the channel table and the tap-intent wiring of every notification kind. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SyncNotifierPinTest {

    private lateinit var app: Application
    private lateinit var notifier: SyncNotifier
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        notifier = SyncNotifier(app)
        notifier.ensureChannels()
        manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private fun assertTap(
        pending: PendingIntent,
        requestCode: Int,
        data: String,
    ): Intent {
        val shadow = shadowOf(pending)
        val intent = shadow.savedIntent
        assertEquals(requestCode, shadow.requestCode)
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, shadow.flags)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(app.packageName, intent.component?.packageName)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP, intent.flags)
        assertEquals(data, intent.data.toString())
        return intent
    }

    /** Pins the small icon and that a tap dismisses the notification. */
    private fun assertIconAndAutoCancel(notification: Notification, iconRes: Int) {
        assertEquals(iconRes, notification.smallIcon.resId)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    @Test
    fun `channels keep their ids names importance and descriptions`() {
        val expected = listOf(
            listOf("event_reminders", "Event reminders", NotificationManager.IMPORTANCE_HIGH,
                "Reminders for events you've RSVP'd to"),
            listOf("new_events", "New group events", NotificationManager.IMPORTANCE_DEFAULT,
                "New events added to your groups"),
            listOf("my_posts_replies", "Replies to your topics", NotificationManager.IMPORTANCE_DEFAULT,
                "New replies in topics you've posted in"),
            listOf("new_messages", "New messages", NotificationManager.IMPORTANCE_HIGH,
                "New private messages sent to you"),
            listOf("group_posts", "New posts in subscribed groups", NotificationManager.IMPORTANCE_DEFAULT,
                "New forum posts in groups you subscribed to"),
        )
        assertEquals(expected.size, manager.notificationChannels.size)
        expected.forEach { (id, name, importance, description) ->
            val channel = manager.getNotificationChannel(id as String)
            assertEquals(name, channel.name.toString())
            assertEquals(importance, channel.importance)
            assertEquals(description, channel.description)
        }
    }

    @Test
    fun `reminder tap intent keeps id request code and uri`() {
        notifier.showReminder("cozy-meetup", "Cozy", ReminderKind.SOON)
        val active = manager.activeNotifications.single()
        val id = EventNotificationContent.reminderNotificationId("cozy-meetup")
        assertEquals(id, active.id)
        assertEquals("cozy-meetup", active.tag)
        assertEquals("event_reminders", active.notification.channelId)
        val intent = assertTap(active.notification.contentIntent, id, "fibersocial://event/cozy-meetup")
        assertEquals("cozy-meetup", intent.getStringExtra(EXTRA_EVENT_PERMALINK))
        // A reminder never carries an event group (see DeepLink.Event).
        assertFalse(intent.hasExtra(EXTRA_EVENT_GROUP_ID))
        assertIconAndAutoCancel(active.notification, R.drawable.ic_notification_event)
    }

    @Test
    fun `new event tap intent keeps id request code uri and group`() {
        notifier.showNewEvent(NewEventNotification("cozy-meetup", "Cozy", "Circle", GroupId(42L), "July 10"))
        val active = manager.activeNotifications.single()
        val id = EventNotificationContent.newEventNotificationId("cozy-meetup")
        assertEquals(id, active.id)
        assertEquals("cozy-meetup", active.tag)
        assertEquals("new_events", active.notification.channelId)
        val intent = assertTap(active.notification.contentIntent, id, "fibersocial://event/cozy-meetup")
        assertEquals(42L, intent.getLongExtra(EXTRA_EVENT_GROUP_ID, 0L))
        assertIconAndAutoCancel(active.notification, R.drawable.ic_notification_event)
    }

    @Test
    fun `reply child and summary keep ids groups request codes and uris`() {
        notifier.showNewReplies(listOf(NewReplyNotification(TopicId(7L), "T", "KAL", 2)))
        val child = manager.activeNotifications.single { it.tag == "topic-7" }
        val id = MyPostsNotificationContent.replyNotificationId(TopicId(7L))
        assertEquals(id, child.id)
        assertEquals("my_posts_replies", child.notification.channelId)
        assertEquals("my_posts_replies_group", child.notification.group)
        assertEquals(2, child.notification.extras.getInt(EXTRA_REPLY_COUNT))
        val childIntent = assertTap(child.notification.contentIntent, id, "fibersocial://topic/7")
        assertEquals(7L, childIntent.getLongExtra(EXTRA_TOPIC_ID, 0L))
        assertIconAndAutoCancel(child.notification, R.drawable.ic_notification_reply)

        val summary = manager.activeNotifications.single { it.tag == MY_POSTS_SUMMARY_TAG }
        assertEquals(0, summary.id)
        assertEquals("my_posts_replies", summary.notification.channelId)
        assertEquals("my_posts_replies_group", summary.notification.group)
        assertTrue(summary.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertEquals("New replies", shadowOf(summary.notification).contentTitle)
        val summaryIntent = assertTap(summary.notification.contentIntent, -1, "fibersocial://my-posts")
        assertTrue(summaryIntent.getBooleanExtra(EXTRA_OPEN_MY_POSTS, false))
        // A summary spans topics, so it names no single one.
        assertFalse(summaryIntent.hasExtra(EXTRA_TOPIC_ID))
        assertEquals("2 new replies in 1 topic", shadowOf(summary.notification).contentText.toString())
        assertIconAndAutoCancel(summary.notification, R.drawable.ic_notification_reply)
    }

    @Test
    fun `reply summary text totals two batches`() {
        notifier.showNewReplies(listOf(NewReplyNotification(TopicId(7L), "T", "KAL", 2)))
        notifier.showNewReplies(listOf(NewReplyNotification(TopicId(8L), "U", "KAL", 3)))

        val summary = manager.activeNotifications.single { it.tag == MY_POSTS_SUMMARY_TAG }
        assertEquals("5 new replies in 2 topics", shadowOf(summary.notification).contentText.toString())
    }

    @Test
    fun `message child and summary keep ids groups request codes and uris`() {
        notifier.showNewMessages(listOf(NewMessageNotification(7L, 70L, "knitter", "Yarn", "")))
        val child = manager.activeNotifications.single { it.tag == "message-7" }
        val id = MessageNotificationContent.messageNotificationId(7L)
        assertEquals(id, child.id)
        assertEquals("new_messages", child.notification.channelId)
        assertEquals("new_messages_group", child.notification.group)
        assertEquals(1, child.notification.extras.getInt(EXTRA_MESSAGE_COUNT))
        val childIntent = assertTap(child.notification.contentIntent, id, "fibersocial://message/7")
        assertEquals(7L, childIntent.getLongExtra(EXTRA_MESSAGE_THREAD_ID, 0L))
        assertEquals(70L, childIntent.getLongExtra(EXTRA_MESSAGE_ID, 0L))
        assertIconAndAutoCancel(child.notification, R.drawable.ic_notification_message)

        val summary = manager.activeNotifications.single { it.tag == MESSAGES_SUMMARY_TAG }
        assertEquals(0, summary.id)
        assertEquals("new_messages", summary.notification.channelId)
        assertEquals("new_messages_group", summary.notification.group)
        assertTrue(summary.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertEquals("New messages", shadowOf(summary.notification).contentTitle)
        val summaryIntent = assertTap(summary.notification.contentIntent, -1, "fibersocial://messages")
        assertTrue(summaryIntent.getBooleanExtra(EXTRA_OPEN_MESSAGES, false))
        // A summary spans conversations, so it names no single one.
        assertFalse(summaryIntent.hasExtra(EXTRA_MESSAGE_THREAD_ID))
        assertFalse(summaryIntent.hasExtra(EXTRA_MESSAGE_ID))
        assertEquals("1 new message in 1 conversation", shadowOf(summary.notification).contentText.toString())
        assertIconAndAutoCancel(summary.notification, R.drawable.ic_notification_message)
    }

    @Test
    fun `message summary text totals two batches`() {
        notifier.showNewMessages(listOf(NewMessageNotification(7L, 70L, "knitter", "Yarn", "")))
        notifier.showNewMessages(listOf(NewMessageNotification(8L, 80L, "spinner", "Fleece", "")))

        val summary = manager.activeNotifications.single { it.tag == MESSAGES_SUMMARY_TAG }
        assertEquals("2 new messages in 2 conversations", shadowOf(summary.notification).contentText.toString())
    }

    @Test
    fun `group posts banner keeps id request code and uri and has no group`() {
        notifier.showGroupPosts(listOf(NewGroupPostsNotification(GroupId(5L), "Group 5", listOf("Yarn"))))
        val active = manager.activeNotifications.single()
        val id = GroupPostsNotificationContent.groupPostsNotificationId(GroupId(5L))
        assertEquals(id, active.id)
        assertEquals("group-5", active.tag)
        assertEquals("group_posts", active.notification.channelId)
        assertEquals(null, active.notification.group)
        val intent = assertTap(active.notification.contentIntent, id, "fibersocial://group/5")
        assertEquals(5L, intent.getLongExtra(EXTRA_GROUP_ID, 0L))
        assertIconAndAutoCancel(active.notification, R.drawable.ic_notification_group)
    }
}
