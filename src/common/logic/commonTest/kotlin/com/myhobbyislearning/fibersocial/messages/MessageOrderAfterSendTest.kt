package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private const val ME = "yarnie"

// 2026-07-03 12:00:00 UTC, the moment the reply is sent in these tests.
private val SEND_TIME = Instant.parse("2026-07-03T12:00:00Z")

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
 * A conversation of mixed direction and mixed server offsets, as Ravelry sends them:
 * root (inbound, 08:00 -0500 = 13:00Z of the previous day is NOT used; see the times below),
 * so the instants, oldest first, are 1 (09:00Z), 2 (10:00Z), 3 (11:00Z). Message 3's wire
 * time reads 06:00 -0500, which is later than the wire time of message 2 (10:00 +0000)
 * when compared as text but not as an instant; sorting by text would put 3 before 2.
 */
private val CONVERSATION = arrayOf(
    msg(1, "friend", ME, "2026/07/03 11:00:00 +0200"),
    msg(2, ME, "friend", "2026/07/03 10:00:00 +0000", parentId = 1),
    msg(3, "friend", ME, "2026/07/03 06:00:00 -0500", parentId = 2),
)
private val OTHER_THREAD = msg(10, "pal", ME, "2026/07/03 11:30:00 +0000", subject = "Other")

private class Harness(
    val listBody: () -> String,
    val replyBody: String,
    val requests: MutableList<String> = mutableListOf(),
) {
    fun client(): RavelryApiClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            requests += path
            val body = when {
                path == "/messages/3/reply.json" -> """{"message":$replyBody}"""
                path == "/messages/20.json" -> """{"message":${msg(20, ME, "friend", "2026/07/03 14:00:00 +0200", parentId = 3)}}"""
                else -> listBody()
            }
            respond(body, headers = headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        return RavelryApiClient(
            HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
            FakeFeedTokenStorage(),
        )
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MessageOrderAfterSendTest {
    private val reply = msg(20, ME, "friend", "2026/07/03 14:00:00 +0200", parentId = 3)

    private suspend fun kotlinx.coroutines.test.TestScope.openedViewModel(h: Harness): MessagesViewModel {
        val vm = MessagesViewModel(h.client(), this, now = { SEND_TIME.toEpochMilliseconds() })
        vm.load(ME)
        awaitChildren(coroutineContext[Job]!!)
        vm.openThread(1)
        awaitChildren(coroutineContext[Job]!!)
        return vm
    }

    @Test
    fun `a reply lands last in an open conversation of mixed offsets`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = openedViewModel(Harness({ list(*CONVERSATION, OTHER_THREAD) }, reply))
            assertEquals(listOf(1L, 2L, 3L), vm.openThread.value?.thread?.messages?.map { it.id })

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L, 3L, 20L), vm.openThread.value?.thread?.messages?.map { it.id })
        }

    @Test
    fun `a reply is outgoing with the server time and the thread moves to the top of the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = openedViewModel(Harness({ list(*CONVERSATION, OTHER_THREAD) }, reply))

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            val sent = vm.openThread.value!!.thread.messages.last()
            assertEquals(MessageDirection.OUTBOUND, messageDirection(sent, ME))
            // 14:00 +0200 is 12:00 UTC, not 14:00 UTC.
            assertEquals(SEND_TIME, sent.sentAt)
            val loaded = vm.state.value as MessagesState.Loaded
            assertEquals(listOf(1L, 10L), loaded.threads.map { it.rootId })
            assertEquals(SEND_TIME.toEpochMilliseconds(), loaded.threads.first().lastActivityAt)
        }

    @Test
    fun `a reply response without sender or time is repaired to outgoing and now`() =
        runTest(UnconfinedTestDispatcher()) {
            val bare = msg(20, null, null, null, parentId = null)
            val vm = openedViewModel(Harness({ list(*CONVERSATION, OTHER_THREAD) }, bare))

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            val thread = vm.openThread.value!!.thread
            assertEquals(listOf(1L, 2L, 3L, 20L), thread.messages.map { it.id })
            val sent = thread.messages.last()
            assertEquals(MessageDirection.OUTBOUND, messageDirection(sent, ME))
            assertEquals(SEND_TIME, sent.sentAt)
        }

    @Test
    fun `a reply response without a body shows its body without a manual refresh`() =
        runTest(UnconfinedTestDispatcher()) {
            val noBody = msg(20, ME, "friend", "2026/07/03 14:00:00 +0200", parentId = 3, html = null)
            val h = Harness({ list(*CONVERSATION, OTHER_THREAD) }, noBody)
            val vm = openedViewModel(h)

            vm.sendReply(rootId = 1, content = "Sounds good")
            awaitChildren(coroutineContext[Job]!!)

            val sent = vm.openThread.value!!.thread.messages.last()
            assertTrue(!sent.contentHtml.isNullOrBlank(), "the sent message shows no body")
        }

    @Test
    fun `a refresh after the send neither duplicates nor moves the reply`() =
        runTest(UnconfinedTestDispatcher()) {
            var serverHasReply = false
            val h = Harness({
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
