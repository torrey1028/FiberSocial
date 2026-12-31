package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.debug.AppLog
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitSecond
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

/**
 * Posts the event notifications (reminders and new events) via `UNUserNotificationCenter` — the iOS
 * counterpart of Android's `SyncNotifier` + `ReminderScheduler` in one: on iOS a
 * scheduled local notification IS the reminder, fired by the OS with no receiver or
 * boot-rescheduling machinery.
 *
 * Identifiers use the event permalink directly (`new-event/<permalink>`,
 * `reminder/<permalink>/<kind>/<fireAt>`), giving the same stack/replace semantics
 * Android derives from [EventNotificationContent]'s ID math, minus its hash-collision
 * caveats: different events always stack, kinds never collide. One divergence: a
 * delivered DAY_BEFORE banner isn't replaced when SOON fires (both reminders are
 * pre-registered with the OS, so they need distinct identifiers, and delivered-
 * notification replacement keys on the identifier) — the event's two reminders can
 * both sit in Notification Center. Display copy comes from the shared helper.
 */
class IosSyncNotifier(
    private val center: UNUserNotificationCenter = UNUserNotificationCenter.currentNotificationCenter(),
) {

    /** Prompts for notification permission (no-op if already decided); logs refusal. */
    fun requestAuthorization() {
        center.requestAuthorizationWithOptions(
            UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
        ) { granted, error ->
            AppLog.d("notification authorization granted=$granted error=${error?.localizedDescription ?: "none"}")
        }
    }

    /**
     * Asks for notification permission when it is not decided yet and returns whether it is
     * granted (the Join action of the chat screen waits for it). When the user refused earlier
     * the system shows nothing and the answer is false.
     */
    suspend fun requestAuthorizationAndAwait(): Boolean = suspendCoroutine { continuation ->
        center.requestAuthorizationWithOptions(
            UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
        ) { granted, error ->
            AppLog.d("notification authorization granted=$granted error=${error?.localizedDescription ?: "none"}")
            continuation.resume(granted)
        }
    }

    /** Announces an event newly added to one of the user's groups (posts immediately). */
    fun showNewEvent(notification: NewEventNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(EventNotificationContent.newEventTitle(notification.groupName))
            setBody(EventNotificationContent.newEventText(notification.eventTitle, notification.whenText))
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(NotificationPayload.newEvent(notification))
        }
        val identifier = IosNotificationIds.newEvent(notification.eventPermalink)
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier,
            content = content,
            trigger = null, // deliver now
        )
        center.replaceDelivered(identifier)
        center.addNotificationRequest(request) { error ->
            error?.let { AppLog.d("showNewEvent(${notification.eventPermalink}) failed: ${it.localizedDescription}") }
        }
    }

    /**
     * Announces new replies in a topic the user posted in (posts immediately). The
     * identifier is per-topic, so a later batch for the same topic replaces the earlier
     * banner (with a fresh count) while different topics stack — mirroring Android's
     * per-topic tag.
     */
    fun showNewReplies(notification: NewReplyNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(MyPostsNotificationContent.replyTitle(notification))
            setBody(MyPostsNotificationContent.replyText(notification))
            setSound(UNNotificationSound.defaultSound)
            // Opens the topic itself, over the My Posts feed so back lands there (#351).
            // iOS has no group-summary notification, so unlike Android there is no
            // spans-several-topics case that has to fall back to the bare feed.
            setUserInfo(NotificationPayload.reply(notification))
            // Coalesces all reply notifications into one Notification Center stack —
            // iOS's own grouping, so no explicit summary notification is needed here
            // (unlike Android's group-summary pattern).
            setThreadIdentifier("my-posts-replies")
        }
        val identifier = IosNotificationIds.replies(notification.topicId)
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier,
            content = content,
            trigger = null, // deliver now
        )
        center.replaceDelivered(identifier)
        center.addNotificationRequest(request) { error ->
            error?.let { AppLog.d("showNewReplies(${notification.topicId}) failed: ${it.localizedDescription}") }
        }
    }

    /**
     * Announces new private messages (posts immediately), one banner per CONVERSATION.
     *
     * Takes the whole batch rather than one notification at a time (unlike [showNewReplies],
     * whose input is already one entry per topic): the planner emits one
     * [NewMessageNotification] per *message*, so several messages in one conversation would
     * otherwise become several banners for the same thread. Grouping them here keeps that
     * collapsing rule identical to Android's, in one place per platform.
     *
     * The identifier is per-conversation, so a later batch in the same conversation
     * replaces the earlier banner (with a fresh count) while different conversations stack.
     * `threadIdentifier` coalesces them into one Notification Center stack — iOS's own
     * grouping, so no explicit summary notification is needed (unlike Android's).
     */
    fun showNewMessages(batch: List<NewMessageNotification>) {
        collapseMessageBatch(batch).forEach { showNewMessage(it) }
    }

    private fun showNewMessage(banner: MessageConversation) {
        val notification = banner.newest
        val rootId = banner.rootId
        val content = UNMutableNotificationContent().apply {
            setTitle(MessageNotificationContent.messageTitle(notification))
            setBody(MessageNotificationContent.messageText(notification, banner.count))
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(NotificationPayload.message(banner))
            setThreadIdentifier("new-messages")
        }
        val identifier = IosNotificationIds.messageThread(rootId)
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier,
            content = content,
            trigger = null, // deliver now
        )
        center.replaceDelivered(identifier)
        center.addNotificationRequest(request) { error ->
            error?.let { AppLog.d("showNewMessages($rootId) failed: ${it.localizedDescription}") }
        }
    }

    /**
     * Announces new forum posts in a group the user subscribed to (issue #510), one banner
     * per group. The identifier is per-group, so a later sync replaces that group's earlier
     * banner with a current summary while different groups stack; `threadIdentifier`
     * coalesces them into one Notification Center stack, iOS's own grouping.
     */
    fun showGroupPosts(notification: NewGroupPostsNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(GroupPostsNotificationContent.groupPostsTitle(notification))
            setBody(GroupPostsNotificationContent.groupPostsText(notification))
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(NotificationPayload.groupPosts(notification))
            setThreadIdentifier("group-posts")
        }
        val identifier = IosNotificationIds.groupPosts(notification.groupId)
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier,
            content = content,
            trigger = null, // deliver now
        )
        center.replaceDelivered(identifier)
        center.addNotificationRequest(request) { error ->
            error?.let {
                AppLog.d("showGroupPosts(${notification.groupId}) failed: ${it.localizedDescription}")
            }
        }
    }

    /**
     * Shows one line of the joined chat room as a banner (chat-7f), posted immediately while the
     * app is open. The identifier holds the line id, so lines of one room stack instead of
     * replacing each other; `threadIdentifier` is the room's group key (`chat_<chatId>`), iOS's
     * own grouping, so no summary is posted. The tap payload carries the chat and group ids.
     */
    fun showChatLine(notification: ChatLineNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(notification.title)
            setBody(notification.body)
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(NotificationPayload.chatLine(notification))
            setThreadIdentifier(notification.groupKey)
        }
        val identifier = IosNotificationIds.chatLine(notification.deepLink.chatId, notification.lineId)
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier,
            content = content,
            trigger = null, // deliver now
        )
        center.addNotificationRequest(request) { error ->
            // No title, body or name in the log: a chat line is private.
            error?.let { AppLog.d("showChatLine(${notification.deepLink.chatId}) failed: ${it.localizedDescription}") }
        }
    }

    /**
     * Shows "New activity in #<group>" for the joined chat room, posted by the background refresh
     * (chat-7g). It has no line text: the group page the check reads has none. The identifier is
     * per room, so a later check replaces the banner of the room instead of stacking one per
     * check; `threadIdentifier` is the room's group key, the same as the banners of lines. The tap
     * payload carries the chat and group ids.
     */
    fun showChatActivity(notification: ChatLineNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(notification.title)
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(NotificationPayload.chatLine(notification))
            setThreadIdentifier(notification.groupKey)
        }
        val identifier = IosNotificationIds.chatActivity(notification.deepLink.chatId)
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier,
            content = content,
            trigger = null, // deliver now
        )
        center.replaceDelivered(identifier)
        center.addNotificationRequest(request) { error ->
            // No title in the log: it holds the group name.
            error?.let { AppLog.d("showChatActivity(${notification.deepLink.chatId}) failed: ${it.localizedDescription}") }
        }
    }

    /**
     * Clears an already-delivered banner with [identifier] so the request that follows
     * lands as a genuine replacement.
     *
     * `addNotificationRequest` only reliably replaces *pending* requests; for one already
     * sitting in Notification Center, identifier-keyed replacement is unreliable in
     * practice and the user can end up with two stacked banners for the same event or
     * topic (an "N new replies" followed by a stale "M new replies"). Removing first makes
     * the replace explicit. Harmless when nothing was delivered.
     */
    private fun UNUserNotificationCenter.replaceDelivered(identifier: String) {
        removeDeliveredNotificationsWithIdentifiers(listOf(identifier))
    }

    /**
     * Registers a reminder to fire at [ScheduledReminder.fireAtEpochMs]. Idempotent:
     * re-adding the same identity replaces the identical pending request.
     */
    fun scheduleReminder(reminder: ScheduledReminder) {
        val content = UNMutableNotificationContent().apply {
            setTitle(EventNotificationContent.reminderTitle(reminder.kind))
            setBody(reminder.eventTitle)
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(NotificationPayload.reminder(reminder))
        }
        val fireDate = NSDate.dateWithTimeIntervalSince1970(reminder.fireAtEpochMs / 1000.0)
        val components = NSCalendar.currentCalendar.components(
            NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay or
                NSCalendarUnitHour or NSCalendarUnitMinute or NSCalendarUnitSecond,
            fromDate = fireDate,
        )
        val request = UNNotificationRequest.requestWithIdentifier(
            reminder.identifier,
            content = content,
            trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(components, repeats = false),
        )
        center.addNotificationRequest(request) { error ->
            error?.let { AppLog.d("scheduleReminder(${reminder.identifier}) failed: ${it.localizedDescription}") }
        }
    }

    /** Cancels a pending reminder; a no-op if it already fired or never existed. */
    fun cancelReminder(reminder: ScheduledReminder) {
        center.removePendingNotificationRequestsWithIdentifiers(listOf(reminder.identifier))
    }

    /** Removes every pending request and every delivered notification of the app. */
    fun removeAllNotifications() {
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
    }

    private val ScheduledReminder.identifier: String
        get() = IosNotificationIds.reminder(this)
}
