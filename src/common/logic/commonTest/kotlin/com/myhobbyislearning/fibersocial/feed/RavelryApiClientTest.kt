package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import kotlin.time.Instant
import com.myhobbyislearning.fibersocial.net.redactedPath
import com.myhobbyislearning.fibersocial.testing.requestMap
import com.myhobbyislearning.fibersocial.testing.RequestMap
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.UnexpectedResponseException
import com.myhobbyislearning.fibersocial.events.EventState
import com.myhobbyislearning.fibersocial.events.EventVenueException
import com.myhobbyislearning.fibersocial.events.EventVenueSessionExpiredException
import com.myhobbyislearning.fibersocial.events.NewEventForm
import com.myhobbyislearning.fibersocial.events.NewEventInput
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.messages.MessageFolder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.formUrlEncode
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import io.ktor.serialization.kotlinx.json.json
import kotlinx.io.IOException
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json

class RavelryApiClientTest {

    @Test
    fun `getCurrentUser returns user from response`() = runTest {
        val client = routingApiClient { CURRENT_USER_JSON }
        val user = client.getCurrentUser()
        assertEquals(Username("yarnie"), user.username)
        assertEquals("https://example.com/a.jpg", user.avatarUrl)
    }

    @Test
    fun `getCurrentUser fails loudly when the response is missing the user field`() = runTest {
        val client = routingApiClient { "{}" }
        assertFailsWith<kotlinx.serialization.MissingFieldException> { client.getCurrentUser() }
    }

    @Test
    fun `getUserProfile hits the people endpoint and parses the profile`() = runTest {
        var captured: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { captured = it }) {
            """{"user":{"id":9,"username":"yarnie","first_name":"Yarnie","location":"Seattle",
                "about_me_html":"<p>hi</p>","large_photo_url":"https://img/l.jpg",
                "photo_url":"https://img/p.jpg","small_photo_url":"https://img/s.jpg"}}"""
        }
        val profile = client.getUserProfile(Username("yarnie"))
        assertEquals("/people/yarnie.json", captured?.encodedPath)
        assertEquals(Username("yarnie"), profile.username)
        assertEquals("Yarnie", profile.firstName)
        assertEquals("Seattle", profile.location)
        assertEquals("https://img/l.jpg", profile.avatarUrl)
    }

    @Test
    fun `getUserProfile avatar falls back through the photo sizes`() = runTest {
        val client = routingApiClient { """{"user":{"id":9,"username":"yarnie","small_photo_url":"https://img/s.jpg"}}""" }
        assertEquals("https://img/s.jpg", client.getUserProfile(Username("yarnie")).avatarUrl)
    }

    @Test
    fun `getUserProfile fails loudly when the response is missing the user`() = runTest {
        assertFailsWith<Exception> { routingApiClient { "{}" }.getUserProfile(Username("yarnie")) }
    }

    @Test
    fun `getUserGroups logs a count but not the membership permalinks`() = runTest {
        DebugLog.clear()
        try {
            val client = routingApiClient { path ->
                when {
                    path.contains("memberships") -> MEMBERSHIPS_HTML
                    path.contains("groups/search") -> GROUPS_JSON
                    else -> """{"groups":[]}"""
                }
            }
            val groups = client.getUserGroups(Username("yarnie"))
            val log = DebugLog.dump()
            assertTrue("scraped 1 groups" in log)
            assertFalse(groups.single().permalink in log)
            assertFalse("yarnie" in log)
            assertEquals(1, log.lines().count { it.isNotBlank() })
        } finally {
            DebugLog.clear()
        }
    }

    @Test
    fun `getUserGroups scrapes memberships HTML and resolves groups via search`() = runTest {
        val client = routingApiClient { path ->
            when {
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("groups/search") -> GROUPS_JSON
                else -> """{"groups":[]}"""
            }
        }
        val groups = client.getUserGroups(Username("yarnie"))
        assertEquals(1, groups.size)
        assertEquals("KAL Hub", groups[0].name)
        assertEquals(ForumId(42L), groups[0].forumId)
    }

    @Test
    fun `getUserGroups carries badge_url through to Group badgeUrl`() = runTest {
        // Guards the badge_url field name end-to-end (issue #167 drawer badge): the search
        // response carries it and it must survive deserialization to Group.badgeUrl.
        val client = routingApiClient { path ->
            when {
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("groups/search") ->
                    """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42,"badge_url":"https://img.example/kal.png"}]}"""
                else -> """{"groups":[]}"""
            }
        }
        assertEquals("https://img.example/kal.png", client.getUserGroups(Username("yarnie")).single().badgeUrl)
    }

    @Test
    fun `getUserGroups throws SessionExpiredException when redirected to the login page`() = runTest {
        // An expired session cookie doesn't 401 on www.ravelry.com — it 302s to the login
        // page, which Ktor follows to a 200 with zero group links. Returning emptyList()
        // here would report a long-time member as group-less, and the feed trusts
        // groups.isEmpty() to mean exactly that (it shows the no-groups onboarding, #431).
        val client = htmlApiClient(inlineMockEngine { request ->
            if (request.url.encodedPath.startsWith("/people/")) {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
            } else {
                respond("<html><body>please log in</body></html>", HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        })
        assertFailsWith<SessionExpiredException> { client.getUserGroups(Username("yarnie")) }
    }

    @Test
    fun `getUserGroups throws ForbiddenException on 403 rather than bouncing to login`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Forbidden)
        })
        val e = assertFailsWith<ForbiddenException> { client.getUserGroups(Username("yarnie")) }
        val message = e.message ?: ""
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `getUserGroups returns empty list when memberships page has no group links`() = runTest {
        val client = routingApiClient { path ->
            when {
                path.contains("memberships") -> "<html><body>no groups here</body></html>"
                else -> """{"groups":[]}"""
            }
        }
        assertEquals(emptyList(), client.getUserGroups(Username("yarnie")))
    }

    @Test
    fun `getUserGroups skips groups not found in search`() = runTest {
        val htmlWithExtra = MEMBERSHIPS_HTML +
            """<a href="https://www.ravelry.com/groups/unknown-group">Unknown</a>"""
        val client = routingApiClient { path ->
            when {
                path.contains("memberships") -> htmlWithExtra
                path.contains("groups/search") -> GROUPS_JSON
                else -> """{"groups":[]}"""
            }
        }
        val groups = client.getUserGroups(Username("yarnie"))
        assertEquals(1, groups.size)
        assertTrue(groups.none { it.permalink == "unknown-group" })
    }

    @Test
    fun `getUserGroups falls back to a narrower query when the full permalink query misses`() = runTest {
        // Regression test for #23: Ravelry appends "-2" to disambiguate a group's slug from
        // an existing one, but that digit isn't part of the group's name and pollutes the
        // search query enough that a small/niche group can fall out of the top 25 results.
        val membershipsHtml = """<html><body>
            <a href="https://www.ravelry.com/groups/example-fiber-circle-2">Example Fiber Circle</a>
        </body></html>"""
        val targetGroupJson =
            """{"groups":[{"id":99,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":77}]}"""
        val queriesSeen = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.contains("memberships") -> membershipsHtml
                path.contains("groups/search") -> {
                    val query = request.url.parameters["query"].orEmpty()
                    queriesSeen.add(query)
                    if (query == "example fiber circle") targetGroupJson else """{"groups":[]}"""
                }
                else -> """{"groups":[]}"""
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val groups = client.getUserGroups(Username("yarnie"))

        assertEquals(1, groups.size)
        assertEquals(ForumId(77L), groups[0].forumId)
        assertEquals(listOf("example fiber circle 2", "example fiber circle"), queriesSeen)
    }

    @Test
    fun `getUserGroups resolves multiple memberships concurrently`() = runTest {
        val membershipsHtml = """<html><body>
            <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
            <a href="https://www.ravelry.com/groups/sock-knitters">Sock Knitters</a>
        </body></html>"""
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.contains("memberships") -> membershipsHtml
                path.contains("groups/search") -> {
                    val query = request.url.parameters["query"].orEmpty()
                    if (query.contains("sock")) {
                        """{"groups":[{"id":20,"name":"Sock Knitters","permalink":"sock-knitters","forum_id":43}]}"""
                    } else {
                        GROUPS_JSON
                    }
                }
                else -> """{"groups":[]}"""
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val groups = client.getUserGroups(Username("yarnie"))

        assertEquals(setOf("kal-hub", "sock-knitters"), groups.map { it.permalink }.toSet())
    }

    @Test
    fun `getUserGroups omits a group when every fallback query misses`() = runTest {
        val client = routingApiClient { path ->
            when {
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("groups/search") -> """{"groups":[]}"""
                else -> """{"groups":[]}"""
            }
        }
        assertEquals(emptyList(), client.getUserGroups(Username("yarnie")))
    }

    @Test
    fun `getUserGroups omits a group when search response omits the groups field entirely`() = runTest {
        val client = routingApiClient { path ->
            when {
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("groups/search") -> "{}"
                else -> "{}"
            }
        }
        assertEquals(emptyList(), client.getUserGroups(Username("yarnie")))
    }

    @Test
    fun `getUserGroups propagates a network failure while scraping memberships`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("memberships")) {
                throw RuntimeException("network unreachable")
            }
            respond(GROUPS_JSON, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        val result = runCatching { client.getUserGroups(Username("yarnie")) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `getUserGroups fails when no session cookie stored`() = runTest {
        val storage = FakeFeedTokenStorage(
            initial = com.myhobbyislearning.fibersocial.auth.AuthToken("tok", "ref", Long.MAX_VALUE, null)
        )
        val client = routingApiClient(storage = storage) { "" }
        val result = runCatching { client.getUserGroups(Username("yarnie")) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `getGroupTopics returns topics list`() = runTest {
        val client = routingApiClient { topicsJson(100L, 101L) }
        val page = client.getGroupTopics(ForumId(42L))
        assertEquals(2, page.topics.size)
        assertEquals(TopicId(100L), page.topics[0].id)
        assertEquals(TopicId(101L), page.topics[1].id)
    }

    @Test
    fun `getGroupTopics defaults to empty when the response omits the topics field`() = runTest {
        val client = routingApiClient { "{}" }
        assertEquals(emptyList(), client.getGroupTopics(ForumId(42L)).topics)
    }

    @Test
    fun `getGroupTopics tolerates a partial paginator object`() = runTest {
        val client = routingApiClient { """{"topics":[{"id":100,"title":"Topic 100"}],"paginator":{"page":2}}""" }
        val page = client.getGroupTopics(ForumId(42L))
        assertEquals(1, page.topics.size)
        assertEquals(TopicId(100L), page.topics[0].id)
    }

    @Test
    fun `getGroupTopics returns empty list when forum has no topics`() = runTest {
        val client = routingApiClient { """{"topics":[]}""" }
        assertEquals(emptyList(), client.getGroupTopics(ForumId(42L)).topics)
    }

    @Test
    fun `getGroupTopics reports hasMore true when more pages remain`() = runTest {
        val client = routingApiClient {
            """{"topics":[{"id":100,"title":"Topic 100"}],"paginator":{"page":1,"page_count":3,"results":60}}"""
        }
        val page = client.getGroupTopics(ForumId(42L))
        assertTrue(page.hasMore)
        assertEquals(1, page.page)
    }

    @Test
    fun `getGroupTopics reports hasMore false on the last page`() = runTest {
        val client = routingApiClient {
            """{"topics":[{"id":100,"title":"Topic 100"}],"paginator":{"page":3,"page_count":3,"results":60}}"""
        }
        val page = client.getGroupTopics(ForumId(42L))
        assertFalse(page.hasMore)
        assertEquals(3, page.page)
    }

    @Test
    fun `getGroupTopics reports hasMore false when the paginator is absent`() = runTest {
        val client = routingApiClient { topicsJson(100L) }
        assertFalse(client.getGroupTopics(ForumId(42L)).hasMore)
    }

    @Test
    fun `getGroupTopics sends the requested page and page size`() = runTest {
        var capturedUrl: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { capturedUrl = it }) { topicsJson(100L) }
        client.getGroupTopics(ForumId(42L), page = 2, pageSize = 50)
        assertEquals("2", capturedUrl?.parameters?.get("page"))
        assertEquals("50", capturedUrl?.parameters?.get("page_size"))
    }

    @Test
    fun `getMyTopics requests the posting filter sorted newest-reply-first`() = runTest {
        var capturedUrl: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { capturedUrl = it }) { topicsJson(100L) }
        client.getMyTopics(page = 3, pageSize = 50)
        assertEquals("/forums/filtered_topics.json", capturedUrl?.encodedPath)
        assertEquals("posting", capturedUrl?.parameters?.get("status"))
        // Deliberately NO trailing underscore, inverting the getProjects created_ trap:
        // this endpoint's "replied" field is "time since the latest reply", so ascending
        // IS newest-first — "replied_" returns years-old topics first (verified on-device).
        assertEquals("replied", capturedUrl?.parameters?.get("sort"))
        assertEquals("3", capturedUrl?.parameters?.get("page"))
        assertEquals("50", capturedUrl?.parameters?.get("page_size"))
    }

    @Test
    fun `getMyTopics sends the sort parameter of each choice`() = runTest {
        // started is "time since the topic was started": bare is newest first, started_ is oldest.
        val expected = mapOf(
            MyPostsSort.LAST_ACTIVITY to "replied",
            MyPostsSort.STARTED_NEWEST to "started",
            MyPostsSort.STARTED_OLDEST to "started_",
        )
        expected.forEach { (sort, param) ->
            var capturedUrl: io.ktor.http.Url? = null
            val client = routingApiClientCapturing(onRequest = { capturedUrl = it }) { topicsJson(100L) }
            client.getMyTopics(sort = sort)
            assertEquals(param, capturedUrl?.parameters?.get("sort"), "sort for $sort")
            assertEquals("posting", capturedUrl?.parameters?.get("status"))
        }
    }

    @Test
    fun `getMyTopics returns topics spanning several forums`() = runTest {
        // Unlike a forum's own topic list, entries here carry meaningful forum_ids —
        // the repository attributes each topic to a group through them.
        val client = routingApiClient {
            """{"topics":[
                {"id":100,"title":"Topic 100","forum_id":42},
                {"id":200,"title":"Topic 200","forum_id":77}
            ],"paginator":{"page":1,"page_count":2,"results":30}}"""
        }
        val page = client.getMyTopics()
        assertEquals(listOf(ForumId(42L), ForumId(77L)), page.topics.map { it.forumId })
        assertTrue(page.hasMore)
    }

    @Test
    fun `getMyTopics reports hasMore false when the paginator is absent`() = runTest {
        val client = routingApiClient { topicsJson(100L) }
        assertFalse(client.getMyTopics().hasMore)
    }

    @Test
    fun `getTopicDetail returns full topic with author and summary`() = runTest {
        val client = routingApiClient { topicDetailJson(100L, imagesCount = 2, summary = "Great WIP!") }
        val topic = client.getTopicDetail(TopicId(100L))
        assertEquals(TopicId(100L), topic.id)
        assertEquals(2, topic.imagesCount)
        assertEquals(Username("yarnie"), topic.createdByUser?.username)
        assertEquals("Great WIP!", topic.summary)
    }

    @Test
    fun `all requests include Bearer token header`() = runTest {
        val storage = FakeFeedTokenStorage()
        var capturedAuth: String? = null
        val engine = inlineMockEngine { request ->
            capturedAuth = request.headers[HttpHeaders.Authorization]
            respond(
                content = CURRENT_USER_JSON,
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, storage).getCurrentUser()
        assertEquals("Bearer test-token", capturedAuth)
    }

    @Test
    fun `getTopicPosts returns posts list`() = runTest {
        val client = routingApiClient { postsJson(1L, 2L) }
        val posts = client.getTopicPosts(TopicId(42L)).posts
        assertEquals(2, posts.size)
        assertEquals(1L, posts[0].id)
        assertEquals("<p>Reply 1</p>", posts[0].bodyHtml)
        assertEquals(Username("user1"), posts[0].user?.username)
        assertEquals(Instant.parse("2024-01-15T10:00:00Z"), posts[0].createdAt)
    }

    @Test
    fun `getTopicPosts returns empty list when topic has no posts`() = runTest {
        val client = routingApiClient { """{"posts":[]}""" }
        assertEquals(emptyList(), client.getTopicPosts(TopicId(42L)).posts)
    }

    @Test
    fun `getTopicPosts defaults to empty when the response omits the posts field entirely`() = runTest {
        val client = routingApiClient { "{}" }
        assertEquals(emptyList(), client.getTopicPosts(TopicId(42L)).posts)
    }

    @Test
    fun `getTopicPosts requests vote_totals and user_votes`() = runTest {
        var capturedInclude: String? = null
        val engine = inlineMockEngine { request ->
            capturedInclude = request.url.parameters["include"]
            respond(postsJson(1L), HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).getTopicPosts(TopicId(42L))
        assertEquals("vote_totals user_votes", capturedInclude)
    }

    @Test
    fun `getTopicPosts merges top-level vote_totals and user_votes onto matching post by id`() = runTest {
        // Ravelry doesn't nest vote_totals/user_votes inside each post in this endpoint's
        // response — it returns them as separate maps keyed by post id (as a string),
        // alongside the posts array.
        val client = routingApiClient {
            """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}],
                "vote_totals":{"1":{"love":3}},"user_votes":{"1":["love"]}}"""
        }
        val posts = client.getTopicPosts(TopicId(42L)).posts
        assertEquals(mapOf("love" to 3), posts[0].voteTotals)
        assertEquals(listOf("love"), posts[0].userVotes)
    }

    @Test
    fun `getTopicPosts matches each post's own vote data by id rather than another post's`() = runTest {
        val client = routingApiClient {
            """{"posts":[
                {"id":1,"body_html":"<p>A</p>","user":{"username":"user1"}},
                {"id":2,"body_html":"<p>B</p>","user":{"username":"user2"}}
               ],
               "vote_totals":{"1":{"interesting":1,"agree":2},"2":{"funny":1}},
               "user_votes":{"1":["agree"],"2":[]}}"""
        }
        val posts = client.getTopicPosts(TopicId(42L)).posts
        assertEquals(mapOf("interesting" to 1, "agree" to 2), posts[0].voteTotals)
        assertEquals(listOf("agree"), posts[0].userVotes)
        assertEquals(mapOf("funny" to 1), posts[1].voteTotals)
        assertEquals(emptyList(), posts[1].userVotes)
    }

    @Test
    fun `getTopicPosts defaults vote fields to empty when absent`() = runTest {
        val client = routingApiClient { postsJson(1L) }
        val posts = client.getTopicPosts(TopicId(42L)).posts
        assertEquals(emptyMap(), posts[0].voteTotals)
        assertEquals(emptyList(), posts[0].userVotes)
    }

    @Test
    fun `getTopicPosts sends the requested page and page_size`() = runTest {
        var capturedPage: String? = null
        var capturedPageSize: String? = null
        val engine = inlineMockEngine { request ->
            capturedPage = request.url.parameters["page"]
            capturedPageSize = request.url.parameters["page_size"]
            respond(postsJson(1L), HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).getTopicPosts(TopicId(42L), page = 3, pageSize = 25)
        assertEquals("3", capturedPage)
        assertEquals("25", capturedPageSize)
    }

    @Test
    fun `getTopicPosts reports hasMore when the paginator has further pages`() = runTest {
        val client = routingApiClient {
            """{"posts":[{"id":1}],"paginator":{"page":1,"page_count":4}}"""
        }
        val page = client.getTopicPosts(TopicId(42L), page = 1)
        assertEquals(1, page.page)
        assertTrue(page.hasMore)
    }

    @Test
    fun `getTopicPosts reports no more once the paginator is on its last page`() = runTest {
        val client = routingApiClient {
            """{"posts":[{"id":9}],"paginator":{"page":4,"page_count":4}}"""
        }
        val page = client.getTopicPosts(TopicId(42L), page = 4)
        assertEquals(4, page.page)
        assertFalse(page.hasMore)
    }

    @Test
    fun `getTopicPosts reports no more when the response omits a paginator`() = runTest {
        val client = routingApiClient { postsJson(1L) }
        assertFalse(client.getTopicPosts(TopicId(42L)).hasMore)
    }

    @Test
    fun `voteOnPost posts to forum_posts vote endpoint with the given type`() = runTest {
        var capturedPath: String? = null
        var capturedMethod: String? = null
        var capturedType: String? = null
        var capturedVote: String? = null
        val engine = inlineMockEngine { request ->
            capturedPath = request.url.encodedPath
            capturedMethod = request.method.value
            capturedType = request.url.parameters["type"]
            capturedVote = request.url.parameters["vote"]
            respond(voteResponseJson("love", 1, userVoted = true), HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val result = RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .voteOnPost(1000L, VoteType.LOVE, voted = true)

        assertEquals("/forum_posts/1000/vote.json", capturedPath)
        assertEquals("POST", capturedMethod)
        assertEquals("love", capturedType)
        assertEquals("1", capturedVote)
        assertEquals(mapOf("love" to 1), result.voteTotals)
        assertEquals(listOf("love"), result.userVotes)
    }

    @Test
    fun `voteOnPost passes through non-love vote types`() = runTest {
        var capturedType: String? = null
        val engine = inlineMockEngine { request ->
            capturedType = request.url.parameters["type"]
            respond(voteResponseJson("funny", 1, userVoted = true), HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val result = RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .voteOnPost(1000L, VoteType.FUNNY, voted = true)

        assertEquals("funny", capturedType)
        assertEquals(mapOf("funny" to 1), result.voteTotals)
        assertEquals(listOf("funny"), result.userVotes)
    }

    @Test
    fun `voteOnPost defaults vote fields to empty when the response omits them`() = runTest {
        val client = routingApiClient { "{}" }
        val result = client.voteOnPost(1000L, VoteType.LOVE, voted = true)
        assertEquals(emptyMap(), result.voteTotals)
        assertEquals(emptyList(), result.userVotes)
    }

    @Test
    fun `voteOnPost clears vote when voted is false`() = runTest {
        var capturedVote: String? = null
        val engine = inlineMockEngine { request ->
            capturedVote = request.url.parameters["vote"]
            respond(voteResponseJson("love", 0, userVoted = false), HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val result = RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .voteOnPost(1000L, VoteType.LOVE, voted = false)

        assertEquals("0", capturedVote)
        assertEquals(emptyList(), result.userVotes)
    }

    @Test
    fun `getCurrentUser throws SessionExpired when no token stored`() = runTest {
        val emptyStorage = FakeFeedTokenStorage(initial = null)
        val engine = inlineMockEngine { respond("", HttpStatusCode.OK, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, emptyStorage).getCurrentUser()
        }
    }

    @Test
    fun `on 401 retries request after successful token refresh`() = runTest {
        val callCount = RequestCounter()
        val engine = inlineMockEngine {
            if (callCount.increment() == 1) respond("", HttpStatusCode.Unauthorized, headersOf())
            else respond(CURRENT_USER_JSON, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        var refreshCalled = false
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { refreshCalled = true })
        val user = client.getCurrentUser()
        assertEquals(Username("yarnie"), user.username)
        assertTrue(refreshCalled)
        assertEquals(2, callCount.count)
    }

    @Test
    fun `on 401 without refresh callback throws SessionExpiredException`() = runTest {
        val engine = inlineMockEngine { respond("", HttpStatusCode.Unauthorized, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).getCurrentUser()
        }
    }

    private fun unauthorizedClient(refresh: suspend () -> Unit): RavelryApiClient {
        val engine = inlineMockEngine { respond("", HttpStatusCode.Unauthorized, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage(), refreshToken = refresh)
    }

    @Test
    fun `on 401 when refresh throws SessionExpiredException is propagated`() = runTest {
        val client = unauthorizedClient { throw SessionExpiredException("gone") }
        assertFailsWith<SessionExpiredException> { client.getCurrentUser() }
    }

    @Test
    fun `on 401 when the token endpoint rejects the refresh the session is expired`() = runTest {
        val client = unauthorizedClient {
            throw com.myhobbyislearning.fibersocial.auth.OAuthRejectedException(400, "invalid_grant")
        }
        assertFailsWith<SessionExpiredException> { client.getCurrentUser() }
    }

    @Test
    fun `on 401 when the refresh fails on the network the session is not expired`() = runTest {
        val client = unauthorizedClient { throw RuntimeException("network error") }
        val e = assertFailsWith<RuntimeException> { client.getCurrentUser() }
        assertEquals("network error", e.message)
    }

    @Test
    fun `on 401 when the refresh is cancelled the cancellation is rethrown`() = runTest {
        val client = unauthorizedClient { throw kotlinx.coroutines.CancellationException("cancelled") }
        assertFailsWith<kotlinx.coroutines.CancellationException> { client.getCurrentUser() }
    }

    @Test
    fun `a cancelled proactive refresh is rethrown rather than swallowed`() = runTest {
        val storage = FakeFeedTokenStorage(AuthToken("a", "r", 0L, "sess=test"))
        val engine = inlineMockEngine { respond("{}", HttpStatusCode.OK, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, storage,
            refreshToken = { throw kotlinx.coroutines.CancellationException("cancelled") })
        assertFailsWith<kotlinx.coroutines.CancellationException> { client.getCurrentUser() }
    }

    @Test
    fun `the csrf token is not reused after the session cookie changes`() = runTest {
        val storage = FakeFeedTokenStorage()
        val tokenGets = RequestCounter()
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("ok", HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            } else {
                tokenGets.increment()
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, storage)
        client.deletePost(1L)
        client.deletePost(2L)
        assertEquals(1, tokenGets.count)
        storage.save(AuthToken("t2", "r2", Long.MAX_VALUE, "sess=other"))
        client.deletePost(3L)
        assertEquals(2, tokenGets.count)
    }

    @Test
    fun `on 403 throws ForbiddenException without refreshing or retrying`() = runTest {
        val callCount = RequestCounter()
        val engine = inlineMockEngine {
            callCount.increment()
            respond("", HttpStatusCode.Forbidden, headersOf())
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        var refreshCalled = false
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { refreshCalled = true })
        assertFailsWith<ForbiddenException> { client.getCurrentUser() }
        assertFalse(refreshCalled)
        assertEquals(1, callCount.count)
    }

    @Test
    fun `on 403 with invalid OAuth token body retries after refresh same as a 401`() = runTest {
        // Ravelry's OAuth gateway rejects an invalid or expired Bearer token with a 403
        // and this exact plain-text body (confirmed against the live API), not the 401
        // the OAuth spec would suggest. It must be treated as a session-expiry signal and
        // retried after a refresh, same as a real 401 — not misclassified as a permission
        // problem a refresh can't fix.
        val callCount = RequestCounter()
        val engine = inlineMockEngine {
            if (callCount.increment() == 1) {
                respond("403 Forbidden. OAuth 2 token is not valid.", HttpStatusCode.Forbidden,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            } else {
                respond(CURRENT_USER_JSON, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        var refreshCalled = false
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { refreshCalled = true })
        val user = client.getCurrentUser()
        assertEquals(Username("yarnie"), user.username)
        assertTrue(refreshCalled)
        assertEquals(2, callCount.count)
    }

    @Test
    fun `on 403 with a scope-permission body mentioning OAuth 2 token throws ForbiddenException not session expiry`() =
        runTest {
            // A stale-scope 403 (issue #367's withMessagingForbiddenMessage cause (b) — a
            // token minted before message-write was added to SCOPE) is a genuine permission
            // problem a refresh cannot fix. Its body plausibly also mentions "OAuth 2
            // token" without being the gateway's invalid-token case (which specifically
            // says "is not valid"), so the match must not be a bare "oauth 2 token"
            // substring check or this would be misclassified as session expiry and routed
            // into the full forced-logout flow instead of the friendly in-context message.
            val callCount = RequestCounter()
            val engine = inlineMockEngine {
                callCount.increment()
                respond(
                    """{"errors":["This OAuth 2 token doesn't have the required scope"]}""",
                    HttpStatusCode.Forbidden,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            var refreshCalled = false
            val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
                refreshToken = { refreshCalled = true })
            assertFailsWith<ForbiddenException> { client.getCurrentUser() }
            assertFalse(refreshCalled)
            assertEquals(1, callCount.count)
        }

    @Test
    fun `on 403 with the invalid OAuth token body in a different case still retries after refresh`() = runTest {
        val callCount = RequestCounter()
        val engine = inlineMockEngine {
            if (callCount.increment() == 1) {
                respond("403 FORBIDDEN. OAUTH 2 TOKEN IS NOT VALID.", HttpStatusCode.Forbidden,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            } else {
                respond(CURRENT_USER_JSON, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        var refreshCalled = false
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { refreshCalled = true })
        val user = client.getCurrentUser()
        assertEquals(Username("yarnie"), user.username)
        assertTrue(refreshCalled)
        assertEquals(2, callCount.count)
    }

    @Test
    fun `on 403 with invalid OAuth token body when retry still fails throws SessionExpiredException`() = runTest {
        val engine = inlineMockEngine {
            respond("403 Forbidden. OAuth 2 token is not valid.", HttpStatusCode.Forbidden,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { /* refresh succeeds, but retry still fails */ })
        assertFailsWith<SessionExpiredException> {
            client.getCurrentUser()
        }
    }

    @Test
    fun `on 403 with invalid OAuth token body and no refresh callback throws SessionExpiredException`() = runTest {
        val engine = inlineMockEngine {
            respond("403 Forbidden. OAuth 2 token is not valid.", HttpStatusCode.Forbidden,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).getCurrentUser()
        }
    }

    @Test
    fun `on 401 when retry also returns 401 throws SessionExpiredException`() = runTest {
        val engine = inlineMockEngine { respond("", HttpStatusCode.Unauthorized, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { /* refresh succeeds, but retry still fails */ })
        assertFailsWith<SessionExpiredException> {
            client.getCurrentUser()
        }
    }

    @Test
    fun `on 401 when retry returns 403 throws ForbiddenException`() = runTest {
        val callCount = RequestCounter()
        val engine = inlineMockEngine {
            if (callCount.increment() == 1) respond("", HttpStatusCode.Unauthorized, headersOf())
            else respond("", HttpStatusCode.Forbidden, headersOf())
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { /* refresh succeeds, but retry is forbidden */ })
        assertFailsWith<ForbiddenException> {
            client.getCurrentUser()
        }
    }

    @Test
    fun `ForbiddenException message avoids status-code digits that UI matches as expiry`() = runTest {
        val engine = inlineMockEngine { respond("", HttpStatusCode.Forbidden, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        val e = assertFailsWith<ForbiddenException> { client.getCurrentUser() }
        val message = e.message ?: ""
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
        assertTrue(message.contains("/current_user.json"))
    }

    @Test
    fun `proactively refreshes when token expires within 60 seconds`() = runTest {
        val nearExpiry = Clock.System.now().toEpochMilliseconds() + 30_000L
        val storage = FakeFeedTokenStorage(
            initial = AuthToken("test-token", "test-refresh", nearExpiry, "sess=test")
        )
        val engine = inlineMockEngine {
            respond(CURRENT_USER_JSON, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        var refreshCalled = false
        val client = RavelryApiClient(httpClient, storage,
            refreshToken = { refreshCalled = true })
        client.getCurrentUser()
        assertTrue(refreshCalled)
    }

    @Test
    fun `concurrent 401s serialize behind one token refresh instead of one each`() = runTest {
        // Issue #258: with no lock, N concurrent requests that all 401 at once would each
        // race their own doRefresh() call. Every request 401s until the token has actually
        // been swapped to "refreshed-token" — an unserialized refresh would let each of the
        // 2 concurrent calls below run doRefresh() itself, since none of them would see the
        // others' in-flight refresh.
        val refreshCount = RequestCounter()
        val storage = FakeFeedTokenStorage()
        val first401Returned = CompletableDeferred<Unit>()
        val allowSecond401ToReturn = CompletableDeferred<Unit>()
        val engine = inlineMockEngine { request ->
            val authHeader = request.headers[HttpHeaders.Authorization]
            if (authHeader?.contains("refreshed-token") == true) {
                respond(CURRENT_USER_JSON, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            } else {
                if (first401Returned.complete(Unit)) {
                    respond("", HttpStatusCode.Unauthorized, headersOf())
                } else {
                    first401Returned.await()
                    allowSecond401ToReturn.await()
                    respond("", HttpStatusCode.Unauthorized, headersOf())
                }
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, storage, refreshToken = {
            refreshCount.increment()
            storage.save(AuthToken("refreshed-token", "test-refresh", Long.MAX_VALUE, "sess=test"))
            allowSecond401ToReturn.complete(Unit)
        })

        coroutineScope {
            List(2) { async { client.getCurrentUser() } }.awaitAll()
        }

        assertEquals(1, refreshCount.count)
    }

    @Test
    fun `concurrent 401s across two separate client instances still serialize behind one refresh`() = runTest {
        // Issue #258 follow-up: the foreground UI and a background sync (EventSyncWorker
        // on Android, NotificationSync on iOS) each construct their OWN RavelryApiClient against
        // the SAME underlying token storage — e.g. toggling event attendance in the
        // foreground UI deliberately spins up a concurrent background sync. A mutex scoped
        // to a single instance wouldn't stop two SEPARATE instances from racing their own
        // doRefresh() calls against each other; it has to be shared across every instance.
        val refreshCount = RequestCounter()
        val storage = FakeFeedTokenStorage()
        val first401Returned = CompletableDeferred<Unit>()
        val allowSecond401ToReturn = CompletableDeferred<Unit>()
        val engine = inlineMockEngine { request ->
            val authHeader = request.headers[HttpHeaders.Authorization]
            if (authHeader?.contains("refreshed-token") == true) {
                respond(CURRENT_USER_JSON, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            } else {
                if (first401Returned.complete(Unit)) {
                    respond("", HttpStatusCode.Unauthorized, headersOf())
                } else {
                    first401Returned.await()
                    allowSecond401ToReturn.await()
                    respond("", HttpStatusCode.Unauthorized, headersOf())
                }
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val refreshToken: suspend () -> Unit = {
            refreshCount.increment()
            storage.save(AuthToken("refreshed-token", "test-refresh", Long.MAX_VALUE, "sess=test"))
            allowSecond401ToReturn.complete(Unit)
        }
        val clientA = RavelryApiClient(httpClient, storage, refreshToken = refreshToken)
        val clientB = RavelryApiClient(httpClient, storage, refreshToken = refreshToken)

        coroutineScope {
            listOf(
                async { clientA.getCurrentUser() },
                async { clientB.getCurrentUser() },
            ).awaitAll()
        }

        assertEquals(1, refreshCount.count)
    }

    @Test
    fun `getGroupEvents scrapes the group page with the session cookie`() = runTest {
        var requestedUrl = ""
        var sentCookie: String? = null
        val engine = inlineMockEngine { request ->
            requestedUrl = request.url.toString()
            sentCookie = request.headers[HttpHeaders.Cookie]
            respond(GROUP_PAGE_EVENTS_HTML, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val events = client.getGroupEvents("example-fiber-circle-2")

        assertEquals("https://www.ravelry.com/groups/example-fiber-circle-2", requestedUrl)
        assertEquals("sess=test", sentCookie)
        assertEquals(2, events.size)
        assertEquals("sunday-circle-at-example-brewing-10", events[0].permalink)
        assertEquals(1, events[0].attendeeCount)
    }

    @Test
    fun `getGroupEvents returns empty list for a group without events`() = runTest {
        val client = routingApiClient { "<html><body>no box</body></html>" }
        assertEquals(emptyList(), client.getGroupEvents("quiet-group"))
    }

    @Test
    fun `getGroupEvents throws SessionExpiredException on 401`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Unauthorized)
        })
        assertFailsWith<SessionExpiredException> { client.getGroupEvents("quiet-group") }
    }

    @Test
    fun `getGroupEvents throws ForbiddenException on 403 rather than bouncing to login`() = runTest {
        // A 403 means the session is valid but the page is off-limits (permission), not
        // expiry — it must not surface as SessionExpiredException (issue #82).
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Forbidden)
        })
        val e = assertFailsWith<ForbiddenException> { client.getGroupEvents("members-only-group") }
        // FeedErrorState pattern-matches "401"/"403" in the message to detect expired
        // sessions — a message containing that digit would defeat this classification.
        val message = e.message ?: ""
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `getGroupEvents throws SessionExpiredException when redirected to the login page`() = runTest {
        // An expired session cookie doesn't 401 on www.ravelry.com — it 302s to the login
        // page, which Ktor follows to a 200. The client must not mistake that for a group
        // page with no events box.
        val client = htmlApiClient(inlineMockEngine { request ->
            if (request.url.encodedPath.startsWith("/groups/")) {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
            } else {
                respond("<html><body>please log in</body></html>", HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        })
        assertFailsWith<SessionExpiredException> { client.getGroupEvents("quiet-group") }
    }

    @Test
    fun `getGroupEvents throws on a server error response`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("oops", HttpStatusCode.InternalServerError)
        })
        assertFailsWith<IllegalStateException> { client.getGroupEvents("quiet-group") }
    }

    @Test
    fun `getEvent scrapes the event page with the session cookie`() = runTest {
        var requestedUrl = ""
        var sentCookie: String? = null
        val engine = inlineMockEngine { request ->
            requestedUrl = request.url.toString()
            sentCookie = request.headers[HttpHeaders.Cookie]
            respond(EVENT_PAGE_HTML_SNIPPET, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val detail = client.getEvent("wednesday-hh-at-example-taproom-39")

        assertEquals("https://www.ravelry.com/events/wednesday-hh-at-example-taproom-39", requestedUrl)
        assertEquals("sess=test", sentCookie)
        assertEquals("Wednesday HH at Example Taproom", detail?.title)
        assertEquals("Knitting/crochet group", detail?.eventType)
    }

    @Test
    fun `getEvent returns null for a non-event page`() = runTest {
        val client = routingApiClient { "<html><body>not an event</body></html>" }
        assertEquals(null, client.getEvent("deleted-event"))
    }

    @Test
    fun `getEvent throws SessionExpiredException on 401`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Unauthorized)
        })
        assertFailsWith<SessionExpiredException> { client.getEvent("some-event") }
    }

    @Test
    fun `getEvent throws ForbiddenException on 403 rather than bouncing to login`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Forbidden)
        })
        val e = assertFailsWith<ForbiddenException> { client.getEvent("restricted-event") }
        val message = e.message ?: ""
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `getEvent throws SessionExpiredException when redirected to the login page`() = runTest {
        // Same trap as getGroupEvents: an expired cookie 302s to the login page, which
        // Ktor follows to a 200 whose HTML simply has no .event__detail — without the
        // redirect check that would masquerade as "not an event" (null).
        val client = htmlApiClient(inlineMockEngine { request ->
            if (request.url.encodedPath.startsWith("/events/")) {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
            } else {
                respond("<html><body>please log in</body></html>", HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        })
        assertFailsWith<SessionExpiredException> { client.getEvent("deleted-event") }
    }

    @Test
    fun `setEventAttendance posts the csrf token as a form with the session cookie`() = runTest {
        var requestedUrl = ""
        var sentCookie: String? = null
        var sentBody = ""
        val engine = inlineMockEngine { request ->
            requestedUrl = request.url.toString()
            sentCookie = request.headers[HttpHeaders.Cookie]
            sentBody = (request.body as io.ktor.client.request.forms.FormDataContent)
                .formData.formUrlEncode()
            respond("R.popover.close();", HttpStatusCode.OK,
                headersOf("Content-Type", "text/javascript"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val ok = client.setEventAttendance("cozy-meetup", attending = true, csrfToken = "tok+en=")

        assertTrue(ok)
        assertEquals("https://www.ravelry.com/events/cozy-meetup/attend?attending=1", requestedUrl)
        assertEquals("sess=test", sentCookie)
        assertEquals("authenticity_token=tok%2Ben%3D", sentBody)
    }

    @Test
    fun `getEventAttendees scrapes the people page with the session cookie`() = runTest {
        var requestedUrl = ""
        var sentCookie: String? = null
        val engine = inlineMockEngine { request ->
            requestedUrl = request.url.toString()
            sentCookie = request.headers[HttpHeaders.Cookie]
            respond(
                """<div class="event__user_cards"><div class="user_card">
                   <div class="details"><a class="login" href="/people/knitwit">knitwit</a></div>
                   </div></div>""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()),
            )
        }
        val client = htmlApiClient(engine)

        val attendees = client.getEventAttendees("cozy-meetup")

        assertEquals("https://www.ravelry.com/events/cozy-meetup/people", requestedUrl)
        assertEquals("sess=test", sentCookie)
        assertEquals(listOf(Username("knitwit")), attendees.map { it.username })
    }

    @Test
    fun `getEventAttendees throws SessionExpiredException on 401`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Unauthorized)
        })
        assertFailsWith<SessionExpiredException> { client.getEventAttendees("cozy-meetup") }
    }

    @Test
    fun `getEventAttendees throws ForbiddenException on 403 rather than bouncing to login`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Forbidden)
        })
        val e = assertFailsWith<ForbiddenException> { client.getEventAttendees("private-event") }
        val message = e.message ?: ""
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `getSavedEvents scrapes the saved-events page with the session cookie`() = runTest {
        var requestedUrl = ""
        var sentCookie: String? = null
        val engine = inlineMockEngine { request ->
            requestedUrl = request.url.toString()
            sentCookie = request.headers[HttpHeaders.Cookie]
            respond(
                """<div class="event_list" id="event_list">
                   <div class="month">July 2026</div>
                   <div class="event"><div class="date"><div class="day">5th</div></div>
                   <div class="details"><a href="https://www.ravelry.com/events/cozy-meetup" class="title">Cozy Meetup</a></div>
                   </div></div>""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val saved = client.getSavedEvents()

        assertEquals("https://www.ravelry.com/events/saved", requestedUrl)
        assertEquals("sess=test", sentCookie)
        assertEquals(listOf("cozy-meetup"), saved.map { it.permalink })
    }

    @Test
    fun `getSavedEvents throws SessionExpiredException on 401`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Unauthorized)
        })
        assertFailsWith<SessionExpiredException> { client.getSavedEvents() }
    }

    @Test
    fun `getSavedEvents throws ForbiddenException on 403 rather than bouncing to login`() = runTest {
        val client = htmlApiClient(inlineMockEngine { _ ->
            respond("", HttpStatusCode.Forbidden)
        })
        val e = assertFailsWith<ForbiddenException> { client.getSavedEvents() }
        val message = e.message ?: ""
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `getSavedEvents rejects a redirect to another events page`() = runTest {
        // A session-limited redirect to /events/search renders similar markup that
        // would otherwise parse as a bogus RSVP list — the exact /events/saved
        // prefix must treat it as session expiry, not data.
        val client = htmlApiClient(inlineMockEngine { request ->
            if (request.url.encodedPath == "/events/saved") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/events/search"))
            } else {
                respond("<div class=\"event_list\"></div>", HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        })
        assertFailsWith<SessionExpiredException> { client.getSavedEvents() }
    }

    @Test
    fun `setEventAttendance false posts to unattend and reports rejection`() = runTest {
        var requestedUrl = ""
        val engine = inlineMockEngine { request ->
            requestedUrl = request.url.toString()
            respond("nope", HttpStatusCode.UnprocessableEntity,
                headersOf("Content-Type", "text/html"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val ok = client.setEventAttendance("cozy-meetup", attending = false, csrfToken = "t")

        assertEquals(false, ok)
        assertEquals("https://www.ravelry.com/events/cozy-meetup/unattend", requestedUrl)
    }

    @Test
    fun `setEventAttendance throws Forbidden on a 403 and SessionExpired on a 401`() = runTest {
        // Intended change (web transport unification): both used to read as a plain false.
        for ((status, expected) in listOf(
            HttpStatusCode.Forbidden to ForbiddenException::class,
            HttpStatusCode.Unauthorized to SessionExpiredException::class,
        )) {
            val httpClient = HttpClient(inlineMockEngine { respond("nope", status) })
            val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
            val e = assertFails { client.setEventAttendance("cozy-meetup", attending = true, csrfToken = "t") }
            assertEquals(expected, e::class)
        }
    }

    @Test
    fun `setEventAttendance throws SessionExpiredException when redirected to login`() = runTest {
        // Same expired-cookie shape as deletePost/membershipAction. Without the shared
        // isLoginRedirect check this read as a plain `false`, the caller's
        // SessionExpiredException branch was dead code, and the RSVP toggle silently
        // snapped back with no re-login prompt.
        val engine = inlineMockEngine {
            respond("", HttpStatusCode.Found,
                headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
        }
        assertFailsWith<SessionExpiredException> {
            htmlApiClient(engine).setEventAttendance("cozy-meetup", attending = true, csrfToken = "t")
        }
    }

    @Test
    fun `getStatesForCountry throws SessionExpiredException when redirected to login`() = runTest {
        // Without the check the login page's body fed parseStateOptions and rendered
        // as "this country has no states" mid-way through the create-event form.
        val engine = inlineMockEngine {
            respond("", HttpStatusCode.Found,
                headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
        }
        assertFailsWith<SessionExpiredException> {
            htmlApiClient(engine).getStatesForCountry(229L, "FORM_TOKEN")
        }
    }

    @Test
    fun `every web endpoint reads a 401 as session expiry`() = runTest {
        // One POST per endpoint, answered by request (GET = token page, POST = 401), so each
        // fails if its endpoint stopped going through postWebForm's status rules.
        val calls: Map<String, suspend RavelryApiClient.() -> Unit> = mapOf(
            "getStatesForCountry" to { getStatesForCountry(229L, "FORM_TOKEN") },
            "createEvent" to { createEvent(NEW_EVENT_FORM, inPersonEventInput()) },
            "membershipAction" to { joinGroup("cozy-group") },
            "deletePost" to { deletePost(555L) },
            "flagPost" to { flagPost(flagForm(), "spam", escalate = false) },
        )
        for ((name, call) in calls) {
            val engine = inlineMockEngine { request ->
                if (request.method.value == "POST") respond("", HttpStatusCode.Unauthorized)
                else respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
            val e = assertFails("$name must fail") { htmlApiClient(engine).call() }
            assertEquals(SessionExpiredException::class, e::class, name)
        }
    }

    @Test
    fun `setEventVenue reads a 401 as session expiry`() = runTest {
        // The venue POST is the second request of createEvent; the first (path /events)
        // succeeds and serves the venue form.
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath == "/events") {
                respond(EVENT_CREATE_RESPONSE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            } else {
                respond("", HttpStatusCode.Unauthorized)
            }
        }
        val e = assertFailsWith<EventVenueSessionExpiredException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
    }

    @Test
    fun `getStatesForCountry throws ForbiddenException on a 403`() = runTest {
        // Old contract: a 403 body fed parseStateOptions and read as an empty list.
        val engine = inlineMockEngine { respond("no", HttpStatusCode.Forbidden) }
        assertFailsWith<ForbiddenException> {
            htmlApiClient(engine).getStatesForCountry(229L, "FORM_TOKEN")
        }
    }

    @Test
    fun `a 401 on a token post drops the cached CSRF token`() = runTest {
        var tokenGets = 0
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                tokenGets++
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val client = htmlApiClient(engine)
        assertFailsWith<SessionExpiredException> { client.deletePost(555L) }
        assertFailsWith<SessionExpiredException> { client.deletePost(555L) }
        assertEquals(2, tokenGets)
    }

    @Test
    fun `getTopicDetail parses the read marker from last_read`() = runTest {
        // Issue #185: the detail's last_read drives the feed's unread count.
        val client = routingApiClient { topicDetailJson(100L, postsCount = 8, lastRead = 3) }
        val topic = client.getTopicDetail(TopicId(100L))
        assertEquals(8, topic.postsCount)
        assertEquals(3, topic.lastRead)
    }

    @Test
    fun `getTopicDetail defaults last_read to zero when the field is absent`() = runTest {
        val client = routingApiClient { """{"topic":{"id":100,"title":"T"}}""" }
        assertEquals(0, client.getTopicDetail(TopicId(100L)).lastRead)
    }

    @Test
    fun `markTopicRead posts last_read as a form field to the topic read endpoint`() = runTest {
        // Issue #185: viewing a topic advances Ravelry's own read marker so the website
        // and the feed's unread count agree. The marker rides in a form body, mirroring
        // postReply/voteOnPost, and the (empty) response is ignored.
        var capturedPath: String? = null
        var capturedMethod: String? = null
        var capturedBody: String? = null
        val engine = inlineMockEngine { request ->
            capturedPath = request.url.encodedPath
            capturedMethod = request.method.value
            capturedBody = (request.body as io.ktor.client.request.forms.FormDataContent)
                .formData["last_read"]
            respond("", HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).markTopicRead(TopicId(100L), 7)
        assertEquals("/topics/100/read.json", capturedPath)
        assertEquals("POST", capturedMethod)
        assertEquals("7", capturedBody)
    }

    @Test
    fun `postReply raises a cautious error when the response is not the created post`() = runTest {
        // A 200 with a non-JSON body (maintenance page, HTML error) must not be treated
        // as success, and the message must warn the reply may still have posted.
        val client = routingApiClient { path ->
            if (path.contains("/reply.json")) "<html>down for maintenance</html>" else postsJson(1L)
        }
        val failure = runCatching { client.postReply(TopicId(42L), "hello") }.exceptionOrNull()
        assertTrue(failure!!.message!!.contains("the reply may have posted"))
    }

    @Test
    fun `postReply raises a cautious error when valid JSON is missing the forum_post field`() = runTest {
        val client = routingApiClient { path -> if (path.contains("/reply.json")) "{}" else postsJson(1L) }
        val failure = runCatching { client.postReply(TopicId(42L), "hello") }.exceptionOrNull()
        assertTrue(failure!!.message!!.contains("the reply may have posted"))
    }

    @Test
    fun `postReply posts body to reply endpoint and returns created post`() = runTest {
        var capturedPath: String? = null
        var capturedMethod: String? = null
        var capturedBody: String? = null
        val engine = inlineMockEngine { request ->
            capturedPath = request.url.encodedPath
            capturedMethod = request.method.value
            capturedBody = (request.body as io.ktor.client.request.forms.FormDataContent)
                .formData["body"]
            respond(
                content = replyResponseJson(id = 99L, username = "yarnie"),
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val post = RavelryApiClient(httpClient, FakeFeedTokenStorage()).postReply(TopicId(42L), "My new reply")
        assertEquals("/topics/42/reply.json", capturedPath)
        assertEquals("POST", capturedMethod)
        assertEquals("My new reply", capturedBody)
        assertEquals(99L, post.id)
        assertEquals(Username("yarnie"), post.user?.username)
        assertEquals("<p>My new reply</p>", post.bodyHtml)
    }

    @Test
    fun `createTopic posts form fields to create endpoint and returns created topic`() = runTest {
        var capturedPath: String? = null
        var capturedMethod: String? = null
        var capturedForm: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            capturedPath = request.url.encodedPath
            capturedMethod = request.method.value
            capturedForm = (request.body as io.ktor.client.request.forms.FormDataContent).formData
            respond(
                content = topicCreateResponseJson(id = 7001L, title = "Show us your WIPs"),
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val topic = RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .createTopic(ForumId(123L), "Show us your WIPs", "Post a photo of what's on your needles!")
        assertEquals("/topics/create.json", capturedPath)
        assertEquals("POST", capturedMethod)
        assertEquals("123", capturedForm!!["forum_id"])
        assertEquals("Show us your WIPs", capturedForm!!["title"])
        assertEquals("Post a photo of what's on your needles!", capturedForm!!["body"])
        // No summary passed → the field is omitted entirely, not sent blank.
        assertEquals(null, capturedForm!!["summary"])
        assertEquals(TopicId(7001L), topic.id)
        assertEquals("Show us your WIPs", topic.title)
        assertEquals(Username("yarnie"), topic.createdByUser?.username)
    }

    @Test
    fun `createTopic sends the summary form field when one is provided`() = runTest {
        var capturedForm: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            capturedForm = (request.body as io.ktor.client.request.forms.FormDataContent).formData
            respond(
                content = topicCreateResponseJson(id = 7002L, title = "Show us your WIPs"),
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .createTopic(ForumId(123L), "Show us your WIPs", "Photos please!", "A weekly photo thread")
        assertEquals("A weekly photo thread", capturedForm!!["summary"])
    }

    @Test
    fun `createTopic omits a blank summary`() = runTest {
        var capturedForm: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            capturedForm = (request.body as io.ktor.client.request.forms.FormDataContent).formData
            respond(
                content = topicCreateResponseJson(id = 7003L, title = "Show us your WIPs"),
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .createTopic(ForumId(123L), "Show us your WIPs", "Photos please!", "   ")
        assertEquals(null, capturedForm!!["summary"])
    }

    @Test
    fun `createTopic raises a cautious error when the response is not the created topic`() = runTest {
        // A 200 with a non-JSON body (maintenance page, HTML error) must not be treated
        // as success, and the message must warn the topic may still have been created.
        val client = routingApiClient { path ->
            if (path.contains("/topics/create.json")) "<html>down for maintenance</html>" else postsJson(1L)
        }
        val failure = runCatching { client.createTopic(ForumId(123L), "title", "body") }.exceptionOrNull()
        assertTrue(failure!!.message!!.contains("the topic may have been created"))
    }

    @Test
    fun `createTopic raises a cautious error when valid JSON is missing the topic field`() = runTest {
        val client = routingApiClient { path -> if (path.contains("/topics/create.json")) "{}" else postsJson(1L) }
        val failure = runCatching { client.createTopic(ForumId(123L), "title", "body") }.exceptionOrNull()
        assertTrue(failure!!.message!!.contains("the topic may have been created"))
    }

    @Test
    fun `deletePost fetches csrf token then posts _method=delete override`() = runTest {
        data class Captured(val method: String, val path: String, val form: io.ktor.http.Parameters?)
        val requests = requestRecorder<Captured>()
        val engine = inlineMockEngine { request ->
            val form = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            requests += Captured(request.method.value, request.url.encodedPath, form)
            // The token page is the GET; the second request is the delete POST.
            val content = if (request.method.value == "POST") "ok" else TOKEN_PAGE_HTML
            respond(
                content = content,
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", "text/html"),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
        assertEquals(2, requests.size)
        assertEquals("GET", requests[0].method)
        assertEquals("POST", requests[1].method)
        assertEquals("/forum_posts/555", requests[1].path)
        assertEquals("delete", requests[1].form?.get("_method"))
        assertEquals("tok-abc123", requests[1].form?.get("authenticity_token"))
    }

    @Test
    fun `deletePost fails when no csrf token on page`() = runTest {
        val client = routingApiClient { "<html><body>no token here</body></html>" }
        val result = runCatching { client.deletePost(555L) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `deletePost fails on rejected delete`() = runTest {
        // Not a 403 — that's now classified as ForbiddenException (see the dedicated
        // test below). This covers the generic rejection branch: an unexpected non-2xx/
        // non-3xx status that isn't a permission denial either.
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond(content = "nope", status = HttpStatusCode.InternalServerError)
            } else {
                respond(
                    content = TOKEN_PAGE_HTML,
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", "text/html"),
                )
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val result = runCatching { RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `deletePost fails on an unexpected informational status`() = runTest {
        // The rejected-delete test above is >= 400 (fails the "in 300..399" upper bound);
        // this is < 300 and non-2xx (fails its lower bound) — a distinct path through
        // the success check even though both ultimately land in the same else branch.
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond(content = "", status = HttpStatusCode(100, "Continue"))
            } else {
                respond(
                    content = TOKEN_PAGE_HTML,
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", "text/html"),
                )
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val result = runCatching { RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `deletePost throws SessionExpiredException when the delete redirects to login`() = runTest {
        // Ktor doesn't follow redirects for POST: a 302 is how BOTH outcomes look.
        // A Location pointing at the login page means the session expired — treating
        // it as success would remove the post locally while it lives on at Ravelry.
        // Bare "/login", not "/account/login" — that's a separate case (below), and the
        // two must not collapse into testing only one of startsWith("/login")'s two sides.
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
        }
    }

    @Test
    fun `deletePost throws SessionExpiredException when the redirect is account slash login`() = runTest {
        // Regression: the original version of this test used this exact Location but
        // asserted it exercised startsWith("/login") — it actually only ever exercised
        // startsWith("/account"), since "/account/login" starts with "/account", not
        // "/login". Kept as its own case so both real-world redirect shapes stay covered.
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
        }
    }

    @Test
    fun `deletePost throws SessionExpiredException when the redirect names account but not login`() = runTest {
        // Covers the other half of the shared isLoginRedirect helper's
        // startsWith("/login") || startsWith("/account") check — Ravelry's own
        // account-locked/logged-out redirects don't all say "login".
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
        }
    }

    @Test
    fun `joinGroup fetches the csrf token then PUT-overrides to the group join endpoint`() = runTest {
        data class Captured(val method: String, val path: String, val form: io.ktor.http.Parameters?)
        val requests = requestRecorder<Captured>()
        val engine = inlineMockEngine { request ->
            val form = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            requests += Captured(request.method.value, request.url.encodedPath, form)
            // The token page is the GET; the join is the POST (Prototype tunnels PUT as POST).
            val content = if (request.method.value == "POST") "ok" else TOKEN_PAGE_HTML
            respond(content, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).joinGroup("fibersocial-app-support")
        assertEquals(2, requests.size)
        assertEquals("GET", requests[0].method)
        assertEquals("POST", requests[1].method)
        assertEquals("/groups/fibersocial-app-support/join", requests[1].path)
        assertEquals("put", requests[1].form?.get("_method"))
        assertEquals("tok-abc123", requests[1].form?.get("authenticity_token"))
    }

    @Test
    fun `leaveGroup fetches the csrf token then PUT-overrides to the group leave endpoint`() = runTest {
        // Issue #231: same web form as joinGroup but posted to /leave (per the group page's
        // "Leave group" control), not /join.
        data class Captured(val method: String, val path: String, val form: io.ktor.http.Parameters?)
        val requests = requestRecorder<Captured>()
        val engine = inlineMockEngine { request ->
            val form = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            requests += Captured(request.method.value, request.url.encodedPath, form)
            val content = if (request.method.value == "POST") "ok" else TOKEN_PAGE_HTML
            respond(content, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).leaveGroup("example-spinners-group")
        assertEquals(2, requests.size)
        assertEquals("GET", requests[0].method)
        assertEquals("POST", requests[1].method)
        assertEquals("/groups/example-spinners-group/leave", requests[1].path)
        assertEquals("put", requests[1].form?.get("_method"))
        assertEquals("tok-abc123", requests[1].form?.get("authenticity_token"))
    }

    @Test
    fun `leaveGroup throws ForbiddenException on 403`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Forbidden)
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<ForbiddenException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).leaveGroup("some-group")
        }
    }

    @Test
    fun `joinGroup throws ForbiddenException on 403`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Forbidden)
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<ForbiddenException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).joinGroup("some-group")
        }
    }

    @Test
    fun `joinGroup throws SessionExpiredException when the join redirects to login`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).joinGroup("some-group")
        }
    }

    @Test
    fun `joinGroup throws SessionExpiredException when redirected straight to the login path`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).joinGroup("some-group")
        }
    }

    @Test
    fun `joinGroup succeeds on a non-login redirect such as permalink canonicalization`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/groups/fibersocial-app-support"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        // Must not throw.
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).joinGroup("app-support")
    }

    @Test
    fun `joinGroup throws on an unexpected rejection status`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.InternalServerError)
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<IllegalStateException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).joinGroup("some-group")
        }
    }

    @Test
    fun `deletePost succeeds when the redirect is to a group whose slug merely contains account or login`() = runTest {
        // Regression: a raw location.contains("/login")/contains("/account") substring
        // check would misfire on a real, successful-delete redirect whose path merely
        // starts with a group named "login-fanatics" — a false session-expiry that
        // would leave the (actually-deleted) post shown locally as still present.
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/groups/login-fanatics/discuss/1234"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        // Must not throw.
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
    }

    @Test
    fun `deletePost throws ForbiddenException on a 403 matching editPost's classification`() = runTest {
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("nope", HttpStatusCode.Forbidden)
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<com.myhobbyislearning.fibersocial.auth.ForbiddenException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
        }
    }

    @Test
    fun `deletePost succeeds when the delete redirects back to the topic`() = runTest {
        // The "ok" 200 in the fetch/post test above isn't actually what Ravelry sends on a
        // real successful delete — per this method's own comment, Ktor doesn't follow
        // redirects for POST, so a genuine success also surfaces as a 3xx. This covers
        // that half of `response.status.isSuccess() || response.status.value in 300..399`,
        // distinct from a login/account redirect (session expiry) or a 2xx body.
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("", HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/discuss/some-group/1234"))
            } else {
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        // Must not throw.
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
    }

    @Test
    fun `deletePost reuses the cached csrf token across deletes`() = runTest {
        val tokenPageFetches = RequestCounter()
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                respond("ok", HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            } else {
                tokenPageFetches.increment()
                respond(TOKEN_PAGE_HTML, HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        client.deletePost(1L)
        client.deletePost(2L)
        // The token is session-stable; the homepage must not be re-downloaded per delete.
        assertEquals(1, tokenPageFetches.count)
    }

    @Test
    fun `csrf token extraction tolerates attribute order and the id-only form`() = runTest {
        // Real Ravelry pages put content before id/name; extraction must not depend
        // on attribute order (the old regex did).
        val html = """<html><head>
            <meta content="tok-xyz" id="authenticity-token" name="authenticity-token">
            </head><body></body></html>"""
        var sentToken: String? = null
        val engine = inlineMockEngine { request ->
            if (request.method.value == "POST") {
                sentToken = (request.body as io.ktor.client.request.forms.FormDataContent)
                    .formData["authenticity_token"]
                respond("ok", HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            } else {
                respond(html, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).deletePost(555L)
        assertEquals("tok-xyz", sentToken)
    }

    // --- getFlagPostForm / flagPost (issue #409 — report a post; issue #467 — the
    // form URL/field names are Ravelry's own, not this app's guesses) ---

    /** The shape `/forum_posts/{id}/prepare_flag` injects: a form that names its own action and fields. */
    private val flagFormHtml = """
        <form id="new_flag" action="/flaggings" method="post">
        <input name="authenticity_token" type="hidden" value="tok-flag">
        <input name="flag[flaggable_type]" type="hidden" value="ForumPost">
        <input name="flag[flaggable_id]" type="hidden" value="555">
        <select name="flag[code]">
        <option value="">Choose a reason</option>
        <option value="off_topic">Off topic</option>
        <option value="spam">Spam</option>
        </select>
        <textarea name="flag[comment]"></textarea>
        <input type="checkbox" name="flag[escalate]" value="1">
        </form>
    """.trimIndent()

    private fun flagForm(
        submitUrl: String = "https://www.ravelry.com/flaggings",
        fields: Map<String, String> = mapOf(
            "authenticity_token" to "tok-flag",
            "flag[flaggable_id]" to "555",
        ),
        commentFieldName: String? = null,
        escalateField: FlagEscalateField? = null,
    ) = FlagPostForm(
        postId = 555L,
        submitUrl = submitUrl,
        fields = fields,
        reasonFieldName = "flag[code]",
        reasons = listOf(FlagReason("spam", "Spam")),
        commentFieldName = commentFieldName,
        escalateField = escalateField,
    )

    @Test
    fun `getFlagPostForm fetches prepare_flag and takes the form's own action and field names`() = runTest {
        // Issue #467: the shipped version requested /forum_posts/{id}/flag — not a route
        // — so every report died on a 404. prepare_flag is what Ravelry's own report link
        // calls (R.forums.prepareFlag in its JS bundle).
        var requestedPath: String? = null
        val client = routingApiClientCapturing(onRequest = { requestedPath = it.encodedPath }) { flagFormHtml }

        val form = client.getFlagPostForm(555L)

        assertEquals("/forum_posts/555/prepare_flag", requestedPath)
        assertEquals(555L, form.postId)
        assertEquals("https://www.ravelry.com/flaggings", form.submitUrl)
        assertEquals("tok-flag", form.authenticityToken)
        assertEquals("555", form.fields["flag[flaggable_id]"])
        assertEquals("flag[code]", form.reasonFieldName)
        assertEquals(listOf("off_topic", "spam"), form.reasons.map { it.id })
        assertEquals("flag[comment]", form.commentFieldName)
        assertTrue(form.supportsEscalate)
    }

    @Test
    fun `getFlagPostForm resolves a document-relative action against the prepare_flag page`() = runTest {
        // Issue #471: a bare "flag" action used to resolve to /flag from the site root.
        val html = flagFormHtml.replace("action=\"/flaggings\"", "action=\"flag\"")
        val client = routingApiClient { html }

        assertEquals(
            "https://www.ravelry.com/forum_posts/555/flag",
            client.getFlagPostForm(555L).submitUrl,
        )
    }

    @Test
    fun `getFlagPostForm rejects a form whose action points at a foreign host`() = runTest {
        val html = flagFormHtml.replace("action=\"/flaggings\"", "action=\"https://evil.example/flaggings\"")
        val client = routingApiClient { html }

        assertFailsWith<UnexpectedResponseException> { client.getFlagPostForm(555L) }
    }

    @Test
    fun `getFlagPostForm requests prepare_flag as an XHR`() = runTest {
        // The route renders its form for Prototype.js's Ajax.Request (Rails request.xhr?
        // gating), so the headers are part of the protocol, not decoration.
        var headers: Headers? = null
        val engine = inlineMockEngine { request ->
            headers = request.headers
            respond(flagFormHtml, HttpStatusCode.OK, headersOf("Content-Type", "text/javascript"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).getFlagPostForm(555L)
        assertEquals("XMLHttpRequest", headers?.get("X-Requested-With"))
        assertTrue(headers?.get(HttpHeaders.Accept)?.startsWith("text/javascript") == true)
    }

    @Test
    fun `getFlagPostForm unescapes the JavaScript payload the route actually returns`() = runTest {
        // Ravelry answers Ajax.Request with RJS — the markup arrives as a JS string
        // literal: angle brackets as \u003C / \u003E escapes, quotes as \", slashes as \/,
        // exactly like the states lookup. It does not parse as HTML until it is unescaped
        // (Kotlin raw strings keep those sequences literal, which is the point here).
        val rjs = """Element.update("prepare_flag_contents", """ +
            """"\u003Cform action=\"/flaggings\" method=\"post\"\u003E""" +
            """\u003Cinput type=\"hidden\" name=\"authenticity_token\" value=\"tok-rjs\"\u003E""" +
            """\u003Cinput type=\"radio\" name=\"flag[code]\" value=\"spam\" id=\"r_spam\"\u003E""" +
            """\u003Clabel for=\"r_spam\"\u003ESpam\u003C\/label\u003E""" +
            """\u003C\/form\u003E");"""

        val client = routingApiClient { rjs }

        val form = client.getFlagPostForm(555L)

        assertEquals("https://www.ravelry.com/flaggings", form.submitUrl)
        assertEquals("tok-rjs", form.authenticityToken)
        assertEquals(listOf(FlagReason("spam", "Spam")), form.reasons)
    }

    @Test
    fun `getFlagPostForm falls back to the page authenticity token when the form carries none`() = runTest {
        val tokenlessForm = """
            <form action="/flaggings" method="post">
            <select name="flag[code]"><option value="spam">Spam</option></select>
            </form>
        """.trimIndent()
        val client = routingApiClient { path ->
            if (path.contains("prepare_flag")) tokenlessForm else TOKEN_PAGE_HTML
        }
        assertEquals("tok-abc123", client.getFlagPostForm(555L).authenticityToken)
    }

    @Test
    fun `getFlagPostForm fails loudly when the page lacks the flag form`() = runTest {
        val client = routingApiClient { "<html><body>not the form</body></html>" }
        assertFailsWith<IllegalStateException> { client.getFlagPostForm(555L) }
    }

    @Test
    fun `getFlagPostForm throws ForbiddenException on 403`() = runTest {
        val engine = inlineMockEngine { respond("nope", HttpStatusCode.Forbidden) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<ForbiddenException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).getFlagPostForm(555L)
        }
    }

    @Test
    fun `getFlagPostForm throws SessionExpiredException when redirected off the forum_posts path`() = runTest {
        // Same shape as getGroupEvents' equivalent test: an expired session cookie
        // doesn't 401 on www.ravelry.com — it 302s to the login page, which Ktor follows
        // to a 200. The client must not mistake that landing page for the flag form.
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.startsWith("/forum_posts/")) {
                respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"),
                )
            } else {
                respond("<html><body>please log in</body></html>", HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        assertFailsWith<SessionExpiredException> {
            RavelryApiClient(httpClient, FakeFeedTokenStorage()).getFlagPostForm(555L)
        }
    }

    @Test
    fun `flagPost replays the fetched form — its own URL and hidden fields and control names`() = runTest {
        data class Captured(val method: String, val path: String, val form: io.ktor.http.Parameters?)
        var captured: Captured? = null
        val engine = inlineMockEngine { request ->
            val form = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            captured = Captured(request.method.value, request.url.encodedPath, form)
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/discuss/some-group/1234"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        val form = flagForm(escalateField = FlagEscalateField("flag[escalate]", "1"))

        val result = client.flagPost(form, reasonId = "spam", escalate = false)

        assertEquals(FlagPostResult.Success, result)
        assertEquals("POST", captured?.method)
        assertEquals("/flaggings", captured?.path)
        assertEquals("tok-flag", captured?.form?.get("authenticity_token"))
        assertEquals("555", captured?.form?.get("flag[flaggable_id]"))
        assertEquals("spam", captured?.form?.get("flag[code]"))
        assertNull(captured?.form?.get("flag[escalate]"))
    }

    @Test
    fun `flagPost includes the form's escalate field only when escalating`() = runTest {
        var capturedForm: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            capturedForm = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/discuss/some-group/1234"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        val form = flagForm(escalateField = FlagEscalateField("flag[escalate]", "yes"))

        client.flagPost(form, reasonId = "spam", escalate = true)

        assertEquals("yes", capturedForm?.get("flag[escalate]"))
    }

    @Test
    fun `flagPost sends the comment only when the form has a comment field`() = runTest {
        var capturedForm: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            capturedForm = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/discuss/some-group/1234"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        client.flagPost(flagForm(commentFieldName = "flag[comment]"), "spam", false, "they doxxed someone")
        assertEquals("they doxxed someone", capturedForm?.get("flag[comment]"))

        client.flagPost(flagForm(), "spam", false, "ignored — this form has no comment box")
        assertNull(capturedForm?.get("flag[comment]"))
    }

    @Test
    fun `flagPost submits a radio-shaped escalate field's off-value rather than omitting it`() = runTest {
        // A browser always sends one side of a radio pair. Omitting the field — right for
        // an unchecked checkbox — would post a shape no browser produces, which Rails can
        // read as nil and reject, failing a report the user filled in correctly.
        var capturedForm: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            capturedForm = (request.body as? io.ktor.client.request.forms.FormDataContent)?.formData
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/discuss/some-group/1234"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        val radioPair = flagForm(escalateField = FlagEscalateField("flag[escalate]", "1", offValue = "0"))

        client.flagPost(radioPair, "spam", escalate = false)
        assertEquals("0", capturedForm?.get("flag[escalate]"))

        client.flagPost(radioPair, "spam", escalate = true)
        assertEquals("1", capturedForm?.get("flag[escalate]"))

        // A checkbox still disappears when unchecked, exactly as a browser leaves it out.
        client.flagPost(flagForm(escalateField = FlagEscalateField("flag[escalate]", "1")), "spam", false)
        assertNull(capturedForm?.get("flag[escalate]"))
    }

    @Test
    fun `flagPost succeeds on a 2xx response`() = runTest {
        val engine = inlineMockEngine { respond("ok", HttpStatusCode.OK, headersOf("Content-Type", "text/html")) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        assertEquals(FlagPostResult.Success, client.flagPost(flagForm(), "spam", false))
    }

    @Test
    fun `flagPost treats a 200 that re-renders the error banner as a rejection`() = runTest {
        // The XHR shape doesn't have to fail with a 4xx: Rails re-renders the form with
        // its banner at 200, which would otherwise read as "reported!" to the user.
        val engine = inlineMockEngine {
            respond(
                """Element.update("flagger", "<ul class=\"brief_error_messages\">""" +
                    """<li>Reason is required</li></ul>");""",
                HttpStatusCode.OK,
                headersOf("Content-Type", "text/javascript"),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        val result = client.flagPost(flagForm(), "spam", false)
        assertEquals(listOf("Reason is required"), (result as FlagPostResult.ValidationFailed).errors)
    }

    @Test
    fun `flagPost throws SessionExpiredException when the post redirects to login`() = runTest {
        val engine = inlineMockEngine {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        assertFailsWith<SessionExpiredException> { client.flagPost(flagForm(), "spam", false) }
    }

    @Test
    fun `flagPost throws SessionExpiredException when the redirect is account slash login`() = runTest {
        // Mirrors deletePost's equivalent test: this and the plain "/login" case above
        // are the two sides of the shared isLoginRedirect helper. Per-site tests are
        // kept (rather than testing the helper once) so each call site's WIRING of the
        // helper stays covered — that's what can regress now, not the check itself.
        val engine = inlineMockEngine {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        assertFailsWith<SessionExpiredException> { client.flagPost(flagForm(), "spam", false) }
    }

    @Test
    fun `flagPost throws ForbiddenException on 403`() = runTest {
        val engine = inlineMockEngine { respond("nope", HttpStatusCode.Forbidden) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())
        assertFailsWith<ForbiddenException> { client.flagPost(flagForm(), "spam", false) }
    }

    @Test
    fun `flagPost returns ValidationFailed with Ravelry's own error messages on rejection`() = runTest {
        val engine = inlineMockEngine {
            respond(
                """<ul class="brief_error_messages"><li>Reason is required</li></ul>""",
                HttpStatusCode.UnprocessableEntity,
                headersOf("Content-Type", "text/html"),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val result = client.flagPost(flagForm(), "spam", false)

        assertTrue(result is FlagPostResult.ValidationFailed)
        assertEquals(listOf("Reason is required"), (result as FlagPostResult.ValidationFailed).errors)
    }

    @Test
    fun `flagPost falls back to a generic message when rejected without an error banner`() = runTest {
        val engine = inlineMockEngine { respond("", HttpStatusCode.InternalServerError) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val result = client.flagPost(flagForm(), "spam", false)

        assertTrue(result is FlagPostResult.ValidationFailed)
        assertTrue((result as FlagPostResult.ValidationFailed).errors.single().contains("500"))
    }

    @Test
    fun `editPost posts body to forum_posts endpoint and returns updated post`() = runTest {
        var capturedPath: String? = null
        var capturedMethod: String? = null
        var capturedBody: String? = null
        val engine = inlineMockEngine { request ->
            capturedPath = request.url.encodedPath
            capturedMethod = request.method.value
            capturedBody = (request.body as io.ktor.client.request.forms.FormDataContent)
                .formData["body"]
            respond(
                content = forumPostJson(id = 7L, body = "edited body", bodyHtml = "<p>edited body</p>"),
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val post = RavelryApiClient(httpClient, FakeFeedTokenStorage()).editPost(7L, "edited body")
        assertEquals("/forum_posts/7.json", capturedPath)
        assertEquals("POST", capturedMethod)
        assertEquals("edited body", capturedBody)
        assertEquals("edited body", post.body)
        assertEquals("<p>edited body</p>", post.bodyHtml)
    }

    @Test
    fun `editPost raises a cautious error when the response is not the updated post`() = runTest {
        // Same reasoning as postReply/createTopic: a 200 with a non-JSON body must not be
        // treated as success, and the message must warn the edit may still have applied.
        val client = routingApiClient { "<html>down for maintenance</html>" }
        val failure = runCatching { client.editPost(7L, "edited body") }.exceptionOrNull()
        assertTrue(failure!!.message!!.contains("the edit may have applied"))
    }

    @Test
    fun `editPost raises a cautious error when valid JSON is missing the forum_post field`() = runTest {
        val client = routingApiClient { "{}" }
        val failure = runCatching { client.editPost(7L, "edited body") }.exceptionOrNull()
        assertTrue(failure!!.message!!.contains("the edit may have applied"))
    }

    @Test
    fun `postReply parses a null editable field as unknown rather than a failure`() = runTest {
        // Ravelry returns "editable": null on a freshly created reply. Post.editable is
        // nullable so this parses to null ("unknown"), which the edit UI treats optimistically
        // as editable — see Post.editable / issue #82.
        val client = routingApiClient {
            """{"forum_post":{"id":5,"body_html":"<p>hi</p>","body":"hi","editable":null,"user":{"username":"me"}}}"""
        }
        val post = client.postReply(TopicId(42L), "hi")
        assertEquals(5L, post.id)
        assertEquals(null, post.editable)
    }

    /**
     * MockEngine wired for the three-request upload flow. Captures each request so the
     * tests can assert on auth headers and bodies per endpoint.
     */
    private fun uploadApiClient(
        uploadsJson: String = """{"uploads":{"file0":{"image_id":16}}}""",
        tokenStatus: HttpStatusCode = HttpStatusCode.OK,
        tokenBody: String = """{"upload_token":"tok-abc"}""",
        uploadStatus: HttpStatusCode = HttpStatusCode.OK,
        attachmentStatus: HttpStatusCode = HttpStatusCode.OK,
        attachmentBody: String = """{"image_path":"/attached/yarnie/16.jpg"}""",
        capture: RequestMap<String, HttpRequestData> = requestMap(),
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            capture[request.url.encodedPath] = request
            when (request.url.encodedPath) {
                "/upload/request_token.json" -> respond(
                    tokenBody, tokenStatus,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                "/upload/image.json" -> respond(
                    uploadsJson, uploadStatus,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                "/extras/create_attachment.json" -> respond(
                    attachmentBody, attachmentStatus,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage())
    }

    @Test
    fun `uploadForumImage chains token then multipart upload then attachment`() = runTest {
        val capture = requestMap<String, HttpRequestData>()
        val client = uploadApiClient(capture = capture)
        val imagePath = client.uploadForumImage("photo.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        assertEquals("/attached/yarnie/16.jpg", imagePath)

        val multipart = capture.getValue("/upload/image.json").body.toByteArray().decodeToString()
        assertTrue("tok-abc" in multipart, "upload_token missing from multipart body")
        assertTrue("name=file0" in multipart || "name=\"file0\"" in multipart, "file0 part missing")
        assertTrue("filename=\"photo.jpg\"" in multipart, "filename missing")

        val attachmentBody = capture.getValue("/extras/create_attachment.json").body.toByteArray().decodeToString()
        assertEquals("image_id=16", attachmentBody)
    }

    @Test
    fun `uploadForumImage authenticates token and attachment requests but not the upload itself`() = runTest {
        val capture = requestMap<String, HttpRequestData>()
        uploadApiClient(capture = capture).uploadForumImage("p.png", "image/png", byteArrayOf(1))
        assertEquals(
            "Bearer test-token",
            capture.getValue("/upload/request_token.json").headers[HttpHeaders.Authorization],
        )
        assertEquals(
            "Bearer test-token",
            capture.getValue("/extras/create_attachment.json").headers[HttpHeaders.Authorization],
        )
        // Docs: upload/image is NOT an authenticated method — the one-time token authorizes it.
        assertEquals(null, capture.getValue("/upload/image.json").headers[HttpHeaders.Authorization])
    }

    @Test
    fun `uploadForumImage accepts the docs example array-shaped uploads response`() = runTest {
        val client = uploadApiClient(uploadsJson = """{"uploads":[{"file0":{"image_id":16}}]}""")
        assertEquals("/attached/yarnie/16.jpg", client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1)))
    }

    @Test
    fun `uploadForumImage fails loudly when the upload response has no image_id`() = runTest {
        val client = uploadApiClient(uploadsJson = """{"uploads":{}}""")
        assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
    }

    @Test
    fun `uploadForumImage surfaces a 403 on create_attachment as ForbiddenException`() = runTest {
        val client = uploadApiClient(attachmentStatus = HttpStatusCode.Forbidden)
        assertFailsWith<ForbiddenException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
    }

    @Test
    fun `uploadForumImage strips quotes from the multipart filename`() = runTest {
        val capture = requestMap<String, HttpRequestData>()
        uploadApiClient(capture = capture).uploadForumImage("""my "best" photo.jpg""", "image/jpeg", byteArrayOf(1))
        val multipart = capture.getValue("/upload/image.json").body.toByteArray().decodeToString()
        assertTrue("filename=\"my best photo.jpg\"" in multipart, "quotes not stripped: $multipart")
    }

    @Test
    fun `uploadForumImage strips control characters and backslashes from the filename`() = runTest {
        // A hostile provider's DISPLAY_NAME with CR/LF would make Ktor's header
        // validation throw before any request is made; backslashes would escape the
        // quoted header parameter.
        val capture = requestMap<String, HttpRequestData>()
        uploadApiClient(capture = capture).uploadForumImage("bad\r\nname\\photo.jpg", "image/jpeg", byteArrayOf(1))
        val multipart = capture.getValue("/upload/image.json").body.toByteArray().decodeToString()
        assertTrue("filename=\"badnamephoto.jpg\"" in multipart, "control chars not stripped: $multipart")
    }

    @Test
    fun `uploadForumImage does not report a request_token 403 as ForbiddenException`() = runTest {
        // Only create_attachment's 403 means "no Extras subscription"; a 403 on the
        // token request must not be mapped to the Extras upsell message by callers.
        val client = uploadApiClient(tokenStatus = HttpStatusCode.Forbidden)
        val e = assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
        assertTrue("upload token" in e.message.orEmpty(), "unexpected message: ${e.message}")
    }

    @Test
    fun `uploadForumImage throws HttpException when create_attachment answers 500`() = runTest {
        // A non-2xx status is a typed HttpException before any decode, so no raw
        // SerializationException text reaches the UI.
        val client = uploadApiClient(
            attachmentStatus = HttpStatusCode.InternalServerError,
            attachmentBody = "<html>Server Error</html>",
        )
        val e = assertFailsWith<com.myhobbyislearning.fibersocial.auth.HttpException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
        assertTrue("Ravelry" in e.message.orEmpty(), "unexpected message: ${e.message}")
    }

    @Test
    fun `uploadForumImage turns a garbage 2xx create_attachment body into a readable error`() = runTest {
        // Fails if the getOrElse around the decode is removed: the raw SerializationException
        // text would reach the composer instead.
        val client = uploadApiClient(attachmentBody = "<html>Not JSON</html>")
        val e = assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
        assertEquals("Unexpected Ravelry response creating the attachment.", e.message)
    }

    @Test
    fun `uploadForumImage turns a garbage 2xx upload_token body into a readable error`() = runTest {
        // Fails if the upload_token decode guard is removed.
        val client = uploadApiClient(tokenBody = "<html>Not JSON</html>")
        val e = assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
        assertEquals("Unexpected Ravelry response requesting an upload token.", e.message)
    }

    @Test
    fun `uploadForumImage fails loudly when the upload POST is rejected`() = runTest {
        val client = uploadApiClient(uploadStatus = HttpStatusCode.PayloadTooLarge)
        val e = assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
        assertTrue("413" in (e.message ?: ""), "expected status in message: ${e.message}")
    }

    @Test
    fun `uploadForumImage fails loudly on a malformed upload response`() = runTest {
        val client = uploadApiClient(uploadsJson = "not json at all")
        assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
    }

    @Test
    fun `uploadForumImage fails loudly when uploads is neither object nor array`() = runTest {
        val client = uploadApiClient(uploadsJson = """{"uploads":"nope"}""")
        assertFailsWith<IllegalStateException> {
            client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1))
        }
    }

    @Test
    fun `getProjects hits the list endpoint sorted newest-first and parses summaries`() = runTest {
        var captured: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { captured = it }) {
            """{"projects":[
                {"id":1,"name":"Autumn Socks","permalink":"autumn-socks",
                 "first_photo":{"id":901,"square_url":"https://img.example/sq.jpg"},"photos_count":2}
            ]}"""
        }
        val projects = client.getProjects(Username("yarnie"))
        assertEquals("/projects/yarnie/list.json", captured?.encodedPath)
        // "created_" (trailing underscore) is Ravelry's descending sort — newest first.
        // Plain "created" would return oldest first, burying recent projects.
        assertEquals("created_", captured?.parameters?.get("sort"))
        assertEquals(1, projects.size)
        assertEquals("Autumn Socks", projects[0].name)
        assertEquals("https://img.example/sq.jpg", projects[0].firstPhoto?.squareUrl)
        assertEquals(2, projects[0].photosCount)
    }

    @Test
    fun `getProjects defaults to empty when the response omits the projects field`() = runTest {
        val client = routingApiClient { "{}" }
        assertEquals(emptyList(), client.getProjects(Username("yarnie")))
    }

    @Test
    fun `getProjectPhotos returns the project detail's photos`() = runTest {
        var captured: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { captured = it }) {
            """{"project":{"id":7,"name":"Autumn Socks","photos":[
                {"id":901,"medium_url":"https://img.example/m1.jpg"},
                {"id":902,"medium_url":"https://img.example/m2.jpg"}
            ]}}"""
        }
        val photos = client.getProjectPhotos(Username("yarnie"), 7L)
        assertEquals("/projects/yarnie/7.json", captured?.encodedPath)
        assertEquals(listOf(901L, 902L), photos.map { it.id })
    }

    @Test
    fun `getProjectDetail hits the detail endpoint by permalink and parses the fields`() = runTest {
        var captured: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { captured = it }) {
            """{"project":{"id":7,"name":"Autumn Socks","permalink":"autumn-socks",
                "pattern_name":"Vanilla Socks","status_name":"In progress","progress":60,
                "craft_name":"Knitting","started":"2026/06/01","made_for":"Mom","size":"M",
                "notes":"So *cozy*","notes_html":"<p>So <em>cozy</em></p>","tag_names":["socks","gift"],
                "photos":[{"id":901,"medium_url":"https://img.example/m1.jpg"}]}}"""
        }
        val project = client.getProjectDetail(Username("yarnie"), "autumn-socks")
        assertEquals("/projects/yarnie/autumn-socks.json", captured?.encodedPath)
        assertEquals("Autumn Socks", project.name)
        assertEquals("Vanilla Socks", project.patternName)
        assertEquals("In progress", project.statusName)
        assertEquals(60, project.progress)
        assertEquals("Knitting", project.craftName)
        assertEquals("Mom", project.madeFor)
        assertEquals("So *cozy*", project.notes)
        assertEquals(listOf("socks", "gift"), project.tagNames)
        assertEquals(listOf(901L), project.photos.map { it.id })
    }

    @Test
    fun `getProjectDetail fails loudly when the response is missing the project`() = runTest {
        val client = routingApiClient { "{}" }
        assertFailsWith<Exception> { client.getProjectDetail(Username("yarnie"), "autumn-socks") }
    }

    @Test
    fun `getProjectDetail parses the full field set`() = runTest {
        val client = routingApiClient {
            """{"project":{"id":7,"name":"Autumn Socks","permalink":"autumn-socks",
                "pattern_name":"Vanilla Socks","pattern_id":42,"status_name":"In progress",
                "craft_name":"Knitting","progress":60,"started":"2026/06/01","completed":"2026/06/20",
                "made_for":"Mom","size":"M","notes":"So *cozy*","notes_html":"<p>So <em>cozy</em></p>",
                "tag_names":["socks","gift"],
                "photos":[{"id":901,"medium_url":"https://img.example/m1.jpg"}]}}"""
        }
        val p = client.getProjectDetail(Username("yarnie"), "autumn-socks")
        assertEquals(42L, p.patternId)
        assertEquals("In progress", p.statusName)
        assertEquals(60, p.progress)
        assertEquals("2026/06/01", p.started)
        assertEquals("2026/06/20", p.completed)
        assertEquals("Mom", p.madeFor)
        assertEquals("M", p.size)
        assertEquals(listOf("socks", "gift"), p.tagNames)
        assertEquals("So *cozy*", p.notes)
        assertEquals(listOf(901L), p.photos.map { it.id })
    }

    @Test
    fun `getProjectComments hits the comments endpoint and parses users`() = runTest {
        var captured: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { captured = it }) {
            """{"comments":[
                {"id":1,"comment_html":"<p>lovely</p>","created_at":"2026-01-01T00:00:00Z",
                 "user":{"username":"fan","small_photo_url":"https://img/f.jpg"}},
                {"id":2,"comment_html":"<p>thanks</p>"}
            ]}"""
        }
        val comments = client.getProjectComments(Username("yarnie"), 7L)
        assertEquals("/projects/yarnie/7/comments.json", captured?.encodedPath)
        // Ask for the max page (Ravelry defaults to 25) so short threads aren't truncated.
        assertEquals("100", captured?.parameters?.get("page_size"))
        assertEquals(listOf(1L, 2L), comments.map { it.id })
        assertEquals(Username("fan"), comments[0].user?.username)
        assertEquals("https://img/f.jpg", comments[0].user?.avatarUrl)
        assertEquals(null, comments[1].user)
    }

    @Test
    fun `getProjectComments defaults to empty when the field is absent`() = runTest {
        assertEquals(emptyList(), routingApiClient { "{}" }.getProjectComments(Username("yarnie"), 7L))
    }

    @Test
    fun `postProjectComment posts the project type and id and parses the created comment`() = runTest {
        var body: String? = null
        val engine = inlineMockEngine { request ->
            body = (request.body as io.ktor.client.request.forms.FormDataContent).formData.formUrlEncode()
            respond(
                """{"comment":{"id":99,"comment_html":"<p>mine</p>","user":{"username":"me"}}}""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }.let { RavelryApiClient(it, FakeFeedTokenStorage()) }
        val comment = client.postProjectComment(7L, "mine")
        assertEquals(99L, comment.id)
        assertTrue(body!!.contains("type=project"), body)
        assertTrue(body!!.contains("commented_id=7"), body)
        assertTrue(body!!.contains("body=mine"), body)
    }

    @Test
    fun `postProjectComment surfaces a garbage response as a readable error`() = runTest {
        val client = routingApiClient { "<html>nope</html>" }
        val e = assertFailsWith<IllegalStateException> { client.postProjectComment(7L, "hi") }
        assertTrue("Ravelry" in e.message.orEmpty(), e.message ?: "")
    }

    @Test
    fun `deleteComment issues a DELETE to the comment endpoint`() = runTest {
        var method: io.ktor.http.HttpMethod? = null
        var path: String? = null
        val engine = inlineMockEngine { request ->
            method = request.method
            path = request.url.encodedPath
            respond("", HttpStatusCode.OK, headersOf())
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }.let { RavelryApiClient(it, FakeFeedTokenStorage()) }
        client.deleteComment(55L)
        assertEquals(io.ktor.http.HttpMethod.Delete, method)
        assertEquals("/comments/55.json", path)
    }

    @Test
    fun `deleteComment maps a 403 to ForbiddenException`() = runTest {
        val engine = inlineMockEngine { respond("", HttpStatusCode.Forbidden, headersOf()) }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }.let { RavelryApiClient(it, FakeFeedTokenStorage()) }
        assertFailsWith<ForbiddenException> { client.deleteComment(55L) }
    }

    @Test
    fun `getPatternInfo parses permalink and author and accepts the patterns key too`() = runTest {
        var captured: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { captured = it }) {
            """{"pattern":{"id":42,"name":"Vanilla Socks","permalink":"vanilla-socks",
                "pattern_author":{"id":3,"name":"Jane","permalink":"jane"}}}"""
        }
        val info = client.getPatternInfo(42L)
        assertEquals("/patterns/42.json", captured?.encodedPath)
        assertEquals("Vanilla Socks", info.name)
        assertEquals("vanilla-socks", info.permalink)
        assertEquals("Jane", info.author?.name)
        assertEquals("https://www.ravelry.com/patterns/library/vanilla-socks", info.webUrl)

        // Some doc revisions nest under "patterns" — accepted as a fallback.
        val alt = routingApiClient { """{"patterns":{"id":42,"name":"Alt","permalink":"alt"}}""" }
        assertEquals("Alt", alt.getPatternInfo(42L).name)
    }

    @Test
    fun `getPatternInfo fails loudly when neither key is present`() = runTest {
        assertFailsWith<Exception> { routingApiClient { "{}" }.getPatternInfo(42L) }
    }

    @Test
    fun `getProjectPhotos defaults to empty when the project has no photos field`() = runTest {
        val client = routingApiClient { """{"project":{"id":7,"name":"Autumn Socks"}}""" }
        assertEquals(emptyList(), client.getProjectPhotos(Username("yarnie"), 7L))
    }

    @Test
    fun `getProjects fails loudly when a project is missing its id`() = runTest {
        val client = routingApiClient { """{"projects":[{}]}""" }
        assertFailsWith<Exception> { client.getProjects(Username("yarnie")) }
    }

    @Test
    fun `getProjectPhotos fails loudly when the response is missing the project`() = runTest {
        val client = routingApiClient { "{}" }
        assertFailsWith<Exception> { client.getProjectPhotos(Username("yarnie"), 7L) }
    }

    @Test
    fun `uploadForumImage fails loudly when the token response is malformed`() = runTest {
        val client = routingApiClient { path ->
            if (path == "/upload/request_token.json") "{}" else error("should not get past the token step")
        }
        assertFailsWith<Exception> { client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1)) }
    }

    @Test
    fun `uploadForumImage fails loudly when the attachment response is malformed`() = runTest {
        val client = routingApiClient { path ->
            when (path) {
                "/upload/request_token.json" -> """{"upload_token":"tok"}"""
                "/upload/image.json" -> """{"uploads":{"file0":{"image_id":7}}}"""
                else -> "{}"
            }
        }
        assertFailsWith<Exception> { client.uploadForumImage("p.jpg", "image/jpeg", byteArrayOf(1)) }
    }

    @Test
    fun `createEvent completes the venue step by replaying the response's embedded form`() = runTest {
        val paths = requestRecorder<String>()
        val bodies = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            paths.add(request.url.encodedPath)
            bodies.add(request.body.toByteArray().decodeToString())
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                "/events/another-test-event" -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/events/another-test-event"),
                )
                else -> error("unexpected request to ${request.url}")
            }
        }

        val permalink = htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())

        assertEquals("another-test-event", permalink)
        assertEquals(listOf("/events", "/events/another-test-event"), paths)
        val venueParams = bodies[1].replace("+", "%20").parseUrlEncodedParameters()
        assertEquals("put", venueParams["_method"])
        assertEquals("venue", venueParams["step"])
        // The venue POST must carry the creation response's own hidden token, not the
        // original new-event form's — proving the embedded form is replayed verbatim.
        assertEquals("RESPONSE_TOKEN_xyz", venueParams["authenticity_token"])
        assertEquals("Example Taproom", venueParams["event[venue_name]"])
        assertEquals("229", venueParams["event[country_id]"])
        assertEquals("3651", venueParams["event[state_id]"])
        assertEquals("Redmond", venueParams["event[city]"])
        assertEquals("100 Example St Ste 2", venueParams["event[address]"])
    }

    @Test
    fun `createEvent never posts the venue step to a foreign host`() = runTest {
        val hosts = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            hosts.add(request.url.host)
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML.replace(
                        "action=\"/events/another-test-event\"",
                        "action=\"https://evil.example/events/another-test-event\"",
                    ),
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> error("unexpected request to ${request.url}")
            }
        }

        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
        assertEquals(1, hosts.size)
        assertEquals("www.ravelry.com", hosts[0])
    }

    @Test
    fun `redactedPath hides the username in a people path`() {
        assertEquals("/people/<user>/groups/memberships", redactedPath("/people/yarnie/groups/memberships"))
        assertEquals("/projects/<user>/12345.json", redactedPath("/projects/yarnie/12345.json"))
        assertEquals("/groups/search.json", redactedPath("/groups/search.json"))
    }

    @Test
    fun `redactedPath hides a group permalink and keeps the fixed group paths`() {
        assertEquals("/groups/<group>", redactedPath("/groups/knit-along-club"))
        assertEquals("/groups/<group>/join", redactedPath("/groups/knit-along-club/join"))
        assertEquals("/groups/browse/activity/<group>", redactedPath("/groups/browse/activity/knit-along-club"))
        assertEquals("/groups/search.json", redactedPath("/groups/search.json"))
    }

    @Test
    fun `redactedPath hides an event permalink and keeps saved and new`() {
        assertEquals("/events/<event>", redactedPath("/events/spring-retreat"))
        assertEquals("/events/<event>/people", redactedPath("/events/spring-retreat/people"))
        assertEquals("/events/saved", redactedPath("/events/saved"))
        assertEquals("/events/new", redactedPath("/events/new"))
    }

    @Test
    fun `createEvent skips the venue step for online events`() = runTest {
        val paths = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            paths.add(request.url.encodedPath)
            respond(
                EVENT_CREATE_RESPONSE_HTML,
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()),
            )
        }

        val permalink = htmlApiClient(engine).createEvent(
            NEW_EVENT_FORM,
            NewEventInput(
                groupId = GroupId(50697L),
                name = "Online Test",
                online = true,
                categoryId = 16L,
                startDate = "2026-07-20",
                startTime = "04:00 PM",
                startTimezone = "Pacific Time (US & Canada)",
                endTimezone = "Pacific Time (US & Canada)",
            ),
        )

        assertEquals("another-test-event", permalink)
        assertEquals(listOf("/events"), paths)
    }

    @Test
    fun `createEvent falls back to the documented venue-form shape when the response lacks one`() = runTest {
        val bodies = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            bodies.add(request.body.toByteArray().decodeToString())
            when (request.url.encodedPath) {
                "/events" -> respond(
                    """<form id="edit_event_71975" action="/events/another-test-event" method="post"></form>""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/events/another-test-event"),
                )
            }
        }

        htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())

        val venueParams = bodies[1].replace("+", "%20").parseUrlEncodedParameters()
        assertEquals("venue", venueParams["step"])
        assertEquals("FORM_TOKEN_abc", venueParams["authenticity_token"])
    }

    @Test
    fun `createEvent surfaces a rejected venue step as EventVenueException`() = runTest {
        val engine = inlineMockEngine { request ->
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> respond(
                    """<ul class="brief_error_messages"><li>Address is required</li></ul>""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
            }
        }

        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
        assertTrue(e.message!!.contains("Address is required"))
    }

    @Test
    fun `createEvent throws ForbiddenException on 403 rather than bouncing to login`() = runTest {
        val engine = inlineMockEngine { respond("", HttpStatusCode.Forbidden) }
        val e = assertFailsWith<ForbiddenException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertFalse(e.message!!.contains("403"))
    }

    @Test
    fun `createEvent treats its own login redirect as session expiry`() = runTest {
        val engine = inlineMockEngine {
            respond(
                "",
                HttpStatusCode.Found,
                headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"),
            )
        }
        assertFailsWith<SessionExpiredException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
    }

    /** Client whose creation POST succeeds and whose venue POST runs [venue]. Routes by path. */
    private fun venueStepEngine(venue: suspend MockRequestHandleScope.() -> HttpResponseData) =
        inlineMockEngine { request ->
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> venue()
            }
        }

    @Test
    fun `createEvent maps a venue step 403 to EventVenueException and never to session expiry`() = runTest {
        val engine = venueStepEngine { respond("", HttpStatusCode.Forbidden) }
        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
        assertIs<ForbiddenException>(e.cause)
    }

    @Test
    fun `createEvent maps a venue step network error to EventVenueException`() = runTest {
        val engine = venueStepEngine { throw IOException("connection reset") }
        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
        assertIs<IOException>(e.cause)
        assertTrue(e.message!!.contains("could not confirm that its venue was saved"))
    }

    @Test
    fun `createEvent keeps the existing rejected message for a venue step 500`() = runTest {
        val engine = venueStepEngine { respond("", HttpStatusCode.InternalServerError) }
        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
        assertTrue(e.message!!.contains("didn't accept its venue details (HTTP 500)"))
        assertNull(e.cause)
    }

    @Test
    fun `createEvent maps a venue step request timeout to a could not confirm message`() = runTest {
        val engine = venueStepEngine { throw HttpRequestTimeoutException("https://www.ravelry.com/events/x", 1000L) }
        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
        assertIs<HttpRequestTimeoutException>(e.cause)
        assertEquals(
            "The event was created, but the app could not confirm that its venue was saved. " +
                "Check the event on ravelry.com and add a venue if it has none.",
            e.message,
        )
    }

    @Test
    fun `createEvent lets cancellation at the venue step propagate`() = runTest {
        val engine = venueStepEngine { throw CancellationException("cancelled") }
        assertFailsWith<CancellationException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
    }

    @Test
    fun `createEvent lets a kotlinx timeout at the venue step propagate`() = runTest {
        val engine = venueStepEngine { withTimeout(1) { awaitCancellation() } }
        assertFailsWith<TimeoutCancellationException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
    }

    @Test
    fun `getStatesForCountry posts the CSRF token and parses options out of the script response`() = runTest {
        var body = ""
        var csrfHeader: String? = null
        val engine = inlineMockEngine { request ->
            body = request.body.toByteArray().decodeToString()
            csrfHeader = request.headers["X-CSRF-Token"]
            respond(
                // The Prototype.js evalScripts response captured on-device: an inline
                // script rewriting the state <select>, with the option markup embedded
                // as a JS string literal — angle brackets as unicode escapes, quotes
                // backslash-escaped.
                "Element.update(\"state_options\", \"\\u003Cselect id=\\\"event_state_id\\\"\\u003E" +
                    "\\u003Coption value=\\\"\\\"\\u003E\\u003C/option\\u003E\\n" +
                    "\\u003Coption     value=\\\"3651\\\"\\u003EWashington\\u003C/option\\u003E\\n" +
                    "\\u003Coption     value=\\\"3654\\\"\\u003EAlaska\\u003C/option\\u003E" +
                    "\\u003C/select\\u003E\");",
                HttpStatusCode.OK,
                headersOf("Content-Type", "text/javascript"),
            )
        }

        val states = htmlApiClient(engine).getStatesForCountry(229L, "FORM_TOKEN_abc")

        val params = body.replace("+", "%20").parseUrlEncodedParameters()
        assertEquals("FORM_TOKEN_abc", params["authenticity_token"])
        assertEquals("FORM_TOKEN_abc", csrfHeader)
        assertEquals("event", params["from"])
        assertEquals("229", params["country_id"])
        assertEquals(listOf(EventState(3651L, "Washington"), EventState(3654L, "Alaska")), states)
    }

    @Test
    fun `getStatesForCountry yields an empty list when the request is bounced with a redirect`() = runTest {
        val engine = inlineMockEngine {
            respond(
                """<html><body>You are being <a href="https://www.ravelry.com/locations/states">redirected</a>.</body></html>""",
                HttpStatusCode.Found,
                headersOf(HttpHeaders.Location, "https://www.ravelry.com/locations/states"),
            )
        }
        assertEquals(emptyList(), htmlApiClient(engine).getStatesForCountry(229L, "FORM_TOKEN_abc"))
    }

    @Test
    fun `createEvent posts optional fields when set and omits them when blank`() = runTest {
        val bodies = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            bodies.add(request.body.toByteArray().decodeToString())
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/events/another-test-event"),
                )
            }
        }
        val client = htmlApiClient(engine)

        client.createEvent(
            NEW_EVENT_FORM,
            inPersonEventInput().copy(
                url = "https://example.com",
                endDate = "2026-07-21",
                endTime = "05:00 PM",
                description = "Bring yarn",
                editorList = "alice bob",
            ),
        )
        val full = bodies[0].replace("+", "%20").parseUrlEncodedParameters()
        assertEquals("1", full["event[event_setting_id]"])
        assertEquals("https://example.com", full["event[url]"])
        assertEquals("2026-07-21", full["event[end_date]"])
        assertEquals("05:00 PM", full["event[end_time]"])
        assertEquals("Bring yarn", full["event[description]"])
        assertEquals("alice bob", full["event[editor_list]"])
        assertEquals("5", full["event[estimated_attendance]"])

        bodies.clear()
        // Blank optionals are omitted entirely, not posted as empty strings — Ravelry
        // treats a present-but-empty field differently from an absent one.
        client.createEvent(
            NEW_EVENT_FORM,
            inPersonEventInput().copy(
                url = "",
                endDate = " ",
                endTime = "",
                description = "",
                editorList = "",
                stateId = null,
                estimatedAttendance = null,
            ),
        )
        val minimal = bodies[0].replace("+", "%20").parseUrlEncodedParameters()
        assertNull(minimal["event[url]"])
        assertNull(minimal["event[end_date]"])
        assertNull(minimal["event[end_time]"])
        assertNull(minimal["event[description]"])
        assertNull(minimal["event[editor_list]"])
        assertNull(minimal["event[state_id]"])
        assertNull(minimal["event[estimated_attendance]"])
    }

    @Test
    fun `createEvent treats a venue-step login redirect as session expiry`() = runTest {
        val engine = inlineMockEngine { request ->
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"),
                )
            }
        }
        val e = assertFailsWith<EventVenueSessionExpiredException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertEquals("another-test-event", e.permalink)
    }

    @Test
    fun `createEvent venue rejection without a banner still fails with the HTTP status`() = runTest {
        val engine = inlineMockEngine { request ->
            when (request.url.encodedPath) {
                "/events" -> respond(
                    EVENT_CREATE_RESPONSE_HTML,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
                else -> respond(
                    "<html><body>unexpected</body></html>",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
            }
        }
        val e = assertFailsWith<EventVenueException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertTrue(e.message!!.contains("HTTP 200"))
    }

    @Test
    fun `getNewEventForm fails loudly when the page lacks the form`() = runTest {
        val client = routingApiClient { "<html><body>not the form</body></html>" }
        assertFailsWith<IllegalStateException> { client.getNewEventForm(GroupId(1L)) }
    }

    @Test
    fun `getNewEventForm parses the form page`() = runTest {
        val client = routingApiClient {
            """
            <form id="new_event" action="https://www.ravelry.com/events" method="post">
            <input name="authenticity_token" type="hidden" value="TOK">
            <input id="event_creation_id" name="event[creation_id]" type="hidden" value="42">
            <select id="event_country_id" name="event[country_id]"><option value="229">United States</option></select>
            </form>
            """
        }
        val form = client.getNewEventForm(GroupId(1L))
        assertEquals("TOK", form.authenticityToken)
        assertEquals("42", form.creationId)
        assertEquals(listOf(229L), form.countries.map { it.id })
    }

    @Test
    fun `createEvent surfaces creation validation errors without attempting the venue step`() = runTest {
        val paths = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            paths.add(request.url.encodedPath)
            respond(
                """<ul class="brief_error_messages"><li>City is required</li></ul>""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()),
            )
        }

        val e = assertFailsWith<IllegalStateException> {
            htmlApiClient(engine).createEvent(NEW_EVENT_FORM, inPersonEventInput())
        }
        assertTrue(e.message!!.contains("City is required"))
        assertEquals(listOf("/events"), paths)
    }

    // ---- Private messages (issue #366) ----

    @Test
    fun `getMessages decodes a list page into messages`() = runTest {
        // The list shape carries no body: contentHtml must decode as null rather than
        // throwing, because the same Message class serves both list and full shapes.
        val client = routingApiClient { MESSAGES_LIST_JSON }

        val page = client.getMessages(MessageFolder.INBOX)

        assertEquals(listOf(1001L, 1002L), page.messages.map { it.id })
        val first = page.messages.first()
        assertEquals("Hello there", first.subject)
        assertEquals(Username("yarnie"), first.sender?.username)
        assertEquals(Username("me"), first.recipient?.username)
        assertEquals(Instant.parse("2026-07-18T16:00:00Z"), first.sentAt)
        assertFalse(first.readMessage)
        assertNull(first.contentHtml)
        // parent_message_id is the ONLY thread link Ravelry provides (#368 groups on it).
        assertNull(first.parentMessageId)
        assertEquals(1001L, page.messages[1].parentMessageId)
    }

    @Test
    fun `getMessages sends the required folder and newest-first sort`() = runTest {
        // folder is required by Ravelry (there is no "all messages" listing), and the
        // sort MUST carry the trailing underscore: bare "time" is oldest-first and would
        // bury new mail behind years-old messages.
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { MESSAGES_LIST_JSON }

        client.getMessages(MessageFolder.ARCHIVED, page = 3, pageSize = 10)

        assertEquals("/messages/list.json", url?.encodedPath)
        assertEquals("archived", url?.parameters?.get("folder"))
        assertEquals("time_", url?.parameters?.get("sort"))
        assertEquals("3", url?.parameters?.get("page"))
        assertEquals("10", url?.parameters?.get("page_size"))
    }

    @Test
    fun `MessageFolder wire names use archived not saved`() {
        // Ravelry's prose calls the archive box "saved" while the folder param value is
        // "archived"; sending the prose word would silently list nothing.
        assertEquals("inbox", MessageFolder.INBOX.wireName)
        assertEquals("sent", MessageFolder.SENT.wireName)
        assertEquals("archived", MessageFolder.ARCHIVED.wireName)
    }

    @Test
    fun `getMessages omits unread_only unless requested`() = runTest {
        // Absent means "no filter" unambiguously; sending unread_only=0 would depend on
        // how the server parses a falsy string.
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { MESSAGES_LIST_JSON }

        client.getMessages(MessageFolder.INBOX)
        assertNull(url?.parameters?.get("unread_only"))

        client.getMessages(MessageFolder.INBOX, unreadOnly = true)
        assertEquals("1", url?.parameters?.get("unread_only"))
    }

    @Test
    fun `getMessages sends search encoded and omits it when blank`() = runTest {
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { MESSAGES_LIST_JSON }

        client.getMessages(MessageFolder.INBOX)
        assertNull(url?.parameters?.get("search"))
        client.getMessages(MessageFolder.INBOX, search = "  ")
        assertNull(url?.parameters?.get("search"))
        client.getMessages(MessageFolder.INBOX, search = null)
        assertNull(url?.parameters?.get("search"))

        client.getMessages(MessageFolder.ARCHIVED, search = " a b&c=d ñ ")
        assertEquals(listOf("a b&c=d ñ"), url?.parameters?.getAll("search"))
        assertEquals("archived", url?.parameters?.get("folder"))
        // The reserved characters are escaped on the wire: one `search` parameter, no stray `c`.
        assertNull(url?.parameters?.get("c"))
        assertTrue("%26" in url!!.encodedQuery)
    }

    @Test
    fun `getMessages asks for full bodies via output_format and never sends Rails-reserved format`() = runTest {
        // #366: the docs' table says output_format, their example says format. A live
        // check (#474, 2026-08-06) found output_format delivers bodies and format is
        // silently ignored. `format` is also Rails' reserved response-format selector, so
        // this pins that it is never sent, hedge or otherwise.
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { MESSAGES_LIST_JSON }

        client.getMessages(MessageFolder.INBOX)
        assertNull(url?.parameters?.get("output_format"))

        client.getMessages(MessageFolder.INBOX, full = true)
        assertEquals("full", url?.parameters?.get("output_format"))
        assertNull(url?.parameters?.get("format"))
    }

    @Test
    fun `getMessages reports hasMore true when more pages remain`() = runTest {
        val client = routingApiClient {
            """{"messages":[{"id":1}],"paginator":{"page":1,"page_count":4,"results":90}}"""
        }

        val page = client.getMessages(MessageFolder.INBOX)

        assertEquals(1, page.page)
        assertTrue(page.hasMore)
    }

    @Test
    fun `getMessages reports hasMore false on the last page`() = runTest {
        val client = routingApiClient {
            """{"messages":[{"id":1}],"paginator":{"page":4,"page_count":4,"results":90}}"""
        }

        val page = client.getMessages(MessageFolder.INBOX, page = 4)

        assertEquals(4, page.page)
        assertFalse(page.hasMore)
    }

    @Test
    fun `getMessages reports hasMore false and echoes the requested page when the paginator is absent`() = runTest {
        // No paginator must mean "stop paging", never an infinite loop.
        val client = routingApiClient { """{"messages":[]}""" }

        val page = client.getMessages(MessageFolder.SENT, page = 2)

        assertEquals(2, page.page)
        assertFalse(page.hasMore)
        assertTrue(page.messages.isEmpty())
    }

    @Test
    fun `getMessage decodes the full shape`() = runTest {
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { MESSAGE_FULL_JSON }

        val message = client.getMessage(1001L)

        assertEquals("/messages/1001.json", url?.encodedPath)
        assertEquals("<p>Hi!</p>", message.contentHtml)
        assertEquals("inbox", message.folderName)
        assertTrue(message.readMessage)
        assertTrue(message.replied)
        assertEquals(Instant.parse("2026-07-18T17:00:00Z"), message.repliedAt)
    }

    @Test
    fun `getMessage ignores a plain-text content key and reads the body from content_html`() = runTest {
        // #366 / #474: `content` is write-only on Ravelry, so the model has no such field.
        // If Ravelry ever echoes it, decoding must not fail the whole fetch.
        val client = routingApiClient {
            """{"message":{"id":1001,"content":"Hi!","content_html":"<p>Hi!</p>"}}"""
        }

        val message = client.getMessage(1001L)
        assertEquals(1001L, message.id)
        assertEquals("<p>Hi!</p>", message.contentHtml)
    }

    @Test
    fun `markMessageRead posts to the mark_read endpoint`() = runTest {
        var path: String? = null
        var method: String? = null
        val engine = inlineMockEngine { request ->
            path = request.url.encodedPath
            method = request.method.value
            respond("", HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        RavelryApiClient(httpClient, FakeFeedTokenStorage()).markMessageRead(1001L)

        assertEquals("/messages/1001/mark_read.json", path)
        assertEquals("POST", method)
    }

    @Test
    fun `markMessageUnread posts to the mark_unread endpoint`() = runTest {
        var path: String? = null
        var method: String? = null
        val engine = inlineMockEngine { request ->
            path = request.url.encodedPath
            method = request.method.value
            respond("", HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        RavelryApiClient(httpClient, FakeFeedTokenStorage()).markMessageUnread(1001L)

        assertEquals("/messages/1001/mark_unread.json", path)
        assertEquals("POST", method)
    }

    @Test
    fun `message calls send the bearer token`() = runTest {
        // Reading messages needs the message-read OAuth scope, and the request still needs
        // the header — forgetting it 401s only this endpoint.
        var auth: String? = null
        val engine = inlineMockEngine { request ->
            auth = request.headers[HttpHeaders.Authorization]
            respond(MESSAGES_LIST_JSON, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        RavelryApiClient(httpClient, FakeFeedTokenStorage()).getMessages(MessageFolder.INBOX)

        assertEquals("Bearer test-token", auth)
    }

    @Test
    fun `getMessage fails loudly when the envelope has no message`() = runTest {
        // A maintenance page or a shape drift must not decode into an empty message.
        val client = routingApiClient { "{}" }

        assertFailsWith<kotlinx.serialization.MissingFieldException> { client.getMessage(1001L) }
    }

    // ---- Sending messages (issue #367) ----

    @Test
    fun `sendMessage posts the recipient and free text in the body and never in the query`() = runTest {
        // THE RECURRING BUG THIS PINS: subject and content are user-authored free text.
        // In the query string they blow the request line (414) on a long message and get
        // recorded verbatim in server access logs. They belong in the body under either
        // candidate encoding, so this assertion survives whichever way the documented
        // form-vs-JSON ambiguity eventually resolves.
        var path: String? = null
        var method: String? = null
        var form: io.ktor.http.Parameters? = null
        var url: io.ktor.http.Url? = null
        val engine = inlineMockEngine { request ->
            path = request.url.encodedPath
            method = request.method.value
            url = request.url
            form = (request.body as io.ktor.client.request.forms.FormDataContent).formData
            respond(MESSAGE_CREATED_JSON, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .sendMessage(Username("yarnie"), "Yarn swap?", "Do you still have that skein?")

        assertEquals("/messages/create.json", path)
        assertEquals("POST", method)
        assertEquals("yarnie", form?.get("recipient_username"))
        assertEquals("Yarn swap?", form?.get("subject"))
        assertEquals("Do you still have that skein?", form?.get("content"))
        assertNull(url?.parameters?.get("subject"))
        assertNull(url?.parameters?.get("content"))
        assertNull(url?.parameters?.get("recipient_username"))
        // `data` is the doc generator's label for the request body, not a field to send;
        // the bundles/create example puts the object's keys at the top level.
        assertNull(form?.get("data"))
    }

    @Test
    fun `sendMessage decodes the created message Ravelry echoes back`() = runTest {
        // The response body may differ from what was submitted (Markdown is rendered and
        // unsafe HTML stripped) so the caller must use the returned message rather than
        // optimistically reusing its own input.
        val client = routingApiClient { MESSAGE_CREATED_JSON }

        val message = client.sendMessage(Username("yarnie"), "Yarn swap?", "Do you still have that skein?")

        assertEquals(2001L, message.id)
        assertEquals("Yarn swap?", message.subject)
        assertEquals("<p>Do you still have that skein?</p>", message.contentHtml)
        // A brand-new conversation has no parent — that is exactly what distinguishes it
        // from a reply, and what makes routing a reply through here so damaging.
        assertNull(message.parentMessageId)
    }

    @Test
    fun `replyToMessage hits the reply endpoint and not create`() = runTest {
        // THE HIGHEST-CONSEQUENCE INVARIANT IN THIS FILE. reply.json is the ONLY endpoint
        // that sets parent_message_id, and that pointer is the only link Ravelry gives us
        // between messages — our threading (#368) is a client-side walk of it. A reply
        // sent via create.json still delivers and still looks right in the inbox; it just
        // silently becomes its own orphan conversation, unfixably (messages cannot be
        // edited). So assert the path we DO use and the path we must NOT.
        var path: String? = null
        var method: String? = null
        var form: io.ktor.http.Parameters? = null
        val engine = inlineMockEngine { request ->
            path = request.url.encodedPath
            method = request.method.value
            form = (request.body as io.ktor.client.request.forms.FormDataContent).formData
            respond(MESSAGE_REPLY_JSON, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        val reply = RavelryApiClient(httpClient, FakeFeedTokenStorage())
            .replyToMessage(1001L, "Yarn swap?", "Yes I do!")

        assertEquals("/messages/1001/reply.json", path)
        assertFalse(path.orEmpty().contains("create"))
        assertEquals("POST", method)
        // The reply endpoint derives the recipient from the parent message; sending one
        // would be at best redundant and at worst a mis-addressed message.
        assertNull(form?.get("recipient_username"))
        assertEquals("Yes I do!", form?.get("content"))
        // The whole point of using this endpoint: the parent link comes back set.
        assertEquals(1001L, reply.parentMessageId)
    }

    @Test
    fun `replyToMessage keeps free text out of the query string too`() = runTest {
        // Same free-text rule as sendMessage. Asserted separately because the two methods
        // build their request independently at the call site even though they share a body
        // builder — a future edit could regress one without the other.
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { MESSAGE_REPLY_JSON }

        client.replyToMessage(1001L, "Yarn swap?", "Yes I do!")

        assertNull(url?.parameters?.get("content"))
        assertNull(url?.parameters?.get("subject"))
    }

    @Test
    fun `a messaging 403 surfaces as ForbiddenException and never as session expiry`() = runTest {
        // Ravelry 403s create/reply when EITHER party has messaging disabled — a permanent
        // permission fact, not an expired session. Treating it as expiry would log the user
        // out to "fix" something logging out cannot fix. Issue #82 put this rule in
        // authenticatedRequest; this asserts it still holds on the messaging path, and that
        // no refresh or retry is attempted.
        val callCount = RequestCounter()
        var refreshCalled = false
        val engine = inlineMockEngine {
            callCount.increment()
            respond("""{"errors":["messaging is disabled"]}""", HttpStatusCode.Forbidden, headersOf())
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage(),
            refreshToken = { refreshCalled = true })

        val e = assertFailsWith<ForbiddenException> {
            client.sendMessage(Username("yarnie"), "Hi", "Hello")
        }

        assertFalse(refreshCalled)
        assertEquals(1, callCount.count)
        val message = e.message ?: ""
        // FeedErrorState pattern-matches "401"/"403" in error text to detect expiry, so
        // leaking the digits here would route a permission error into the logout UI.
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `the messaging 403 message names both causes rather than guessing one`() = runTest {
        // The two 403 causes are indistinguishable by status code: messaging disabled on
        // either profile, or a token minted before message-write joined SCOPE. Only the
        // second is fixed by signing out and in. Committing to one story would be
        // confidently wrong half the time, so the copy must cover both.
        val engine = inlineMockEngine { respond("", HttpStatusCode.Forbidden, headersOf()) }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        val e = assertFailsWith<ForbiddenException> {
            client.replyToMessage(1001L, "Hi", "Hello")
        }

        val message = e.message ?: ""
        assertTrue(message.contains("isn't accepting"), "no messaging-disabled cause: $message")
        assertTrue(message.contains("signing"), "no re-login cause: $message")
        // It must NOT degrade to the generic path-only text, which tells a user nothing.
        assertFalse(message.contains("Permission denied"))
    }

    private fun scope403Client(body: String, onRequest: (String) -> Unit = {}): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            onRequest(request.url.encodedPath)
            respond(body, HttpStatusCode.Forbidden, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage())
    }

    private val messageReadScopeBody = """{"error":"message-read scope is required for this action"}"""

    @Test
    fun `message list 403 for a missing message-read scope tells the user to sign in again`() = runTest {
        var refreshCalled = false
        val client = scope403Client(messageReadScopeBody) { if (it.contains("token")) refreshCalled = true }

        val e = assertFailsWith<MessageReadScopeRequiredException> {
            client.getMessages(MessageFolder.INBOX)
        }

        // A 403 is never session expiry (#82): no refresh, and no digits that FeedErrorState matches.
        assertFalse(refreshCalled)
        val message = e.message ?: ""
        assertTrue(message.contains("Sign out and back in"), message)
        assertFalse(message.contains("Permission denied"))
        assertFalse(message.contains("403"))
        assertFalse(message.contains("401"))
    }

    @Test
    fun `show and mark read and mark unread get the same sign-in copy`() = runTest {
        val client = scope403Client(messageReadScopeBody)

        assertFailsWith<MessageReadScopeRequiredException> { client.getMessage(1001L) }
        assertFailsWith<MessageReadScopeRequiredException> { client.markMessageRead(1001L) }
        assertFailsWith<MessageReadScopeRequiredException> { client.markMessageUnread(1001L) }
    }

    @Test
    fun `a message 403 for another reason stays a plain forbidden error`() = runTest {
        // Sign-in advice would be wrong here: for example an ownership refusal.
        val client = scope403Client("""{"error":"You do not have access to this message"}""")

        val e = assertFailsWith<ForbiddenException> { client.getMessage(1001L) }

        assertFalse(e is MessageReadScopeRequiredException)
        assertTrue((e.message ?: "").contains("Permission denied"))
    }

    @Test
    fun `a dead token on a messages call is still session expiry not scope copy`() = runTest {
        // Both failures are a 403 on the same call. Only the body tells them apart.
        val engine = inlineMockEngine {
            respond(
                "403 Forbidden. OAuth 2 token is not valid.",
                HttpStatusCode.Forbidden,
                headersOf("Content-Type", ContentType.Text.Html.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        assertFailsWith<SessionExpiredException> { client.getMessages(MessageFolder.INBOX) }
    }

    @Test
    fun `archiveMessage and unarchiveMessage post to their own paths`() = runTest {
        // Distinct endpoints rather than one toggle: posting archive twice is not an
        // unarchive, so mixing them up leaves a message stuck out of the inbox.
        val paths = requestRecorder<String>()
        val methods = requestRecorder<String>()
        val engine = inlineMockEngine { request ->
            paths += request.url.encodedPath
            methods += request.method.value
            respond("", HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

        client.archiveMessage(1001L)
        client.unarchiveMessage(1001L)

        assertEquals(listOf("/messages/1001/archive.json", "/messages/1001/unarchive.json"), paths)
        assertEquals(listOf("POST", "POST"), methods)
    }

    @Test
    fun `deleteMessage uses the DELETE verb on the bare message path`() = runTest {
        // The only message endpoint that is not a POST and the only one with no verb
        // segment in its path. POST /messages/{id}.json is a different route entirely, so
        // the HTTP method here is load-bearing rather than stylistic.
        var path: String? = null
        var method: String? = null
        val engine = inlineMockEngine { request ->
            path = request.url.encodedPath
            method = request.method.value
            respond("", HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        RavelryApiClient(httpClient, FakeFeedTokenStorage()).deleteMessage(1001L)

        assertEquals("/messages/1001.json", path)
        assertEquals("DELETE", method)
    }

    @Test
    fun `message writes send the bearer token`() = runTest {
        // These are the calls that need the message-write scope; without the header they
        // 401 rather than 403 and the failure looks like expiry instead of permission.
        var auth: String? = null
        val engine = inlineMockEngine { request ->
            auth = request.headers[HttpHeaders.Authorization]
            respond(MESSAGE_CREATED_JSON, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

        RavelryApiClient(httpClient, FakeFeedTokenStorage()).sendMessage(Username("yarnie"), "Hi", "Hello")

        assertEquals("Bearer test-token", auth)
    }

    // ---- User search (issue #367) ----

    @Test
    fun `searchUsers restricts to the User type and decodes the nested record`() = runTest {
        // There is NO /people/search.json — global search with types=User is the only user
        // search Ravelry has. Its identity fields live one level down in `record`, so a
        // flat decode would silently produce nameless rows.
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { USER_SEARCH_JSON }

        val results = client.searchUsers("yarn")

        assertEquals("/search.json", url?.encodedPath)
        assertEquals("yarn", url?.parameters?.get("query"))
        assertEquals("User", url?.parameters?.get("types"))
        val first = results.first()
        // permalink, not title, is the addressable handle that /people/{username} and
        // recipient_username both take.
        assertEquals(Username("yarnie"), first.username)
        assertEquals("Yarnie McKnits", first.displayName)
        assertEquals(4242L, first.id)
        // tiny_image_url is ~24x24 and sized for a picker row; image_url is ~500px.
        assertEquals("https://example.com/tiny.jpg", first.avatarUrl)
    }

    @Test
    fun `searchUsers asks for a picker-sized limit rather than Ravelry's default of fifty`() = runTest {
        var url: io.ktor.http.Url? = null
        val client = routingApiClientCapturing(onRequest = { url = it }) { USER_SEARCH_JSON }

        client.searchUsers("yarn")
        assertEquals("25", url?.parameters?.get("limit"))

        client.searchUsers("yarn", limit = 5)
        assertEquals("5", url?.parameters?.get("limit"))
    }

    @Test
    fun `searchUsers falls back to the large image when there is no tiny one`() = runTest {
        // Showing the 500px image is worse than showing the 24px one but far better than
        // showing an empty avatar slot.
        val client = routingApiClient {
            """{"results":[{"title":"solo","record":{"type":"user","id":1,"permalink":"solo"},
               "image_url":"https://example.com/big.jpg"}]}"""
        }

        assertEquals("https://example.com/big.jpg", client.searchUsers("solo").first().avatarUrl)
    }

    @Test
    fun `searchUsers keeps hits whose record type is absent or spelled unexpectedly`() = runTest {
        // The local type filter is a DENY-list of the non-user result types, not an
        // allow-list of "user", and this is why. An allow-list would empty EVERY search the
        // day Ravelry spells the user type differently than we guessed — and an empty
        // picker reads as "no such person" rather than as a bug, so it would never get
        // reported. A hit with no type at all, or one spelled "Person", must survive.
        val client = routingApiClient {
            """{"results":[
               {"title":"No Record Type","record":{"id":1,"permalink":"notype"}},
               {"title":"Odd Spelling","record":{"type":"Person","id":2,"permalink":"odd"}}
            ]}"""
        }

        assertEquals(listOf(Username("notype"), Username("odd")), client.searchUsers("x").map { it.username })
    }

    @Test
    fun `searchUsers drops hits that are explicitly not users`() = runTest {
        // The other half of the same filter: a type that IS on the deny-list — one of the
        // documented non-user result types — must not be offered as a message recipient.
        val client = routingApiClient {
            """{"results":[
               {"title":"A Pattern","record":{"type":"pattern","id":9,"permalink":"a-pattern"}},
               {"title":"Yarnie","record":{"type":"user","id":4242,"permalink":"yarnie"}}
            ]}"""
        }

        assertEquals(listOf(Username("yarnie")), client.searchUsers("yarn").map { it.username })
    }

    @Test
    fun `searchUsers drops a hit with no usable username`() = runTest {
        // An un-addressable row in a recipient picker is worse than a missing one: tapping
        // it could only produce a send that fails.
        val client = routingApiClient {
            """{"results":[{"title":"","record":{"type":"user","id":7,"permalink":""}}]}"""
        }

        assertTrue(client.searchUsers("ghost").isEmpty())
    }

    @Test
    fun `searchUsers drops a hit whose record has a blank permalink even with a usable title`() = runTest {
        // A PRESENT record with no permalink must be dropped, not fall back to the title —
        // the title is free text, not necessarily a valid handle. Distinct from the
        // record-less case below: there, there was never a record's own answer to check.
        val client = routingApiClient {
            """{"results":[{"title":"Some Display Name","record":{"type":"user","id":9,"permalink":""}}]}"""
        }

        assertTrue(client.searchUsers("displayname").isEmpty())
    }

    @Test
    fun `searchUsers shows the username when a hit has an addressable record but a blank title`() = runTest {
        // title is a display string and record.permalink is the identifier; they fail
        // independently. A blank title must not render a blank picker row when we do know
        // who this is — an unlabelled but selectable row is unusable.
        val client = routingApiClient {
            """{"results":[{"title":"","record":{"type":"user","id":8,"permalink":"quietone"}}]}"""
        }

        val result = client.searchUsers("quiet").single()

        assertEquals(Username("quietone"), result.username)
        assertEquals("quietone", result.displayName)
    }

    @Test
    fun `searchUsers survives a record-less hit by falling back to the title`() = runTest {
        // `record` is documented but we must not assume it is always there. A hit we can
        // still plausibly address by its displayed title is worth keeping; the id is simply
        // unknown, which is why UserSearchResult.id is nullable.
        val client = routingApiClient { """{"results":[{"title":"lonelytitle"}]}""" }

        val result = client.searchUsers("lonely").single()

        assertEquals(Username("lonelytitle"), result.username)
        assertNull(result.id)
        assertNull(result.avatarUrl)
    }

    @Test
    fun `searchUsers returns an empty list rather than throwing on no results`() = runTest {
        // An empty search is a normal outcome of typing, not an error state.
        val client = routingApiClient { """{"results":[]}""" }

        assertTrue(client.searchUsers("zzzz").isEmpty())
    }

    // --- searchGroups: the in-app group browser's data source (issue #232) ---

    @Test
    fun `searchGroups returns the directory page and its pagination`() = runTest {
        val client = routingApiClient {
            """{"groups":[{"id":1,"name":"Lace","permalink":"lace","forum_id":11}],
                "paginator":{"page":1,"page_count":3}}"""
        }
        val page = client.searchGroups(query = "lace")
        assertEquals(1, page.groups.size)
        assertEquals("Lace", page.groups[0].name)
        assertEquals(1, page.page)
        assertTrue(page.hasMore)
    }

    @Test
    fun `searchGroups omits a blank query so the directory itself comes back`() = runTest {
        // What makes the browser useful before the user has typed anything: Ravelry treats
        // a missing query as "no filter", so sending an empty one buys nothing.
        var seen: io.ktor.http.Url? = null
        val client = suspendableRoutingApiClient { url ->
            seen = url
            """{"groups":[]}"""
        }
        client.searchGroups(query = "", sort = "favorites", page = 2, pageSize = 30)
        assertEquals(null, seen?.parameters?.get("query"))
        assertEquals("favorites", seen?.parameters?.get("sort"))
        assertEquals("2", seen?.parameters?.get("page"))
        assertEquals("30", seen?.parameters?.get("page_size"))
    }

    @Test
    fun `searchGroups omits a blank sort`() = runTest {
        var seen: io.ktor.http.Url? = null
        val client = suspendableRoutingApiClient { url ->
            seen = url
            """{"groups":[]}"""
        }
        client.searchGroups(query = "socks")
        assertEquals("socks", seen?.parameters?.get("query"))
        assertEquals(null, seen?.parameters?.get("sort"))
    }

    @Test
    fun `searchGroups reports no further pages on the last one`() = runTest {
        val client = routingApiClient {
            """{"groups":[{"id":2,"name":"Socks","permalink":"socks","forum_id":12}],
                "paginator":{"page":3,"page_count":3}}"""
        }
        val page = client.searchGroups(query = "socks", page = 3)
        assertEquals(3, page.page)
        assertTrue(!page.hasMore)
    }

    @Test
    fun `searchGroups tolerates a response with no paginator`() = runTest {
        // Falls back to the requested page and stops paging, rather than looping forever
        // on a response shape Ravelry might return for a single-page result.
        val client = routingApiClient {
            """{"groups":[{"id":3,"name":"Tiny","permalink":"tiny","forum_id":13}]}"""
        }
        val page = client.searchGroups(query = "tiny", page = 2)
        assertEquals(2, page.page)
        assertTrue(!page.hasMore)
    }

}

private val MESSAGES_LIST_JSON = """
{"messages":[
  {"id":1001,"subject":"Hello there","message_type_name":"simple_message","read_message":false,
   "replied":false,"replied_at":null,"parent_message_id":null,
   "sent_at":"2026/07/18 09:00:00 -0700",
   "sender":{"username":"yarnie","small_photo_url":"https://example.com/y.jpg"},
   "recipient":{"username":"me"}},
  {"id":1002,"subject":"Hello there","message_type_name":"sent_message","read_message":true,
   "replied":false,"parent_message_id":1001,
   "sent_at":"2026/07/18 10:00:00 -0700",
   "sender":{"username":"me"},"recipient":{"username":"yarnie"}}
],"paginator":{"page":1,"page_count":1,"results":2}}
"""

private val MESSAGE_FULL_JSON = """
{"message":{"id":1001,"subject":"Hello there","folder_name":"inbox",
 "content_html":"<p>Hi!</p>","read_message":true,"replied":true,
 "replied_at":"2026/07/18 10:00:00 -0700","sent_at":"2026/07/18 09:00:00 -0700",
 "sender":{"username":"yarnie"},"recipient":{"username":"me"}}}
"""

/** The `Message (full)` echoed back by `messages/create.json` — note the null parent. */
private val MESSAGE_CREATED_JSON = """
{"message":{"id":2001,"subject":"Yarn swap?","parent_message_id":null,
 "content_html":"<p>Do you still have that skein?</p>","read_message":true,
 "sent_at":"2026/07/19 12:00:00 -0700",
 "sender":{"username":"me"},"recipient":{"username":"yarnie"}}}
"""

/**
 * The same shape from `messages/{id}/reply.json` — identical to [MESSAGE_CREATED_JSON]
 * except for `parent_message_id`, which is the entire observable difference between the
 * two endpoints and the only thing holding a conversation together.
 */
private val MESSAGE_REPLY_JSON = """
{"message":{"id":2002,"subject":"Yarn swap?","parent_message_id":1001,
 "content_html":"<p>Yes I do!</p>","read_message":true,
 "sent_at":"2026/07/19 12:05:00 -0700",
 "sender":{"username":"me"},"recipient":{"username":"yarnie"}}}
"""

/**
 * A `/search.json?types=User` envelope. Global search is generic, so the addressable
 * handle is `record.permalink` rather than the displayed `title` — the second hit exists
 * to prove we read the permalink and not the title.
 */
private val USER_SEARCH_JSON = """
{"results":[
  {"title":"Yarnie McKnits","type_name":"User","caption":"Seattle WA",
   "tiny_image_url":"https://example.com/tiny.jpg","image_url":"https://example.com/big.jpg",
   "record":{"type":"user","id":4242,"permalink":"yarnie","uri":"/people/yarnie.json"}},
  {"title":"Purl Jam","type_name":"User",
   "record":{"type":"user","id":4243,"permalink":"purljam","uri":"/people/purljam.json"}}
]}
"""

private val NEW_EVENT_FORM = NewEventForm(
    authenticityToken = "FORM_TOKEN_abc",
    creationId = "999999",
    countries = emptyList(),
    onlineCategories = emptyList(),
    inPersonCategories = emptyList(),
    estimatedAttendanceOptions = emptyList(),
    timezones = emptyList(),
)

private fun inPersonEventInput() = NewEventInput(
    groupId = GroupId(50697L),
    name = "Another Test event!",
    online = false,
    categoryId = 16L,
    startDate = "2026-07-20",
    startTime = "04:00 PM",
    countryId = 229L,
    stateId = 3651L,
    city = "Redmond",
    venueName = "Example Taproom",
    address = "100 Example St Ste 2",
    estimatedAttendance = 5L,
)

/**
 * The success shape of POST /events (see docs/samples/event_create_response.html): the
 * follow-up "choose a venue" step rendered inline as two nested edit_event forms, whose
 * hidden token deliberately differs from [NEW_EVENT_FORM]'s.
 */
private val EVENT_CREATE_RESPONSE_HTML = """
<html><body>
<form action="/events/another-test-event" class="medium_form" id="edit_event_71975" method="post">
<input name="_method" type="hidden" value="put" />
<input name="authenticity_token" type="hidden" value="RESPONSE_TOKEN_xyz" />
<input id="step" name="step" type="hidden" value="venue" />
<form action="/events/another-test-event" class="edit_event" id="edit_event_71975" method="post">
<input name="_method" type="hidden" value="put" />
<input name="authenticity_token" type="hidden" value="RESPONSE_TOKEN_xyz" />
<input id="event_venue_name" name="event[venue_name]" size="30" type="text" />
<input id="event_city" name="event[city]" size="30" type="text" value="Redmond" />
<input id="event_address" name="event[address]" size="30" type="text" />
</form>
</form>
</body></html>
"""

private fun htmlApiClient(engine: MockEngine): RavelryApiClient {
    val httpClient = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(httpClient, FakeFeedTokenStorage())
}

private val EVENT_PAGE_HTML_SNIPPET = """
<div class="page_title"><div class="page_title__supertitle"><a href="https://www.ravelry.com/events">events</a></div>
Wednesday HH at Example Taproom
</div>
<div class="event__detail">
<div class="event__type">Knitting/crochet group</div>
<div class="event__dates">July  1, 2026 @  5:30 PM</div>
</div>
"""

private val GROUP_PAGE_EVENTS_HTML = """
<div class="box" id="upcoming_events"><div id="events">
<div class="event">
<div class="what"><a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-10">Sunday Circle at Example Brewing</a></div>
<div class="when">July  5, 2026 @ 1:00 PM</div>
<div class="who"><a href="https://www.ravelry.com/events/sunday-circle-at-example-brewing-10/people">1 person</a></div>
</div>
<div class="event">
<div class="what"><a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-39">Wednesday HH at Example Taproom</a></div>
<div class="when">July  8, 2026 @ 5:30 PM</div>
<div class="who"><a href="https://www.ravelry.com/events/wednesday-hh-at-example-taproom-39/people">0 people</a></div>
</div>
</div></div>
"""
