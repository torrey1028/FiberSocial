package com.myhobbyislearning.fibersocial.groups

import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.FakeGroupMapStore
import com.myhobbyislearning.fibersocial.feed.FakeGroupMembershipsStore
import com.myhobbyislearning.fibersocial.feed.TOKEN_PAGE_HTML
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.testing.RequestRecorder
import com.myhobbyislearning.fibersocial.testing.awaitArrival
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
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json

/**
 * Request counts of the saved group map, with a fake Ravelry: [pageListing] is what the
 * memberships page lists, every `g<n>` permalink is a group in [catalog], and a search answers
 * with the whole catalog (the app picks its permalink out of it).
 */
@OptIn(ExperimentalAtomicApi::class)
class SavedGroupsTest {
    private val me = Username("yarnie")

    private class Fixture(var pageListing: List<String>) {
        val paths: RequestRecorder<String> = requestRecorder()
        val failSearches = AtomicBoolean(false)
        val rateLimitSearches = AtomicBoolean(false)
        var onSearch: suspend () -> Unit = {}
        var onPage: suspend () -> Unit = {}
        val catalog = (1..40).map { "g$it" }

        val searches: Int get() = paths.count { it.contains("/groups/search") }
        val membershipPages: Int get() = paths.count { it.contains("memberships") }

        private fun catalogJson() = """{"groups":[${
            catalog.joinToString(",") { """{"id":${it.drop(1)},"name":"Name of $it","permalink":"$it","forum_id":${100 + it.drop(1).toInt()}}""" }
        }]}"""

        fun client(): HttpClient = HttpClient(
            inlineMockEngine { request ->
                val path = request.url.encodedPath
                paths += path
                if (rateLimitSearches.load() && path.contains("/groups/search")) {
                    return@inlineMockEngine respond("", HttpStatusCode.TooManyRequests, headersOf("Retry-After", "5"))
                }
                val body = when {
                    path.contains("memberships") -> pageListing.also { onPage() }.joinToString(
                        prefix = "<html><body>",
                        postfix = "</body></html>",
                        separator = "",
                    ) { """<a href="https://www.ravelry.com/groups/$it">$it</a>""" }
                    path.contains("/groups/search") -> {
                        onSearch()
                        if (failSearches.load()) throw IOException("search failed")
                        catalogJson()
                    }
                    request.method.value == "POST" -> "ok"
                    else -> TOKEN_PAGE_HTML
                }
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
            },
        ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
    }

    private fun api(
        fixture: Fixture,
        map: GroupMapStore?,
        memberships: GroupMembershipsStore?,
        now: () -> Long = { 1_000L },
    ): GroupsApi {
        val client = fixture.client()
        val tokens = FakeFeedTokenStorage()
        return GroupsApi(RavelryJsonTransport(client, tokens), RavelryWebTransport(client, tokens), map, memberships, now)
    }

    @Test
    fun `the first start searches for every group and fills the map and the list`() = runTest {
        val fixture = Fixture(listOf("g1", "g2", "g3"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()

        val result = api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1", "g2", "g3"), result.groups.map { it.permalink })
        assertTrue(result.complete)
        assertEquals(1, fixture.membershipPages)
        assertEquals(3, fixture.searches)
        assertEquals(setOf("g1", "g2", "g3"), map.stored.keys)
        assertEquals(listOf("g1", "g2", "g3"), memberships.stored)
    }

    @Test
    fun `a second start reads the memberships page once and searches for nothing`() = runTest {
        val fixture = Fixture(listOf("g1", "g2", "g3"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        fixture.paths.clear()

        val result = api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1", "g2", "g3"), result.groups.map { it.permalink })
        assertEquals(1, fixture.membershipPages)
        assertEquals(0, fixture.searches)
    }

    @Test
    fun `saved groups come from the list and the map with no request`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        fixture.paths.clear()

        val saved = api(fixture, map, memberships).savedGroups()

        assertEquals(listOf("g1", "g2"), saved?.map { it.permalink })
        assertEquals(0, fixture.paths.size)
    }

    @Test
    fun `saved groups are null with no saved list or with an empty one`() = runTest {
        val fixture = Fixture(emptyList())
        val map = FakeGroupMapStore()
        assertNull(api(fixture, map, FakeGroupMembershipsStore()).savedGroups())
        assertNull(api(fixture, map, FakeGroupMembershipsStore(emptyList())).savedGroups())
        assertNull(api(fixture, null, null).savedGroups())
    }

    @Test
    fun `saved groups are null when a listed permalink is missing from the map`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        api(fixture, map, FakeGroupMembershipsStore()).getUserGroupsResult(me, ownMemberships = true)
        val partial = FakeGroupMapStore(map.stored - "g2")

        assertNull(api(fixture, partial, FakeGroupMembershipsStore(listOf("g1", "g2"))).savedGroups())
    }

    @Test
    fun `a page that lists no group keeps the list once and is believed the second time`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        val api = api(fixture, map, memberships)
        api.getUserGroupsResult(me, ownMemberships = true)
        fixture.pageListing = emptyList()

        val first = api.getUserGroupsResult(me, ownMemberships = true)

        assertEquals(emptyList(), first.groups)
        assertFalse(first.complete)
        assertEquals(listOf("g1", "g2"), memberships.stored)

        val second = api.getUserGroupsResult(me, ownMemberships = true)

        assertTrue(second.complete)
        assertEquals(emptyList(), memberships.stored)
    }

    @Test
    fun `an empty page of one account does not make the empty page of another believed`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val memberships = FakeGroupMembershipsStore()
        val api = api(fixture, FakeGroupMapStore(), memberships)
        api.getUserGroupsResult(me, ownMemberships = true)
        fixture.pageListing = emptyList()
        api.getUserGroupsResult(me, ownMemberships = true)

        val other = api.getUserGroupsResult(Username("knitter"), ownMemberships = true)

        assertFalse(other.complete)
        assertEquals(listOf("g1", "g2"), memberships.stored)
    }

    @Test
    fun `a page read before a leave in the app does not write the old list back`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        val api = api(fixture, map, memberships)
        api.getUserGroupsResult(me, ownMemberships = true)
        val reading = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fixture.onPage = {
            reading.complete(Unit)
            release.await()
        }

        val page = async { api.getUserGroupsResult(me, ownMemberships = true) }
        reading.awaitArrival()
        fixture.onPage = {}
        api.leaveGroup("g2")
        release.complete(Unit)
        page.await()

        assertEquals(listOf("g1"), memberships.stored)
    }

    @Test
    fun `a page read before a join in the app does not drop the joined group`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        val api = api(fixture, map, memberships)
        api.getUserGroupsResult(me, ownMemberships = true)
        val reading = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fixture.onPage = {
            reading.complete(Unit)
            release.await()
        }

        val page = async { api.getUserGroupsResult(me, ownMemberships = true) }
        reading.awaitArrival()
        fixture.onPage = {}
        api.joinGroup("g3")
        release.complete(Unit)
        page.await()

        assertEquals(listOf("g1", "g3"), memberships.stored)
    }

    @Test
    fun `a page with groups between two empty pages restarts the count`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val memberships = FakeGroupMembershipsStore()
        val api = api(fixture, FakeGroupMapStore(), memberships)
        api.getUserGroupsResult(me, ownMemberships = true)
        fixture.pageListing = emptyList()
        api.getUserGroupsResult(me, ownMemberships = true)
        fixture.pageListing = listOf("g1")
        api.getUserGroupsResult(me, ownMemberships = true)
        fixture.pageListing = emptyList()

        val result = api.getUserGroupsResult(me, ownMemberships = true)

        assertFalse(result.complete)
        assertEquals(listOf("g1"), memberships.stored)
    }

    @Test
    fun `a join that finishes after a page read keeps the groups the page saved`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        api(fixture, map, FakeGroupMembershipsStore()).getUserGroupsResult(me, ownMemberships = true)
        val memberships = FakeGroupMembershipsStore(listOf("g1"))
        val searching = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fixture.onSearch = {
            searching.complete(Unit)
            release.await()
        }

        val join = async { api(fixture, map, memberships).joinGroup("g3") }
        searching.awaitArrival()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        release.complete(Unit)
        join.await()

        assertEquals(listOf("g1", "g2", "g3"), memberships.stored)
    }

    @Test
    fun `a failed save of the map does not fail the read`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val memberships = FakeGroupMembershipsStore()
        val throwing = object : GroupMapStore {
            override suspend fun load() = emptyMap<String, SavedGroup>()
            override suspend fun save(map: Map<String, SavedGroup>) = throw IOException("disk full")
        }

        val result = api(fixture, throwing, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1", "g2"), result.groups.map { it.permalink })
        assertTrue(result.complete)
        assertEquals(listOf("g1", "g2"), memberships.stored)
    }

    @Test
    fun `the list is not written when the caller no longer wants it`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val memberships = FakeGroupMembershipsStore()

        val result = api(fixture, FakeGroupMapStore(), memberships)
            .getUserGroupsResult(me, ownMemberships = true, shouldSave = { false })

        assertEquals(listOf("g1"), result.groups.map { it.permalink })
        assertNull(memberships.stored)
    }

    @Test
    fun `a new membership costs one search`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        fixture.paths.clear()
        fixture.pageListing = listOf("g1", "g2", "g3")

        val result = api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1", "g2", "g3"), result.groups.map { it.permalink })
        assertEquals(1, fixture.membershipPages)
        assertEquals(1, fixture.searches)
        assertEquals(listOf("g1", "g2", "g3"), memberships.stored)
    }

    @Test
    fun `a group leaves the list only when the memberships page drops it`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        // The page still lists both: nothing leaves, whatever else happens.
        fixture.failSearches.store(true)
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        assertEquals(listOf("g1", "g2"), memberships.stored)

        fixture.pageListing = listOf("g1")
        val result = api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1"), memberships.stored)
        assertEquals(listOf("g1"), result.groups.map { it.permalink })
        assertEquals(setOf("g1", "g2"), map.stored.keys)
    }

    @Test
    fun `a failed search prunes nothing and the group is searched for again next time`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        fixture.pageListing = listOf("g1", "g2")
        fixture.failSearches.store(true)

        val failed = api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1"), failed.groups.map { it.permalink })
        assertFalse(failed.complete)
        assertEquals(listOf("g1", "g2"), memberships.stored)
        assertEquals(setOf("g1"), map.stored.keys)

        fixture.failSearches.store(false)
        val later = api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(listOf("g1", "g2"), later.groups.map { it.permalink })
        assertTrue(later.complete)
        assertEquals(setOf("g1", "g2"), map.stored.keys)
    }

    @Test
    fun `a rate limited search is thrown and is not a missing group`() = runTest {
        // Four narrower queries exist for this permalink: a miss would send all of them.
        val fixture = Fixture(listOf("g1-a-b-c-d"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        fixture.rateLimitSearches.store(true)

        val e = assertFailsWith<RateLimitedException> {
            api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        }

        assertEquals(5_000L, e.retryAfterMs)
        assertEquals(listOf("g1-a-b-c-d"), memberships.stored)
        assertTrue(map.stored.isEmpty())
        assertEquals(1, fixture.searches)
    }

    @Test
    fun `at most four searches run at the same time`() = runTest {
        val fixture = Fixture((1..10).map { "g$it" })
        val running = AtomicInt(0)
        val highest = AtomicInt(0)
        val fourRunning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fixture.onSearch = {
            val now = running.addAndFetch(1)
            while (true) {
                val seen = highest.load()
                if (now <= seen || highest.compareAndSet(seen, now)) break
            }
            if (now == 4) fourRunning.complete(Unit)
            release.await()
            val unused = running.addAndFetch(-1)
            check(unused >= 0)
        }

        val result = async { api(fixture, FakeGroupMapStore(), null).getUserGroupsResult(me) }
        fourRunning.awaitArrival()
        release.complete(Unit)

        assertEquals(10, result.await().groups.size)
        assertEquals(10, fixture.searches)
        assertEquals(4, highest.load())
    }

    @Test
    fun `a read for another user saves no list and refreshes no entry`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore(listOf("g9"))

        val result = api(fixture, map, memberships).getUserGroupsResult(Username("other"))

        assertEquals(2, result.groups.size)
        assertEquals(listOf("g9"), memberships.stored)
        assertEquals(setOf("g1", "g2"), map.stored.keys)
    }

    @Test
    fun `a map hit needs no search for another user either`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        api(fixture, map, FakeGroupMembershipsStore()).getUserGroupsResult(me, ownMemberships = true)
        fixture.paths.clear()

        api(fixture, map, null).getUserGroupsResult(Username("other"))

        assertEquals(0, fixture.searches)
    }

    @Test
    fun `the oldest entry is searched again and the others are not`() = runTest {
        val fixture = Fixture(listOf("g1", "g2", "g3"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        var clock = 1_000L
        api(fixture, map, memberships) { clock }.getUserGroupsResult(me, ownMemberships = true)
        // Entry g2 was checked first; g1 and g3 later.
        map.seed("g2", checkedAt = 10L)
        map.seed("g1", checkedAt = 500L)
        fixture.paths.clear()
        clock = 10L + GROUP_ENTRY_STALE_AFTER_MS + 1

        api(fixture, map, memberships) { clock }.getUserGroupsResult(me, ownMemberships = true)

        assertEquals(1, fixture.searches)
        assertEquals(clock, map.stored.getValue("g2").checkedAtMs)
        assertEquals(500L, map.stored.getValue("g1").checkedAtMs)
    }

    @Test
    fun `a renamed group catches up when its entry is refreshed`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        map.seed("g1", checkedAt = 0L, name = "Old name")
        val later = GROUP_ENTRY_STALE_AFTER_MS + 1

        val result = api(fixture, map, memberships) { later }.getUserGroupsResult(me, ownMemberships = true)

        assertEquals("Name of g1", map.stored.getValue("g1").group.name)
        // This read answered from the map before the refresh; the next one shows the new name.
        assertEquals("Old name", result.groups.single().name)
        assertEquals("Name of g1", api(fixture, map, memberships).savedGroups()?.single()?.name)
    }

    @Test
    fun `an entry checked recently is not searched again`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        fixture.paths.clear()

        api(fixture, map, memberships) { 1_000L + GROUP_ENTRY_STALE_AFTER_MS - 1 }
            .getUserGroupsResult(me, ownMemberships = true)

        assertEquals(0, fixture.searches)
    }

    @Test
    fun `a failed refresh keeps the entry and moves on to the next oldest`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        map.seed("g1", checkedAt = 1L, name = "Kept name")
        map.seed("g2", checkedAt = 2L)
        fixture.failSearches.store(true)
        val later = GROUP_ENTRY_STALE_AFTER_MS + 10

        api(fixture, map, memberships) { later }.getUserGroupsResult(me, ownMemberships = true)

        assertEquals("Kept name", map.stored.getValue("g1").group.name)
        assertEquals(later, map.stored.getValue("g1").checkedAtMs)
        assertEquals(2L, map.stored.getValue("g2").checkedAtMs)
        assertEquals(setOf("g1", "g2"), map.stored.keys)
    }

    @Test
    fun `joining a group adds it to the list and the map with one search`() = runTest {
        val fixture = Fixture(listOf("g1"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)
        fixture.paths.clear()

        api(fixture, map, memberships).joinGroup("g2")

        assertEquals(1, fixture.searches)
        assertEquals(listOf("g1", "g2"), memberships.stored)
        assertEquals(setOf("g1", "g2"), map.stored.keys)
    }

    @Test
    fun `leaving a group takes it out of the list and keeps the map entry`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()
        api(fixture, map, memberships).getUserGroupsResult(me, ownMemberships = true)

        api(fixture, map, memberships).leaveGroup("g1")

        assertEquals(listOf("g2"), memberships.stored)
        assertEquals(setOf("g1", "g2"), map.stored.keys)
    }

    @Test
    fun `without saved stores every permalink is searched for and nothing is saved`() = runTest {
        val fixture = Fixture(listOf("g1", "g2"))

        api(fixture, null, null).getUserGroupsResult(me, ownMemberships = true)
        api(fixture, null, null).getUserGroupsResult(me, ownMemberships = true)

        assertEquals(4, fixture.searches)
    }

    @Test
    fun `the group map round trips and an unreadable value reads as empty`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueGroupMapStore(backing)
        assertEquals(emptyMap(), store.load())
        val entry = SavedGroup(
            com.myhobbyislearning.fibersocial.feed.models.Group(
                id = com.myhobbyislearning.fibersocial.feed.models.GroupId(7L),
                name = "Seven",
                permalink = "seven",
                forumId = com.myhobbyislearning.fibersocial.feed.models.ForumId(70L),
                badgeUrl = "https://img.example/b.png",
            ),
            checkedAtMs = 5L,
        )

        store.save(mapOf("seven" to entry))
        assertEquals(mapOf("seven" to entry), KeyValueGroupMapStore(backing).load())

        backing.putString("map", "{not json")
        assertEquals(emptyMap(), store.load())
    }

    @Test
    fun `the memberships list round trips and an unreadable value reads as null`() = runTest {
        val backing = FakeKeyValueStore()
        val store = KeyValueGroupMembershipsStore(backing)
        assertNull(store.load())

        store.save(listOf("a", "b"))
        assertEquals(listOf("a", "b"), KeyValueGroupMembershipsStore(backing).load())

        backing.putString("permalinks", "[1,")
        assertNull(store.load())
    }

    @Test
    fun `each account has its own list and a clear removes only its own`() = runTest {
        val backing = FakeKeyValueStore()
        val settings = AccountSettings { backing }
        val store = KeyValueGroupMembershipsStore(settings.keyed(StoreNames.GROUP_MEMBERSHIPS))
        settings.select("alice")
        store.save(listOf("a"))
        settings.select("bob")
        assertNull(store.load())
        store.save(listOf("b"))

        store.clearAccountData()

        assertNull(store.load())
        settings.select("alice")
        assertEquals(listOf("a"), store.load())
    }

    @Test
    fun `the list of a signed out device reads nothing and drops writes`() = runTest {
        val backing = FakeKeyValueStore()
        val settings = AccountSettings { backing }
        val store = KeyValueGroupMembershipsStore(settings.keyed(StoreNames.GROUP_MEMBERSHIPS))

        store.save(listOf("a"))

        assertNull(store.load())
    }
}
