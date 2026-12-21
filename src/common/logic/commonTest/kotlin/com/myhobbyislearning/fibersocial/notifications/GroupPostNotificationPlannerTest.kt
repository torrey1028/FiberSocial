package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// 2026-07-03T12:00:00Z, matching the timestamps the topics below carry.
private const val NOW_MS = 1_783_080_000_000L
private val GROUP = Group(id = GroupId(1L), name = "Kirkland Fiber Arts Circle", permalink = "kirkland", forumId = ForumId(9L))

/** Ravelry's timestamp shape: `"yyyy/MM/dd HH:mm:ss Z"`. */
private fun repliedAt(day: Int, hour: Int): Instant {
    val dd = day.toString().padStart(2, '0')
    val hh = hour.toString().padStart(2, '0')
    return Instant.parse("2026-07-${dd}T$hh:00:00Z")
}

private fun topic(
    id: Long,
    day: Int = 2,
    hour: Int = 0,
    postsCount: Int = 10,
    lastRead: Int = 0,
    starter: String? = null,
) = Topic(
    id = TopicId(id),
    title = "Topic $id",
    forumId = GROUP.forumId,
    postsCount = postsCount,
    lastRead = lastRead,
    repliedAt = repliedAt(day, hour),
    createdByUser = starter?.let { RavelryUser(username = Username(it)) },
)

/** Epoch millis of the timestamp [topic] builds, for asserting on the persisted mark. */
private fun repliedAtMs(day: Int, hour: Int) =
    JULY_1_2026_UTC_MS + (day - 1) * 86_400_000L + hour * 3_600_000L

private const val JULY_1_2026_UTC_MS = 1_782_864_000_000L

class GroupPostsNotificationPlannerTest {

    @Test
    fun `a group with no recorded mark seeds silently`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = null,
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6)))),
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
        assertEquals(
            KnownGroupPosts(repliedAtMs(2, 6), NOW_MS),
            plan.newKnownGroups.getValue(GROUP.id),
        )
    }

    @Test
    fun `a topic replied to after the mark notifies`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6)))),
            nowMs = NOW_MS,
        )
        val notification = plan.notifications.single()
        assertEquals(GROUP.id, notification.groupId)
        assertEquals("Kirkland Fiber Arts Circle", notification.groupName)
        assertEquals(listOf("Topic 1"), notification.topicTitles)
    }

    @Test
    fun `a topic replied to at or before the mark stays quiet`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 6), NOW_MS - 1)),
            snapshots = listOf(
                GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6), topic(2L, day = 1, hour = 0))),
            ),
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
    }

    @Test
    fun `titles are ordered most recently active first`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(
                GroupTopicsSnapshot(
                    GROUP,
                    listOf(topic(1L, day = 2, hour = 3), topic(2L, day = 2, hour = 9)),
                ),
            ),
            nowMs = NOW_MS,
        )
        assertEquals(listOf("Topic 2", "Topic 1"), plan.notifications.single().topicTitles)
    }

    @Test
    fun `a topic the user has already read to the end stays quiet`() {
        // Replying yourself bumps replied_at past the mark and advances last_read with it;
        // announcing that would be the app telling the user about their own post.
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(
                GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6, postsCount = 10, lastRead = 10))),
            ),
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
        // The mark still advances — the activity happened, it just isn't news.
        assertEquals(repliedAtMs(2, 6), plan.newKnownGroups.getValue(GROUP.id).latestActivityMs)
    }

    @Test
    fun `a muted topic is skipped but still advances the mark`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6)))),
            nowMs = NOW_MS,
            mutedTopics = setOf(TopicId(1L)),
        )
        assertTrue(plan.notifications.isEmpty())
        assertEquals(repliedAtMs(2, 6), plan.newKnownGroups.getValue(GROUP.id).latestActivityMs)
    }

    @Test
    fun `the mark takes the newest reply across the page not the first slot`() {
        // Ravelry's default ordering puts pinned topics first; slot 1 can be months stale.
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = null,
            snapshots = listOf(
                GroupTopicsSnapshot(
                    GROUP,
                    listOf(topic(1L, day = 1, hour = 0), topic(2L, day = 2, hour = 9)),
                ),
            ),
            nowMs = NOW_MS,
        )
        assertEquals(repliedAtMs(2, 9), plan.newKnownGroups.getValue(GROUP.id).latestActivityMs)
    }

    @Test
    fun `a page with no parseable timestamps keeps the previous mark`() {
        // Resetting to 0 would make the next healthy sync announce the whole page.
        val prior = KnownGroupPosts(repliedAtMs(2, 6), NOW_MS - 1)
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to prior),
            snapshots = listOf(
                GroupTopicsSnapshot(GROUP, listOf(topic(1L).copy(repliedAt = null))),
            ),
            nowMs = NOW_MS,
        )
        assertTrue(plan.notifications.isEmpty())
        assertEquals(
            KnownGroupPosts(prior.latestActivityMs, NOW_MS),
            plan.newKnownGroups.getValue(GROUP.id),
        )
    }

    @Test
    fun `a mark never moves backwards when the page regresses`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 9), NOW_MS - 1)),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 3)))),
            nowMs = NOW_MS,
        )
        assertEquals(repliedAtMs(2, 9), plan.newKnownGroups.getValue(GROUP.id).latestActivityMs)
    }

    @Test
    fun `a group unseen for the retention window is forgotten`() {
        val stale = NOW_MS - 61L * 24 * 60 * 60 * 1000
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(
                GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1),
                GroupId(77L) to KnownGroupPosts(repliedAtMs(1, 0), stale),
            ),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6)))),
            nowMs = NOW_MS,
        )
        assertEquals(setOf(GROUP.id), plan.newKnownGroups.keys)
    }

    @Test
    fun `a subscribed group not scanned this cycle keeps its mark`() {
        // A group whose page failed contributes no snapshot; its baseline must survive so
        // the next sync compares against it rather than re-seeding.
        val other = KnownGroupPosts(repliedAtMs(2, 3), NOW_MS - 1000)
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1), GroupId(77L) to other),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6)))),
            nowMs = NOW_MS,
        )
        assertEquals(other, plan.newKnownGroups.getValue(GroupId(77L)))
    }
    @Test
    fun `a topic started by a blocked user stays quiet but still advances the mark`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(
                GroupTopicsSnapshot(
                    GROUP,
                    listOf(
                        topic(1L, day = 2, hour = 6, starter = "Troll"),
                        topic(2L, day = 2, hour = 5, starter = "friend"),
                    ),
                ),
            ),
            nowMs = NOW_MS,
            // Case-insensitive, like every other blocked-user check.
            blockedUsernames = setOf(Username("troll")),
        )
        assertEquals(listOf("Topic 2"), plan.notifications.single().topicTitles)
        assertEquals(repliedAtMs(2, 6), plan.newKnownGroups.getValue(GROUP.id).latestActivityMs)
    }

    @Test
    fun `a group whose only fresh topic is blocked posts nothing`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6, starter = "troll")))),
            nowMs = NOW_MS,
            blockedUsernames = setOf(Username("troll")),
        )
        assertTrue(plan.notifications.isEmpty())
    }

    @Test
    fun `an unresolved starter withholds the title only when someone is blocked`() {
        val snaps = listOf(
            GroupTopicsSnapshot(
                GROUP,
                listOf(topic(1L, day = 2, hour = 6), topic(2L, day = 2, hour = 5, starter = "friend")),
            ),
        )
        val known = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1))
        val blocked = GroupPostsNotificationPlanner.plan(
            knownGroups = known, snapshots = snaps, nowMs = NOW_MS,
            blockedUsernames = setOf(Username("troll")), unresolvedStarterTopics = setOf(TopicId(1L)),
        ).notifications.single()
        assertEquals(listOf("Topic 2"), blocked.topicTitles)
        assertEquals(1, blocked.untitledTopicCount)
        assertEquals(2, blocked.topicCount)

        val nobody = GroupPostsNotificationPlanner.plan(
            knownGroups = known, snapshots = snaps, nowMs = NOW_MS,
            unresolvedStarterTopics = setOf(TopicId(1L)),
        ).notifications.single()
        assertEquals(listOf("Topic 1", "Topic 2"), nobody.topicTitles)
    }

    @Test
    fun `candidateTopics applies the same gates as plan`() {
        val snaps = listOf(
            GroupTopicsSnapshot(
                GROUP,
                listOf(topic(1L, day = 2, hour = 6), topic(2L, day = 2, hour = 5), topic(3L, day = 1, hour = 1)),
            ),
        )
        val known = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1))
        assertEquals(
            listOf(TopicId(1L)),
            GroupPostsNotificationPlanner.candidateTopics(known, snaps, mutedTopics = setOf(TopicId(2L))).map { it.id },
        )
        // An unseeded group announces nothing, so nothing is worth a detail fetch.
        assertTrue(GroupPostsNotificationPlanner.candidateTopics(null, snaps).isEmpty())
    }

    @Test
    fun `a topic that already fired a reply notification is not announced twice`() {
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1)),
            snapshots = listOf(
                GroupTopicsSnapshot(
                    GROUP,
                    listOf(topic(1L, day = 2, hour = 6), topic(2L, day = 2, hour = 5)),
                ),
            ),
            nowMs = NOW_MS,
            alreadyNotifiedTopics = setOf(TopicId(1L)),
        )
        assertEquals(listOf("Topic 2"), plan.notifications.single().topicTitles)
        assertEquals(repliedAtMs(2, 6), plan.newKnownGroups.getValue(GROUP.id).latestActivityMs)
    }

    @Test
    fun `a mark for a group no longer subscribed is dropped so resubscribing re-seeds`() {
        val stale = KnownGroupPosts(repliedAtMs(1, 0), NOW_MS - 1000)
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1), GroupId(77L) to stale),
            snapshots = listOf(GroupTopicsSnapshot(GROUP, listOf(topic(1L, day = 2, hour = 6)))),
            nowMs = NOW_MS,
            subscribedGroupIds = setOf(GROUP.id),
        )
        assertTrue(GroupId(77L) !in plan.newKnownGroups)
        assertTrue(GROUP.id in plan.newKnownGroups)
    }

    @Test
    fun `a subscribed group whose fetch failed keeps its mark`() {
        val prior = KnownGroupPosts(repliedAtMs(2, 0), NOW_MS - 1000)
        val plan = GroupPostsNotificationPlanner.plan(
            knownGroups = mapOf(GROUP.id to prior),
            snapshots = emptyList(),
            nowMs = NOW_MS,
            subscribedGroupIds = setOf(GROUP.id),
        )
        assertEquals(prior, plan.newKnownGroups[GROUP.id])
    }
}

class GroupPostsNotificationContentTest {

    private fun notification(vararg titles: String) =
        NewGroupPostsNotification(groupId = GroupId(1L), groupName = "Loom Knitters", topicTitles = titles.toList())

    @Test
    fun `the title names the group`() {
        assertEquals(
            "New posts in Loom Knitters",
            GroupPostsNotificationContent.groupPostsTitle(notification("WIP Wednesday")),
        )
    }

    @Test
    fun `one topic shows its title`() {
        assertEquals(
            "WIP Wednesday",
            GroupPostsNotificationContent.groupPostsText(notification("WIP Wednesday")),
        )
    }

    @Test
    fun `several topics show a count and the newest`() {
        assertEquals(
            "3 topics, including WIP Wednesday",
            GroupPostsNotificationContent.groupPostsText(
                notification("WIP Wednesday", "Yarn swap", "Finished objects"),
            ),
        )
    }

    @Test
    fun `several withheld titles show only a count`() {
        assertEquals(
            "2 topics with new posts",
            GroupPostsNotificationContent.groupPostsText(
                NewGroupPostsNotification(
                    groupId = GroupId(1L),
                    groupName = "Loom Knitters",
                    topicTitles = emptyList(),
                    untitledTopicCount = 2,
                ),
            ),
        )
    }

    @Test
    fun `two groups get distinct notification ids`() {
        assertTrue(
            GroupPostsNotificationContent.groupPostsNotificationId(GroupId(1L)) !=
                GroupPostsNotificationContent.groupPostsNotificationId(GroupId(2L)),
        )
    }
}
