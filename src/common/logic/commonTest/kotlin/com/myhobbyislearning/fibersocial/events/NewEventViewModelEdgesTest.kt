package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.nullMessageApiClient
import com.myhobbyislearning.fibersocial.feed.suspendableRoutingApiClient
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

private const val FORM = """
    <form id="new_event" action="https://www.ravelry.com/events" method="post">
    <input name="authenticity_token" type="hidden" value="TOK">
    <input id="event_creation_id" name="event[creation_id]" type="hidden" value="9">
    </form>
"""

private const val CREATED = """
    <form id="edit_event_1" action="/events/my-event" method="post">
    <input name="_method" type="hidden" value="put" />
    <input name="authenticity_token" type="hidden" value="TOK2" />
    <input id="step" name="step" type="hidden" value="venue" />
    </form>
"""

private fun input() = NewEventInput(
    groupId = GroupId(1L),
    name = "Test",
    online = true,
    categoryId = 16L,
    startDate = "2026-07-20",
    startTime = "04:00 PM",
)

/** The edges of the new-event composer: a failure without a message, a double submit, a late result. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NewEventViewModelEdgesTest {
    @Test
    fun `a form load failure without a message shows the default text`() = runTest(UnconfinedTestDispatcher()) {
        val vm = NewEventViewModel(nullMessageApiClient(), this)

        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(
            "Couldn't load the new event form",
            assertIs<NewEventState.LoadError>(vm.state.value).message,
        )
    }

    @Test
    fun `a creation failure without a message shows the default text and ends the send`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                if (url.encodedPath.endsWith("/events/new")) FORM else throw RuntimeException()
            }
            val vm = NewEventViewModel(client, this)
            vm.loadForm(GroupId(1L))
            awaitChildren(coroutineContext[Job]!!)

            vm.create(input())
            awaitChildren(coroutineContext[Job]!!)

            val ready = assertIs<NewEventState.Ready>(vm.state.value)
            assertEquals("Failed to create event", ready.error)
            assertFalse(ready.sending)
        }

    @Test
    fun `a second submit while one is in flight sends nothing`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var posts = 0
        val client = suspendableRoutingApiClient { url ->
            if (url.encodedPath.endsWith("/events/new")) {
                FORM
            } else {
                posts++
                gate.await()
                CREATED
            }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)

        vm.create(input())
        assertTrue(assertIs<NewEventState.Ready>(vm.state.value).sending)
        vm.create(input())
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(1, posts)
        assertEquals("my-event", assertIs<NewEventState.Created>(vm.state.value).permalink)
    }

    @Test
    fun `reset while a submit is in flight keeps the send and its result`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val client = suspendableRoutingApiClient { url ->
            if (url.encodedPath.endsWith("/events/new")) FORM else { gate.await(); CREATED }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(input())

        vm.reset()

        assertTrue(assertIs<NewEventState.Ready>(vm.state.value).sending)
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<NewEventState.Created>(vm.state.value)
    }

    @Test
    fun `a form that loads after a session reset is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val client = suspendableRoutingApiClient { gate.await(); FORM }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(NewEventState.Loading, vm.state.value)
    }

    @Test
    fun `a submit that finishes after a session reset is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val client = suspendableRoutingApiClient { url ->
            if (url.encodedPath.endsWith("/events/new")) FORM else { gate.await(); CREATED }
        }
        val vm = NewEventViewModel(client, this)
        vm.loadForm(GroupId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.create(input())

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(NewEventState.Loading, vm.state.value)
        assertFalse(vm.states.value.isNotEmpty())
    }
}
