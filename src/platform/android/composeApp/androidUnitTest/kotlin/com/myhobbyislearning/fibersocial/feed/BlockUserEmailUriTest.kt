package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.blockUserEmailUri
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pure-function tests for [blockUserEmailUri] (issue #410's "notify the developer" step) —
 * no Compose/Android runtime involved, mirroring [ReportPostEmailUriTest].
 */
class BlockUserEmailUriTest {

    private val topic = FeedItem(
        id = TopicId(10L), groupId = GroupId(1L), groupName = "Fiber Fans", lastPostAt = null,
        author = RavelryUser(username = Username("starter")), title = "Anyone else finish the sock?",
        bodySummary = "", postCount = 3,
    )
    private val post = Post(id = 555L, user = RavelryUser(username = Username("someone")))

    @Test
    fun `mailto targets the developer address with a subject naming the blocked user`() {
        val uri = blockUserEmailUri(Username("someone"))
        assertTrue(uri.startsWith("mailto:myhobbyislearning@gmail.com?"))
        assertTrue(uri.contains("subject=FiberSocial%20user%20block%3A%20someone"))
    }

    @Test
    fun `body identifies the blocked user with no other context`() {
        val uri = blockUserEmailUri(Username("someone"))
        val body = uri.substringAfter("body=")
        assertTrue(body.contains("someone"))
        assertFalse(body.contains("Topic%3A"))
    }

    @Test
    fun `body includes a real topic link when topic and group permalink are known`() {
        val uri = blockUserEmailUri(Username("someone"), topic = topic, post = post, groupPermalink = "fiber-fans")
        val body = uri.substringAfter("body=")
        assertTrue(body.contains("https%3A%2F%2Fwww.ravelry.com%2Fdiscuss%2Ffiber-fans%2F10"))
        assertTrue(body.contains("555"))
    }

    @Test
    fun `body omits the topic link without a group permalink even with a topic`() {
        val uri = blockUserEmailUri(Username("someone"), topic = topic, post = post, groupPermalink = null)
        val body = uri.substringAfter("body=")
        assertTrue(body.contains("Anyone%20else%20finish%20the%20sock"))
        assertFalse(body.contains("Topic%20link"))
    }
}
