package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.notifications.KnownTopicActivity
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * [TopicId] is a value class that must read and write the bare number: the Ravelry JSON and every
 * stored value predate it and must decode and re-encode byte-identical.
 */
class TopicIdTest {
    private val json = Json

    private fun <T> roundTrip(serializer: kotlinx.serialization.KSerializer<T>, saved: String) {
        assertEquals(saved, json.encodeToString(serializer, json.decodeFromString(serializer, saved)))
    }

    @Test
    fun `saved muted topics decode and re-encode byte-identical`() =
        roundTrip(SetSerializer(TopicId.serializer()), "[5,6]")

    @Test
    fun `saved notification state with known topics keeps its string keys`() {
        val saved = """{"knownTopics":{"1":{"postCount":3,"lastSeenMs":456}}}"""
        roundTrip(NotificationState.serializer(), saved)
        val state = json.decodeFromString(NotificationState.serializer(), saved)
        assertEquals(KnownTopicActivity(3, 456L), state.knownTopics[TopicId(1L)])
    }

    @Test
    fun `Ravelry topic JSON keeps a plain number for id`() {
        val saved = """{"id":100,"title":"T","forum_id":42}"""
        val topic = json.decodeFromString(Topic.serializer(), saved)
        assertEquals(TopicId(100L), topic.id)
        assertEquals(ForumId(42L), topic.forumId)
        assertEquals(saved, json.encodeToString(Topic.serializer(), topic))
    }

    @Test
    fun `a topic id and a group id or forum id with the same number are different values`() {
        assertNotEquals<Any>(TopicId(5L), GroupId(5L))
        assertNotEquals<Any>(TopicId(5L), ForumId(5L))
        assertEquals("5", TopicId(5L).toString())
    }

    @Test
    fun `the topic id builds the topic paths as the bare number`() {
        assertEquals("/topics/77.json", RavelryEndpoints.topic(TopicId(77L)))
        assertEquals("/topics/77/posts.json", RavelryEndpoints.topicPosts(TopicId(77L)))
        assertEquals("/topics/77/reply.json", RavelryEndpoints.topicReply(TopicId(77L)))
        assertEquals("/topics/77/read.json", RavelryEndpoints.topicRead(TopicId(77L)))
    }
}
