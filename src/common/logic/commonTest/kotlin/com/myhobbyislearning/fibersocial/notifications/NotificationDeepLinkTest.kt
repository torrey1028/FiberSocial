package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationDeepLinkTest {
    private fun resolve(
        permalink: String? = null,
        eventGroupId: Long? = null,
        topicId: Long? = null,
        threadId: Long? = null,
        messageId: Long? = null,
        groupId: Long? = null,
        messages: Boolean = false,
        myPosts: Boolean = false,
        chatId: Long? = null,
    ) = resolveNotificationDeepLink(
        permalink, eventGroupId?.let(::GroupId), topicId?.let(::TopicId), threadId, messageId,
        groupId?.let(::GroupId), messages, myPosts, chatId,
    )

    @Test
    fun `a chat id with its group opens the room`() =
        assertEquals(DeepLink.Chat(9L, GroupId(1L)), resolve(chatId = 9L, groupId = 1L))

    @Test
    fun `a chat id with no group opens nothing`() = assertNull(resolve(chatId = 9L))

    @Test
    fun `a message beats a chat`() =
        assertEquals(DeepLink.Message(3L, 0L), resolve(threadId = 3L, chatId = 9L, groupId = 1L))

    @Test
    fun `nothing present gives no link`() = assertNull(resolve())

    @Test
    fun `event with group`() = assertEquals(DeepLink.Event("e", GroupId(5L)), resolve(permalink = "e", eventGroupId = 5L))

    @Test
    fun `event without group`() = assertEquals(DeepLink.Event("e", null), resolve(permalink = "e"))

    @Test
    fun `topic alone`() = assertEquals(DeepLink.Topic(TopicId(7L)), resolve(topicId = 7L))

    @Test
    fun `message with id`() = assertEquals(DeepLink.Message(3L, 9L), resolve(threadId = 3L, messageId = 9L))

    @Test
    fun `message without id uses zero`() = assertEquals(DeepLink.Message(3L, 0L), resolve(threadId = 3L))

    @Test
    fun `group alone`() = assertEquals(DeepLink.Group(GroupId(1L)), resolve(groupId = 1L))

    @Test
    fun `messages flag alone`() = assertEquals(DeepLink.Messages, resolve(messages = true))

    @Test
    fun `my posts flag alone`() = assertEquals(DeepLink.MyPosts, resolve(myPosts = true))

    @Test
    fun `event beats topic`() = assertEquals(DeepLink.Event("e", null), resolve(permalink = "e", topicId = 7L))

    @Test
    fun `topic beats message`() = assertEquals(DeepLink.Topic(TopicId(7L)), resolve(topicId = 7L, threadId = 3L))

    @Test
    fun `message beats group`() = assertEquals(DeepLink.Message(3L, 0L), resolve(threadId = 3L, groupId = 1L))

    @Test
    fun `group beats messages flag`() = assertEquals(DeepLink.Group(GroupId(1L)), resolve(groupId = 1L, messages = true))

    @Test
    fun `messages flag beats my posts flag`() = assertEquals(DeepLink.Messages, resolve(messages = true, myPosts = true))

    @Test
    fun `group beats my posts flag`() = assertEquals(DeepLink.Group(GroupId(1L)), resolve(groupId = 1L, myPosts = true))

    @Test
    fun `event beats every other field when all are set`() = assertEquals(
        DeepLink.Event("e", GroupId(5L)),
        resolve(
            permalink = "e", eventGroupId = 5L, topicId = 7L, threadId = 3L, messageId = 9L,
            groupId = 1L, messages = true, myPosts = true,
        ),
    )

    @Test
    fun `topic beats group and both flags`() = assertEquals(
        DeepLink.Topic(TopicId(7L)),
        resolve(topicId = 7L, groupId = 1L, messages = true, myPosts = true),
    )
}
