package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.events.EventDetailState
import com.myhobbyislearning.fibersocial.events.EventDetailViewModel
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.events.EventsViewModel
import com.myhobbyislearning.fibersocial.events.NewEventInput
import com.myhobbyislearning.fibersocial.events.NewEventState
import com.myhobbyislearning.fibersocial.events.NewEventViewModel
import com.myhobbyislearning.fibersocial.feed.CURRENT_USER_JSON
import com.myhobbyislearning.fibersocial.feed.FakeGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.FakeGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.FakeLastDestinationStore
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedState
import com.myhobbyislearning.fibersocial.feed.FeedViewModel
import com.myhobbyislearning.fibersocial.feed.GROUPS_JSON
import com.myhobbyislearning.fibersocial.feed.GroupSearchState
import com.myhobbyislearning.fibersocial.feed.GroupSearchViewModel
import com.myhobbyislearning.fibersocial.feed.MEMBERSHIPS_HTML
import com.myhobbyislearning.fibersocial.feed.NewTopicState
import com.myhobbyislearning.fibersocial.feed.NewTopicViewModel
import com.myhobbyislearning.fibersocial.feed.TopicDetailState
import com.myhobbyislearning.fibersocial.feed.TopicDetailViewModel
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.postsJson
import com.myhobbyislearning.fibersocial.feed.suspendableRoutingApiClient
import com.myhobbyislearning.fibersocial.feed.topicCreateResponseJson
import com.myhobbyislearning.fibersocial.feed.topicDetailJson
import com.myhobbyislearning.fibersocial.feedback.FeedbackState
import com.myhobbyislearning.fibersocial.feedback.FeedbackViewModel
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.NotificationStateStore
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectLink
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

/**
 * A request of the old account that ends after [SessionScoped.resetSession] must not change
 * the state of the view model and must not write to a store (issue #556, review round 1).
 * Each test starts a request that waits on a gate, resets, opens the gate, and checks.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SessionResetInFlightTest {

    private suspend fun awaitChildren(job: Job) {
        do {
            job.children.toList().forEach { it.join() }
        } while (job.children.any { it.isActive })
    }

    private class RecordingNotificationStore(var state: NotificationState? = NotificationState()) : NotificationStateStore {
        var saves = 0
        override suspend fun load() = state
        override suspend fun save(state: NotificationState) {
            saves++
            this.state = state
        }
    }

    @Test
    fun `a topic created after the reset does not reach the next account`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = NewTopicViewModel(
            suspendableRoutingApiClient { gate.await(); topicCreateResponseJson(id = 7001L) },
            this,
        )
        vm.create(ForumId(42L), "title", "body")
        assertIs<NewTopicState.Sending>(vm.state.value)

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<NewTopicState.Idle>(vm.state.value)
    }

    @Test
    fun `a failed topic after the reset does not reach the next account`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = NewTopicViewModel(suspendableRoutingApiClient { gate.await(); error("boom") }, this)
        vm.create(ForumId(42L), "title", "body")

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<NewTopicState.Idle>(vm.state.value)
    }

    @Test
    fun `a new send after the reset still works`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val vm = NewTopicViewModel(
            suspendableRoutingApiClient {
                if (calls++ == 0) gate.await()
                topicCreateResponseJson(id = 7002L)
            },
            this,
        )
        vm.create(ForumId(42L), "old", "body")
        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<NewTopicState.Idle>(vm.state.value)

        vm.create(ForumId(42L), "new", "body")
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(TopicId(7002L), assertIs<NewTopicState.Created>(vm.state.value).topic.id)
    }

    @Test
    fun `feedback sent after the reset does not reach the next account`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = FeedbackViewModel(
            suspendableRoutingApiClient { gate.await(); topicCreateResponseJson(id = 9L) },
            this,
        )
        vm.send("title", "description")
        assertIs<FeedbackState.Sending>(vm.state.value)

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<FeedbackState.Idle>(vm.state.value)
    }

    @Test
    fun `an event created after the reset is not written to the cleared notification state`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val client = suspendableRoutingApiClient { url ->
                val path = url.encodedPath
                when {
                    path.endsWith("/events/new") -> NEW_EVENT_FORM
                    else -> {
                        gate.await()
                        EVENT_CREATED
                    }
                }
            }
            val store = RecordingNotificationStore()
            val vm = NewEventViewModel(client, this, store, nowEpochMs = { 1L })
            vm.loadForm(GroupId(1L))
            awaitChildren(coroutineContext[Job]!!)
            vm.create(NewEventInput(GroupId(1L), "Test", true, 16L, "2026-07-20", "04:00 PM"))
            // The reset clears the notification state, as the resetter does.
            vm.resetSession()
            store.state = null

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<NewEventState.Loading>(vm.state.value)
            assertNull(store.state)
            assertEquals(0, store.saves)
        }

    @Test
    fun `a form that loads after the reset does not show to the next account`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = NewEventViewModel(suspendableRoutingApiClient { gate.await(); NEW_EVENT_FORM }, this)
        vm.loadForm(GroupId(1L))

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<NewEventState.Loading>(vm.state.value)
    }

    @Test
    fun `events that load after the reset are dropped`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = EventsViewModel(suspendableRoutingApiClient { gate.await(); "<html></html>" }, this)
        vm.load(listOf(Group(id = GroupId(1L), name = "G", permalink = "g", forumId = ForumId(2L))))

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<EventsState.Loading>(vm.state.value)
    }

    // ---- FeedViewModel ----

    private class FeedFixture(scope: CoroutineScope) {
        /** Set to hold the next requests for the groups; null lets them pass. */
        var gate: CompletableDeferred<Unit>? = null

        /** Set to hold the next requests for topics; null lets them pass. */
        var forumGate: CompletableDeferred<Unit>? = null
        val order = FakeGroupOrderStore()
        val lastViewed = FakeGroupLastViewedStore()
        val destination = FakeLastDestinationStore()
        val vm = FeedViewModel(
            FeedRepository(
                suspendableRoutingApiClient { url ->
                    val path = url.encodedPath
                    when {
                        path.contains("/current_user") -> CURRENT_USER_JSON
                        path.contains("memberships") -> {
                            gate?.await()
                            MEMBERSHIPS_HTML
                        }
                        path.contains("/groups/search") -> GROUPS_JSON
                        path.contains("/forums/") -> {
                            forumGate?.await()
                            """{"topics":[{"id":100,"title":"Topic 100"}],
                                "paginator":{"page":1,"page_count":3,"results":3}}"""
                        }
                        path.contains("/topics/") -> topicDetailJson(100L)
                        else -> "{}"
                    }
                },
                messagesEnabled = true,
            ),
            scope,
            order,
            lastViewed,
            lastDestinationStore = destination,
        )
    }

    @Test
    fun `a feed load that ends after the reset does not set the state or write the stores`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = FeedFixture(this)
            f.gate = CompletableDeferred()
            f.vm.load()

            f.vm.resetSession()
            f.gate!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loading>(f.vm.state.value)
            assertNull(f.order.stored)
            assertNull(f.lastViewed.stored)
        }

    @Test
    fun `a feed refresh that ends after the reset does not set the state or write the stores`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = FeedFixture(this)
            f.vm.load()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loaded>(f.vm.state.value)
            f.gate = CompletableDeferred()
            f.vm.refresh()

            f.vm.resetSession()
            // The stores are cleared by the resetter; the fakes have no clear, so check the writes.
            val ordersBefore = f.order.stored
            val viewedBefore = f.lastViewed.stored
            f.gate!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loading>(f.vm.state.value)
            assertEquals(ordersBefore, f.order.stored)
            assertEquals(viewedBefore, f.lastViewed.stored)
        }

    @Test
    fun `the feed of the next account loads after a reset with a request that ended late`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = FeedFixture(this)
            val oldGate = CompletableDeferred<Unit>()
            f.gate = oldGate
            f.vm.load()
            f.vm.resetSession()
            oldGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<FeedState.Loading>(f.vm.state.value)
            f.gate = null

            f.vm.load()
            awaitChildren(coroutineContext[Job]!!)

            assertIs<FeedState.Loaded>(f.vm.state.value)
        }

    private suspend fun FeedFixture.loaded(scope: CoroutineScope) {
        vm.load()
        awaitChildren(scope.coroutineContext[Job]!!)
        assertIs<FeedState.Loaded>(vm.state.value)
    }

    private suspend fun FeedFixture.resetWhileHeld(scope: CoroutineScope, start: () -> Unit) {
        val held = CompletableDeferred<Unit>()
        forumGate = held
        start()
        vm.resetSession()
        held.complete(Unit)
        awaitChildren(scope.coroutineContext[Job]!!)
        assertIs<FeedState.Loading>(vm.state.value)
    }

    @Test
    fun `a group page that arrives after the reset is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val f = FeedFixture(this)
        f.loaded(this)
        f.resetWhileHeld(this) { f.vm.selectGroup(Group(id = GroupId(11L), name = "Other", permalink = "other", forumId = ForumId(43L))) }
    }

    @Test
    fun `a My Posts page that arrives after the reset is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val f = FeedFixture(this)
        f.loaded(this)
        f.resetWhileHeld(this) { f.vm.selectMyPosts() }
    }

    @Test
    fun `a next page that arrives after the reset is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val f = FeedFixture(this)
        f.loaded(this)
        f.resetWhileHeld(this) { f.vm.loadMore() }
    }

    @Test
    fun `a failed request that ends after the reset does not change the state`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val events = EventsViewModel(suspendableRoutingApiClient { gate.await(); error("boom") }, this)
        events.load(listOf(Group(id = GroupId(1L), name = "G", permalink = "g", forumId = ForumId(2L))))
        val form = NewEventViewModel(suspendableRoutingApiClient { gate.await(); error("boom") }, this)
        form.loadForm(GroupId(1L))
        val feedback = FeedbackViewModel(suspendableRoutingApiClient { gate.await(); error("boom") }, this)
        feedback.send("title", "description")

        events.resetSession()
        form.resetSession()
        feedback.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<EventsState.Loading>(events.state.value)
        assertIs<NewEventState.Loading>(form.state.value)
        assertIs<FeedbackState.Idle>(feedback.state.value)
    }

    @Test
    fun `an expired session that is reported after the reset does not log out the next account`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val client = suspendableRoutingApiClient { gate.await(); throw SessionExpiredException("late") }
            val topic = NewTopicViewModel(client, this)
            val feedback = FeedbackViewModel(client, this)
            val events = EventsViewModel(client, this)
            val form = NewEventViewModel(client, this)
            topic.create(ForumId(1L), "t", "b")
            feedback.send("t", "d")
            events.load(listOf(Group(id = GroupId(1L), name = "G", permalink = "g", forumId = ForumId(2L))))
            form.loadForm(GroupId(1L))

            topic.resetSession()
            feedback.resetSession()
            events.resetSession()
            form.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            for (flow in listOf(topic.sessionExpired, feedback.sessionExpired, events.sessionExpired, form.sessionExpired)) {
                assertNull(withTimeoutOrNull(1) { flow.first() })
            }
        }

    @Test
    fun `states that load after the reset are not cached for the next account`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var hold = false
        val vm = NewEventViewModel(
            suspendableRoutingApiClient { url ->
                if (url.encodedPath.endsWith("/events/new")) {
                    NEW_EVENT_FORM
                } else {
                    if (hold) gate.await()
                    """{"states":[{"id":1,"name":"Ohio"}]}"""
                }
            },
            this,
        )
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        hold = true
        vm.loadStates(5L)

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(emptyList(), vm.states.value)
    }

    // ---- reset of the other view models ----

    @Test
    fun `resetSession returns a loaded topic to Loading and drops a load that is still running`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var hold = false
            val vm = TopicDetailViewModel(
                suspendableRoutingApiClient { if (hold) gate.await(); postsJson(1L, 2L) },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<TopicDetailState.Loaded>(vm.state.value)

            vm.resetSession()
            assertIs<TopicDetailState.Loading>(vm.state.value)

            hold = true
            vm.load(TopicId(43L))
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<TopicDetailState.Loading>(vm.state.value)
        }

    @Test
    fun `resetSession returns a loaded event to Loading and drops its attendees`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = EventDetailViewModel(
                suspendableRoutingApiClient { EVENT_PAGE },
                this,
            )
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<EventDetailState.Loaded>(vm.state.value)

            vm.resetSession()

            assertIs<EventDetailState.Loading>(vm.state.value)
            assertNull(vm.attendees.value)
        }

    @Test
    fun `resetSession lets the next account load the messages from the first page`() =
        runTest(UnconfinedTestDispatcher()) {
            val requestedPages = mutableListOf<String?>()
            val vm = MessagesViewModel(
                suspendableRoutingApiClient { url ->
                    requestedPages += url.parameters["page"]
                    """{"messages":[],"paginator":{"page":${url.parameters["page"] ?: "1"},"page_count":3,"results":0}}"""
                },
                this,
            )
            vm.load(Username("alice"))
            awaitChildren(coroutineContext[Job]!!)

            vm.resetSession()

            assertIs<MessagesState.Loading>(vm.state.value)
            requestedPages.clear()
            vm.load(Username("bob"))
            awaitChildren(coroutineContext[Job]!!)
            // Every folder starts at its first page again: no cursor of alice is left.
            assertEquals(true, requestedPages.isNotEmpty())
            assertEquals(true, requestedPages.all { it == null || it == "1" })
        }

    @Test
    fun `resetSession empties the group search`() = runTest(UnconfinedTestDispatcher()) {
        val vm = GroupSearchViewModel(
            FeedRepository(
                suspendableRoutingApiClient {
                    """{"groups":[{"id":1,"name":"Lace","permalink":"lace","forum_id":2}],"paginator":{"page":1,"page_count":1}}"""
                },
                messagesEnabled = true,
            ),
            this,
        )
        vm.onQueryChanged("lace")
        awaitChildren(coroutineContext[Job]!!)

        vm.resetSession()

        assertIs<GroupSearchState.Loading>(vm.state.value)
        assertEquals("", vm.query.value)
        assertEquals(emptySet(), vm.joinedPermalinks.value)
    }

    @Test
    fun `resetSession hides an open project page`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ProjectPageViewModel(
            suspendableRoutingApiClient { """{"project":{"id":7,"name":"Socks"}}""" },
            this,
        )
        vm.open(ProjectLink(Username("yarnie"), "socks"))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ProjectPageState.Loaded>(vm.state.value)

        vm.resetSession()

        assertIs<ProjectPageState.Hidden>(vm.state.value)
    }

    private companion object {
        const val NEW_EVENT_FORM = """
            <form id="new_event" action="https://www.ravelry.com/events" method="post">
            <input name="authenticity_token" type="hidden" value="TOK">
            <input id="event_creation_id" name="event[creation_id]" type="hidden" value="9">
            </form>
        """
        const val EVENT_CREATED = """
            <form id="edit_event_1" action="/events/my-event" method="post">
            <input name="_method" type="hidden" value="put" />
            <input name="authenticity_token" type="hidden" value="TOK2" />
            <input id="step" name="step" type="hidden" value="venue" />
            </form>
        """
        const val EVENT_PAGE = """
            <div class="page_title">Cozy Meetup</div>
            <div class="event__detail">
            <div class="event__type">Knitting/crochet group</div>
            <div class="event__dates">July  9, 2026 @ 6:00 PM</div>
            </div>
        """
    }
}
