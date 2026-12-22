package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private fun msg(
    id: Long,
    subject: String,
    sender: String = "friend",
    recipient: String = "yarnie",
    read: Boolean = true,
    parent: Long? = null,
) = """{"id":$id,"subject":"$subject","sender":{"username":"$sender"},
    "recipient":{"username":"$recipient"},"sent_at":"2026/07/03 1${id % 10}:00:00 +0000",
    "read_message":$read,"parent_message_id":${parent ?: "null"},"content_html":"<p>Hi</p>"}"""

private fun page(vararg messages: String) =
    """{"messages":[${messages.joinToString(",")}],""" +
        """"paginator":{"page":1,"page_count":1,"results":${messages.size}}}"""

/** Records every request as "METHOD path" and fails the ones whose path is in [failing]. */
private class Mailbox(
    val inbox: List<String>,
    val sent: List<String> = emptyList(),
    val archived: List<String> = emptyList(),
    val failing: MutableSet<String> = mutableSetOf(),
) {
    val calls = mutableListOf<String>()

    /** Requests arrive in parallel (one per message), so the log needs a lock. */
    private val callsLock = Mutex()

    fun client(): RavelryApiClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            callsLock.withLock { calls += "${request.method.value} $path" }
            if (path in failing) {
                respond("{}", HttpStatusCode.InternalServerError, jsonHeaders)
            } else if (path == "/messages/list.json") {
                val body = when (request.url.parameters["folder"]) {
                    "inbox" -> page(*inbox.toTypedArray())
                    "sent" -> page(*sent.toTypedArray())
                    else -> page(*archived.toTypedArray())
                }
                respond(body, HttpStatusCode.OK, jsonHeaders)
            } else {
                respond("""{"message":${msg(1, "x")}}""", HttpStatusCode.OK, jsonHeaders)
            }
        }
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

    private suspend fun kotlinx.coroutines.test.TestScope.loaded(box: Mailbox): MessagesViewModel {
        val vm = MessagesViewModel(box.client(), this)
        vm.load(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)
        return vm
    }

    private fun MessagesViewModel.rootIds() =
        (state.value as MessagesState.Loaded).threads.map { it.rootId }

    @Test
    fun `save archives every message of the conversation and moves it to Saved`() =
        runTest(UnconfinedTestDispatcher()) {
            val box = mailbox()
            val vm = loaded(box)
            var changed = 0

            vm.saveThread(1) { changed++ }
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(
                listOf("POST /messages/1/archive.json", "POST /messages/2/archive.json"),
                box.actions().sorted(),
            )
            assertEquals(listOf(3L), vm.rootIds())
            assertEquals(1, changed)
            val event = vm.actionEvents.first()
            assertEquals(MessageActionKind.SAVED, event.kind)
            assertEquals(setOf(1L, 2L), event.undoIds.toSet())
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
            box.failing += setOf("/messages/1/archive.json", "/messages/2/archive.json")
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
            val vm = loaded(box)
            box.failing += "/messages/2/archive.json"

            vm.saveThread(1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(MessageActionKind.PARTIALLY_FAILED, vm.actionEvents.first().kind)
            val inbox = (vm.state.value as MessagesState.Loaded).threads.single { it.rootId == 2L }
            assertEquals(listOf(2L), inbox.messages.map { it.id })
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
            setOf("POST /messages/1/unarchive.json", "POST /messages/2/unarchive.json"),
            box.actions().filter { it.endsWith("unarchive.json") }.toSet(),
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
}
