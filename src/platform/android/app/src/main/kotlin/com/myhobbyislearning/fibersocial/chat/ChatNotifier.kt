package com.myhobbyislearning.fibersocial.chat

import android.app.Notification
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
import com.myhobbyislearning.fibersocial.notifications.ChatLineNotification
import com.myhobbyislearning.fibersocial.notifications.EXTRA_GROUP_ID
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.NotificationPayloadKeys

/** Intent extra: the chat room a chat notification opens. Travels with `EXTRA_GROUP_ID`. */
const val EXTRA_CHAT_ID = NotificationPayloadKeys.CHAT_ID

/** Id of the channel of the persistent "In #<group>" notification. */
internal const val CHANNEL_CHAT_ROOM = "chat_room"

/** Id of the channel of the line notifications. */
internal const val CHANNEL_CHAT_MESSAGES = "chat_messages"

/** The notification id of the persistent notification (the service's foreground notification). */
internal const val CHAT_ROOM_NOTIFICATION_ID = 7001

/** Intent action of the persistent notification's Leave button, handled by [ChatRoomService]. */
internal const val ACTION_LEAVE_CHAT_ROOM = "com.myhobbyislearning.fibersocial.action.LEAVE_CHAT_ROOM"

/** What the persistent notification says. Fixed text, from the plan (section 8 of group-chat.md). */
internal const val CHAT_ROOM_TEXT = "Live notifications on. Leaves after 8 hours with no activity."

/** The label of the persistent notification's one action. */
internal const val CHAT_ROOM_LEAVE_LABEL = "Leave"

/**
 * Posts the notifications of the joined chat room (chat-7e) and owns their two channels:
 * the persistent low-importance "In a chat room" notification that the foreground service
 * shows, and the "Chat messages" line notifications, grouped by room under a summary.
 *
 * Every tap is an explicit-component [PendingIntent] (the app's own [MainActivity] or
 * [ChatRoomService]), with a data URI that is distinct per destination, because PendingIntents
 * are matched by `Intent.filterEquals`, which ignores extras. Nothing here names the package.
 */
class ChatNotifier(private val context: Context) {

    // The line ids this notifier posted per room, for the summary count. The system posts
    // asynchronously, so reading `activeNotifications` right after a post can miss the line.
    // A line the user dismissed still counts until the room ends.
    private val postedLines = mutableMapOf<Long, MutableSet<Int>>()

    /** Creates the two channels; safe to call repeatedly. */
    fun ensureChannels() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_CHAT_ROOM, "In a chat room", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shows while you are joined to a group chat room" },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHAT_MESSAGES,
                "Chat messages",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
                .apply { description = "New lines in the group chat room you joined" },
        )
    }

    /**
     * The persistent notification for [room]: title "In #<group name>", the fixed text, a tap that
     * opens the room, and one action, Leave. Low importance, no sound, ongoing.
     */
    fun roomNotification(room: JoinedChat): Notification {
        ensureChannels()
        return NotificationCompat.Builder(context, CHANNEL_CHAT_ROOM)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle("In #${room.groupName}")
            .setContentText(CHAT_ROOM_TEXT)
            .setContentIntent(chatTapIntent(CHAT_ROOM_NOTIFICATION_ID, room.chatId, room.groupId.value))
            .addAction(0, CHAT_ROOM_LEAVE_LABEL, leaveIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /**
     * Posts one line notification, one per line so lines of a room stack, under the room's group
     * with a summary titled "Chat messages" ("N new lines"). Does nothing when notifications are not
     * permitted. The title, text and group come from [chatLineNotification]; the tap opens the room.
     */
    fun postLine(notification: ChatLineNotification) {
        if (!canNotify()) {
            AppLog.d("ChatNotifier skipping a line — notifications not permitted")
            return
        }
        ensureChannels()
        val link = notification.deepLink
        val tag = lineTag(link.chatId)
        val line = NotificationCompat.Builder(context, CHANNEL_CHAT_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle(notification.title)
            .setContentText(notification.body)
            .setContentIntent(chatTapIntent(lineRequestCode(link.chatId), link.chatId, link.groupId.value))
            .setAutoCancel(true)
            .setGroup(notification.groupKey)
            .build()
        notifySafely(tag, lineId(notification.lineId), line)
        postSummary(notification)
    }

    private fun postSummary(notification: ChatLineNotification) {
        val link = notification.deepLink
        val lines = postedLines.getOrPut(link.chatId) { mutableSetOf() }
            .apply { add(lineId(notification.lineId)) }
            .size
        val summary = NotificationCompat.Builder(context, CHANNEL_CHAT_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_message)
            .setContentTitle("Chat messages")
            .setContentText(if (lines == 1) "1 new line" else "$lines new lines")
            .setContentIntent(chatTapIntent(summaryRequestCode(link.chatId), link.chatId, link.groupId.value))
            .setAutoCancel(true)
            .setGroup(notification.groupKey)
            .setGroupSummary(true)
            .build()
        notifySafely(summaryTag(link.chatId), 0, summary)
    }

    /**
     * Posts [notification]. The permission is checked by [canNotify] before; a revoke between the
     * check and the post ends in a [SecurityException], which is logged and not thrown (a missed
     * notification must not end the service).
     */
    private fun notifySafely(tag: String, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(tag, id, notification)
        } catch (e: SecurityException) {
            AppLog.error("chat notification not permitted", e)
        }
    }

    /**
     * The room [chatId] was opened: its lines are read, so the next summary counts new lines
     * only. Posted notifications stay as they are.
     */
    fun markRead(chatId: Long) {
        postedLines.remove(chatId)
    }

    /** Removes every line notification of the room [chatId], and its summary. */
    fun cancelLines(chatId: Long) {
        postedLines.remove(chatId)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.activeNotifications
            .filter { it.tag == lineTag(chatId) || it.tag == summaryTag(chatId) }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    /** The tap intent into the room: [MainActivity] with the chat and group ids as extras. */
    private fun chatTapIntent(requestCode: Int, chatId: Long, groupId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = "fibersocial://chat/$chatId".toUri()
            putExtra(EXTRA_CHAT_ID, chatId)
            putExtra(EXTRA_GROUP_ID, groupId)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun leaveIntent(): PendingIntent {
        val intent = Intent(context, ChatRoomService::class.java).apply { action = ACTION_LEAVE_CHAT_ROOM }
        return PendingIntent.getService(
            context,
            LEAVE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun canNotify(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

    private companion object {
        const val LEAVE_REQUEST_CODE = 7002
        fun lineTag(chatId: Long) = "chat-$chatId"
        fun summaryTag(chatId: Long) = "chat-summary-$chatId"

        /** Line ids grow past Int range in time, so the notification id keeps the low 31 bits. */
        fun lineId(lineId: Long): Int = (lineId and 0x7fffffffL).toInt()

        // Request codes are per room for the tap, so two rooms never share a PendingIntent; the
        // URI is per room as well. One room is joined at a time, so a hash is enough.
        fun lineRequestCode(chatId: Long): Int = (chatId and 0x3fffffffL).toInt() * 2
        fun summaryRequestCode(chatId: Long): Int = lineRequestCode(chatId) + 1
    }
}
