package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** The list requests one load of the whole conversation makes: inbox, sent and saved. */
private const val LISTS_PER_LOAD = 3

/**
 * Messages: what a conversation holds while a search or Unread only is on, and what the
 * actions and Saved do with it (issue #779). The server here filters like Ravelry: a search
 * keeps the messages whose subject has the text, and `unread_only` keeps the unread inbox ones.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MessagesFilterConversationTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private class Row(
        val id: Long,
        val subject: String,
        val sender: String,
        val recipient: String,
        val parent: Long? = null,
        val read: Boolean = true,
    ) {
        fun json() = """{"id":$id,"subject":"$subject","sender":{"username":"$sender"},
            "recipient":{"username":"$recipient"},"sent_at":"2026/07/03 1${id % 10}:00:00 +0000",
            "read_message":$read,"parent_message_id":${parent ?: "null"},"content_html":"<p>Hi</p>"}"""
    }

    private class Server(
        val inbox: List<Row> = emptyList(),
        val sent: List<Row> = emptyList(),
        val archived: List<Row> = emptyList(),
        val sent2: List<Row> = emptyList(),
    ) {
        var failLists = false
        var expireLists = false
        var gate: CompletableDeferred<Unit>? = null

        /** One gate per load of the whole conversation: its three list requests share one. */
        var loadGates: List<CompletableDeferred<Unit>> = emptyList()
        private var gatedLists = 0
        val failDeletes = mutableSetOf<Long>()
        val lists = mutableListOf<Url>()
        val posts = mutableListOf<String>()

        fun client(scope: TestScope): RavelryApiClient {
            val engine = MockEngine(
                MockEngineConfig().apply {
                    dispatcher = scope.pinToTestScheduler()
                    addHandler { request ->
                        val url = request.url
                        val headers = headersOf("Content-Type", ContentType.Application.Json.toString())
                        if (url.encodedPath != "/messages/list.json") {
                            posts += "${request.method.value} ${url.encodedPath}"
                            val id = url.encodedPath.substringAfter("/messages/").substringBefore(".").toLongOrNull()
                            if (request.method.value == "DELETE" && id in failDeletes) {
                                return@addHandler respond("{}", HttpStatusCode.InternalServerError, headers)
                            }
                            return@addHandler respond(
                                """{"message":${Row(99, "x", "yarnie", "friend").json()}}""",
                                HttpStatusCode.OK,
                                headers,
                            )
                        }
                        lists += url
                        gate?.await()
                        if (loadGates.isNotEmpty()) loadGates.getOrNull(gatedLists++ / LISTS_PER_LOAD)?.await()
                        if (expireLists) throw SessionExpiredException("Token expired")
                        if (failLists) return@addHandler respond("{}", HttpStatusCode.InternalServerError, headers)
                        val folder = url.parameters["folder"]
                        val page = url.parameters["page"]?.toInt() ?: 1
                        var rows = when (folder) {
                            "inbox" -> inbox
                            "sent" -> if (page == 2) sent2 else sent
                            else -> archived
                        }
                        val pageCount = if (folder == "sent" && sent2.isNotEmpty()) 2 else 1
                        if (url.parameters["unread_only"] == "1") rows = rows.filter { !it.read }
                        url.parameters["search"]?.let { text ->
                            rows = rows.filter { it.subject.contains(text, ignoreCase = true) }
                        }
                        respond(
                            """{"messages":[${rows.joinToString(",") { it.json() }}],
                                "paginator":{"page":$page,"page_count":$pageCount,"results":${rows.size}}}""",
                            HttpStatusCode.OK,
                            headers,
                        )
                    }
                },
            )
            val http = HttpClient(engine) {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            }
            return RavelryApiClient(http, FakeFeedTokenStorage())
        }

        fun lists(folder: String) = lists.filter { it.parameters["folder"] == folder }
    }

    /**
     * One conversation: a message from the friend (1), the user's reply (2) and a newer message
     * from the friend (3) whose subject does not have the word "merino".
     */
    private fun conversation(newestUnread: Boolean = false) = Server(
        inbox = listOf(
            Row(1, "Merino socks", "friend", "yarnie"),
            Row(3, "Dye lots", "friend", "yarnie", parent = 2, read = !newestUnread),
        ),
        sent = listOf(Row(2, "Re: Merino socks", "yarnie", "friend", parent = 1)),
    )

    private suspend fun TestScope.start(server: Server): MessagesViewModel {
        val vm = MessagesViewModel(server.client(this), this)
        vm.load(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        return vm
    }

    private suspend fun TestScope.search(vm: MessagesViewModel, text: String) {
        vm.setSearchText(text)
        vm.applySearch()
        awaitChildren(coroutineContext[Job]!!)
    }

    private fun MessagesViewModel.threads() = assertIs<MessagesState.Loaded>(state.value).threads

    @Test
    fun `a saved conversation keeps the reply the user sent while Unread only is on`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(
                archived = listOf(Row(1, "Merino socks", "friend", "yarnie")),
                sent = listOf(Row(2, "Re: Merino socks", "yarnie", "friend", parent = 1)),
            )
            val vm = start(server)
            vm.setUnreadOnly(true)
            awaitChildren(coroutineContext[Job]!!)

            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L), vm.threads().single().messages.map { it.id })
            // Sent is fetched for it without unread_only: a sent copy is never unread.
            assertNull(server.lists("sent").last().parameters["unread_only"])
        }

    @Test
    fun `the sent copies fetched for Saved stay out of the unread inbox view`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(
                inbox = listOf(Row(5, "Other", "pal", "yarnie", read = false)),
                archived = listOf(Row(1, "Merino socks", "friend", "yarnie")),
                sent = listOf(Row(2, "Re: Merino socks", "yarnie", "friend", parent = 1)),
            )
            val vm = start(server)
            vm.setUnreadOnly(true)
            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)

            vm.showView(MessageListView.INBOX)

            assertEquals(listOf(5L), vm.threads().map { it.rootId })
        }

    @Test
    fun `a reply in a searched conversation targets the newest inbound message of all of it`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")
            // The search holds messages 1 and 2: message 3 does not match.
            assertEquals(listOf(1L, 2L), vm.threads().single().messages.map { it.id })

            vm.sendReply(rootId = 1, content = "Thanks")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("POST /messages/3/reply.json"), server.posts)
            assertIs<SendMessageState.Sent>(vm.sendState.value)
        }

    @Test
    fun `a reply is allowed when only the user's own messages match the search`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(
                inbox = listOf(Row(1, "Hello", "friend", "yarnie")),
                sent = listOf(Row(2, "Re: Merino", "yarnie", "friend", parent = 1)),
            )
            val vm = start(server)
            search(vm, "merino")
            assertEquals(listOf(2L), vm.threads().single().messages.map { it.id })

            vm.sendReply(rootId = 2, content = "Thanks")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("POST /messages/1/reply.json"), server.posts)
        }

    @Test
    fun `a reply under a filter asks for the conversation without the filter`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")
            server.lists.clear()

            vm.sendReply(rootId = 1, content = "Thanks")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                setOf("inbox", "sent", "archived"),
                server.lists.map { it.parameters["folder"] }.toSet(),
            )
            server.lists.forEach {
                assertNull(it.parameters["search"])
                assertNull(it.parameters["unread_only"])
            }
        }

    @Test
    fun `delete under a search takes every message of the conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")

            vm.deleteThread(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                listOf(1L, 2L, 3L).map { "DELETE /messages/$it.json" },
                server.posts.sorted(),
            )
        }

    @Test
    fun `delete under Unread only takes every message of the conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation(newestUnread = true)
            val vm = start(server)
            vm.setUnreadOnly(true)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(3L), vm.threads().single().messages.map { it.id })

            vm.deleteThread(3)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                listOf(1L, 2L, 3L).map { "DELETE /messages/$it.json" },
                server.posts.sorted(),
            )
        }

    @Test
    fun `save under a search archives every received message of the conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")

            vm.saveThread(1)
            awaitChildren(coroutineContext[Job]!!)

            // The sent reply 2 is never sent to `archive`.
            assertEquals(
                listOf("POST /messages/1/archive.json", "POST /messages/3/archive.json"),
                server.posts.sorted(),
            )
        }

    @Test
    fun `without a filter the actions load no extra listing`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            val before = server.lists.size

            vm.saveThread(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(before, server.lists.size)
        }

    private fun TestScope.collect(vm: MessagesViewModel): MutableList<MessageActionEvent> {
        val seen = mutableListOf<MessageActionEvent>()
        backgroundScope.launch { vm.actionEvents.collect { seen += it } }
        return seen
    }

    @Test
    fun `a reply whose conversation fails to load says so and sends nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")
            server.failLists = true

            vm.sendReply(rootId = 1, content = "Thanks")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                SendMessageState.Error("Couldn't load the conversation. Try again."),
                vm.sendState.value,
            )
            assertEquals(emptyList(), server.posts)
        }

    @Test
    fun `a reply is not left sending when the conversation load is cut off by a sign-out`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")
            server.gate = CompletableDeferred()

            vm.sendReply(rootId = 1, content = "Thanks")
            assertEquals(SendMessageState.Sending, vm.sendState.value)
            vm.resetSession()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(SendMessageState.Idle, vm.sendState.value)
            assertEquals(emptyList(), server.posts)
        }

    @Test
    fun `a reply whose conversation load finds the session expired signals it`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            search(vm, "merino")
            server.expireLists = true

            vm.sendReply(rootId = 1, content = "Thanks")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(Unit, vm.sessionExpired.awaitSignal())
            assertIs<SendMessageState.Error>(vm.sendState.value)
        }

    @Test
    fun `delete and save whose conversation fails to load emit a failed event`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            val events = collect(vm)
            search(vm, "merino")
            server.failLists = true

            vm.deleteThread(1)
            awaitChildren(coroutineContext[Job]!!)
            vm.saveThread(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                listOf(MessageActionKind.FAILED, MessageActionKind.FAILED),
                events.map { it.kind },
            )
            assertEquals(emptyList(), server.posts)
            assertEquals(listOf(1L, 2L), vm.threads().single().messages.map { it.id })
        }

    @Test
    fun `a session expiry while delete loads the conversation is signalled`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            val events = collect(vm)
            search(vm, "merino")
            server.expireLists = true

            vm.deleteThread(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(Unit, vm.sessionExpired.awaitSignal())
            assertEquals(listOf(MessageActionKind.FAILED), events.map { it.kind })
        }

    @Test
    fun `move to inbox under a search takes every received message of the saved conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(
                archived = listOf(
                    Row(1, "Merino socks", "friend", "yarnie"),
                    Row(3, "Dye lots", "friend", "yarnie", parent = 2),
                ),
                sent = listOf(Row(2, "Re: Merino socks", "yarnie", "friend", parent = 1)),
            )
            val vm = start(server)
            val events = collect(vm)
            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)
            search(vm, "merino")
            // The user's sent reply joins the saved conversation: the search matches it too.
            assertEquals(listOf(1L, 2L), vm.threads().single().messages.map { it.id })

            vm.moveThreadToInbox(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                listOf("POST /messages/1/unarchive.json", "POST /messages/3/unarchive.json"),
                server.posts.sorted(),
            )
            assertEquals(listOf(MessageActionKind.MOVED_TO_INBOX), events.map { it.kind })
        }

    @Test
    fun `deleting the same filtered conversation twice does not bring its messages back`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            val events = collect(vm)
            search(vm, "merino")
            // Two taps on Delete before the first one's load returns: both hold the
            // conversation as the search showed it. Each load has its own gate, so the
            // first load deletes everything before the second load returns.
            val first = CompletableDeferred<Unit>()
            val second = CompletableDeferred<Unit>()
            server.loadGates = listOf(first, second)

            vm.deleteThread(1)
            vm.deleteThread(1)
            first.complete(Unit)
            testScheduler.advanceUntilIdle()

            val deletes = listOf(1L, 2L, 3L).map { "DELETE /messages/$it.json" }
            assertEquals(deletes, server.posts.sorted())
            assertTrue(vm.threads().isEmpty())
            second.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(deletes, server.posts.sorted())
            assertTrue(events.none { it.kind == MessageActionKind.FAILED })
            assertTrue(vm.threads().isEmpty())
        }

    @Test
    fun `a failed delete under a filter brings back only the messages the list held`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = conversation()
            val vm = start(server)
            val events = collect(vm)
            search(vm, "merino")
            server.failDeletes += setOf(1L, 3L)

            vm.deleteThread(1)
            awaitChildren(coroutineContext[Job]!!)

            // Message 3 did not match the search: it was not in the list, and stays out.
            assertEquals(listOf(1L), vm.threads().single().messages.map { it.id })
            assertEquals(listOf(MessageActionKind.PARTIALLY_FAILED), events.map { it.kind })
        }

    @Test
    fun `Saved under Unread only pages the sent listing and reports more while it has pages`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(
                archived = listOf(Row(1, "Merino socks", "friend", "yarnie")),
                sent = listOf(Row(2, "Re: Merino socks", "yarnie", "friend", parent = 1)),
                sent2 = listOf(Row(4, "Re: Merino socks", "yarnie", "friend", parent = 2)),
            )
            val vm = start(server)
            vm.setUnreadOnly(true)
            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)
            // The archived listing has one page: only the sent listing has more.
            assertTrue(assertIs<MessagesState.Loaded>(vm.state.value).hasMore)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            val loaded = assertIs<MessagesState.Loaded>(vm.state.value)
            assertEquals(listOf(1L, 2L, 4L), loaded.threads.single().messages.map { it.id })
            assertTrue(!loaded.hasMore)
            assertEquals("2", server.lists("sent").last().parameters["page"])
        }

    @Test
    fun `a refresh of Saved under Unread only loads the first sent page again`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = Server(
                archived = listOf(Row(1, "Merino socks", "friend", "yarnie")),
                sent = listOf(Row(2, "Re: Merino socks", "yarnie", "friend", parent = 1)),
                sent2 = listOf(Row(4, "Re: Merino socks", "yarnie", "friend", parent = 2)),
            )
            val vm = start(server)
            vm.setUnreadOnly(true)
            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            val loaded = assertIs<MessagesState.Loaded>(vm.state.value)
            // The refresh starts again at page 1 of sent, so there is more to page.
            assertTrue(loaded.hasMore)
            assertEquals(listOf(1L, 2L), loaded.threads.single().messages.map { it.id })
        }
}
