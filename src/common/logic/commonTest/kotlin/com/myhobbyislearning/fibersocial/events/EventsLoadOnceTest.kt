package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.routingApiClientCapturing
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

private fun g(id: Long, permalink: String) =
    Group(id = GroupId(id), name = permalink, permalink = permalink, forumId = ForumId(id))

/** D19: the drawer's background events scrape runs once per group set, not once per composition. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EventsLoadOnceTest {
    private var requests = 0
    private var failing = false

    private fun vm(scope: kotlinx.coroutines.CoroutineScope) = EventsViewModel(
        routingApiClientCapturing(onRequest = { requests++ }) {
            if (failing) error("down") else """<div id="upcoming_events"><div id="events"></div></div>"""
        },
        scope,
    )

    @Test
    fun `loadOnce with the same group set sends no second scrape`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = vm(this)
            vm.loadOnce(listOf(g(1, "a"), g(2, "b")))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<EventsState.Loaded>(vm.state.value)
            val before = requests

            // The same groups in another order, as after a drawer drag.
            vm.loadOnce(listOf(g(2, "b"), g(1, "a")))
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, requests)
            assertIs<EventsState.Loaded>(vm.state.value)
        }

    @Test
    fun `loadOnce scrapes again when the group set changes`() = runTest(UnconfinedTestDispatcher()) {
        val vm = vm(this)
        vm.loadOnce(listOf(g(1, "a")))
        awaitChildren(coroutineContext[Job]!!)
        val before = requests

        vm.loadOnce(listOf(g(1, "a"), g(2, "b")))
        awaitChildren(coroutineContext[Job]!!)

        assertTrue(requests > before)
    }

    @Test
    fun `loadOnce scrapes again after a reset`() = runTest(UnconfinedTestDispatcher()) {
        val vm = vm(this)
        vm.loadOnce(listOf(g(1, "a")))
        awaitChildren(coroutineContext[Job]!!)
        val before = requests

        vm.resetSession()
        vm.loadOnce(listOf(g(1, "a")))
        awaitChildren(coroutineContext[Job]!!)

        assertTrue(requests > before)
    }

    @Test
    fun `loadOnce scrapes again after a failed scrape`() = runTest(UnconfinedTestDispatcher()) {
        failing = true
        val vm = vm(this)
        vm.loadOnce(listOf(g(1, "a")))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EventsState.Error>(vm.state.value)

        failing = false
        vm.loadOnce(listOf(g(1, "a")))
        awaitChildren(coroutineContext[Job]!!)

        assertIs<EventsState.Loaded>(vm.state.value)
    }
}
