package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.testing.awaitChildren
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import com.myhobbyislearning.fibersocial.feed.models.GroupId

/**
 * D19: an activity restart composes the app again and calls `load()` again while the view model
 * lives on. A loaded feed must stay, with no request.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedLoadOnceTest {
    private var requests = 0
    private var userJson = CURRENT_USER_JSON
    private var failTopics = false

    private fun repo(): FeedRepository = FeedRepository(
        routingApiClientCapturing(onRequest = { requests++ }) { path ->
            when {
                path.contains("/current_user") -> userJson
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") ->
                    if (failTopics) error("topics down") else topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        },
        messagesEnabled = true,
    )

    @Test
    fun `load on a loaded feed sends no request and keeps the state`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            val before = requests
            assertTrue(before > 0)

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, requests)
            assertEquals(loaded, vm.state.value)
        }

    @Test
    fun `load after a reset loads again for a new session`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = requests

            vm.reset()
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(requests > before)
        }

    @Test
    fun `load after an account switch loads the other account`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("yarnie", assertIs<FeedState.Loaded>(vm.state.value).user.username.value)

            // A sign-out and another login: the session reset runs between them.
            vm.resetSession()
            userJson = """{"user":{"id":43,"username":"spinner","small_photo_url":"https://example.com/b.jpg"}}"""
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("spinner", assertIs<FeedState.Loaded>(vm.state.value).user.username.value)
        }

    @Test
    fun `load after a failed load loads again`() = runTest(UnconfinedTestDispatcher()) {
        failTopics = true
        val vm = FeedViewModel(repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Error>(vm.state.value)

        failTopics = false
        vm.load()
        awaitChildren(coroutineContext[Job]!!)

        assertIs<FeedState.Loaded>(vm.state.value)
    }

    @Test
    fun `a restart after a restored destination keeps that destination and sends nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #381: the destination is restored by the first load, before the deep link
            // effect runs. The second load (the restart) must not read the store again.
            val store = FakeLastDestinationStore(LastDestination.Group(GroupId(10L)))
            val vm = FeedViewModel(
                repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore(), store,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val first = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(10L), first.selectedGroup?.id)
            val before = requests

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(first, vm.state.value)
            assertEquals(before, requests)
        }

    @Test
    fun `a restart during the first load starts no second load and keeps the destination`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #381: the first load reads the restored destination. A second load while it
            // runs would find the restore used up and fetch the default group as well.
            val destination = LastDestination.Group(GroupId(10L))
            val single = FeedViewModel(
                repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                FakeLastDestinationStore(destination),
            )
            single.load()
            awaitChildren(coroutineContext[Job]!!)
            val requestsOfOneLoad = requests

            requests = 0
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val store = object : LastDestinationStore {
                override suspend fun load(): LastDestination? {
                    reached.complete(Unit)
                    release.await()
                    return destination
                }
                override suspend fun save(destination: LastDestination) {}
            }
            val vm = FeedViewModel(
                repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore(), store,
            )
            vm.load()
            reached.await()
            assertIs<FeedState.Loading>(vm.state.value)

            vm.load()
            release.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(10L), loaded.selectedGroup?.id)
            assertEquals(requestsOfOneLoad, requests)
        }

    @Test
    fun `load after a load that was cancelled by a reset loads for the new session`() =
        runTest(UnconfinedTestDispatcher()) {
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val store = object : LastDestinationStore {
                override suspend fun load(): LastDestination? {
                    reached.complete(Unit)
                    release.await()
                    return null
                }
                override suspend fun save(destination: LastDestination) {}
            }
            val vm = FeedViewModel(
                repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore(), store,
            )
            vm.load()
            reached.await()

            // A sign-out while the first load runs: the new session may load at once.
            vm.reset()
            vm.load()
            release.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loaded>(vm.state.value)
        }

    @Test
    fun `the dots pass runs once per foreground tick`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)

        vm.refreshDrawerUnreadOnce(tick = 5L)
        awaitChildren(coroutineContext[Job]!!)
        val afterFirst = requests

        // The same tick again, as after an activity restart: nothing is sent.
        vm.refreshDrawerUnreadOnce(tick = 5L)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(afterFirst, requests)

        // A real foreground activation has a new tick: the pass runs.
        vm.refreshDrawerUnreadOnce(tick = 6L)
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(requests > afterFirst)
    }

    @Test
    fun `the dots pass runs again in a new session at the same tick`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(repo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnreadOnce(tick = 5L)
            awaitChildren(coroutineContext[Job]!!)

            vm.reset()
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = requests
            vm.refreshDrawerUnreadOnce(tick = 5L)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(requests > before)
        }
}
