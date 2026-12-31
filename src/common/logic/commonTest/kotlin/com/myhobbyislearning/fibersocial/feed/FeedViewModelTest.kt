package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.awaitChildrenExcept
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import io.ktor.http.HttpStatusCode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield

/** An `unread_only` inbox probe that finds nothing — the "Messages" dot stays dark. */
private const val NO_UNREAD_MESSAGES_JSON = """{"messages":[]}"""

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedViewModelTest {
    @BeforeTest
    fun startWithInlineParsing() = restoreParseDispatcher()

    @AfterTest
    fun putParseDispatcherBack() = restoreParseDispatcher()

    private val group = Group(id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L))

    private fun successRepo(): FeedRepository {
        return FeedRepository(routingApiClient { path ->
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
    }

    /** Two groups: KAL Hub (id 10, forum 42) and Sock Society (id 11, forum 43). */
    private fun twoGroupRepo(onTopicsFetch: (Long) -> Unit = {}): FeedRepository =
        FeedRepository(routingApiClient { path ->
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") ->
                    """<html><body>
                    <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                    <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                    </body></html>"""
                path.contains("/groups/search") ->
                    """{"groups":[
                        {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                        {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                    ]}"""
                path.contains("/forums/") -> {
                    val forumId = path.split("/forums/")[1].split("/")[0].toLong()
                    onTopicsFetch(forumId)
                    topicsJson(if (forumId == 42L) 100L else 200L)
                }
                path.contains("/topics/") -> topicDetailJson(
                    path.split("/topics/")[1].replace(".json", "").toLong()
                )
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)

    @Test
    fun `initial state is Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        assertIs<FeedState.Loading>(vm.state.value)
    }

    @Test
    fun `reset clears a loaded feed back to Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)
        vm.reset()
        assertIs<FeedState.Loading>(vm.state.value)
    }

    @Test
    fun `the account is selected before the feed state is Loaded`() = runTest(UnconfinedTestDispatcher()) {
        val seen = mutableListOf<Pair<String, FeedState>>()
        lateinit var vm: FeedViewModel
        vm = FeedViewModel(
            successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            onUserKnown = { user, _ -> seen += user.accountKey to vm.state.value },
        )
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)
        assertEquals("42", seen.single().first)
        assertTrue(seen.single().second !is FeedState.Loaded)
    }

    @Test
    fun `load transitions to Loaded on success`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<FeedState.Loaded>(vm.state.value)
        assertEquals(Username("yarnie"), state.user.username)
        assertEquals(1, state.groups.size)
        assertEquals(1, state.items.size)
    }

    @Test
    fun `refreshDrawerUnread populates the Your Posts dot before the feed has loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            // The per-group leg needs the user's groups, which don't exist yet — but the
            // "Your Posts" dot is group-independent, so it still resolves. The fake serves
            // a posted-in topic with unread replies (5 posts, read to 3).
            val repo = FeedRepository(routingApiClient { path ->
                when {
                    path.contains("filtered_topics") ->
                        """{"topics":[{"id":1,"title":"T","forum_id":42,"forum_posts_count":5,"last_read":3}]}"""
                    // The messages leg is group-independent too, and quiet here.
                    path.contains("/messages/list") -> """{"messages":[]}"""
                    else -> error("Unexpected: $path")
                }
            }, messagesEnabled = true)
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
        }

    @Test
    fun `refreshDrawerUnread keeps the previous value when the fetch fails`() =
        runTest(UnconfinedTestDispatcher()) {
            val repo = FeedRepository(routingApiClient { error("boom") }, messagesEnabled = true)
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            // A failed fetch is swallowed — the dots stay at their (empty) default rather
            // than propagating the error into the feed.
            assertEquals(DrawerUnread(), vm.drawerUnread.value)
        }

    @Test
    fun `refreshDrawerUnread signals sessionExpired instead of swallowing it`() =
        runTest(UnconfinedTestDispatcher()) {
            // This can be the only in-flight request (e.g. a drawer pull-to-refresh while
            // otherwise idle on an already-loaded feed) — nothing else is guaranteed to
            // notice the expired session if this swallows it too.
            val vm = FeedViewModel(
                FeedRepository(sessionExpiredApiClient(), messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `refreshDrawerUnread cancels a still in-flight call rather than letting it clobber a newer result`() =
        runTest(UnconfinedTestDispatcher()) {
            // The engine is an inline engine, but a parked request (gate) resumes on
            // whichever thread completes the gate, so requests from the two
            // refreshDrawerUnread() calls below can run on different threads; the Mutex
            // keeps the shared flag's read-then-clear atomic across them (a plain var
            // here previously caused a Robolectric-only CI flake).
            //
            // NOTE vs the version of this fix that landed on main (#361): that one waits
            // for TWO of call 1's requests to park. Here only the FIRST request to arrive
            // is held, whichever leg it belongs to — an un-loaded VM has no groups to fan
            // out over, so each call fires exactly two group-independent requests (the
            // "Your Posts" leg and the messages probe, #372) and either may win the race
            // to the gate. Whichever one it is, call 1 never completes and call 2 cancels
            // it, which is the guarantee under test. This deliberately supersedes #361's
            // version on merge.
            val holdMutex = Mutex()
            var holdNextRequest = true
            val firstRequestArrived = CompletableDeferred<Unit>()
            val firstCallGate = CompletableDeferred<Unit>()
            val repo = FeedRepository(
                suspendableRoutingApiClient(dispatcher = pinToTestScheduler()) { _ ->
                    val hold = holdMutex.withLock {
                        holdNextRequest.also { holdNextRequest = false }
                    }
                    if (hold) {
                        firstRequestArrived.complete(Unit)
                        // Never released: the first call is cancelled before this could
                        // ever resolve, so nothing needs to un-gate it.
                        firstCallGate.await()
                        error("unreachable — cancelled before the gate could open")
                    } else {
                        """{"topics":[{"id":2,"title":"T2","forum_id":42,"forum_posts_count":5,"last_read":3}]}"""
                    }
                },
                messagesEnabled = true,
            )
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())

            // The first call's held request blocks on firstCallGate forever; its sibling
            // leg resolves against the route below and is harmless either way (parsed as a
            // messages page, `{"topics":…}` simply has no messages). The second call
            // cancels the whole first call (the fix
            // under test) before starting its own, which resolves immediately. Without the
            // fix, the first call's request would still be in flight (not cancelled) when
            // the test ends, and this would hang / fail as an uncompleted coroutine instead
            // of asserting wrong data — which is itself evidence the cancellation is what
            // makes this test (and the real bug scenario) terminate cleanly at all.
            vm.refreshDrawerUnread()
            // Wait for the FIRST call's request to actually reach the route before firing
            // the second. Without this the two race: if the cancellation lands before the
            // first request gets there, the second call's request is the one the gate
            // catches and the test hangs on a held request nobody will ever cancel.
            firstRequestArrived.await()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `load selects the sole group as default and seeds the stored order`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeGroupOrderStore()
            val vm = FeedViewModel(successRepo(), this, store, FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(group, state.selectedGroup)
            assertEquals(groupIds(10L), store.stored)
        }

    @Test
    fun `load opens the stored order's first group rather than the fetched order's`() =
        runTest(UnconfinedTestDispatcher()) {
            // Fetched order is [10, 11]; the user put Sock Society (11) first. No
            // persisted last destination (the defaulted-null store) — with one, the
            // restore would take precedence over the stored order's first group; see
            // the issue #381 tests below.
            val store = FakeGroupOrderStore(groupIds(11L, 10L))
            val vm = FeedViewModel(twoGroupRepo(), this, store, FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(11L), state.selectedGroup?.id)
            assertEquals(groupIds(11L, 10L), state.groups.map { it.id })
        }

    @Test
    fun `load appends joined groups and prunes left ones from the stored order`() =
        runTest(UnconfinedTestDispatcher()) {
            // 99 was left; 11 is newly joined and must land at the bottom.
            val store = FakeGroupOrderStore(groupIds(99L, 10L))
            val vm = FeedViewModel(twoGroupRepo(), this, store, FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(groupIds(10L, 11L), state.groups.map { it.id })
            assertEquals(groupIds(10L, 11L), store.stored)
            assertEquals(GroupId(10L), state.selectedGroup?.id)
        }

    @Test
    fun `load with no groups yields an empty selection`() =
        runTest(UnconfinedTestDispatcher()) {
            val repo = FeedRepository(routingApiClient { path ->
                when {
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> "<html><body></body></html>"
                    else -> error("Unexpected: $path")
                }
            }, messagesEnabled = true)
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(null, state.selectedGroup)
            assertEquals(emptyList(), state.items)
        }

    // ---- Last-viewed destination restore (issue #381) ----

    @Test
    fun `load restores the persisted group instead of the stored order's first`() =
        runTest(UnconfinedTestDispatcher()) {
            // Stored order puts KAL Hub (10) first, but the user was last on Sock
            // Society (11) — that's where the app must reopen.
            val lastViewed = FakeGroupLastViewedStore()
            val vm = FeedViewModel(
                twoGroupRepo(),
                this,
                FakeGroupOrderStore(groupIds(10L, 11L)),
                lastViewed,
                FakeLastDestinationStore(LastDestination.Group(GroupId(11L))),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(11L), state.selectedGroup?.id)
            assertFalse(state.myPosts)
            // The RESTORED group is the one landing on it marks viewed (its activity dot
            // clears) — not the drawer's first.
            assertEquals(groupIds(11L).toSet(), lastViewed.stored?.keys)
        }

    @Test
    fun `load restores the My Posts feed when it was the last destination`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                myPostsRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                FakeLastDestinationStore(LastDestination.MyPosts),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(state.myPosts)
            assertNull(state.selectedGroup)
            assertEquals(listOf(TopicId(300L)), state.items.map { it.id })
        }

    @Test
    fun `load with a persisted Messages destination opens the default group underneath`() =
        runTest(UnconfinedTestDispatcher()) {
            // Messages is a screen-level flag restored by FeedScreen, not part of
            // FeedState — the feed itself loads exactly as if nothing were persisted, so
            // the drawer's "back out of Messages" destinations are populated underneath.
            val vm = FeedViewModel(
                twoGroupRepo(),
                this,
                FakeGroupOrderStore(groupIds(11L, 10L)),
                FakeGroupLastViewedStore(),
                FakeLastDestinationStore(LastDestination.Messages),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(11L), state.selectedGroup?.id)
            assertFalse(state.myPosts)
        }

    @Test
    fun `load falls back to the default group when the restored group was left`() =
        runTest(UnconfinedTestDispatcher()) {
            // Group 99 was left since last launch. The stale id flows through fetchFeed's
            // existing firstOrNull fallback — not around it — landing on the stored
            // order's first group.
            val vm = FeedViewModel(
                twoGroupRepo(),
                this,
                FakeGroupOrderStore(groupIds(11L, 10L)),
                FakeGroupLastViewedStore(),
                FakeLastDestinationStore(LastDestination.Group(GroupId(99L))),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(11L), state.selectedGroup?.id)
        }

    @Test
    fun `a second load does not re-apply the restored destination`() =
        runTest(UnconfinedTestDispatcher()) {
            // The error screen's Retry and error pull-to-refresh both reuse load(); the
            // restore is a one-shot, so they keep today's default-group fallback instead
            // of yanking the user back to a stale persisted destination.
            val vm = FeedViewModel(
                myPostsRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                FakeLastDestinationStore(LastDestination.MyPosts),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(assertIs<FeedState.Loaded>(vm.state.value).myPosts)

            // load() skips a loaded feed (D19), so reach the error screen first.
            vm.forceError()
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertFalse(state.myPosts)
            assertEquals(GroupId(10L), state.selectedGroup?.id)
        }

    @Test
    fun `refresh does not re-read the persisted destination`() =
        runTest(UnconfinedTestDispatcher()) {
            val destinationStore = FakeLastDestinationStore(LastDestination.MyPosts)
            val vm = FeedViewModel(
                myPostsRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(assertIs<FeedState.Loaded>(vm.state.value).myPosts)

            // The store moves on (e.g. the Messages drawer row wrote from FeedScreen) —
            // pull-to-refresh must keep the current selection, not re-apply the store.
            destinationStore.save(LastDestination.Group(GroupId(10L)))
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(state.myPosts)
            assertNull(state.selectedGroup)
        }

    @Test
    fun `selectGroup persists the group as the last destination`() =
        runTest(UnconfinedTestDispatcher()) {
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                twoGroupRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            // load() only reads the store; navigation is what writes it.
            assertNull(destinationStore.stored)

            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))
            vm.selectGroup(sock)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.Group(GroupId(11L)), destinationStore.stored)
        }

    @Test
    fun `selectMyPosts persists My Posts as the last destination`() =
        runTest(UnconfinedTestDispatcher()) {
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                myPostsRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
        }

    @Test
    fun `selectMyPosts records the destination even when My Posts is already showing`() =
        runTest(UnconfinedTestDispatcher()) {
            // The drawer's Posts row calls selectMyPosts while the Messages overlay may
            // cover an already-my-posts feed; the call no-ops as a switch, but the user
            // still navigated somewhere the next launch must reopen.
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                myPostsRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)

            // The user opens Messages (persisted by FeedScreen's drawer callback)...
            destinationStore.save(LastDestination.Messages)
            // ...then taps Posts again: a no-op switch that must still be recorded.
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
        }

    @Test
    fun `selectMyPosts records the destination even when the feed is not loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            // The drawer tap has already dismissed the Messages overlay at the screen
            // level; if the feed underneath is Error (or Refreshing) the switch no-ops,
            // but the store must not keep saying Messages.
            val destinationStore = FakeLastDestinationStore(LastDestination.Messages)
            val vm = FeedViewModel(
                myPostsRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.forceError()
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
        }

    @Test
    fun `selectGroup records the destination even when the feed is not loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            val destinationStore = FakeLastDestinationStore(LastDestination.Messages)
            val vm = FeedViewModel(
                twoGroupRepo(),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.forceError()
            vm.selectGroup(Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L)))
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.Group(GroupId(11L)), destinationStore.stored)
        }

    @Test
    fun `load with restored My Posts and no groups falls back to the group feed`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #456: a zero-groups user who once tapped Posts must not relaunch into
            // the blank My Posts page forever — the restore falls back to the group feed,
            // where the no-groups onboarding (#431) can show.
            val vm = FeedViewModel(
                FeedRepository(routingApiClient { path ->
                    when {
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") -> "<html><body>no groups</body></html>"
                        else -> error("Unexpected: $path")
                    }
                }, messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                FakeLastDestinationStore(LastDestination.MyPosts),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertFalse(state.myPosts)
            assertTrue(state.groups.isEmpty())
        }

    @Test
    fun `load with a restored Messages destination does not mark the default group viewed`() =
        runTest(UnconfinedTestDispatcher()) {
            // The default group loads hidden UNDER the restored Messages overlay — marking
            // it viewed would clear its activity dot for topics the user never saw.
            val lastViewed = FakeGroupLastViewedStore()
            val vm = FeedViewModel(
                twoGroupRepo(),
                this,
                FakeGroupOrderStore(groupIds(11L, 10L)),
                lastViewed,
                FakeLastDestinationStore(LastDestination.Messages),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(lastViewed.stored.isNullOrEmpty())
        }

    @Test
    fun `a failed first load still consumes the restore`() =
        runTest(UnconfinedTestDispatcher()) {
            // Pins consumeRestoredDestination's documented invariant: the latch is set
            // before the read, so Retry after an error-first-launch keeps the default
            // fallback instead of re-applying a stale persisted destination. The user (so the
            // account) is known: only a load before the account is known keeps the restore.
            var fail = true
            val vm = FeedViewModel(
                FeedRepository(routingApiClient { path ->
                    if (fail && !path.contains("/current_user")) error("boom")
                    when {
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") -> MEMBERSHIPS_HTML
                        path.contains("/groups/search") -> GROUPS_JSON
                        path.contains("/forums/") -> topicsJson(100L)
                        path.contains("/topics/") -> topicDetailJson(100L)
                        else -> error("Unexpected: $path")
                    }
                }, messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                FakeLastDestinationStore(LastDestination.MyPosts),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Error>(vm.state.value)

            fail = false
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertFalse(state.myPosts)
        }

    @Test
    fun `forceError drops the feed into the Error state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.forceError()
        assertIs<FeedState.Error>(vm.state.value)
    }

    @Test
    fun `load recovers from a forced Error state`() = runTest(UnconfinedTestDispatcher()) {
        // The Retry button's contract: load() must work from Error (refresh() does not).
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.forceError()
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)
    }

    @Test
    fun `load transitions to Error when api fails`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(
            FeedRepository(errorApiClient(), messagesEnabled = true),
            this,
            FakeGroupOrderStore(),
            FakeGroupLastViewedStore(),
        )
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<FeedState.Error>(vm.state.value)
        assertEquals("Simulated network error", state.message)
    }

    @Test
    fun `refresh transitions through Refreshing to Loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)

        vm.refresh()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)
    }

    @Test
    fun `refresh is a no-op when state is not Loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        // State is Loading — refresh should silently do nothing
        vm.refresh()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loading>(vm.state.value)
    }

    /**
     * Repo that records every request path in [paths]. The topic list of a group
     * (`/forums/`) calls [onTopicList] with its 1-based call number, so a test can make a later
     * call fail. [membershipsHtml] and [groupsJson] set the user's groups.
     */
    private fun recordingRepo(
        paths: MutableList<String>,
        membershipsHtml: String = MEMBERSHIPS_HTML,
        groupsJson: String = GROUPS_JSON,
        onTopicList: (Int) -> Unit = {},
    ): FeedRepository {
        val topicListCalls = RequestCounter()
        return FeedRepository(routingApiClient { path ->
            paths.add(path)
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> membershipsHtml
                path.contains("/groups/search") -> groupsJson
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":300,"title":"Topic 300","forum_id":42}],
                        "paginator":{"page":1,"page_count":1,"results":1}}"""
                path.contains("/forums/") -> {
                    onTopicList(topicListCalls.increment())
                    topicsJson(100L)
                }
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
    }

    @Test
    fun `refresh leaves Refreshing for Loading and signals when the session expired`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                recordingRepo(mutableListOf()) { call ->
                    if (call > 1) throw SessionExpiredException("expired")
                },
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(vm.state.value)

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loading>(vm.state.value)
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `refresh shows the error when the topic list fails`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                recordingRepo(mutableListOf()) { call ->
                    if (call > 1) throw RuntimeException("Simulated network error")
                },
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<FeedState.Error>(vm.state.value)
            assertEquals("Simulated network error", state.message)
        }

    @Test
    fun `refresh on My Posts takes the full path and reads current_user and memberships`() =
        runTest(UnconfinedTestDispatcher()) {
            val paths = mutableListOf<String>()
            val vm = FeedViewModel(
                recordingRepo(paths), this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            paths.clear()

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, paths.count { it.contains("/current_user") })
            assertEquals(1, paths.count { it.contains("memberships") })
            assertTrue(assertIs<FeedState.Loaded>(vm.state.value).myPosts)
        }

    @Test
    fun `refresh with no group takes the full path and reads current_user and memberships`() =
        runTest(UnconfinedTestDispatcher()) {
            val paths = mutableListOf<String>()
            val vm = FeedViewModel(
                recordingRepo(
                    paths,
                    membershipsHtml = "<html><body></body></html>",
                    groupsJson = """{"groups":[]}""",
                ),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertNull(assertIs<FeedState.Loaded>(vm.state.value).selectedGroup)
            paths.clear()

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, paths.count { it.contains("/current_user") })
            assertEquals(1, paths.count { it.contains("memberships") })
        }

    @Test
    fun `selectGroup filters feed to the chosen group`() = runTest(UnconfinedTestDispatcher()) {
        val group2 = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))
        var topicsForumId = 0L
        val vm = FeedViewModel(
            twoGroupRepo { topicsForumId = it },
            this,
            FakeGroupOrderStore(),
            FakeGroupLastViewedStore(),
        )
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)

        vm.selectGroup(group2)
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<FeedState.Loaded>(vm.state.value)
        assertEquals(group2, state.selectedGroup)
        assertEquals(43L, topicsForumId)
    }

    @Test
    fun `selectGroup switches to the new group immediately with blank loading content`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #214: selecting a group snaps the chrome to it and clears the content
            // to empty while the new group loads — not the old group's topics under a
            // spinner. The parked forum-43 fetch lets us observe that intermediate state.
            val gate = CompletableDeferred<Unit>()
            val repo = FeedRepository(
                suspendableRoutingApiClient { url ->
                    val path = url.encodedPath
                    when {
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") -> """<html><body>
                            <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                            <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                            </body></html>"""
                        path.contains("/groups/search") -> """{"groups":[
                            {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                            {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                        ]}"""
                        path.contains("/forums/43/") -> { gate.await(); topicsJson(200L) }
                        path.contains("/forums/") -> topicsJson(100L)
                        path.contains("/topics/") -> topicDetailJson(
                            path.split("/topics/")[1].replace(".json", "").toLong(),
                        )
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val group2 = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(vm.state.value)

            vm.selectGroup(group2)
            // The forum-43 fetch is parked: the feed is already Refreshing on the new group
            // with no items (blank content), before any of group 2's topics have arrived.
            val switching = assertIs<FeedState.Refreshing>(vm.state.value)
            assertEquals(group2, switching.stale.selectedGroup)
            assertEquals(emptyList(), switching.stale.items)

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(group2, loaded.selectedGroup)
            assertEquals(1, loaded.items.size)
        }

    @Test
    fun `reorderGroups reorders the drawer and persists the new order`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeGroupOrderStore()
            val vm = FeedViewModel(twoGroupRepo(), this, store, FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(groupIds(10L, 11L), loaded.groups.map { it.id })

            vm.reorderGroups(loaded.groups.reversed())
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(groupIds(11L, 10L), after.groups.map { it.id })
            assertEquals(groupIds(11L, 10L), store.stored)
            // Selection and items are untouched — reordering only affects the drawer.
            assertEquals(loaded.selectedGroup, after.selectedGroup)
            assertEquals(loaded.items, after.items)
        }

    @Test
    fun `reorderGroups ignores a list that isn't a permutation of the current groups`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeGroupOrderStore()
            val vm = FeedViewModel(twoGroupRepo(), this, store, FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            val (first) = loaded.groups
            val seededOrder = store.stored

            // Dropping a group and duplicating another isn't a valid reorder.
            vm.reorderGroups(listOf(first, first))
            awaitChildren(coroutineContext[Job]!!)

            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(loaded.groups, after.groups)
            assertEquals(seededOrder, store.stored)
        }

    @Test
    fun `reorderGroups is a no-op when state is not Loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeGroupOrderStore(groupIds(10L))
            val vm = FeedViewModel(successRepo(), this, store, FakeGroupLastViewedStore())
            vm.reorderGroups(listOf(group))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loading>(vm.state.value)
            assertEquals(groupIds(10L), store.stored)
        }

    @Test
    fun `selectGroup is a no-op when state is not Loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.selectGroup(group)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loading>(vm.state.value)
    }

    /**
     * Two groups; the forum-43 (Sock Society) and My Posts fetches wait for [gate]. Give
     * [dispatcher] when the test has two requests waiting at once.
     */
    private fun gatedRepo(
        gate: CompletableDeferred<Unit>,
        dispatcher: CoroutineDispatcher? = null,
    ): FeedRepository =
        FeedRepository(
            suspendableRoutingApiClient(dispatcher = dispatcher) { url ->
                val path = url.encodedPath
                when {
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> """<html><body>
                        <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                        <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                        </body></html>"""
                    path.contains("/groups/search") -> """{"groups":[
                        {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                        {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                    ]}"""
                    path.contains("filtered_topics") -> {
                        gate.await()
                        """{"topics":[{"id":300,"title":"Topic 300","forum_id":42}],
                            "paginator":{"page":1,"page_count":1,"results":1}}"""
                    }
                    path.contains("/forums/43/") -> { gate.await(); topicsJson(200L) }
                    path.contains("/forums/") -> topicsJson(100L)
                    path.contains("/topics/") -> topicDetailJson(
                        path.split("/topics/")[1].replace(".json", "").toLong(),
                    )
                    else -> error("Unexpected: $path")
                }
            },
            messagesEnabled = true,
        )

    @Test
    fun `selectGroup while Refreshing cancels the fetch in flight and switches`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                gatedRepo(gate, pinToTestScheduler()),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val first = (vm.state.value as FeedState.Loaded).groups.first { it.id == GroupId(10L) }
            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))

            vm.selectGroup(sock)
            assertIs<FeedState.Refreshing>(vm.state.value)
            // Back while the Sock Society fetch is parked.
            vm.selectGroup(first)
            // The forum-42 fetch is not parked, and the parked fetch is cancelled, so the
            // children finish with the gate still closed.
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            // The cancelled Sock Society fetch must not overwrite the later choice.
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(10L), loaded.selectedGroup?.id)
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
        }

    @Test
    fun `a reset during a Refreshing switch drops the switch result`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                gatedRepo(gate),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))

            vm.selectGroup(sock)
            assertIs<FeedState.Refreshing>(vm.state.value)
            vm.resetSession()
            assertIs<FeedState.Loading>(vm.state.value)

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            // The old account's parked switch must not land in the next account's feed.
            assertIs<FeedState.Loading>(vm.state.value)
        }

    /**
     * Three groups; forum 43 (Sock Society) waits for [gate], and forums 42 and 44 fail
     * once [failing] is set. The first load happens before it is set, so it succeeds.
     */
    private fun failingRepo(
        gate: CompletableDeferred<Unit>,
        dispatcher: CoroutineDispatcher,
        failing: () -> Boolean,
    ): FeedRepository =
        FeedRepository(
            suspendableRoutingApiClient(dispatcher = dispatcher) { url ->
                val path = url.encodedPath
                when {
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> """<html><body>
                        <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                        <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                        <a href="https://www.ravelry.com/groups/hat">Hat Club</a>
                        </body></html>"""
                    path.contains("/groups/search") -> """{"groups":[
                        {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                        {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43},
                        {"id":12,"name":"Hat Club","permalink":"hat","forum_id":44}
                    ]}"""
                    path.contains("/forums/43/") -> { gate.await(); topicsJson(200L) }
                    path.contains("/forums/42/") || path.contains("/forums/44/") -> {
                        if (failing()) error("fetch failed")
                        topicsJson(100L)
                    }
                    path.contains("/topics/") -> topicDetailJson(
                        path.split("/topics/")[1].replace(".json", "").toLong(),
                    )
                    else -> error("Unexpected: $path")
                }
            },
            messagesEnabled = true,
        )

    @Test
    fun `a failed Back after a cancelled switch restores the last real feed`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var failing = false
            val vm = FeedViewModel(
                failingRepo(gate, pinToTestScheduler()) { failing },
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<FeedState.Loaded>(vm.state.value)
            val first = before.groups.first { it.id == GroupId(10L) }
            val sock = before.groups.first { it.id == GroupId(11L) }

            vm.selectGroup(sock)
            assertIs<FeedState.Refreshing>(vm.state.value)
            failing = true
            // Back to the first group before the Sock Society fetch lands; that fetch fails.
            vm.selectGroup(first)
            awaitChildren(coroutineContext[Job]!!)

            // The user sees the last real feed, not an empty Sock Society.
            assertEquals(before, vm.state.value)
            gate.complete(Unit)
        }

    @Test
    fun `a failed switch after two taps restores the last real feed`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var failing = false
            val vm = FeedViewModel(
                failingRepo(gate, pinToTestScheduler()) { failing },
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<FeedState.Loaded>(vm.state.value)
            val sock = before.groups.first { it.id == GroupId(11L) }
            val hat = before.groups.first { it.id == GroupId(12L) }

            vm.selectGroup(sock)
            failing = true
            vm.selectGroup(hat)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, vm.state.value)
            gate.complete(Unit)
        }

    @Test
    fun `a tap on the group that is already loading keeps its fetch`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = FeedViewModel(
                gatedRepo(gate),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))

            vm.selectGroup(sock)
            val loading = vm.state.value
            vm.selectGroup(sock)
            assertEquals(loading, vm.state.value)

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(11L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
        }

    @Test
    fun `selectGroup while My Posts is Refreshing switches to the group`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                gatedRepo(gate, pinToTestScheduler()),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val first = (vm.state.value as FeedState.Loaded).groups.first { it.id == GroupId(10L) }

            vm.selectMyPosts()
            assertTrue(assertIs<FeedState.Refreshing>(vm.state.value).stale.myPosts)
            vm.selectGroup(first)
            awaitChildren(coroutineContext[Job]!!)
            val switched = assertIs<FeedState.Loaded>(vm.state.value)
            assertFalse(switched.myPosts)
            assertEquals(GroupId(10L), switched.selectedGroup?.id)
            // The destination follows the screen: the first group, not Posts.
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertFalse(loaded.myPosts)
            assertEquals(GroupId(10L), loaded.selectedGroup?.id)
        }

    @Test
    fun `selectMyPosts while a group is Refreshing cancels that fetch`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = FeedViewModel(
                gatedRepo(gate, pinToTestScheduler()),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))

            vm.selectGroup(sock)
            vm.selectMyPosts()
            assertTrue(assertIs<FeedState.Refreshing>(vm.state.value).stale.myPosts)

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(loaded.myPosts)
            assertNull(loaded.selectedGroup)
        }

    @Test
    fun `load signals sessionExpired and stays Loading when session expires`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                FeedRepository(sessionExpiredApiClient(), messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loading>(vm.state.value)
            // sessionExpired is filter{it}.map{} on a StateFlow, so first() returns
            // immediately without suspension when the flag is already true
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `selectGroup signals sessionExpired and returns stale state when session expires`() =
        runTest(UnconfinedTestDispatcher()) {
            val topicCallCount = RequestCounter()
            val repo = FeedRepository(routingApiClient { path ->
                when {
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> MEMBERSHIPS_HTML
                    path.contains("/groups/search") -> GROUPS_JSON
                    path.contains("/forums/") -> {
                        if (topicCallCount.increment() > 1) throw SessionExpiredException("expired")
                        topicsJson(100L)
                    }
                    path.contains("/topics/") -> topicDetailJson(100L)
                    else -> error("Unexpected: $path")
                }
            }, messagesEnabled = true)
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(vm.state.value)

            vm.selectGroup((vm.state.value as FeedState.Loaded).groups.first())
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(vm.state.value)
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `load error falls back to default message when exception has no message`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                FeedRepository(nullMessageApiClient(), messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Error>(vm.state.value)
            assertEquals("Failed to load feed", state.message)
        }

    @Test
    fun `refresh re-fetches with the current group filter`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(group)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(group, (vm.state.value as FeedState.Loaded).selectedGroup)

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(group, after.selectedGroup)
        }

    /**
     * Like [successRepo] but also answers the join flow: the homepage GET that scrapes the
     * CSRF token, and the group-join POST. Lets a join succeed and reload.
     */
    private fun joinRepo(): FeedRepository =
        FeedRepository(routingApiClient { path ->
            when {
                path.endsWith("/join") -> "ok"
                path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)

    @Test
    fun `joinSupportGroup joins then reloads ending Idle and Loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(joinRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(vm.state.value)

            vm.joinSupportGroup("fibersocial-app-support")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<JoinState.Idle>(vm.joinState.value)
            assertIs<FeedState.Loaded>(vm.state.value)
        }

    @Test
    fun `joinSupportGroup surfaces a failure as JoinState Error`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                FeedRepository(errorApiClient(), messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.joinSupportGroup("fibersocial-app-support")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<JoinState.Error>(vm.joinState.value)
            // A reopened drawer clears the stale error.
            vm.acknowledgeJoinError()
            assertIs<JoinState.Idle>(vm.joinState.value)
        }

    @Test
    fun `joinSupportGroup routes a session expiry to login`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                FeedRepository(sessionExpiredApiClient(), messagesEnabled = true),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.joinSupportGroup("fibersocial-app-support")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<JoinState.Idle>(vm.joinState.value)
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `joinSupportGroup ignores a double-tap while already joining`() =
        runTest(UnconfinedTestDispatcher()) {
            // Gated so the "still joining" window is deterministic rather than dependent
            // on whether the underlying fetch happens to suspend for real — platform-
            // dependent (see the loadMore concurrency tests) and would make this flaky.
            val gate = CompletableDeferred<Unit>()
            val tokenFetchCount = RequestCounter()
            val repo = FeedRepository(
                suspendableRoutingApiClient { url ->
                    val path = url.encodedPath
                    when {
                        path.isEmpty() || path == "/" -> {
                            tokenFetchCount.increment()
                            gate.await()
                            TOKEN_PAGE_HTML
                        }
                        path.endsWith("/join") -> "ok"
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") -> MEMBERSHIPS_HTML
                        path.contains("/groups/search") -> GROUPS_JSON
                        path.contains("/forums/") -> topicsJson(100L)
                        path.contains("/topics/") -> topicDetailJson(100L)
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.joinSupportGroup("fibersocial-app-support")
            assertIs<JoinState.Joining>(vm.joinState.value)
            // Still parked on the token fetch — a second call must no-op, not double-join.
            vm.joinSupportGroup("fibersocial-app-support")

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, tokenFetchCount.count)
            assertIs<JoinState.Idle>(vm.joinState.value)
        }

    @Test
    fun `joinSupportGroup resolves the selected group from stale state while Refreshing`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val joinReloadStarted = CompletableDeferred<Unit>()
            var armed = false
            var refreshParked = false
            val repo = FeedRepository(
                suspendableRoutingApiClient(dispatcher = pinToTestScheduler()) { url ->
                    val path = url.encodedPath
                    when {
                        path.endsWith("/join") -> "ok"
                        path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") ->
                            """<html><body>
                            <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                            <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                            </body></html>"""
                        path.contains("/groups/search") ->
                            """{"groups":[
                                {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                                {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                            ]}"""
                        path.contains("/forums/") -> {
                            // Once armed, the first topic list request (from refreshGroups())
                            // parks here so the test can observe FeedState.Refreshing; later
                            // requests (joinSupportGroup's own reload) go straight through.
                            // The reload is issued after joinSupportGroup read the state, so
                            // its arrival tells the test it is safe to release the refresh.
                            if (armed) {
                                armed = false
                                refreshParked = true
                                gate.await()
                            } else if (refreshParked) {
                                joinReloadStarted.complete(Unit)
                            }
                            topicsJson(100L)
                        }
                        path.contains("/topics/") -> topicDetailJson(100L)
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            // Select the group that is NOT the default, so a lookup that fails and falls back
            // to the default group shows up as a different selection.
            val sock = assertIs<FeedState.Loaded>(vm.state.value).groups.single { it.id == GroupId(11L) }
            vm.selectGroup(sock)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(sock, assertIs<FeedState.Loaded>(vm.state.value).selectedGroup)

            // Starts refreshGroups()'s own fetchFeed, which parks on its topic list request, so
            // the state is Refreshing(stale = loaded) when joinSupportGroup reads it below.
            armed = true
            vm.refreshGroups()

            // joinSupportGroup must resolve the group to reselect from stale.selectedGroup,
            // not a direct FeedState.Loaded read (state isn't Loaded right now).
            vm.joinSupportGroup("fibersocial-app-support")
            // Hold the refresh until the join has read the state and started its reload; else
            // the refresh ends first and the join reads Loaded, which skips the stale path.
            joinReloadStarted.await()
            // The join's own result lands while the refresh is still parked. The refresh would
            // overwrite it later with the same group, so only this check tells the paths apart.
            vm.joinState.first { it is JoinState.Idle }
            assertEquals(sock, assertIs<FeedState.Loaded>(vm.state.value).selectedGroup)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(sock, after.selectedGroup)
        }

    @Test
    fun `a leave that ends during a topic page refresh keeps the group out of the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val leaveGate = CompletableDeferred<Unit>()
            val pageGate = CompletableDeferred<Unit>()
            var armed = false
            var left = false
            fun membershipsHtml(permalinks: List<String>) = "<html><body>" +
                permalinks.joinToString("") {
                    "<a href=\"https://www.ravelry.com/groups/$it\">$it</a>"
                } + "</body></html>"
            val repo = FeedRepository(
                suspendableRoutingApiClient(dispatcher = pinToTestScheduler()) { url ->
                    val path = url.encodedPath
                    when {
                        path.endsWith("/leave") -> {
                            leaveGate.await()
                            left = true
                            "ok"
                        }
                        path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") ->
                            membershipsHtml(if (left) listOf("kal-hub") else listOf("kal-hub", "sock"))
                        path.contains("/groups/search") ->
                            """{"groups":[
                                {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                                {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                            ]}"""
                        path.contains("/forums/") -> {
                            // The first topic list request after arming is the pull's: it
                            // parks until the leave has ended. The leave's own reload passes.
                            if (armed) {
                                armed = false
                                pageGate.await()
                            }
                            topicsJson(100L)
                        }
                        path.contains("/topics/") -> topicDetailJson(100L)
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            val sock = loaded.groups.single { it.id == GroupId(11L) }
            assertEquals(GroupId(10L), loaded.selectedGroup?.id)

            vm.leaveGroup(sock) // parks on the leave request; the feed is still Loaded
            armed = true
            vm.refresh() // reads the group list that still has the group, then parks
            leaveGate.complete(Unit)
            vm.leavingGroupId.first { it == null }
            pageGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(after.groups.none { it.id == GroupId(11L) })
            assertEquals(GroupId(10L), after.selectedGroup?.id)
        }

    @Test
    fun `a topic page that lands after a failed leave reload keeps the error`() =
        runTest(UnconfinedTestDispatcher()) {
            val leaveGate = CompletableDeferred<Unit>()
            val pageGate = CompletableDeferred<Unit>()
            var armed = false
            var left = false
            val repo = FeedRepository(
                suspendableRoutingApiClient(dispatcher = pinToTestScheduler()) { url ->
                    val path = url.encodedPath
                    when {
                        path.endsWith("/leave") -> {
                            leaveGate.await()
                            left = true
                            "ok"
                        }
                        path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        // The reload after the leave fails here.
                        path.contains("memberships") -> if (left) {
                            error("memberships unavailable")
                        } else {
                            "<html><body>" +
                                "<a href=\"https://www.ravelry.com/groups/kal-hub\">kal-hub</a>" +
                                "<a href=\"https://www.ravelry.com/groups/sock\">sock</a>" +
                                "</body></html>"
                        }
                        path.contains("/groups/search") ->
                            """{"groups":[
                                {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                                {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                            ]}"""
                        path.contains("/forums/") -> {
                            if (armed) {
                                armed = false
                                pageGate.await()
                            }
                            topicsJson(100L)
                        }
                        path.contains("/topics/") -> topicDetailJson(100L)
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val sock = assertIs<FeedState.Loaded>(vm.state.value).groups.single { it.id == GroupId(11L) }

            vm.leaveGroup(sock) // parks on the leave request
            armed = true
            vm.refresh() // parks on the topic page
            leaveGate.complete(Unit)
            vm.leavingGroupId.first { it == null }
            assertIs<FeedState.Error>(vm.state.value) // the reload after the leave failed
            pageGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // The page must not bring back the list from the start of the pull.
            assertIs<FeedState.Error>(vm.state.value)
        }

    /** Two-group memberships-then-leave repo: after a /leave POST, [remaining] permalinks stay. */
    private fun leaveRepo(remainingAfterLeave: List<String>, onLeave: () -> Unit = {}): FeedRepository {
        var left = false
        fun membershipsHtml(permalinks: List<String>) = "<html><body>" +
            permalinks.joinToString("") { "<a href=\"https://www.ravelry.com/groups/$it\">$it</a>" } +
            "</body></html>"
        return FeedRepository(routingApiClient { path ->
            when {
                path.endsWith("/leave") -> { left = true; onLeave(); "ok" }
                path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") ->
                    membershipsHtml(if (left) remainingAfterLeave else listOf("kal-hub", "sock"))
                path.contains("/groups/search") -> """{"groups":[
                    {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                    {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                ]}"""
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
    }

    @Test
    fun `leaveGroup drops the left group and falls back to default when it was the selected one`() =
        runTest(UnconfinedTestDispatcher()) {
            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))
            val vm = FeedViewModel(
                leaveRepo(remainingAfterLeave = listOf("kal-hub")),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(sock)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(11L), (vm.state.value as FeedState.Loaded).selectedGroup?.id)

            vm.leaveGroup(sock)
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(loaded.groups.none { it.id == GroupId(11L) }) // left group gone
            assertEquals(GroupId(10L), loaded.selectedGroup?.id)      // fell back to the default group
            assertEquals(null, vm.leavingGroupId.value)      // spinner flag cleared
        }

    @Test
    fun `leaveGroup keeps the current selection when a different group is left`() =
        runTest(UnconfinedTestDispatcher()) {
            val kal = Group(id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L))
            val sock = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))
            val vm = FeedViewModel(
                leaveRepo(remainingAfterLeave = listOf("sock")),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(sock)
            awaitChildren(coroutineContext[Job]!!)

            vm.leaveGroup(kal)
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(loaded.groups.none { it.id == GroupId(10L) })
            assertEquals(GroupId(11L), loaded.selectedGroup?.id) // still viewing Sock Society
        }

    @Test
    fun `leaveGroup is ignored when the feed is not loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.leaveGroup(Group(id = GroupId(1L), name = "x", permalink = "x", forumId = ForumId(1L)))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loading>(vm.state.value)
        assertEquals(null, vm.leavingGroupId.value)
    }

    @Test
    fun `leaveGroup clears the leaving flag when the leave fails`() = runTest(UnconfinedTestDispatcher()) {
        val repo = FeedRepository(routingApiClient { path ->
            when {
                path.endsWith("/leave") -> error("boom")
                path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
        val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        val group = (vm.state.value as FeedState.Loaded).groups.first()

        vm.leaveGroup(group)
        awaitChildren(coroutineContext[Job]!!)
        // The leave failed, so the group stays and the spinner flag still resets — but
        // unlike before issue #263, the failure is no longer silent: leaveError carries a
        // message the dialog can surface instead of auto-dismissing as if it succeeded.
        assertIs<FeedState.Loaded>(vm.state.value)
        assertEquals(null, vm.leavingGroupId.value)
        assertEquals("boom", vm.leaveError.value)
    }

    @Test
    fun `acknowledgeLeaveError clears a stale leave error`() = runTest(UnconfinedTestDispatcher()) {
        val repo = FeedRepository(routingApiClient { path ->
            when {
                path.endsWith("/leave") -> error("boom")
                path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
        val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        val group = (vm.state.value as FeedState.Loaded).groups.first()

        vm.leaveGroup(group)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("boom", vm.leaveError.value)

        vm.acknowledgeLeaveError()
        assertEquals(null, vm.leaveError.value)
    }

    /** Two-page repo for the single group above: page 1 has topic 100, page 2 has topic 200. */
    private fun twoPageRepo(): FeedRepository {
        val forumCallCount = RequestCounter()
        return FeedRepository(routingApiClient { path ->
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> {
                    if (forumCallCount.increment() == 1) {
                        """{"topics":[{"id":100,"title":"Topic 100"}],
                            "paginator":{"page":1,"page_count":2,"results":2}}"""
                    } else {
                        """{"topics":[{"id":200,"title":"Topic 200"}],
                            "paginator":{"page":2,"page_count":2,"results":2}}"""
                    }
                }
                path.contains("/topics/") ->
                    topicDetailJson(path.split("/topics/")[1].replace(".json", "").toLong())
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
    }

    @Test
    fun `load reports hasMore true when the first page is not the last`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(twoPageRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(listOf(TopicId(100L)), state.items.map { it.id })
            assertTrue(state.hasMore)
        }

    @Test
    fun `loadMore appends the next page and clears hasMore once exhausted`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(twoPageRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(listOf(TopicId(100L), TopicId(200L)), after.items.map { it.id })
            assertFalse(after.hasMore)
            assertFalse(after.loadingMore)
        }

    @Test
    fun `loadMore is a no-op when hasMore is false`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(successRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        val before = assertIs<FeedState.Loaded>(vm.state.value)
        assertFalse(before.hasMore)

        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(before, vm.state.value)
    }

    @Test
    fun `loadMore is a no-op when state is not Loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(twoPageRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<FeedState.Loading>(vm.state.value)
    }

    @Test
    fun `loadMore sets loadingMore synchronously so a second call is ignored while in flight`() =
        runTest(UnconfinedTestDispatcher()) {
            // Gated so the "still in flight" window is deterministic rather than
            // dependent on whether the underlying fetch happens to suspend for real —
            // that's platform-dependent (observed to differ between the JVM and
            // Robolectric test targets) and made this assertion flaky.
            val gate = CompletableDeferred<Unit>()
            val vm = FeedViewModel(
                gatedTwoPageRepo(gate, pinToTestScheduler()),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()
            val midFlight = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(midFlight.loadingMore)

            // A second call while the first is still in flight must no-op, not double-fetch.
            vm.loadMore()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(listOf(TopicId(100L), TopicId(200L)), after.items.map { it.id })
        }

    /**
     * Two-page repo for the single group above whose page-2 request suspends on [gate]
     * until the test completes it — lets a test hold a `loadMore()` fetch in flight while
     * driving other ViewModel calls to completion.
     */
    private fun gatedTwoPageRepo(
        gate: CompletableDeferred<Unit>,
        dispatcher: CoroutineDispatcher,
    ): FeedRepository =
        FeedRepository(
            suspendableRoutingApiClient(dispatcher = dispatcher) { url ->
                val path = url.encodedPath
                when {
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> MEMBERSHIPS_HTML
                    path.contains("/groups/search") -> GROUPS_JSON
                    path.contains("/forums/") ->
                        if (url.parameters["page"] == "2") {
                            gate.await()
                            """{"topics":[{"id":200,"title":"Topic 200"}],
                                "paginator":{"page":2,"page_count":2,"results":2}}"""
                        } else {
                            """{"topics":[{"id":100,"title":"Topic 100"}],
                                "paginator":{"page":1,"page_count":2,"results":2}}"""
                        }
                    path.contains("/topics/") ->
                        topicDetailJson(path.split("/topics/")[1].replace(".json", "").toLong())
                    else -> error("Unexpected: $path")
                }
            },
            messagesEnabled = true,
        )

    @Test
    fun `loadMore discards its stale page if a refresh completes first`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = FeedViewModel(
                gatedTwoPageRepo(gate, pinToTestScheduler()),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            val parentJob = coroutineContext[Job]!!
            vm.load()
            awaitChildren(parentJob)
            assertEquals(listOf(TopicId(100L)), (vm.state.value as FeedState.Loaded).items.map { it.id })

            // Starts the page-2 fetch, which parks on `gate` — loadingMore stays true
            // until the test lets it through below. Capture its Job by reference so later
            // steps can await specific coroutines without joining this still-parked one.
            vm.loadMore()
            assertTrue((vm.state.value as FeedState.Loaded).loadingMore)
            val loadMoreJob = parentJob.children.single()

            // A refresh for the same group completes in full while the page-2 fetch is
            // still in flight, replacing state with a brand-new page-1 Loaded instance.
            vm.refresh()
            awaitChildrenExcept(parentJob, loadMoreJob)
            val refreshed = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(listOf(TopicId(100L)), refreshed.items.map { it.id })
            assertFalse(refreshed.loadingMore)

            // Now let the stale page-2 fetch resolve. Before the fix, its guard only
            // compared group id (unchanged) and would splice topic 200 onto the
            // already-refreshed items. It must be discarded instead.
            gate.complete(Unit)
            loadMoreJob.join()
            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(listOf(TopicId(100L)), after.items.map { it.id })
            assertEquals(refreshed, after)
        }

    @Test
    fun `loadMore failure does not clobber state after the user switched groups`() =
        runTest(UnconfinedTestDispatcher()) {
            val group2 = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))
            val gate = CompletableDeferred<Unit>()
            val repo = FeedRepository(
                suspendableRoutingApiClient { url ->
                    val path = url.encodedPath
                    when {
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") ->
                            """<html><body>
                            <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                            <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                            </body></html>"""
                        path.contains("/groups/search") ->
                            """{"groups":[
                                {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                                {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                            ]}"""
                        path.contains("/forums/42/") -> {
                            // group 1 (KAL Hub)'s first page reports a further page so
                            // loadMore() is reachable, then its page-2 fetch parks on
                            // `gate` and fails once released.
                            if (url.parameters["page"] == "2") {
                                gate.await()
                                error("Simulated failure for a superseded loadMore fetch")
                            } else {
                                """{"topics":[{"id":100,"title":"Topic 100"}],
                                    "paginator":{"page":1,"page_count":2,"results":2}}"""
                            }
                        }
                        path.contains("/forums/43/") -> topicsJson(200L)
                        path.contains("/topics/") ->
                            topicDetailJson(path.split("/topics/")[1].replace(".json", "").toLong())
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            val parentJob = coroutineContext[Job]!!
            vm.load()
            awaitChildren(parentJob)
            assertEquals(group, (vm.state.value as FeedState.Loaded).selectedGroup)

            // Starts group 1's page-2 fetch, which parks on `gate`. Capture its Job by
            // reference so later steps can await specific coroutines without joining
            // this still-parked one.
            vm.loadMore()
            assertTrue((vm.state.value as FeedState.Loaded).loadingMore)
            val loadMoreJob = parentJob.children.single()

            // The user switches to group 2 before the stuck fetch resolves.
            vm.selectGroup(group2)
            awaitChildrenExcept(parentJob, loadMoreJob)
            val switched = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(group2, switched.selectedGroup)

            // Now the superseded fetch fails. Before the fix, the catch block
            // unconditionally reverted `_state.value` to the pre-fetch group-1 snapshot,
            // even though the user has since moved on to group 2.
            gate.complete(Unit)
            loadMoreJob.join()
            val after = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(group2, after.selectedGroup)
            assertEquals(switched, after)
        }

    /**
     * Single-group repo whose one topic (id 100) reports [postsCount] total posts and a
     * read marker at [lastRead] — so the loaded card starts with a known unread badge.
     */
    private fun unreadRepo(postsCount: Int = 10, lastRead: Int = 0): FeedRepository =
        FeedRepository(routingApiClient { path ->
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") ->
                    topicDetailJson(100L, postsCount = postsCount, lastRead = lastRead)
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)

    @Test
    fun `markTopicReadUpTo lowers the unread badge and moves the first-unread marker`() =
        runTest(UnconfinedTestDispatcher()) {
            // 10 posts, never read → the card starts fully unread (issue #185).
            val vm = FeedViewModel(unreadRepo(postsCount = 10), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<FeedState.Loaded>(vm.state.value).items.single()
            assertEquals(10, before.unreadCount)

            // Reading up to post 6 leaves posts 7..10 unread, first unread post 7.
            vm.markTopicReadUpTo(TopicId(100L), readUpTo = 6)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()
            assertEquals(4, item.unreadCount)
            assertEquals(7, item.firstUnreadPostNumber)
        }

    @Test
    fun `markTopicReadUpTo clears the badge and marker once the whole topic is read`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(unreadRepo(postsCount = 10), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.markTopicReadUpTo(TopicId(100L), readUpTo = 10)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()
            assertEquals(0, item.unreadCount)
            assertNull(item.firstUnreadPostNumber)
        }

    @Test
    fun `markTopicReadUpTo never raises the unread count`() =
        runTest(UnconfinedTestDispatcher()) {
            // Ravelry's marker only advances; a lower readUpTo than an earlier one must
            // not bump the badge back up.
            val vm = FeedViewModel(unreadRepo(postsCount = 10), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.markTopicReadUpTo(TopicId(100L), readUpTo = 6) // unread -> 4
            vm.markTopicReadUpTo(TopicId(100L), readUpTo = 3) // would be 7 (>4): ignored
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()
            assertEquals(4, item.unreadCount)
            assertEquals(7, item.firstUnreadPostNumber)
        }
    // ---- drawer dots: per-group activity (issue #350 part 3) ----

    private val july1 = "2026/07/01 12:00:00 +0000"
    private val july5 = "2026/07/05 12:00:00 +0000"
    private val july10 = "2026/07/10 12:00:00 +0000"
    private val july19 = "2026/07/19 12:00:00 +0000"

    /** Epoch millis for a Ravelry-format timestamp, so tests can express "before/after". */
    private fun ms(timestamp: String): Long =
        parseRavelryTimestamp(timestamp)!!.toEpochMilliseconds()

    /**
     * Two groups — KAL Hub (id 10, forum 42) and Sock Society (id 11, forum 43) — whose
     * topic lists report [repliedAtByForumId] as their newest reply, plus a
     * `filtered_topics?status=posting` leg serving [postingJson].
     *
     * KAL Hub is first in fetch order, so it is the default group `load()` opens (and
     * therefore marks viewed); Sock Society stays unvisited, which is what lets a test
     * observe a dot at all.
     *
     * [messagesStatus] is the HTTP status of the `/messages/list` route; a non-OK status
     * is served with [messagesPayload] as its body.
     *
     * `filtered_topics` is routed BEFORE the generic `/forums/` branch: it lives under
     * `/forums/` too, so the order is load-bearing.
     */
    private fun activityRepo(
        repliedAtByForumId: Map<Long, String>,
        postingJson: String = """{"topics":[]}""",
    ): FeedRepository = FeedRepository(routingApiClient { path ->
        when {
            path.contains("/current_user") -> CURRENT_USER_JSON
            path.contains("memberships") ->
                """<html><body>
                <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                </body></html>"""
            path.contains("/groups/search") ->
                """{"groups":[
                    {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                    {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                ]}"""
            path.contains("filtered_topics") -> postingJson
            path.contains("/forums/") -> {
                val forumId = path.split("/forums/")[1].split("/")[0].toLong()
                val repliedAt = repliedAtByForumId[forumId]
                """{"topics":[{"id":${forumId * 10},"title":"T","replied_at":${
                    if (repliedAt != null) "\"$repliedAt\"" else "null"
                }}]}"""
            }
            path.contains("/topics/") -> topicDetailJson(
                path.split("/topics/")[1].replace(".json", "").toLong()
            )
            else -> error("Unexpected: $path")
        }
    }, messagesEnabled = true)

    @Test
    fun `a group with activity since it was last viewed gets a dot`() =
        runTest(UnconfinedTestDispatcher()) {
            // The headline of Option A: the dot means "something happened here since you
            // looked", derived from the group's newest post vs a stored last-viewed time —
            // NOT from read markers, which don't exist for topics nobody has opened.
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july5), 11L to ms(july5)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(
                // Sock Society (forum 43) has a reply after the 5th; KAL Hub's is before it.
                activityRepo(mapOf(42L to july1, 43L to july10)),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(setOf(ForumId(43L)), vm.drawerUnread.value.unreadGroupForumIds)
        }

    @Test
    fun `opening a group clears its dot and records the visit`() =
        runTest(UnconfinedTestDispatcher()) {
            // The other half of Option A, and the whole point of it: under the old
            // read-marker rule the only way to clear a group's dot was to open EVERY unread
            // topic and read to the end, which in a busy group meant the dot never went out.
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july5), 11L to ms(july5)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(
                activityRepo(mapOf(42L to july1, 43L to july10)),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(setOf(ForumId(43L)), vm.drawerUnread.value.unreadGroupForumIds)

            val sock = assertIs<FeedState.Loaded>(vm.state.value).groups.first { it.id == GroupId(11L) }
            vm.selectGroup(sock)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
            assertEquals(ms(july19), lastViewed.stored?.get(GroupId(11L)))
        }

    @Test
    fun `a re-check after opening a group does not re-light its dot`() =
        runTest(UnconfinedTestDispatcher()) {
            // The visit has to be PERSISTED, not just cleared in memory — otherwise the
            // next foreground refresh would compare against the old timestamp and the dot
            // would come straight back.
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july5), 11L to ms(july5)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(
                activityRepo(mapOf(42L to july1, 43L to july10)),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            val sock = assertIs<FeedState.Loaded>(vm.state.value).groups.first { it.id == GroupId(11L) }
            vm.selectGroup(sock)
            awaitChildren(coroutineContext[Job]!!)

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
        }

    @Test
    fun `the group shown on load is not dotted for activity the user is looking at`() =
        runTest(UnconfinedTestDispatcher()) {
            // KAL Hub's newest reply (the 10th) is after its stored last view (the 1st),
            // but load() opens it, so the user is staring at that very activity.
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july1), 11L to ms(july19)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(
                activityRepo(mapOf(42L to july10, 43L to july1)),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
            assertEquals(ms(july19), lastViewed.stored?.get(GroupId(10L)))
        }

    @Test
    fun `a first run seeds every group silently instead of lighting them all`() =
        runTest(UnconfinedTestDispatcher()) {
            // Nothing stored (fresh install). Both groups have recent activity, but a
            // drawer that lights up everywhere on first launch is noise, not signal.
            val lastViewed = FakeGroupLastViewedStore()
            val vm = FeedViewModel(
                activityRepo(mapOf(42L to july10, 43L to july10)),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
            assertEquals(mapOf(GroupId(10L) to ms(july19), GroupId(11L) to ms(july19)), lastViewed.stored)
        }

    @Test
    fun `a group opened while a refresh is in flight keeps its cleared dot`() =
        runTest(UnconfinedTestDispatcher()) {
            // The refresh computes its last-viewed map from the snapshot it STARTED with,
            // and it is slow (1 + groups.size requests). If persisting that map plainly
            // overwrote the store, a group the user opened meanwhile would be rolled back
            // to its old timestamp and its dot would light straight back up. The persist
            // merges by taking the later timestamp per group, which this pins down.
            var clock = ms(july5)
            val gate = CompletableDeferred<Unit>()
            val groupTopicsSeen = RequestCounter()
            val repo = FeedRepository(
                suspendableRoutingApiClient(dispatcher = pinToTestScheduler()) { url ->
                    val path = url.encodedPath
                    when {
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") ->
                            """<html><body>
                            <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                            <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                            </body></html>"""
                        path.contains("/groups/search") ->
                            """{"groups":[
                                {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                                {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                            ]}"""
                        path.contains("filtered_topics") -> """{"topics":[]}"""
                        path.contains("/forums/43/") -> {
                            // Hold ONLY the refresh's fan-out request for forum 43 (the
                            // first one the feed load doesn't make), opening the window.
                            if (groupTopicsSeen.increment() == 1) gate.await()
                            """{"topics":[{"id":430,"title":"T","replied_at":"$july10"}]}"""
                        }
                        path.contains("/forums/") ->
                            """{"topics":[{"id":420,"title":"T","replied_at":"$july1"}]}"""
                        path.contains("/topics/") -> topicDetailJson(
                            path.split("/topics/")[1].replace(".json", "").toLong()
                        )
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july5), 11L to ms(july5)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(repo, this, FakeGroupOrderStore(), lastViewed, now = { clock })
            vm.load()
            // load() only fetches the default group (forum 42), so the gate can't hold it.
            awaitChildren(coroutineContext[Job]!!)

            // Refresh starts and blocks mid-fan-out on forum 43.
            vm.refreshDrawerUnread()
            // ...meanwhile the user opens Sock Society, at a LATER time than the snapshot.
            clock = ms(july19)
            val sock = assertIs<FeedState.Loaded>(vm.state.value).groups.first { it.id == GroupId(11L) }
            vm.selectGroup(sock)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // Forum 43's activity (the 10th) is older than the visit (the 19th): no dot,
            // and the visit survived in the store.
            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
            assertEquals(ms(july19), lastViewed.stored?.get(GroupId(11L)))
        }

    @Test
    fun `a group whose activity fetch fails shows no dot`() =
        runTest(UnconfinedTestDispatcher()) {
            // No timestamp on any topic is the same "unknown" case as a failed request:
            // don't invent a dot out of missing data.
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july1), 11L to ms(july1)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(
                activityRepo(repliedAtByForumId = emptyMap()),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.unreadGroupForumIds.isEmpty())
        }

    // ---- the "Your Posts" dot after reading (issue #350 part 2, as revised by part 3) ----

    /**
     * A feed repo whose `filtered_topics` route (the "Your Posts" leg and the My Posts
     * feed) serves whatever [payload] currently holds, so a test can change the answer
     * mid-test and detect from the resulting [FeedViewModel.drawerUnread] whether a
     * re-check actually re-fetched.
     *
     * [payload] is a [MutableStateFlow], not a plain `var`: a route body that suspends can
     * resume on another thread (see [FakeFeedTokenStorage]'s KDoc), and a StateFlow's
     * volatile-backed value guarantees it observes the test thread's write, where an
     * unsynchronized field would be a CI-only flake.
     *
     * `filtered_topics` is routed BEFORE the generic `/forums/` branch: it lives under
     * `/forums/` too, so the order is load-bearing.
     */
    private fun drawerDotRepo(
        payload: MutableStateFlow<String>,
        postsCount: Int = 10,
        messagesPayload: MutableStateFlow<String> = MutableStateFlow(NO_UNREAD_MESSAGES_JSON),
        messagesStatus: MutableStateFlow<HttpStatusCode> = MutableStateFlow(HttpStatusCode.OK),
    ): FeedRepository {
        val api = routingApiClient(
            status = { path ->
                if (path.contains("/messages/list")) messagesStatus.value else HttpStatusCode.OK
            },
        ) { path ->
            when {
                path.contains("/messages/list") -> messagesPayload.value
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("filtered_topics") -> payload.value
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L, postsCount = postsCount)
                else -> error("Unexpected: $path")
            }
        }
        return FeedRepository(api, messagesEnabled = true)
    }

    /** One topic with unread replies in [forumId] — lights the "Your Posts" dot. */
    private fun unreadTopicJson(forumId: Long) =
        """{"topics":[{"id":1,"title":"T","forum_id":$forumId,"forum_posts_count":5,"last_read":3}]}"""

    /** One fully-read topic — lights nothing. */
    private val readTopicJson =
        """{"topics":[{"id":1,"title":"T","forum_id":42,"forum_posts_count":5,"last_read":5}]}"""

    /** An `unread_only` inbox probe that finds mail — lights the "Messages" dot. */
    private val unreadMessagesJson =
        """{"messages":[{"id":5,"subject":"Hi","read_message":false}]}"""


    @Test
    fun `refreshDrawerUnreadAfterReading re-checks the Your Posts dot from the My Posts feed`() =
        runTest(UnconfinedTestDispatcher()) {
            // The "Your Posts" dot stayed read-marker based under Option A, so reading IS
            // still the natural moment it can go out — and on the My Posts feed every topic
            // is by definition one the user posted in.
            val payload = MutableStateFlow(unreadTopicJson(forumId = 999L))
            val vm = FeedViewModel(
                drawerDotRepo(payload),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()
            assertTrue(item.unreadCount > 0)

            // Ravelry now reports nothing unread; only an actual re-fetch can observe that.
            payload.value = readTopicJson
            vm.markTopicReadUpTo(item.id, readUpTo = item.postCount)
            vm.refreshDrawerUnreadAfterReading(item.id)
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `refreshDrawerUnreadAfterReading passes the group forum ids so a pin cannot hold the dot`() =
        runTest(UnconfinedTestDispatcher()) {
            // An own-group unread topic lights the dot; then only an injected pin (sticky,
            // in no group forum) is left unread. With the groups' forum ids the re-check
            // ignores it; with an empty set the filter would be skipped and the dot stay lit.
            val payload = MutableStateFlow(unreadTopicJson(forumId = 42L))
            val vm = FeedViewModel(
                drawerDotRepo(payload),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()

            payload.value =
                """{"topics":[{"id":9,"title":"Pin","forum_id":999,"sticky":true,"forum_posts_count":50,"last_read":0}]}"""
            vm.refreshDrawerUnreadAfterReading(item.id)
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `messagesNeedSignIn clears on a later probe that succeeds`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #392. The flag is a property of the latest probe, not a latch: once the
            // user signs in again the next full probe must report it gone.
            val messagesStatus = MutableStateFlow(HttpStatusCode.Forbidden)
            val messagesBody =
                MutableStateFlow("""{"error":"message-read scope is required for this action"}""")
            val vm = FeedViewModel(
                drawerDotRepo(
                    MutableStateFlow(readTopicJson),
                    messagesPayload = messagesBody,
                    messagesStatus = messagesStatus,
                ),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesNeedSignIn)

            messagesStatus.value = HttpStatusCode.OK
            messagesBody.value = NO_UNREAD_MESSAGES_JSON
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.messagesNeedSignIn)
        }

    @Test
    fun `refreshMessagesUnreadAfterReading clears the dot once the inbox has been read`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #372. Reading is the only moment this dot can go out: drawer-open
            // deliberately doesn't refresh, so without the re-probe it would linger until
            // the next foreground activation or drawer pull-to-refresh.
            val messages = MutableStateFlow(unreadMessagesJson)
            val vm = FeedViewModel(
                drawerDotRepo(MutableStateFlow(readTopicJson), messagesPayload = messages),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesHaveUnread)

            // THE RACE this ordering exists to avoid: the re-probe is a GET, and a GET that
            // beats the mark-read POST still sees the message unread and re-lights the very
            // dot it is meant to clear. So Ravelry's side is flipped FIRST — standing in for
            // markMessageRead having returned — and only then does the re-probe run.
            messages.value = NO_UNREAD_MESSAGES_JSON
            vm.refreshMessagesUnreadAfterReading()
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.messagesHaveUnread)
        }

    @Test
    fun `refreshMessagesUnreadAfterReading skips the re-probe when the messages dot is dark`() =
        runTest(UnconfinedTestDispatcher()) {
            // With nothing lit there is nothing a read could clear, so the request is pure
            // waste — the same gate the Your Posts version has.
            val messages = MutableStateFlow(NO_UNREAD_MESSAGES_JSON)
            val vm = FeedViewModel(
                drawerDotRepo(MutableStateFlow(readTopicJson), messagesPayload = messages),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertFalse(vm.drawerUnread.value.messagesHaveUnread)

            // If a re-probe fired it would pick this up and light the dot.
            messages.value = unreadMessagesJson
            vm.refreshMessagesUnreadAfterReading()
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.messagesHaveUnread)
        }

    private val unreadFromBlockedJson =
        """{"messages":[{"id":5,"subject":"Hi","sender":{"username":"blocked_user"},"read_message":false}]}"""

    @Test
    fun `refreshDrawerUnread leaves the messages dot dark when the unread mail is from a blocked user`() =
        runTest(UnconfinedTestDispatcher()) {
            // Issue #814: the Messages list hides this conversation, so the dot must stay dark.
            val blocked = KeyValueBlockedUsersStore(FakeKeyValueStore())
            blocked.block(Username("blocked_user"))
            val vm = FeedViewModel(
                drawerDotRepo(
                    MutableStateFlow(readTopicJson),
                    messagesPayload = MutableStateFlow(unreadFromBlockedJson),
                ),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                blockedUsersStore = blocked,
            )

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.messagesHaveUnread)
        }

    @Test
    fun `refreshMessagesDotAfterBlockChange follows a block and an unblock without a restart`() =
        runTest(UnconfinedTestDispatcher()) {
            val blocked = KeyValueBlockedUsersStore(FakeKeyValueStore())
            val vm = FeedViewModel(
                drawerDotRepo(
                    MutableStateFlow(readTopicJson),
                    messagesPayload = MutableStateFlow(unreadFromBlockedJson),
                ),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                blockedUsersStore = blocked,
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesHaveUnread)

            blocked.block(Username("blocked_user"))
            vm.refreshMessagesDotAfterBlockChange()
            awaitChildren(coroutineContext[Job]!!)
            assertFalse(vm.drawerUnread.value.messagesHaveUnread)

            blocked.unblock(Username("blocked_user"))
            vm.refreshMessagesDotAfterBlockChange()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesHaveUnread)
        }

    /**
     * Messages answers for the re-probe order tests. Every inbox row is from `blocked_user`.
     * A one-row request (nobody blocked) answers at once, unless [passGate] holds one; the
     * 25-row request (someone blocked) waits for [blockedGate].
     */
    private fun TestScope.gatedInboxRepo(
        blockedGate: CompletableDeferred<Unit>,
        passGate: MutableStateFlow<CompletableDeferred<Unit>?> = MutableStateFlow(null),
    ) = FeedRepository(
        suspendableRoutingApiClient(dispatcher = pinToTestScheduler()) { url ->
            val path = url.encodedPath
            when {
                path.contains("/messages/list") -> {
                    if (url.parameters["page_size"] == "25") blockedGate.await() else passGate.value?.await()
                    unreadFromBlockedJson
                }
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("filtered_topics") -> readTopicJson
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(100L)
                else -> error("Unexpected: $path")
            }
        },
        messagesEnabled = true,
    )

    @Test
    fun `a block then an unblock leaves the dot lit when the block answer arrives last`() =
        runTest(UnconfinedTestDispatcher()) {
            val blockedGate = CompletableDeferred<Unit>()
            val blocked = KeyValueBlockedUsersStore(FakeKeyValueStore())
            val vm = FeedViewModel(
                gatedInboxRepo(blockedGate),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                blockedUsersStore = blocked,
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesHaveUnread)

            blocked.block(Username("blocked_user"))
            vm.refreshMessagesDotAfterBlockChange() // waits at blockedGate: it would answer "dark"
            blocked.unblock(Username("blocked_user"))
            vm.refreshMessagesDotAfterBlockChange() // answers "lit" at once
            blockedGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.messagesHaveUnread)
        }

    @Test
    fun `a dots pass that read the old blocked set does not relight the dot after a block`() =
        runTest(UnconfinedTestDispatcher()) {
            val passGate = MutableStateFlow<CompletableDeferred<Unit>?>(null)
            val blocked = KeyValueBlockedUsersStore(FakeKeyValueStore())
            val vm = FeedViewModel(
                gatedInboxRepo(CompletableDeferred<Unit>().also { it.complete(Unit) }, passGate),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
                blockedUsersStore = blocked,
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesHaveUnread)

            val release = CompletableDeferred<Unit>()
            passGate.value = release
            vm.refreshDrawerUnread() // reads the empty blocked set, then waits at the gate
            blocked.block(Username("blocked_user"))
            vm.refreshMessagesDotAfterBlockChange() // answers "dark" at once
            assertFalse(vm.drawerUnread.value.messagesHaveUnread)
            release.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.messagesHaveUnread)
        }

    @Test
    fun `refreshMessagesDotAfterBlockChange sends nothing before the first dots pass`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(
                drawerDotRepo(
                    MutableStateFlow(readTopicJson),
                    messagesPayload = MutableStateFlow(unreadMessagesJson),
                ),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )

            vm.refreshMessagesDotAfterBlockChange()
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.messagesHaveUnread)
        }

    @Test
    fun `refreshDrawerUnread lights the messages dot before the feed has loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            // Group-independent, like the Your Posts leg: it resolves with no groups yet.
            val vm = FeedViewModel(
                drawerDotRepo(
                    MutableStateFlow(readTopicJson),
                    messagesPayload = MutableStateFlow(unreadMessagesJson),
                ),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )

            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.messagesHaveUnread)
            assertFalse(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `refreshDrawerUnreadAfterReading skips the re-check when the Your Posts dot is dark`() =
        runTest(UnconfinedTestDispatcher()) {
            // Backing out of a topic is very common; with nothing lit there is nothing a
            // read could clear, so the request would be pure waste.
            val payload = MutableStateFlow(readTopicJson)
            val vm = FeedViewModel(
                drawerDotRepo(payload),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertFalse(vm.drawerUnread.value.yourPostsHasUnread)

            // If a re-check fired, it would pick this up and light the dot.
            payload.value = unreadTopicJson(forumId = 999L)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()
            vm.refreshDrawerUnreadAfterReading(item.id)
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `refreshDrawerUnreadAfterReading skips the re-check when reading from a group feed`() =
        runTest(UnconfinedTestDispatcher()) {
            // Deliberate narrowing: outside the My Posts feed, whether the user posted in
            // the topic they just read isn't known without another fetch, and the dot is
            // lit often enough that guessing yes would make the gate near-unconditional.
            // It settles on the next foreground activation or drawer pull instead.
            val payload = MutableStateFlow(unreadTopicJson(forumId = 999L))
            val vm = FeedViewModel(
                drawerDotRepo(payload),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)

            // A group feed is showing, not My Posts, so this must not re-fetch — if it did,
            // it would observe the now-read payload and clear the dot.
            payload.value = readTopicJson
            vm.markTopicReadUpTo(TopicId(100L), readUpTo = 10)
            vm.refreshDrawerUnreadAfterReading(TopicId(100L))
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `reading a topic no longer touches the per-group dots`() =
        runTest(UnconfinedTestDispatcher()) {
            // Superseded by part 3: a group's dot is cleared by VISITING the group, not by
            // reading its topics. This pins down that the read path leaves them alone
            // rather than two mechanisms fighting over the same state.
            val lastViewed = FakeGroupLastViewedStore(mapOf(10L to ms(july5), 11L to ms(july5)).mapKeys { GroupId(it.key) })
            val vm = FeedViewModel(
                activityRepo(
                    mapOf(42L to july1, 43L to july10),
                    postingJson = unreadTopicJson(forumId = 999L),
                ),
                this,
                FakeGroupOrderStore(),
                lastViewed,
                now = { ms(july19) },
            )
            vm.load()
            // The real screen only refreshes once the feed is loaded (the per-group leg
            // needs the user's groups), so sequence it the same way here.
            awaitChildren(coroutineContext[Job]!!)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(setOf(ForumId(43L)), vm.drawerUnread.value.unreadGroupForumIds)

            val topicId = assertIs<FeedState.Loaded>(vm.state.value).items.single().id
            vm.markTopicReadUpTo(topicId, readUpTo = 99)
            vm.refreshDrawerUnreadAfterReading(topicId)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(setOf(ForumId(43L)), vm.drawerUnread.value.unreadGroupForumIds)
        }

    @Test
    fun `refreshDrawerUnreadAfterReading is a no-op when the topic is no longer in the feed`() =
        runTest(UnconfinedTestDispatcher()) {
            // This runs on a callback fired when the read POST lands, so the feed can have
            // been reloaded or switched to another group in the meantime — the just-read
            // topic need not still be on screen. No re-fetch, and no crash.
            val payload = MutableStateFlow(unreadTopicJson(forumId = 999L))
            val vm = FeedViewModel(
                drawerDotRepo(payload),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)

            payload.value = readTopicJson
            vm.refreshDrawerUnreadAfterReading(TopicId(999_999L))
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `refreshDrawerUnreadAfterReading is a no-op when the feed is not loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            // Same callback timing: a session expiry or reset() can have dropped the feed
            // out of Loaded before the read POST landed.
            val vm = FeedViewModel(
                drawerDotRepo(MutableStateFlow(readTopicJson)),
                this,
                FakeGroupOrderStore(),
                FakeGroupLastViewedStore(),
            )

            vm.refreshDrawerUnreadAfterReading(TopicId(100L))
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loading>(vm.state.value)
            assertEquals(DrawerUnread(), vm.drawerUnread.value)
        }

    @Test
    fun `markTopicReadUpTo is a no-op when the feed is not loaded`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(unreadRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            // No load(): state is still Loading, so there is nothing to update.
            vm.markTopicReadUpTo(TopicId(100L), readUpTo = 5)
            assertIs<FeedState.Loading>(vm.state.value)
        }

    @Test
    fun `markTopicReadUpTo is a no-op when the topic is not in the feed`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(unreadRepo(postsCount = 10), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = vm.state.value

            vm.markTopicReadUpTo(TopicId(999L), readUpTo = 5)
            assertEquals(before, vm.state.value)
        }

    /**
     * [successRepo] plus a filtered_topics route for the "My Posts" feed. Routed BEFORE
     * the generic `/forums/` branch — filtered_topics lives under `/forums/` too, so the
     * order is load-bearing. Each call returns the next page (300 then 301) so loadMore
     * can be exercised; page 1 of 2 → hasMore.
     */
    private fun myPostsRepo(): FeedRepository {
        val filteredCalls = RequestCounter()
        return FeedRepository(routingApiClient { path ->
            when {
                path.contains("/current_user") -> CURRENT_USER_JSON
                path.contains("memberships") -> MEMBERSHIPS_HTML
                path.contains("/groups/search") -> GROUPS_JSON
                path.contains("filtered_topics") -> {
                    val n = filteredCalls.increment()
                    val id = if (n == 1) 300L else 301L
                    """{"topics":[{"id":$id,"title":"Topic $id","forum_id":42}],
                        "paginator":{"page":$n,"page_count":2,"results":2}}"""
                }
                path.contains("/forums/") -> topicsJson(100L)
                path.contains("/topics/") -> topicDetailJson(
                    path.split("/topics/")[1].replace(".json", "").toLong(),
                )
                else -> error("Unexpected: $path")
            }
        }, messagesEnabled = true)
    }

    @Test
    fun `selectMyPosts swaps to the cross-group feed and clears the group selection`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(myPostsRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(state.myPosts)
            assertNull(state.selectedGroup)
            assertEquals(listOf(TopicId(300L)), state.items.map { it.id })
            // Attributed to KAL Hub via the list entry's forum_id 42.
            assertEquals("KAL Hub", state.items.single().groupName)
            assertTrue(state.hasMore)
        }

    @Test
    fun `selectGroup leaves the my-posts view`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(myPostsRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        vm.selectMyPosts()
        awaitChildren(coroutineContext[Job]!!)

        vm.selectGroup(group)
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<FeedState.Loaded>(vm.state.value)
        assertFalse(state.myPosts)
        assertEquals(group, state.selectedGroup)
        assertEquals(listOf(TopicId(100L)), state.items.map { it.id })
    }

    @Test
    fun `loadMore in the my-posts view appends the next cross-group page`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = FeedViewModel(myPostsRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<FeedState.Loaded>(vm.state.value)
            assertTrue(state.myPosts)
            assertEquals(listOf(TopicId(300L), TopicId(301L)), state.items.map { it.id })
            assertFalse(state.hasMore)
        }

    @Test
    fun `refresh keeps the my-posts view`() = runTest(UnconfinedTestDispatcher()) {
        val vm = FeedViewModel(myPostsRepo(), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        vm.selectMyPosts()
        awaitChildren(coroutineContext[Job]!!)

        vm.refresh()
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<FeedState.Loaded>(vm.state.value)
        assertTrue(state.myPosts)
        assertNull(state.selectedGroup)
    }

    @Test
    fun `joinSupportGroup keeps the my-posts view`() = runTest(UnconfinedTestDispatcher()) {
        // joinSupportGroup's reload threads `myPosts` through the same way refresh does
        // (see the test above) — this is the one other reload path that reads it.
        val vm = FeedViewModel(
            FeedRepository(routingApiClient { path ->
                when {
                    path.endsWith("/join") -> "ok"
                    path.isEmpty() || path == "/" -> TOKEN_PAGE_HTML
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> MEMBERSHIPS_HTML
                    path.contains("/groups/search") -> GROUPS_JSON
                    path.contains("filtered_topics") ->
                        """{"topics":[{"id":300,"title":"Topic 300","forum_id":42}]}"""
                    path.contains("/forums/") -> topicsJson(100L)
                    path.contains("/topics/") -> topicDetailJson(
                        path.split("/topics/")[1].replace(".json", "").toLong(),
                    )
                    else -> error("Unexpected: $path")
                }
            }, messagesEnabled = true),
            this,
            FakeGroupOrderStore(),
            FakeGroupLastViewedStore(),
        )
        vm.load()
        awaitChildren(coroutineContext[Job]!!)
        vm.selectMyPosts()
        awaitChildren(coroutineContext[Job]!!)

        vm.joinSupportGroup("fibersocial-app-support")
        awaitChildren(coroutineContext[Job]!!)

        assertIs<JoinState.Idle>(vm.joinState.value)
        val state = assertIs<FeedState.Loaded>(vm.state.value)
        assertTrue(state.myPosts)
        assertNull(state.selectedGroup)
    }

    /** How the Sock Society (forum 43) and My Posts fetches of [switchRepo] behave. */
    private enum class SwitchTarget { Succeeds, Fails, Expires, Parks }

    /**
     * Two groups. KAL Hub (forum 42) has two pages; its page 2 waits for [pageTwoGate].
     * The forum 43 and My Posts fetches follow [target], read at request time.
     */
    private fun switchRepo(
        pageTwoGate: CompletableDeferred<Unit> = CompletableDeferred(Unit),
        parkGate: CompletableDeferred<Unit> = CompletableDeferred(Unit),
        dispatcher: CoroutineDispatcher? = null,
        target: () -> SwitchTarget,
    ): FeedRepository {
        suspend fun switchedPage(): String {
            when (target()) {
                SwitchTarget.Succeeds -> {}
                SwitchTarget.Fails -> error("Simulated network error")
                SwitchTarget.Expires -> throw SessionExpiredException("expired")
                SwitchTarget.Parks -> parkGate.await()
            }
            return """{"topics":[{"id":300,"title":"Topic 300","forum_id":43}],
                "paginator":{"page":1,"page_count":1,"results":1}}"""
        }
        return FeedRepository(
            suspendableRoutingApiClient(dispatcher = dispatcher) { url ->
                val path = url.encodedPath
                when {
                    path.contains("/current_user") -> CURRENT_USER_JSON
                    path.contains("memberships") -> """<html><body>
                        <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                        <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                        </body></html>"""
                    path.contains("/groups/search") -> """{"groups":[
                        {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                        {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                    ]}"""
                    path.contains("filtered_topics") -> switchedPage()
                    path.contains("/forums/43/") -> switchedPage()
                    path.contains("/forums/42/") ->
                        if (url.parameters["page"] == "2") {
                            pageTwoGate.await()
                            """{"topics":[{"id":101,"title":"Topic 101"}],
                                "paginator":{"page":2,"page_count":2,"results":2}}"""
                        } else {
                            """{"topics":[{"id":100,"title":"Topic 100"}],
                                "paginator":{"page":1,"page_count":2,"results":2}}"""
                        }
                    path.contains("/topics/") -> topicDetailJson(
                        path.split("/topics/")[1].replace(".json", "").toLong(),
                    )
                    else -> error("Unexpected: $path")
                }
            },
            messagesEnabled = true,
        )
    }

    private val sockSociety = Group(id = GroupId(11L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L))

    @Test
    fun `a failed selectGroup leaves the store at the feed the user still sees`() =
        runTest(UnconfinedTestDispatcher()) {
            var target = SwitchTarget.Succeeds
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo { target }, this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            target = SwitchTarget.Fails

            vm.selectGroup(sockSociety)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
        }

    @Test
    fun `a failed selectMyPosts leaves the store at the feed the user still sees`() =
        runTest(UnconfinedTestDispatcher()) {
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo { SwitchTarget.Fails }, this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
        }

    @Test
    fun `selectMyPosts signals sessionExpired and shows the feed the user still sees`() =
        runTest(UnconfinedTestDispatcher()) {
            var target = SwitchTarget.Succeeds
            val vm = FeedViewModel(
                switchRepo { target }, this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            target = SwitchTarget.Expires

            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `a second tap on the group that is loading keeps the fetch in flight`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val fetches = RequestCounter()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) {
                    fetches.increment()
                    SwitchTarget.Parks
                },
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.selectGroup(sockSociety)
            vm.selectGroup(sockSociety)
            assertIs<FeedState.Refreshing>(vm.state.value)
            park.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, fetches.count)
            assertEquals(GroupId(11L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
        }

    @Test
    fun `a second My Posts tap while My Posts is loading keeps the fetch in flight`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val fetches = RequestCounter()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) {
                    fetches.increment()
                    SwitchTarget.Parks
                },
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.selectMyPosts()
            vm.selectMyPosts()
            park.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, fetches.count)
            assertTrue(assertIs<FeedState.Loaded>(vm.state.value).myPosts)
        }

    /** A drawer-dot repository whose probes throw [failure] once it is set. */
    private fun failingDotRepo(
        payload: MutableStateFlow<String>,
        messagesPayload: MutableStateFlow<String>,
        failure: MutableStateFlow<Exception?>,
    ): FeedRepository = FeedRepository(routingApiClient { path ->
        when {
            path.contains("/messages/list") -> failure.value?.let { throw it } ?: messagesPayload.value
            path.contains("/current_user") -> CURRENT_USER_JSON
            path.contains("memberships") -> MEMBERSHIPS_HTML
            path.contains("/groups/search") -> GROUPS_JSON
            path.contains("filtered_topics") -> failure.value?.let { throw it } ?: payload.value
            path.contains("/forums/") -> topicsJson(100L)
            path.contains("/topics/") -> topicDetailJson(100L)
            else -> error("Unexpected: $path")
        }
    }, messagesEnabled = true)

    @Test
    fun `refreshDrawerUnreadAfterReading keeps the dot and signals when the session expired`() =
        runTest(UnconfinedTestDispatcher()) {
            val failure = MutableStateFlow<Exception?>(null)
            val vm = FeedViewModel(
                failingDotRepo(
                    MutableStateFlow(unreadTopicJson(forumId = 999L)),
                    MutableStateFlow(NO_UNREAD_MESSAGES_JSON),
                    failure,
                ),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()

            failure.value = SessionExpiredException("expired")
            vm.refreshDrawerUnreadAfterReading(item.id)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `refreshDrawerUnreadAfterReading keeps the dot when the probe fails`() =
        runTest(UnconfinedTestDispatcher()) {
            val failure = MutableStateFlow<Exception?>(null)
            val vm = FeedViewModel(
                failingDotRepo(
                    MutableStateFlow(unreadTopicJson(forumId = 999L)),
                    MutableStateFlow(NO_UNREAD_MESSAGES_JSON),
                    failure,
                ),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            val item = assertIs<FeedState.Loaded>(vm.state.value).items.single()

            failure.value = RuntimeException("boom")
            vm.refreshDrawerUnreadAfterReading(item.id)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.yourPostsHasUnread)
        }

    @Test
    fun `refreshMessagesUnreadAfterReading keeps the dot and signals when the session expired`() =
        runTest(UnconfinedTestDispatcher()) {
            val failure = MutableStateFlow<Exception?>(null)
            val vm = FeedViewModel(
                failingDotRepo(
                    MutableStateFlow(readTopicJson),
                    MutableStateFlow(unreadMessagesJson),
                    failure,
                ),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.drawerUnread.value.messagesHaveUnread)

            failure.value = SessionExpiredException("expired")
            vm.refreshMessagesUnreadAfterReading()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.messagesHaveUnread)
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `refreshMessagesUnreadAfterReading keeps the dot when the probe fails`() =
        runTest(UnconfinedTestDispatcher()) {
            val failure = MutableStateFlow<Exception?>(null)
            val vm = FeedViewModel(
                failingDotRepo(
                    MutableStateFlow(readTopicJson),
                    MutableStateFlow(unreadMessagesJson),
                    failure,
                ),
                this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            failure.value = RuntimeException("boom")
            vm.refreshMessagesUnreadAfterReading()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(vm.drawerUnread.value.messagesHaveUnread)
        }

    @Test
    fun `a failed switch from My Posts leaves the store at My Posts`() =
        runTest(UnconfinedTestDispatcher()) {
            var target = SwitchTarget.Succeeds
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo { target }, this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
            target = SwitchTarget.Fails

            vm.selectGroup(sockSociety)
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(assertIs<FeedState.Loaded>(vm.state.value).myPosts)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
        }

    @Test
    fun `a drawer tap over Messages that then fails does not leave Messages in the store`() =
        runTest(UnconfinedTestDispatcher()) {
            var target = SwitchTarget.Succeeds
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo { target }, this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            // The user opens Messages, then taps a drawer group whose fetch fails.
            destinationStore.save(LastDestination.Messages)
            target = SwitchTarget.Fails

            vm.selectGroup(sockSociety)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
        }

    @Test
    fun `a switch that succeeds stores the new destination`() =
        runTest(UnconfinedTestDispatcher()) {
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo { SwitchTarget.Succeeds }, this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            vm.selectGroup(sockSociety)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.Group(GroupId(11L)), destinationStore.stored)
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
        }

    @Test
    fun `a switch that parks keeps the store off the target and off Messages`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) { SwitchTarget.Parks },
                this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            destinationStore.save(LastDestination.Messages)

            vm.selectGroup(sockSociety)
            assertIs<FeedState.Refreshing>(vm.state.value)
            yield()
            // Still in flight: the user sees KAL Hub underneath, not Messages.
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
            park.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.Group(GroupId(11L)), destinationStore.stored)
        }

    @Test
    fun `a switch that succeeds after the user opened Messages leaves Messages in the store`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) { SwitchTarget.Parks },
                this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(sockSociety)
            yield()
            // The user opens Messages from the drawer while the group still loads.
            destinationStore.save(LastDestination.Messages)

            park.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(11L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            assertEquals(LastDestination.Messages, destinationStore.stored)
        }

    @Test
    fun `a session expiry during a switch stores the feed the user sees`() =
        runTest(UnconfinedTestDispatcher()) {
            var target = SwitchTarget.Succeeds
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo { target }, this, FakeGroupOrderStore(), FakeGroupLastViewedStore(),
                destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            target = SwitchTarget.Expires

            vm.selectGroup(sockSociety)
            awaitChildren(coroutineContext[Job]!!)
            vm.sessionExpired.awaitSignal()
            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
        }

    @Test
    fun `a switch that finishes after a session reset stores nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) { SwitchTarget.Parks },
                this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(sockSociety)
            vm.resetSession()
            // The next account's store entry must survive the old switch finishing.
            destinationStore.save(LastDestination.MyPosts)

            park.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.MyPosts, destinationStore.stored)
        }

    /** A store whose read waits on [readGate] once [gateReads] is set, so a test can act mid-read. */
    private class GatedReadDestinationStore : LastDestinationStore {
        var stored: LastDestination? = null
            private set
        var gateReads = false
        val readGate = CompletableDeferred<Unit>()
        val readStarted = CompletableDeferred<Unit>()

        override suspend fun load(): LastDestination? {
            val value = stored
            if (gateReads) {
                readStarted.complete(Unit)
                readGate.await()
            }
            return value
        }

        override suspend fun save(destination: LastDestination) { stored = destination }
    }

    @Test
    fun `a session reset while the success check reads the store saves nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val destinationStore = GatedReadDestinationStore()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) { SwitchTarget.Parks },
                this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(sockSociety)
            yield()
            destinationStore.gateReads = true

            // The switch lands and its success check starts reading the store.
            park.complete(Unit)
            destinationStore.readStarted.await()
            vm.resetSession()
            destinationStore.readGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // The read returned the old value, but the old account must not save the target.
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)
        }

    @Test
    fun `a failed third tap after a parked second tap leaves the store on the first feed`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            var behaviour = SwitchTarget.Parks
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) { behaviour },
                this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val kalHub = assertIs<FeedState.Loaded>(vm.state.value).groups.first { it.id == GroupId(10L) }

            vm.selectGroup(sockSociety)
            behaviour = SwitchTarget.Fails
            vm.selectMyPosts()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
            assertEquals(LastDestination.Group(kalHub.id), destinationStore.stored)
        }

    @Test
    fun `a second tap on a parked group after Messages restores the visible feed then lands on the group`() =
        runTest(UnconfinedTestDispatcher()) {
            val park = CompletableDeferred<Unit>()
            val destinationStore = FakeLastDestinationStore()
            val vm = FeedViewModel(
                switchRepo(parkGate = park, dispatcher = pinToTestScheduler()) { SwitchTarget.Parks },
                this, FakeGroupOrderStore(),
                FakeGroupLastViewedStore(), destinationStore,
            )
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.selectGroup(sockSociety)
            yield()
            destinationStore.save(LastDestination.Messages)

            // The tap keeps the fetch but still dismisses Messages: the store names the feed
            // the user sees (KAL Hub), not Messages and not yet the target.
            vm.selectGroup(sockSociety)
            yield()
            assertEquals(LastDestination.Group(GroupId(10L)), destinationStore.stored)

            park.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(LastDestination.Group(GroupId(11L)), destinationStore.stored)
        }

    @Test
    fun `a failed switch started during loadMore clears loadingMore and loadMore works again`() =
        runTest(UnconfinedTestDispatcher()) {
            val pageTwo = CompletableDeferred<Unit>()
            val vm = FeedViewModel(
                switchRepo(pageTwoGate = pageTwo, dispatcher = pinToTestScheduler()) {
                    SwitchTarget.Fails
                },
                this,
                FakeGroupOrderStore(), FakeGroupLastViewedStore(),
            )
            val parentJob = coroutineContext[Job]!!
            vm.load()
            awaitChildren(parentJob)
            vm.loadMore()
            assertTrue((vm.state.value as FeedState.Loaded).loadingMore)
            val loadMoreJob = parentJob.children.single()

            vm.selectGroup(sockSociety)
            awaitChildrenExcept(parentJob, loadMoreJob)
            val afterFailure = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(GroupId(10L), afterFailure.selectedGroup?.id)
            assertFalse(afterFailure.loadingMore)

            // The interrupted page-2 fetch lands on a state that moved on, so it is dropped.
            pageTwo.complete(Unit)
            loadMoreJob.join()
            vm.loadMore()
            awaitChildren(parentJob)
            val appended = assertIs<FeedState.Loaded>(vm.state.value)
            assertEquals(listOf(TopicId(100L), TopicId(101L)), appended.items.map { it.id })
            assertFalse(appended.loadingMore)
        }

    /** Two groups like [twoGroupRepo], for the user [userJson]; [currentUserFails] answers 500 on the user. */
    private fun accountRepo(
        userJson: String,
        currentUserCalls: RequestCounter = RequestCounter(),
        currentUserFails: Boolean = false,
        currentUserFailing: () -> Boolean = { currentUserFails },
    ): FeedRepository = FeedRepository(
        routingApiClient(
            status = { path ->
                if (currentUserFailing() && path.contains("/current_user")) HttpStatusCode.InternalServerError else HttpStatusCode.OK
            },
        ) { path ->
            when {
                path.contains("/current_user") -> { currentUserCalls.increment(); userJson }
                path.contains("memberships") ->
                    """<html><body>
                    <a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                    <a href="https://www.ravelry.com/groups/sock">Sock Society</a>
                    </body></html>"""
                path.contains("/groups/search") ->
                    """{"groups":[
                        {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                        {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                    ]}"""
                path.contains("/forums/") -> {
                    val forumId = path.split("/forums/")[1].split("/")[0].toLong()
                    topicsJson(if (forumId == 42L) 100L else 200L)
                }
                path.contains("/topics/") -> topicDetailJson(
                    path.split("/topics/")[1].replace(".json", "").toLong()
                )
                else -> error("Unexpected: $path")
            }
        },
        messagesEnabled = true,
    )

    private val bobJson = """{"user":{"id":77,"username":"bob"}}"""

    @Test
    fun `a sign out while the current user is requested leaves no account selected`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val repo = FeedRepository(
                suspendableRoutingApiClient { url ->
                    if (url.encodedPath.contains("/current_user")) {
                        reached.complete(Unit)
                        release.await()
                        CURRENT_USER_JSON
                    } else {
                        error("stop after the user")
                    }
                },
                messagesEnabled = true,
            )
            val selectedResults = mutableListOf<Boolean>()
            val vm = FeedViewModel(
                repo, this, FakeGroupOrderStore(), device.lastViewed, device.lastDestination,
                onUserKnown = { user, generation ->
                    selectedResults += AccountSelection.selectIf(generation) { device.logIn(user.accountKey) }
                },
            )
            vm.load()
            reached.await()
            // The sign-out detaches the stores while the request is in flight. The view model
            // is not reset here, so only the select guard can stop the old account.
            device.scopedStores.forEach { it.detachAccount() }
            release.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(false), selectedResults)
            assertNull(device.accounts.active())
        }

    // The stores of one phone and a feed that selects the account like the app does.
    private fun kotlinx.coroutines.CoroutineScope.accountFeed(
        device: TestDevice,
        repo: FeedRepository,
        orderStore: FakeGroupOrderStore = FakeGroupOrderStore(),
    ) = FeedViewModel(
        repo, this, orderStore, device.lastViewed, device.lastDestination,
        viewStateStore = device.viewState,
        onUserKnown = { user, _ -> device.logIn(user.accountKey) },
    )

    @Test
    fun `load restores the last destination of the account that logs in again and not another account's`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            // Alice (id 42) is on Sock Society when she signs out.
            device.logIn("42")
            device.lastDestination.save(LastDestination.Group(GroupId(11L)))
            device.accounts.detachAccount()

            val alice = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            alice.load()
            awaitChildren(coroutineContext[Job]!!)
            // The user is fetched and the account selected BEFORE the destination is read.
            assertEquals(GroupId(11L), assertIs<FeedState.Loaded>(alice.state.value).selectedGroup?.id)

            device.accounts.detachAccount()
            val bob = accountFeed(device, accountRepo(bobJson))
            bob.load()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(GroupId(10L), assertIs<FeedState.Loaded>(bob.state.value).selectedGroup?.id)
        }

    @Test
    fun `load fetches the current user once`() = runTest(UnconfinedTestDispatcher()) {
        val calls = RequestCounter()
        val vm = accountFeed(TestDevice(), accountRepo(CURRENT_USER_JSON, calls))

        vm.load()
        awaitChildren(coroutineContext[Job]!!)

        assertIs<FeedState.Loaded>(vm.state.value)
        assertEquals(1, calls.count)
    }

    @Test
    fun `a failed user prefetch falls through to the feed fetch that reports the error`() =
        runTest(UnconfinedTestDispatcher()) {
            val calls = RequestCounter()
            val device = TestDevice()
            device.logIn("42")
            device.lastDestination.save(LastDestination.Group(GroupId(11L)))
            device.accounts.detachAccount()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON, calls, currentUserFails = true))

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            // The prefetch failed, and the feed asked again and reported the error itself.
            assertIs<FeedState.Error>(vm.state.value)
            assertEquals(2, calls.count)
            // No account is known, so nothing was read as the account's destination.
            assertNull(device.accounts.active())
        }

    @Test
    fun `a failed prefetch keeps the restore for the load that knows the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.logIn("42")
            device.lastDestination.save(LastDestination.Group(GroupId(11L)))
            device.accounts.detachAccount()
            var failing = true
            val userJson = CURRENT_USER_JSON
            val repo = FeedRepository(
                routingApiClient(status = { path -> if (failing && path.contains("/current_user")) HttpStatusCode.InternalServerError else HttpStatusCode.OK }) { path ->
                    when {
                        path.contains("/current_user") -> userJson
                        path.contains("memberships") ->
                            """<html><body><a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
                            <a href="https://www.ravelry.com/groups/sock">Sock Society</a></body></html>"""
                        path.contains("/groups/search") ->
                            """{"groups":[
                                {"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42},
                                {"id":11,"name":"Sock Society","permalink":"sock","forum_id":43}
                            ]}"""
                        path.contains("/forums/") -> topicsJson(100L)
                        path.contains("/topics/") -> topicDetailJson(path.split("/topics/")[1].replace(".json", "").toLong())
                        else -> error("Unexpected: $path")
                    }
                },
                messagesEnabled = true,
            )
            val vm = accountFeed(device, repo)
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Error>(vm.state.value)

            failing = false
            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(GroupId(11L), assertIs<FeedState.Loaded>(vm.state.value).selectedGroup?.id)
        }

    // Alice (id 42) has seen three groups. Her map must survive every way a session can start.
    private suspend fun TestDevice.seedAliceLastViewed() {
        logIn("42")
        lastViewed.save(mapOf(10L to 5L, 11L to 6L, 99L to 7L).mapKeys { GroupId(it.key) })
        accounts.detachAccount()
    }

    private suspend fun TestDevice.assertAliceLastViewedKept() {
        logIn("42")
        val stored = assertNotNull(lastViewed.load())
        assertTrue(assertNotNull(stored[GroupId(11L)]) >= 6L)
        assertEquals(7L, stored[GroupId(99L)])
    }

    @Test
    fun `a last viewed read before the account is known does not wipe the map of the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.seedAliceLastViewed()
            var failing = true
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON, currentUserFailing = { failing }))
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Error>(vm.state.value)
            // The drawer refresh reads the last-viewed map while no account is selected.
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            failing = false
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val group = assertIs<FeedState.Loaded>(vm.state.value).groups.first { it.id == GroupId(11L) }
            vm.selectGroup(group)
            awaitChildren(coroutineContext[Job]!!)

            device.assertAliceLastViewedKept()
        }

    @Test
    fun `a sign out while the account is selected does not carry the account into the next session`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.seedAliceLastViewed()
            var failing = false
            val gate = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            var announced = 0
            val vm = FeedViewModel(
                accountRepo(CURRENT_USER_JSON, currentUserFailing = { failing }), this, FakeGroupOrderStore(),
                device.lastViewed, device.lastDestination,
                onUserKnown = { user, _ ->
                    if (announced++ == 0) {
                        entered.complete(Unit)
                        gate.await()
                    }
                    device.logIn(user.accountKey)
                },
            )
            // The first load is inside the account select when the user signs out.
            vm.load()
            entered.await()
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            device.accounts.detachAccount()

            failing = true
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Error>(vm.state.value)
            vm.refreshDrawerUnread()
            awaitChildren(coroutineContext[Job]!!)

            failing = false
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val group = assertIs<FeedState.Loaded>(vm.state.value).groups.first { it.id == GroupId(11L) }
            vm.selectGroup(group)
            awaitChildren(coroutineContext[Job]!!)

            device.assertAliceLastViewedKept()
        }

    // ---- Saved drawer choices (issue #779) ----

    @Test
    fun `a new view model restores the saved drawer choices of the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val first = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            first.load()
            awaitChildren(coroutineContext[Job]!!)
            assertNull(first.drawerSortChoice.value)
            assertNull(first.drawerShowChoice.value)
            first.setDrawerSortChoice("name")
            first.setDrawerShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)
            device.accounts.detachAccount()

            val second = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            second.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("name", second.drawerSortChoice.value)
            assertEquals("unread", second.drawerShowChoice.value)
        }

    @Test
    fun `a drawer choice made before the account is known is kept for the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            vm.setDrawerSortChoice("activity")
            vm.setDrawerShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("activity", vm.drawerSortChoice.value)
            assertEquals("unread", vm.drawerShowChoice.value)
            assertEquals("activity", device.viewState.load("drawer", "sort"))
            assertEquals("unread", device.viewState.load("drawer", "show"))
        }

    @Test
    fun `a reset clears the drawer choices so the next account does not see them`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.setDrawerSortChoice("name")
            vm.setDrawerShowChoice("unread")

            vm.resetSession()

            assertNull(vm.drawerSortChoice.value)
            assertNull(vm.drawerShowChoice.value)
        }

    @Test
    fun `a drawer choice changes no list and never touches the group order`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val orderStore = FakeGroupOrderStore()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON), orderStore)
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<FeedState.Loaded>(vm.state.value).groups
            val savedBefore = orderStore.stored
            val savesBefore = orderStore.saveCount

            vm.setDrawerSortChoice("name")
            vm.setDrawerShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, assertIs<FeedState.Loaded>(vm.state.value).groups)
            assertEquals(savedBefore, orderStore.stored)
            assertEquals(savesBefore, orderStore.saveCount)
        }

    // ---- Saved Show choice (issue #779) ----

    @Test
    fun `a new view model restores the saved show choice of the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val first = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            first.load()
            awaitChildren(coroutineContext[Job]!!)
            assertNull(first.showChoice.value)
            first.setShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)
            device.accounts.detachAccount()

            val second = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            second.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("unread", second.showChoice.value)
        }

    @Test
    fun `an account switch loads that account's own show choice`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val alice = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            alice.load()
            awaitChildren(coroutineContext[Job]!!)
            alice.setShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)
            alice.resetSession()
            device.accounts.detachAccount()

            val bob = accountFeed(device, accountRepo(bobJson))
            bob.load()
            awaitChildren(coroutineContext[Job]!!)
            assertNull(bob.showChoice.value)
            bob.setShowChoice("all")
            awaitChildren(coroutineContext[Job]!!)
            bob.resetSession()
            device.accounts.detachAccount()

            val aliceAgain = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            aliceAgain.load()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("unread", aliceAgain.showChoice.value)
        }

    @Test
    fun `a reset clears the show choice so the next account does not see it`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            vm.setShowChoice("unread")

            vm.resetSession()

            assertNull(vm.showChoice.value)
        }

    @Test
    fun `a choice made before the account is known is kept for the account`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            // No account is selected yet, so the store drops this write.
            vm.setShowChoice("unread")
            awaitChildren(coroutineContext[Job]!!)

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("unread", vm.showChoice.value)
            assertEquals("unread", device.viewState.load("feed", "show"))
        }

    @Test
    fun `a reset before the save runs drops the show choice write`() = runTest {
        val device = TestDevice()
        val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON))
        vm.load()
        advanceUntilIdle()
        awaitChildren(coroutineContext[Job]!!)

        vm.setShowChoice("unread")
        vm.reset()
        advanceUntilIdle()
        awaitChildren(coroutineContext[Job]!!)

        assertNull(device.viewState.load("feed", "show"))
    }

    @Test
    fun `the saved show choice is read once per session`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            val vm = accountFeed(device, accountRepo(CURRENT_USER_JSON))
            vm.load()
            awaitChildren(coroutineContext[Job]!!)
            // Changed behind the view model's back: a second read would show it.
            device.viewState.save("feed", "show", "unread")

            vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.showChoice.value)
        }
}
