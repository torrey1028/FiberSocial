package com.myhobbyislearning.fibersocial.notifications

import kotlin.test.Test
import kotlin.test.assertEquals

class IosNotificationPlanTest {

    private fun message(root: Long, id: Long, preview: String = "p") =
        NewMessageNotification(root, id, "Sender", "Subject", preview)

    private fun reminder(kind: ReminderKind) = ScheduledReminder("ev/1", "Title", 1_700_000_000_000, kind)

    @Test
    fun identifiersUseTheirOwnPrefixes() {
        assertEquals("new-event/ev/1", IosNotificationIds.newEvent("ev/1"))
        assertEquals("topic-replies/7", IosNotificationIds.replies(7))
        assertEquals("message-thread/9", IosNotificationIds.messageThread(9))
        assertEquals("group-posts/3", IosNotificationIds.groupPosts(3))
    }

    @Test
    fun reminderIdentifierCarriesEventKindAndFireTime() {
        assertEquals(
            "reminder/ev/1/SOON/1700000000000",
            IosNotificationIds.reminder(reminder(ReminderKind.SOON)),
        )
    }

    @Test
    fun twoRemindersOfOneEventNeverShareAnIdentifier() {
        assertNotEqualsIds(
            IosNotificationIds.reminder(reminder(ReminderKind.DAY_BEFORE)),
            IosNotificationIds.reminder(reminder(ReminderKind.SOON)),
        )
    }

    private fun assertNotEqualsIds(a: String, b: String) = kotlin.test.assertNotEquals(a, b)

    @Test
    fun newEventUserInfoHasPermalinkAndGroupIdAsString() {
        val info = newEventUserInfo(NewEventNotification("ev/1", "T", "G", 42, "Sat"))
        assertEquals(
            mapOf<Any?, String>(NOTIFICATION_EVENT_PERMALINK_KEY to "ev/1", NOTIFICATION_EVENT_GROUP_ID_KEY to "42"),
            info,
        )
    }

    @Test
    fun reminderUserInfoHasOnlyThePermalink() {
        assertEquals(
            mapOf<Any?, String>(NOTIFICATION_EVENT_PERMALINK_KEY to "ev/1"),
            reminderUserInfo(reminder(ReminderKind.SOON)),
        )
    }

    @Test
    fun replyAndGroupUserInfoUseDecimalStrings() {
        assertEquals(
            mapOf<Any?, String>(NOTIFICATION_TOPIC_ID_KEY to "7"),
            replyUserInfo(NewReplyNotification(7, "T", "G", 2)),
        )
        assertEquals(
            mapOf<Any?, String>(NOTIFICATION_GROUP_ID_KEY to "3"),
            groupPostsUserInfo(NewGroupPostsNotification(3, "G", listOf("a"))),
        )
    }

    @Test
    fun emptyMessageBatchPlansNoBanners() {
        assertEquals(emptyList(), planMessageBanners(emptyList()))
    }

    @Test
    fun messagesOfOneConversationCollapseToOneBannerWithTheNewestMessage() {
        val banners = planMessageBanners(listOf(message(5, 10), message(5, 12, "newest"), message(5, 11)))
        assertEquals(1, banners.size)
        assertEquals(3, banners[0].count)
        assertEquals(12, banners[0].newest.messageId)
        assertEquals("newest", banners[0].newest.preview)
    }

    @Test
    fun conversationsKeepOrderOfFirstAppearance() {
        val banners = planMessageBanners(listOf(message(8, 1), message(5, 2), message(8, 3)))
        assertEquals(listOf(8L, 5L), banners.map { it.rootId })
        assertEquals(listOf(2, 1), banners.map { it.count })
    }

    @Test
    fun bannerUserInfoNamesTheConversationAndTheNewestMessage() {
        val banner = planMessageBanners(listOf(message(5, 10), message(5, 12))).single()
        assertEquals(
            mapOf<Any?, String>(NOTIFICATION_MESSAGE_THREAD_ID_KEY to "5", NOTIFICATION_MESSAGE_ID_KEY to "12"),
            banner.userInfo,
        )
    }
}
