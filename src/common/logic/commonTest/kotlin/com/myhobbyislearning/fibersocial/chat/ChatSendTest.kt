package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.TOKEN_PAGE_HTML
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/** Sending a chat line: the request shape, each error, and the view model's send state. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatSendTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private class Sent(val method: HttpMethod, val url: String, val form: Map<String, String>)

    private val page = "<html><body>$CHAT_PAGE_HISTORY_HTML$CHAT_PAGE_INPUT_HTML$CHAT_PAGE_SIDEBAR_HTML</body></html>"

    private fun MockRequestHandleScope.html(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))

    /** Serves the token page, the history page and a `/talk` that answers [talk]. */
    private fun engine(
        sent: com.myhobbyislearning.fibersocial.testing.RequestRecorder<Sent> = requestRecorder(),
        talk: MockRequestHandleScope.() -> io.ktor.client.request.HttpResponseData = { html(" ") },
    ) = inlineMockEngine { request ->
        when (request.url.encodedPath) {
            "", "/" -> html(TOKEN_PAGE_HTML)
            "/chats/7/talk" -> {
                val form = (request.body as FormDataContent).formData
                sent += Sent(
                    request.method,
                    request.url.toString(),
                    form.names().associateWith { form[it].orEmpty() },
                )
                talk()
            }
            else -> html(page)
        }
    }

    private fun client(engine: MockEngine) = RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage())

    // --- request shape ----------------------------------------------------------------

    @Test
    fun `send posts the text in the form body with the token and an echo stamp`() = runTest {
        val sent = requestRecorder<Sent>()
        client(engine(sent)).sendChatMessage(7, "Hello & welcome?")
        val request = sent.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://www.ravelry.com/chats/7/talk", request.url)
        assertEquals("Hello & welcome?", request.form["message"])
        assertEquals("tok-abc123", request.form["authenticity_token"])
        assertTrue(request.form.getValue("message_ts").startsWith("0-"))
        assertEquals(setOf("message", "message_ts", "authenticity_token"), request.form.keys)
    }

    @Test
    fun `the chat text is never in the url`() = runTest {
        val sent = requestRecorder<Sent>()
        client(engine(sent)).sendChatMessage(7, "secret words")
        assertFalse(sent.single().url.contains("secret"))
        assertFalse(sent.single().url.contains("?"))
    }

    @Test
    fun `the echo stamp is the date string the site script builds`() {
        val at = Instant.parse("2026-12-26T21:55:57Z")
        assertEquals(
            "0-Sat Dec 26 2026 21:55:57 GMT+0000 (Coordinated Universal Time)",
            ChatApi.messageTimestamp(at),
        )
        assertEquals(
            "0-Mon Jan 05 2026 03:04:05 GMT+0000 (Coordinated Universal Time)",
            ChatApi.messageTimestamp(Instant.parse("2026-01-05T03:04:05Z")),
        )
    }

    // --- errors -----------------------------------------------------------------------

    @Test
    fun `a login redirect is session expiry`() = runTest {
        val api = client(engine {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/login"))
        })
        assertFailsWith<SessionExpiredException> { api.sendChatMessage(7, "hi") }
    }

    @Test
    fun `a 401 is session expiry`() = runTest {
        val api = client(engine { html("no", HttpStatusCode.Unauthorized) })
        assertFailsWith<SessionExpiredException> { api.sendChatMessage(7, "hi") }
    }

    @Test
    fun `a 403 is forbidden and never session expiry`() = runTest {
        val api = client(engine { html("no", HttpStatusCode.Forbidden) })
        assertFailsWith<ForbiddenException> { api.sendChatMessage(7, "hi") }
    }

    @Test
    fun `a 404 is chat unavailable`() = runTest {
        val api = client(engine { html("no", HttpStatusCode.NotFound) })
        assertFailsWith<ChatUnavailableException> { api.sendChatMessage(7, "hi") }
    }

    @Test
    fun `any other rejection is an error`() = runTest {
        val api = client(engine { html("no", HttpStatusCode.InternalServerError) })
        assertFailsWith<IllegalStateException> { api.sendChatMessage(7, "hi") }
    }

    @Test
    fun `a redirect that is not the login page is a sent line`() = runTest {
        // A saved write often answers with a bounce to the page. Reporting it as a failure would
        // invite a retry that posts the line twice.
        val sent = requestRecorder<Sent>()
        val api = client(engine(sent) {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://www.ravelry.com/chats/7"))
        })
        api.sendChatMessage(7, "hi")
        assertEquals(1, sent.size)
    }

    @Test
    fun `the failure text does not promise that a retry is safe`() {
        assertTrue(ChatViewModel.CHAT_SEND_FAILED_MESSAGE.contains("may have been sent"))
        assertFalse(ChatViewModel.CHAT_SEND_FAILED_MESSAGE.contains("try again.", ignoreCase = true))
    }

    // --- view model -------------------------------------------------------------------

    @Test
    fun `a blank draft is not sent`() = runTest(UnconfinedTestDispatcher()) {
        val sent = requestRecorder<Sent>()
        val vm = ChatViewModel(client(engine(sent)), this)
        vm.setDraft("   \n ")
        vm.send(7)
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(sent.isEmpty())
        assertIs<ChatSendState.Idle>(vm.sendState.value)
    }

    @Test
    fun `a send trims the text then clears the draft and reads the history again`() =
        runTest(UnconfinedTestDispatcher()) {
            val sent = requestRecorder<Sent>()
            val vm = ChatViewModel(client(engine(sent)), this)
            vm.load(7)
            awaitChildren(coroutineContext[Job]!!)
            vm.setDraft("  hello  ")
            vm.send(7)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("hello", sent.single().form["message"])
            // A send that went through is counted: the screen follows it to the end.
            assertEquals(1, vm.sentCount.value)
            assertEquals("", vm.draft.value)
            assertIs<ChatSendState.Idle>(vm.sendState.value)
            // The reload ran: the lines are on screen and not refreshing.
            val loaded = assertIs<ChatState.Loaded>(vm.state.value)
            assertFalse(loaded.refreshing)
            assertTrue(loaded.history.messages.isNotEmpty())
        }

    @Test
    fun `a successful send reloads the history with the lines kept visible`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val reloadStarted = CompletableDeferred<Unit>()
            var historyCalls = 0
            val vm = ChatViewModel(client(MockEngine { request ->
                when (request.url.encodedPath) {
                    "", "/" -> html(TOKEN_PAGE_HTML)
                    "/chats/7/talk" -> html(" ")
                    else -> {
                        if (++historyCalls == 2) {
                            reloadStarted.complete(Unit)
                            gate.await()
                        }
                        html(page)
                    }
                }
            }), this)
            vm.load(7)
            awaitChildren(coroutineContext[Job]!!)
            vm.setDraft("hi")
            vm.send(7)
            // The second history read is held: the first lines show under the spinner.
            reloadStarted.await()
            val during = assertIs<ChatState.Loaded>(vm.state.value)
            assertTrue(during.refreshing)
            assertTrue(during.history.messages.isNotEmpty())
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertFalse(assertIs<ChatState.Loaded>(vm.state.value).refreshing)
        }

    @Test
    fun `a failed send keeps the text and the lines and says why`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(client(engine { html("no", HttpStatusCode.InternalServerError) }), this)
        vm.load(7)
        awaitChildren(coroutineContext[Job]!!)
        val lines = (vm.state.value as ChatState.Loaded).history
        vm.setDraft("hello")
        vm.send(7)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("hello", vm.draft.value)
        // A failed send is not counted: the screen must not follow the next line of someone else.
        assertEquals(0, vm.sentCount.value)
        assertEquals(
            ChatViewModel.CHAT_SEND_FAILED_MESSAGE,
            assertIs<ChatSendState.Failed>(vm.sendState.value).message,
        )
        assertEquals(lines, (vm.state.value as ChatState.Loaded).history)
    }

    @Test
    fun `a 403 and a 404 on send have their own text`() = runTest(UnconfinedTestDispatcher()) {
        val forbidden = ChatViewModel(client(engine { html("no", HttpStatusCode.Forbidden) }), this)
        forbidden.setDraft("a")
        forbidden.send(7)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(
            ChatViewModel.CHAT_SEND_FORBIDDEN_MESSAGE,
            assertIs<ChatSendState.Failed>(forbidden.sendState.value).message,
        )
        val gone = ChatViewModel(client(engine { html("no", HttpStatusCode.NotFound) }), this)
        gone.setDraft("a")
        gone.send(7)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(
            ChatViewModel.CHAT_UNAVAILABLE_MESSAGE,
            assertIs<ChatSendState.Failed>(gone.sendState.value).message,
        )
    }

    @Test
    fun `editing the draft dismisses a failed send and each failure is a new value`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = ChatViewModel(client(engine { html("no", HttpStatusCode.InternalServerError) }), this)
            vm.setDraft("a")
            vm.send(7)
            awaitChildren(coroutineContext[Job]!!)
            val first = vm.sendState.value
            vm.send(7)
            awaitChildren(coroutineContext[Job]!!)
            assertNotEquals(first, vm.sendState.value)
            vm.setDraft("ab")
            assertIs<ChatSendState.Idle>(vm.sendState.value)
        }

    @Test
    fun `session expiry on send signals and keeps the draft`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(client(engine { html("no", HttpStatusCode.Unauthorized) }), this)
        vm.setDraft("keep me")
        vm.send(7)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(Unit, vm.sessionExpired.awaitSignal())
        assertEquals("keep me", vm.draft.value)
        assertEquals(0, vm.sentCount.value)
        assertIs<ChatSendState.Idle>(vm.sendState.value)
    }

    @Test
    fun `a second tap while sending does not send twice`() = runTest(UnconfinedTestDispatcher()) {
        val sent = requestRecorder<Sent>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val vm = ChatViewModel(client(MockEngine { request ->
            when (request.url.encodedPath) {
                "", "/" -> html(TOKEN_PAGE_HTML)
                "/chats/7/talk" -> {
                    sent += Sent(request.method, request.url.toString(), emptyMap())
                    started.complete(Unit)
                    release.await()
                    html(" ")
                }
                else -> html(page)
            }
        }), this)
        vm.setDraft("once")
        vm.send(7)
        vm.send(7)
        started.await()
        assertIs<ChatSendState.Sending>(vm.sendState.value)
        vm.send(7)
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, sent.size)
    }

    @Test
    fun `two taps before the send coroutine runs send once`() = runTest {
        // The default test dispatcher queues the launch, so the second tap comes before the
        // first coroutine starts: only the synchronous Sending guard can stop it.
        val sent = requestRecorder<Sent>()
        val vm = ChatViewModel(client(engine(sent)), this)
        vm.setDraft("once")
        vm.send(7)
        vm.send(7)
        assertIs<ChatSendState.Sending>(vm.sendState.value)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals(1, sent.size)
    }

    @Test
    fun `a cancelled send is not shown as a failure`() = runTest(UnconfinedTestDispatcher()) {
        val started = CompletableDeferred<Unit>()
        val job = Job()
        val vm = ChatViewModel(
            client(MockEngine { request ->
                if (request.url.encodedPath.length <= 1) html(TOKEN_PAGE_HTML) else {
                    started.complete(Unit)
                    awaitCancellation()
                }
            }),
            CoroutineScope(coroutineContext + job),
        )
        vm.setDraft("x")
        vm.send(7)
        started.await()
        job.cancel()
        job.join()
        assertNull((vm.sendState.value as? ChatSendState.Failed)?.message)
        assertIs<ChatSendState.Sending>(vm.sendState.value)
    }

    @Test
    fun `typing on while a send is in flight keeps the new text`() = runTest(UnconfinedTestDispatcher()) {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val vm = ChatViewModel(client(MockEngine { request ->
            when (request.url.encodedPath) {
                "", "/" -> html(TOKEN_PAGE_HTML)
                "/chats/7/talk" -> { started.complete(Unit); release.await(); html(" ") }
                else -> html(page)
            }
        }), this)
        vm.setDraft("first")
        vm.send(7)
        started.await()
        vm.setDraft("first and more")
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("first and more", vm.draft.value)
    }

    @Test
    fun `a reset drops the draft and a send still in flight`() = runTest(UnconfinedTestDispatcher()) {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val vm = ChatViewModel(client(MockEngine { request ->
            when (request.url.encodedPath) {
                "", "/" -> html(TOKEN_PAGE_HTML)
                "/chats/7/talk" -> { started.complete(Unit); release.await(); html("no", HttpStatusCode.InternalServerError) }
                else -> html(page)
            }
        }), this)
        vm.setDraft("x")
        vm.send(7)
        started.await()
        vm.resetSession()
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("", vm.draft.value)
        assertIs<ChatSendState.Idle>(vm.sendState.value)
    }

    @Test
    fun `opening another room drops a send still in flight`() = runTest(UnconfinedTestDispatcher()) {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val vm = ChatViewModel(client(MockEngine { request ->
            when (request.url.encodedPath) {
                "", "/" -> html(TOKEN_PAGE_HTML)
                "/chats/7/talk" -> { started.complete(Unit); release.await(); html("no", HttpStatusCode.InternalServerError) }
                else -> html(page)
            }
        }), this)
        vm.setDraft("x")
        vm.send(7)
        started.await()
        vm.load(8)
        release.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)
        // The failure of room 7's send must not show in room 8.
        assertIs<ChatSendState.Idle>(vm.sendState.value)
    }

    @Test
    fun `opening a room again drops a draft typed in another room`() = runTest(UnconfinedTestDispatcher()) {
        val vm = ChatViewModel(client(engine()), this)
        vm.setDraft("for the other room")
        vm.load(7)
        awaitChildren(coroutineContext[Job]!!)
        assertEquals("", vm.draft.value)
    }
}
