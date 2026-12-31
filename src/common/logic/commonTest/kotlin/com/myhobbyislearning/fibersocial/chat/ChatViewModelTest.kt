package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private val page = "<html><body>$CHAT_PAGE_HISTORY_HTML$CHAT_PAGE_INPUT_HTML$CHAT_PAGE_SIDEBAR_HTML" +
        "</body></html>"

    private fun client(engine: MockEngine) = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())

    /**
     * An engine that answers on the test scheduler. Without it MockEngine answers on its own
     * threads, so two requests in flight reach the handler in any order and the shared `calls`
     * counters of the tests below race.
     */
    private fun TestScope.engine(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = MockEngine(
        MockEngineConfig().apply {
            dispatcher = pinToTestScheduler()
            addHandler(handler)
        },
    )

    private fun MockRequestHandleScope.html(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))

    private fun clientFor(body: String = page, status: HttpStatusCode = HttpStatusCode.OK) =
        client(inlineMockEngine { html(body, status) })

    private val emptyRoom = "<html><body><div id=\"talk_messages\"></div>$CHAT_PAGE_INPUT_HTML</body></html>"

    @Test
    fun `initial state is Loading`() = runTest(UnconfinedTestDispatcher()) {
        assertIs<ChatState.Loading>(ChatViewModel(clientFor(), this).state.value)
    }

    @Test
    fun `load publishes the history lines oldest first`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor(), this)
        vm.load(25058)
        awaitChildren(coroutineContext[Job]!!)
        val loaded = assertIs<ChatState.Loaded>(vm.state.value)
        assertEquals(25058L, loaded.history.chatId)
        assertTrue(loaded.history.messages.isNotEmpty())
        assertEquals(loaded.history.messages.map { it.id }.sorted(), loaded.history.messages.map { it.id })
        assertEquals(false, loaded.refreshing)
    }

    @Test
    fun `an empty room is a loaded state with no lines`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor(emptyRoom), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<ChatState.Loaded>(vm.state.value).history.messages.isEmpty())
    }

    @Test
    fun `a missing chat page shows the unavailable text`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor("gone", HttpStatusCode.NotFound), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(ChatViewModel.CHAT_UNAVAILABLE_MESSAGE, assertIs<ChatState.Error>(vm.state.value).message)
        assertEquals("Chat isn't available right now", ChatViewModel.CHAT_UNAVAILABLE_MESSAGE)
    }

    @Test
    fun `a page that is no chat page shows the unavailable text`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor("<html><body>hello</body></html>"), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(ChatViewModel.CHAT_UNAVAILABLE_MESSAGE, assertIs<ChatState.Error>(vm.state.value).message)
    }

    @Test
    fun `a 403 is an error and never session expiry`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor("no", HttpStatusCode.Forbidden), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        // Session expiry would leave the state at Loading: an Error is not expiry.
        assertEquals(ChatViewModel.CHAT_FORBIDDEN_MESSAGE, assertIs<ChatState.Error>(vm.state.value).message)
    }

    @Test
    fun `a network failure shows the generic load error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(client(inlineMockEngine { throw Exception("offline") }), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(ChatViewModel.CHAT_LOAD_FAILED_MESSAGE, assertIs<ChatState.Error>(vm.state.value).message)
    }

    @Test
    fun `session expiry signals and stays in Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor("no", HttpStatusCode.Unauthorized), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ChatState.Loading>(vm.state.value)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
    }

    @Test
    fun `a cancelled load is not shown as an error`() = runTest(UnconfinedTestDispatcher()) {
        val started = CompletableDeferred<Unit>()
        val job = Job()
        val vm = ChatViewModel(
            client(MockEngine { started.complete(Unit); awaitCancellation() }),
            CoroutineScope(coroutineContext + job),
        )
        vm.load(1)
        started.await()
        job.cancel()
        job.join()
        assertIs<ChatState.Loading>(vm.state.value)
    }

    @Test
    fun `a refresh keeps the lines on screen with the spinner`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val vm = ChatViewModel(client(engine { if (++calls > 1) gate.await(); html(page) }), this)
        vm.load(25058)
        awaitChildren(coroutineContext[Job]!!)
        val first = assertIs<ChatState.Loaded>(vm.state.value)
        vm.load(25058, refresh = true)
        val during = assertIs<ChatState.Loaded>(vm.state.value)
        assertEquals(true, during.refreshing)
        assertEquals(first.history, during.history)
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(false, assertIs<ChatState.Loaded>(vm.state.value).refreshing)
    }

    @Test
    fun `a failed refresh shows the error and keeps the stale lines for the retry`() =
        runTest(UnconfinedTestDispatcher()) {
            var fail = false
            val retryGate = CompletableDeferred<Unit>()
            var held = false
            val vm = ChatViewModel(
                client(
                    engine {
                        if (held) retryGate.await()
                        if (fail) html("x", HttpStatusCode.NotFound) else html(page)
                    },
                ),
                this,
            )
            vm.load(25058)
            awaitChildren(coroutineContext[Job]!!)
            fail = true
            vm.load(25058, refresh = true)
            awaitChildren(coroutineContext[Job]!!)
            val error = assertIs<ChatState.Error>(vm.state.value)
            assertTrue(error.stale != null)
            fail = false
            held = true
            vm.load(25058, refresh = true)
            assertEquals(true, assertIs<ChatState.Loaded>(vm.state.value).refreshing)
            retryGate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    @Test
    fun `a refresh never shows the lines of another room`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val vm = ChatViewModel(client(engine { if (++calls > 1) gate.await(); html(page) }), this)
        vm.load(25058)
        awaitChildren(coroutineContext[Job]!!)
        vm.load(7, refresh = true)
        assertIs<ChatState.Loading>(vm.state.value)
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(7L, assertIs<ChatState.Loaded>(vm.state.value).history.chatId)
    }

    @Test
    fun `an older load that ends late does not replace a newer result`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val vm = ChatViewModel(
            client(engine { if (++calls == 1) { gate.await(); html(emptyRoom) } else html(page) }),
            this,
        )
        vm.load(1)
        vm.load(1)
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(assertIs<ChatState.Loaded>(vm.state.value).history.messages.isNotEmpty())
    }

    @Test
    fun `a reset drops the history and ignores a load still in flight`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val vm = ChatViewModel(client(engine { gate.await(); html(page) }), this)
        vm.load(25058)
        vm.resetSession()
        gate.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertIs<ChatState.Loading>(vm.state.value)
    }

    @Test
    fun `each failure is a new value`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(clientFor("x", HttpStatusCode.NotFound), this)
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        val first = vm.state.value
        vm.load(1)
        awaitChildren(coroutineContext[Job]!!)
        assertNotEquals(first, vm.state.value)
    }
}
