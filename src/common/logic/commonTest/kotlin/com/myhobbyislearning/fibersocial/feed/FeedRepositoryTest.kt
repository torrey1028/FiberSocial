package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.testing.RequestRecorder
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class FeedRepositoryTest {
    private val group = com.myhobbyislearning.fibersocial.feed.models.Group(
        id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L),
    )

    private fun repoWithRoute(route: (String) -> String) =
        FeedRepository(routingApiClient(route = route), messagesEnabled = true)

    private fun singleTopicRepo(
        topicId: Long = 100L,
        imagesCount: Int = 0,
        sticky: Boolean = false,
        repliedAt: String? = "2024/01/15 00:00:00 +0000",
        summary: String? = "Body text",
        postsCount: Int = 2,
        lastRead: Int = 0,
        starter: String = "yarnie",
    ) = repoWithRoute { path ->
        when {
            path.contains("/forums/") -> topicsJson(topicId)
            path.contains("/topics/") -> topicDetailJson(
                id = topicId,
                imagesCount = imagesCount,
                sticky = sticky,
                repliedAt = repliedAt,
                summary = summary,
                postsCount = postsCount,
                lastRead = lastRead,
                starter = starter,
            )
            else -> error("Unexpected: $path")
        }
    }

    private suspend fun FeedRepository.singlePageItems(group: com.myhobbyislearning.fibersocial.feed.models.Group = this@FeedRepositoryTest.group) =
        getFeedItemsPage(group, page = 1).items

    @Test
    fun `getFeedItemsPage caps concurrent topic-detail fetches at 4`() = runTest {
        // Issue #258: a group page fans out one getTopicDetail request per topic with no
        // cap, so an image-heavy group with many topics fired a burst of simultaneous
        // requests — rate-limit bait, and a burst of concurrent 401s races the token
        // refresh. NotificationSyncRunner already caps its own fan-out at 4 for the same reason.
        val topicIds = (1L..10L).toList()
        // The handler suspends in delay(10), which runs on real time (the engine is
        // unconfined, so it is not the runTest scheduler). Requests can then overlap on
        // other threads, so plain vars here would race. A Mutex-guarded update avoids a
        // flaky or inflated peak reading that is not the semaphore's fault.
        val counterLock = Mutex()
        var current = 0
        var peak = 0
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.contains("/forums/") -> respond(
                    topicsJson(*topicIds.toLongArray()),
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                path.contains("/topics/") -> {
                    counterLock.withLock { current++; peak = maxOf(peak, current) }
                    delay(10)
                    counterLock.withLock { current-- }
                    val id = path.substringAfterLast("/").removeSuffix(".json").toLong()
                    respond(
                        topicDetailJson(id = id),
                        HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected: $path")
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(httpClient, FakeFeedTokenStorage()), messagesEnabled = true)

        repo.getFeedItemsPage(group, page = 1)

        assertTrue(peak <= 4, "peak concurrent topic-detail requests was $peak, expected <= 4")
        // Without this, a fan-out that ran one request after the other would pass too.
        assertTrue(peak > 1, "topic-detail requests never overlapped, peak was $peak")
    }

    @Test
    fun `getFeedItemsPage lists a topic with images like any other topic`() = runTest {
        // Issue #77: images in a thread must not change how the topic is listed.
        val items = singleTopicRepo(imagesCount = 3).singlePageItems()
        assertFalse(items.single().sticky)
    }

    @Test
    fun `getFeedItemsPage marks a sticky topic sticky`() = runTest {
        val items = singleTopicRepo(sticky = true).singlePageItems()
        assertTrue(items.single().sticky)
    }

    @Test
    fun `getFeedItemsPage marks a plain topic not sticky`() = runTest {
        val items = singleTopicRepo().singlePageItems()
        assertFalse(items.single().sticky)
    }

    @Test
    fun `getFeedItemsPage sticky topic with images is still sticky`() = runTest {
        // A pinned topic must pin regardless of photos in the thread (issue #77: the old
        // image-first classification hid three of a real group's four stickies).
        val items = singleTopicRepo(imagesCount = 1, sticky = true).singlePageItems()
        assertTrue(items.single().sticky)
    }

    @Test
    fun `getFeedItemsPage populates groupId and groupName from group`() = runTest {
        val items = singleTopicRepo().singlePageItems()
        assertEquals(GroupId(10L), items.single().groupId)
        assertEquals("KAL Hub", items.single().groupName)
    }

    @Test
    fun `getFeedItemsPage attributes the card to the topic starter`() = runTest {
        // Issue #185: the card is the topic starter's, taken from the detail's
        // created_by_user, not the latest replier.
        val item = singleTopicRepo(starter = "opener").singlePageItems().single()
        assertEquals(Username("opener"), item.author.username)
    }

    @Test
    fun `getFeedItemsPage uses unknown author when createdByUser is null`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> """{"topic":{"id":100,"title":"T"}}"""
                else -> error("Unexpected: $path")
            }
        }
        val item = repo.singlePageItems().single()
        assertEquals(Username("unknown"), item.author.username)
    }

    @Test
    fun `getFeedItemsPage carries the full topic summary as source and html`() = runTest {
        val long = "x".repeat(300)
        val item = singleTopicRepo(summary = long).singlePageItems().single()
        assertEquals(300, item.bodySummary.length)
        assertTrue(item.hasSummary)
    }

    @Test
    fun `getFeedItemsPage uses empty summary and reports no summary when the topic has none`() = runTest {
        val item = singleTopicRepo(summary = null).singlePageItems().single()
        assertEquals("", item.bodySummary)
        assertEquals("", item.bodySummaryHtml)
        assertFalse(item.hasSummary)
    }

    @Test
    fun `getFeedItemsPage populates bodySummary on sticky topics`() = runTest {
        val item = singleTopicRepo(sticky = true, summary = "Pinned info").singlePageItems().single()
        assertEquals("Pinned info", item.bodySummary)
    }

    @Test
    fun `getFeedItemsPage carries summary_html when present alongside the raw source`() = runTest {
        // Ravelry's rendering resolves the dangling ** its raw summary field drops
        // (issue #104) — both fields are carried so the card can prefer the html.
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(
                    100L,
                    summary = "**Please use this thread",
                    summaryHtml = "<p><strong>Please use this thread</strong></p>",
                )
                else -> error("Unexpected: $path")
            }
        }
        val item = repo.singlePageItems().single()
        assertEquals("<p><strong>Please use this thread</strong></p>", item.bodySummaryHtml)
        assertEquals("**Please use this thread", item.bodySummary)
    }

    @Test
    fun `getFeedItemsPage leaves bodySummaryHtml empty when summary_html is absent`() = runTest {
        val item = singleTopicRepo(summary = "**Please use this thread").singlePageItems().single()
        assertEquals("**Please use this thread", item.bodySummary)
        assertEquals("", item.bodySummaryHtml)
    }

    @Test
    fun `getFeedItemsPage carries createdAt from the topic detail`() = runTest {
        // Issue #242: the card needs the topic's original start time, not just repliedAt.
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L, createdAt = "2024/01/01 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val item = repo.singlePageItems().single()
        assertEquals(kotlin.time.Instant.parse("2024-01-01T00:00:00Z"), item.createdAt)
    }

    @Test
    fun `getFeedItemsPage leaves createdAt null when the topic detail omits it`() = runTest {
        val item = singleTopicRepo().singlePageItems().single()
        assertNull(item.createdAt)
    }

    @Test
    fun `getFeedItemsPage sets postCount to the topic's total post count`() = runTest {
        // postCount includes the opening post, so it lines up with unreadCount (issue #185).
        val item = singleTopicRepo(postsCount = 5).singlePageItems().single()
        assertEquals(5, item.postCount)
    }

    @Test
    fun `getFeedItemsPage counts posts after the read marker as unread`() = runTest {
        // 5 posts, read up to 2 → posts 3,4,5 unread, first unread is post 3 (issue #185).
        val item = singleTopicRepo(postsCount = 5, lastRead = 2).singlePageItems().single()
        assertEquals(3, item.unreadCount)
        assertEquals(3, item.firstUnreadPostNumber)
    }

    @Test
    fun `getFeedItemsPage reports nothing unread once the marker reaches the last post`() = runTest {
        val item = singleTopicRepo(postsCount = 5, lastRead = 5).singlePageItems().single()
        assertEquals(0, item.unreadCount)
        assertNull(item.firstUnreadPostNumber)
    }

    @Test
    fun `getFeedItemsPage counts every post unread for a never-read topic`() = runTest {
        // lastRead 0 (never opened) → all posts unread, land on post 1.
        val item = singleTopicRepo(postsCount = 4, lastRead = 0).singlePageItems().single()
        assertEquals(4, item.unreadCount)
        assertEquals(1, item.firstUnreadPostNumber)
    }

    @Test
    fun `getFeedItemsPage floors unread at zero when the marker runs ahead of the count`() = runTest {
        // A marker transiently ahead of postsCount must never yield a negative unread.
        val item = singleTopicRepo(postsCount = 2, lastRead = 5).singlePageItems().single()
        assertEquals(0, item.unreadCount)
        assertNull(item.firstUnreadPostNumber)
    }

    @Test
    fun `getFeedItemsPage sorts a page's results by lastPostAt descending`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L, 101L)
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = "2024/01/10 00:00:00 +0000")
                path.contains("/topics/101") -> topicDetailJson(101L, repliedAt = "2024/01/20 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val items = repo.singlePageItems()
        assertEquals(listOf(TopicId(101L), TopicId(100L)), items.map { it.id })
    }

    @Test
    fun `getFeedItemsPage sorts missing and unparseable times last`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L, 101L, 102L, 103L)
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = null)
                path.contains("/topics/101") -> topicDetailJson(101L, repliedAt = "2024/01/10 00:00:00 +0000")
                // Deliberately unparseable: ISO-8601 is not the Ravelry wire format.
                path.contains("/topics/102") -> topicDetailJson(102L, repliedAt = "2024-01-30T00:00:00Z")
                path.contains("/topics/103") -> topicDetailJson(103L, repliedAt = "2024/01/20 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val ids = repo.singlePageItems().map { it.id }
        // The two unknown times tie, and the sort is stable, so they keep the API order.
        assertEquals(listOf(TopicId(103L), TopicId(101L), TopicId(100L), TopicId(102L)), ids)
    }

    @Test
    fun `getFeedItemsPage sorts by instant when timestamps carry different offsets`() = runTest {
        // VM-B10: as raw strings "2024/01/10 23:00:00 -0500" sorts AFTER "2024/01/11 01:00:00 +0000",
        // but it is the later instant (04:00 UTC on the 11th vs 01:00 UTC).
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L, 101L)
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = "2024/01/11 01:00:00 +0000")
                path.contains("/topics/101") -> topicDetailJson(101L, repliedAt = "2024/01/10 23:00:00 -0500")
                else -> error("Unexpected: $path")
            }
        }
        assertEquals(listOf(TopicId(101L), TopicId(100L)), repo.singlePageItems().map { it.id })
    }

    @Test
    fun `getFeedItemsPage pins sticky topics above newer discussions`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L, 101L)
                // The sticky topic's last reply is OLDER than the discussion's,
                // yet it must still sort first.
                path.contains("/topics/100") -> topicDetailJson(100L, sticky = true, repliedAt = "2024/01/10 00:00:00 +0000")
                path.contains("/topics/101") -> topicDetailJson(101L, repliedAt = "2024/01/20 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val items = repo.singlePageItems()
        assertEquals(listOf(TopicId(100L), TopicId(101L)), items.map { it.id })
        assertTrue(items.first().sticky)
    }

    @Test
    fun `getFeedItemsPage sorts sticky topics among themselves by lastPostAt`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L, 101L)
                path.contains("/topics/100") -> topicDetailJson(100L, sticky = true, repliedAt = "2024/01/10 00:00:00 +0000")
                path.contains("/topics/101") -> topicDetailJson(101L, sticky = true, repliedAt = "2024/01/20 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val items = repo.singlePageItems()
        assertEquals(listOf(TopicId(101L), TopicId(100L)), items.map { it.id })
    }

    @Test
    fun `getFeedItemsPage returns empty list when the group has no topics`() = runTest {
        val repo = repoWithRoute { """{"topics":[]}""" }
        assertEquals(emptyList(), repo.singlePageItems())
    }

    @Test
    fun `getFeedItemsPage resolves topics fetched concurrently within one page`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") -> topicsJson(100L, 200L)
                path.contains("/topics/100") -> topicDetailJson(100L, postsCount = 1)
                path.contains("/topics/200") -> topicDetailJson(200L, postsCount = 1)
                else -> error("Unexpected: $path")
            }
        }
        val items = repo.singlePageItems()
        assertEquals(setOf(TopicId(100L), TopicId(200L)), items.map { it.id }.toSet())
    }

    @Test
    fun `getCurrentUser delegates to api client`() = runTest {
        val repo = FeedRepository(routingApiClient { CURRENT_USER_JSON }, messagesEnabled = true)
        assertEquals(Username("yarnie"), repo.getCurrentUser().username)
    }

    @Test
    fun `getUserGroups delegates to api client`() = runTest {
        val repo = FeedRepository(routingApiClient { path ->
            when {
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("groups/search") -> GROUPS_JSON
                else -> """{"groups":[]}"""
            }
        }, messagesEnabled = true)
        val groups = repo.getUserGroups(Username("yarnie"))
        assertEquals(1, groups.size)
        assertEquals("KAL Hub", groups[0].name)
    }

    @Test
    fun `getFeedItemsPage reports hasMore true when more pages remain`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") ->
                    """{"topics":[{"id":100,"title":"Topic 100"}],"paginator":{"page":2,"page_count":3,"results":60}}"""
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }
        val page = repo.getFeedItemsPage(group, page = 2)
        assertEquals(1, page.items.size)
        assertTrue(page.hasMore)
    }

    @Test
    fun `getFeedItemsPage reports hasMore false on the last page`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("/forums/") ->
                    """{"topics":[{"id":100,"title":"Topic 100"}],"paginator":{"page":3,"page_count":3,"results":60}}"""
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }
        val page = repo.getFeedItemsPage(group, page = 3)
        assertFalse(page.hasMore)
    }

    /** KAL Hub (forum 42) plus a second group, for cross-group my-posts attribution. */
    private val twoGroups = listOf(
        group,
        com.myhobbyislearning.fibersocial.feed.models.Group(
            id = GroupId(20L), name = "Lace Society", permalink = "lace", forumId = ForumId(77L),
        ),
    )

    @Test
    fun `getMyPostsPage attributes topics to groups by the list entry's forum id`() = runTest {
        // The detail response reports forum_id as 0, so attribution MUST come from the
        // filtered_topics list entry — this fails if the mapping ever reads the detail.
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") -> """{"topics":[
                    {"id":100,"title":"Topic 100","forum_id":42},
                    {"id":200,"title":"Topic 200","forum_id":77}
                ]}"""
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = null)
                path.contains("/topics/200") -> topicDetailJson(200L)
                else -> error("Unexpected: $path")
            }
        }
        val page = repo.getMyPostsPage(twoGroups, page = 1)
        assertEquals(
            mapOf(TopicId(100L) to "KAL Hub", TopicId(200L) to "Lace Society"),
            page.items.associate { it.id to it.groupName },
        )
        assertEquals(
            mapOf(TopicId(100L) to GroupId(10L), TopicId(200L) to GroupId(20L)),
            page.items.associate { it.id to it.groupId },
        )
    }

    @Test
    fun `getMyPostsPage keeps a topic whose forum matches no group`() = runTest {
        // e.g. posted in a since-left group: still the user's post, shown without a
        // group attribution rather than silently dropped.
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":100,"title":"Topic 100","forum_id":999}]}"""
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = null)
                else -> error("Unexpected: $path")
            }
        }
        val item = repo.getMyPostsPage(twoGroups, page = 1).items.single()
        assertEquals("", item.groupName)
        assertEquals(GroupId(0L), item.groupId)
    }

    @Test
    fun `getMyPostsPage drops a sticky topic whose forum matches no group`() = runTest {
        // Issue #458: filtered_topics.json also returns topics pinned in the forums of
        // the user's forum set whatever status=posting says. Ravelry's main site forums
        // belong to no group, so the pin arrives sticky with an unmatched forum id.
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") -> """{"topics":[
                    {"id":100,"title":"CFOM July 2026","forum_id":999},
                    {"id":200,"title":"Topic 200","forum_id":42}
                ]}"""
                path.contains("/topics/100") -> topicDetailJson(100L, sticky = true)
                path.contains("/topics/200") -> topicDetailJson(200L)
                else -> error("Unexpected: $path")
            }
        }
        val page = repo.getMyPostsPage(twoGroups, page = 1)
        assertEquals(listOf(TopicId(200L)), page.items.map { it.id })
    }

    @Test
    fun `getMyPostsPage drops a pin flagged sticky only on the list entry`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":100,"title":"Pin","forum_id":999,"sticky":true}]}"""
                path.contains("/topics/100") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }
        assertTrue(repo.getMyPostsPage(twoGroups, page = 1).items.isEmpty())
    }

    @Test
    fun `getMyPostsPage keeps a sticky topic attributed to one of the user's groups`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":100,"title":"Pinned in my group","forum_id":42}]}"""
                path.contains("/topics/100") -> topicDetailJson(100L, sticky = true)
                else -> error("Unexpected: $path")
            }
        }
        val item = repo.getMyPostsPage(twoGroups, page = 1).items.single()
        assertEquals("KAL Hub", item.groupName)
        assertTrue(item.sticky)
    }

    @Test
    fun `getMyPostsPage sorts by recency only and ignores sticky`() = runTest {
        // Sticky means "pinned in its own forum" — meaningless across groups, so a
        // sticky topic with older activity must NOT jump ahead of a newer plain one.
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") -> """{"topics":[
                    {"id":100,"title":"Topic 100","forum_id":42},
                    {"id":200,"title":"Topic 200","forum_id":42}
                ]}"""
                path.contains("/topics/100") ->
                    topicDetailJson(100L, sticky = true, repliedAt = "2024/01/10 00:00:00 +0000")
                path.contains("/topics/200") ->
                    topicDetailJson(200L, repliedAt = "2024/01/20 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val page = repo.getMyPostsPage(twoGroups, page = 1)
        assertEquals(listOf(TopicId(200L), TopicId(100L)), page.items.map { it.id })
    }

    @Test
    fun `getMyPostsPage keeps Ravelry's order for a started sort`() = runTest {
        // Topic 100 started later but its last reply is older. A started sort must not be
        // re-sorted by the last reply, or it would show topic 200 first.
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") -> """{"topics":[
                    {"id":100,"title":"Topic 100","forum_id":42},
                    {"id":200,"title":"Topic 200","forum_id":42}
                ]}"""
                path.contains("/topics/100") ->
                    topicDetailJson(100L, repliedAt = "2024/01/10 00:00:00 +0000", createdAt = "2024/01/09 00:00:00 +0000")
                path.contains("/topics/200") ->
                    topicDetailJson(200L, repliedAt = "2024/01/20 00:00:00 +0000", createdAt = "2023/05/01 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        suspend fun ids(sort: MyPostsSort) =
            repo.getMyPostsPage(twoGroups, page = 1, sort = sort).items.map { it.id }
        assertEquals(listOf(TopicId(100L), TopicId(200L)), ids(MyPostsSort.STARTED_NEWEST))
        assertEquals(listOf(TopicId(100L), TopicId(200L)), ids(MyPostsSort.STARTED_OLDEST))
        assertEquals(listOf(TopicId(200L), TopicId(100L)), ids(MyPostsSort.LAST_ACTIVITY))
    }

    @Test
    fun `getMyPostsPage sorts missing and unparseable times last`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") -> """{"topics":[
                    {"id":100,"title":"Topic 100","forum_id":42},
                    {"id":101,"title":"Topic 101","forum_id":42},
                    {"id":102,"title":"Topic 102","forum_id":42},
                    {"id":103,"title":"Topic 103","forum_id":42}
                ]}"""
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = null)
                path.contains("/topics/101") -> topicDetailJson(101L, repliedAt = "2024/01/10 00:00:00 +0000")
                // Deliberately unparseable: ISO-8601 is not the Ravelry wire format.
                path.contains("/topics/102") -> topicDetailJson(102L, repliedAt = "2024-01-30T00:00:00Z")
                path.contains("/topics/103") -> topicDetailJson(103L, repliedAt = "2024/01/20 00:00:00 +0000")
                else -> error("Unexpected: $path")
            }
        }
        val page = repo.getMyPostsPage(twoGroups, page = 1)
        // The two unknown times tie, and the sort is stable, so they keep the API order.
        assertEquals(listOf(TopicId(103L), TopicId(101L), TopicId(100L), TopicId(102L)), page.items.map { it.id })
    }

    @Test
    fun `getMyPostsPage threads hasMore through from the paginator`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":100,"title":"Topic 100","forum_id":42}],
                        "paginator":{"page":1,"page_count":2,"results":30}}"""
                path.contains("/topics/100") -> topicDetailJson(100L, repliedAt = null)
                else -> error("Unexpected: $path")
            }
        }
        assertTrue(repo.getMyPostsPage(twoGroups, page = 1).hasMore)
    }

    @Test
    fun `getMyPostsPage skips a topic whose detail fetch 403s rather than failing the whole page`() = runTest {
        // A topic posted in a group the user has since left can 403 on its own detail
        // fetch (the forum itself is off-limits) even though the list entry that named
        // it came back fine. awaitAll's fail-fast/cancel-siblings behavior means an
        // unguarded fetch here would blank the whole cross-group page over one topic —
        // this is what actually makes "keep unattributed rather than dropped" (see the
        // test above) true when the topic isn't just unattributed but inaccessible.
        val engine = inlineMockEngine { request ->
            when {
                request.url.encodedPath.contains("filtered_topics") -> respond(
                    content = """{"topics":[
                        {"id":100,"title":"Topic 100","forum_id":42},
                        {"id":200,"title":"Topic 200","forum_id":999}
                    ]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                request.url.encodedPath.contains("/topics/100") -> respond(
                    content = topicDetailJson(100L),
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                request.url.encodedPath.contains("/topics/200") -> respond("", HttpStatusCode.Forbidden)
                else -> error("Unexpected: ${request.url}")
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        val page = repo.getMyPostsPage(twoGroups, page = 1)

        assertEquals(listOf(TopicId(100L)), page.items.map { it.id })
    }

    @Test
    fun `getMyPostsPage lets a 429 on a topic detail end the page and drops no topic`() = runTest {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.contains("filtered_topics") -> respond(
                    content = """{"topics":[
                        {"id":100,"title":"Topic 100","forum_id":42},
                        {"id":200,"title":"Topic 200","forum_id":999}
                    ]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                path.contains("/topics/100") -> respond(
                    content = topicDetailJson(100L),
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                path.contains("/topics/200") -> respond("", HttpStatusCode.TooManyRequests)
                else -> error("Unexpected: ${request.url}")
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        assertFailsWith<RateLimitedException> { repo.getMyPostsPage(twoGroups, page = 1) }
    }

    // ---- getDrawerUnread (issue #350 part 3) ----

    /** Group 1 sits on forum 42; group 2 on forum 77. */
    private val dotGroups = listOf(
        Group(id = GroupId(1), name = "Alpha", permalink = "alpha", forumId = ForumId(42)),
        Group(id = GroupId(2), name = "Beta", permalink = "beta", forumId = ForumId(77)),
    )

    /** A topics-list entry with a Ravelry-format `replied_at`. */
    private fun activityTopic(id: Long, repliedAt: String?, sticky: Boolean = false) =
        """{"id":$id,"title":"T$id","sticky":$sticky,"replied_at":${
            if (repliedAt != null) "\"$repliedAt\"" else "null"
        }}"""

    /** Epoch millis for a UTC Ravelry timestamp, so tests can express "before/after". */
    private fun at(timestamp: String): Long =
        parseRavelryTimestamp(timestamp)!!.toEpochMilliseconds()

    /**
     * A repo whose per-forum topic lists come from [topicsByForumId] and whose
     * `filtered_topics?status=posting` leg returns [postingJson].
     *
     * A forum absent from [topicsByForumId] responds 500, which is how the
     * "a failing group is simply omitted" case is exercised.
     */
    private fun drawerRepo(
        topicsByForumId: Map<Long, String>,
        postingJson: String = """{"topics":[]}""",
        messagesJson: String = """{"messages":[]}""",
        stickyDetailIds: Set<Long> = emptySet(),
        detailRequests: RequestRecorder<String>? = null,
        rateLimitedDetailIds: Set<Long> = emptySet(),
    ): FeedRepository {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            if (path.contains("/messages/list")) {
                return@inlineMockEngine respond(
                    messagesJson,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            // filtered_topics lives under /forums/ too, so it must be matched first.
            if (path.contains("filtered_topics")) {
                return@inlineMockEngine respond(
                    postingJson,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            Regex("""/topics/(\d+)""").find(path)?.takeIf { !path.contains("/forums/") }?.let { m ->
                detailRequests?.add(path)
                val id = m.groupValues[1].toLong()
                if (id in rateLimitedDetailIds) {
                    return@inlineMockEngine respond("", HttpStatusCode.TooManyRequests)
                }
                return@inlineMockEngine respond(
                    topicDetailJson(id, sticky = id in stickyDetailIds),
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val forumId = Regex("""/forums/(\d+)/topics""").find(path)?.groupValues?.get(1)?.toLong()
            val body = topicsByForumId[forumId]
                ?: return@inlineMockEngine respond("boom", HttpStatusCode.InternalServerError)
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)
    }

    /**
     * A repo that records every `(METHOD path)` and answers each with an unread message.
     * MockEngine handlers run on IO threads, so [requests] must be a thread-safe recorder.
     */
    private fun recordingRepo(messagesEnabled: Boolean, requests: RequestRecorder<String>): FeedRepository {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            requests += "${request.method.value} $path"
            val body = when {
                path.contains("/messages/list") -> unreadMessageJson()
                path.contains("filtered_topics") -> """{"topics":[]}"""
                else -> """{"topics":[]}"""
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled)
    }

    @Test
    fun `getDrawerUnread with messages off makes no inbox request and shows no message dot`() = runTest {
        val requests = requestRecorder<String>()
        val result = recordingRepo(messagesEnabled = false, requests).getDrawerUnread(
            listOf(dotGroups.first()), emptyMap(), now = 0L,
        )

        assertFalse(result.unread.messagesHaveUnread)
        assertTrue(requests.none { it.contains("/messages") })
        assertTrue(requests.any { it.contains("filtered_topics") })
    }

    @Test
    fun `getMessagesUnread with messages off makes no request`() = runTest {
        val requests = requestRecorder<String>()
        assertFalse(recordingRepo(messagesEnabled = false, requests).getMessagesUnread())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `getDrawerUnread with messages on still probes the inbox`() = runTest {
        val requests = requestRecorder<String>()
        val result = recordingRepo(messagesEnabled = true, requests).getDrawerUnread(
            emptyList(), emptyMap(), now = 0L,
        )

        assertTrue(result.unread.messagesHaveUnread)
        assertEquals(1, requests.count { it.startsWith("GET") && it.contains("/messages/list") })
    }

    @Test
    fun `getDrawerUnread dots a group whose latest activity is newer than the last view`() = runTest {
        val repo = drawerRepo(
            mapOf(
                42L to """{"topics":[${activityTopic(1, "2026/07/10 12:00:00 +0000")}]}""",
                77L to """{"topics":[${activityTopic(2, "2026/07/01 12:00:00 +0000")}]}""",
            ),
        )

        val result = repo.getDrawerUnread(
            groups = dotGroups,
            // Both groups viewed on the 5th: group 1's activity is after it, group 2's before.
            groupLastViewed = mapOf(1L to at("2026/07/05 00:00:00 +0000"), 2L to at("2026/07/05 00:00:00 +0000")).mapKeys { GroupId(it.key) },
            now = at("2026/07/19 00:00:00 +0000"),
        )

        assertEquals(setOf(ForumId(42L)), result.unread.unreadGroupForumIds)
    }

    /**
     * A per-group fetch failure is deliberately soft (one bad group must not blank every
     * other group's dot) but session expiry must NOT be softened: swallowed, an expired
     * session is indistinguishable from "no group has any new activity", so the drawer
     * quietly goes dark instead of the app prompting a re-login.
     */
    @Test
    fun `getDrawerUnread propagates session expiry from a group fetch rather than hiding it`() = runTest {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            if (path.contains("filtered_topics") || path.contains("/messages/list")) {
                // The "Your Posts" and messages legs succeed, so only the per-group leg
                // sees the expiry.
                respond(
                    if (path.contains("/messages/list")) """{"messages":[]}""" else """{"topics":[]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            } else {
                throw SessionExpiredException("Token expired")
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        assertFailsWith<SessionExpiredException> {
            repo.getDrawerUnread(
                groups = dotGroups,
                groupLastViewed = mapOf(1L to at("2026/07/05 00:00:00 +0000")).mapKeys { GroupId(it.key) },
                now = at("2026/07/19 00:00:00 +0000"),
            )
        }
    }

    @Test
    fun `getDrawerUnread seeds an unseen group silently instead of lighting it`() = runTest {
        // A fresh install (or a newly joined group) has no stored timestamp. Lighting every
        // row at once would be noise, so the first pass records "now" and shows nothing.
        val repo = drawerRepo(
            mapOf(
                42L to """{"topics":[${activityTopic(1, "2026/07/10 12:00:00 +0000")}]}""",
                77L to """{"topics":[${activityTopic(2, "2026/07/11 12:00:00 +0000")}]}""",
            ),
        )
        val now = at("2026/07/19 00:00:00 +0000")

        val result = repo.getDrawerUnread(dotGroups, groupLastViewed = emptyMap(), now = now)

        assertTrue(result.unread.unreadGroupForumIds.isEmpty())
        assertEquals(mapOf(GroupId(1L) to now, GroupId(2L) to now), result.groupLastViewed)
    }

    @Test
    fun `getDrawerUnread takes the newest topic on the page rather than the first`() = runTest {
        // THE TRAP this design guards against: getGroupTopics sends no explicit sort, and
        // forums pin sticky topics (issue #332), so slot 1 can hold a pinned thread whose
        // last reply is ancient while a genuinely new reply sits below it. A pageSize=1
        // "take the first topic" implementation would report the stale timestamp and miss
        // the new activity entirely.
        val repo = drawerRepo(
            mapOf(
                42L to """{"topics":[
                    ${activityTopic(1, "2026/01/01 00:00:00 +0000", sticky = true)},
                    ${activityTopic(2, "2026/07/10 12:00:00 +0000")}
                ]}""",
            ),
        )

        val result = repo.getDrawerUnread(
            groups = listOf(dotGroups.first()),
            groupLastViewed = mapOf(1L to at("2026/07/05 00:00:00 +0000")).mapKeys { GroupId(it.key) },
            now = at("2026/07/19 00:00:00 +0000"),
        )

        assertEquals(setOf(ForumId(42L)), result.unread.unreadGroupForumIds)
    }

    @Test
    fun `getDrawerUnread requests only a small page per group`() = runTest {
        // This is one request PER GROUP, so the page has to stay small; only the newest
        // timestamp is wanted, never the topics themselves.
        var capturedPageSize: String? = null
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            // Neither sibling leg is the subject here: filtered_topics pages 100, and the
            // messages probe deliberately pages 1 (see its own test below).
            if (!path.contains("filtered_topics") && !path.contains("/messages/list")) {
                capturedPageSize = request.url.parameters["page_size"]
            }
            respond(
                """{"topics":[]}""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        repo.getDrawerUnread(listOf(dotGroups.first()), emptyMap(), now = 0L)

        // Small, and emphatically not 1 — see the sticky-topic test above.
        assertEquals("10", capturedPageSize)
    }

    @Test
    fun `getDrawerUnread shows no dot for a group whose fetch failed`() = runTest {
        // Forum 77 is absent from the map, so its request 500s. A transient failure must
        // not invent a dot — nor take the healthy group down with it (awaitAll would).
        val repo = drawerRepo(
            mapOf(42L to """{"topics":[${activityTopic(1, "2026/07/10 12:00:00 +0000")}]}"""),
        )

        val result = repo.getDrawerUnread(
            groups = dotGroups,
            groupLastViewed = mapOf(1L to at("2026/07/05 00:00:00 +0000"), 2L to at("2026/07/05 00:00:00 +0000")).mapKeys { GroupId(it.key) },
            now = at("2026/07/19 00:00:00 +0000"),
        )

        assertEquals(setOf(ForumId(42L)), result.unread.unreadGroupForumIds)
    }

    @Test
    fun `getDrawerUnread shows no dot when no topic carries a parseable timestamp`() = runTest {
        val repo = drawerRepo(
            mapOf(
                42L to """{"topics":[
                    ${activityTopic(1, null)},
                    ${activityTopic(2, "not-a-timestamp")}
                ]}""",
            ),
        )

        val result = repo.getDrawerUnread(
            groups = listOf(dotGroups.first()),
            groupLastViewed = mapOf(1L to at("2026/01/01 00:00:00 +0000")).mapKeys { GroupId(it.key) },
            now = at("2026/07/19 00:00:00 +0000"),
        )

        assertTrue(result.unread.unreadGroupForumIds.isEmpty())
    }

    @Test
    fun `getDrawerUnread still reports the read-marker-based Your Posts dot`() = runTest {
        // The "Your Posts" dot is cross-group and deliberately unchanged by part 3: it
        // stays read-marker based, since the user has by definition opened those topics.
        val repo = drawerRepo(
            topicsByForumId = mapOf(42L to """{"topics":[]}""", 77L to """{"topics":[]}"""),
            postingJson = """{"topics":[
                {"id":3,"title":"C","forum_id":42,"forum_posts_count":9,"last_read":2}
            ]}""",
        )

        val result = repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)

        assertTrue(result.unread.yourPostsHasUnread)
    }

    @Test
    fun `getYourPostsUnread is false when every posted-in topic is at its read marker`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":1,"title":"A","forum_id":42,"forum_posts_count":3,"last_read":3}
            ]}""",
        )

        assertFalse(repo.getYourPostsUnread(setOf(ForumId(42L))))
    }

    @Test
    fun `getYourPostsUnread ignores an injected pin so a hidden topic cannot light the dot`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":9,"title":"CFOM July 2026","forum_id":999,"sticky":true,
                 "forum_posts_count":50,"last_read":0},
                {"id":1,"title":"A","forum_id":42,"forum_posts_count":3,"last_read":3}
            ]}""",
        )

        assertFalse(repo.getYourPostsUnread(setOf(ForumId(42L))))
    }

    @Test
    fun `getYourPostsUnread still counts an unread sticky topic in the user's own group`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":2,"title":"Pinned here","forum_id":42,"sticky":true,
                 "forum_posts_count":5,"last_read":1}
            ]}""",
        )

        assertTrue(repo.getYourPostsUnread(setOf(ForumId(42L))))
    }

    @Test
    fun `getYourPostsUnread ignores a pin flagged sticky only on the detail`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":9,"title":"CFOM July 2026","forum_id":999,
                 "forum_posts_count":50,"last_read":0}
            ]}""",
            stickyDetailIds = setOf(9L),
        )

        assertFalse(repo.getYourPostsUnread(setOf(ForumId(42L))))
    }

    @Test
    fun `getYourPostsUnread lets a 429 on a pin check surface instead of reading not pinned`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":9,"title":"Left group","forum_id":999,"forum_posts_count":50,"last_read":0}
            ]}""",
            rateLimitedDetailIds = setOf(9L),
        )

        assertFailsWith<RateLimitedException> { repo.getYourPostsUnread(setOf(ForumId(42L))) }
    }

    @Test
    fun `getYourPostsUnread counts an unattributed topic whose detail is not sticky`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":9,"title":"Left group","forum_id":999,"forum_posts_count":50,"last_read":0}
            ]}""",
        )

        assertTrue(repo.getYourPostsUnread(setOf(ForumId(42L))))
    }

    @Test
    fun `getYourPostsUnread fetches no detail for a list-flagged pin or an own-group topic`() = runTest {
        val details = requestRecorder<String>()
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":9,"title":"Pin","forum_id":999,"sticky":true,"forum_posts_count":50,"last_read":0},
                {"id":1,"title":"Mine","forum_id":42,"forum_posts_count":5,"last_read":1}
            ]}""",
            detailRequests = details,
        )

        assertTrue(repo.getYourPostsUnread(setOf(ForumId(42L))))
        assertTrue(details.toList().isEmpty())
    }

    @Test
    fun `getYourPostsUnread skips the pin filter when the user's groups are unknown`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":9,"title":"Pin","forum_id":999,"sticky":true,"forum_posts_count":50,"last_read":0}
            ]}""",
        )

        assertTrue(repo.getYourPostsUnread(emptySet()))
    }

    @Test
    fun `getMyPostsPage drops a list-flagged pin without a detail request`() = runTest {
        val details = requestRecorder<String>()
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":100,"title":"Pin","forum_id":999,"sticky":true}]}"""
                path.contains("/topics/100") -> { details.add(path); topicDetailJson(100L) }
                else -> error("Unexpected: $path")
            }
        }
        assertTrue(repo.getMyPostsPage(twoGroups, page = 1).items.isEmpty())
        assertTrue(details.toList().isEmpty())
    }

    @Test
    fun `getMyPostsPage keeps a pin for a user in zero groups like the dot does`() = runTest {
        val repo = repoWithRoute { path ->
            when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":100,"title":"Pin","forum_id":999,"sticky":true}]}"""
                path.contains("/topics/100") -> topicDetailJson(100L, sticky = true)
                else -> error("Unexpected: $path")
            }
        }
        assertEquals(listOf(TopicId(100L)), repo.getMyPostsPage(emptyList(), page = 1).items.map { it.id })
        // The dot skips the filter on an empty group set too, so page and dot agree.
        val dotRepo = drawerRepo(
            topicsByForumId = emptyMap(),
            postingJson = """{"topics":[
                {"id":100,"title":"Pin","forum_id":999,"sticky":true,"forum_posts_count":50,"last_read":0}
            ]}""",
        )
        assertTrue(dotRepo.getYourPostsUnread(emptySet()))
    }

    // ---- the messages leg (issue #372) ----

    /** An inbox row as `/messages/list.json` serves it. */
    private fun unreadMessageJson(id: Long = 5L) =
        """{"messages":[{"id":$id,"subject":"Hi","read_message":false}]}"""

    @Test
    fun `getDrawerUnread lights the messages dot when the unread probe returns a message`() =
        runTest {
            // Unlike the group dots this is a straight server answer: `unread_only` did the
            // filtering, so any row at all means unread mail exists.
            val repo = drawerRepo(
                topicsByForumId = mapOf(42L to """{"topics":[]}""", 77L to """{"topics":[]}"""),
                messagesJson = unreadMessageJson(),
            )

            val result = repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)

            assertTrue(result.unread.messagesHaveUnread)
        }

    @Test
    fun `getDrawerUnread leaves the messages dot dark when the unread probe is empty`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = mapOf(42L to """{"topics":[]}""", 77L to """{"topics":[]}"""),
            messagesJson = """{"messages":[]}""",
        )

        val result = repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)

        assertFalse(result.unread.messagesHaveUnread)
    }

    @Test
    fun `getDrawerUnread keeps the other dots when the messages leg fails`() = runTest {
        // Same soft-failure contract as a per-group fetch: a broken probe degrades to "no
        // dot" instead of blanking (or failing) the whole call.
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.contains("/messages/list") ->
                    respond("boom", HttpStatusCode.InternalServerError)
                path.contains("filtered_topics") -> respond(
                    """{"topics":[
                        {"id":3,"title":"C","forum_id":42,"forum_posts_count":9,"last_read":2}
                    ]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                else -> respond(
                    """{"topics":[${activityTopic(1, "2026/07/10 12:00:00 +0000")}]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        val result = repo.getDrawerUnread(
            groups = listOf(dotGroups.first()),
            groupLastViewed = mapOf(1L to at("2026/07/05 00:00:00 +0000")).mapKeys { GroupId(it.key) },
            now = at("2026/07/19 00:00:00 +0000"),
        )

        assertFalse(result.unread.messagesHaveUnread)
        assertTrue(result.unread.yourPostsHasUnread)
        assertEquals(setOf(ForumId(42L)), result.unread.unreadGroupForumIds)
    }

    /** A repo whose `/messages/list` answers [status] with [body]; every other leg is empty. */
    private fun repoWithMessagesRefusal(status: HttpStatusCode, body: String): FeedRepository {
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("/messages/list")) {
                respond(
                    body,
                    status,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    """{"topics":[]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)
    }

    @Test
    fun `getDrawerUnread reports that messages need a new sign-in on a message-read 403`() =
        runTest {
            val repo = repoWithMessagesRefusal(
                HttpStatusCode.Forbidden,
                """{"error":"message-read scope is required for this action"}""",
            )

            val result = repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)

            assertTrue(result.unread.messagesNeedSignIn)
            // Unknown, not empty: the dot stays dark, and the flag is what says why.
            assertFalse(result.unread.messagesHaveUnread)
        }

    @Test
    fun `getDrawerUnread does not ask for a new sign-in on a 403 for another reason`() =
        runTest {
            val repo = repoWithMessagesRefusal(
                HttpStatusCode.Forbidden,
                """{"error":"not your message"}""",
            )

            val result = repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)

            assertFalse(result.unread.messagesNeedSignIn)
            assertFalse(result.unread.messagesHaveUnread)
        }

    @Test
    fun `getDrawerUnread does not ask for a new sign-in on a server error`() = runTest {
        val repo = repoWithMessagesRefusal(HttpStatusCode.InternalServerError, "boom")

        val result = repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)

        assertFalse(result.unread.messagesNeedSignIn)
    }

    @Test
    fun `getDrawerUnread does not ask for a new sign-in when the inbox answers`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = mapOf(42L to """{"topics":[]}""", 77L to """{"topics":[]}"""),
            messagesJson = unreadMessageJson(),
        )

        assertFalse(repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L).unread.messagesNeedSignIn)
    }

    @Test
    fun `getDrawerUnread propagates session expiry from the messages leg`() = runTest {
        // The other two legs succeed, so the messages probe is the only one that can raise
        // it — and softening it would render an expired session as "no mail".
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            if (path.contains("/messages/list")) {
                throw SessionExpiredException("Token expired")
            }
            respond(
                """{"topics":[]}""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        assertFailsWith<SessionExpiredException> {
            repo.getDrawerUnread(dotGroups, emptyMap(), now = 0L)
        }
    }

    @Test
    fun `getDrawerUnread probes the inbox for a single unread message`() = runTest {
        // A "does anything exist" question against a potentially enormous inbox, on top of
        // a call that already costs 2 + groups.size requests — so it asks for one row.
        var pageSize: String? = null
        var unreadOnly: String? = null
        var folder: String? = null
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("/messages/list")) {
                pageSize = request.url.parameters["page_size"]
                unreadOnly = request.url.parameters["unread_only"]
                folder = request.url.parameters["folder"]
                respond(
                    """{"messages":[]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    """{"topics":[]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        repo.getDrawerUnread(listOf(dotGroups.first()), emptyMap(), now = 0L)

        assertEquals("1", pageSize)
        assertEquals("1", unreadOnly)
        assertEquals("inbox", folder)
    }

    @Test
    fun `getMessagesUnread is true when the inbox holds an unread message`() = runTest {
        val repo = drawerRepo(topicsByForumId = emptyMap(), messagesJson = unreadMessageJson())

        assertTrue(repo.getMessagesUnread())
    }

    @Test
    fun `getMessagesUnread is false when the inbox has nothing unread`() = runTest {
        val repo = drawerRepo(topicsByForumId = emptyMap(), messagesJson = """{"messages":[]}""")

        assertFalse(repo.getMessagesUnread())
    }

    private fun unreadFromJson(vararg senders: String, id: Long = 5L) =
        """{"messages":[""" + senders.mapIndexed { i, sender ->
            """{"id":${id + i},"subject":"Hi","sender":{"username":"$sender"},"read_message":false}"""
        }.joinToString(",") + "]}"

    @Test
    fun `getMessagesUnread ignores unread mail from a blocked sender`() = runTest {
        val repo = drawerRepo(topicsByForumId = emptyMap(), messagesJson = unreadFromJson("blocked_user"))

        assertFalse(repo.getMessagesUnread(setOf(Username("Blocked_User"))))
    }

    @Test
    fun `getMessagesUnread counts unread mail from a sender who is not blocked`() = runTest {
        val repo = drawerRepo(
            topicsByForumId = emptyMap(),
            messagesJson = unreadFromJson("blocked_user", "friend"),
        )

        assertTrue(repo.getMessagesUnread(setOf(Username("blocked_user"))))
    }

    @Test
    fun `getMessagesUnread lights again once the sender is unblocked`() = runTest {
        val repo = drawerRepo(topicsByForumId = emptyMap(), messagesJson = unreadFromJson("blocked_user"))

        assertFalse(repo.getMessagesUnread(setOf(Username("blocked_user"))))
        assertTrue(repo.getMessagesUnread(emptySet()))
    }

    @Test
    fun `getMessagesUnread asks for a full page only when someone is blocked`() = runTest {
        val sizes = mutableListOf<String>()
        val engine = inlineMockEngine { request ->
            sizes += request.url.parameters["page_size"].orEmpty()
            respond(
                unreadFromJson("blocked_user"),
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)

        repo.getMessagesUnread(emptySet())
        repo.getMessagesUnread(setOf(Username("blocked_user")))

        assertEquals(listOf("1", "25"), sizes)
    }

    /** Inbox pages for the blocked-sender probe: page N+1 is [pages] N, the last has no next page. */
    private class PagedInbox(pages: List<String?>, withMore: Boolean = true) {
        val requested = mutableListOf<String>()
        val repo: FeedRepository

        init {
            val engine = inlineMockEngine { request ->
                val page = request.url.parameters["page"].orEmpty()
                requested += page
                val body = pages.getOrNull((page.toIntOrNull() ?: 1) - 1)
                    ?: return@inlineMockEngine respond("boom", HttpStatusCode.InternalServerError)
                val pageCount = if (withMore) pages.size + 1 else pages.size
                respond(
                    body.dropLast(1) +
                        ""","paginator":{"page":$page,"page_count":$pageCount,"results":99}}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val client = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            repo = FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)
        }
    }

    private val blockedOnly = setOf(Username("blocked_user"))

    @Test
    fun `getMessagesUnread reads page two when page one is all blocked and finds a friend there`() = runTest {
        val inbox = PagedInbox(listOf(unreadFromJson("blocked_user"), unreadFromJson("friend", id = 9L)))

        assertTrue(inbox.repo.getMessagesUnread(blockedOnly))
        assertEquals(listOf("1", "2"), inbox.requested)
    }

    @Test
    fun `getMessagesUnread lights the dot after four all-blocked pages that each have more`() = runTest {
        val blockedPage = unreadFromJson("blocked_user")
        val inbox = PagedInbox(List(5) { blockedPage })

        assertTrue(inbox.repo.getMessagesUnread(blockedOnly))
        assertEquals(listOf("1", "2", "3", "4"), inbox.requested)
    }

    @Test
    fun `getMessagesUnread stays dark when page one is all blocked and there is no next page`() = runTest {
        val inbox = PagedInbox(listOf(unreadFromJson("blocked_user")), withMore = false)

        assertFalse(inbox.repo.getMessagesUnread(blockedOnly))
        assertEquals(listOf("1"), inbox.requested)
    }

    @Test
    fun `a failed second inbox page throws from getMessagesUnread and leaves the drawer dot dark`() = runTest {
        // Page 2 answers 500. The probe contract is soft: the drawer pass turns the failure
        // into "no unread mail", so the dot stays dark and the rest of the pass is kept.
        val inbox = PagedInbox(listOf(unreadFromJson("blocked_user"), null))

        assertFailsWith<Exception> { inbox.repo.getMessagesUnread(blockedOnly) }
        val result = inbox.repo.getDrawerUnread(emptyList(), emptyMap(), now = 0L, blockedUsernames = blockedOnly)

        assertFalse(result.unread.messagesHaveUnread)
    }

    @Test
    fun `getDrawerUnread leaves the messages dot dark when every unread message is from a blocked sender`() =
        runTest {
            val repo = drawerRepo(
                topicsByForumId = mapOf(42L to """{"topics":[]}""", 77L to """{"topics":[]}"""),
                messagesJson = unreadFromJson("blocked_user"),
            )

            val result = repo.getDrawerUnread(
                dotGroups,
                emptyMap(),
                now = 0L,
                blockedUsernames = setOf(Username("blocked_user")),
            )

            assertFalse(result.unread.messagesHaveUnread)
        }

    @Test
    fun `getDrawerUnread prunes last-viewed entries for groups the user left`() = runTest {
        // Otherwise the map grows forever — same maintenance rule as reconcileGroupOrder.
        val repo = drawerRepo(mapOf(42L to """{"topics":[]}"""))
        val viewedAt = at("2026/07/05 00:00:00 +0000")

        val result = repo.getDrawerUnread(
            groups = listOf(dotGroups.first()),
            groupLastViewed = mapOf(1L to viewedAt, 999L to viewedAt).mapKeys { GroupId(it.key) },
            now = at("2026/07/19 00:00:00 +0000"),
        )

        assertEquals(mapOf(GroupId(1L) to viewedAt), result.groupLastViewed)
    }
}
