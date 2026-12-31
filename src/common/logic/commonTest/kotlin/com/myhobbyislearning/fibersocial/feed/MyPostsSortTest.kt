package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.http.Url
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * My Posts sort (issue #779): the request each choice sends, the order of the rows, the saved
 * choice of each account, and the reload from page 1.
 *
 * The fixture has three topics whose order differs for each sort, as Ravelry would return it:
 *
 * | topic | started    | last reply | `replied` | `started` | `started_` |
 * |-------|------------|------------|-----------|-----------|------------|
 * | 1     | 2024/01/01 | 2024/03/01 | 1st       | 2nd       | 2nd        |
 * | 2     | 2024/02/01 | 2024/02/05 | 2nd       | 1st       | 3rd        |
 * | 3     | 2023/12/01 | 2024/01/15 | 3rd       | 3rd       | 1st        |
 *
 * Page 2 of each sort holds topic 4 (the oldest by both dates).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MyPostsSortTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private class Server(
        private val dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        private val userJson: String = CURRENT_USER_JSON,
    ) {
        /** Every filtered_topics request, in order. */
        val requests = mutableListOf<Url>()
        var failing = false

        /** When set, a group topic list request fails. */
        var groupFailing = false

        /** When set, the request for page 2 waits for it. */
        var pageTwoGate: CompletableDeferred<Unit>? = null

        /** When set, the next page 1 request waits for it (the gate is read when it starts). */
        var filteredGate: CompletableDeferred<Unit>? = null

        val sorts: List<String?> get() = requests.map { it.parameters["sort"] }
        val pages: List<String?> get() = requests.map { it.parameters["page"] }

        fun repository() = FeedRepository(
            suspendableRoutingApiClient(dispatcher = dispatcher) { url ->
                val path = url.encodedPath
                when {
                    path.contains("/current_user") -> userJson
                    path.contains("memberships") -> MEMBERSHIPS_HTML
                    path.contains("/groups/search") -> GROUPS_JSON
                    path.contains("filtered_topics") -> filtered(url)
                    path.contains("/forums/") -> {
                        check(!groupFailing) { "The group request failed" }
                        topicsJson(100L)
                    }
                    path.contains("/topics/") -> detail(path.split("/topics/")[1].removeSuffix(".json").toLong())
                    else -> error("Unexpected: $path")
                }
            },
            messagesEnabled = true,
        )

        private suspend fun filtered(url: Url): String {
            requests += url
            val gate = filteredGate
            gate?.await()
            check(!failing) { "The request failed" }
            val page = url.parameters["page"]?.toInt() ?: 1
            if (page == 2) pageTwoGate?.await()
            val ids = if (page == 2) {
                listOf(4L)
            } else {
                when (url.parameters["sort"]) {
                    "replied" -> listOf(1L, 2L, 3L)
                    "started" -> listOf(2L, 1L, 3L)
                    "started_" -> listOf(3L, 1L, 2L)
                    else -> error("Unexpected sort ${url.parameters["sort"]}")
                }
            }
            val entries = ids.joinToString(",") { """{"id":$it,"title":"Topic $it","forum_id":42}""" }
            return """{"topics":[$entries],"paginator":{"page":$page,"page_count":2,"results":4}}"""
        }

        private fun detail(id: Long): String = when (id) {
            1L -> topicDetailJson(1L, repliedAt = "2024/03/01 00:00:00 +0000", createdAt = "2024/01/01 00:00:00 +0000")
            2L -> topicDetailJson(2L, repliedAt = "2024/02/05 00:00:00 +0000", createdAt = "2024/02/01 00:00:00 +0000")
            3L -> topicDetailJson(3L, repliedAt = "2024/01/15 00:00:00 +0000", createdAt = "2023/12/01 00:00:00 +0000")
            4L -> topicDetailJson(4L, repliedAt = "2023/06/01 00:00:00 +0000", createdAt = "2023/05/01 00:00:00 +0000")
            else -> topicDetailJson(id)
        }
    }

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

    @Test
    fun `my posts asks for the last activity order when nothing was chosen`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)

            openMyPosts(vm)

            assertEquals(listOf("replied"), server.sorts)
            assertEquals(listOf(1L, 2L, 3L), vm.ids())
        }

    @Test
    fun `choosing original post date asks for started and shows the newest started topic first`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)

            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("replied", "started"), server.sorts)
            // Topic 2 started last but has an older reply than topic 1: the server order stays.
            assertEquals(listOf(2L, 1L, 3L), vm.ids())
        }

    @Test
    fun `choosing oldest started asks for started with an underscore and shows the oldest topic first`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)

            vm.setMyPostsSortChoice("started_oldest")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("started_", server.sorts.last())
            assertEquals(listOf(3L, 1L, 2L), vm.ids())
        }

    @Test
    fun `choosing last activity again asks for replied`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)
        vm.setMyPostsSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        vm.setMyPostsSortChoice("last_activity")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("replied", "started", "replied"), server.sorts)
        assertEquals(listOf(1L, 2L, 3L), vm.ids())
    }

    @Test
    fun `an unknown saved id gives the default order`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("42")
        device.viewState.save("myposts", "sort", "by_colour")
        device.accounts.detachAccount()
        val server = Server(pinToTestScheduler())
        val vm = viewModel(device, server)

        openMyPosts(vm)

        assertEquals(listOf("replied"), server.sorts)
        assertEquals(MyPostsSort.LAST_ACTIVITY, MyPostsSort.fromId(vm.myPostsSortChoice.value))
    }

    @Test
    fun `a saved choice is used for the first page of my posts after a restart`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val first = viewModel(device, Server(pinToTestScheduler()))
            openMyPosts(first)
            first.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)
            device.accounts.detachAccount()

            val server = Server(pinToTestScheduler())
            val second = viewModel(device, server)
            openMyPosts(second)

            assertEquals("started", second.myPostsSortChoice.value)
            assertEquals(listOf("started"), server.sorts)
            assertEquals(listOf(2L, 1L, 3L), second.ids())
        }

    @Test
    fun `an account switch loads the sort of that account`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        val alice = viewModel(device, Server(pinToTestScheduler()))
        openMyPosts(alice)
        alice.setMyPostsSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)
        alice.resetSession()
        device.accounts.detachAccount()

        val bobServer = Server(pinToTestScheduler(), userJson = """{"user":{"id":77,"username":"bob"}}""")
        val bob = viewModel(device, bobServer)
        openMyPosts(bob)
        assertNull(bob.myPostsSortChoice.value)
        assertEquals(listOf("replied"), bobServer.sorts)
        bob.setMyPostsSortChoice("started_oldest")
        awaitChildren(coroutineContext[Job]!!)
        bob.resetSession()
        device.accounts.detachAccount()

        val aliceAgain = viewModel(device, Server(pinToTestScheduler()))
        aliceAgain.load()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("started", aliceAgain.myPostsSortChoice.value)
    }

    @Test
    fun `a reset clears the sort so the next account does not see it`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = viewModel(TestDevice(), Server(pinToTestScheduler()))
            openMyPosts(vm)
            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            vm.resetSession()

            assertNull(vm.myPostsSortChoice.value)
        }

    @Test
    fun `the sort is saved apart from the feed show choice`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        val vm = viewModel(device, Server(pinToTestScheduler()))
        openMyPosts(vm)

        vm.setMyPostsSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals("started", device.viewState.load("myposts", "sort"))
        assertNull(device.viewState.load("feed", "show"))
    }

    @Test
    fun `changing the sort reloads from page one and the next page follows the new sort`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(1L, 2L, 3L, 4L), vm.ids())

            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            // Page 1 again, in the new order, with page 2 still to load.
            assertEquals(listOf("1", "2", "1"), server.pages)
            assertEquals(listOf(2L, 1L, 3L), vm.ids())
            assertEquals(2, vm.loaded().nextPage)
            assertTrue(vm.loaded().hasMore)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("1", "2", "1", "2"), server.pages)
            assertEquals("started", server.sorts.last())
            assertEquals(listOf(2L, 1L, 3L, 4L), vm.ids())
            assertEquals(vm.ids().distinct(), vm.ids())
        }

    @Test
    fun `a page that was loading when the sort changed is dropped so no row comes twice`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            openMyPosts(vm)
            server.pageTwoGate = CompletableDeferred()
            vm.loadMore()
            // The request for page 2 of the old order waits on its gate.
            assertTrue(vm.loaded().loadingMore)

            vm.setMyPostsSortChoice("started")
            server.pageTwoGate?.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(2L, 1L, 3L), vm.ids())
            assertEquals(false, vm.loaded().loadingMore)
            assertEquals(2, vm.loaded().nextPage)
        }

    @Test
    fun `choosing the sort that is already shown reloads nothing`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)

        vm.setMyPostsSortChoice("last_activity")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("replied"), server.sorts)
    }

    @Test
    fun `a failed reload shows the old list again and keeps the old choice`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            openMyPosts(vm)

            server.failing = true
            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L, 3L), vm.ids())
            assertNull(vm.myPostsSortChoice.value)
            assertNull(device.viewState.load("myposts", "sort"))
        }

    @Test
    fun `a failed reload puts a saved choice back and does not invent one`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            openMyPosts(vm)
            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            server.failing = true
            vm.setMyPostsSortChoice("started_oldest")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("started", vm.myPostsSortChoice.value)
            assertEquals("started", device.viewState.load("myposts", "sort"))
            assertEquals(listOf(2L, 1L, 3L), vm.ids())
        }

    @Test
    fun `two changes in a row where the second fails restore the choice of the list on screen`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            openMyPosts(vm)
            val gate = CompletableDeferred<Unit>()
            server.filteredGate = gate

            vm.setMyPostsSortChoice("started")
            server.filteredGate = null
            server.failing = true
            vm.setMyPostsSortChoice("started_oldest")
            server.failing = false
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L, 3L), vm.ids())
            assertNull(vm.myPostsSortChoice.value)
            assertNull(device.viewState.load("myposts", "sort"))
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("replied", server.sorts.last())
            assertEquals("2", server.pages.last())
        }

    @Test
    fun `a group switch that fails during a sort reload restores the choice of the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            openMyPosts(vm)
            val group = vm.loaded().groups.first()
            val gate = CompletableDeferred<Unit>()
            server.filteredGate = gate

            vm.setMyPostsSortChoice("started")
            server.filteredGate = null
            server.groupFailing = true
            vm.selectGroup(group)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L, 3L), vm.ids())
            assertNull(vm.myPostsSortChoice.value)
            assertNull(device.viewState.load("myposts", "sort"))
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("replied", server.sorts.last())
            assertEquals("2", server.pages.last())
        }

    @Test
    fun `a change made while the first page loads still saves my posts as the last destination`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val gate = CompletableDeferred<Unit>()
            server.filteredGate = gate

            vm.selectMyPosts()
            vm.setMyPostsSortChoice("started")
            server.filteredGate = null
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(2L, 1L, 3L), vm.ids())
            assertEquals(LastDestination.MyPosts, device.lastDestination.load())
        }

    @Test
    fun `a choice made on the group feed is saved but reloads nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(pinToTestScheduler())
            val vm = viewModel(TestDevice(), server)
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(server.requests.isEmpty())
            assertEquals("started", vm.myPostsSortChoice.value)
            assertEquals(false, vm.loaded().myPosts)
        }

    @Test
    fun `a refresh keeps the chosen sort`() = runTest(UnconfinedTestDispatcher()) {
        val server = Server(pinToTestScheduler())
        val vm = viewModel(TestDevice(), server)
        openMyPosts(vm)
        vm.setMyPostsSortChoice("started")
        awaitChildren(coroutineContext[Job]!!)

        vm.refresh()
        awaitChildren(coroutineContext[Job]!!)

        assertEquals("started", server.sorts.last())
        assertEquals(listOf(2L, 1L, 3L), vm.ids())
    }

    @Test
    fun `a choice made before the account is known is kept for the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val server = Server(pinToTestScheduler())
            val vm = viewModel(device, server)
            vm.setMyPostsSortChoice("started")
            awaitChildren(coroutineContext[Job]!!)

            openMyPosts(vm)

            assertEquals("started", vm.myPostsSortChoice.value)
            assertEquals("started", device.viewState.load("myposts", "sort"))
            assertEquals("started", server.sorts.last())
        }
}
