package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private const val ME = "yarnie"

// 2026-07-03 12:00:00 UTC, the moment the reply is sent in these tests.
private val SEND_TIME = Instant.parse("2026-07-03T12:00:00Z")

// The server's own time for the reply: 14:30 +0200 is 12:30 UTC. It differs from SEND_TIME
// (what the clock says) and from 14:30 UTC (a wrong offset), so a test can tell all three apart.
private val REPLY_TIME = Instant.parse("2026-07-03T12:30:00Z")
private const val REPLY_WIRE_TIME = "2026/07/03 14:30:00 +0200"

private fun msg(
    id: Long,
    sender: String?,
    recipient: String?,
    sentAt: String?,
    parentId: Long? = null,
    html: String? = "<p>Body $id</p>",
    subject: String = "Yarn talk",
): String {
    fun user(name: String?) = if (name == null) "null" else """{"username":"$name"}"""
    return """
        {"id": $id, "subject": "$subject", "sender": ${user(sender)}, "recipient": ${user(recipient)},
         "sent_at": ${sentAt?.let { "\"$it\"" } ?: "null"}, "read_message": true,
         "parent_message_id": ${parentId ?: "null"},
         "content_html": ${html?.let { "\"$it\"" } ?: "null"}}
    """.trimIndent()
}

private fun list(vararg messages: String) = """
    {"messages": [${messages.joinToString(",")}],
     "paginator": {"page": 1, "page_count": 1, "results": ${messages.size}}}
"""

/**
 * A conversation of mixed direction and mixed server offsets, as Ravelry sends them. The
 * instants, oldest first, are 1 (09:00Z), 2 (10:00Z) and 3 (11:00Z). Read as plain text,
 * message 3's wire time "06:00 -0500" sorts before message 2's "10:00 +0000", so a sort by
 * text puts 3 before 2. Read as an instant, 3 is the newest.
 */
private val CONVERSATION = arrayOf(
    msg(1, "friend", ME, "2026/07/03 11:00:00 +0200"),
    msg(2, ME, "friend", "2026/07/03 10:00:00 +0000", parentId = 1),
    msg(3, "friend", ME, "2026/07/03 06:00:00 -0500", parentId = 2),
)
private val OTHER_THREAD = msg(10, "pal", ME, "2026/07/03 11:30:00 +0000", subject = "Other")

/**
 * The mock server of these tests.
 *
 * [dispatcher] is the test's own dispatcher. Without it, [MockEngine] answers on its own
 * threads, and a coroutine on an unconfined test dispatcher continues on the thread that
 * resumed it. Then the jobs the view model starts (the load, the send and the jobs that
 * follow an open conversation) and the test body run at the same time on different threads,
 * and one job's write of the message list can overwrite another's or close the open
 * conversation. The app runs them on one main thread. See #751.
 */
private class Harness(
    val dispatcher: CoroutineDispatcher,
    val listBody: () -> String,
    val replyBody: String,
    val requests: MutableList<String> = mutableListOf(),
    val bodyStatus: HttpStatusCode = HttpStatusCode.OK,
    /** Requests for these paths wait on [gate] before they are answered. */
    val gatedPaths: Set<String> = emptySet(),
    val gate: CompletableDeferred<Unit> = CompletableDeferred(),
) {
    fun client(): RavelryApiClient {
        val config = MockEngineConfig().apply { this.dispatcher = this@Harness.dispatcher }
        config.addHandler { request ->
            val path = request.url.encodedPath
            requests += path
            if (path in gatedPaths) gate.await()
            val body = when {
                path == "/messages/3/reply.json" -> """{"message":$replyBody}"""
                path == "/messages/20.json" -> """{"message":${msg(20, ME, "friend", REPLY_WIRE_TIME, parentId = 3)}}"""
                path == "/messages/create.json" -> """{"message":$replyBody}"""
                else -> listBody()
            }
            val status = if (path == "/messages/20.json") bodyStatus else HttpStatusCode.OK
            respond(
                if (status == HttpStatusCode.OK) body else """{"errors":["no"]}""",
                status = status,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val engine = MockEngine(config)
        return RavelryApiClient(
            HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
            FakeFeedTokenStorage(),
        )
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun TestScope.harness(
    listBody: () -> String,
    replyBody: String,
    bodyStatus: HttpStatusCode = HttpStatusCode.OK,
    gatedPaths: Set<String> = emptySet(),
) = Harness(pinToTestScheduler(), listBody, replyBody, bodyStatus = bodyStatus, gatedPaths = gatedPaths)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MessageOrderAfterSendTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private val reply = msg(20, ME, "friend", REPLY_WIRE_TIME, parentId = 3)

    private suspend fun kotlinx.coroutines.test.TestScope.openedViewModel(h: Harness): MessagesViewModel {
        val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
        vm.load(Username(ME))
        awaitChildren(coroutineContext[Job]!!)
        vm.openThread(1)
        awaitChildren(coroutineContext[Job]!!)
        return vm
    }

    @Test
    fun `a reply lands last in an open conversation of mixed offsets`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = openedViewModel(harness({ list(*CONVERSATION, OTHER_THREAD) }, reply))
            assertEquals(listOf(1L, 2L, 3L), vm.openThread.value?.thread?.messages?.map { it.id })

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L, 3L, 20L), vm.openThread.value?.thread?.messages?.map { it.id })
        }

    @Test
    fun `a reply is outgoing with the server time and the thread moves to the top of the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = openedViewModel(harness({ list(*CONVERSATION, OTHER_THREAD) }, reply))

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            val sent = vm.openThread.value!!.thread.messages.last()
            assertEquals(MessageDirection.OUTBOUND, messageDirection(sent, Username(ME)))
            // 14:30 +0200 is 12:30 UTC: not 14:30 UTC, and not the clock's 12:00.
            assertEquals(REPLY_TIME, sent.sentAt)
            val loaded = vm.state.value as MessagesState.Loaded
            assertEquals(listOf(1L, 10L), loaded.threads.map { it.rootId })
            assertEquals(REPLY_TIME.toEpochMilliseconds(), loaded.threads.first().lastActivityAt)
        }

    @Test
    fun `a reply response without sender or time is repaired to outgoing and now`() =
        runTest(UnconfinedTestDispatcher()) {
            val bare = msg(20, null, null, null, parentId = null)
            val vm = openedViewModel(harness({ list(*CONVERSATION, OTHER_THREAD) }, bare))

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            val thread = vm.openThread.value!!.thread
            assertEquals(listOf(1L, 2L, 3L, 20L), thread.messages.map { it.id })
            val sent = thread.messages.last()
            assertEquals(MessageDirection.OUTBOUND, messageDirection(sent, Username(ME)))
            assertEquals(SEND_TIME, sent.sentAt)
        }

    @Test
    fun `a reply response without a body shows its body without a manual refresh`() =
        runTest(UnconfinedTestDispatcher()) {
            val noBody = msg(20, ME, "friend", REPLY_WIRE_TIME, parentId = 3, html = null)
            val h = harness({ list(*CONVERSATION, OTHER_THREAD) }, noBody)
            val vm = openedViewModel(h)

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            val sent = vm.openThread.value!!.thread.messages.last()
            assertEquals("<p>Body 20</p>", sent.contentHtml)
            assertEquals(1, h.requests.count { it == "/messages/20.json" })
        }

    @Test
    fun `the body fetch of a sent reply raises the loading flag while it runs`() =
        runTest(UnconfinedTestDispatcher()) {
            val noBody = msg(20, ME, "friend", REPLY_WIRE_TIME, parentId = 3, html = null)
            val vm = openedViewModel(harness({ list(*CONVERSATION, OTHER_THREAD) }, noBody))
            val seen = mutableListOf<Boolean>()
            val watcher = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.openThread.collect { it?.let { open -> seen += open.loadingBodies } }
            }

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)
            watcher.cancel()

            // Raised before the GET, lowered after it. Without this the empty bubble has no notice.
            assertTrue(true in seen, "loadingBodies was never raised")
            assertEquals(false, vm.openThread.value?.loadingBodies)
        }

    @Test
    fun `a failed body fetch sets bodyError and the send still counts as sent`() =
        runTest(UnconfinedTestDispatcher()) {
            val noBody = msg(20, ME, "friend", REPLY_WIRE_TIME, parentId = 3, html = null)
            val h = harness(
                { list(*CONVERSATION, OTHER_THREAD) },
                noBody,
                bodyStatus = HttpStatusCode.InternalServerError,
            )
            val vm = openedViewModel(h)

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            assertIs<SendMessageState.Sent>(vm.sendState.value)
            val open = vm.openThread.value!!
            assertEquals(listOf(1L, 2L, 3L, 20L), open.thread.messages.map { it.id })
            assertNotNull(open.bodyError)
            assertEquals(false, open.loadingBodies)
            assertEquals(1, h.requests.count { it == "/messages/20.json" })
        }

    // The tests below park the request on the test scheduler, so the send and the body fetch
    // really suspend on every run. The other tests here answer at once and never suspend.

    @Test
    fun `a new message stays sending while its request waits and is sent after`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(
                { list(*CONVERSATION, OTHER_THREAD) },
                reply,
                gatedPaths = setOf("/messages/create.json"),
            )
            val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
            vm.load(Username(ME))
            awaitChildren(coroutineContext[Job]!!)

            vm.sendNewMessage(Username("friend"), "Hello", "Hi")

            assertIs<SendMessageState.Sending>(vm.sendState.value)
            h.gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<SendMessageState.Sent>(vm.sendState.value)
        }

    @Test
    fun `a reply stays sending while its request waits and is sent after`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(
                { list(*CONVERSATION, OTHER_THREAD) },
                reply,
                gatedPaths = setOf("/messages/3/reply.json"),
            )
            val vm = openedViewModel(h)

            vm.sendReply(rootId = 1, content = "Sounds good")

            assertIs<SendMessageState.Sending>(vm.sendState.value)
            h.gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertIs<SendMessageState.Sent>(vm.sendState.value)
            assertEquals(listOf(1L, 2L, 3L, 20L), vm.openThread.value!!.thread.messages.map { it.id })
        }

    @Test
    fun `the body of a sent reply is shown only after its fetch finishes`() =
        runTest(UnconfinedTestDispatcher()) {
            val noBody = msg(20, ME, "friend", REPLY_WIRE_TIME, parentId = 3, html = null)
            val h = harness(
                { list(*CONVERSATION, OTHER_THREAD) },
                noBody,
                gatedPaths = setOf("/messages/20.json"),
            )
            val vm = openedViewModel(h)

            vm.sendReply(rootId = 1, content = "Sounds good")

            assertEquals(true, vm.openThread.value?.loadingBodies)
            assertNull(vm.openThread.value!!.thread.messages.last().contentHtml)
            h.gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(false, vm.openThread.value?.loadingBodies)
            assertEquals("<p>Body 20</p>", vm.openThread.value!!.thread.messages.last().contentHtml)
        }

    @Test
    fun `a new message with no conversation open does not fetch a body`() =
        runTest(UnconfinedTestDispatcher()) {
            val noBody = msg(20, ME, "friend", REPLY_WIRE_TIME, html = null)
            val h = harness({ list(*CONVERSATION, OTHER_THREAD) }, noBody)
            val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
            vm.load(Username(ME))
            awaitChildren(coroutineContext[Job]!!)

            vm.sendNewMessage(Username("friend"), "Hello", "Hi")
            awaitChildren(coroutineContext[Job]!!)

            assertIs<SendMessageState.Sent>(vm.sendState.value)
            assertEquals(0, h.requests.count { it.startsWith("/messages/20") })
        }

    // Issue #402 cause 3: the composer can send before MessagesViewModel.load() has run
    // (a send started from a profile), so the loaded list has not given it a username.
    @Test
    fun `a message sent before the list has loaded is outgoing`() =
        runTest(UnconfinedTestDispatcher()) {
            val bare = msg(20, null, null, null)
            val h = harness({ list(*CONVERSATION, OTHER_THREAD) }, bare)
            val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
            // No load(): the feed's resolved user arrives through setUsername.
            vm.setUsername(Username(ME))

            vm.sendNewMessage(Username("friend"), "Hello", "Hi")
            awaitChildren(coroutineContext[Job]!!)

            val sent = assertIs<SendMessageState.Sent>(vm.sendState.value).message
            assertEquals(Username(ME), sent.sender?.username)
            assertEquals(MessageDirection.OUTBOUND, messageDirection(sent, Username(ME)))
        }

    @Test
    fun `a message sent before the list has loaded stays unattributed when no user is known`() =
        runTest(UnconfinedTestDispatcher()) {
            val bare = msg(20, null, null, null)
            val h = harness({ list(*CONVERSATION, OTHER_THREAD) }, bare)
            val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
            vm.setUsername(Username(""))

            vm.sendNewMessage(Username("friend"), "Hello", "Hi")
            awaitChildren(coroutineContext[Job]!!)

            // Nothing is invented: with no user known the sender stays empty.
            assertNull(assertIs<SendMessageState.Sent>(vm.sendState.value).message.sender)
            assertFalse("/current_user.json" in h.requests)
        }

    @Test
    fun `a send after a sign-out and another account never takes the old username`() =
        runTest(UnconfinedTestDispatcher()) {
            val bare = msg(20, null, null, null)
            val h = harness({ list(*CONVERSATION, OTHER_THREAD) }, bare)
            val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
            vm.setUsername(Username(ME))
            vm.resetSession()

            // The new account has not been announced yet: the sender stays empty.
            vm.sendNewMessage(Username("friend"), "Hello", "Hi")
            awaitChildren(coroutineContext[Job]!!)
            assertNull(assertIs<SendMessageState.Sent>(vm.sendState.value).message.sender)

            // Once the new account is known the sender is that account, not the old one.
            vm.setUsername(Username("newcomer"))
            vm.sendNewMessage(Username("friend"), "Hello", "Hi")
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(Username("newcomer"), assertIs<SendMessageState.Sent>(vm.sendState.value).message.sender?.username)
            assertFalse("/current_user.json" in h.requests)
        }

    @Test
    fun `a refresh after the send neither duplicates nor moves the reply`() =
        runTest(UnconfinedTestDispatcher()) {
            var serverHasReply = false
            val h = harness({
                if (serverHasReply) list(*CONVERSATION, reply, OTHER_THREAD) else list(*CONVERSATION, OTHER_THREAD)
            }, reply)
            val vm = openedViewModel(h)
            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            // First refresh: Ravelry has not indexed the reply yet.
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(1L, 2L, 3L, 20L), vm.openThread.value?.thread?.messages?.map { it.id })

            // Second refresh: the server lists it.
            serverHasReply = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(1L, 2L, 3L, 20L), vm.openThread.value?.thread?.messages?.map { it.id })
            val loaded = vm.state.value as MessagesState.Loaded
            assertEquals(listOf(1L, 10L), loaded.threads.map { it.rootId })
            assertNotNull(loaded.threads.first().messages.single { it.id == 20L }.sentAt)
        }
}
