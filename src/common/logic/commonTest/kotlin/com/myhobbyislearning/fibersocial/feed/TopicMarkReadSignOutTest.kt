package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.net.RateLimitBackoff
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * A topic mark-read that waits on a 429 pause belongs to the session that started it: after
 * sign-out it must not send with the next account's token. Leaving a topic must still send it.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TopicMarkReadSignOutTest {

    private class Rig {
        var clock = 5_000L
        val pauseGate = CompletableDeferred<Unit>()
        val readPosts = mutableListOf<String>()
        val storage = FakeFeedTokenStorage()
        val backoff = RateLimitBackoff(now = { clock }, pause = { pauseGate.await(); clock += it })
        val api = RavelryApiClient(
            HttpClient(
                inlineMockEngine { request ->
                    if (request.method == HttpMethod.Post && request.url.encodedPath.endsWith("/read.json")) {
                        readPosts += request.headers[HttpHeaders.Authorization].orEmpty()
                        respond("{}", HttpStatusCode.OK)
                    } else {
                        respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "9"))
                    }
                },
            ),
            storage,
            backoff,
        )
    }

    @Test
    fun `a mark-read that waits on a pause does not send after resetSession`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = Rig()
            val vm = TopicDetailViewModel(rig.api, this)
            vm.load(TopicId(100L)) // the 429 starts the pause
            awaitChildren(coroutineContext[Job]!!)
            vm.markRead(TopicId(100L), 7) // waits on the pause

            vm.resetSession()
            rig.storage.save(AuthToken("other-account", "other-refresh", Long.MAX_VALUE, "sess=other"))
            rig.pauseGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(emptyList(), rig.readPosts)
        }

    @Test
    fun `a mark-read that waits on a pause still sends once when the user left the topic`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = Rig()
            val vm = TopicDetailViewModel(rig.api, this)
            vm.load(TopicId(100L))
            awaitChildren(coroutineContext[Job]!!)
            var marked = 0
            vm.markRead(TopicId(100L), 7) { marked++ } // the screen is left: nothing cancels it

            rig.pauseGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, rig.readPosts.size)
            assertTrue(rig.readPosts.single().isNotEmpty())
            assertEquals(1, marked)
        }
}
