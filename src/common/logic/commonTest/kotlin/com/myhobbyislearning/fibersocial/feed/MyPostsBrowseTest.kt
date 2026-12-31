package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.feed.browse.BrowsePageFixtures
import com.myhobbyislearning.fibersocial.feed.browse.BrowsePageParser
import com.myhobbyislearning.fibersocial.feed.browse.MyPostsView
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/**
 * My Posts on `discuss/browse` (issue #779, step 5b): the request each view sends, the order and
 * the group names of the rows, the empty result, the two failure branches, the paging, and the
 * saved choices with their restore after a failed reload.
 *
 * The user belongs to "KAL Hub" (forum 42) and to the test group (forum 50798). The captured
 * pages of `BrowsePageFixtures` serve the reader tests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MyPostsBrowseTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private val kalHub = Group(id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L))

    private val testGroup = Group(
        id = GroupId(11L),
        name = "FiberSocial App Test Group - super long name on purpose",
        permalink = "fibersocial-app-test-group---super-long-name-on-purpose",
        forumId = ForumId(50798L),
    )

    private val groups = listOf(kalHub, testGroup)

    private class Answer(val status: HttpStatusCode, val body: String = "", val location: String? = null)

    private class Server(
        private val dispatcher: CoroutineDispatcher,
        private val userJson: String = CURRENT_USER_JSON,
    ) {
        val browseRequests = mutableListOf<Url>()
        val listRequests = mutableListOf<Url>()
        var listFailing = false

        /** When set, the My Posts list request waits for it. */
        var listGate: CompletableDeferred<Unit>? = null

        /** When set, the group topic list request waits for it. */
        var groupGate: CompletableDeferred<Unit>? = null

        /** When set, the browse page request waits for it. */
        var browseGate: CompletableDeferred<Unit>? = null

        /** The browse page body for a request. */
        var answer: (Url) -> Answer = { Answer(HttpStatusCode.OK, BrowsePageFixtures.MY_POSTS_ALL_GROUPS) }

        val statuses: List<String?> get() = browseRequests.map { it.parameters["status"] }
        val forums: List<String?> get() = browseRequests.map { it.parameters["forum_id"] }
        val sorts: List<String?> get() = browseRequests.map { it.parameters["sort"] }
        val pages: List<String?> get() = browseRequests.map { it.parameters["page"] }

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
                                browseGate?.await()
                                val a = answer(url)
                                val headers = a.location?.let { headersOf(HttpHeaders.Location, it) } ?: headersOf()
                                respond(a.body, a.status, headers)
                            }
                            else -> respondJson(url)
                        }
                    }
                },
            )
            val client = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
            return FeedRepository(RavelryApiClient(client, FakeFeedTokenStorage()), messagesEnabled = true)
        }

        private suspend fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(url: Url) = respond(
            when {
                url.encodedPath.contains("/current_user") -> userJson
                url.encodedPath.contains("memberships") -> MEMBERSHIPS_HTML
                url.encodedPath.contains("/groups/search") -> GROUPS_JSON
                url.encodedPath.contains("filtered_topics") -> {
                    listRequests += url
                    listGate?.await()
                    check(!listFailing) { "The list request failed" }
                    val ids = when (url.parameters["sort"]) {
                        "started" -> listOf(302L, 301L)
                        "started_" -> listOf(301L, 302L)
                        else -> listOf(301L, 302L)
                    }
                    val page = url.parameters["page"]?.toInt() ?: 1
                    """{"topics":[${ids.joinToString(",") { """{"id":$it,"title":"Topic $it","forum_id":42}""" }}],""" +
                        """"paginator":{"page":$page,"page_count":2}}"""
                }
                url.encodedPath.contains("/forums/") -> {
                    groupGate?.await()
                    topicsJson(101L, 102L)
                }
                url.encodedPath.contains("/topics/") ->
                    topicDetailJson(url.encodedPath.split("/topics/")[1].removeSuffix(".json").toLong())
                else -> error("Unexpected: ${url.encodedPath}")
            },
            HttpStatusCode.OK,
            headersOf("Content-Type", ContentType.Application.Json.toString()),
        )
    }

    private fun view(
        unread: Boolean = false,
        forum: Long? = null,
        sort: MyPostsSort = MyPostsSort.LAST_ACTIVITY,
    ) = MyPostsView(unreadOnly = unread, forumId = forum?.let { ForumId(it) }, sort = sort)

    private fun rowIds(html: String) = BrowsePageParser.parse(html).rows.map { it.topicId.value }

    // ---- The view ----

    @Test
    fun `only a group or unread only needs the browse page`() {
        assertFalse(MyPostsView.DEFAULT.usesBrowse)
        assertFalse(view(sort = MyPostsSort.STARTED_OLDEST).usesBrowse)
        assertTrue(view(unread = true).usesBrowse)
        assertTrue(view(forum = 42L).usesBrowse)
    }

    @Test
    fun `unread wins over posting because Ravelry takes one status`() {
        assertEquals("posting", view(forum = 42L).statusParam)
        assertEquals("unread", view(unread = true).statusParam)
        assertEquals("unread", view(unread = true, forum = 42L).statusParam)
    }

    @Test
    fun `the plain view keeps the sort and drops the filters`() {
        val plain = view(unread = true, forum = 42L, sort = MyPostsSort.STARTED_OLDEST).plain()

        assertEquals(MyPostsView(sort = MyPostsSort.STARTED_OLDEST), plain)
    }

    // ---- The reader: the request each view sends ----

    @Test
    fun `the default view stays on the JSON list and reads no browse page`() = runTest {
        val server = Server(pinToTestScheduler())

        val page = server.repository().getMyPostsPage(groups, 1, MyPostsView.DEFAULT)

        assertTrue(server.browseRequests.isEmpty())
        assertEquals(listOf("replied"), server.listRequests.map { it.parameters["sort"] })
        assertEquals(MyPostsView.DEFAULT, page.myPostsView)
        assertNull(page.fallbackNote)
    }

    @Test
    fun `a group sends posting and the forum id`() = runTest {
        val server = Server(pinToTestScheduler())

        server.repository().getMyPostsPage(groups, 1, view(forum = 50798L))

        assertEquals(listOf("posting"), server.statuses)
        assertEquals(listOf("50798"), server.forums)
        assertEquals(listOf("replied"), server.sorts)
        assertEquals(listOf("1"), server.pages)
    }

    @Test
    fun `unread alone sends the unread status and no forum id`() = runTest {
        val server = Server(pinToTestScheduler())

        server.repository().getMyPostsPage(groups, 1, view(unread = true))

        assertEquals(listOf("unread"), server.statuses)
        assertEquals(listOf<String?>(null), server.forums)
    }

    @Test
    fun `unread with a group sends the unread status and the forum id`() = runTest {
        val server = Server(pinToTestScheduler())

        server.repository().getMyPostsPage(groups, 1, view(unread = true, forum = 50798L))

        assertEquals(listOf("unread"), server.statuses)
        assertEquals(listOf("50798"), server.forums)
    }

    @Test
    fun `each sort sends its own parameter on the browse page`() = runTest {
        val server = Server(pinToTestScheduler())
        val repository = server.repository()

        MyPostsSort.entries.forEach { repository.getMyPostsPage(groups, 1, view(unread = true, sort = it)) }

        assertEquals(listOf("replied", "started", "started_"), server.sorts)
    }

    @Test
    fun `a later page asks for its own page number`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, BrowsePageFixtures.UNREAD_ALL_GROUPS_PAGE_1) }

        server.repository().getMyPostsPage(groups, 3, view(unread = true))

        assertEquals(listOf("3"), server.pages)
    }

    // ---- The reader: the rows ----

    @Test
    fun `the cards follow the order of the page and name the group of each row`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, BrowsePageFixtures.MY_POSTS_ALL_GROUPS) }

        val page = server.repository().getMyPostsPage(groups, 1, view(forum = 50798L))

        assertEquals(rowIds(BrowsePageFixtures.MY_POSTS_ALL_GROUPS), page.items.map { it.id.value })
        // 22 rows of the test group, 6 of groups the user is not in (as far as this test knows).
        assertEquals(22, page.items.count { it.groupName == testGroup.name })
        assertEquals(22, page.items.count { it.groupId == testGroup.id })
        val unknown = page.items.filter { it.groupId == GroupId(0L) }
        assertEquals(6, unknown.size)
        assertTrue(unknown.all { it.groupName.isEmpty() })
    }

    @Test
    fun `a page that is one page long has no more`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, BrowsePageFixtures.MY_POSTS_TEST_GROUP) }

        val page = server.repository().getMyPostsPage(groups, 1, view(forum = 50798L))

        assertEquals(22, page.items.size)
        assertFalse(page.hasMore)
        assertNull(page.fallbackNote)
        assertEquals(view(forum = 50798L), page.myPostsView)
    }

    @Test
    fun `a paged unread view has more pages and pages by the same view`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, BrowsePageFixtures.UNREAD_ALL_GROUPS_PAGE_1) }

        val page = server.repository().getMyPostsPage(groups, 1, view(unread = true))

        assertEquals(50, page.items.size)
        assertTrue(page.hasMore)
        assertEquals(view(unread = true), page.myPostsView)
    }

    @Test
    fun `a parsed empty result is an empty list with no note and no plain list`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, """<table id="newest_topics"><tbody></tbody></table>""") }

        val page = server.repository().getMyPostsPage(groups, 1, view(unread = true, forum = 42L))

        assertTrue(page.items.isEmpty())
        assertNull(page.fallbackNote)
        assertFalse(page.hasMore)
        assertTrue(server.listRequests.isEmpty())
    }

    // ---- The reader: the two failure branches ----

    @Test
    fun `a redirect to the login page is session expiry and not a fallback`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.Found, location = "https://www.ravelry.com/login") }

        assertFailsWith<SessionExpiredException> { server.repository().getMyPostsPage(groups, 1, view(unread = true)) }
        assertTrue(server.listRequests.isEmpty())
    }

    @Test
    fun `a 401 is session expiry and not a fallback`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.Unauthorized) }

        assertFailsWith<SessionExpiredException> { server.repository().getMyPostsPage(groups, 1, view(forum = 42L)) }
    }

    @Test
    fun `a 403 is not session expiry and falls back to the plain list with the note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.Forbidden) }

        val page = server.repository().getMyPostsPage(groups, 1, view(forum = 42L, sort = MyPostsSort.STARTED_NEWEST))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        // The plain list is in the sort of the chosen view and has no filter.
        assertEquals(listOf("started"), server.listRequests.map { it.parameters["sort"] })
        assertEquals(listOf(302L, 301L), page.items.map { it.id.value })
        assertEquals(MyPostsView(sort = MyPostsSort.STARTED_NEWEST), page.myPostsView)
    }

    @Test
    fun `a 500 falls back to the plain list with the note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }

        val page = server.repository().getMyPostsPage(groups, 1, view(unread = true))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(listOf(302L, 301L), page.items.map { it.id.value })
        assertEquals(MyPostsView.DEFAULT, page.myPostsView)
    }

    @Test
    fun `a page with a changed layout falls back to the plain list with the note`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, "<html><body><div>New design</div></body></html>") }

        val page = server.repository().getMyPostsPage(groups, 1, view(forum = 50798L))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(2, page.items.size)
    }

    @Test
    fun `a row that cannot be read falls back instead of showing a part of the list`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = {
            Answer(
                HttpStatusCode.OK,
                BrowsePageFixtures.MY_POSTS_TEST_GROUP
                    .replaceFirst("""<td class="preferred"><a href=""", """<td class="preferred"><b href="""),
            )
        }

        val page = server.repository().getMyPostsPage(groups, 1, view(forum = 50798L))

        assertEquals(FEED_FALLBACK_NOTE, page.fallbackNote)
        assertEquals(2, page.items.size)
    }

    @Test
    fun `a plain list that fails after a browse failure throws`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }
        server.listFailing = true

        assertFailsWith<IllegalStateException> { server.repository().getMyPostsPage(groups, 1, view(unread = true)) }
    }

    @Test
    fun `a failure on a later page throws so the list on screen stays`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }

        assertFailsWith<IllegalStateException> { server.repository().getMyPostsPage(groups, 2, view(unread = true)) }
        assertTrue(server.listRequests.isEmpty())
    }

    @Test
    fun `a later page with no rows throws so the list on screen stays`() = runTest {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, """<table id="newest_topics"><tbody></tbody></table>""") }

        assertFailsWith<com.myhobbyislearning.fibersocial.feed.browse.BrowseLayoutException> {
            server.repository().getMyPostsPage(groups, 2, view(unread = true))
        }
    }

    // ---- The view model ----

    private fun CoroutineScope.viewModel(device: TestDevice, server: Server) = FeedViewModel(
        server.repository(), this, FakeGroupOrderStore(), device.lastViewed, device.lastDestination,
        viewStateStore = device.viewState,
        onUserKnown = { user, _ -> device.logIn(user.accountKey) },
    )

    private suspend fun TestScope.openMyPosts(vm: FeedViewModel) {
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        vm.selectMyPosts()
        awaitChildren(coroutineContext[Job]!!)
    }

    private fun FeedViewModel.loaded() = assertIs<FeedState.Loaded>(state.value)

    private fun FeedViewModel.ids() = loaded().items.map { it.id.value }

    private val twoRows get() = BrowsePageFixtures.MY_POSTS_TEST_GROUP

    @Test
    fun `choosing unread reloads My Posts from page 1 on the unread page`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, twoRows) }
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)

        vm.setMyPostsShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("unread"), server.statuses)
        assertEquals(rowIds(twoRows), vm.ids())
        assertEquals(view(unread = true), vm.loaded().myPostsView)
        assertEquals("unread", vm.myPostsShowChoice.value)
    }

    @Test
    fun `choosing a group reloads My Posts and the group choice is the forum id`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val vm = viewModel(device, server)
            openMyPosts(vm)

            vm.setMyPostsGroupChoice("42")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("posting"), server.statuses)
            assertEquals(listOf("42"), server.forums)
            assertEquals("42", vm.myPostsGroupChoice.value)
            assertEquals("42", device.viewState.load("myposts", "group"))
        }

    @Test
    fun `choosing all groups again removes the saved group and shows the plain list`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val vm = viewModel(device, server)
            openMyPosts(vm)
            vm.setMyPostsGroupChoice("42")
            awaitChildren(coroutineContext[Job]!!)

            vm.setMyPostsGroupChoice(MY_POSTS_ALL_GROUPS)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.myPostsGroupChoice.value)
            assertNull(device.viewState.load("myposts", "group"))
            assertEquals(MyPostsView.DEFAULT, vm.loaded().myPostsView)
            assertEquals(listOf(302L, 301L), vm.ids())
        }

    @Test
    fun `the same choice again reloads nothing`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, twoRows) }
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)
        vm.setMyPostsShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)

        vm.setMyPostsShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(1, server.browseRequests.size)
    }

    @Test
    fun `a saved choice of the account is used for the first My Posts page after a restart`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val first = viewModel(device, Server(pinToTestScheduler()))
            openMyPosts(first)
            first.setMyPostsShowChoice("unread")
            first.setMyPostsGroupChoice("42")
            first.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)
            device.accounts.detachAccount()

            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val second = viewModel(device, server)
            openMyPosts(second)

            assertEquals("unread", second.myPostsShowChoice.value)
            assertEquals("42", second.myPostsGroupChoice.value)
            assertEquals(listOf("unread"), server.statuses)
            assertEquals(listOf("42"), server.forums)
            assertEquals(listOf("started"), server.sorts)
        }

    @Test
    fun `the My Posts choices are apart from the group feed choices`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, twoRows) }
        val vm = viewModel(device, server)
        openMyPosts(vm)

        vm.setMyPostsShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)

        assertNull(vm.showChoice.value)
        assertNull(device.viewState.load("feed", "show"))
        assertEquals("unread", device.viewState.load("myposts", "show"))
    }

    @Test
    fun `a saved group the user left counts as every group`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("42")
        device.viewState.save("myposts", "group", "999")
        device.accounts.detachAccount()
        val server = Server(pinToTestScheduler())
        val vm = viewModel(device, server)

        openMyPosts(vm)

        assertTrue(server.browseRequests.isEmpty())
        assertEquals(MyPostsView.DEFAULT, vm.loaded().myPostsView)
    }

    @Test
    fun `an unknown saved show id gives all posts`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("42")
        device.viewState.save("myposts", "show", "everything")
        device.accounts.detachAccount()
        val server = Server(pinToTestScheduler())
        val vm = viewModel(device, server)

        openMyPosts(vm)

        assertTrue(server.browseRequests.isEmpty())
    }

    @Test
    fun `the next page continues the view the list was built with`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, BrowsePageFixtures.UNREAD_ALL_GROUPS_PAGE_1) }
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)
        vm.setMyPostsShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(vm.loaded().hasMore)

        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("1", "2"), server.pages)
        assertEquals(listOf("unread", "unread"), server.statuses)
        assertEquals(100, vm.loaded().items.size)
    }

    @Test
    fun `a failed browse page shows the plain list with a note and later pages stay on the plain list`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.InternalServerError) }
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)

            vm.setMyPostsShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(FEED_FALLBACK_NOTE, vm.loaded().fallbackNote)
            assertEquals("unread", vm.myPostsShowChoice.value)
            assertEquals(MyPostsView.DEFAULT, vm.loaded().myPostsView)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, server.browseRequests.size)
            assertEquals("2", server.listRequests.last().parameters["page"])
        }

    @Test
    fun `a pull to refresh tries the browse page again`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.InternalServerError) }
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)
        vm.setMyPostsShowChoice("unread")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(FEED_FALLBACK_NOTE, vm.loaded().fallbackNote)

        server.answer = { Answer(HttpStatusCode.OK, twoRows) }
        vm.refresh()
        awaitChildren(coroutineContext[Job]!!)

        assertNull(vm.loaded().fallbackNote)
        assertEquals(rowIds(twoRows), vm.ids())
    }

    @Test
    fun `a login redirect during a reload reaches the session expired signal and restores the choices`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            openMyPosts(vm)
            val before = vm.ids()
            server.answer = { Answer(HttpStatusCode.Found, location = "https://www.ravelry.com/login") }

            vm.setMyPostsShowChoice("unread")
            vm.sessionExpired.awaitSignal()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, vm.ids())
            assertNull(vm.myPostsShowChoice.value)
            assertNull(device.viewState.load("myposts", "show"))
        }

    @Test
    fun `two quick changes and a failed reload put all choices back and page the plain list`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            openMyPosts(vm)
            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)
            val before = vm.ids()
            server.answer = { Answer(HttpStatusCode.InternalServerError) }
            server.listFailing = true

            vm.setMyPostsShowChoice("unread")
            vm.setMyPostsGroupChoice("42")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, vm.ids())
            assertEquals("started", vm.myPostsSortChoice.value)
            assertNull(vm.myPostsShowChoice.value)
            assertNull(vm.myPostsGroupChoice.value)
            assertNull(device.viewState.load("myposts", "show"))
            assertNull(device.viewState.load("myposts", "group"))
            assertEquals("started", device.viewState.load("myposts", "sort"))
            assertEquals(MyPostsView(sort = MyPostsSort.STARTED_NEWEST), vm.loaded().myPostsView)

            server.listFailing = false
            val browseBefore = server.browseRequests.size
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(browseBefore, server.browseRequests.size)
            assertEquals("2", server.listRequests.last().parameters["page"])
        }

    @Test
    fun `a failed change puts back a saved choice and the one that was never saved`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val vm = viewModel(device, server)
            openMyPosts(vm)
            vm.setMyPostsShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)
            server.answer = { Answer(HttpStatusCode.InternalServerError) }
            server.listFailing = true

            vm.setMyPostsShowChoice("all")
            vm.setMyPostsGroupChoice("42")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("unread", vm.myPostsShowChoice.value)
            assertNull(vm.myPostsGroupChoice.value)
            assertEquals("unread", device.viewState.load("myposts", "show"))
            assertNull(device.viewState.load("myposts", "group"))
        }

    @Test
    fun `a My Posts sort change that fails also puts back the group feed choices`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val vm = viewModel(device, server)
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = vm.ids()
            server.groupGate = CompletableDeferred()
            server.listGate = CompletableDeferred()
            server.listFailing = true

            // A group feed change that is still loading, then Posts, then a My Posts sort change.
            vm.setFeedSortChoice("started")
            vm.selectMyPosts()
            vm.setMyPostsSortChoice("started")
            server.groupGate!!.complete(Unit)
            server.listGate!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, vm.ids())
            assertNull(vm.feedSortChoice.value)
            assertNull(vm.myPostsSortChoice.value)
            assertNull(device.viewState.load("feed", "sort"))
            assertNull(device.viewState.load("myposts", "sort"))
            assertEquals(kalHub, vm.loaded().selectedGroup)
        }

    @Test
    fun `a reset clears the My Posts choices so the next account does not see them`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)
            vm.setMyPostsShowChoice("unread")
            vm.setMyPostsGroupChoice("42")
            awaitChildren(coroutineContext[Job]!!)

            vm.resetSession()

            assertNull(vm.myPostsShowChoice.value)
            assertNull(vm.myPostsGroupChoice.value)
        }

    @Test
    fun `a show and a group chosen before the account is known are kept for the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.OK, twoRows) }
            val vm = viewModel(device, server)
            vm.setMyPostsShowChoice("unread")
            vm.setMyPostsGroupChoice("42")
            awaitChildren(coroutineContext[Job]!!)

            openMyPosts(vm)

            assertEquals("unread", vm.myPostsShowChoice.value)
            assertEquals("42", vm.myPostsGroupChoice.value)
            assertEquals("unread", device.viewState.load("myposts", "show"))
            assertEquals("42", device.viewState.load("myposts", "group"))
            assertEquals(listOf("unread"), server.statuses)
            assertEquals(listOf("42"), server.forums)
        }

    @Test
    fun `all groups chosen before the account is known removes the stored group of the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.logIn("42")
            device.viewState.save("myposts", "group", "42")
            device.accounts.detachAccount()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            vm.setMyPostsGroupChoice(MY_POSTS_ALL_GROUPS)
            awaitChildren(coroutineContext[Job]!!)

            openMyPosts(vm)

            assertNull(vm.myPostsGroupChoice.value)
            assertNull(device.viewState.load("myposts", "group"))
            assertTrue(server.browseRequests.isEmpty())
            assertEquals(MyPostsView.DEFAULT, vm.loaded().myPostsView)
        }

    @Test
    fun `a saved group id that is not a number counts as every group`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("42")
        device.viewState.save("myposts", "group", "kal-hub")
        device.viewState.save("myposts", "show", "unread")
        device.accounts.detachAccount()
        val server = Server(pinToTestScheduler())
        server.answer = { Answer(HttpStatusCode.OK, twoRows) }
        val vm = viewModel(device, server)

        openMyPosts(vm)

        assertEquals(listOf("unread"), server.statuses)
        assertEquals(listOf<String?>(null), server.forums)
        assertEquals(view(unread = true), vm.loaded().myPostsView)
    }

    @Test
    fun `a browse page that fails when My Posts opens shows the plain list with the note`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.logIn("42")
            device.viewState.save("myposts", "show", "unread")
            device.accounts.detachAccount()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.InternalServerError) }
            val vm = viewModel(device, server)

            openMyPosts(vm)

            assertEquals(FEED_FALLBACK_NOTE, vm.loaded().fallbackNote)
            assertEquals(MyPostsView.DEFAULT, vm.loaded().myPostsView)
            assertEquals(listOf(302L, 301L), vm.ids())
        }

    @Test
    fun `a browse page that fails when My Posts is restored shows the plain list with the note`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.logIn("42")
            device.viewState.save("myposts", "group", "42")
            device.lastDestination.save(LastDestination.MyPosts)
            device.accounts.detachAccount()
            val server = Server(pinToTestScheduler())
            server.answer = { Answer(HttpStatusCode.InternalServerError) }
            val vm = viewModel(device, server)

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.loaded().myPosts)
            assertEquals(FEED_FALLBACK_NOTE, vm.loaded().fallbackNote)
            assertEquals(MyPostsView.DEFAULT, vm.loaded().myPostsView)
            assertEquals(listOf("42"), server.forums)
        }

    @Test
    fun `a reset cancels a My Posts change that waits for its page so no expiry is signalled`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)
            val signals = mutableListOf<Unit>()
            backgroundScope.launch { vm.sessionExpired.collect { signals += it } }
            val gate = CompletableDeferred<Unit>()
            server.browseGate = gate
            server.answer = { Answer(HttpStatusCode.Found, location = "https://www.ravelry.com/login") }

            vm.setMyPostsShowChoice("unread")
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(signals.isEmpty())
            assertIs<FeedState.Loading>(vm.state.value)
        }
}
