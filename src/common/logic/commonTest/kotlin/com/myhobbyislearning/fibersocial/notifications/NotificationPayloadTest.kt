package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationPayloadTest {

    private fun message(root: Long, id: Long, preview: String = "p") =
        NewMessageNotification(root, id, "Sender", "Subject", preview)

    private fun reminder() = ScheduledReminder("ev/1", "Title", 1_700_000_000_000, ReminderKind.SOON)

    @Test
    fun newEventPayloadRoundTripsToAnEventLinkWithItsGroup() {
        val payload = NotificationPayload.newEvent(NewEventNotification("ev/1", "T", "G", GroupId(42), "Sat"))
        assertEquals(DeepLink.Event("ev/1", GroupId(42L)), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun reminderPayloadRoundTripsToAnEventLinkWithoutAGroup() {
        val payload = NotificationPayload.reminder(reminder())
        assertEquals(mapOf<Any?, String>(NotificationPayloadKeys.EVENT_PERMALINK to "ev/1"), payload)
        assertEquals(DeepLink.Event("ev/1", null), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun replyPayloadRoundTripsToATopicLink() {
        val payload = NotificationPayload.reply(NewReplyNotification(TopicId(7), "T", "G", 2))
        assertEquals(DeepLink.Topic(TopicId(7)), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun chatLinePayloadRoundTripsToAChatLinkWithItsGroup() {
        val line = ChatLineNotification("Ann in #G", "hi", "chat_7", DeepLink.Chat(7L, GroupId(3L)), lineId = 9L)
        val payload = NotificationPayload.chatLine(line)
        assertEquals(
            mapOf<Any?, String>(NotificationPayloadKeys.CHAT_ID to "7", NotificationPayloadKeys.GROUP_ID to "3"),
            payload,
        )
        assertEquals(DeepLink.Chat(7L, GroupId(3L)), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun aChatIdWithNoGroupFallsBackToNoLink() {
        val payload = mapOf<Any?, String>(NotificationPayloadKeys.CHAT_ID to "7")
        assertNull(NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun groupPostsPayloadRoundTripsToAGroupLink() {
        val payload = NotificationPayload.groupPosts(NewGroupPostsNotification(GroupId(3), "G", listOf("a")))
        assertEquals(DeepLink.Group(GroupId(3)), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun messagePayloadRoundTripsToTheConversationAndNewestMessage() {
        val conversation = collapseMessageBatch(listOf(message(5, 10), message(5, 12))).single()
        val payload = NotificationPayload.message(conversation)
        assertEquals(
            mapOf<Any?, String>(
                NotificationPayloadKeys.MESSAGE_THREAD_ID to "5",
                NotificationPayloadKeys.MESSAGE_ID to "12",
            ),
            payload,
        )
        assertEquals(DeepLink.Message(5, 12), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun bareMyPostsKeyFromAnOlderBuildStillOpensMyPosts() {
        val payload = mapOf<Any?, String>(NotificationPayloadKeys.OPEN_MY_POSTS to "true")
        assertEquals(DeepLink.MyPosts, NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun aPayloadWithNoKnownKeyHasNoDestination() {
        assertNull(NotificationPayload.toDeepLink(emptyMap<Any?, String>()))
        assertNull(NotificationPayload.toDeepLink(mapOf<Any?, Any?>("topic_id" to 7L)))
    }

    @Test
    fun anIdOfZeroStringStaysZero() {
        val payload = mapOf<Any?, String>(NotificationPayloadKeys.TOPIC_ID to "0")
        assertEquals(DeepLink.Topic(TopicId(0)), NotificationPayload.toDeepLink(payload))
    }

    @Test
    fun aNonNumericIdHasNoDestination() {
        assertNull(NotificationPayload.toDeepLink(mapOf<Any?, String>(NotificationPayloadKeys.TOPIC_ID to "abc")))
        assertNull(NotificationPayload.toDeepLink(mapOf<Any?, String>(NotificationPayloadKeys.GROUP_ID to "1.5")))
    }

    @Test
    fun aBlankPermalinkStillOpensAnEventLinkAsOnMain() {
        // Main never filtered blank permalinks, so this stays an Event link with that text.
        assertEquals(
            DeepLink.Event("", null),
            NotificationPayload.toDeepLink(mapOf<Any?, String>(NotificationPayloadKeys.EVENT_PERMALINK to "")),
        )
        assertEquals(
            DeepLink.Event("  ", null),
            NotificationPayload.toDeepLink(mapOf<Any?, String>(NotificationPayloadKeys.EVENT_PERMALINK to "  ")),
        )
    }

    @Test
    fun aLongValueWhereAStringIsExpectedHasNoDestination() {
        assertNull(NotificationPayload.toDeepLink(mapOf<Any?, Any?>(NotificationPayloadKeys.GROUP_ID to 3L)))
        assertNull(NotificationPayload.toDeepLink(mapOf<Any?, Any?>(NotificationPayloadKeys.EVENT_PERMALINK to 3L)))
    }

    @Test
    fun theOpenMessagesFlagAloneHasNoDestination() {
        assertNull(NotificationPayload.toDeepLink(mapOf<Any?, String>(NotificationPayloadKeys.OPEN_MESSAGES to "true")))
    }

    @Test
    fun keysKeepTheirWireStrings() {
        // Pending notifications posted by an older build still carry these exact strings.
        assertEquals("event_permalink", NotificationPayloadKeys.EVENT_PERMALINK)
        assertEquals("event_group_id", NotificationPayloadKeys.EVENT_GROUP_ID)
        assertEquals("open_my_posts", NotificationPayloadKeys.OPEN_MY_POSTS)
        assertEquals("topic_id", NotificationPayloadKeys.TOPIC_ID)
        assertEquals("message_thread_id", NotificationPayloadKeys.MESSAGE_THREAD_ID)
        assertEquals("message_id", NotificationPayloadKeys.MESSAGE_ID)
        assertEquals("open_messages", NotificationPayloadKeys.OPEN_MESSAGES)
        assertEquals("group_id", NotificationPayloadKeys.GROUP_ID)
    }

    @Test
    fun emptyMessageBatchCollapsesToNothing() {
        assertEquals(emptyList(), collapseMessageBatch(emptyList()))
    }

    @Test
    fun messagesOfOneConversationCollapseToOneEntryWithTheNewestMessage() {
        val result = collapseMessageBatch(listOf(message(5, 10), message(5, 12, "newest"), message(5, 11)))
        assertEquals(1, result.size)
        assertEquals(3, result[0].count)
        assertEquals(12, result[0].newest.messageId)
        assertEquals("newest", result[0].newest.preview)
    }

    @Test
    fun conversationsKeepOrderOfFirstAppearance() {
        val result = collapseMessageBatch(listOf(message(8, 1), message(5, 2), message(8, 3)))
        assertEquals(listOf(8L, 5L), result.map { it.rootId })
        assertEquals(listOf(2, 1), result.map { it.count })
    }
}
