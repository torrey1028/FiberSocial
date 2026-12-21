package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val NOW_MS = 1_800_000_000_000L
private val GROUPS = mapOf(9L to "Example Fiber Circle")

private fun topic(id: Long, postsCount: Int, lastRead: Int = 0, forumId: Long = 9L) = Topic(
    id = TopicId(id),
    title = "Topic $id",
    forumId = ForumId(forumId),
    postsCount = postsCount,
    lastRead = lastRead,
)

class MyPostsNotificationPlannerTest {

    @Test
    fun `a null known map seeds silently`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = null,
            myTopics = listOf(topic(1L, postsCount = 7)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
        assertEquals(KnownTopicActivity(7, NOW_MS), plan.newKnownTopics.getValue(TopicId(1L)))
    }

    @Test
    fun `an empty known map seeds silently too`() {
        // One glitchy sync that persisted an empty map must not turn the next healthy
        // one into a notification storm (same rule as EventNotificationPlanner).
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = emptyMap(),
            myTopics = listOf(topic(1L, postsCount = 7)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
    }

    @Test
    fun `growth beyond the known count and read marker notifies with the unread delta`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(topic(1L, postsCount = 6, lastRead = 3)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        val n = plan.notifications.single()
        assertEquals(3, n.newReplyCount)
        assertEquals("Example Fiber Circle", n.groupName)
    }

    @Test
    fun `an injected pin with growth never notifies`() {
        // The issue #458 injected pin, as the runner resolves it. My Posts hides it.
        val pin = topic(9L, postsCount = 50, forumId = 999L)
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(9L) to KnownTopicActivity(postCount = 40, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(pin),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
            injectedPinIds = setOf(TopicId(9L)),
        )
        assertTrue(plan.notifications.isEmpty())
    }

    @Test
    fun `an injected pin is never seeded into the known map`() {
        val pin = topic(9L, postsCount = 50, forumId = 999L)
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = null,
            myTopics = listOf(pin, topic(1L, postsCount = 7)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
            injectedPinIds = setOf(TopicId(9L)),
        )
        assertTrue(TopicId(9L) !in plan.newKnownTopics)
        assertTrue(TopicId(1L) in plan.newKnownTopics)
    }

    @Test
    fun `a sticky topic in the user's own forum still notifies`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(topic(1L, postsCount = 6, lastRead = 3).copy(sticky = true)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertEquals(1, plan.notifications.size)
    }

    @Test
    fun `already-read growth stays quiet`() {
        // The user's own reply grows the count but advances their read marker.
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(topic(1L, postsCount = 4, lastRead = 4)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
        // But the baseline still advances for the next sync.
        assertEquals(4, plan.newKnownTopics.getValue(TopicId(1L)).postCount)
    }

    @Test
    fun `a partially-read batch notifies only the unread remainder`() {
        // 3 known -> 8 posts, user has read up to 6: notify the 2 they haven't seen,
        // not the 5 the sync technically observed.
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(topic(1L, postsCount = 8, lastRead = 6)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertEquals(2, plan.notifications.single().newReplyCount)
    }

    @Test
    fun `an unknown topic seeds silently even when others notify`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(
                topic(1L, postsCount = 5),
                topic(2L, postsCount = 9), // never seen before: no prior count to diff
            ),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertEquals(listOf(TopicId(1L)), plan.notifications.map { it.topicId })
        assertEquals(9, plan.newKnownTopics.getValue(TopicId(2L)).postCount)
    }

    @Test
    fun `an unattributed forum keeps an empty group name`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(topic(1L, postsCount = 5, forumId = 999L)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertEquals("", plan.notifications.single().groupName)
    }

    @Test
    fun `topics unseen past the retention window are pruned`() {
        val staleMs = NOW_MS - 61L * 24 * 60 * 60 * 1000
        val freshMs = NOW_MS - 1L * 24 * 60 * 60 * 1000
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(
                TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = staleMs),
                TopicId(2L) to KnownTopicActivity(postCount = 4, lastSeenMs = freshMs),
            ),
            myTopics = emptyList(),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        assertEquals(setOf(TopicId(2L)), plan.newKnownTopics.keys)
    }

    @Test
    fun `a currently-seen topic refreshes its retention stamp`() {
        val staleMs = NOW_MS - 61L * 24 * 60 * 60 * 1000
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = staleMs)),
            myTopics = listOf(topic(1L, postsCount = 3)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
        )
        // Pruned for staleness but re-seeded by being visible — with a fresh stamp.
        assertEquals(KnownTopicActivity(3, NOW_MS), plan.newKnownTopics.getValue(TopicId(1L)))
    }

    @Test
    fun `a muted topic is not notified but its count still advances`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1)),
            myTopics = listOf(topic(1L, postsCount = 20, lastRead = 3)),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
            mutedTopics = setOf(TopicId(1L)),
        )
        assertTrue(plan.notifications.isEmpty())
        // Count keeps advancing so an unmute later measures growth from here, not from 3.
        assertEquals(20, plan.newKnownTopics.getValue(TopicId(1L)).postCount)
    }

    @Test
    fun `muting one topic leaves others notifying`() {
        val plan = MyPostsNotificationPlanner.plan(
            knownTopics = mapOf(
                TopicId(1L) to KnownTopicActivity(postCount = 3, lastSeenMs = NOW_MS - 1),
                TopicId(2L) to KnownTopicActivity(postCount = 4, lastSeenMs = NOW_MS - 1),
            ),
            myTopics = listOf(
                topic(1L, postsCount = 9, lastRead = 3),
                topic(2L, postsCount = 6, lastRead = 4),
            ),
            groupNamesByForumId = GROUPS.mapKeys { ForumId(it.key) },
            nowMs = NOW_MS,
            mutedTopics = setOf(TopicId(1L)),
        )
        assertEquals(listOf(TopicId(2L)), plan.notifications.map { it.topicId })
    }
}

class MyPostsNotificationContentTest {

    private fun notification(count: Int, groupName: String = "Example Fiber Circle") =
        NewReplyNotification(topicId = TopicId(1L), topicTitle = "Cast-on question", groupName = groupName, newReplyCount = count)

    @Test
    fun `text uses singular and plural reply wording`() {
        assertEquals(
            "1 new reply in Example Fiber Circle",
            MyPostsNotificationContent.replyText(notification(1)),
        )
        assertEquals(
            "3 new replies in Example Fiber Circle",
            MyPostsNotificationContent.replyText(notification(3)),
        )
    }

    @Test
    fun `text omits the group clause when unattributed`() {
        assertEquals("2 new replies", MyPostsNotificationContent.replyText(notification(2, groupName = "")))
    }

    @Test
    fun `title is the topic title`() {
        assertEquals("Cast-on question", MyPostsNotificationContent.replyTitle(notification(1)))
    }

    @Test
    fun `summary text handles singular and plural on both axes`() {
        assertEquals("1 new reply in 1 topic", MyPostsNotificationContent.summaryText(1, 1))
        assertEquals("5 new replies in 1 topic", MyPostsNotificationContent.summaryText(5, 1))
        assertEquals("9 new replies in 4 topics", MyPostsNotificationContent.summaryText(9, 4))
    }
}
