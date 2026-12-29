package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.groups.SavedGroup
import com.myhobbyislearning.fibersocial.testing.awaitArrival
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/** The feed starts from the saved group map and the account's saved list (performance note D6). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SavedGroupsFeedTest {
    private fun group(n: Long, name: String = "Group $n") =
        Group(id = GroupId(n), name = name, permalink = "g$n", forumId = ForumId(100 + n))

    private fun savedMap(vararg groups: Group) = FakeGroupMapStore(
        groups.associate { it.permalink to SavedGroup(it, checkedAtMs = Long.MAX_VALUE / 2) },
    )

    private fun searchJson(vararg groups: Group) = """{"groups":[${
        groups.joinToString(",") {
            """{"id":${it.id.value},"name":"${it.name}","permalink":"${it.permalink}","forum_id":${it.forumId.value}}"""
        }
    }]}"""

    private class Server(val listing: () -> List<String>, val catalog: String) {
        val paths = requestRecorder<String>()
        val membershipsArrived = CompletableDeferred<Unit>()
        val membershipsGate = CompletableDeferred<Unit>()
        val searches get() = paths.count { it.contains("/groups/search") }
    }

    private fun repo(
        server: Server,
        map: FakeGroupMapStore,
        memberships: FakeGroupMembershipsStore,
    ) = FeedRepository(
        suspendableRoutingApiClient(groupMap = map, groupMemberships = memberships) { url ->
            val path = url.encodedPath
            server.paths += path
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> {
                    server.membershipsArrived.complete(Unit)
                    server.membershipsGate.await()
                    server.listing().joinToString(prefix = "<html><body>", postfix = "</body></html>", separator = "") {
                        """<a href="https://www.ravelry.com/groups/$it">$it</a>"""
                    }
                }
                path.contains("/groups/search") -> server.catalog
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        },
        messagesEnabled = true,
    )

    @Test
    fun `the drawer shows the saved groups while the memberships page is still pending`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val g2 = group(2)
            val server = Server({ listOf("g1", "g2") }, searchJson(g1, g2))
            val vm = FeedViewModel(
                repo(server, savedMap(g1, g2), FakeGroupMembershipsStore(listOf("g1", "g2"))),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )

            vm.load()
            val loaded = vm.state.filter { it is FeedState.Loaded }.awaitSignal()

            // The page request has not answered: the groups can only come from the saved map.
            server.membershipsArrived.awaitArrival()
            assertEquals(listOf("g1", "g2"), assertIs<FeedState.Loaded>(loaded).groups.map { it.permalink })
            assertEquals(g1, loaded.selectedGroup)
            assertEquals(0, server.searches)
            server.membershipsGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a group left on the website leaves the drawer when the memberships page answers`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val g2 = group(2)
            val memberships = FakeGroupMembershipsStore(listOf("g1", "g2"))
            val order = FakeGroupOrderStore(groupIds(1L, 2L))
            val server = Server({ listOf("g1") }, searchJson(g1, g2))
            val vm = FeedViewModel(repo(server, savedMap(g1, g2), memberships), this, order, FakeGroupLastViewedStore())

            vm.load()
            vm.state.filter { it is FeedState.Loaded }.awaitSignal()
            server.membershipsGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("g1"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
            assertEquals(listOf("g1"), memberships.stored)
            assertEquals(groupIds(1L), order.stored)
            assertEquals(0, server.searches)
        }

    @Test
    fun `a group joined on the website is added at the end with one search`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val g2 = group(2)
            val order = FakeGroupOrderStore(groupIds(1L))
            val server = Server({ listOf("g1", "g2") }, searchJson(g1, g2))
            val vm = FeedViewModel(
                repo(server, savedMap(g1), FakeGroupMembershipsStore(listOf("g1"))),
                this,
                order,
                FakeGroupLastViewedStore(),
            )

            vm.load()
            vm.state.filter { it is FeedState.Loaded }.awaitSignal()
            server.membershipsGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("g1", "g2"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
            assertEquals(groupIds(1L, 2L), order.stored)
            assertEquals(1, server.searches)
        }

    @Test
    fun `a failed memberships read leaves the saved groups on screen`() = runTest(UnconfinedTestDispatcher()) {
        val g1 = group(1)
        val memberships = FakeGroupMembershipsStore(listOf("g1"))
        val order = FakeGroupOrderStore(groupIds(1L))
        val server = Server({ error("memberships page failed") }, searchJson(g1))
        val vm = FeedViewModel(repo(server, savedMap(g1), memberships), this, order, FakeGroupLastViewedStore())

        vm.load()
        vm.state.filter { it is FeedState.Loaded }.awaitSignal()
        server.membershipsGate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("g1"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
        assertEquals(listOf("g1"), memberships.stored)
        assertEquals(groupIds(1L), order.stored)
    }

    @Test
    fun `the first start of an account resolves the groups before the feed shows and fills the stores`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val g2 = group(2)
            val map = FakeGroupMapStore()
            val memberships = FakeGroupMembershipsStore()
            val server = Server({ listOf("g1", "g2") }, searchJson(g1, g2))
            server.membershipsGate.complete(Unit)
            val vm = FeedViewModel(repo(server, map, memberships), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("g1", "g2"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
            assertEquals(2, server.searches)
            assertEquals(setOf("g1", "g2"), map.stored.keys)
            assertEquals(listOf("g1", "g2"), memberships.stored)
        }

    @Test
    fun `the drawer pull to refresh reads the memberships page once and searches for nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val server = Server({ listOf("g1") }, searchJson(g1))
            server.membershipsGate.complete(Unit)
            val vm = FeedViewModel(
                repo(server, savedMap(g1), FakeGroupMembershipsStore(listOf("g1"))),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            server.paths.clear()

            vm.refreshGroups()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, server.paths.count { it.contains("memberships") })
            assertEquals(1, server.paths.count { it.contains("/current_user") })
            assertEquals(0, server.searches)
            assertIs<FeedState.Loaded>(vm.state.value)
        }

    @Test
    fun `a feed pull to refresh reloads page 1 of the current group and nothing else`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val server = Server({ listOf("g1") }, searchJson(g1))
            server.membershipsGate.complete(Unit)
            val vm = FeedViewModel(
                repo(server, savedMap(g1), FakeGroupMembershipsStore(listOf("g1"))),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            server.paths.clear()

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(0, server.paths.count { it.contains("/current_user") })
            assertEquals(0, server.paths.count { it.contains("memberships") })
            assertEquals(0, server.searches)
            assertEquals(1, server.paths.count { it.contains("/forums/") })
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(g1, loaded.selectedGroup)
            assertEquals(listOf("g1"), loaded.groups.map { it.permalink })
        }

    @Test
    fun `a group joined elsewhere shows after the drawer pull and not after a feed pull`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val g2 = group(2)
            var listing = listOf("g1")
            val server = Server({ listing }, searchJson(g1, g2))
            server.membershipsGate.complete(Unit)
            val vm = FeedViewModel(
                repo(server, savedMap(g1), FakeGroupMembershipsStore(listOf("g1"))),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            listing = listOf("g1", "g2")
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf("g1"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })

            // The join from group search calls this same method.
            vm.refreshGroups()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf("g1", "g2"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
            assertEquals(1, server.searches)
        }

    @Test
    fun `a stale entry is refreshed behind the drawer`() =
        runTest(UnconfinedTestDispatcher()) {
            val old = group(1, "Old name")
            val renamed = group(1, "New name")
            val map = FakeGroupMapStore(mapOf("g1" to SavedGroup(old, checkedAtMs = 0L)))
            val memberships = FakeGroupMembershipsStore(listOf("g1"))
            val server = Server({ listOf("g1") }, searchJson(renamed))
            server.membershipsGate.complete(Unit)
            val vm = FeedViewModel(repo(server, map, memberships), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("Old name", assertIs<FeedState.Loaded>(vm.state.value).groups.single().name)
            assertEquals("New name", map.stored.getValue("g1").group.name)
            assertEquals(1, server.searches)
        }

    @Test
    fun `a list with a permalink missing from the map keeps the order of that group`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val memberships = FakeGroupMembershipsStore(listOf("g1", "g2"))
            val order = FakeGroupOrderStore(groupIds(2L, 1L))
            // g2 is in the list but not in the map, and its search finds nothing.
            val server = Server({ listOf("g1", "g2") }, searchJson(g1))
            server.membershipsGate.complete(Unit)
            val vm = FeedViewModel(repo(server, savedMap(g1), memberships), this, order, FakeGroupLastViewedStore())

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("g1"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
            assertEquals(groupIds(2L, 1L), order.stored)
            assertEquals(listOf("g1", "g2"), memberships.stored)
        }

    @Test
    fun `a failed search on the background read removes nothing`() = runTest(UnconfinedTestDispatcher()) {
        val g1 = group(1)
        val g2 = group(2)
        val order = FakeGroupOrderStore(groupIds(1L, 2L))
        // The page lists g1 and g3; the search for g3 finds nothing, so the result is incomplete.
        val server = Server({ listOf("g1", "g3") }, searchJson(g1))
        val vm = FeedViewModel(
            repo(server, savedMap(g1, g2), FakeGroupMembershipsStore(listOf("g1", "g2"))),
            this,
            order,
            FakeGroupLastViewedStore(),
        )

        vm.load()
        vm.state.filter { it is FeedState.Loaded }.awaitSignal()
        server.membershipsGate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("g1", "g2"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
        assertEquals(groupIds(1L, 2L), order.stored)
    }

    @Test
    fun `an incomplete background read adds and updates groups and removes none`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1, "Old name")
            val g2 = group(2)
            val g3 = group(3)
            val order = FakeGroupOrderStore(groupIds(1L, 2L))
            val map = savedMap(g1, g2, g3)
            // The page lists g1, g3 and g4; the search for g4 finds nothing, so the result is
            // incomplete. g2 is not listed: an incomplete result must not remove it.
            val server = Server({ listOf("g1", "g3", "g4") }, searchJson(g1))
            val vm = FeedViewModel(
                repo(server, map, FakeGroupMembershipsStore(listOf("g1", "g2"))),
                this,
                order,
                FakeGroupLastViewedStore(),
            )

            vm.load()
            vm.state.filter { it is FeedState.Loaded }.awaitSignal()
            // The map learns a new name before the page read starts (for example from a sync).
            map.save(savedMap(group(1, "New name"), g2, g3).stored)
            server.membershipsGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            val groups = assertIs<FeedState.Loaded>(vm.state.value).groups
            assertEquals(listOf("g1", "g2", "g3"), groups.map { it.permalink })
            assertEquals("New name", groups.first().name)
            assertEquals(groupIds(1L, 2L, 3L), order.stored)
        }

    @Test
    fun `a page that lists no group does not blank the drawer or the order`() =
        runTest(UnconfinedTestDispatcher()) {
            val g1 = group(1)
            val g2 = group(2)
            val memberships = FakeGroupMembershipsStore(listOf("g1", "g2"))
            val order = FakeGroupOrderStore(groupIds(2L, 1L))
            val server = Server({ emptyList() }, searchJson(g1, g2))
            val vm = FeedViewModel(repo(server, savedMap(g1, g2), memberships), this, order, FakeGroupLastViewedStore())

            vm.load()
            vm.state.filter { it is FeedState.Loaded }.awaitSignal()
            server.membershipsGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("g2", "g1"), assertIs<FeedState.Loaded>(vm.state.value).groups.map { it.permalink })
            assertEquals(listOf("g1", "g2"), memberships.stored)
            assertEquals(groupIds(2L, 1L), order.stored)
        }

    @Test
    fun `a sign out during the first start leaves no saved list behind`() = runTest(UnconfinedTestDispatcher()) {
        val g1 = group(1)
        val memberships = FakeGroupMembershipsStore()
        val server = Server({ listOf("g1") }, searchJson(g1))
        val vm = FeedViewModel(repo(server, FakeGroupMapStore(), memberships), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())

        vm.load()
        server.membershipsArrived.awaitArrival()
        vm.reset()
        server.membershipsGate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(null, memberships.stored)
    }
}
