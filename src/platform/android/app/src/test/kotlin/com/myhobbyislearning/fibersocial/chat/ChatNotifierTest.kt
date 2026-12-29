package com.myhobbyislearning.fibersocial.chat

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.ChatLineNotification
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.EXTRA_GROUP_ID
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.chatGroupKey
import com.myhobbyislearning.fibersocial.notifications.toDeepLink
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The persistent notification and the line notifications of the joined room (chat-7e). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChatNotifierTest {
    private lateinit var app: Application
    private lateinit var notifier: ChatNotifier
    private lateinit var manager: NotificationManager

    private val room = JoinedChat(chatId = 25058L, groupId = GroupId(3L), groupName = "Knitters")

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        notifier = ChatNotifier(app)
        manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private fun line(id: Long, chatId: Long = room.chatId, who: String = "Ann", body: String = "hello") =
        ChatLineNotification(
            title = "$who in #Knitters",
            body = body,
            groupKey = chatGroupKey(chatId),
            deepLink = DeepLink.Chat(chatId, GroupId(3L)),
            lineId = id,
        )

    @Test
    fun `the room channel is low importance and the line channel is default`() {
        notifier.ensureChannels()
        notifier.ensureChannels()
        val room = manager.getNotificationChannel(CHANNEL_CHAT_ROOM)
        assertEquals("In a chat room", room.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_LOW, room.importance)
        val lines = manager.getNotificationChannel(CHANNEL_CHAT_MESSAGES)
        assertEquals("Chat messages", lines.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, lines.importance)
    }

    @Test
    fun `the persistent notification has the title the text and one Leave action`() {
        val n = notifier.roomNotification(room)
        val shadow = shadowOf(n)
        assertEquals("In #Knitters", shadow.contentTitle)
        assertEquals("Live notifications on. Leaves after 8 hours with no activity.", shadow.contentText)
        assertEquals(CHANNEL_CHAT_ROOM, n.channelId)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        val action = n.actions.single()
        assertEquals("Leave", action.title.toString())
        // Leave goes to the service, as an explicit component with the leave action.
        val leave = shadowOf(action.actionIntent).savedIntent
        assertEquals(ACTION_LEAVE_CHAT_ROOM, leave.action)
        assertEquals(ChatRoomService::class.java.name, leave.component?.className)
    }

    @Test
    fun `a tap on the persistent notification opens the room`() {
        val tap = shadowOf(notifier.roomNotification(room).contentIntent).savedIntent
        assertEquals(DeepLink.Chat(25058L, GroupId(3L)), tap.toDeepLink())
        assertEquals("com.myhobbyislearning.fibersocial.MainActivity", tap.component?.className)
    }

    @Test
    fun `a line posts with its title and text under the room group and the tap opens the room`() {
        notifier.postLine(line(100, body = "hi all"))
        val posted = shadowOf(manager).allNotifications.single { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        assertEquals("Ann in #Knitters", shadowOf(posted).contentTitle)
        assertEquals("hi all", shadowOf(posted).contentText)
        assertEquals(CHANNEL_CHAT_MESSAGES, posted.channelId)
        assertEquals("chat_25058", posted.group)
        val tap = shadowOf(posted.contentIntent).savedIntent
        assertEquals(DeepLink.Chat(25058L, GroupId(3L)), tap.toDeepLink())
        assertEquals(25058L, tap.getLongExtra(EXTRA_CHAT_ID, 0L))
        assertEquals(3L, tap.getLongExtra(EXTRA_GROUP_ID, 0L))
    }

    @Test
    fun `lines of one room stack under one summary and do not replace each other`() {
        notifier.postLine(line(100))
        notifier.postLine(line(101, who = "Bea"))
        notifier.postLine(line(102, who = "Cy"))
        val all = shadowOf(manager).allNotifications
        val children = all.filter { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        val summaries = all.filter { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals(3, children.size)
        assertEquals(setOf("Ann in #Knitters", "Bea in #Knitters", "Cy in #Knitters"), children.map { shadowOf(it).contentTitle.toString() }.toSet())
        val summary = summaries.single()
        assertEquals("3 new lines", shadowOf(summary).contentText)
        assertEquals("chat_25058", summary.group)
    }

    @Test
    fun `the summary of one line says one new line`() {
        notifier.postLine(line(100))
        val summary = shadowOf(manager).allNotifications.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("1 new line", shadowOf(summary).contentText)
    }

    @Test
    fun `the summary counts the lines this notifier posted even when one is gone from the shade`() {
        notifier.postLine(line(100))
        notifier.postLine(line(101))
        // The user swiped the first line away, or the system had not listed it yet.
        manager.cancel("chat-25058", 100)
        notifier.postLine(line(102))
        val summary = shadowOf(manager).allNotifications.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("3 new lines", shadowOf(summary).contentText)
    }

    @Test
    fun `a line posted again keeps the count and cancelLines starts it again`() {
        notifier.postLine(line(100))
        notifier.postLine(line(100))
        notifier.cancelLines(25058L)
        notifier.postLine(line(101))
        val summary = shadowOf(manager).allNotifications.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("1 new line", shadowOf(summary).contentText)
    }

    @Test
    fun `without the permission nothing posts`() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        notifier.postLine(line(100))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun `cancelLines removes the lines and the summary of the room only`() {
        notifier.postLine(line(100))
        notifier.postLine(line(200, chatId = 99L))
        notifier.cancelLines(25058L)
        val left = shadowOf(manager).allNotifications.map { assertNotNull(it.group) }.toSet()
        assertEquals(setOf("chat_99"), left)
    }

    @Test
    fun `markRead makes the next summary count the new lines only and keeps the posted ones`() {
        notifier.postLine(line(100))
        notifier.postLine(line(101))
        notifier.postLine(line(200, chatId = 99L))
        notifier.markRead(25058L)
        notifier.postLine(line(102))
        val summary = shadowOf(manager).allNotifications.single {
            it.flags and Notification.FLAG_GROUP_SUMMARY != 0 && it.group == chatGroupKey(25058L)
        }
        assertEquals("1 new line", shadowOf(summary).contentText)
        // the three lines and the summary stay in the shade, and the other room keeps its own count.
        assertEquals(4, shadowOf(manager).allNotifications.count { it.group == chatGroupKey(25058L) })
        val other = shadowOf(manager).allNotifications.single {
            it.flags and Notification.FLAG_GROUP_SUMMARY != 0 && it.group == chatGroupKey(99L)
        }
        assertEquals("1 new line", shadowOf(other).contentText)
    }
}
