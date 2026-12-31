package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.feed.RequestGate
import com.myhobbyislearning.fibersocial.feed.gatedApiClient
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.testing.RequestRecorder
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.errorApiClient
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import com.myhobbyislearning.fibersocial.feed.sessionExpiredApiClient
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private val MINIMAL_EVENT_PAGE = """
    <div class="page_title">Cozy Meetup</div>
    <div class="event__detail">
    <div class="event__type">Knitting/crochet group</div>
    <div class="event__dates">July  9, 2026 @ 6:00 PM</div>
    </div>
"""

private val EVENT_PAGE_WITH_TOKEN = """
    <meta content="test-csrf-token" id="authenticity-token" name="authenticity-token">
    <a id="attend_button"><span>save event</span></a>
""" + MINIMAL_EVENT_PAGE

private fun peoplePage(vararg usernames: String) = buildString {
    append("""<div class="event__user_cards">""")
    usernames.forEach { name ->
        append("""<div class="user_card"><div class="details"><a class="login" href="/people/$name">$name</a></div></div>""")
    }
    append("</div>")
}

/**
 * Client whose GETs serve an event page (or a people page for `…/people` paths) and
 * whose POSTs (attend/unattend) respond with [postStatus]; POST URLs are recorded in
 * [postedUrls].
 */
private fun rsvpApiClient(
    postedUrls: RequestRecorder<String>,
    postStatus: () -> HttpStatusCode = { HttpStatusCode.OK },
    pageHtml: () -> String = { EVENT_PAGE_WITH_TOKEN },
    peopleHtml: () -> String = { peoplePage("knitter_alpha") },
): RavelryApiClient {
    val engine = inlineMockEngine { request ->
        if (request.method == HttpMethod.Post) {
            postedUrls.add(request.url.toString())
            respond("R.popover.close();", postStatus(),
                headersOf("Content-Type", "text/javascript"))
        } else {
            val body = if (request.url.encodedPath.endsWith("/people")) peopleHtml() else pageHtml()
            respond(body, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, FakeFeedTokenStorage())
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EventDetailViewModelTest {
    @Test
    fun `initial state is Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(routingApiClient { MINIMAL_EVENT_PAGE }, this)
        assertIs<EventDetailState.Loading>(vm.state.value)
    }

    @Test
    fun `load transitions to Loaded with the parsed event`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(routingApiClient { MINIMAL_EVENT_PAGE }, this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<EventDetailState.Loaded>(vm.state.value)
        assertEquals("Cozy Meetup", state.detail.title)
        assertEquals("Knitting/crochet group", state.detail.eventType)
    }

    @Test
    fun `a page that is not an event surfaces an error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(routingApiClient { "<html><body>gone</body></html>" }, this)
        vm.load("deleted-event")
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<EventDetailState.Error>(vm.state.value)
        assertEquals("This event page no longer exists.", state.message)
    }

    @Test
    fun `load transitions to Error when scraping fails`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(errorApiClient(), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Error>(vm.state.value)
    }

    @Test
    fun `session expiry emits the signal and stays in Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(sessionExpiredApiClient(), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        // Loading, not Error: the app is about to navigate to login, so an error
        // flash would be misleading (matches FeedViewModel/TopicDetailViewModel).
        assertIs<EventDetailState.Loading>(vm.state.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `a load that fails with 401 after resetSession does not signal`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.endsWith("/people")) {
                respond(peoplePage(), HttpStatusCode.OK, headersOf("Content-Type", ContentType.Text.Html.toString()))
            } else {
                gate.await()
                respond("", HttpStatusCode.Unauthorized)
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = EventDetailViewModel(RavelryApiClient(client, FakeFeedTokenStorage()), this)
        vm.load("cozy-meetup")
        // The app's collector already reset the view model and left composition (logout),
        // so nothing is collecting when the 401 arrives; only a pending signal would show.
        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        testScheduler.runCurrent()

        assertNull(withTimeoutOrNull(50) { vm.sessionExpired.first() })
    }

    @Test
    fun `a cancelled load does not publish an Error state`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val engine = inlineMockEngine {
            gate.await()
            respond(MINIMAL_EVENT_PAGE, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val scope = kotlinx.coroutines.CoroutineScope(Job() + UnconfinedTestDispatcher(testScheduler))
        val vm = EventDetailViewModel(RavelryApiClient(client, FakeFeedTokenStorage()), scope)
        vm.load("cozy-meetup")
        scope.coroutineContext[Job]!!.cancel()
        scope.coroutineContext[Job]!!.join()
        assertIs<EventDetailState.Loading>(vm.state.value)
    }

    @Test
    fun `load resets to Loading before each fetch`() = runTest(UnconfinedTestDispatcher()) {
        var respondEmpty = false
        val vm = EventDetailViewModel(
            routingApiClient { if (respondEmpty) "<html></html>" else MINIMAL_EVENT_PAGE },
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Loaded>(vm.state.value)

        respondEmpty = true
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Error>(vm.state.value)
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EventDetailViewModelToggleAttendanceTest {
    @Test
    fun `toggling posts to attend then unattend and flips state`() = runTest(UnconfinedTestDispatcher()) {
        val posted = requestRecorder<String>()
        val vm = EventDetailViewModel(rsvpApiClient(posted), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(true, assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(false, assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending)

        assertEquals(
            listOf(
                "https://www.ravelry.com/events/cozy-meetup/attend?attending=1",
                "https://www.ravelry.com/events/cozy-meetup/unattend",
            ),
            posted,
        )
    }

    @Test
    fun `an accepted toggle emits an attendance change with the new state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(rsvpApiClient(requestRecorder()), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(AttendanceChange("cozy-meetup", attending = true), vm.attendanceChanged.first())

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(AttendanceChange("cozy-meetup", attending = false), vm.attendanceChanged.first())
    }

    @Test
    fun `a rejected toggle emits no attendance change`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), postStatus = { HttpStatusCode.Forbidden }),
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(null, withTimeoutOrNull(1_000) { vm.attendanceChanged.first() })
    }

    @Test
    fun `a rejected toggle reverts the optimistic flip`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), postStatus = { HttpStatusCode.Forbidden }),
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(false, assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending)
    }

    @Test
    fun `a rejected toggle does not clobber a newer load`() = runTest(UnconfinedTestDispatcher()) {
        // Park the attend POST until released, so its rejection arrives only after the
        // user has navigated to a different event.
        val releasePost = CompletableDeferred<Unit>()
        var pageTitle = "Cozy Meetup"
        val engine = inlineMockEngine { request ->
            if (request.method == HttpMethod.Post) {
                releasePost.await()
                respond("nope", HttpStatusCode.Forbidden, headersOf("Content-Type", "text/html"))
            } else {
                respond(EVENT_PAGE_WITH_TOKEN.replace("Cozy Meetup", pageTitle),
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        }
        val client = RavelryApiClient(
            HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            },
            FakeFeedTokenStorage(),
        )
        val vm = EventDetailViewModel(client, this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()

        pageTitle = "Other Event"
        vm.load("other-event")
        releasePost.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals("Other Event", assertIs<EventDetailState.Loaded>(vm.state.value).detail.title)
    }

    @Test
    fun `session expiry during toggle reverts and emits the signal`() = runTest(UnconfinedTestDispatcher()) {
        // Load with a working client, then swap behavior by loading state manually is not
        // possible — instead drive the whole flow against a client that throws on POST.
        val vm = EventDetailViewModel(sessionExpiredThenPageApiClient(), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Loaded>(vm.state.value)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(false, assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `a toggle that fails with 401 after resetSession does not signal`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val posts = RequestCounter()
        val engine = inlineMockEngine { request ->
            if (request.method == HttpMethod.Post) {
                posts.increment()
                gate.await()
                throw SessionExpiredException("Token expired")
            }
            respond(EVENT_PAGE_WITH_TOKEN, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = EventDetailViewModel(RavelryApiClient(client, FakeFeedTokenStorage()), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Loaded>(vm.state.value)
        vm.toggleAttendance()

        // The user logs out while the RSVP is in flight; the old account's 401 then arrives.
        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        testScheduler.runCurrent()

        // Positive control: the RSVP POST was reached, so the silence below is the guard.
        assertEquals(1, posts.count)
        assertNull(withTimeoutOrNull(50) { vm.sessionExpired.first() })
    }

    @Test
    fun `toggle without a csrf token does not post`() = runTest(UnconfinedTestDispatcher()) {
        // MINIMAL_EVENT_PAGE has no authenticity-token meta.
        val vm = EventDetailViewModel(routingApiClient { MINIMAL_EVENT_PAGE }, this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(false, assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending)
    }

    @Test
    fun `a successful toggle invokes onAttendanceChanged`() = runTest(UnconfinedTestDispatcher()) {
        var changes = 0
        val vm = EventDetailViewModel(rsvpApiClient(requestRecorder()), this, onAttendanceChanged = { changes++ })
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, changes)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(2, changes)
    }

    @Test
    fun `a rejected toggle does not invoke onAttendanceChanged`() = runTest(UnconfinedTestDispatcher()) {
        var changes = 0
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), postStatus = { HttpStatusCode.Forbidden }),
            this,
            onAttendanceChanged = { changes++ },
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(0, changes)
    }

    @Test
    fun `a toggle without a csrf token does not invoke onAttendanceChanged`() = runTest(UnconfinedTestDispatcher()) {
        var changes = 0
        val vm = EventDetailViewModel(
            routingApiClient { MINIMAL_EVENT_PAGE },
            this,
            onAttendanceChanged = { changes++ },
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(0, changes)
    }

    @Test
    fun `toggle before anything is loaded is a no-op`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(rsvpApiClient(requestRecorder()), this)
        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Loading>(vm.state.value)
    }

    @Test
    fun `load also fetches the attendee list`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(rsvpApiClient(requestRecorder()), this)
        assertEquals(null, vm.attendees.value)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(listOf(Username("knitter_alpha")), vm.attendees.value?.map { it.username })
    }

    @Test
    fun `a successful toggle refreshes the attendee list`() = runTest(UnconfinedTestDispatcher()) {
        var people = peoplePage("knitter_alpha")
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), peopleHtml = { people }),
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, vm.attendees.value?.size)

        people = peoplePage("knitter_alpha", "knitter_beta")
        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(listOf(Username("knitter_alpha"), Username("knitter_beta")), vm.attendees.value?.map { it.username })
    }

    @Test
    fun `a failed refresh keeps the last good attendee list`() = runTest(UnconfinedTestDispatcher()) {
        var failPeople = false
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), peopleHtml = {
                if (failPeople) error("transient network error") else peoplePage("knitter_alpha")
            }),
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, vm.attendees.value?.size)

        failPeople = true
        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        // The RSVP succeeded but the follow-up scrape failed: the populated list
        // must survive rather than the whole "Going" section vanishing.
        assertEquals(listOf(Username("knitter_alpha")), vm.attendees.value?.map { it.username })
    }

    @Test
    fun `a failed refresh via reload of the same event keeps the last good attendee list`() = runTest(UnconfinedTestDispatcher()) {
        // Regression: load() used to null out attendees unconditionally before the
        // refresh even started, so refreshAttendees()'s own "keep the last good list"
        // fallback always read null and degraded to empty — exactly what pull-to-refresh
        // triggers (a second load() of the same event), silently emptying the list.
        var failPeople = false
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), peopleHtml = {
                if (failPeople) error("transient network error") else peoplePage("knitter_alpha")
            }),
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, vm.attendees.value?.size)

        failPeople = true
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(listOf(Username("knitter_alpha")), vm.attendees.value?.map { it.username })
    }

    @Test
    fun `loading a different event does not carry over the previous event's attendee list on failure`() = runTest(UnconfinedTestDispatcher()) {
        var currentEvent = "cozy-meetup"
        val vm = EventDetailViewModel(
            rsvpApiClient(requestRecorder(), peopleHtml = {
                if (currentEvent == "cozy-meetup") peoplePage("knitter_alpha") else error("transient network error")
            }),
            this,
        )
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, vm.attendees.value?.size)

        currentEvent = "other-event"
        vm.load("other-event")
        awaitChildren(coroutineContext[Job]!!)
        // The new event's own attendee fetch failed — this must not resolve to
        // "cozy-meetup"'s people just because that's what _attendees.value held before.
        assertTrue(vm.attendees.value.isNullOrEmpty())
    }

    @Test
    fun `a slow detail fetch for an earlier event does not overwrite a newer one`() = runTest(UnconfinedTestDispatcher()) {
        // VM-B2: open A, then B before A's page arrives. A's late result must not replace B.
        val releaseA = CompletableDeferred<Unit>()
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.endsWith("/people") -> peoplePage("knitter_alpha")
                path.contains("slow-event") -> {
                    releaseA.await()
                    EVENT_PAGE_WITH_TOKEN.replace("Cozy Meetup", "Slow Event")
                }
                else -> EVENT_PAGE_WITH_TOKEN.replace("Cozy Meetup", "Fast Event")
            }
            respond(body, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Text.Html.toString()))
        }
        val client = RavelryApiClient(
            HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            },
            FakeFeedTokenStorage(),
        )
        val vm = EventDetailViewModel(client, this)
        vm.load("slow-event")
        vm.load("fast-event")
        awaitChildren(coroutineContext[Job]!!.children.first())
        releaseA.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("Fast Event", assertIs<EventDetailState.Loaded>(vm.state.value).detail.title)
    }

    @Test
    fun `a stale attendee fetch does not overwrite a newer one`() = runTest(UnconfinedTestDispatcher()) {
        // Park the load-time people fetch (a pre-toggle snapshot) until released,
        // so it resolves only after the post-toggle refresh. firstFetchStarted
        // guarantees the parked request really is the load-time one: the test
        // waits for it to reach the engine before toggling.
        val firstFetchStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val peopleCalls = RequestCounter()
        val engine = inlineMockEngine { request ->
            if (request.method == HttpMethod.Post) {
                respond("R.popover.close();", HttpStatusCode.OK,
                    headersOf("Content-Type", "text/javascript"))
            } else if (request.url.encodedPath.endsWith("/people")) {
                if (peopleCalls.increment() == 1) {
                    firstFetchStarted.complete(Unit)
                    releaseFirst.await()
                    respond(peoplePage("knitter_alpha"), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Text.Html.toString()))
                } else {
                    respond(peoplePage("knitter_alpha", "knitter_beta"), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Text.Html.toString()))
                }
            } else {
                respond(EVENT_PAGE_WITH_TOKEN, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
        }
        val client = RavelryApiClient(
            HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            },
            FakeFeedTokenStorage(),
        )
        val vm = EventDetailViewModel(client, this)
        vm.load("cozy-meetup")
        firstFetchStarted.await()
        // The event page loads independently of the parked people fetch; toggling
        // is a no-op until the state is Loaded.
        vm.state.first { it is EventDetailState.Loaded }

        vm.toggleAttendance()
        // Wait for the post-toggle refresh to publish, THEN release the stale
        // fetch — the guard is now the only thing preventing the overwrite.
        vm.attendees.first { it?.size == 2 }
        releaseFirst.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        // The post-toggle refresh (fetch #2) is newer; the parked load-time fetch
        // (#1) resolving late must not revert the list to the pre-toggle snapshot.
        assertEquals(listOf(Username("knitter_alpha"), Username("knitter_beta")), vm.attendees.value?.map { it.username })
    }

    @Test
    fun `session expiry emits the signal once rather than once per parallel fetch`() = runTest(UnconfinedTestDispatcher()) {
        // load() fires two parallel scrapes (event page + people page); if both
        // emitted, the second buffered Unit would instantly log out the next session.
        val vm = EventDetailViewModel(sessionExpiredApiClient(), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
        assertEquals(null, withTimeoutOrNull(1_000) { vm.sessionExpired.first() })
    }

    @Test
    fun `a failed attendee scrape degrades to an empty list`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventDetailViewModel(errorApiClient(), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(emptyList(), vm.attendees.value)
    }

    @Test
    fun `toggle in an error state is a no-op`() = runTest(UnconfinedTestDispatcher()) {
        val posted = requestRecorder<String>()
        val vm = EventDetailViewModel(rsvpApiClient(posted, pageHtml = { "<html>gone</html>" }), this)
        vm.load("deleted-event")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Error>(vm.state.value)

        vm.toggleAttendance()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventDetailState.Error>(vm.state.value)
        assertTrue(posted.isEmpty())
    }

    @Test
    fun `a failed load shows the friendly text and not the raw message`() = runTest(UnconfinedTestDispatcher()) {
        val engine = inlineMockEngine { throw RuntimeException("raw failure detail") }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = EventDetailViewModel(RavelryApiClient(client, FakeFeedTokenStorage()), this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("Couldn't load this event. Check your connection and try again.", assertIs<EventDetailState.Error>(vm.state.value).message)
    }
}

/** Serves the tokened event page on GET but throws [SessionExpiredException] on POST. */
private fun sessionExpiredThenPageApiClient(): RavelryApiClient {
    val engine = inlineMockEngine { request ->
        if (request.method == HttpMethod.Post) {
            throw SessionExpiredException("Token expired")
        }
        respond(EVENT_PAGE_WITH_TOKEN, HttpStatusCode.OK,
            headersOf("Content-Type", ContentType.Text.Html.toString()))
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, FakeFeedTokenStorage())
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EventDetailViewModelRefreshTest {
    private fun vmWith(gate: RequestGate, scope: kotlinx.coroutines.CoroutineScope) = EventDetailViewModel(
        gatedApiClient(gate, ContentType.Text.Html) { path ->
            if (path.endsWith("/people")) peoplePage("knitter_alpha") else EVENT_PAGE_WITH_TOKEN
        },
        scope,
    )

    @Test
    fun `a refresh keeps the loaded event and its attendees with refreshing set until the new result lands`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<EventDetailState.Loaded>(vm.state.value)
            assertEquals(false, before.refreshing)

            gate.hold = CompletableDeferred()
            vm.load("cozy-meetup", refresh = true)
            val during = assertIs<EventDetailState.Loaded>(vm.state.value)
            assertTrue(during.refreshing)
            assertEquals(before.detail, during.detail)
            assertEquals(listOf(Username("knitter_alpha")), vm.attendees.value?.map { it.username })

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<EventDetailState.Loaded>(vm.state.value)
            assertEquals(false, after.refreshing)
            assertEquals(before.detail, after.detail)
        }

    @Test
    fun `a load that is not a refresh drops the loaded event for Loading`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)

            gate.hold = CompletableDeferred()
            vm.load("cozy-meetup")
            assertIs<EventDetailState.Loading>(vm.state.value)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a refresh that names a different event shows Loading and not the old event`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)

            gate.hold = CompletableDeferred()
            vm.load("other-meetup", refresh = true)
            assertIs<EventDetailState.Loading>(vm.state.value)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a failed refresh shows the error and a retry puts the stale event back under the spinner`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<EventDetailState.Loaded>(vm.state.value)

            gate.failing = true
            vm.load("cozy-meetup", refresh = true)
            awaitChildren(coroutineContext[Job]!!)
            val error = assertIs<EventDetailState.Error>(vm.state.value)
            assertEquals(loaded.detail, error.stale?.detail)
            assertEquals(false, error.stale?.refreshing)

            gate.failing = false
            gate.hold = CompletableDeferred()
            vm.load("cozy-meetup", refresh = true)
            val retrying = assertIs<EventDetailState.Loaded>(vm.state.value)
            assertTrue(retrying.refreshing)
            assertEquals(loaded.detail, retrying.detail)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(false, assertIs<EventDetailState.Loaded>(vm.state.value).refreshing)
        }

    @Test
    fun `an error from a load that is not a refresh keeps no stale event`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)
            gate.failing = true
            vm.load("cozy-meetup")
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(null, assertIs<EventDetailState.Error>(vm.state.value).stale)
        }

    @Test
    fun `an RSVP tap while a refresh is in flight does nothing`() = runTest(UnconfinedTestDispatcher()) {
        val gate = RequestGate()
        val vm = vmWith(gate, this)
        vm.load("cozy-meetup")
        awaitChildren(coroutineContext[Job]!!)
        val before = assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending

        gate.hold = CompletableDeferred()
        vm.load("cozy-meetup", refresh = true)
        vm.toggleAttendance()
        val during = assertIs<EventDetailState.Loaded>(vm.state.value)
        assertTrue(during.refreshing)
        assertEquals(before, during.detail.attending)

        gate.hold!!.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(before, assertIs<EventDetailState.Loaded>(vm.state.value).detail.attending)
    }
}
