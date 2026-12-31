package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.net.RateLimitBackoff
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * A topic call that waits on a 429 pause belongs to the account that started it. After
 * sign-out and a token change it must not send with the next account's token.
 *
 * Only calls that wait on the pause are at risk. A reply, a vote or a new topic over the JSON
 * API fails at once during a pause (it never waits), and so does a web delete or edit (they
 * fetch their token without the wait), so those cannot send later. The calls that do wait
 * are the reads (load, load more), the report form fetch and the automatic mark-read.
 *
 * Each test starts a pause with one rate-limited read, starts such a call, signs out, changes
 * the token and ends the pause. A real 429 with an account switch inside it cannot be
 * produced on purpose, so these tests are the repro: without the fix, the call goes out
 * with the other account's session cookie.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TopicWritesSignOutTest {

    private class Rig {
        var clock = 5_000L
        val pauseGate = CompletableDeferred<Unit>()
        var limitNextRead = false

        /** Every request that reached the server: method, path and credentials. */
        val requests = mutableListOf<String>()
        val storage = FakeFeedTokenStorage()
        val backoff = RateLimitBackoff(now = { clock }, pause = { pauseGate.await(); clock += it })
        val api = RavelryApiClient(
            HttpClient(
                inlineMockEngine { request ->
                    requests += "${request.method.value} ${request.url.encodedPath} " +
                        request.headers[HttpHeaders.Authorization].orEmpty() +
                        request.headers[HttpHeaders.Cookie].orEmpty()
                    val path = request.url.encodedPath
                    when {
                        request.method == HttpMethod.Get && limitNextRead -> {
                            limitNextRead = false
                            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "9"))
                        }
                        path.contains("/posts.json") -> respond(
                            """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}]}""",
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                        request.method == HttpMethod.Get -> respond(TOKEN_PAGE_HTML, HttpStatusCode.OK)
                        else -> respond("ok", HttpStatusCode.OK)
                    }
                },
            ),
            storage,
            backoff,
        )
    }

    /** One rate-limited read: its 429 starts the pause that the next call waits on. */
    private suspend fun Rig.startPause() {
        limitNextRead = true
        runCatching { api.getTopicPosts(TopicId(100L), page = 2) }
    }

    private suspend fun Rig.switchAccountAndResume() {
        storage.save(AuthToken("other-account", "other-refresh", Long.MAX_VALUE, "sess=other"))
        pauseGate.complete(Unit)
    }

    @Test
    fun `a report form fetch that waits on a pause does not send after resetSession`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = Rig()
            val vm = TopicDetailViewModel(rig.api, this)
            vm.load(TopicId(100L))
            awaitChildren(coroutineContext[Job]!!)
            val post = (vm.state.value as TopicDetailState.Loaded).posts.single()
            rig.startPause()
            vm.openReportDialog(post) // waits for the form page
            val sentBefore = rig.requests.size

            vm.resetSession()
            rig.switchAccountAndResume()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(sentBefore, rig.requests.size, "a request went out after the reset: ${rig.requests}")
        }

    @Test
    fun `a load that waits on a pause does not send after resetSession`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = Rig()
            val vm = TopicDetailViewModel(rig.api, this)
            rig.startPause()
            vm.load(TopicId(100L)) // waits
            val sentBefore = rig.requests.size

            vm.resetSession()
            rig.switchAccountAndResume()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(sentBefore, rig.requests.size, "a request went out after the reset: ${rig.requests}")
        }

    @Test
    fun `a load that waits on a pause still sends when the session stays`() =
        runTest(UnconfinedTestDispatcher()) {
            val rig = Rig()
            val vm = TopicDetailViewModel(rig.api, this)
            rig.startPause()
            vm.load(TopicId(100L))
            val sentBefore = rig.requests.size

            rig.pauseGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(sentBefore + 1, rig.requests.size, "the load did not send: ${rig.requests}")
        }
}
