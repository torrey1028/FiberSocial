package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.notifications.NotificationStateStore
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json

private class InMemoryNotificationStateStore(var state: NotificationState? = null) : NotificationStateStore {
    override suspend fun load(): NotificationState? = state
    override suspend fun save(state: NotificationState) { this.state = state }
}

/**
 * Records each emission of [NewEventViewModel.sessionExpired] one by one (the signal itself
 * is conflated, so a single `first()` cannot tell one signal from two). Run it on a test
 * dispatcher: [settledCount] runs the pending tasks, so no real-clock wait is needed.
 */
private class SignalRecorder(scope: CoroutineScope, flow: Flow<Unit>) {
    private val received = Channel<Unit>(Channel.UNLIMITED)

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { received.trySend(Unit) } }
    }

    /** Runs the pending tasks of [scheduler], then returns how many signals arrived. */
    suspend fun settledCount(scheduler: TestCoroutineScheduler): Int {
        // An unconfined resume that began inside the test body is queued until the body suspends.
        yield()
        scheduler.runCurrent()
        var n = 0
        while (received.tryReceive().isSuccess) n++
        return n
    }
}

/** Minimal parseable new-event form page (see NewEventFormParser). */
private val FORM_HTML = """
    <form id="new_event" action="https://www.ravelry.com/events" method="post">
    <input name="authenticity_token" type="hidden" value="TOK">
    <input id="event_creation_id" name="event[creation_id]" type="hidden" value="9">
    </form>
"""

/** A successful creation response: the venue-step edit form for the new permalink. */
private val CREATE_SUCCESS_HTML = """
    <form id="edit_event_1" action="/events/my-event" method="post">
    <input name="_method" type="hidden" value="put" />
    <input name="authenticity_token" type="hidden" value="TOK2" />
    <input id="step" name="step" type="hidden" value="venue" />
    </form>
"""

private val VENUE_REJECTED_HTML =
    """<ul class="brief_error_messages"><li>State can't be blank</li></ul>"""

private fun onlineInput() = NewEventInput(
    groupId = GroupId(1L),
    name = "Test",
    online = true,
    categoryId = 16L,
    startDate = "2026-07-20",
    startTime = "04:00 PM",
)

private fun inPersonInput() = NewEventInput(
    groupId = GroupId(1L),
    name = "Test",
    online = false,
    categoryId = 16L,
    startDate = "2026-07-20",
    startTime = "04:00 PM",
    countryId = 229L,
    city = "Redmond",
    venueName = "Venue",
    address = "1 Main St",
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NewEventViewModelTest {
    @Test
    fun `created event is pre-seeded into the notification sync's known events`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            if (path.endsWith("/events/new")) FORM_HTML else CREATE_SUCCESS_HTML
        }
        val store = InMemoryNotificationStateStore(NotificationState())
        val vm = NewEventViewModel(client, this, store, nowEpochMs = { 1234L })

        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(onlineInput())
        awaitChildren(coroutineContext[Job]!!)

        assertEquals("my-event", assertIs<NewEventState.Created>(vm.state.value).permalink)
        assertEquals(mapOf("my-event" to 1234L), assertNotNull(store.state).knownEvents)
    }

    @Test
    fun `event whose venue step was rejected is still created and warned about and pre-seeded`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            when {
                path.endsWith("/events/new") -> FORM_HTML
                path.endsWith("/events") -> CREATE_SUCCESS_HTML
                else -> VENUE_REJECTED_HTML // the venue PUT to /events/my-event
            }
        }
        val store = InMemoryNotificationStateStore(NotificationState())
        val vm = NewEventViewModel(client, this, store, nowEpochMs = { 1234L })

        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(inPersonInput())
        awaitChildren(coroutineContext[Job]!!)

        val created = assertIs<NewEventState.Created>(vm.state.value)
        assertEquals("my-event", created.permalink)
        assertNotNull(created.venueWarning)
        assertEquals(mapOf("my-event" to 1234L), assertNotNull(store.state).knownEvents)
    }

    @Test
    fun `loadStates fetches per country and serves repeat picks from the cache`() = runTest(UnconfinedTestDispatcher()) {
        val statesFetches = RequestCounter()
        val client = routingApiClient { path ->
            when {
                path.endsWith("/events/new") -> FORM_HTML
                path.endsWith("/locations/states") -> {
                    statesFetches.increment()
                    """Element.update("state_options", "<option value=\"3651\">Washington</option>");"""
                }
                else -> CREATE_SUCCESS_HTML
            }
        }
        val vm = NewEventViewModel(client, this)

        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(listOf(EventState(3651L, "Washington")), vm.states.value)

        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, statesFetches.count)
        assertEquals(listOf(EventState(3651L, "Washington")), vm.states.value)
    }

    @Test
    fun `loadStates failure degrades to an empty list`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            when {
                path.endsWith("/events/new") -> FORM_HTML
                path.endsWith("/locations/states") -> throw RuntimeException("network unreachable")
                else -> CREATE_SUCCESS_HTML
            }
        }
        val vm = NewEventViewModel(client, this)

        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(emptyList(), vm.states.value)
    }

    @Test
    fun `loadStates before the form context is loaded is a no-op`() = runTest(UnconfinedTestDispatcher()) {
        // The states endpoint needs the form's CSRF token, so there is nothing to send yet.
        val vm = NewEventViewModel(routingApiClient { FORM_HTML }, this)
        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(emptyList(), vm.states.value)
        assertIs<NewEventState.Loading>(vm.state.value)
    }

    @Test
    fun `reset returns the composer to Loading and clears loaded states`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            when {
                path.endsWith("/events/new") -> FORM_HTML
                path.endsWith("/locations/states") ->
                    """Element.update("s", "<option value=\"3651\">Washington</option>");"""
                else -> CREATE_SUCCESS_HTML
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)

        vm.reset()

        assertIs<NewEventState.Loading>(vm.state.value)
        assertEquals(emptyList(), vm.states.value)
    }

    @Test
    fun `loadForm failure lands in LoadError`() = runTest(UnconfinedTestDispatcher()) {
        val vm = NewEventViewModel(routingApiClient { "<html><body>not the form</body></html>" }, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<NewEventState.LoadError>(vm.state.value)
    }

    @Test
    fun `rejected creation surfaces the validation message and stays on the form`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            if (path.endsWith("/events/new")) {
                FORM_HTML
            } else {
                """<ul class="brief_error_messages"><li>City is required</li></ul>"""
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(onlineInput())
        awaitChildren(coroutineContext[Job]!!)

        val ready = assertIs<NewEventState.Ready>(vm.state.value)
        assertEquals("City is required", ready.error)
        assertEquals(false, ready.sending)
    }

    @Test
    fun `creation succeeds without a notification store configured`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            if (path.endsWith("/events/new")) FORM_HTML else CREATE_SUCCESS_HTML
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(onlineInput())
        awaitChildren(coroutineContext[Job]!!)
        assertIs<NewEventState.Created>(vm.state.value)
    }

    @Test
    fun `a failing notification store never blocks the creation`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            if (path.endsWith("/events/new")) FORM_HTML else CREATE_SUCCESS_HTML
        }
        val store = object : NotificationStateStore {
            override suspend fun load(): NotificationState = NotificationState()
            override suspend fun save(state: NotificationState) = throw RuntimeException("disk full")
        }
        val vm = NewEventViewModel(client, this, store)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(onlineInput())
        awaitChildren(coroutineContext[Job]!!)
        assertIs<NewEventState.Created>(vm.state.value)
    }

    @Test
    fun `pre-seeding is skipped before the first-ever sync`() = runTest(UnconfinedTestDispatcher()) {
        // A null stored state means no sync has ever completed; that first sync treats
        // everything as known, and fabricating a state here would masquerade as one.
        val client = routingApiClient { path ->
            if (path.endsWith("/events/new")) FORM_HTML else CREATE_SUCCESS_HTML
        }
        val store = InMemoryNotificationStateStore(state = null)
        val vm = NewEventViewModel(client, this, store, nowEpochMs = { 1234L })

        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(onlineInput())
        awaitChildren(coroutineContext[Job]!!)

        assertIs<NewEventState.Created>(vm.state.value)
        assertNull(store.state)
    }

    /** Client whose routes are keyed by method and path, never by arrival order. */
    private fun methodRoutedClient(
        counts: MutableMap<String, Int>,
        route: MockRequestHandleScope.(method: HttpMethod, path: String) -> HttpResponseData?,
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val key = "${request.method.value} ${request.url.encodedPath}"
            counts[key] = (counts[key] ?: 0) + 1
            route(request.method, request.url.encodedPath) ?: respondError(HttpStatusCode.NotFound)
        }
        val http = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            followRedirects = false
        }
        return RavelryApiClient(http, FakeFeedTokenStorage())
    }

    private fun venueExpiryClient(counts: MutableMap<String, Int>) = methodRoutedClient(counts) { method, path ->
        when {
            method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
            method == HttpMethod.Post && path == "/events" -> respond(CREATE_SUCCESS_HTML, HttpStatusCode.OK)
            method == HttpMethod.Post && path == "/events/my-event" -> respond("", HttpStatusCode.Unauthorized)
            else -> null
        }
    }

    @Test
    fun `a 403 at the venue step lands on Created with a warning and no duplicate event`() =
        runTest(UnconfinedTestDispatcher()) {
            val counts = mutableMapOf<String, Int>()
            val client = methodRoutedClient(counts) { method, path ->
                when {
                    method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
                    method == HttpMethod.Post && path == "/events" -> respond(CREATE_SUCCESS_HTML, HttpStatusCode.OK)
                    method == HttpMethod.Post && path == "/events/my-event" -> respond("", HttpStatusCode.Forbidden)
                    else -> null
                }
            }
            val vm = NewEventViewModel(client, this)

            vm.loadForm(GroupId(1L))
            awaitChildren(coroutineContext[Job]!!)
            vm.create(inPersonInput())
            awaitChildren(coroutineContext[Job]!!)

            val created = assertIs<NewEventState.Created>(vm.state.value)
            assertEquals("my-event", created.permalink)
            assertNotNull(created.venueWarning)
            assertFalse(created.reloginRequired)
            vm.create(inPersonInput())
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, counts["POST /events"])
            assertEquals(1, counts["POST /events/my-event"])
        }

    @Test
    fun `session expiry at the venue step lands on Created with a held back relogin`() =
        runTest(UnconfinedTestDispatcher()) {
            val counts = mutableMapOf<String, Int>()
            val store = InMemoryNotificationStateStore(NotificationState())
            val vm = NewEventViewModel(venueExpiryClient(counts), this, store, nowEpochMs = { 1234L })
            val signals = SignalRecorder(backgroundScope, vm.sessionExpired)

            vm.loadForm(GroupId(1L))
            awaitChildren(coroutineContext[Job]!!)
            vm.create(inPersonInput())
            awaitChildren(coroutineContext[Job]!!)

            val created = assertIs<NewEventState.Created>(vm.state.value)
            assertEquals("my-event", created.permalink)
            assertNotNull(created.venueWarning)
            assertTrue(created.reloginRequired)
            // The warning is on screen: nothing may reset the view model yet.
            assertEquals(0, signals.settledCount(testScheduler))
            assertEquals(mapOf("my-event" to 1234L), assertNotNull(store.state).knownEvents)
            // The composer left the form, so a second create is a no-op: no duplicate event.
            vm.create(inPersonInput())
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, counts["POST /events"])
            assertEquals(1, counts["POST /events/my-event"])
            assertEquals(0, signals.settledCount(testScheduler))
        }

    @Test
    fun `acknowledging the created event signals relogin exactly once`() = runTest(UnconfinedTestDispatcher()) {
        val vm = NewEventViewModel(venueExpiryClient(mutableMapOf()), this)
        val signals = SignalRecorder(backgroundScope, vm.sessionExpired)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(inPersonInput())
        awaitChildren(coroutineContext[Job]!!)

        assertTrue(assertIs<NewEventState.Created>(vm.state.value).reloginRequired)
        // Only the call that sent the signal returns true: the route skips its requests then.
        assertTrue(vm.acknowledgeCreated())
        assertEquals(false, vm.acknowledgeCreated())
        assertEquals(false, assertIs<NewEventState.Created>(vm.state.value).reloginRequired)

        assertEquals(1, signals.settledCount(testScheduler))
    }

    @Test
    fun `acknowledging a created event without a session expiry does not signal`() = runTest(UnconfinedTestDispatcher()) {
        val client = methodRoutedClient(mutableMapOf()) { method, path ->
            when {
                method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path == "/events" -> respond(CREATE_SUCCESS_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path == "/events/my-event" ->
                    respond(VENUE_REJECTED_HTML, HttpStatusCode.OK)
                else -> null
            }
        }
        val vm = NewEventViewModel(client, this)
        val signals = SignalRecorder(backgroundScope, vm.sessionExpired)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(inPersonInput())
        awaitChildren(coroutineContext[Job]!!)
        assertIs<NewEventState.Created>(vm.state.value)

        assertEquals(false, vm.acknowledgeCreated())
        assertEquals(0, signals.settledCount(testScheduler))
    }

    @Test
    fun `the warning survives the real signal and reset path until it is acknowledged`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = NewEventViewModel(venueExpiryClient(mutableMapOf()), this)
            // Same wiring as the app: SessionEnd runs resetSession on each session-scoped view model.
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { vm.sessionExpired.collect { vm.resetSession() } }
            vm.loadForm(GroupId(1L))
            awaitChildren(coroutineContext[Job]!!)
            vm.create(inPersonInput())
            awaitChildren(coroutineContext[Job]!!)

            val created = assertIs<NewEventState.Created>(vm.state.value)
            assertNotNull(created.venueWarning)

            vm.acknowledgeCreated()
            yield()
            testScheduler.runCurrent()
            // The signal reached the reset: the form state is gone only now.
            assertEquals(NewEventState.Loading, vm.state.value)
        }

    @Test
    fun `a login redirect at the venue step is handled like a 401`() = runTest(UnconfinedTestDispatcher()) {
        val client = methodRoutedClient(mutableMapOf()) { method, path ->
            when {
                method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path == "/events" -> respond(CREATE_SUCCESS_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path == "/events/my-event" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/login"))
                else -> null
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(inPersonInput())
        awaitChildren(coroutineContext[Job]!!)

        val created = assertIs<NewEventState.Created>(vm.state.value)
        assertNotNull(created.venueWarning)
        assertTrue(created.reloginRequired)
    }

    @Test
    fun `session expiry on the creation POST itself stays on the form and signals`() = runTest(UnconfinedTestDispatcher()) {
        val client = methodRoutedClient(mutableMapOf()) { method, path ->
            when {
                method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path == "/events" -> respond("", HttpStatusCode.Unauthorized)
                else -> null
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(inPersonInput())
        awaitChildren(coroutineContext[Job]!!)

        assertIs<NewEventState.Ready>(vm.state.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `loadStates session expiry signals re-login and shows an empty list`() = runTest(UnconfinedTestDispatcher()) {
        val client = methodRoutedClient(mutableMapOf()) { method, path ->
            when {
                method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path.endsWith("/locations/states") ->
                    respond("", HttpStatusCode.Unauthorized)
                else -> null
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(Unit, vm.sessionExpired.awaitSignal())
        assertEquals(emptyList(), vm.states.value)
    }

    @Test
    fun `loadStates ordinary failure shows an empty list without signalling`() = runTest(UnconfinedTestDispatcher()) {
        val client = methodRoutedClient(mutableMapOf()) { method, path ->
            when {
                method == HttpMethod.Get && path.endsWith("/events/new") -> respond(FORM_HTML, HttpStatusCode.OK)
                method == HttpMethod.Post && path.endsWith("/locations/states") ->
                    respond("", HttpStatusCode.InternalServerError)
                else -> null
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadStates(229L)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(emptyList(), vm.states.value)
        assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
    }
}
