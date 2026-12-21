package com.myhobbyislearning.fibersocial.feed.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TopicUnreadTest {

    private fun topic(postsCount: Int, lastRead: Int) =
        Topic(id = TopicId(1), title = "t", postsCount = postsCount, lastRead = lastRead)

    @Test
    fun `fully read topic has no unread posts`() {
        val topic = topic(postsCount = 7, lastRead = 7)
        assertEquals(0, topic.unreadCount)
        assertFalse(topic.hasUnread)
    }

    @Test
    fun `topic with no posts and no marker has no unread posts`() {
        val topic = topic(postsCount = 0, lastRead = 0)
        assertEquals(0, topic.unreadCount)
        assertFalse(topic.hasUnread)
    }

    @Test
    fun `posts past the marker are unread`() {
        val topic = topic(postsCount = 10, lastRead = 4)
        assertEquals(6, topic.unreadCount)
        assertTrue(topic.hasUnread)
    }

    @Test
    fun `never read topic counts every post as unread`() {
        val topic = topic(postsCount = 3, lastRead = 0)
        assertEquals(3, topic.unreadCount)
        assertTrue(topic.hasUnread)
    }

    @Test
    fun `marker ahead of the count gives zero and not a negative`() {
        val topic = topic(postsCount = 5, lastRead = 8)
        assertEquals(0, topic.unreadCount)
        assertFalse(topic.hasUnread)
    }
}
