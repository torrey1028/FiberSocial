package com.myhobbyislearning.fibersocial.profile

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.errorApiClient
import com.myhobbyislearning.fibersocial.feed.nullMessageApiClient
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import com.myhobbyislearning.fibersocial.feed.sessionExpiredApiClient
import com.myhobbyislearning.fibersocial.feed.suspendableRoutingApiClient
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UserProfileViewModelTest {
    private val membershipsHtml =
        """<a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>"""

    /** Routes profile, projects, and group-membership scrape + resolution by path. */
    private fun fullApiClient(): RavelryApiClient = routingApiClient { path ->
        when {
            path == "/people/yarnie.json" ->
                """{"user":{"id":9,"username":"yarnie","first_name":"Yarnie","location":"Seattle",
                    "about_me_html":"<p>I knit</p>","large_photo_url":"https://img/large.jpg"}}"""
            path.endsWith("/groups/memberships") -> membershipsHtml
            path.contains("/searched") || path.contains("/groups/search") || path.contains("search.json") ->
                """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42}]}"""
            path.endsWith("/list.json") ->
                """{"projects":[{"id":1,"name":"Autumn Socks","permalink":"autumn-socks",
                    "first_photo":{"id":901,"square_url":"https://img/sq.jpg"},"photos_count":2}]}"""
            else -> """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42}]}"""
        }
    }

    @Test
    fun `initial state is Hidden`() = runTest(UnconfinedTestDispatcher()) {
        assertIs<UserProfileState.Hidden>(UserProfileViewModel(fullApiClient(), this).state.value)
    }

    @Test
    fun `every open counts even for the same user and the count is not reset by a load`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = UserProfileViewModel(fullApiClient(), this)
            assertEquals(0, vm.openCount.value)
            vm.open(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, vm.openCount.value)
            vm.open(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(2, vm.openCount.value)
        }

    @Test
    fun `open loads the profile projects and groups`() = runTest(UnconfinedTestDispatcher()) {
        val vm = UserProfileViewModel(fullApiClient(), this)
        vm.open(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<UserProfileState.Loaded>(vm.state.value)
        assertEquals(Username("yarnie"), state.profile.username)
        assertEquals("Yarnie", state.profile.firstName)
        assertEquals("Seattle", state.profile.location)
        assertEquals("https://img/large.jpg", state.profile.avatarUrl)
        assertEquals(listOf(1L), state.projects.map { it.id })
        assertEquals(listOf("KAL Hub"), state.groups.map { it.name })
    }

    @Test
    fun `a projects or groups failure still shows the profile`() = runTest(UnconfinedTestDispatcher()) {
        // Only the profile endpoint succeeds; projects/groups error out.
        val vm = UserProfileViewModel(
            routingApiClient { path ->
                if (path == "/people/yarnie.json") {
                    """{"user":{"id":9,"username":"yarnie"}}"""
                } else {
                    error("secondary down")
                }
            },
            this,
        )
        vm.open(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<UserProfileState.Loaded>(vm.state.value)
        assertEquals(emptyList(), state.projects)
        assertEquals(emptyList(), state.groups)
    }

    @Test
    fun `profile load failure reports the error and retry refetches`() = runTest(UnconfinedTestDispatcher()) {
        val calls = RequestCounter()
        val vm = UserProfileViewModel(
            suspendableRoutingApiClient { url ->
                if (url.encodedPath == "/people/yarnie.json") {
                    calls.increment()
                    if (calls.count == 1) error("boom") else """{"user":{"id":9,"username":"yarnie"}}"""
                } else {
                    error("secondary")
                }
            },
            this,
        )
        vm.open(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("boom", assertIs<UserProfileState.Error>(vm.state.value).message)
        vm.retry()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<UserProfileState.Loaded>(vm.state.value)
    }

    @Test
    fun `profile failure without a message uses a fallback`() = runTest(UnconfinedTestDispatcher()) {
        val vm = UserProfileViewModel(nullMessageApiClient(), this)
        vm.open(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("Couldn't load the profile", assertIs<UserProfileState.Error>(vm.state.value).message)
    }

    @Test
    fun `retry outside an error state is a no-op`() = runTest(UnconfinedTestDispatcher()) {
        val vm = UserProfileViewModel(errorApiClient(), this)
        vm.retry()
        awaitChildren(coroutineContext[Job]!!)
        assertIs<UserProfileState.Hidden>(vm.state.value)
    }

    @Test
    fun `session expiry hides the page and signals sessionExpired`() = runTest(UnconfinedTestDispatcher()) {
        val vm = UserProfileViewModel(sessionExpiredApiClient(), this)
        vm.open(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<UserProfileState.Hidden>(vm.state.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `a load that outlives its page is ignored after dismissal`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = UserProfileViewModel(
            suspendableRoutingApiClient { url ->
                gate.await()
                if (url.encodedPath == "/people/yarnie.json") """{"user":{"id":9,"username":"yarnie"}}""" else "{}"
            },
            this,
        )
        vm.open(Username("yarnie"))
        assertIs<UserProfileState.Loading>(vm.state.value)
        vm.dismiss()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<UserProfileState.Hidden>(vm.state.value)
    }

    @Test
    fun `a dismiss inside the check-then-set gap is not overwritten by a late error`() =
        runTest(UnconfinedTestDispatcher()) {
            // The error message is read after the generation check and before the write,
            // so dismiss() runs exactly inside the gap. The old check-then-set let the
            // error win. AppLog.sink arms the exception after AppLog.error has read it.
            var vm: UserProfileViewModel? = null
            var armed = false
            var fired = false
            class GapException : Exception() {
                override val message: String
                    get() {
                        if (armed && !fired) {
                            fired = true
                            vm!!.dismiss()
                        }
                        return "gap"
                    }
            }
            val old = AppLog.sink
            AppLog.sink = { armed = true; old(it) }
            try {
                vm = UserProfileViewModel(
                    suspendableRoutingApiClient { url ->
                        if (url.encodedPath == "/people/yarnie.json") throw GapException() else "{}"
                    },
                    this,
                )
                vm.open(Username("yarnie"))
                awaitChildren(coroutineContext[Job]!!)
                check(fired)
                assertIs<UserProfileState.Hidden>(vm.state.value)
            } finally {
                AppLog.sink = old
            }
        }
}
