package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TopicDetailViewModelTest {
    @Test
    fun `initial state is Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        assertIs<TopicDetailState.Loading>(vm.state.value)
    }

    @Test
    fun `load transitions to Loaded with posts`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L, 2L) }, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(2, state.posts.size)
        assertEquals(1L, state.posts[0].id)
        assertEquals("<p>Reply 1</p>", state.posts[0].bodyHtml)
        assertEquals(2L, state.posts[1].id)
    }

    @Test
    fun `load transitions to Error when api fails`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<TopicDetailState.Error>(vm.state.value)
        assertEquals("Simulated network error", state.message)
    }

    @Test
    fun `load resets state to Loading before each fetch`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<TopicDetailState.Loaded>(vm.state.value)

        vm.load(TopicId(99L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<TopicDetailState.Loaded>(vm.state.value)
    }

    @Test
    fun `load with empty posts list produces Loaded with empty list`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { """{"posts":[]}""" }, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(0, state.posts.size)
    }

    @Test
    fun `load does not advance the read marker`() = runTest(UnconfinedTestDispatcher()) {
        // Read is marked on the way out based on how far the user scrolled (issue #206),
        // not eagerly on load — opening a long thread must not mark its first page read.
        val readCalls = RequestCounter()
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.endsWith("/read.json")) {
                readCalls.increment()
                respond("", HttpStatusCode.OK, headersOf())
            } else {
                respond(postsJson(1L, 2L, 3L), HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(0, readCalls.count)
    }

    @Test
    fun `markRead advances the read marker via a form POST to read`() = runTest(UnconfinedTestDispatcher()) {
        // Issue #206: leaving the thread POSTs the furthest-scrolled post number to
        // /topics/{id}/read.json as a last_read form field.
        var readPath: String? = null
        var readMethod: String? = null
        var readLastRead: String? = null
        val engine = inlineMockEngine { request ->
            readPath = request.url.encodedPath
            readMethod = request.method.value
            readLastRead = (request.body as io.ktor.client.request.forms.FormDataContent)
                .formData["last_read"]
            respond("", HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.markRead(TopicId(42L), 7)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("/topics/42/read.json", readPath)
        assertEquals("POST", readMethod)
        assertEquals("7", readLastRead)
    }

    @Test
    fun `markRead does nothing for a non-positive last read`() = runTest(UnconfinedTestDispatcher()) {
        // Nothing was seen (furthest scrolled = 0), so there's no marker to advance — no POST.
        val readCalls = RequestCounter()
        val engine = inlineMockEngine {
            readCalls.increment()
            respond("", HttpStatusCode.OK, headersOf())
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.markRead(TopicId(42L), 0)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(0, readCalls.count)
    }

    @Test
    fun `markRead runs onMarked only after the read POST has landed`() =
        runTest(UnconfinedTestDispatcher()) {
            // The drawer's unread-dot re-check hangs off this callback (issue #350 part 2).
            // getDrawerUnread() is a GET that races this POST, so firing it alongside the
            // POST rather than after it would read the PRE-read state and re-light the very
            // dot the read just cleared — the ordering below is the whole contract.
            var postSeen = false
            var markedAfterPost: Boolean? = null
            val engine = inlineMockEngine {
                postSeen = true
                respond("", HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)

            vm.markRead(TopicId(42L), 7) { markedAfterPost = postSeen }
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(true, markedAfterPost)
        }

    @Test
    fun `markRead does not run onMarked when the read POST fails`() =
        runTest(UnconfinedTestDispatcher()) {
            // The marker never moved, so re-reading unread state would only re-confirm the
            // dot at the cost of two network calls.
            var marked = false
            val vm = TopicDetailViewModel(errorApiClient(), this)

            vm.markRead(TopicId(42L), 3) { marked = true }
            awaitChildren(coroutineContext[Job]!!)

            assertFalse(marked)
        }

    @Test
    fun `markRead swallows failures`() = runTest(UnconfinedTestDispatcher()) {
        // Best-effort: a failed read POST must not crash or surface anywhere.
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.markRead(TopicId(42L), 3)
        awaitChildren(coroutineContext[Job]!!)
        // Reaching here without a thrown exception is the assertion.
    }

    @Test
    fun `markRead signals sessionExpired when the session has expired`() = runTest(UnconfinedTestDispatcher()) {
        // markRead is now the ONLY caller of markReadBestEffort (load() no longer marks read,
        // issue #206), so its session-expiry routing must stay covered: the read POST is
        // best-effort, but a genuine expiry during it must reach _sessionExpired and route the
        // user to login rather than be swallowed by the generic best-effort catch.
        val vm = TopicDetailViewModel(sessionExpiredApiClient(), this)
        vm.markRead(TopicId(42L), 3)
        awaitChildren(coroutineContext[Job]!!)
        vm.sessionExpired.awaitSignal()
    }

    @Test
    fun `a vote that outlives logout does not signal sessionExpired`() = runTest(UnconfinedTestDispatcher()) {
        val voteStarted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("vote")) {
                voteStarted.complete(Unit)
                gate.await()
                throw SessionExpiredException("expired")
            }
            respond(
                """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}]}""",
                HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)

        vm.toggleVote((vm.state.value as TopicDetailState.Loaded).posts[0], VoteType.LOVE)
        voteStarted.await()
        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
    }

    @Test
    fun `a reply that outlives logout does not signal sessionExpired`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = TopicDetailViewModel(
            gatedReplyApiClient(gate, { throw SessionExpiredException("expired") }),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.sendReply(TopicId(42L), "typed before logout")

        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
    }

    @Test
    fun `a mark-read that outlives logout does not signal sessionExpired`() = runTest(UnconfinedTestDispatcher()) {
        // The request is in flight when the user logs out; it fails with SessionExpiredException
        // after resetSession's drain. Without the session guard the signal logs the next
        // session out.
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val engine = inlineMockEngine {
            started.complete(Unit)
            gate.await()
            throw SessionExpiredException("Token expired")
        }
        val http = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(http, FakeFeedTokenStorage()), this)
        vm.markRead(TopicId(42L), 3)
        started.await()
        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
    }

    /** MockEngine that pages posts: page N returns [pageContents]`[N]`, plus a paginator. */
    private fun pagedPostsClient(pages: Map<Int, String>, pageCount: Int): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val body = if (request.url.encodedPath.endsWith("/read.json")) {
                ""
            } else {
                val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                pages.getValue(page)
            }
            respond(body, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage())
    }

    @Test
    fun `load reports hasMore and loadMore appends the next page`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            pagedPostsClient(
                pages = mapOf(1 to postsPageJson(1, 2, 1L, 2L), 2 to postsPageJson(2, 2, 3L, 4L)),
                pageCount = 2,
            ),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val afterLoad = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 2L), afterLoad.posts.map { it.id })
        assertTrue(afterLoad.hasMore)

        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        val afterMore = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 2L, 3L, 4L), afterMore.posts.map { it.id })
        assertFalse(afterMore.hasMore)
    }

    @Test
    fun `loadMore does nothing when the thread has no more pages`() = runTest(UnconfinedTestDispatcher()) {
        val postsRequests = RequestCounter()
        val engine = inlineMockEngine { request ->
            val body = if (request.url.encodedPath.endsWith("/read.json")) {
                ""
            } else {
                postsRequests.increment()
                postsJson(1L) // no paginator -> hasMore = false
            }
            respond(body, HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        assertFalse(assertIs<TopicDetailState.Loaded>(vm.state.value).hasMore)

        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, postsRequests.count) // no second page fetched
    }

    @Test
    fun `loadMore drops posts already loaded from the previous page`() = runTest(UnconfinedTestDispatcher()) {
        // A post inserted between fetches can shift Ravelry's paging window and repeat a
        // post across two pages; the overlap must not be duplicated in the thread.
        val vm = TopicDetailViewModel(
            pagedPostsClient(
                pages = mapOf(1 to postsPageJson(1, 2, 1L, 2L), 2 to postsPageJson(2, 2, 2L, 3L)),
                pageCount = 2,
            ),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 2L, 3L), loaded.posts.map { it.id })
    }

    /** Engine paging posts where fetching page [failPage] fails with [status] (or throws). */
    private fun failingPageClient(
        firstPage: String,
        failPage: Int,
        status: HttpStatusCode? = null,
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/read.json") ->
                    respond("", HttpStatusCode.OK, headersOf())
                request.url.parameters["page"]?.toIntOrNull() == failPage ->
                    if (status != null) respond("", status, headersOf()) else error("boom")
                else -> respond(firstPage, HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage())
    }

    @Test
    fun `loadMore clears the loading flag and signals expiry on session expiry`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            failingPageClient(postsPageJson(1, 2, 1L, 2L), failPage = 2, status = HttpStatusCode.Unauthorized),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertFalse(loaded.isLoadingMore)
        assertEquals(listOf(1L, 2L), loaded.posts.map { it.id }) // failed page not appended
        vm.sessionExpired.awaitSignal()
    }

    @Test
    fun `loadMore clears the loading flag on error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            failingPageClient(postsPageJson(1, 2, 1L, 2L), failPage = 2),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadMore()
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertFalse(loaded.isLoadingMore)
        assertEquals(listOf(1L, 2L), loaded.posts.map { it.id })
    }

    @Test
    fun `loadUntilPost pulls forward pages until the target post is loaded`() = runTest(UnconfinedTestDispatcher()) {
        // Pages of 2 posts each; a jump to post 5 must pull pages 2 and 3 (posts 3..6).
        val vm = TopicDetailViewModel(
            pagedPostsClient(
                pages = mapOf(
                    1 to postsPageJson(1, 3, 1L, 2L),
                    2 to postsPageJson(2, 3, 3L, 4L),
                    3 to postsPageJson(3, 3, 5L, 6L),
                ),
                pageCount = 3,
            ),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(5)
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), loaded.posts.map { it.id })
        assertFalse(loaded.isLoadingMore)
    }

    @Test
    fun `loadUntilPost stops as soon as the target is reached without fetching further pages`() = runTest(UnconfinedTestDispatcher()) {
        val requestedPages = requestRecorder<Int>()
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.endsWith("/read.json")) {
                respond("", HttpStatusCode.OK, headersOf())
            } else {
                val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                requestedPages += page
                respond(postsPageJson(page, 5, (page * 2 - 1).toLong(), (page * 2).toLong()),
                    HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(3) // reached after page 2 (4 posts); page 3+ must not be fetched
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(listOf(1, 2), requestedPages)
    }

    @Test
    fun `loadUntilPost does nothing when the target is already loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            pagedPostsClient(mapOf(1 to postsPageJson(1, 2, 1L, 2L)), pageCount = 2),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(2) // already have 2 posts
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 2L), loaded.posts.map { it.id })
        assertFalse(loaded.isLoadingMore)
    }

    @Test
    fun `loadUntilPost stops at the end of the thread when the target is beyond it`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            pagedPostsClient(
                pages = mapOf(1 to postsPageJson(1, 2, 1L, 2L), 2 to postsPageJson(2, 2, 3L, 4L)),
                pageCount = 2,
            ),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(999) // never reachable — must load everything then stop
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 2L, 3L, 4L), loaded.posts.map { it.id })
        assertFalse(loaded.hasMore)
        assertFalse(loaded.isLoadingMore)
    }

    @Test
    fun `loadUntilPost clears the loading flag on error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            failingPageClient(postsPageJson(1, 3, 1L, 2L), failPage = 2),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(5)
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertFalse(loaded.isLoadingMore)
        assertEquals(listOf(1L, 2L), loaded.posts.map { it.id })
    }

    @Test
    fun `loadUntilPost clears the loading flag and signals expiry on session expiry`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            failingPageClient(postsPageJson(1, 3, 1L, 2L), failPage = 2, status = HttpStatusCode.Unauthorized),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(5)
        awaitChildren(coroutineContext[Job]!!)
        assertFalse(assertIs<TopicDetailState.Loaded>(vm.state.value).isLoadingMore)
        vm.sessionExpired.awaitSignal()
    }

    @Test
    fun `loadMore does nothing before the thread is loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(pagedPostsClient(mapOf(1 to postsPageJson(1, 2, 1L)), pageCount = 2), this)
        vm.loadMore() // still in the initial Loading state
        awaitChildren(coroutineContext[Job]!!)
        assertIs<TopicDetailState.Loading>(vm.state.value)
    }

    @Test
    fun `loadUntilPost does nothing before the thread is loaded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(pagedPostsClient(mapOf(1 to postsPageJson(1, 2, 1L)), pageCount = 2), this)
        vm.loadUntilPost(5) // still in the initial Loading state
        awaitChildren(coroutineContext[Job]!!)
        assertIs<TopicDetailState.Loading>(vm.state.value)
    }

    @Test
    fun `loadUntilPost does nothing when the thread has no more pages`() = runTest(UnconfinedTestDispatcher()) {
        val postsRequests = RequestCounter()
        val engine = inlineMockEngine { request ->
            val body = if (request.url.encodedPath.endsWith("/read.json")) "" else {
                postsRequests.increment()
                postsJson(1L) // no paginator -> hasMore = false
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.loadUntilPost(50) // beyond the thread, but nothing more to fetch
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, postsRequests.count) // only the initial page was ever requested
    }

    /**
     * suspendableRoutingApiClient that gates the topic-42 page-2 fetch on [gate], so a
     * load-more can be left in flight while the ViewModel is driven into another state.
     */
    private fun gatedSecondPageClient(gate: CompletableDeferred<Unit>): RavelryApiClient =
        suspendableRoutingApiClient { url ->
            when {
                url.encodedPath.endsWith("/read.json") -> ""
                url.encodedPath.contains("/topics/99/") -> postsPageJson(1, 1, 7L)
                url.parameters["page"] == "2" -> { gate.await(); postsPageJson(2, 2, 3L, 4L) }
                else -> postsPageJson(1, 2, 1L, 2L)
            }
        }

    @Test
    fun `a loadMore that outlives logout does not signal sessionExpired`() =
        runTest(UnconfinedTestDispatcher()) {
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(
                suspendableRoutingApiClient { url ->
                    when {
                        url.encodedPath.endsWith("/read.json") -> ""
                        url.parameters["page"] == "2" -> {
                            started.complete(Unit)
                            gate.await()
                            throw SessionExpiredException("expired")
                        }
                        else -> postsPageJson(1, 2, 1L, 2L)
                    }
                },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()
            started.await()
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
        }

    @Test
    fun `loadMore ignores a concurrent call and a stale one cannot touch a newer topic`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(gatedSecondPageClient(gate), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()  // fetches page 2, suspends on the gate (isLoadingMore = true)
            vm.loadMore()  // second call must no-op while the first is in flight
            vm.load(TopicId(99L))   // switch topics — bumps the generation the stale load-more captured
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // The stale page-2 result must not have leaked into topic 99's thread.
            val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(listOf(7L), loaded.posts.map { it.id })
            assertFalse(loaded.isLoadingMore)
        }

    @Test
    fun `loadUntilPost from a previous topic cannot touch a newer thread`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(gatedSecondPageClient(gate), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            vm.loadUntilPost(4) // needs page 2, which is gated
            vm.load(TopicId(99L))        // switch topics before it can resume
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            val loaded = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(listOf(7L), loaded.posts.map { it.id })
            assertFalse(loaded.isLoadingMore)
        }

    @Test
    fun `load error message falls back to default when exception has null message`() = runTest(UnconfinedTestDispatcher()) {
        val engine = inlineMockEngine { throw RuntimeException() }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(
            RavelryApiClient(httpClient, FakeFeedTokenStorage()),
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<TopicDetailState.Error>(vm.state.value)
        assertEquals("Failed to load replies", state.message)
    }

    @Test
    fun `load signals sessionExpired and stays Loading when session expires`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(sessionExpiredApiClient(), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<TopicDetailState.Loading>(vm.state.value)
            // sessionExpired is filter{it}.map{} on a StateFlow, so first() returns
            // immediately without suspension when the flag is already true
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `toggleVote optimistically flips vote state and count before server responds`() = runTest {
        // Deliberately NOT UnconfinedTestDispatcher: toggleVote's network call runs in a
        // launched child coroutine that must stay suspended so we can observe the
        // synchronous optimistic update before it's overwritten by the server response.
        val vm = TopicDetailViewModel(routingApiClient { path ->
            if (path.contains("vote")) voteResponseJson("love", 1, userVoted = true) else postsJson(1L)
        }, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val original = (vm.state.value as TopicDetailState.Loaded).posts[0]
        assertEquals(0, original.voteTotals["love"] ?: 0)

        vm.toggleVote(original, VoteType.LOVE)

        val optimistic = (vm.state.value as TopicDetailState.Loaded).posts[0]
        assertEquals(listOf("love"), optimistic.userVotes)
        assertEquals(1, optimistic.voteTotals["love"])
    }

    @Test
    fun `toggleVote replaces optimistic state with server-confirmed vote totals`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(routingApiClient { path ->
                if (path.contains("vote")) voteResponseJson("funny", 5, userVoted = true) else postsJson(1L)
            }, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val original = (vm.state.value as TopicDetailState.Loaded).posts[0]

            vm.toggleVote(original, VoteType.FUNNY)
            awaitChildren(coroutineContext[Job]!!)

            val confirmed = (vm.state.value as TopicDetailState.Loaded).posts[0]
            assertEquals(5, confirmed.voteTotals["funny"])
            assertEquals(listOf("funny"), confirmed.userVotes)
        }

    @Test
    fun `toggleVote clears an already-cast vote`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { path ->
            if (path.contains("vote")) {
                voteResponseJson("love", 0, userVoted = false)
            } else {
                """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}],
                    "vote_totals":{"1":{"love":1}},"user_votes":{"1":["love"]}}"""
            }
        }, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val original = (vm.state.value as TopicDetailState.Loaded).posts[0]
        assertTrue(original.userVotes.contains("love"))

        vm.toggleVote(original, VoteType.LOVE)
        awaitChildren(coroutineContext[Job]!!)

        val updated = (vm.state.value as TopicDetailState.Loaded).posts[0]
        assertEquals(0, updated.voteTotals["love"] ?: 0)
        assertTrue(updated.userVotes.isEmpty())
    }

    @Test
    fun `toggleVote on one type does not disturb an existing vote of another type`() = runTest {
        // Deliberately NOT UnconfinedTestDispatcher — see comment on the optimistic-flip test above.
        val vm = TopicDetailViewModel(routingApiClient { path ->
            if (path.contains("vote")) {
                voteResponseJson("funny", 1, userVoted = true)
            } else {
                """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}],
                    "vote_totals":{"1":{"love":1}},"user_votes":{"1":["love"]}}"""
            }
        }, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val original = (vm.state.value as TopicDetailState.Loaded).posts[0]

        vm.toggleVote(original, VoteType.FUNNY)

        val optimistic = (vm.state.value as TopicDetailState.Loaded).posts[0]
        assertTrue(optimistic.userVotes.containsAll(listOf("love", "funny")))
    }

    @Test
    fun `toggleVote computes direction from current state rather than a stale post parameter`() = runTest {
        val capturedVotedParams = requestRecorder<String?>()
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("vote")) {
                val voted = request.url.parameters["vote"]
                capturedVotedParams.add(voted)
                respond(voteResponseJson("love", if (voted == "1") 1 else 0, userVoted = voted == "1"),
                    HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
            } else {
                respond(
                    """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}],
                        "vote_totals":{"1":{"love":1}},"user_votes":{"1":["love"]}}""",
                    HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        // Captured once, before any toggling, and deliberately reused below as a stale reference.
        val stalePost = (vm.state.value as TopicDetailState.Loaded).posts[0]
        assertTrue(stalePost.userVotes.contains("love"))

        vm.toggleVote(stalePost, VoteType.LOVE)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("0", capturedVotedParams[0])
        assertTrue((vm.state.value as TopicDetailState.Loaded).posts[0].userVotes.isEmpty())

        // Second call passes the SAME stale `stalePost` (whose userVotes still says ["love"]).
        // If toggleVote read that parameter instead of the current state, it would compute
        // wantsVoted=false again (trying to remove an already-removed vote) instead of
        // correctly re-adding it.
        vm.toggleVote(stalePost, VoteType.LOVE)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("1", capturedVotedParams[1])
        assertTrue((vm.state.value as TopicDetailState.Loaded).posts[0].userVotes.contains("love"))
    }

    @Test
    fun `toggleVote reverts optimistic update when the vote call fails`() = runTest(UnconfinedTestDispatcher()) {
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("vote")) {
                error("Simulated network error")
            } else {
                respond(postsJson(1L), HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val original = (vm.state.value as TopicDetailState.Loaded).posts[0]

        vm.toggleVote(original, VoteType.LOVE)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(original, (vm.state.value as TopicDetailState.Loaded).posts[0])
    }

    @Test
    fun `toggleVote reverts and signals sessionExpired when session expires`() = runTest(UnconfinedTestDispatcher()) {
        val engine = inlineMockEngine { request ->
            if (request.url.encodedPath.contains("vote")) {
                throw SessionExpiredException("expired")
            } else {
                respond(postsJson(1L), HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val original = (vm.state.value as TopicDetailState.Loaded).posts[0]

        vm.toggleVote(original, VoteType.LOVE)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(original, (vm.state.value as TopicDetailState.Loaded).posts[0])
        vm.sessionExpired.awaitSignal()
    }

    @Test
    fun `toggleVote before any load computes wantsVoted from the post parameter and leaves state untouched`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(routingApiClient { path ->
                if (path.contains("vote")) voteResponseJson("love", 1, userVoted = true) else postsJson(1L)
            }, this)
            // Deliberately no vm.load() call: state stays Loading, so currentPost(post.id) can't
            // find anything and toggleVote must fall back to the passed-in `post` parameter.
            assertIs<TopicDetailState.Loading>(vm.state.value)

            vm.toggleVote(Post(id = 1L), VoteType.LOVE)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<TopicDetailState.Loading>(vm.state.value)
        }

    @Test
    fun `toggleVote on a post no longer in the loaded list leaves the list unchanged`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(routingApiClient { path ->
                if (path.contains("vote")) voteResponseJson("love", 1, userVoted = true) else postsJson(1L)
            }, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val before = (vm.state.value as TopicDetailState.Loaded).posts

            // id 999 isn't in the loaded list, so currentPost(999) must search the whole list,
            // find nothing, and fall back to the passed-in post parameter for direction.
            vm.toggleVote(Post(id = 999L), VoteType.LOVE)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, (vm.state.value as TopicDetailState.Loaded).posts)
        }

    @Test
    fun `toggleVote reverts when clearing an already-cast vote fails with a generic exception`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = inlineMockEngine { request ->
                if (request.url.encodedPath.contains("vote")) {
                    error("Simulated network error")
                } else {
                    respond(
                        """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}],
                            "vote_totals":{"1":{"love":1}},"user_votes":{"1":["love"]}}""",
                        HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()),
                    )
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val original = (vm.state.value as TopicDetailState.Loaded).posts[0]
            assertTrue(original.userVotes.contains("love"))

            vm.toggleVote(original, VoteType.LOVE)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(original, (vm.state.value as TopicDetailState.Loaded).posts[0])
        }

    @Test
    fun `toggleVote reverts and signals sessionExpired when clearing an already-cast vote fails`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = inlineMockEngine { request ->
                if (request.url.encodedPath.contains("vote")) {
                    throw SessionExpiredException("expired")
                } else {
                    respond(
                        """{"posts":[{"id":1,"body_html":"<p>Reply</p>","user":{"username":"user1"}}],
                            "vote_totals":{"1":{"love":1}},"user_votes":{"1":["love"]}}""",
                        HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()),
                    )
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val original = (vm.state.value as TopicDetailState.Loaded).posts[0]
            assertTrue(original.userVotes.contains("love"))

            vm.toggleVote(original, VoteType.LOVE)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(original, (vm.state.value as TopicDetailState.Loaded).posts[0])
            vm.sessionExpired.awaitSignal()
        }

    @Test
    fun `TopicDetailState data classes support equality copy hashCode and toString`() {
        val posts = listOf<com.myhobbyislearning.fibersocial.feed.models.Post>()
        val loaded1 = TopicDetailState.Loaded(posts)
        val loaded2 = TopicDetailState.Loaded(posts)
        assertEquals(loaded1, loaded2)
        assertEquals(loaded1.hashCode(), loaded2.hashCode())
        assertEquals(loaded1, loaded1.copy())
        assertTrue(loaded1.toString().contains("Loaded"))

        val err1 = TopicDetailState.Error("oops")
        val err2 = TopicDetailState.Error("oops")
        assertEquals(err1, err2)
        assertEquals(err1.hashCode(), err2.hashCode())
        assertNotEquals(err1, TopicDetailState.Error("other"))
        assertEquals("oops", err1.copy().message)
        assertTrue(err1.toString().contains("oops"))
    }

    private fun deleteRoutingClient(deleteResponds: String = "ok") = routingApiClient { path ->
        when {
            path.contains("/posts.json") -> postsJson(1L, 2L)
            Regex("/forum_posts/\\d+$").containsMatchIn(path) -> deleteResponds
            else -> TOKEN_PAGE_HTML
        }
    }

    @Test
    fun `deletePost removes the post and returns to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(deleteRoutingClient(), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val target = (vm.state.value as TopicDetailState.Loaded).posts.first()
        vm.deletePost(target)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<DeleteState.Idle>(vm.deleteState.value)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(2L), state.posts.map { it.id })
    }

    @Test
    fun `deletePost signals topicDeleted when the opening post is removed`() = runTest(UnconfinedTestDispatcher()) {
        // Issue #247: deleting post #1 deletes the whole topic on Ravelry, not just that
        // reply, so the host screen needs to hear about it to close the thread view and
        // refresh the stale feed card.
        val vm = TopicDetailViewModel(deleteRoutingClient(), this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val openingPost = (vm.state.value as TopicDetailState.Loaded).posts.first()
        assertEquals(1L, openingPost.id)
        vm.deletePost(openingPost)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(Unit, vm.topicDeleted.first())
    }

    @Test
    fun `deletePost signals topicDeleted when the opening post is the thread's only post`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(
                routingApiClient { path ->
                    when {
                        path.contains("/posts.json") -> postsJson(1L)
                        Regex("/forum_posts/\\d+$").containsMatchIn(path) -> "ok"
                        else -> TOKEN_PAGE_HTML
                    }
                },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val openingPost = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.deletePost(openingPost)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(Unit, vm.topicDeleted.first())
            val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(emptyList(), state.posts)
        }

    @Test
    fun `deletePost does not signal topicDeleted when a non-opening post is removed`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(deleteRoutingClient(), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val reply = (vm.state.value as TopicDetailState.Loaded).posts[1]
            assertEquals(2L, reply.id)
            vm.deletePost(reply)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<DeleteState.Idle>(vm.deleteState.value)
            assertEquals(null, withTimeoutOrNull(1_000) { vm.topicDeleted.first() })
        }

    @Test
    fun `deletePost failure keeps the thread and reports Error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                when {
                    path.contains("/posts.json") -> postsJson(1L, 2L)
                    Regex("/forum_posts/\\d+$").containsMatchIn(path) -> error("Simulated delete failure")
                    else -> TOKEN_PAGE_HTML
                }
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.deletePost((vm.state.value as TopicDetailState.Loaded).posts.first())
        awaitChildren(coroutineContext[Job]!!)
        assertIs<DeleteState.Error>(vm.deleteState.value)
        assertEquals(2, (vm.state.value as TopicDetailState.Loaded).posts.size)
    }

    @Test
    fun `deletePost failure with no exception message falls back to a default`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                when {
                    path.contains("/posts.json") -> postsJson(1L)
                    Regex("/forum_posts/\\d+$").containsMatchIn(path) -> throw IllegalStateException()
                    else -> TOKEN_PAGE_HTML
                }
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.deletePost((vm.state.value as TopicDetailState.Loaded).posts.first())
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(DeleteState.Error("Failed to delete post"), vm.deleteState.value)
    }

    @Test
    fun `deletePost session expiry signals sessionExpired`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(sessionExpiredApiClient(), this)
        vm.deletePost(Post(id = 1L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<DeleteState.Idle>(vm.deleteState.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `acknowledgeDeleteError clears the error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.deletePost(Post(id = 1L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<DeleteState.Error>(vm.deleteState.value)
        vm.acknowledgeDeleteError()
        assertIs<DeleteState.Idle>(vm.deleteState.value)
    }

    @Test
    fun `editPost replaces post body and returns to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                when {
                    path.contains("/forum_posts/") -> forumPostJson(id = 1L, body = "edited body", bodyHtml = "<p>edited body</p>")
                    else -> postsJson(1L, 2L)
                }
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        val target = (vm.state.value as TopicDetailState.Loaded).posts.first()
        vm.editPost(target, "edited body")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EditState.Idle>(vm.editState.value)
        val updated = (vm.state.value as TopicDetailState.Loaded).posts.first { it.id == 1L }
        assertEquals("edited body", updated.body)
        assertEquals("<p>edited body</p>", updated.bodyHtml)
    }

    @Test
    fun `editPost ignores blank body`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.editPost(Post(id = 1L), "   ")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EditState.Idle>(vm.editState.value)
    }

    @Test
    fun `editPost failure keeps original body and reports Error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                when {
                    path.contains("/forum_posts/") -> error("Simulated edit failure")
                    else -> postsJson(1L)
                }
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.editPost((vm.state.value as TopicDetailState.Loaded).posts.first(), "new text")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EditState.Error>(vm.editState.value)
        assertEquals("Reply 1", (vm.state.value as TopicDetailState.Loaded).posts.first().body)
    }

    @Test
    fun `editPost failure with no exception message falls back to a default`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                when {
                    path.contains("/forum_posts/") -> throw IllegalStateException()
                    else -> postsJson(1L)
                }
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.editPost((vm.state.value as TopicDetailState.Loaded).posts.first(), "new text")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(EditState.Error("Failed to save edit"), vm.editState.value)
    }

    @Test
    fun `editPost session expiry signals sessionExpired`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(sessionExpiredApiClient(), this)
        vm.editPost(Post(id = 1L), "text")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EditState.Idle>(vm.editState.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `acknowledgeEditError clears the error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.editPost(Post(id = 1L), "text")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EditState.Error>(vm.editState.value)
        vm.acknowledgeEditError()
        assertIs<EditState.Idle>(vm.editState.value)
    }

    @Test
    fun `sendReply appends created post and transitions to Sent`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/reply.json")) replyResponseJson(id = 99L) else postsJson(1L)
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.sendReply(TopicId(42L), "My new reply")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Sent>(vm.replyState.value)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L, 99L), state.posts.map { it.id })
    }

    @Test
    fun `sendReply keeps hasMore so later pages stay reachable`() = runTest(UnconfinedTestDispatcher()) {
        // VM-B1: rebuilding Loaded from scratch dropped hasMore, hiding the rest of a long thread.
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/reply.json")) replyResponseJson(id = 99L) else postsPageJson(1, 2, 1L, 2L)
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<TopicDetailState.Loaded>(vm.state.value).hasMore)
        vm.sendReply(TopicId(42L), "My new reply")
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        // The reply is not placed yet: later pages are unloaded, and it belongs after them.
        assertEquals(listOf(1L, 2L), state.posts.map { it.id })
        assertTrue(state.hasMore)
        // The UI is told, so it can say the reply went out.
        assertEquals(ReplyState.Sent(offscreen = true), vm.replyState.value)
    }

    @Test
    fun `sendReply to a fully loaded topic is not marked offscreen`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/reply.json")) replyResponseJson(id = 99L) else postsPageJson(1, 1, 1L)
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.sendReply(TopicId(42L), "My new reply")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(ReplyState.Sent(offscreen = false), vm.replyState.value)
    }

    @Test
    fun `a reply sent while the last page loads is placed once that page lands`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(
                suspendableRoutingApiClient { url ->
                    when {
                        url.encodedPath.contains("/reply.json") -> replyResponseJson(id = 99L)
                        // The last page was read before the reply existed, so it lacks the reply.
                        url.parameters["page"] == "2" -> { gate.await(); postsPageJson(2, 2, 3L) }
                        else -> postsPageJson(1, 2, 1L, 2L)
                    }
                },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            vm.sendReply(TopicId(42L), "My new reply")
            // Let the reply finish while the page fetch is still held back.
            while (vm.replyState.value is ReplyState.Sending) kotlinx.coroutines.yield()
            assertEquals(ReplyState.Sent(offscreen = true), vm.replyState.value)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(listOf(1L, 2L, 3L, 99L), state.posts.map { it.id })
            assertFalse(state.hasMore)
            assertFalse(state.isLoadingMore)
        }

    @Test
    fun `a pending reply is not added twice when the last page already has it`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(
                suspendableRoutingApiClient { url ->
                    when {
                        url.encodedPath.contains("/reply.json") -> replyResponseJson(id = 99L)
                        url.parameters["page"] == "2" -> { gate.await(); postsPageJson(2, 2, 3L, 99L) }
                        else -> postsPageJson(1, 2, 1L, 2L)
                    }
                },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            vm.sendReply(TopicId(42L), "My new reply")
            while (vm.replyState.value is ReplyState.Sending) kotlinx.coroutines.yield()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(listOf(1L, 2L, 3L, 99L), state.posts.map { it.id })
        }

    @Test
    fun `a cancelled loadMore does not count as a failure`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val scope = kotlinx.coroutines.CoroutineScope(Job() + UnconfinedTestDispatcher(testScheduler))
        val vm = TopicDetailViewModel(
            suspendableRoutingApiClient { url ->
                if (url.parameters["page"] == "2") { gate.await(); postsPageJson(2, 2, 3L) }
                else postsPageJson(1, 2, 1L, 2L)
            },
            scope,
        )
        vm.load(TopicId(42L))
        awaitChildren(scope.coroutineContext[Job]!!)
        vm.loadMore()
        scope.coroutineContext[Job]!!.cancel()
        scope.coroutineContext[Job]!!.join()
        // The old catch treated the cancellation as an error and cleared the flag.
        // The scope is gone, so the state is left as it was.
        assertTrue(assertIs<TopicDetailState.Loaded>(vm.state.value).isLoadingMore)
    }

    @Test
    fun `a reply to a partly loaded topic lands last once the final page loads`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = inlineMockEngine { request ->
                val path = request.url.encodedPath
                val body = when {
                    path.contains("/reply.json") -> replyResponseJson(id = 99L)
                    // Keyed on the page parameter, never on arrival order.
                    request.url.parameters["page"] == "2" -> postsPageJson(2, 2, 3L, 99L)
                    else -> postsPageJson(1, 2, 1L, 2L)
                }
                respond(
                    body,
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val http = HttpClient(engine) {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true })
                }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(http, FakeFeedTokenStorage()), this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            vm.sendReply(TopicId(42L), "My new reply")
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(1L, 2L), assertIs<TopicDetailState.Loaded>(vm.state.value).posts.map { it.id })
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(listOf(1L, 2L, 3L, 99L), state.posts.map { it.id })
        }

    @Test
    fun `deletePost keeps hasMore so later pages stay reachable`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                when {
                    path.contains("/posts.json") -> postsPageJson(1, 2, 1L, 2L)
                    Regex("/forum_posts/\\d+$").containsMatchIn(path) -> "ok"
                    else -> TOKEN_PAGE_HTML
                }
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.deletePost((vm.state.value as TopicDetailState.Loaded).posts.last())
        awaitChildren(coroutineContext[Job]!!)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(listOf(1L), state.posts.map { it.id })
        assertTrue(state.hasMore)
    }

    @Test
    fun `sendReply ignores blank bodies`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.sendReply(TopicId(42L), "   ")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Idle>(vm.replyState.value)
    }

    @Test
    fun `sendReply trims whitespace before submitting`() = runTest(UnconfinedTestDispatcher()) {
        var sentBody: String? = null
        val engine = inlineMockEngine { request ->
            if (request.method == HttpMethod.Post) {
                sentBody = (request.body as io.ktor.client.request.forms.FormDataContent)
                    .formData["body"]
                respond(replyResponseJson(), HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            } else {
                respond(postsJson(1L), HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
        vm.sendReply(TopicId(42L), "  hello  ")
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("hello", sentBody)
    }

    @Test
    fun `sendReply failure keeps thread state and reports Error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/reply.json")) error("Simulated network error") else postsJson(1L, 2L)
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        vm.sendReply(TopicId(42L), "My new reply")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Error>(vm.replyState.value)
        val state = assertIs<TopicDetailState.Loaded>(vm.state.value)
        assertEquals(2, state.posts.size)
    }

    @Test
    fun `sendReply session expiry signals sessionExpired and returns to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(sessionExpiredApiClient(), this)
        vm.sendReply(TopicId(42L), "My new reply")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Idle>(vm.replyState.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    /**
     * Client whose reply POSTs suspend until [gate] completes (to interleave navigation
     * with an in-flight send); GETs serve a one-post thread whose post ID is the topic ID.
     */
    private fun gatedReplyApiClient(
        gate: CompletableDeferred<Unit>,
        postOutcome: suspend () -> String,
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            if (request.method == HttpMethod.Post) {
                gate.await()
                respond(postOutcome(), HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            } else {
                val topicId = Regex("""/topics/(\d+)/""").find(request.url.encodedPath)!!.groupValues[1].toLong()
                respond(postsJson(topicId), HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage())
    }

    @Test
    fun `a stale send failure does not surface an error on the new topic`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = TopicDetailViewModel(gatedReplyApiClient(gate, { error("late failure") }), this)
        vm.load(TopicId(42L))
        vm.sendReply(TopicId(42L), "typed before navigating")

        vm.load(TopicId(43L))
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<ReplyState.Idle>(vm.replyState.value)
    }

    @Test
    fun `a stale send session expiry still signals but leaves composer state alone`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = TopicDetailViewModel(
            gatedReplyApiClient(gate, { throw com.myhobbyislearning.fibersocial.auth.SessionExpiredException("expired") }),
            this,
        )
        vm.load(TopicId(42L))
        vm.sendReply(TopicId(42L), "typed before navigating")

        vm.load(TopicId(43L))
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertIs<ReplyState.Idle>(vm.replyState.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `a reply that succeeds while the thread is not loaded still reports Sent`() = runTest(UnconfinedTestDispatcher()) {
        // Topic failed to load (state = Error, composer visible is a UI concern); the
        // send itself succeeded on the server, so the composer must acknowledge it.
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/reply.json")) replyResponseJson(id = 99L) else error("load failed")
            },
            this,
        )
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        assertIs<TopicDetailState.Error>(vm.state.value)

        vm.sendReply(TopicId(42L), "still works")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Sent>(vm.replyState.value)
        assertIs<TopicDetailState.Error>(vm.state.value)
    }

    @Test
    fun `acknowledgeReplySent resets Sent to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/reply.json")) replyResponseJson() else postsJson(1L)
            },
            this,
        )
        vm.sendReply(TopicId(42L), "reply")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Sent>(vm.replyState.value)
        vm.acknowledgeReplySent()
        assertIs<ReplyState.Idle>(vm.replyState.value)
    }

    @Test
    fun `a second send while one is in flight issues exactly one request`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseFirst = CompletableDeferred<Unit>()
            val postCount = RequestCounter()
            // Gate only the reply POST, not the posts fetch — gating that would park
            // load() before it reaches Loaded and inflate the reply count this asserts on.
            val engine = inlineMockEngine { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath.endsWith("/reply.json")) {
                    postCount.increment()
                    releaseFirst.await()
                    respond(replyResponseJson(id = 99L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                } else {
                    respond(postsJson(1L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }

            vm.sendReply(TopicId(1L), "first")
            vm.sendReply(TopicId(1L), "second")
            releaseFirst.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, postCount.count)
        }

    @Test
    fun `a send that outlives its topic touches neither the new thread nor the composer`() =
        runTest(UnconfinedTestDispatcher()) {
            val releasePost = CompletableDeferred<Unit>()
            // Gate only the reply POST — the posts fetch must fall through so the thread
            // can reach Loaded.
            val engine = inlineMockEngine { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath.endsWith("/reply.json")) {
                    releasePost.await()
                    respond(replyResponseJson(id = 99L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                } else {
                    respond(postsJson(7L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            vm.sendReply(TopicId(1L), "late reply")

            // Navigate to another topic while the send is parked mid-flight.
            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releasePost.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // Topic 2's thread must not gain topic 1's reply, and the composer must
            // stay Idle rather than flashing a stale Sent (which would wipe a draft).
            val posts = (vm.state.value as TopicDetailState.Loaded).posts
            assertTrue(posts.none { it.id == 99L })
            assertIs<ReplyState.Idle>(vm.replyState.value)
        }

    @Test
    fun `a failed delete that outlives its topic shows no stale error dialog`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseDelete = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                when {
                    request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/") -> {
                        releaseDelete.await()
                        respond("nope", HttpStatusCode.Forbidden)
                    }
                    request.url.encodedPath == "/" ->
                        respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    else ->
                        respond(postsJson(7L), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.deletePost(victim)

            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releaseDelete.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // The failure belongs to topic 1; topic 2 must not pop its error dialog.
            assertIs<DeleteState.Idle>(vm.deleteState.value)
        }

    @Test
    fun `a successful delete that outlives its topic leaves the new thread untouched`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseDelete = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                when {
                    request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/") -> {
                        releaseDelete.await()
                        respond("ok", HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    }
                    request.url.encodedPath == "/" ->
                        respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    else ->
                        respond(postsJson(7L), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.deletePost(victim)

            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releaseDelete.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // The delete belongs to topic 1; topic 2's thread must keep all its posts.
            val posts = (vm.state.value as TopicDetailState.Loaded).posts
            assertTrue(posts.any { it.id == victim.id })
        }

    @Test
    fun `a delete that completes during a same-topic reload still applies`() =
        runTest(UnconfinedTestDispatcher()) {
            // Regression: load() used to bump topicGeneration on every call, including a
            // pull-to-refresh of the SAME topic — which silently discarded a delete/edit's
            // outcome (the coroutine's captured generation no longer matched by the time
            // it resolved), even though nothing about the topic actually changed.
            val releaseDelete = CompletableDeferred<Unit>()
            val loadCount = RequestCounter()
            val engine = inlineMockEngine { request ->
                when {
                    request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/") -> {
                        releaseDelete.await()
                        respond("ok", HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    }
                    // fetchAuthenticityToken() GETs the bare WWW_URL — Ktor reports that as
                    // an empty encodedPath, not "/".
                    request.url.encodedPath.isEmpty() ->
                        respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    else -> {
                        // The reload's response carries an extra post (99) not in the
                        // initial load's — a marker distinguishing "the refresh actually
                        // landed" from the initial Loaded value, which has identical shape
                        // otherwise and so can't be waited on via `it is Loaded` alone.
                        val ids = if (loadCount.increment() == 1) longArrayOf(7L) else longArrayOf(7L, 99L)
                        respond(postsJson(*ids), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                    }
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.deletePost(victim)

            // A pull-to-refresh of the SAME topic while the delete is still in flight.
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded && it.posts.any { p -> p.id == 99L } }

            releaseDelete.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<DeleteState.Idle>(vm.deleteState.value)
            val posts = (vm.state.value as TopicDetailState.Loaded).posts
            assertTrue(posts.none { it.id == victim.id })
        }

    @Test
    fun `an edit that outlives its topic touches neither the new thread nor the editor`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseEdit = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/")) {
                    releaseEdit.await()
                    respond(forumPostJson(id = 7L, body = "late edit", bodyHtml = "<p>late edit</p>"),
                        HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
                } else {
                    respond(postsJson(7L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.editPost(victim, "late edit")

            // Navigate to another topic while the edit is parked mid-flight.
            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releaseEdit.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // Topic 2's thread must not gain topic 1's edited body, and the editor
            // must stay Idle rather than flashing a stale Idle-from-elsewhere state.
            val posts = (vm.state.value as TopicDetailState.Loaded).posts
            assertTrue(posts.none { it.body == "late edit" })
            assertIs<EditState.Idle>(vm.editState.value)
        }

    @Test
    fun `a stale delete session expiry still signals but leaves delete state alone`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseDelete = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                when {
                    request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/") -> {
                        releaseDelete.await()
                        respond("", HttpStatusCode.Found,
                            headersOf(HttpHeaders.Location, "https://www.ravelry.com/account/login"))
                    }
                    request.url.host == "www.ravelry.com" ->
                        respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    else ->
                        respond(postsJson(7L), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.deletePost(victim)

            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releaseDelete.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<DeleteState.Idle>(vm.deleteState.value)
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `a stale edit failure does not surface an error on the new topic`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseEdit = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/")) {
                    releaseEdit.await()
                    respond("<html>down for maintenance</html>", HttpStatusCode.OK,
                        headersOf("Content-Type", "text/html"))
                } else {
                    respond(postsJson(7L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.editPost(victim, "late edit")

            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releaseEdit.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<EditState.Idle>(vm.editState.value)
        }

    @Test
    fun `a stale edit session expiry still signals but leaves editor state alone`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseEdit = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath.startsWith("/forum_posts/")) {
                    releaseEdit.await()
                    respond("", HttpStatusCode.Unauthorized)
                } else {
                    respond(postsJson(7L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            vm.state.first { it is TopicDetailState.Loaded }
            val victim = (vm.state.value as TopicDetailState.Loaded).posts.first()
            vm.editPost(victim, "late edit")

            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            releaseEdit.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<EditState.Idle>(vm.editState.value)
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `a delete that succeeds while the thread is not loaded leaves state alone`() =
        runTest(UnconfinedTestDispatcher()) {
            // Topic failed to load (state = Error); the delete itself succeeded on the
            // server, so it must not crash trying to update a thread that isn't Loaded.
            val fakePost = Post(id = 7L, bodyHtml = "<p>hi</p>", user = RavelryUser(username = Username("me")))
            val vm = TopicDetailViewModel(
                routingApiClient { path ->
                    when {
                        path.startsWith("/forum_posts/") -> "ok"
                        path.isEmpty() -> TOKEN_PAGE_HTML
                        else -> error("load failed")
                    }
                },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<TopicDetailState.Error>(vm.state.value)

            vm.deletePost(fakePost)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<DeleteState.Idle>(vm.deleteState.value)
            assertIs<TopicDetailState.Error>(vm.state.value)
        }

    @Test
    fun `an edit that succeeds while the thread is not loaded leaves state alone`() =
        runTest(UnconfinedTestDispatcher()) {
            val fakePost = Post(id = 7L, bodyHtml = "<p>hi</p>", user = RavelryUser(username = Username("me")))
            val vm = TopicDetailViewModel(
                routingApiClient { path ->
                    if (path.startsWith("/forum_posts/")) forumPostJson(id = 7L, body = "edited", bodyHtml = "<p>edited</p>")
                    else error("load failed")
                },
                this,
            )
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<TopicDetailState.Error>(vm.state.value)

            vm.editPost(fakePost, "edited")
            awaitChildren(coroutineContext[Job]!!)
            assertIs<EditState.Idle>(vm.editState.value)
            assertIs<TopicDetailState.Error>(vm.state.value)
        }

    @Test
    fun `load resets leftover edit and delete state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/forum_posts/")) error("boom") else postsJson(1L)
            },
            this,
        )
        vm.load(TopicId(1L))
        awaitChildren(coroutineContext[Job]!!)
        val post = (vm.state.value as TopicDetailState.Loaded).posts.first()
        vm.editPost(post, "new body")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<EditState.Error>(vm.editState.value)

        vm.load(TopicId(2L))
        assertIs<EditState.Idle>(vm.editState.value)
        assertIs<DeleteState.Idle>(vm.deleteState.value)
    }

    @Test
    fun `acknowledgeReplySent does not clear an Error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(errorApiClient(), this)
        vm.sendReply(TopicId(42L), "reply")
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReplyState.Error>(vm.replyState.value)
        vm.acknowledgeReplySent()
        assertIs<ReplyState.Error>(vm.replyState.value)
    }

    // --- Scroll position (issue #243) ---
    // Persisted as a plain field on the ViewModel — not Compose state — so it survives
    // TopicDetailScreen being torn down and recomposed (e.g. a project link's page shown
    // over it via FeedScreen's early-return branches).

    @Test
    fun `scrollPositionFor defaults to the top for a topic never recorded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        assertEquals(ScrollPosition.TOP, vm.scrollPositionFor(TopicId(999L)))
    }

    @Test
    fun `setScrollPosition then scrollPositionFor returns what was recorded`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.setScrollPosition(topicId = TopicId(42L), index = 7, offset = 130)
        assertEquals(ScrollPosition(index = 7, offset = 130), vm.scrollPositionFor(TopicId(42L)))
    }

    @Test
    fun `scroll positions for different topics do not clobber each other`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.setScrollPosition(topicId = TopicId(1L), index = 3, offset = 10)
        vm.setScrollPosition(topicId = TopicId(2L), index = 9, offset = 40)
        assertEquals(ScrollPosition(3, 10), vm.scrollPositionFor(TopicId(1L)))
        assertEquals(ScrollPosition(9, 40), vm.scrollPositionFor(TopicId(2L)))
    }

    // --- Reply draft kept across a profile or project page shown over the topic ---

    @Test
    fun `replyDraftFor is empty for a topic never typed in`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        assertEquals("", vm.replyDraftFor(TopicId(5L)))
    }

    @Test
    fun `reply drafts are kept per topic and do not leak into another topic`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.setReplyDraft(TopicId(1L), "for one")
        vm.setReplyDraft(TopicId(2L), "for two")
        assertEquals("for one", vm.replyDraftFor(TopicId(1L)))
        assertEquals("for two", vm.replyDraftFor(TopicId(2L)))
        assertEquals("", vm.replyDraftFor(TopicId(3L)))
    }

    @Test
    fun `an empty reply draft clears the stored one`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.setReplyDraft(TopicId(1L), "typed")
        vm.setReplyDraft(TopicId(1L), "")
        assertEquals("", vm.replyDraftFor(TopicId(1L)))
    }

    @Test
    fun `clearReplyDrafts forgets every reply draft`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.setReplyDraft(TopicId(1L), "one")
        vm.setReplyDraft(TopicId(2L), "two")
        vm.clearReplyDrafts()
        assertEquals("", vm.replyDraftFor(TopicId(1L)))
        assertEquals("", vm.replyDraftFor(TopicId(2L)))
    }

    @Test
    fun `resetSession forgets every reply draft`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(routingApiClient { postsJson(1L) }, this)
        vm.setReplyDraft(TopicId(1L), "typed")
        vm.resetSession()
        assertEquals("", vm.replyDraftFor(TopicId(1L)))
    }

    // --- Report a post (issue #409) ---

    /**
     * What `/forum_posts/{id}/prepare_flag` injects — the form names its own action and
     * fields, and the client replays them verbatim (issue #467).
     */
    private val flagFormHtml = """
        <form id="new_flag" action="/flaggings" method="post">
        <input name="authenticity_token" type="hidden" value="tok-flag">
        <input name="flag[flaggable_id]" type="hidden" value="1">
        <select name="flag[code]">
        <option value="off_topic">Off topic</option>
        <option value="spam">Spam</option>
        </select>
        <textarea name="flag[comment]"></textarea>
        <input type="checkbox" name="flag[escalate]" value="1">
        </form>
    """.trimIndent()

    private fun reportRoutingClient(flagFormResponds: String = flagFormHtml) = routingApiClient { path ->
        when {
            path.contains("/posts.json") -> postsJson(1L, 2L)
            path.contains("prepare_flag") -> flagFormResponds
            else -> TOKEN_PAGE_HTML
        }
    }

    private val reportedPost = Post(id = 1L, user = RavelryUser(username = Username("someone")))

    /**
     * [reportRoutingClient] with the flag-form GET parked on [releaseForm] and/or the flag
     * POST parked on [releaseSubmit] until the test completes them. MockEngine responds on
     * its own thread, so any assertion about a mid-flight state (LoadingForm, submitting)
     * made between launching the call and [awaitChildren] races the response landing —
     * a CI-only flake on a fast machine unless the response is held until after the assert.
     */
    private fun gatedReportClient(
        releaseForm: CompletableDeferred<Unit>? = null,
        releaseSubmit: CompletableDeferred<Unit>? = null,
        onFlagPost: () -> Unit = {},
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.contains("/flag") && request.method == HttpMethod.Post -> {
                    onFlagPost()
                    releaseSubmit?.await()
                    respond("", HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "/discuss/some-group/1"))
                }
                path.contains("prepare_flag") -> {
                    releaseForm?.await()
                    respond(flagFormHtml, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                }
                path.contains("/posts.json") ->
                    respond(postsJson(1L, 2L), HttpStatusCode.OK,
                        headersOf("Content-Type", ContentType.Application.Json.toString()))
                else -> respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
            }
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(httpClient, FakeFeedTokenStorage())
    }

    @Test
    fun `openReportDialog fetches the flag form and transitions to Ready`() = runTest(UnconfinedTestDispatcher()) {
        val releaseForm = CompletableDeferred<Unit>()
        val vm = TopicDetailViewModel(gatedReportClient(releaseForm = releaseForm), this)
        vm.openReportDialog(reportedPost)
        assertIs<ReportState.LoadingForm>(vm.reportState.value)
        releaseForm.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        val ready = assertIs<ReportState.Ready>(vm.reportState.value)
        assertEquals(reportedPost, ready.post)
        assertEquals(listOf("off_topic", "spam"), ready.form.reasons.map { it.id })
        assertTrue(ready.form.supportsEscalate)
        assertFalse(ready.submitting)
    }

    @Test
    fun `openReportDialog for a second post discards the first post's late form response`() =
        runTest(UnconfinedTestDispatcher()) {
            // Distinct from the topic-switch guard: same topic, but the dialog was
            // reopened for a different post before the first post's fetch landed — the
            // stale response must not clobber the second post's dialog with the first
            // post's form/data.
            val releaseFirstForm = CompletableDeferred<Unit>()
            val releaseSecondForm = CompletableDeferred<Unit>()
            val secondPost = Post(id = 2L, user = RavelryUser(username = Username("someone-else")))
            // Keyed on the POST ID in the URL, not on an arrival counter. Both requests
            // are deliberately in flight at once, so "first to reach this handler" is not
            // guaranteed to be the first post's — and a `formFetches++` shared between two
            // concurrent engine coroutines is a plain non-atomic read-modify-write that
            // can hand both of them the same number. Either way the deferreds get paired
            // to the wrong requests, releasing the SECOND one completes the FIRST post's
            // fetch, and the assertion below fails as though the stale-response guard were
            // broken when it is fine and only the fixture mis-paired. Intrinsic pairing
            // removes both races (issue #501).
            val releases = mapOf(
                reportedPost.id to releaseFirstForm,
                secondPost.id to releaseSecondForm,
            )
            val engine = inlineMockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.contains("prepare_flag") -> {
                        val postId = path.substringAfter("/forum_posts/")
                            .substringBefore("/")
                            .toLong()
                        releases.getValue(postId).await()
                        respond(flagFormHtml, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    }
                    path.contains("/posts.json") ->
                        respond(postsJson(1L), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                    else -> respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            val ownerJob = coroutineContext[Job]!!

            // MockEngine responds off the calling coroutine, so "release both, then await
            // everything" races which response actually lands last (see gatedReportClient's
            // own doc comment on this class of flake). Track each call's own child job and
            // join it individually instead, so the ordering below is deterministic rather
            // than incidentally correct.
            val beforeFirst = ownerJob.children.toList()
            vm.openReportDialog(reportedPost)
            assertIs<ReportState.LoadingForm>(vm.reportState.value)
            val firstJob = ownerJob.children.toList().first { it !in beforeFirst }

            val beforeSecond = ownerJob.children.toList()
            vm.openReportDialog(secondPost)
            // The state flips synchronously to the new post — before its own fetch has
            // even started, let alone completed.
            assertEquals(secondPost, assertIs<ReportState.LoadingForm>(vm.reportState.value).post)
            val secondJob = ownerJob.children.toList().first { it !in beforeSecond }

            // Let the SECOND (current) request land first, confirming it's showing.
            releaseSecondForm.complete(Unit)
            secondJob.join()
            assertEquals(secondPost, assertIs<ReportState.Ready>(vm.reportState.value).post)

            // The stale first request landing afterwards must not clobber it.
            releaseFirstForm.complete(Unit)
            firstJob.join()
            assertEquals(secondPost, assertIs<ReportState.Ready>(vm.reportState.value).post)
        }

    @Test
    fun `openReportDialog failure reports LoadError without losing the post`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(
            routingApiClient { path ->
                if (path.contains("/posts.json")) postsJson(1L) else error("Simulated flag-form failure")
            },
            this,
        )
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        val loadError = assertIs<ReportState.LoadError>(vm.reportState.value)
        assertEquals(reportedPost, loadError.post)
        assertEquals("Simulated flag-form failure", loadError.message)
    }

    @Test
    fun `a cancelled deletePost is not misreported as an error`() =
        runTest(UnconfinedTestDispatcher()) {
            // The path #419 item 2 actually fixed: the PLAIN runPostOp ops (sendReply/
            // deletePost/editPost) had no CancellationException rethrow before the
            // refactor, so cancelling a delete mid-flight (user backs out, scope torn
            // down) flipped deleteState to Error("Job was cancelled"). The report ops
            // always had a local rethrow — this test pins the newly-central one on a
            // path that was genuinely broken.
            val releaseDelete = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                when {
                    request.url.encodedPath.contains("/forum_posts/") -> {
                        releaseDelete.await()
                        respond("", HttpStatusCode.Found,
                            headersOf(HttpHeaders.Location, "/discuss/some-group/1"))
                    }
                    else -> respond(TOKEN_PAGE_HTML, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            val ownerJob = coroutineContext[Job]!!
            val before = ownerJob.children.toList()
            vm.deletePost(reportedPost)
            assertIs<DeleteState.Deleting>(vm.deleteState.value)
            val deleteJob = ownerJob.children.toList().first { it !in before }

            deleteJob.cancel()
            deleteJob.join()
            releaseDelete.complete(Unit)
            assertIs<DeleteState.Deleting>(vm.deleteState.value)
        }

    @Test
    fun `a cancelled report-form fetch is not misreported as LoadError`() =
        runTest(UnconfinedTestDispatcher()) {
            // Note: the report ops already rethrew CancellationException locally before
            // the refactor — this pins that the SHARED runPostOp path preserves it.
            val releaseForm = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(gatedReportClient(releaseForm = releaseForm), this)
            val ownerJob = coroutineContext[Job]!!
            val before = ownerJob.children.toList()
            vm.openReportDialog(reportedPost)
            assertIs<ReportState.LoadingForm>(vm.reportState.value)
            val fetchJob = ownerJob.children.toList().first { it !in before }

            fetchJob.cancel()
            fetchJob.join()
            // Unblock the parked MockEngine handler so nothing lingers after the test.
            releaseForm.complete(Unit)
            assertIs<ReportState.LoadingForm>(vm.reportState.value)
        }

    @Test
    fun `openReportDialog session expiry signals sessionExpired and resets to Idle`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = TopicDetailViewModel(sessionExpiredApiClient(), this)
            vm.openReportDialog(reportedPost)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<ReportState.Idle>(vm.reportState.value)
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `submitReport success transitions to Sent`() = runTest(UnconfinedTestDispatcher()) {
        val releaseSubmit = CompletableDeferred<Unit>()
        val vm = TopicDetailViewModel(gatedReportClient(releaseSubmit = releaseSubmit), this)
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        vm.submitReport("spam", escalate = false)
        assertTrue((vm.reportState.value as ReportState.Ready).submitting)
        releaseSubmit.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReportState.Sent>(vm.reportState.value)
    }

    @Test
    fun `submitReport validation failure keeps Ready with an error and clears submitting`() =
        runTest(UnconfinedTestDispatcher()) {
            // The GET (form fetch) and POST (submission) share a path, so — unlike
            // reportRoutingClient's other uses above — this needs to distinguish them by
            // method: the GET must still return a parseable form, only the POST rejects.
            val engine = inlineMockEngine { request ->
                val path = request.url.encodedPath
                val body = when {
                    path.contains("/posts.json") -> postsJson(1L)
                    path.contains("/flag") && request.method == HttpMethod.Post ->
                        """<ul class="brief_error_messages"><li>Reason is required</li></ul>"""
                    path.contains("prepare_flag") -> flagFormHtml
                    else -> TOKEN_PAGE_HTML
                }
                respond(
                    body,
                    HttpStatusCode.UnprocessableEntity.takeIf {
                        path.contains("/flag") && request.method == HttpMethod.Post
                    } ?: HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Text.Html.toString()),
                )
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.openReportDialog(reportedPost)
            awaitChildren(coroutineContext[Job]!!)
            vm.submitReport("spam", escalate = false)
            awaitChildren(coroutineContext[Job]!!)
            val ready = assertIs<ReportState.Ready>(vm.reportState.value)
            assertFalse(ready.submitting)
            assertEquals("Reason is required", ready.error)
        }

    @Test
    fun `submitReport session expiry after a prior validation error does not resurface the stale error`() =
        runTest(UnconfinedTestDispatcher()) {
            // A retry after a validation failure that then hits session expiry must not
            // show the FIRST attempt's stale error alongside the (unrelated) session
            // expiry — the two are different failures.
            val posts = RequestCounter()
            val engine = inlineMockEngine { request ->
                val path = request.url.encodedPath
                if (path.contains("/flag") && request.method == HttpMethod.Post) {
                    if (posts.increment() == 1) {
                        return@inlineMockEngine respond(
                            """<ul class="brief_error_messages"><li>Reason is required</li></ul>""",
                            HttpStatusCode.UnprocessableEntity,
                            headersOf("Content-Type", ContentType.Text.Html.toString()),
                        )
                    }
                    throw SessionExpiredException("Session expired")
                }
                val body = when {
                    path.contains("/posts.json") -> postsJson(1L)
                    path.contains("prepare_flag") -> flagFormHtml
                    else -> TOKEN_PAGE_HTML
                }
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.openReportDialog(reportedPost)
            awaitChildren(coroutineContext[Job]!!)
            vm.submitReport("spam", escalate = false)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("Reason is required", assertIs<ReportState.Ready>(vm.reportState.value).error)

            vm.submitReport("spam", escalate = false)
            awaitChildren(coroutineContext[Job]!!)
            val ready = assertIs<ReportState.Ready>(vm.reportState.value)
            assertFalse(ready.submitting)
            assertNull(ready.error)
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `submitReport session expiry signals sessionExpired and clears submitting`() =
        runTest(UnconfinedTestDispatcher()) {
            // Fetching the form succeeds normally; only the POST that submits it expires —
            // distinct from openReportDialog's own session-expiry test above.
            val engine = inlineMockEngine { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath.contains("/flag")) {
                    throw SessionExpiredException("Session expired")
                }
                val body = when {
                    request.url.encodedPath.contains("/posts.json") -> postsJson(1L)
                    request.url.encodedPath.contains("prepare_flag") -> flagFormHtml
                    else -> TOKEN_PAGE_HTML
                }
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Text.Html.toString()))
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.openReportDialog(reportedPost)
            awaitChildren(coroutineContext[Job]!!)
            vm.submitReport("spam", escalate = false)
            awaitChildren(coroutineContext[Job]!!)
            val ready = assertIs<ReportState.Ready>(vm.reportState.value)
            assertFalse(ready.submitting)
            // Not a validation failure: the pre-submit error clear must stick, not fall
            // back to whatever `ready.error` held before this submission started.
            assertNull(ready.error)
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `submitReport failure with a generic exception keeps Ready with an error`() =
        runTest(UnconfinedTestDispatcher()) {
            // Distinct from the ValidationFailed-result and SessionExpiredException paths
            // above: an ordinary thrown exception (e.g. a network failure) from flagPost.
            val engine = inlineMockEngine { request ->
                when {
                    request.method == HttpMethod.Post && request.url.encodedPath.contains("/flag") ->
                        error("Simulated network failure")
                    request.url.encodedPath.contains("/posts.json") ->
                        respond(postsJson(1L), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                    else -> respond(flagFormHtml, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.openReportDialog(reportedPost)
            awaitChildren(coroutineContext[Job]!!)
            vm.submitReport("spam", escalate = false)
            awaitChildren(coroutineContext[Job]!!)
            val ready = assertIs<ReportState.Ready>(vm.reportState.value)
            assertFalse(ready.submitting)
            assertEquals("Simulated network failure", ready.error)
        }

    @Test
    fun `a report submission that outlives its topic leaves the new topic's dialog untouched`() =
        runTest(UnconfinedTestDispatcher()) {
            // Mirrors "a successful delete that outlives its topic leaves the new thread
            // untouched": switching topics mid-submit must not resurrect (or clobber) a
            // report dialog for a post that's no longer on screen.
            val releaseSubmit = CompletableDeferred<Unit>()
            val engine = inlineMockEngine { request ->
                when {
                    request.method == HttpMethod.Post && request.url.encodedPath.contains("/flag") -> {
                        releaseSubmit.await()
                        respond("", HttpStatusCode.Found,
                            headersOf(HttpHeaders.Location, "/discuss/some-group/1"))
                    }
                    request.url.encodedPath.contains("prepare_flag") ->
                        respond(flagFormHtml, HttpStatusCode.OK, headersOf("Content-Type", "text/html"))
                    else ->
                        respond(postsJson(1L), HttpStatusCode.OK,
                            headersOf("Content-Type", ContentType.Application.Json.toString()))
                }
            }
            val httpClient = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            val vm = TopicDetailViewModel(RavelryApiClient(httpClient, FakeFeedTokenStorage()), this)
            vm.load(TopicId(1L))
            awaitChildren(coroutineContext[Job]!!)
            vm.openReportDialog(reportedPost)
            awaitChildren(coroutineContext[Job]!!)
            vm.submitReport("spam", escalate = false)

            vm.load(TopicId(2L))
            vm.state.first { it is TopicDetailState.Loaded }
            // load(2L) already reset reportState to Idle synchronously; assert that BEFORE
            // releasing the stale submission below (awaiting all children while it's still
            // parked on releaseSubmit would deadlock this test).
            assertIs<ReportState.Idle>(vm.reportState.value)
            releaseSubmit.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            // The stale submission landing afterwards must not resurrect it as Sent.
            assertIs<ReportState.Idle>(vm.reportState.value)
        }

    @Test
    fun `submitReport is a no-op unless the dialog is Ready`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(reportRoutingClient(), this)
        vm.submitReport("spam", escalate = false)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReportState.Idle>(vm.reportState.value)
    }

    @Test
    fun `submitReport ignores a second call while already submitting`() = runTest(UnconfinedTestDispatcher()) {
        val releaseSubmit = CompletableDeferred<Unit>()
        val flagPosts = RequestCounter()
        val vm = TopicDetailViewModel(
            gatedReportClient(releaseSubmit = releaseSubmit, onFlagPost = { flagPosts.increment() }),
            this,
        )
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        vm.submitReport("spam", escalate = false)
        // The first submission is parked on releaseSubmit, so it's still in flight here —
        // a second call must be dropped, not queued or sent.
        vm.submitReport("off_topic", escalate = true)
        releaseSubmit.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReportState.Sent>(vm.reportState.value)
        assertEquals(1, flagPosts.count)
    }

    @Test
    fun `dismissReport resets to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(reportRoutingClient(), this)
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        vm.dismissReport()
        assertIs<ReportState.Idle>(vm.reportState.value)
    }

    @Test
    fun `dismissReport during the form fetch discards the late response instead of resurrecting the dialog`() =
        runTest(UnconfinedTestDispatcher()) {
            val releaseForm = CompletableDeferred<Unit>()
            val vm = TopicDetailViewModel(gatedReportClient(releaseForm = releaseForm), this)
            vm.openReportDialog(reportedPost)
            assertIs<ReportState.LoadingForm>(vm.reportState.value)
            vm.dismissReport()
            assertIs<ReportState.Idle>(vm.reportState.value)
            releaseForm.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            // The fetch that was in flight when the user dismissed the dialog must not
            // reopen it once it finally completes.
            assertIs<ReportState.Idle>(vm.reportState.value)
        }

    @Test
    fun `dismissReport is a no-op while a submission is in flight`() = runTest(UnconfinedTestDispatcher()) {
        val releaseSubmit = CompletableDeferred<Unit>()
        val vm = TopicDetailViewModel(gatedReportClient(releaseSubmit = releaseSubmit), this)
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        vm.submitReport("spam", escalate = false)
        // The submission is parked on releaseSubmit, so it's genuinely in flight here.
        vm.dismissReport()
        assertTrue(assertIs<ReportState.Ready>(vm.reportState.value).submitting)
        releaseSubmit.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        // The submission still completed to Sent — dismissReport must not have
        // interrupted it or forced it back to Idle mid-flight.
        assertIs<ReportState.Sent>(vm.reportState.value)
    }

    @Test
    fun `acknowledgeReportSent resets Sent back to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(reportRoutingClient(), this)
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        vm.submitReport("spam", escalate = false)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReportState.Sent>(vm.reportState.value)
        vm.acknowledgeReportSent()
        assertIs<ReportState.Idle>(vm.reportState.value)
    }

    @Test
    fun `acknowledgeReportSent does not clear a Ready state`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(reportRoutingClient(), this)
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        vm.acknowledgeReportSent()
        assertIs<ReportState.Ready>(vm.reportState.value)
    }

    @Test
    fun `loading a different topic resets an open report dialog`() = runTest(UnconfinedTestDispatcher()) {
        val vm = TopicDetailViewModel(reportRoutingClient(), this)
        vm.load(TopicId(1L))
        awaitChildren(coroutineContext[Job]!!)
        vm.openReportDialog(reportedPost)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ReportState.Ready>(vm.reportState.value)

        vm.load(TopicId(2L))
        assertIs<ReportState.Idle>(vm.reportState.value)
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TopicDetailViewModelRefreshTest {
    private fun vmWith(gate: RequestGate, scope: kotlinx.coroutines.CoroutineScope) = TopicDetailViewModel(
        gatedApiClient(gate, ContentType.Application.Json) { postsJson(1L, 2L) },
        scope,
    )

    @Test
    fun `a refresh keeps the loaded posts with refreshing set until the new result lands`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            val before = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertFalse(before.refreshing)

            gate.hold = CompletableDeferred()
            vm.load(TopicId(42L), refresh = true)
            yield()
            val during = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertTrue(during.refreshing)
            assertEquals(listOf(1L, 2L), during.posts.map { it.id })

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val after = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertFalse(after.refreshing)
            assertEquals(listOf(1L, 2L), after.posts.map { it.id })
        }

    @Test
    fun `a load that is not a refresh drops the loaded posts for Loading`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            gate.hold = CompletableDeferred()
            vm.load(TopicId(42L))
            yield()
            assertIs<TopicDetailState.Loading>(vm.state.value)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a refresh that names a different topic shows Loading and not the old thread`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            gate.hold = CompletableDeferred()
            vm.load(TopicId(43L), refresh = true)
            yield()
            assertIs<TopicDetailState.Loading>(vm.state.value)

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `loadMore does nothing while a refresh is in flight`() = runTest(UnconfinedTestDispatcher()) {
        val gate = RequestGate()
        val requests = RequestCounter()
        val client = gatedApiClient(gate, ContentType.Application.Json) {
            requests.increment()
            postsPageJson(page = 1, pageCount = 3, 1L, 2L)
        }
        val vm = TopicDetailViewModel(client, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<TopicDetailState.Loaded>(vm.state.value).hasMore)

        gate.hold = CompletableDeferred()
        vm.load(TopicId(42L), refresh = true)
        yield()
        val countBefore = requests.count
        vm.loadMore()
        assertFalse(assertIs<TopicDetailState.Loaded>(vm.state.value).isLoadingMore)

        gate.hold!!.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(countBefore + 1, requests.count)
    }

    @Test
    fun `a failed refresh shows the error and a retry puts the stale thread back under the spinner`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            gate.failing = true
            vm.load(TopicId(42L), refresh = true)
            awaitChildren(coroutineContext[Job]!!)
            val error = assertIs<TopicDetailState.Error>(vm.state.value)
            assertEquals(listOf(1L, 2L), error.stale?.posts?.map { it.id })
            assertEquals(false, error.stale?.refreshing)

            gate.failing = false
            gate.hold = CompletableDeferred()
            vm.load(TopicId(42L), refresh = true)
            yield()
            val retrying = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertTrue(retrying.refreshing)
            assertEquals(listOf(1L, 2L), retrying.posts.map { it.id })

            gate.hold!!.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertFalse(assertIs<TopicDetailState.Loaded>(vm.state.value).refreshing)
        }

    @Test
    fun `an error from a load that is not a refresh keeps no stale thread`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val vm = vmWith(gate, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            gate.failing = true
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)
            assertNull(assertIs<TopicDetailState.Error>(vm.state.value).stale)
        }

    @Test
    fun `a failed refresh of an old topic does not put its thread into the next topic`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = RequestGate()
            val client = gatedApiClient(gate, ContentType.Application.Json) { path ->
                if (path.contains("/43/")) postsJson(7L, 8L) else postsJson(1L, 2L)
            }
            val vm = TopicDetailViewModel(client, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            // Topic 42 refreshes on a bad network: its request hangs.
            val hangA = CompletableDeferred<Unit>()
            gate.hold = hangA
            vm.load(TopicId(42L), refresh = true)
            yield()

            // The user opens topic 43, which loads.
            gate.hold = null
            vm.load(TopicId(43L))
            vm.state.first { it is TopicDetailState.Loaded }
            assertEquals(listOf(7L, 8L), assertIs<TopicDetailState.Loaded>(vm.state.value).posts.map { it.id })

            // Topic 42's request now fails. It must not touch topic 43's state.
            gate.failing = true
            hangA.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            gate.failing = false

            val hangB = CompletableDeferred<Unit>()
            gate.hold = hangB
            vm.load(TopicId(43L), refresh = true)
            yield()
            val during = vm.state.value
            if (during is TopicDetailState.Loaded) {
                assertEquals(listOf(7L, 8L), during.posts.map { it.id })
            } else {
                assertIs<TopicDetailState.Loading>(during)
            }
            hangB.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(7L, 8L), assertIs<TopicDetailState.Loaded>(vm.state.value).posts.map { it.id })
        }

    @Test
    fun `a loadMore in flight before a refresh does not append onto the fresh first page`() =
        runTest(UnconfinedTestDispatcher()) {
            val releasePage2 = CompletableDeferred<Unit>()
            val page2Requested = CompletableDeferred<Unit>()
            // MockEngine runs the handler on its own threads, not the test's: a plain list lost
            // appends when two requests overlapped.
            val pagesServed = Channel<Int>(Channel.UNLIMITED)
            val engine = inlineMockEngine { request ->
                val page = request.url.parameters["page"]?.toInt() ?: 1
                pagesServed.trySend(page)
                if (page == 2) {
                    page2Requested.complete(Unit)
                    releasePage2.await()
                }
                respond(
                    content = if (page == 2) postsPageJson(2, 3, 3L, 4L) else postsPageJson(1, 3, 1L, 2L),
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val client = RavelryApiClient(
                HttpClient(engine) {
                    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
                },
                FakeFeedTokenStorage(),
            )
            val vm = TopicDetailViewModel(client, this)
            vm.load(TopicId(42L))
            awaitChildren(coroutineContext[Job]!!)

            // Page 2 is on its way; then the user pulls to refresh and page 1 lands again.
            vm.loadMore()
            // The handler runs off the test thread: refresh only once page 2 is really in
            // flight, so the order of the two requests is fixed.
            page2Requested.await()
            vm.load(TopicId(42L), refresh = true)
            // Wait until the refresh has landed: only then is the old page 2 not caught by the
            // refreshing guard.
            vm.state.first { it is TopicDetailState.Loaded && !it.refreshing && !it.isLoadingMore }
            assertEquals(listOf(1L, 2L), assertIs<TopicDetailState.Loaded>(vm.state.value).posts.map { it.id })

            // The old page 2 lands after the refresh: it belongs to the old thread.
            releasePage2.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            val served = generateSequence { pagesServed.tryReceive().getOrNull() }.toList()
            assertEquals(listOf(1, 2, 1), served)
            val after = assertIs<TopicDetailState.Loaded>(vm.state.value)
            assertEquals(listOf(1L, 2L), after.posts.map { it.id })
            assertFalse(after.isLoadingMore)
        }

    @Test
    fun `the refreshing flag is set before the fetch can run`() = runTest(kotlinx.coroutines.test.StandardTestDispatcher()) {
        val gate = RequestGate()
        val vm = vmWith(gate, this)
        vm.load(TopicId(42L))
        awaitChildren(coroutineContext[Job]!!)

        vm.load(TopicId(42L), refresh = true)
        // The coroutine has not started: the screen must already show the spinner.
        assertTrue(assertIs<TopicDetailState.Loaded>(vm.state.value).refreshing)
        awaitChildren(coroutineContext[Job]!!)
    }
}
