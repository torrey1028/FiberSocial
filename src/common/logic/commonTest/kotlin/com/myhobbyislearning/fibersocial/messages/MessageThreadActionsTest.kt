package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitArrival
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

private fun msg(
    id: Long,
    subject: String,
    sender: String = "friend",
    recipient: String = "yarnie",
    read: Boolean = true,
    parent: Long? = null,
    folder: String? = null,
    content: String? = "<p>Hi</p>",
) = """{"id":$id,"subject":"$subject","sender":{"username":"$sender"},
    "recipient":{"username":"$recipient"},"sent_at":"2026/07/03 1${id % 10}:00:00 +0000",
    "read_message":$read,"parent_message_id":${parent ?: "null"},
    "content_html":${content?.let { "\"$it\"" } ?: "null"},
    "folder_name":${folder?.let { "\"$it\"" } ?: "null"}}"""

private fun page(vararg messages: String, number: Int = 1, count: Int = 1) =
    """{"messages":[${messages.joinToString(",")}],""" +
        """"paginator":{"page":$number,"page_count":$count,"results":${messages.size}}}"""

/**
 * Records every request as "METHOD path" and fails the ones whose path is in [failing].
 *
 * The folders are `var`, so a test can change what the server holds. A list request takes
 * its body when it arrives, and then waits on its gate in [holds], if any, so a held fetch
 * returns the state from before what the test did meanwhile. [failing] is read after the
 * gate, so a held request can be made to fail. [pageCounts] gives a folder more pages
 * than one; every page of it lists what its `var` holds when the request arrives.
 */
private class Mailbox(
    var inbox: List<String>,
    var sent: List<String> = emptyList(),
    var archived: List<String> = emptyList(),
    val failing: MutableSet<String> = mutableSetOf(),
) {
    val calls = mutableListOf<String>()

    /** The `page_count` each folder reports, by folder name. One when not set. */
    val pageCounts = mutableMapOf<String, Int>()

    /** Gates by "METHOD path", or "GET folder" for a list request (e.g. "GET archived"). */
    val holds = mutableMapOf<String, CompletableDeferred<Unit>>()

    private val arrivals = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Completes when a request with this [holds] key has arrived (and waits on its gate). */
    suspend fun arrival(key: String): CompletableDeferred<Unit> =
        callsLock.withLock { arrivals.getOrPut(key) { CompletableDeferred() } }

    /** Holds every list request of every folder until the returned gate completes. */
    fun holdLists(): CompletableDeferred<Unit> {
        val gate = CompletableDeferred<Unit>()
        listOf("inbox", "sent", "archived").forEach { holds["GET $it"] = gate }
        return gate
    }

    /** The method whose requests [actionGate] holds and [maxInFlight] counts, e.g. "DELETE". */
    var gatedMethod: String? = null
    var actionGate: CompletableDeferred<Unit>? = null

    /** Completes when four requests of [gatedMethod] are in flight at once. */
    val fourInFlight = CompletableDeferred<Unit>()
    var maxInFlight = 0
    private var inFlight = 0

    /** Answers every request of this method with 429 (Retry-After 0). */
    var rateLimitMethod: String? = null

    /** Requests arrive in parallel (one per message), so the log needs a lock. */
    private val callsLock = Mutex()

    /**
     * The client of this mailbox. With a [dispatcher] (the test's), a request runs at once
     * up to its gate, so a test can assert a request was NOT sent without waiting.
     */
    fun client(dispatcher: CoroutineDispatcher? = null): RavelryApiClient {
        val handler: MockRequestHandler = { request ->
            val path = request.url.encodedPath
            callsLock.withLock { calls += "${request.method.value} $path" }
            val folder = request.url.parameters["folder"]
            val listed = when (folder) {
                "inbox" -> inbox
                "sent" -> sent
                else -> archived
            }
            val number = request.url.parameters["page"]?.toIntOrNull() ?: 1
            val body = page(
                *listed.toTypedArray(),
                number = number,
                count = pageCounts[folder] ?: 1,
            )
            val key = if (folder != null) "GET $folder" else "${request.method.value} $path"
            arrival(key).complete(Unit)
            holds[key]?.await()
            if (request.method.value == gatedMethod) {
                callsLock.withLock {
                    inFlight++
                    maxInFlight = maxOf(maxInFlight, inFlight)
                    if (inFlight == 4) fourInFlight.complete(Unit)
                }
                actionGate?.await()
                callsLock.withLock { inFlight-- }
            }
            if (request.method.value == rateLimitMethod) {
                respond("{}", HttpStatusCode.TooManyRequests, headersOf("Retry-After", "0"))
            } else if (path in failing) {
                respond("{}", HttpStatusCode.InternalServerError, jsonHeaders)
            } else if (path == "/messages/list.json") {
                respond(body, HttpStatusCode.OK, jsonHeaders)
            } else {
                respond("""{"message":${msg(1, "x")}}""", HttpStatusCode.OK, jsonHeaders)
            }
        }
        val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = dispatcher ?: Dispatchers.Unconfined
                addHandler(handler)
            },
        )
        val http = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(http, FakeFeedTokenStorage())
    }

    fun actions() = calls.filter { !it.endsWith("list.json") }

    private companion object {
        val jsonHeaders = headersOf("Content-Type", ContentType.Application.Json.toString())
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MessageThreadActionsTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    /** Two-message conversation (inbox 1, sent reply 2) plus an unrelated one (3). */
    private fun mailbox() = Mailbox(
        inbox = listOf(
            msg(1, "Yarn talk", read = false),
            msg(3, "Other", sender = "pal", read = true),
        ),
        sent = listOf(reply),
    )

    private val reply =
        msg(2, "Re: Yarn talk", sender = "yarnie", recipient = "friend", parent = 1)

    private suspend fun kotlinx.coroutines.test.TestScope.loaded(
        box: Mailbox,
        dispatcher: CoroutineDispatcher? = null,
    ): MessagesViewModel {
        val vm = MessagesViewModel(box.client(dispatcher), this)
        vm.load(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        return vm
    }

    private fun MessagesViewModel.rootIds() =
        (state.value as MessagesState.Loaded).threads.map { it.rootId }

    @Test
    fun `save archives the received messages and moves the whole conversation to Saved`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            var changed = 0

            vm.saveThread(1) { changed++ }
            awaitChildren(coroutineContext[Job]!!)

            // Not the sent reply 2: Ravelry leaves a sent copy in `sent`.
            assertEquals(listOf("POST /messages/1/archive.json"), box.actions())
            assertEquals(listOf(3L), vm.rootIds())
            assertEquals(1, changed)
            val event = vm.actionEvents.first()
            assertEquals(MessageActionKind.SAVED, event.kind)
            assertEquals(listOf(1L), event.undoIds)
        }

    @Test
    fun `a saved conversation shows in the Saved view and not in the inbox`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = loaded(mailbox())
            vm.saveThread(1)
            awaitChildren(coroutineContext[Job]!!)

            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)

            val saved = assertIs<MessagesState.Loaded>(vm.state.value)
            assertEquals(MessageListView.SAVED, saved.view)
            assertEquals(listOf(1L), saved.threads.map { it.rootId })
            assertEquals(2, saved.threads.single().messages.size)
        }

    @Test
    fun `a failed save puts the conversation back and reports it`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            box.failing += "/messages/1/archive.json"
            var changed = 0

            vm.saveThread(1) { changed++ }
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
            assertEquals(0, changed)
            assertEquals(MessageActionKind.FAILED, vm.actionEvents.first().kind)
        }

    @Test
    fun `a partly failed save moves back only the message that failed`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            box.inbox += msg(4, "Re: Re: Yarn talk", parent = 2)
            val vm = loaded(box)
            box.failing += "/messages/4/archive.json"

            vm.saveThread(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(MessageActionKind.PARTIALLY_FAILED, vm.actionEvents.first().kind)
            // A received message stays in the inbox, so the sent reply 2 stays with it.
            val inbox = vm.loaded().threads.single { 4L in it.messages.map { m -> m.id } }
            assertEquals(listOf(2L, 4L), inbox.messages.map { it.id })
            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)
            val saved = (vm.state.value as MessagesState.Loaded).threads.single()
            assertEquals(listOf(1L), saved.messages.map { it.id })
        }

    @Test
    fun `undo of a save unarchives the same messages`() = runTest(UnconfinedTestDispatcher()) {
        val box = mailbox()
        val vm = loaded(box)
        vm.saveThread(1)
        awaitChildren(coroutineContext[Job]!!)
        val undo = vm.actionEvents.first().undoIds

        vm.moveToInbox(undo)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(
            listOf("POST /messages/1/unarchive.json"),
            box.actions().filter { it.endsWith("unarchive.json") },
        )
        assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        assertEquals(MessageActionKind.MOVED_TO_INBOX, vm.actionEvents.first().kind)
    }

    @Test
    fun `move to inbox from the Saved view unarchives the conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = emptyList(), archived = listOf(msg(5, "Kept")))
            val vm = loaded(box)
            vm.showView(MessageListView.SAVED)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(5L), vm.rootIds())

            vm.moveThreadToInbox(5)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue("POST /messages/5/unarchive.json" in box.actions())
            assertEquals(emptyList(), vm.rootIds())
            vm.showView(MessageListView.INBOX)
            assertEquals(listOf(5L), vm.rootIds())
        }

    @Test
    fun `the Saved view fetches the archived folder once`() = runTest(UnconfinedTestDispatcher()) {
        val box = Mailbox(inbox = emptyList(), archived = listOf(msg(5, "Kept")))
        val vm = loaded(box)

        vm.showView(MessageListView.SAVED)
        awaitChildren(coroutineContext[Job]!!)
        vm.showView(MessageListView.INBOX)
        vm.showView(MessageListView.SAVED)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(1, box.calls.count { it == "GET /messages/list.json" } - 2)
    }

    /** One conversation of [count] messages: the root 1 in the inbox and replies 2..count. */
    private fun bigConversation(count: Int, content: String? = "<p>Hi</p>") = Mailbox(
        inbox = listOf(msg(1, "Big", read = true, content = content)) +
            (2..count).map { msg(it.toLong(), "Re: Big", parent = 1, content = content) },
    )

    @Test
    fun `a delete sends at most four requests at the same time`() = runTest(UnconfinedTestDispatcher()) {
        val box = bigConversation(10)
        val vm = loaded(box, pinToTestScheduler())
        box.gatedMethod = "DELETE"
        box.actionGate = CompletableDeferred()

        vm.deleteThread(1)
        box.fourInFlight.awaitArrival()
        box.actionGate!!.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(10, box.calls.count { it.startsWith("DELETE ") })
        assertEquals(4, box.maxInFlight)
    }

    @Test
    fun `a 429 on a delete stops the requests that have not started and keeps those messages`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = bigConversation(10)
            val vm = loaded(box)
            box.rateLimitMethod = "DELETE"

            vm.deleteThread(1)
            awaitChildren(coroutineContext[Job]!!)

            val sent = box.calls.count { it.startsWith("DELETE ") }
            assertTrue(sent in 1..4, "DELETE requests sent: $sent")
            assertEquals(listOf(1L), vm.rootIds())
            assertEquals(MessageActionKind.FAILED, vm.actionEvents.first().kind)
        }

    @Test
    fun `the body backfill requests at most four messages at the same time`() =
        runTest(UnconfinedTestDispatcher()) {
        val box = bigConversation(10, content = null)
        val vm = loaded(box, pinToTestScheduler())
        box.gatedMethod = "GET"
        box.actionGate = CompletableDeferred()

        vm.openThread(rootId = 1)
        box.fourInFlight.awaitArrival()
        box.actionGate!!.complete(Unit)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(10, box.calls.count { it.startsWith("GET /messages/") && !it.endsWith("list.json") })
        assertEquals(4, box.maxInFlight)
    }

    @Test
    fun `delete removes every message of the conversation with DELETE`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            var changed = 0

            vm.deleteThread(1) { changed++ }
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                setOf("DELETE /messages/1.json", "DELETE /messages/2.json"),
                box.actions().toSet(),
            )
            assertEquals(listOf(3L), vm.rootIds())
            assertEquals(1, changed)
            assertEquals(MessageActionKind.DELETED, vm.actionEvents.first().kind)
        }

    @Test
    fun `a failed delete brings the conversation back`() = runTest(UnconfinedTestDispatcher()) {
        val box = mailbox()
        val vm = loaded(box)
        box.failing += setOf("/messages/1.json", "/messages/2.json")

        vm.deleteThread(1)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        assertEquals(MessageActionKind.FAILED, vm.actionEvents.first().kind)
    }

    @Test
    fun `mark unread flags the received messages and skips sent copies`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(
                inbox = listOf(msg(1, "Yarn talk", read = true)),
                sent = listOf(reply),
            )
            val vm = loaded(box)
            var changed = 0

            vm.markThreadUnread(1) { changed++ }
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("POST /messages/1/mark_unread.json"), box.actions())
            val thread = (vm.state.value as MessagesState.Loaded).threads.single()
            assertTrue(thread.hasUnread)
            assertEquals(1, changed)
            assertEquals(MessageActionKind.MARKED_UNREAD, vm.actionEvents.first().kind)
        }

    @Test
    fun `mark unread applies only to a conversation with a read received message`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = loaded(mailbox())
            val threads = (vm.state.value as MessagesState.Loaded).threads

            // 1 is unread already, so only 3 (read, received) qualifies.
            assertTrue(!vm.canMarkUnread(threads.single { it.rootId == 1L }))
            assertTrue(vm.canMarkUnread(threads.single { it.rootId == 3L }))
        }

    @Test
    fun `a failed mark unread leaves the conversation read`() =
        runTest(UnconfinedTestDispatcher()) {
        val box = Mailbox(inbox = listOf(msg(1, "Yarn talk", read = true)))
        val vm = loaded(box)
        box.failing += "/messages/1/mark_unread.json"

        vm.markThreadUnread(1)
        awaitChildren(coroutineContext[Job]!!)

        assertTrue(!(vm.state.value as MessagesState.Loaded).threads.single().hasUnread)
        assertEquals(MessageActionKind.FAILED, vm.actionEvents.first().kind)
    }

    @Test
    fun `saving the open conversation closes it`() = runTest(UnconfinedTestDispatcher()) {
        val box = mailbox()
        val vm = loaded(box)
        vm.openThread(1)
        awaitChildren(coroutineContext[Job]!!)
        assertTrue(vm.openThread.value != null)

        vm.saveThread(1)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(null, vm.openThread.value)
    }

    @Test
    fun `an action on an unknown conversation sends nothing`() =
        runTest(UnconfinedTestDispatcher()) {
        val box = mailbox()
        val vm = loaded(box)

        vm.saveThread(999)
        vm.deleteThread(999)
        vm.markThreadUnread(999)
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(emptyList(), box.actions())
    }

    // ---- Review round 1 (#747): races, logout, lookups ---------------------------------

    private suspend fun kotlinx.coroutines.test.TestScope.settle() =
        awaitChildren(coroutineContext[Job]!!)

    private fun MessagesViewModel.loaded() = assertIs<MessagesState.Loaded>(state.value)

    /** Waits until the list is loaded and no refresh runs. */
    private suspend fun MessagesViewModel.refreshed() =
        state.first { it is MessagesState.Loaded && !it.refreshing }

    /** No action event is waiting: the channel is empty. */
    private suspend fun MessagesViewModel.noEvent() =
        assertNull(withTimeoutOrNull(100) { actionEvents.first() })

    @Test
    fun `a failed action that outlives logout writes nothing into the next session`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val gate = CompletableDeferred<Unit>()
            box.holds["DELETE /messages/1.json"] = gate
            box.failing += "/messages/1.json"
            vm.deleteThread(1)
            box.arrival("DELETE /messages/1.json").await()

            vm.resetSession()
            box.inbox = listOf(msg(7, "New account", sender = "other", recipient = "newbie"))
            box.sent = emptyList()
            vm.load(Username("newbie"))
            settle()
            gate.complete(Unit)
            settle()

            assertEquals(listOf(7L), vm.rootIds())
            vm.noEvent()
        }

    @Test
    fun `a Saved fetch that outlives logout adds nothing to the next session`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = emptyList(), archived = listOf(msg(5, "Old account")))
            val vm = loaded(box)
            val gate = CompletableDeferred<Unit>()
            box.holds["GET archived"] = gate
            vm.showView(MessageListView.SAVED)
            box.arrival("GET archived").await()

            vm.resetSession()
            box.archived = emptyList()
            vm.load(Username("newbie"))
            settle()
            gate.complete(Unit)
            settle()

            assertEquals(MessageListView.INBOX, vm.loaded().view)
            vm.showView(MessageListView.SAVED)
            settle()
            assertEquals(emptyList(), vm.rootIds())
        }

    @Test
    fun `an action event no screen showed before logout is dropped`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = loaded(mailbox())
            vm.saveThread(1)
            settle()

            vm.resetSession()

            vm.noEvent()
        }

    @Test
    fun `a refresh that started before a delete does not bring the conversation back`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val lists = box.holdLists()
            vm.refresh()

            vm.deleteThread(1)
            assertEquals(MessageActionKind.DELETED, vm.actionEvents.first().kind)
            lists.complete(Unit)
            settle()

            assertEquals(listOf(3L), vm.rootIds())
        }

    @Test
    fun `a delete that fails after a refresh brings the conversation back once`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val gate = CompletableDeferred<Unit>()
            box.holds["DELETE /messages/1.json"] = gate
            box.failing += "/messages/1.json"
            vm.deleteThread(1)

            vm.refresh()
            vm.refreshed()
            assertEquals(listOf(3L), vm.rootIds())
            gate.complete(Unit)
            settle()

            val back = vm.loaded().threads.single { it.rootId == 1L }
            assertEquals(listOf(1L), back.messages.map { it.id })
            assertEquals(MessageActionKind.PARTIALLY_FAILED, vm.actionEvents.first().kind)
        }

    @Test
    fun `a refresh that started before a save does not move the conversation back`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val lists = box.holdLists()
            vm.refresh()

            vm.saveThread(1)
            assertEquals(MessageActionKind.SAVED, vm.actionEvents.first().kind)
            lists.complete(Unit)
            settle()

            assertEquals(listOf(3L), vm.rootIds())
            // The next refresh started after the save, so the server state decides again.
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            box.archived = listOf(msg(1, "Yarn talk", folder = "saved"))
            vm.refresh()
            settle()
            assertEquals(listOf(3L), vm.rootIds())
        }

    @Test
    fun `a failed save keeps what a refresh reported meanwhile`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = listOf(msg(1, "Yarn talk")))
            val vm = loaded(box)
            vm.showView(MessageListView.SAVED)
            vm.showView(MessageListView.INBOX)
            settle()
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/1/archive.json"] = gate
            box.failing += "/messages/1/archive.json"
            vm.saveThread(1)
            // Saved on the website meanwhile, and a refresh reports it.
            box.inbox = emptyList()
            box.archived = listOf(msg(1, "Yarn talk", folder = "saved"))
            vm.refresh()
            vm.refreshed()

            gate.complete(Unit)
            settle()

            assertEquals(emptyList(), vm.rootIds())
            vm.showView(MessageListView.SAVED)
            assertEquals(listOf(1L), vm.rootIds())
        }

    @Test
    fun `a refresh that started before mark unread does not make the conversation read`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val lists = box.holdLists()
            vm.refresh()

            vm.markThreadUnread(3)
            assertEquals(MessageActionKind.MARKED_UNREAD, vm.actionEvents.first().kind)
            lists.complete(Unit)
            settle()

            assertTrue(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
        }

    @Test
    fun `mark unread waits for a mark read still in flight`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/1/mark_read.json"] = gate
            vm.openThread(1)
            box.arrival("POST /messages/1/mark_read.json").await()
            val thread = vm.loaded().threads.single { it.rootId == 1L }
            assertTrue(vm.canMarkUnread(thread))

            vm.markThreadUnread(1)
            vm.noEvent()
            assertEquals(listOf("POST /messages/1/mark_read.json"), box.actions())
            gate.complete(Unit)
            settle()

            assertEquals(
                listOf("POST /messages/1/mark_read.json", "POST /messages/1/mark_unread.json"),
                box.actions(),
            )
            assertTrue(vm.loaded().threads.single { it.rootId == 1L }.hasUnread)
        }

    @Test
    fun `undo after a refresh still unarchives the saved messages`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.saveThread(1)
            settle()
            val undo = vm.actionEvents.first().undoIds
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            box.archived = listOf(msg(1, "Yarn talk", read = false, folder = "saved"))
            vm.refresh()
            settle()

            vm.moveToInbox(undo)
            settle()

            assertEquals(
                listOf("POST /messages/1/unarchive.json"),
                box.actions().filter { it.endsWith("unarchive.json") },
            )
            assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        }

    @Test
    fun `undo unarchives a message the list no longer holds and shows it again`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.showView(MessageListView.SAVED)
            vm.showView(MessageListView.INBOX)
            settle()
            vm.saveThread(1)
            settle()
            val undo = vm.actionEvents.first().undoIds
            // The Saved listing no longer has it, so the refresh drops it from the list.
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            vm.refresh()
            settle()
            box.inbox = mailbox().inbox

            vm.moveToInbox(undo)
            settle()

            assertTrue("POST /messages/1/unarchive.json" in box.actions())
            assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        }

    @Test
    fun `a saved conversation keeps its sent copy in Saved after a refresh`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.showView(MessageListView.SAVED)
            vm.showView(MessageListView.INBOX)
            settle()
            vm.saveThread(1)
            settle()
            // What Ravelry lists after the save: the sent copy is still in `sent`.
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            box.sent = listOf(
                msg(2, "Re: Yarn talk", "yarnie", "friend", parent = 1, folder = "sent"),
            )
            box.archived = listOf(msg(1, "Yarn talk", folder = "saved"))
            vm.refresh()
            settle()

            assertEquals(listOf(3L), vm.rootIds())
            vm.showView(MessageListView.SAVED)
            assertEquals(listOf(1L, 2L), vm.loaded().threads.single().messages.map { it.id })
        }

    @Test
    fun `a conversation of sent messages only has nothing to save`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = emptyList(), sent = listOf(reply))
            val vm = loaded(box)
            val thread = vm.loaded().threads.single()

            assertFalse(vm.canToggleSaved(thread))
            vm.saveThread(thread.rootId)
            settle()
            assertEquals(emptyList(), box.actions())
        }

    @Test
    fun `switching back to Saved while it loads fetches the archive once`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = emptyList(), archived = listOf(msg(5, "Kept")))
            val vm = loaded(box)
            val gate = CompletableDeferred<Unit>()
            box.holds["GET archived"] = gate

            vm.showView(MessageListView.SAVED)
            assertEquals(false, vm.loaded().hasMore)
            vm.showView(MessageListView.INBOX)
            vm.showView(MessageListView.SAVED)
            gate.complete(Unit)
            settle()

            assertEquals(1, box.calls.count { it == "GET /messages/list.json" } - 2)
            assertEquals(listOf(5L), vm.rootIds())
        }

    @Test
    fun `Saved chosen before the list loaded is fetched once the list is in`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = emptyList(), archived = listOf(msg(5, "Kept")))
            val vm = MessagesViewModel(box.client(), this)
            val lists = box.holdLists()
            vm.load(Username("yarnie"))

            vm.showView(MessageListView.SAVED)
            lists.complete(Unit)
            settle()

            assertEquals(MessageListView.SAVED, vm.loaded().view)
            assertEquals(listOf(5L), vm.rootIds())
        }

    @Test
    fun `delete takes the saved part of a conversation too`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(
                inbox = listOf(msg(4, "Re: Re: Yarn talk", parent = 2)),
                sent = listOf(reply),
                archived = listOf(msg(1, "Yarn talk")),
            )
            val vm = loaded(box)
            vm.showView(MessageListView.SAVED)
            settle()
            vm.showView(MessageListView.INBOX)
            val live = vm.loaded().threads.single()
            assertEquals(listOf(2L, 4L), live.messages.map { it.id })

            vm.deleteThread(live.rootId)
            settle()

            assertEquals(
                setOf(1, 2, 4).map { "DELETE /messages/$it.json" }.toSet(),
                box.actions().toSet(),
            )
            vm.showView(MessageListView.SAVED)
            assertEquals(emptyList(), vm.rootIds())
        }

    @Test
    fun `an action finds the open conversation while the list shows the other view`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.openThread(3)
            vm.showView(MessageListView.SAVED)
            settle()
            val open = assertNotNull(vm.openThread.value).thread
            assertFalse(vm.isSaved(open))

            vm.saveThread(3)
            settle()

            assertEquals(listOf("POST /messages/3/archive.json"), box.actions())
            assertEquals(listOf(3L), vm.rootIds())
        }

    @Test
    fun `an action on an unknown conversation reports a failure`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = loaded(mailbox())

            vm.deleteThread(999)

            assertEquals(MessageActionKind.FAILED, vm.actionEvents.first().kind)
        }

    // ---- Review round 2 (#747) ------------------------------------------------------

    @Test
    fun `opening a conversation after mark unread makes it read again`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.markThreadUnread(3)
            settle()
            assertTrue(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)

            vm.openThread(3)
            settle()

            assertEquals(
                listOf("POST /messages/3/mark_unread.json", "POST /messages/3/mark_read.json"),
                box.actions(),
            )
            val opened = vm.loaded().threads.single { it.rootId == 3L }
            assertFalse(opened.hasUnread)
            assertTrue(vm.canMarkUnread(opened))
            // The next refresh, with the server's read copy, keeps it read.
            vm.closeThread()
            vm.refresh()
            settle()
            assertFalse(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
        }

    @Test
    fun `a refresh after mark unread settled shows the read state the server reports`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.markThreadUnread(3)
            settle()
            assertTrue(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)

            // Read on the website after the mark unread landed: the refresh reports it read.
            vm.refresh()
            settle()

            assertFalse(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
        }

    @Test
    fun `a next page that started before a save does not move the conversation back`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            box.pageCounts["inbox"] = 2
            val vm = loaded(box)
            assertTrue(vm.loaded().hasMore)
            val gate = CompletableDeferred<Unit>()
            box.holds["GET inbox"] = gate
            // Page 2 lists message 1 again, still in the inbox: it is from before the save.
            box.inbox = listOf(msg(1, "Yarn talk", read = false))
            vm.loadMore()
            box.arrival("GET inbox").await()

            vm.saveThread(1)
            assertEquals(MessageActionKind.SAVED, vm.actionEvents.first().kind)
            gate.complete(Unit)
            settle()

            assertEquals(listOf(3L), vm.rootIds())
            vm.showView(MessageListView.SAVED)
            settle()
            assertEquals(listOf(1L), vm.rootIds())
        }

    @Test
    fun `a refresh that started before a move to inbox keeps the conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.saveThread(1)
            settle()
            val undo = vm.actionEvents.first().undoIds
            // The server state after the save. The Saved view was never opened, so a
            // refresh does not fetch the archived folder.
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            val lists = box.holdLists()
            vm.refresh()

            vm.moveToInbox(undo)
            assertEquals(MessageActionKind.MOVED_TO_INBOX, vm.actionEvents.first().kind)
            lists.complete(Unit)
            settle()

            assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        }

    // ---- Review round 3 (#747) ------------------------------------------------------

    @Test
    fun `opening a conversation while mark unread runs sends mark read after it`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            // On the test's dispatcher, a mark read sent by openThread arrives before it returns.
            val vm = loaded(box, pinToTestScheduler())
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/3/mark_unread.json"] = gate
            vm.markThreadUnread(3)
            box.arrival("POST /messages/3/mark_unread.json").await()

            vm.openThread(3)
            // The mark read waits: sent now, it could reach the server first.
            assertEquals(listOf("POST /messages/3/mark_unread.json"), box.actions())
            gate.complete(Unit)
            settle()

            assertEquals(
                listOf("POST /messages/3/mark_unread.json", "POST /messages/3/mark_read.json"),
                box.actions(),
            )
            assertFalse(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
            // The open won, so no "Marked unread" snackbar.
            vm.noEvent()
        }

    @Test
    fun `a second open while mark unread waits for the first open marks the conversation read`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/1/mark_read.json"] = gate
            vm.openThread(1)
            box.arrival("POST /messages/1/mark_read.json").await()
            vm.markThreadUnread(1)

            vm.openThread(1)
            gate.complete(Unit)
            settle()

            assertEquals(
                listOf(
                    "POST /messages/1/mark_read.json",
                    "POST /messages/1/mark_unread.json",
                    "POST /messages/1/mark_read.json",
                ),
                box.actions(),
            )
            assertFalse(vm.loaded().threads.single { it.rootId == 1L }.hasUnread)
            vm.noEvent()
        }

    @Test
    fun `a next page after mark unread settled shows the read state the server reports`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            box.pageCounts["inbox"] = 2
            val vm = loaded(box)
            // A held copy wins over a page's copy (see groupIntoThreads), so only a message
            // the list dropped shows the order. A refresh that started before the mark
            // unread drops 3, which moved to page 2, but cannot settle its mark unread.
            box.inbox = listOf(msg(1, "Yarn talk", read = false))
            val lists = box.holdLists()
            vm.refresh()
            vm.markThreadUnread(3)
            assertEquals(MessageActionKind.MARKED_UNREAD, vm.actionEvents.first().kind)
            lists.complete(Unit)
            settle()
            assertEquals(listOf(1L), vm.rootIds())

            // Read on the website after the mark unread landed: page 2 lists 3, read.
            box.inbox = listOf(msg(3, "Other", sender = "pal", read = true))
            vm.loadMore()
            settle()

            assertFalse(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
        }

    @Test
    fun `a Saved fetch after mark unread settled shows the read state the server reports`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            // Saved and read on the website. A refresh that started before the mark unread
            // drops 3 from the list but cannot settle its mark unread.
            box.inbox = listOf(msg(1, "Yarn talk", read = false))
            box.archived = listOf(msg(3, "Other", sender = "pal", read = true, folder = "saved"))
            val lists = box.holdLists()
            vm.refresh()
            vm.markThreadUnread(3)
            assertEquals(MessageActionKind.MARKED_UNREAD, vm.actionEvents.first().kind)
            lists.complete(Unit)
            settle()
            assertEquals(listOf(1L), vm.rootIds())

            vm.showView(MessageListView.SAVED)
            settle()

            assertFalse(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
        }

    @Test
    fun `a next page during a refresh keeps a move to inbox that the page did not list`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            box.pageCounts["inbox"] = 2
            val vm = loaded(box)
            vm.saveThread(1)
            settle()
            val undo = vm.actionEvents.first().undoIds
            // The server state after the save. Holding `sent` holds the refresh alone: the
            // next page fetches only the inbox, the one folder with one more page.
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            val gate = CompletableDeferred<Unit>()
            box.holds["GET sent"] = gate
            vm.refresh()
            box.arrival("GET sent").await()
            vm.moveToInbox(undo)
            assertEquals(MessageActionKind.MOVED_TO_INBOX, vm.actionEvents.first().kind)

            vm.loadMore()
            vm.state.first { it is MessagesState.Loaded && !it.loadingMore }
            gate.complete(Unit)
            settle()

            assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        }

    @Test
    fun `a Saved fetch during a refresh keeps a move to inbox that it did not list`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            vm.saveThread(1)
            settle()
            val undo = vm.actionEvents.first().undoIds
            // The server state after the save. The held refresh lists 1 in neither folder,
            // and the Saved fetch below, made after the move to inbox, does not list it.
            box.inbox = listOf(msg(3, "Other", sender = "pal"))
            val gate = CompletableDeferred<Unit>()
            box.holds["GET sent"] = gate
            vm.refresh()
            box.arrival("GET sent").await()
            vm.moveToInbox(undo)
            assertEquals(MessageActionKind.MOVED_TO_INBOX, vm.actionEvents.first().kind)

            vm.showView(MessageListView.SAVED)
            // The refresh runs on, but the Saved fetch has returned.
            vm.state.first { it is MessagesState.Loaded && !it.refreshing }
            vm.showView(MessageListView.INBOX)
            gate.complete(Unit)
            settle()

            assertEquals(setOf(1L, 3L), vm.rootIds().toSet())
        }

    // ---- Review round 1 (#749) ------------------------------------------------------

    @Test
    fun `opening a conversation after a failed mark unread does not wait for it`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box, pinToTestScheduler())
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/3/mark_unread.json"] = gate
            box.failing += "/messages/3/mark_unread.json"
            vm.markThreadUnread(3)
            box.arrival("POST /messages/3/mark_unread.json").await()
            vm.openThread(3)
            gate.complete(Unit)
            settle()

            // The failed mark_unread released the wait, and the open sent its mark_read.
            assertEquals(
                listOf("POST /messages/3/mark_unread.json", "POST /messages/3/mark_read.json"),
                box.actions(),
            )
            assertFalse(vm.loaded().threads.single { it.rootId == 3L }.hasUnread)
        }

    @Test
    fun `resetting the session during the wait for mark unread sends no mark read`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box, pinToTestScheduler())
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/3/mark_unread.json"] = gate
            vm.markThreadUnread(3)
            box.arrival("POST /messages/3/mark_unread.json").await()
            vm.openThread(3)

            vm.resetSession()
            gate.complete(Unit)
            settle()

            assertEquals(listOf("POST /messages/3/mark_unread.json"), box.actions())
        }

    @Test
    fun `bodies of a reopened conversation load while its mark unread is held`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = Mailbox(inbox = listOf(msg(3, "Other", sender = "pal", content = null)))
            val vm = loaded(box, pinToTestScheduler())
            val gate = CompletableDeferred<Unit>()
            box.holds["POST /messages/3/mark_unread.json"] = gate
            vm.markThreadUnread(3)
            box.arrival("POST /messages/3/mark_unread.json").await()

            vm.openThread(3)

            // The body request goes out at once, ahead of the held mark_unread.
            box.arrival("GET /messages/3.json").await()
            assertTrue("GET /messages/3.json" in box.actions())
            gate.complete(Unit)
            settle()
        }
}
