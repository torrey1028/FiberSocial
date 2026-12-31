package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RequestGate
import com.myhobbyislearning.fibersocial.feed.gatedApiClient
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.http.ContentType
import kotlinx.coroutines.CompletableDeferred
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.errorApiClient
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.nullMessageApiClient
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import com.myhobbyislearning.fibersocial.feed.sessionExpiredApiClient
import com.myhobbyislearning.fibersocial.testing.awaitArrival
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime

private fun group(permalink: String, name: String = permalink) =
    Group(id = GroupId(permalink.hashCode().toLong()), name = name, permalink = permalink, forumId = ForumId(1L))

private fun eventBox(vararg events: Triple<String, String, String>) = buildString {
    append("""<div id="upcoming_events"><div id="events">""")
    events.forEach { (slug, title, whenText) ->
        append(
            """<div class="event">
               <div class="what"><a href="https://www.ravelry.com/events/$slug">$title</a></div>
               <div class="when">$whenText</div>
               <div class="who"><a href="https://www.ravelry.com/events/$slug/people">1 person</a></div>
               </div>"""
        )
    }
    append("</div></div>")
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EventsViewModelTest {

    @Test
    fun `known chat ids come from a loaded state and from the stale load of a failed refresh`() {
        val ids = mapOf(group("knitters").id to 25058L)
        val loaded = EventsState.Loaded(events = emptyList(), chatIds = ids)
        assertEquals(ids, loaded.knownChatIds)
        assertEquals(ids, EventsState.Error("x", stale = loaded).knownChatIds)
        assertEquals(emptyMap(), EventsState.Error("x").knownChatIds)
        assertEquals(emptyMap(), EventsState.Loading.knownChatIds)
    }
    @Test
    fun `initial state is Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(routingApiClient { eventBox() }, this)
        assertIs<EventsState.Loading>(vm.state.value)
    }

    @Test
    fun `a group whose page shows a chat box gets its chat id`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            if (path.contains("knitters")) {
                eventBox() + com.myhobbyislearning.fibersocial.chat.GROUP_PAGE_CHAT_BOX_HTML
            } else {
                eventBox()
            }
        }
        val vm = EventsViewModel(client, this)
        vm.load(listOf(group("knitters"), group("spinners")))
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<EventsState.Loaded>(vm.state.value)
        assertEquals(mapOf(group("knitters").id to 25058L), loaded.chatIds)
    }

    @Test
    fun `load merges events across groups sorted by start time`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient { path ->
            when {
                path.contains("knitters") -> eventBox(
                    Triple("late-event", "Late", "August 1, 2026 @ 1:00 PM"),
                )
                else -> eventBox(
                    Triple("early-event", "Early", "July 3, 2026 @ 9:00 AM"),
                )
            }
        }
        val vm = EventsViewModel(client, this)
        vm.load(listOf(group("knitters"), group("spinners")))
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<EventsState.Loaded>(vm.state.value)
        assertEquals(listOf("early-event", "late-event"), state.events.map { it.event.permalink })
        assertEquals("spinners", state.events[0].group.permalink)
        assertEquals(LocalDateTime(2026, 7, 3, 9, 0), state.events[0].event.startsAt)
    }

    @Test
    fun `events with unparseable dates sort last`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient {
            eventBox(
                Triple("festival", "Fiber Festival", "October 3-5, 2026"),
                Triple("meetup", "Meetup", "July 3, 2026 @ 9:00 AM"),
            )
        }
        val vm = EventsViewModel(client, this)
        vm.load(listOf(group("g")))
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<EventsState.Loaded>(vm.state.value)
        assertEquals(listOf("meetup", "festival"), state.events.map { it.event.permalink })
    }

    @Test
    fun `an event listed by two groups appears once`() = runTest(UnconfinedTestDispatcher()) {
        val client = routingApiClient {
            eventBox(Triple("shared-event", "Shared", "July 3, 2026 @ 9:00 AM"))
        }
        val vm = EventsViewModel(client, this)
        vm.load(listOf(group("a"), group("b")))
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<EventsState.Loaded>(vm.state.value)
        assertEquals(1, state.events.size)
    }

    @Test
    fun `load with no groups yields an empty Loaded state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(routingApiClient { eventBox() }, this)
        vm.load(emptyList())
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<EventsState.Loaded>(vm.state.value).events.isEmpty())
    }

    @Test
    fun `load transitions to Error when scraping fails`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(errorApiClient(), this)
        vm.load(listOf(group("g")))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventsState.Error>(vm.state.value)
    }

    private val unexpectedRequests = requestRecorder<String>()

    /** A request [partialClient] did not expect fails the test here, not inside the engine. */
    @AfterTest
    fun noUnexpectedRequests() = assertEquals(emptyList(), unexpectedRequests.toList())

    /**
     * Group page per permalink segment; [failing] ones answer with [status]. [failing] is read on
     * every request, so a test can change it between loads.
     */
    private fun partialClient(failing: Set<String>, status: HttpStatusCode = HttpStatusCode.Forbidden): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            if (request.method != HttpMethod.Get) unexpectedRequests += "${request.method} $path"
            if (failing.any { path == "/groups/$it" }) {
                respond("denied", status, headersOf("Content-Type", "text/html"))
            } else {
                respond(
                    eventBox(Triple("${path.substringAfterLast('/')}-event", "Ev", "July 3, 2026 @ 9:00 AM")),
                    HttpStatusCode.OK,
                    headersOf("Content-Type", "text/html"),
                )
            }
        }
        return RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())
    }

    @Test
    fun `one failing group page keeps the events of the other groups`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(partialClient(failing = setOf("spinners")), this)
        val knitters = group("knitters")
        val spinners = group("spinners")
        vm.load(listOf(knitters, spinners))
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<EventsState.Loaded>(vm.state.value)
        assertEquals(listOf("knitters-event"), state.events.map { it.event.permalink })
        assertEquals(setOf(spinners.id), state.failedGroupIds)
    }

    @Test
    fun `a clean load reports no failed groups`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(partialClient(failing = emptySet()), this)
        vm.load(listOf(group("knitters")))
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<EventsState.Loaded>(vm.state.value).failedGroupIds.isEmpty())
    }

    @Test
    fun `a successful refresh clears the failed groups`() = runTest(UnconfinedTestDispatcher()) {
        val failing = mutableSetOf("spinners")
        val vm = EventsViewModel(partialClient(failing), this)
        val groups = listOf(group("knitters"), group("spinners"))
        vm.load(groups)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, assertIs<EventsState.Loaded>(vm.state.value).failedGroupIds.size)

        failing.clear()
        vm.load(groups)
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<EventsState.Loaded>(vm.state.value)
        assertTrue(state.failedGroupIds.isEmpty())
        assertEquals(2, state.events.size)
    }

    @Test
    fun `every group failing still ends in the error state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(partialClient(failing = setOf("knitters", "spinners")), this)
        vm.load(listOf(group("knitters"), group("spinners")))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventsState.Error>(vm.state.value)
    }

    @Test
    fun `session expiry in one group still ends the whole load`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(partialClient(failing = setOf("spinners"), status = HttpStatusCode.Unauthorized), this)
        vm.load(listOf(group("knitters"), group("spinners")))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventsState.Loading>(vm.state.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `error without a message falls back to a generic description`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(nullMessageApiClient(), this)
        vm.load(listOf(group("g")))
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("Couldn't load events", assertIs<EventsState.Error>(vm.state.value).message)
    }

    @Test
    fun `session expiry emits the signal and stays in Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(sessionExpiredApiClient(), this)
        vm.load(listOf(group("g")))
        awaitChildren(coroutineContext[Job]!!)
        // Loading, not Error: the app is about to navigate to login, so an error
        // flash would be misleading (matches FeedViewModel/TopicDetailViewModel).
        assertIs<EventsState.Loading>(vm.state.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.loadedVm(): EventsViewModel {
        val client = routingApiClient {
            eventBox(
                Triple("meetup", "Meetup", "July 3, 2026 @ 9:00 AM"),
                Triple("festival", "Festival", "August 1, 2026 @ 1:00 PM"),
            )
        }
        val vm = EventsViewModel(client, this)
        vm.load(listOf(group("g")))
        awaitChildren(coroutineContext[Job]!!)
        return vm
    }

    private fun countOf(vm: EventsViewModel, permalink: String): Int =
        assertIs<EventsState.Loaded>(vm.state.value)
            .events.first { it.event.permalink == permalink }.event.attendeeCount

    @Test
    fun `applyAttendanceChange adjusts only the matching event's count`() = runTest(UnconfinedTestDispatcher()) {
        val vm = loadedVm()
        assertEquals(1, countOf(vm, "meetup"))

        vm.applyAttendanceChange("meetup", attending = true)
        assertEquals(2, countOf(vm, "meetup"))
        assertEquals(1, countOf(vm, "festival"))

        vm.applyAttendanceChange("meetup", attending = false)
        assertEquals(1, countOf(vm, "meetup"))
    }

    @Test
    fun `applyAttendanceChange never drops a count below zero`() = runTest(UnconfinedTestDispatcher()) {
        val vm = loadedVm()
        vm.applyAttendanceChange("meetup", attending = false)
        assertEquals(0, countOf(vm, "meetup"))
        vm.applyAttendanceChange("meetup", attending = false)
        assertEquals(0, countOf(vm, "meetup"))
    }

    @Test
    fun `applyAttendanceChange before the list is loaded is a no-op`() = runTest(UnconfinedTestDispatcher()) {
        val vm = EventsViewModel(routingApiClient { eventBox() }, this)
        vm.applyAttendanceChange("meetup", attending = true)
        assertIs<EventsState.Loading>(vm.state.value)
    }

    @Test
    fun `applyAttendanceChange for an unknown event leaves the list unchanged`() = runTest(UnconfinedTestDispatcher()) {
        val vm = loadedVm()
        vm.applyAttendanceChange("not-in-list", attending = true)
        assertEquals(1, countOf(vm, "meetup"))
        assertEquals(1, countOf(vm, "festival"))
    }

    private fun refreshableVm(gate: RequestGate, scope: kotlinx.coroutines.CoroutineScope) = EventsViewModel(
        gatedApiClient(gate, ContentType.Text.Html) {
            eventBox(Triple("meetup", "Meetup", "July 3, 2026 @ 9:00 AM"))
        },
        scope,
    )

    @Test
    fun `a refresh keeps the loaded events with refreshing set until the new result lands`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = refreshableVm(gate, this)
            val groups = listOf(group("g"))
            vm.load(groups)
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<EventsState.Loaded>(vm.state.value)
            assertEquals(false, before.refreshing)

            gate.hold = CompletableDeferred()
            vm.load(groups, refresh = true)
            yield()
            val during = assertIs<EventsState.Loaded>(vm.state.value)
            assertTrue(during.refreshing)
            assertEquals(before.events, during.events)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<EventsState.Loaded>(vm.state.value)
            assertEquals(false, after.refreshing)
            assertEquals(before.events, after.events)
        }

    @Test
    fun `a load that is not a refresh drops the loaded events for Loading`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = refreshableVm(gate, this)
            val groups = listOf(group("g"))
            vm.load(groups)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<EventsState.Loaded>(vm.state.value)

            gate.hold = CompletableDeferred()
            vm.load(groups)
            yield()
            assertIs<EventsState.Loading>(vm.state.value)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a refresh with nothing loaded yet shows Loading`() = runTest(UnconfinedTestDispatcher()) {
        val gate = RequestGate()
        val vm = refreshableVm(gate, this)
        gate.hold = CompletableDeferred()
        vm.load(listOf(group("g")), refresh = true)
        yield()
        assertIs<EventsState.Loading>(vm.state.value)

        gate.hold!!.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
    }

    @Test
    fun `a failed refresh shows the error and a retry puts the stale events back under the spinner`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = refreshableVm(gate, this)
            val groups = listOf(group("g"))
            vm.load(groups)
            awaitChildren(coroutineContext[Job]!!)
            val loaded = assertIs<EventsState.Loaded>(vm.state.value)

            gate.failing = true
            vm.load(groups, refresh = true)
            awaitChildren(coroutineContext[Job]!!)
            val error = assertIs<EventsState.Error>(vm.state.value)
            assertEquals(loaded.events, error.stale?.events)
            assertEquals(false, error.stale?.refreshing)

            gate.failing = false
            gate.hold = CompletableDeferred()
            vm.load(groups, refresh = true)
            yield()
            val retrying = assertIs<EventsState.Loaded>(vm.state.value)
            assertTrue(retrying.refreshing)
            assertEquals(loaded.events, retrying.events)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(false, assertIs<EventsState.Loaded>(vm.state.value).refreshing)
        }

    @Test
    fun `an error from a load that is not a refresh keeps no stale events`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = refreshableVm(gate, this)
            val groups = listOf(group("g"))
            vm.load(groups)
            awaitChildren(coroutineContext[Job]!!)
            gate.failing = true
            vm.load(groups)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(null, assertIs<EventsState.Error>(vm.state.value).stale)
        }

    @Test
    fun `the refreshing flag is set before the scrape can run`() =
        runTest(kotlinx.coroutines.test.StandardTestDispatcher()) {
            val vm = refreshableVm(RequestGate(), this)
            val groups = listOf(group("g"))
            vm.load(groups)
            awaitChildren(coroutineContext[Job]!!)

            vm.load(groups, refresh = true)
            // The coroutine has not started: the screen must already show the spinner.
            assertTrue(assertIs<EventsState.Loaded>(vm.state.value).refreshing)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a 429 in one group page ends the whole load and is not a skipped group`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = EventsViewModel(
                partialClient(failing = setOf("spinners"), status = HttpStatusCode.TooManyRequests),
                this,
            )
            vm.load(listOf(group("knitters"), group("spinners")))
            awaitChildren(coroutineContext[Job]!!)

            assertIs<EventsState.Error>(vm.state.value)
        }

    @OptIn(ExperimentalAtomicApi::class)
    @Test
    fun `at most four group pages are requested at the same time`() = runTest(UnconfinedTestDispatcher()) {
        val running = AtomicInt(0)
        val highest = AtomicInt(0)
        val fourRunning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = pinToTestScheduler()
                addHandler { request ->
                    val now = running.addAndFetch(1)
                    if (now > highest.load()) highest.store(now)
                    if (now == 4) fourRunning.complete(Unit)
                    release.await()
                    running.addAndFetch(-1)
                    respond(
                        eventBox(Triple("${request.url.encodedPath.substringAfterLast('/')}-event", "Ev", "July 3, 2026 @ 9:00 AM")),
                        HttpStatusCode.OK,
                        headersOf("Content-Type", "text/html"),
                    )
                }
            },
        )
        val vm = EventsViewModel(RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage()), this)

        vm.load((1..10).map { group("g$it") })
        fourRunning.awaitArrival()
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(10, assertIs<EventsState.Loaded>(vm.state.value).events.size)
        assertEquals(4, highest.load())
    }
}
