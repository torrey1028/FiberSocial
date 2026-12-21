package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class IosNotificationPlanTest {

    private fun reminder(kind: ReminderKind) = ScheduledReminder("ev/1", "Title", 1_700_000_000_000, kind)

    @Test
    fun identifiersUseTheirOwnPrefixes() {
        assertEquals("new-event/ev/1", IosNotificationIds.newEvent("ev/1"))
        assertEquals("topic-replies/7", IosNotificationIds.replies(TopicId(7)))
        assertEquals("message-thread/9", IosNotificationIds.messageThread(9))
        assertEquals("group-posts/3", IosNotificationIds.groupPosts(GroupId(3)))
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
        assertNotEquals(
            IosNotificationIds.reminder(reminder(ReminderKind.DAY_BEFORE)),
            IosNotificationIds.reminder(reminder(ReminderKind.SOON)),
        )
    }
}
