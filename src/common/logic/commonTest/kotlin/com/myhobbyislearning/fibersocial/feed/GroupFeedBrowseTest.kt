package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.feed.browse.BrowsePageFixtures
import com.myhobbyislearning.fibersocial.feed.browse.BrowseSort
import com.myhobbyislearning.fibersocial.feed.browse.BrowseStatus
import com.myhobbyislearning.fibersocial.feed.browse.GroupFeedView
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

/**
 * The group feed on `discuss/browse` (issue #779): the request each view sends, the order of the
 * rows, the pinned rule, the two failure branches, the saved choices and the paging.
 *
 * The group (forum 42) has three topics on page 1 of its JSON list, in this order: 101, 900 (the
 * sticky one) and 102. The browse page lists the topics in the order the test sets, page by page.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupFeedBrowseTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private val group = Group(id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L))

    /** What the browse page answers: a status, a body and a redirect target. */
    private class Answer(val status: HttpStatusCode, val body: String = "", val location: String? = null)

    private class Server(
        private val dispatcher: CoroutineDispatcher,
        private val userJson: String = CURRENT_USER_JSON,
    ) {
        val browseRequests = mutableListOf<Url>()
        val jsonRequests = mutableListOf<Url>()
        var jsonFailing = false

        /** When set, the list request waits for it. */
        var listGate: CompletableDeferred<Unit>? = null

        /** Completes when the browse page is asked for. */
        val browseSeen = CompletableDeferred<Unit>()

        /** The topic ids of each browse page, by page number. */
        var pages: Map<Int, List<Long>> = mapOf(1 to listOf(102L, 900L, 101L))

        /** The answer for a browse request. The default is the page of [pages]. */
        var answer: (Url) -> Answer = { url -> Answer(HttpStatusCode.OK, browsePage(url)) }

        val sorts: List<String?> get() = browseRequests.map { it.parameters["sort"] }
        val statuses: List<String?> get() = browseRequests.map { it.parameters["status"] }
        val browsePages: List<String?> get() = browseRequests.map { it.parameters["page"] }

        fun browsePage(url: Url): String {
            val page = url.parameters["page"]?.toInt() ?: 1
            val ids = pages[page].orEmpty()
            return tableOf(ids, page, pages.size)
        }

        fun repository(): FeedRepository {
            val engine = MockEngine(
                MockEngineConfig().apply {
                    dispatcher = this@Server.dispatcher
                    addHandler { request ->
                        val url = request.url
                        val path = url.encodedPath
                        when {
                            path == "/login" -> respond("<html>Log in</html>", HttpStatusCode.OK)
                            path == "/discuss/browse" -> {
                                browseRequests += url
                                browseSeen.complete(Unit)
                                val a = answer(url)
                                val headers = a.location?.let { headersOf(HttpHeaders.Location, it) } ?: headersOf()
                                respond(a.body, a.status, headers)
                            }
                            else -> {
                                if (path.contains("/forums/")) listGate?.await()
                                respond(json(url), HttpStatusCode.OK, jsonHeaders)
                            }
                        }
                    }
                },
            )
            val client = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
            return FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)
        }

        private val jsonHeaders = headersOf("Content-Type", ContentType.Application.Json.toString())

        private fun json(url: Url): String {
            val path = url.encodedPath
            return when {
                path.contains("/current_user") -> userJson
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> {
                    jsonRequests += url
                    check(!jsonFailing) { "The list request failed" }
                    val page = url.parameters["page"]?.toInt() ?: 1
                    val ids = if (page == 1) listOf(101L, 900L, 102L) else listOf(103L)
                    """{"topics":[${ids.joinToString(",") { """{"id":$it,"title":"Topic $it"}""" }}],""" +
                        """"paginator":{"page":$page,"page_count":2}}"""
                }
                path.contains("/topics/") -> {
                    val id = path.split("/topics/")[1].removeSuffix(".json").toLong()
                    topicDetailJson(id, sticky = id == 900L, repliedAt = "2024/02/0${id % 9 + 1} 00:00:00 +0000")
                }
                else -> error("Unexpected: $path")
            }
        }
    }

    private companion object {
        fun tableOf(ids: List<Long>, page: Int, lastPage: Int): String {
            val rows = ids.joinToString("") { id ->
                """<tr class="clickable" id="topic_row_$id">
<td><a href="https://www.ravelry.com/discuss/kal-hub/topics">KAL Hub</a></td>
<td class="preferred"><a href="/discuss/kal-hub/$id/1-25">Browse topic $id</a></td>
<td><a href="https://www.ravelry.com/people/starter$id">starter$id</a></td>
<td class="nowrap">${if (id % 2 == 0L) "Today" else "July  6, 2026"}</td><td class="nowrap">2 days ago</td>
<td class="numeric"><strong>${if (id == 101L) "2" else ""}</strong></td><td class="numeric">${id % 5 + 1}</td>
<td class="status"><img class="icon_status icon_16 o-icon--forum_status_unread" title="Unread thread"></td></tr>"""
            }
            val pager = if (lastPage > 1) {
                """<div class="page_links"><div class="pagination"><span class="page_bar__current">$page</span>""" +
                    """ <span class="pagination__last_page">of $lastPage</span></div></div>"""
            } else {
                ""
            }
            return """<table id="newest_topics"><thead><tr><th>forum</th></tr></thead><tbody>$rows</tbody></table>$pager"""
        }
    }

    private fun CoroutineScope.viewModel(device: TestDevice, server: Server) = FeedViewModel(
        server.repository(), this, FakeGroupOrderStore(), device.lastViewed, device.lastDestination,
        viewStateStore = device.viewState,
        onUserKnown = { user, _ -> device.logIn(user.accountKey) },
    )

    private fun FeedViewModel.loaded() = assertIs<FeedState.Loaded>(state.value)

    private fun FeedViewModel.ids() = loaded().items.map { it.id.value }

    private fun view(show: BrowseStatus = BrowseStatus.ANY, sort: BrowseSort = BrowseSort.REPLIED) =
        GroupFeedView(show, sort)

    // ---- The reader: the request ----

    @Test
    fun `the default view stays on the JSON list and reads no browse page`() = runTest {
        val server = Server(pinToTestScheduler())

        val page = server.repository().getFeedItemsPage(group, 1, GroupFeedView.DEFAULT)

        assertTrue(server.browseRequests.isEmpty())
        assertEquals(3, page.items.size)
        assertNull(page.fallbackNote)
    }

    @Test
    fun `the url holds the forum id the status the sort and the page`() = runTest {
        val server = Server(pinToTestScheduler())

        server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.UNREAD, BrowseSort.STARTED_NEWEST))

        val url = server.browseRequests.single()
        assertEquals("/discuss/browse", url.encodedPath)
        assertEquals("www.ravelry.com", url.host)
        assertEquals("42", url.parameters["forum_id"])
        assertEquals("unread", url.parameters["status"])
        assertEquals("started", url.parameters["sort"])
        assertEquals("1", url.parameters["page"])
    }

    @Test
    fun `newest started sends the bare started and oldest started adds the underscore`() = runTest {
        val server = Server(pinToTestScheduler())
        val repository = server.repository()

        repository.getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))
        repository.getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_OLDEST))
        repository.getFeedItemsPage(group, 1, view(BrowseStatus.MINE, BrowseSort.REPLIED))

        assertEquals(listOf("started", "started_", "replied"), server.sorts)
        assertEquals(listOf("any", "any", "mine"), server.statuses)
    }

    @Test
    fun `a later page asks for its own page number`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(102L), 2 to listOf(300L, 301L))

        val page = server.repository().getFeedItemsPage(group, 2, view(sort = BrowseSort.STARTED_NEWEST))

        assertEquals("2", server.browseRequests.single().parameters["page"])
        assertEquals(listOf(300L, 301L), page.items.map { it.id.value })
        assertFalse(page.hasMore)
    }

    // ---- The reader: the rows ----

    @Test
    fun `the cards follow the order of the browse page`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(101L, 105L, 103L, 104L))

        val page = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))

        // The sticky topic of the JSON list goes first, then the rows in the page's own order.
        assertEquals(listOf(900L, 101L, 105L, 103L, 104L), page.items.map { it.id.value })
    }

    @Test
    fun `a browse row fills what the row has and leaves the rest empty`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(101L, 104L))

        val items = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST)).items
            .filter { it.id.value != 900L }

        val unread = items.first { it.id.value == 101L }
        assertEquals("Browse topic 101", unread.title)
        assertEquals("starter101", unread.author.username.value)
        assertEquals("KAL Hub", unread.groupName)
        assertEquals(10L, unread.groupId.value)
        assertEquals(2, unread.unreadCount)
        assertEquals(2, unread.postCount)
        assertEquals("on July 6, 2026", unread.startedLabel)
        assertEquals("2 days ago", unread.lastPostLabel)
        assertNull(unread.createdAt)
        assertNull(unread.lastPostAt)
        assertFalse(unread.hasSummary)
        assertFalse(unread.sticky)
        val read = items.first { it.id.value == 104L }
        assertEquals("today", read.startedLabel)
    }

    @Test
    fun `an unread icon with a blank unread count means every post is unread`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(104L))

        val item = server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.UNREAD))
            .items.first { it.id.value == 104L }

        assertEquals(item.postCount, item.unreadCount)
        assertEquals(1, item.firstUnreadPostNumber)
    }

    @Test
    fun `the first unread post follows from the posts and the unread count`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = {
            Answer(HttpStatusCode.OK, BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST)
        }

        val item = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))
            .items.first { it.id.value == 4430329L }

        // 3 posts and 1 unread: posts 1 and 2 were read, so post 3 is the first unread one.
        assertEquals(1, item.unreadCount)
        assertEquals(3, item.postCount)
        assertEquals(3, item.firstUnreadPostNumber)
    }

    // ---- The pinned rule ----

    @Test
    fun `a sticky topic of the JSON list is pinned and dropped from the browse rows`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(900L, 102L, 101L))

        val page = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_OLDEST))

        assertEquals(listOf(900L, 102L, 101L), page.items.map { it.id.value })
        assertEquals(1, page.items.count { it.id.value == 900L })
        assertTrue(page.items.first().sticky)
        assertTrue(page.items.drop(1).none { it.sticky })
    }

    @Test
    fun `the pinned topics show above a Show filter even when the page does not list them`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(102L))

        val page = server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.UNREAD))

        assertEquals(listOf(900L, 102L), page.items.map { it.id.value })
    }

    @Test
    fun `a later page drops the pinned topics already on screen`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(102L), 2 to listOf(900L, 300L))

        val page = server.repository().getFeedItemsPage(
            group, 2, view(sort = BrowseSort.STARTED_NEWEST), pinnedIds = setOf(TopicId(900L)),
        )

        assertEquals(listOf(300L), page.items.map { it.id.value })
    }

    // ---- The reader: empty results ----

    @Test
    fun `a parsed empty unread view is an empty result with no note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to emptyList())

        val page = server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.UNREAD))

        // Only the pinned topic is left, and nothing says the view failed.
        assertEquals(listOf(900L), page.items.map { it.id.value })
        assertNull(page.fallbackNote)
        assertFalse(page.hasMore)
    }

    @Test
    fun `a parsed empty started by me view is an empty result with no note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to emptyList())

        val page = server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.MINE))

        assertNull(page.fallbackNote)
    }

    @Test
    fun `no rows for a sort of a group that has topics falls back to the JSON list`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to emptyList())

        val page = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(listOf(900L, 102L, 101L), page.items.map { it.id.value })
    }

    // ---- The reader: the two failure branches ----

    @Test
    fun `a redirect to the login page is session expiry and not a fallback`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.Found, location = "https://www.ravelry.com/login") }

        assertFailsWith<SessionExpiredException> {
            server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))
        }
    }

    @Test
    fun `a 401 is session expiry and not a fallback`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.Unauthorized) }

        assertFailsWith<SessionExpiredException> {
            server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.UNREAD))
        }
    }

    @Test
    fun `a 403 is not session expiry and falls back to the JSON list with the note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.Forbidden) }

        val page = server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.MINE))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(listOf(900L, 102L, 101L), page.items.map { it.id.value })
    }

    @Test
    fun `a 500 falls back to the plain list in the order of its page 1 with the note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }

        val page = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        // The order of the normal list's page 1: sticky first, then the newest last post.
        assertEquals(listOf(900L, 102L, 101L), page.items.map { it.id.value })
        assertTrue(page.hasMore)
    }

    @Test
    fun `the fallback list has the order of the normal list's page 1`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }
        val repository = server.repository()

        val fallback = repository.getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))
        val normal = repository.getFeedItemsPage(group, 1)

        assertEquals(normal.items.map { it.id.value }, fallback.items.map { it.id.value })
    }

    @Test
    fun `the browse page is asked for while the list request is still waiting`() = runTest {
        val server = Server(pinToTestScheduler())
        // The list request answers only after the browse page was asked for.
        server.listGate = server.browseSeen

        val page = withTimeout(5.seconds) {
            server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))
        }

        assertNull(page.fallbackNote)
        assertEquals(listOf(900L, 102L, 101L), page.items.map { it.id.value })
    }

    @Test
    fun `a page with a changed layout falls back to the JSON list with the note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, "<html><body><div>New design</div></body></html>") }

        val page = server.repository().getFeedItemsPage(group, 1, view(BrowseStatus.UNREAD))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(3, page.items.size)
    }

    @Test
    fun `a row that cannot be read falls back instead of showing a part of the list`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = {
            Answer(
                HttpStatusCode.OK,
                tableOf(listOf(101L, 102L), 1, 1).replace("""<td class="preferred"><a href=""", """<td class="preferred"><b href="""),
            )
        }

        val page = server.repository().getFeedItemsPage(group, 1, view(sort = BrowseSort.STARTED_NEWEST))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(listOf(900L, 102L, 101L), page.items.map { it.id.value })
    }

    @Test
    fun `a failure on a later page throws so the list on screen stays`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }

        assertFailsWith<IllegalStateException> {
            server.repository().getFeedItemsPage(group, 2, view(sort = BrowseSort.STARTED_NEWEST))
        }
    }

    // ---- The view model ----

    private suspend fun kotlinx.coroutines.test.TestScope.open(vm: FeedViewModel) {
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
    }

    @Test
    fun `a saved sort and show choice are used for the first page after a restart`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val first = viewModel(device, Server(pinToTestScheduler()))
            open(first)
            first.setFeedSortChoice("started_oldest")
            first.setShowChoice("mine")
            awaitChildren(coroutineContext[Job]!!)
            device.accounts.detachAccount()

            val server = Server(pinToTestScheduler())
            val second = viewModel(device, server)
            open(second)

            assertEquals("started_oldest", second.feedSortChoice.value)
            assertEquals("mine", second.showChoice.value)
            assertEquals(listOf("started_"), server.sorts)
            assertEquals(listOf("mine"), server.statuses)
            assertEquals("started_oldest", device.viewState.load("feed", "sort"))
        }

    @Test
    fun `the default choices read no browse page`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        val vm = viewModel(TestDevice(), server)

        open(vm)

        assertTrue(server.browseRequests.isEmpty())
        assertNull(vm.loaded().fallbackNote)
    }

    @Test
    fun `an unknown saved id gives the default view`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("42")
        device.viewState.save("feed", "sort", "by_colour")
        device.viewState.save("feed", "show", "everything")
        device.accounts.detachAccount()
        val server = Server(pinToTestScheduler())
        val vm = viewModel(device, server)

        open(vm)

        assertTrue(server.browseRequests.isEmpty())
    }

    @Test
    fun `choosing a sort reloads the open group from page 1 in that order`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(104L, 103L), 2 to listOf(102L))
        val vm = viewModel(TestDevice(), server)
        open(vm)

        vm.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("started"), server.sorts)
        assertEquals(listOf(900L, 104L, 103L), vm.ids())
        assertTrue(vm.loaded().hasMore)
        assertEquals(2, vm.loaded().nextPage)
    }

    @Test
    fun `a feed pull in a browse view reloads that view and keeps its order`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            server.pages = mapOf(1 to listOf(104L, 103L), 2 to listOf(102L))
            val vm = viewModel(TestDevice(), server)
            open(vm)
            vm.setFeedSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)
            server.pages = mapOf(1 to listOf(105L, 104L), 2 to listOf(102L))

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("started", "started"), server.sorts)
            assertEquals(listOf(900L, 105L, 104L), vm.ids())
            assertEquals(view(sort = BrowseSort.STARTED_NEWEST), vm.loaded().view)
            assertTrue(vm.loaded().hasMore)
            assertEquals(2, vm.loaded().nextPage)
        }

    @Test
    fun `choosing the same view again reloads nothing`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        val vm = viewModel(TestDevice(), server)
        open(vm)
        vm.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        vm.setFeedSortChoice("started")
        vm.setShowChoice("all")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(1, server.browseRequests.size)
    }

    @Test
    fun `the next page continues the server order and keeps the pinned topic once`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            server.pages = mapOf(1 to listOf(104L, 103L), 2 to listOf(900L, 102L))
            val vm = viewModel(TestDevice(), server)
            open(vm)
            vm.setFeedSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("1", "2"), server.browsePages)
            assertEquals(listOf(900L, 104L, 103L, 102L), vm.ids())
            assertFalse(vm.loaded().hasMore)
        }

    @Test
    fun `choosing show unread sends the unread status and shows the rows`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(101L))
        val vm = viewModel(TestDevice(), server)
        open(vm)

        vm.setShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("unread"), server.statuses)
        // Last activity is the sort of the default, and the page reads it as `replied`.
        assertEquals(listOf("replied"), server.sorts)
        assertEquals(listOf(900L, 101L), vm.ids())
    }

    @Test
    fun `a failed browse page shows the plain list with a note and later pages stay on the JSON list`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.InternalServerError) }
            val vm = viewModel(TestDevice(), server)
            open(vm)

            vm.setFeedSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(FEED_FALLBACK_NOTE, vm.loaded().fallbackNote)
            assertEquals(listOf(900L, 102L, 101L), vm.ids())
            assertEquals("started", vm.feedSortChoice.value)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            // Page 2 of the JSON list, not a second browse request.
            assertEquals(1, server.browseRequests.size)
            assertEquals("2", server.jsonRequests.last().parameters["page"])
            assertEquals(listOf(900L, 102L, 101L, 103L), vm.ids())
        }

    @Test
    fun `a pull to refresh tries the browse page again`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }
        val vm = viewModel(TestDevice(), server)
        open(vm)
        vm.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(FEED_FALLBACK_NOTE, vm.loaded().fallbackNote)

        server.answer = { url -> Answer(HttpStatusCode.OK, server.browsePage(url)) }
        vm.refresh()
        awaitChildren(coroutineContext[Job]!!)

        assertNull(vm.loaded().fallbackNote)
        assertEquals(listOf(900L, 102L, 101L), vm.ids())
    }

    @Test
    fun `a login redirect during a reload reaches the session expired signal and restores the choice`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            open(vm)
            val before = vm.ids()
            server.answer = { Answer(HttpStatusCode.Found, location = "https://www.ravelry.com/login") }

            vm.setFeedSortChoice("started")
            vm.sessionExpired.awaitSignal()
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.loaded().fallbackNote)
            assertEquals(before, vm.ids())
            assertNull(vm.feedSortChoice.value)
        }

    @Test
    fun `a reload that fails on the JSON list shows the old list again with the old choice`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            open(vm)
            val before = vm.ids()
            server.jsonFailing = true

            vm.setFeedSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, vm.ids())
            assertNull(vm.feedSortChoice.value)
            assertNull(device.viewState.load("feed", "sort"))
        }

    @Test
    fun `two quick view changes and a failed reload put both choices back and page the plain list`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            open(vm)
            val before = vm.ids()
            server.jsonFailing = true

            vm.setFeedSortChoice("started")
            vm.setShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, vm.ids())
            assertNull(vm.feedSortChoice.value)
            assertNull(vm.showChoice.value)
            assertNull(device.viewState.load("feed", "sort"))
            assertNull(device.viewState.load(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SHOW_CHOICE))
            assertEquals(GroupFeedView.DEFAULT, vm.loaded().view)

            server.jsonFailing = false
            val browseBefore = server.browseRequests.size
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(browseBefore, server.browseRequests.size)
            assertEquals("2", server.jsonRequests.last().parameters["page"])
            assertEquals(before + 103L, vm.ids())
        }

    @Test
    fun `a view change and a group switch that fails put the choice back and page the plain list`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            open(vm)
            val before = vm.ids()
            server.jsonFailing = true

            vm.setFeedSortChoice("started")
            vm.selectGroup(Group(id = GroupId(11L), name = "Other", permalink = "other", forumId = ForumId(43L)))
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.feedSortChoice.value)
            assertEquals(group, vm.loaded().selectedGroup)
            assertEquals(before, vm.ids())

            server.jsonFailing = false
            val browseBefore = server.browseRequests.size
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(browseBefore, server.browseRequests.size)
            assertEquals(before + 103L, vm.ids())
        }

    @Test
    fun `a failed change puts back a saved choice and the one that was never saved`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            open(vm)
            vm.setFeedSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)
            server.jsonFailing = true

            vm.setShowChoice("unread")
            vm.setFeedSortChoice("started_oldest")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("started", vm.feedSortChoice.value)
            assertNull(vm.showChoice.value)
            assertEquals("started", device.viewState.load("feed", "sort"))
            assertNull(device.viewState.load(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SHOW_CHOICE))
        }

    @Test
    fun `a failed change puts back two saved choices`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        val server = Server(pinToTestScheduler())
        val vm = viewModel(device, server)
        open(vm)
        vm.setShowChoice("unread")
        vm.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)
        server.jsonFailing = true

        vm.setShowChoice("mine")
        vm.setFeedSortChoice("replied")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals("unread", vm.showChoice.value)
        assertEquals("started", vm.feedSortChoice.value)
        assertEquals("started", device.viewState.load("feed", "sort"))
    }

    @Test
    fun `a later page with no rows throws so the list on screen stays`() = runTest {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(102L), 2 to emptyList())

        assertFailsWith<com.myhobbyislearning.fibersocial.feed.browse.BrowseLayoutException> {
            server.repository().getFeedItemsPage(group, 2, view(sort = BrowseSort.STARTED_NEWEST))
        }
    }

    @Test
    fun `the list keeps the view it was built with`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.pages = mapOf(1 to listOf(104L), 2 to listOf(103L))
        val vm = viewModel(TestDevice(), server)
        open(vm)

        vm.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(view(sort = BrowseSort.STARTED_NEWEST), vm.loaded().view)
    }

    @Test
    fun `a reset clears the sort so the next account does not see it`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel(TestDevice(), Server(pinToTestScheduler()))
        open(vm)
        vm.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        vm.resetSession()

        assertNull(vm.feedSortChoice.value)
    }

    @Test
    fun `an account switch loads the sort of that account`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        val alice = viewModel(device, Server(pinToTestScheduler()))
        open(alice)
        alice.setFeedSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)
        alice.resetSession()
        device.accounts.detachAccount()

        val bob = viewModel(device, Server(pinToTestScheduler(), userJson = """{"user":{"id":77,"username":"bob"}}"""))
        open(bob)
        assertNull(bob.feedSortChoice.value)
        bob.resetSession()
        device.accounts.detachAccount()

        val aliceAgain = viewModel(device, Server(pinToTestScheduler()))
        open(aliceAgain)
        assertEquals("started", aliceAgain.feedSortChoice.value)
    }
}
