package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.testing.awaitArrival
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class GroupPreviewViewModelTest {
    private val lace = Group(id = GroupId(1L), name = "Lace Knitters", permalink = "lace-knitters", forumId = ForumId(11L))

    /** Topic list + per-topic detail, the two calls getFeedItemsPage makes. */
    private fun previewClient(topicIds: List<Long>, pageCount: Int = 1) = routingApiClient { path ->
        when {
            path.contains("/topics.json") -> """{"topics":[${
                topicIds.joinToString(",") { """{"id":$it,"title":"Topic $it"}""" }
            }],"paginator":{"page":1,"page_count":$pageCount}}"""
            else -> {
                val id = path.substringAfter("/topics/").substringBefore(".json")
                """{"topic":{"id":$id,"title":"Topic $id","posts_count":1,
                    "created_by":{"username":"knitwit"}}}"""
            }
        }
    }

    @Test
    fun `open loads the group's topics`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupPreviewViewModel(FeedRepository(previewClient(listOf(100L, 101L)), messagesEnabled = true), this)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
        assertEquals(lace, state.group)
        assertEquals(setOf(TopicId(100L), TopicId(101L)), state.items.map { it.id }.toSet())
    }

    @Test
    fun `state starts hidden and returns to hidden on close`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupPreviewViewModel(FeedRepository(previewClient(listOf(100L)), messagesEnabled = true), this)
        assertIs<GroupPreviewState.Hidden>(vm.state.value)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        vm.close()
        assertIs<GroupPreviewState.Hidden>(vm.state.value)
    }

    @Test
    fun `a load that lands after the preview closed is dropped`() = runTest(UnconfinedTestDispatcher()) {
        // Otherwise the screen reopens itself under a user who already backed out of it.
        val vm = GroupPreviewViewModel(FeedRepository(previewClient(listOf(100L)), messagesEnabled = true), this)
        vm.open(lace)
        vm.close()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<GroupPreviewState.Hidden>(vm.state.value)
    }

    @Test
    fun `a failure that lands after the preview closed is dropped`() = runTest(UnconfinedTestDispatcher()) {
        // VM-B3: the success path was guarded, the failure path was not, so a late failure
        // popped a screen the user had already left back open as an error.
        val release = CompletableDeferred<Unit>()
        val vm = GroupPreviewViewModel(
            FeedRepository(
                suspendableRoutingApiClient {
                    release.await()
                    error("boom")
                },
                messagesEnabled = true,
            ),
            this,
        )
        vm.open(lace)
        vm.close()
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<GroupPreviewState.Hidden>(vm.state.value)
    }

    @Test
    fun `a load from a closed preview does not land on a reopened preview of the same group`() =
        runTest(UnconfinedTestDispatcher()) {
            // Same group id both times, so only the preview generation tells them apart.
            val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
            // MockEngine serves requests on IO threads, so arrival order is not call order.
            // The test waits for the first request to arrive before it issues the second.
            val firstArrived = CompletableDeferred<Unit>()
            // A plain var is safe: the test issues the second request only after the first arrived.
            var calls = 0
            val vm = GroupPreviewViewModel(
                FeedRepository(
                    suspendableRoutingApiClient { url ->
                        if (url.encodedPath.contains("/topics.json")) {
                            val gate = gates[calls++]
                            firstArrived.complete(Unit)
                            gate.await()
                        }
                        """{"topics":[],"paginator":{"page":1,"page_count":1}}"""
                    },
                    messagesEnabled = true,
                ),
                this,
            )
            vm.open(lace)
            val firstLoad = coroutineContext[Job]!!.children.single()
            firstArrived.awaitArrival()
            vm.close()
            vm.open(lace)
            gates[0].complete(Unit)
            // Wait until the stale load has finished, or the assertion could run before it lands.
            firstLoad.join()
            // The first load is stale; only the second one may resolve the reopened preview.
            assertIs<GroupPreviewState.Loading>(vm.state.value)
            gates[1].complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<GroupPreviewState.Loaded>(vm.state.value)
        }

    @Test
    fun `a page fetch from a closed preview does not land on a reopened preview of the same group`() =
        runTest(UnconfinedTestDispatcher()) {
            val release = CompletableDeferred<Unit>()
            // The page fetch and the reopen race on IO threads, so the test waits for the
            // page fetch to arrive before it reopens. Then call 2 is always the reopen.
            val pageFetchArrived = CompletableDeferred<Unit>()
            // A plain var is safe: the test issues the reopen only after the page fetch arrived.
            var topicCalls = 0
            val vm = GroupPreviewViewModel(
                FeedRepository(
                    suspendableRoutingApiClient { url ->
                        val path = url.encodedPath
                        if (path.contains("/topics.json")) {
                            // Call 0 is the first open, call 1 the page fetch, call 2 the reopen.
                            if (topicCalls++ == 1) {
                                pageFetchArrived.complete(Unit)
                                release.await()
                            }
                            """{"topics":[{"id":100,"title":"Topic 100"}],"paginator":{"page":1,"page_count":2}}"""
                        } else {
                            """{"topic":{"id":100,"title":"Topic 100","posts_count":1,
                                "created_by":{"username":"knitwit"}}}"""
                        }
                    },
                    messagesEnabled = true,
                ),
                this,
            )
            vm.open(lace)
            vm.state.first { it is GroupPreviewState.Loaded }
            vm.loadMore()
            val pageFetch = coroutineContext[Job]!!.children.single()
            pageFetchArrived.awaitArrival()
            vm.close()
            vm.open(lace)
            vm.state.first { it is GroupPreviewState.Loaded }
            release.complete(Unit)
            pageFetch.join()
            val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
            assertEquals(1, state.page)
            assertEquals(1, state.items.size)
            assertEquals(false, state.loadingMore)
        }

    @Test
    fun `a late failure for one group does not overwrite another group's preview`() = runTest(UnconfinedTestDispatcher()) {
        val release = CompletableDeferred<Unit>()
        val other = Group(id = GroupId(2L), name = "Sock Knitters", permalink = "sock-knitters", forumId = ForumId(12L))
        val vm = GroupPreviewViewModel(
            FeedRepository(
                suspendableRoutingApiClient { url ->
                    if (url.encodedPath.contains("/11/")) {
                        release.await()
                        error("boom")
                    }
                    """{"topics":[],"paginator":{"page":1,"page_count":1}}"""
                },
                messagesEnabled = true,
            ),
            this,
        )
        vm.open(lace)
        vm.open(other)
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
        assertEquals(other, state.group)
    }

    @Test
    fun `session expiry leaves an error to retry instead of loading forever`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupPreviewViewModel(FeedRepository(sessionExpiredApiClient(), messagesEnabled = true), this)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(lace, assertIs<GroupPreviewState.Error>(vm.state.value).group)
    }

    @Test
    fun `loadMore appends the next page`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupPreviewViewModel(FeedRepository(previewClient(listOf(100L), pageCount = 2), messagesEnabled = true), this)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<GroupPreviewState.Loaded>(vm.state.value).hasMore)
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
        assertEquals(2, state.page)
        // Same stub for both pages, so the ids repeat — what matters is that page 2 was
        // appended rather than replacing page 1.
        assertEquals(2, state.items.size)
    }

    @Test
    fun `loadMore is ignored on the last page`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupPreviewViewModel(FeedRepository(previewClient(listOf(100L)), messagesEnabled = true), this)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, assertIs<GroupPreviewState.Loaded>(vm.state.value).items.size)
    }

    @Test
    fun `a failure is retryable and keeps naming the group`() = runTest(UnconfinedTestDispatcher()) {
        var fail = true
        val vm = GroupPreviewViewModel(
            FeedRepository(
                routingApiClient { path ->
                    if (fail) throw RuntimeException("boom")
                    if (path.contains("/topics.json")) {
                        """{"topics":[{"id":100,"title":"T"}],"paginator":{"page":1,"page_count":1}}"""
                    } else {
                        """{"topic":{"id":100,"title":"T","posts_count":1,
                            "created_by":{"username":"knitwit"}}}"""
                    }
                },
                messagesEnabled = true,
            ),
            this,
        )
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        val error = assertIs<GroupPreviewState.Error>(vm.state.value)
        assertEquals(lace, error.group)
        assertTrue(error.message.contains("Lace Knitters"))

        fail = false
        vm.retry()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<GroupPreviewState.Loaded>(vm.state.value)
    }

    @Test
    fun `a group with no topics is Loaded and empty rather than an error`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = GroupPreviewViewModel(FeedRepository(previewClient(emptyList()), messagesEnabled = true), this)
            vm.open(lace)
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
            assertTrue(state.items.isEmpty())
        }

    @Test
    fun `retry from hidden does nothing`() = runTest(UnconfinedTestDispatcher()) {
        val calls = RequestCounter()
        val vm = GroupPreviewViewModel(
            FeedRepository(routingApiClient { calls.increment(); """{"topics":[]}""" }, messagesEnabled = true),
            this,
        )
        vm.retry()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<GroupPreviewState.Hidden>(vm.state.value)
        assertEquals(0, calls.count)
    }

    @Test
    fun `retry from a loaded preview reloads the same group`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupPreviewViewModel(FeedRepository(previewClient(listOf(100L)), messagesEnabled = true), this)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        vm.retry()
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
        assertEquals(lace, state.group)
        assertEquals(1, state.page)
    }

    @Test
    fun `a load for a group the user navigated away from is dropped`() =
        runTest(UnconfinedTestDispatcher()) {
            // Opening a second group while the first is still loading must not let the
            // first one's topics land on top of the second.
            val socks = Group(id = GroupId(2L), name = "Sock Knitters", permalink = "socks", forumId = ForumId(22L))
            val gate = CompletableDeferred<Unit>()
            val vm = GroupPreviewViewModel(
                FeedRepository(
                    suspendableRoutingApiClient { url ->
                        val path = url.encodedPath
                        if (path.contains("/forums/11/")) gate.await()
                        if (path.contains("/topics.json")) {
                            """{"topics":[{"id":100,"title":"T"}],"paginator":{"page":1,"page_count":1}}"""
                        } else {
                            """{"topic":{"id":100,"title":"T","posts_count":1,
                                "created_by":{"username":"knitwit"}}}"""
                        }
                    },
                    messagesEnabled = true,
                ),
                this,
            )
            vm.open(lace)
            // socks is not gated, so it lands while lace is still blocked — joining here
            // would deadlock on the gate, which is the point of releasing it after.
            vm.open(socks)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(socks, assertIs<GroupPreviewState.Loaded>(vm.state.value).group)
        }

    @Test
    fun `a failed loadMore clears the spinner and keeps what was already there`() =
        runTest(UnconfinedTestDispatcher()) {
            val topicListCalls = RequestCounter()
            val vm = GroupPreviewViewModel(
                FeedRepository(
                    routingApiClient { path ->
                        if (path.contains("/topics.json")) {
                            if (topicListCalls.increment() > 1) throw RuntimeException("page 2 boom")
                            """{"topics":[{"id":100,"title":"T"}],"paginator":{"page":1,"page_count":2}}"""
                        } else {
                            """{"topic":{"id":100,"title":"T","posts_count":1,
                                "created_by":{"username":"knitwit"}}}"""
                        }
                    },
                    messagesEnabled = true,
                ),
                this,
            )
            vm.open(lace)
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<GroupPreviewState.Loaded>(vm.state.value).items.size
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<GroupPreviewState.Loaded>(vm.state.value)
            // The spinner has to clear or the footer spins forever on a transient failure.
            assertTrue(!after.loadingMore)
            assertEquals(before, after.items.size)
        }

    @Test
    fun `a loadMore that hits session expiry clears the spinner`() =
        runTest(UnconfinedTestDispatcher()) {
            val topicListCalls = RequestCounter()
            val vm = GroupPreviewViewModel(
                FeedRepository(
                    routingApiClient { path ->
                        if (path.contains("/topics.json")) {
                            if (topicListCalls.increment() > 1) {
                                throw com.myhobbyislearning.fibersocial.auth.SessionExpiredException("expired")
                            }
                            """{"topics":[{"id":100,"title":"T"}],"paginator":{"page":1,"page_count":2}}"""
                        } else {
                            """{"topic":{"id":100,"title":"T","posts_count":1,
                                "created_by":{"username":"knitwit"}}}"""
                        }
                    },
                    messagesEnabled = true,
                ),
                this,
            )
            vm.open(lace)
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<GroupPreviewState.Loaded>(vm.state.value)
            assertTrue(!after.loadingMore)
        }

    /**
     * A session expiry must reach the host, which routes to the login screen.
     *
     * Twin of the GroupSearchViewModel test next door, and it exists for the same reason:
     * this ViewModel's `sessionExpired` was missing from BOTH platforms' `merge(...)`
     * lists, so the signal fired into a flow nobody collected. `load` also leaves the
     * state on `Loading(group)` in that branch — correct on its own, since the host is
     * meant to tear the screen down — which without the wiring meant a spinner that never
     * resolved and no route back to login.
     *
     * That is two sibling ViewModels added to this PR with the same omission, which is
     * why it is worth a test on each rather than one shared note.
     */
    @Test
    fun `a session expiry while loading signals the host`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = GroupPreviewViewModel(
                FeedRepository(sessionExpiredApiClient(FakeFeedTokenStorage()), messagesEnabled = true),
                this,
            )
            vm.open(lace)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    /** Page 1 answers at once; the second topic-list request waits on [gate]. */
    private fun gatedPageTwoClient(gate: CompletableDeferred<Unit>): RavelryApiClient {
        val topicListCalls = RequestCounter()
        return suspendableRoutingApiClient { url ->
            if (url.encodedPath.contains("/topics.json")) {
                if (topicListCalls.increment() > 1) gate.await()
                """{"topics":[{"id":100,"title":"T"}],"paginator":{"page":1,"page_count":3}}"""
            } else {
                """{"topic":{"id":100,"title":"T","posts_count":1,"created_by":{"username":"knitwit"}}}"""
            }
        }
    }

    @Test
    fun `loadMore does nothing while the preview is hidden`() = runTest(UnconfinedTestDispatcher()) {
        val calls = RequestCounter()
        val vm = GroupPreviewViewModel(
            FeedRepository(routingApiClient { calls.increment(); "{}" }, messagesEnabled = true),
            this,
        )
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<GroupPreviewState.Hidden>(vm.state.value)
        assertEquals(0, calls.count)
    }

    @Test
    fun `a second loadMore while a page is loading adds that page only once`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = GroupPreviewViewModel(FeedRepository(gatedPageTwoClient(gate), messagesEnabled = true), this)
            vm.open(lace)
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            assertTrue(assertIs<GroupPreviewState.Loaded>(vm.state.value).loadingMore)
            vm.loadMore()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<GroupPreviewState.Loaded>(vm.state.value)
            assertEquals(2, state.page)
            assertEquals(2, state.items.size)
        }

    @Test
    fun `retry while the first page is loading starts the load again`() = runTest(UnconfinedTestDispatcher()) {
        val release = CompletableDeferred<Unit>()
        val firstArrived = CompletableDeferred<Unit>()
        val topicListCalls = RequestCounter()
        val vm = GroupPreviewViewModel(
            FeedRepository(
                suspendableRoutingApiClient { url ->
                    if (url.encodedPath.contains("/topics.json")) {
                        topicListCalls.increment()
                        firstArrived.complete(Unit)
                    }
                    release.await()
                    if (url.encodedPath.contains("/topics.json")) {
                        """{"topics":[{"id":100,"title":"T"}],"paginator":{"page":1,"page_count":1}}"""
                    } else {
                        """{"topic":{"id":100,"title":"T","posts_count":1,"created_by":{"username":"knitwit"}}}"""
                    }
                },
                messagesEnabled = true,
            ),
            this,
        )
        vm.open(lace)
        assertEquals(lace, assertIs<GroupPreviewState.Loading>(vm.state.value).group)
        // The first request must arrive, or a retry could cancel it before it is counted.
        firstArrived.awaitArrival()
        vm.retry()
        assertEquals(lace, assertIs<GroupPreviewState.Loading>(vm.state.value).group)
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, assertIs<GroupPreviewState.Loaded>(vm.state.value).items.size)
        // The retry sent a second topic-list request, not only the Loading state again.
        assertEquals(2, topicListCalls.count)
    }

    @Test
    fun `a loadMore failure that lands after the preview closed is dropped`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = GroupPreviewViewModel(FeedRepository(gatedPageTwoClient(gate), messagesEnabled = true), this)
            vm.open(lace)
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            vm.close()
            gate.completeExceptionally(RuntimeException("page 2 boom"))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<GroupPreviewState.Hidden>(vm.state.value)
        }

    @Test
    fun `a session expiry while loading more signals the host`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = GroupPreviewViewModel(FeedRepository(gatedPageTwoClient(gate), messagesEnabled = true), this)
        vm.open(lace)
        awaitChildren(coroutineContext[Job]!!)
        vm.loadMore()
        gate.completeExceptionally(com.myhobbyislearning.fibersocial.auth.SessionExpiredException("expired"))
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
        assertTrue(!assertIs<GroupPreviewState.Loaded>(vm.state.value).loadingMore)
    }
}
