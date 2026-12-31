package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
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
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private const val ME = "yarnie"

private fun message(id: Long, from: String?, to: String?, minute: Int) = Message(
    id = id,
    subject = "Yarn talk",
    sender = from?.let { RavelryUser(username = Username(it)) },
    recipient = to?.let { RavelryUser(username = Username(it)) },
    sentAt = Instant.parse("2026-07-03T10:${minute.toString().padStart(2, '0')}:00Z"),
)

private fun thread(vararg messages: Message) = MessageThread(
    rootId = messages.first().id,
    messages = messages.toList(),
    subject = "Yarn talk",
    counterpart = RavelryUser(username = Username("friend")),
    lastActivityAt = null,
    hasUnread = false,
)

/** What Report refers to in a conversation: its newest received message. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MessageReportTest {

    @Test
    fun `the newest received message is reported and not a newer sent reply`() {
        val conversation = thread(
            message(1, from = "friend", to = ME, minute = 1),
            message(2, from = "friend", to = ME, minute = 2),
            message(3, from = ME, to = "friend", minute = 3),
        )

        assertEquals(2L, latestReceivedMessage(conversation, Username(ME))?.id)
    }

    @Test
    fun `a conversation with only sent messages has nothing to report`() {
        val conversation = thread(
            message(1, from = ME, to = "friend", minute = 1),
            message(2, from = ME, to = "friend", minute = 2),
        )

        assertNull(latestReceivedMessage(conversation, Username(ME)))
    }

    @Test
    fun `a message whose direction is unknown is not reported`() {
        val conversation = thread(message(1, from = null, to = "someone", minute = 1))

        assertNull(latestReceivedMessage(conversation, Username(ME)))
    }

    @Test
    fun `a received message without a sender is matched on its recipient`() {
        val conversation = thread(message(1, from = null, to = ME, minute = 1))

        assertEquals(1L, latestReceivedMessage(conversation, Username(ME))?.id)
    }

    @Test
    fun `the username match ignores case`() {
        val conversation = thread(
            message(1, from = "friend", to = ME, minute = 1),
            message(2, from = "Yarnie", to = "friend", minute = 2),
        )

        assertEquals(1L, latestReceivedMessage(conversation, Username(ME))?.id)
    }

    private fun json(id: Long, sender: String, recipient: String, parent: Long? = null) =
        """{"id":$id,"subject":"Yarn talk","sender":{"username":"$sender"},""" +
            """"recipient":{"username":"$recipient"},"sent_at":"2026/07/03 1$id:00:00 +0000",""" +
            """"read_message":true,"parent_message_id":${parent ?: "null"}}"""

    /** Serves [inbox] and [sent] as single list pages; no other request is expected. */
    private fun client(inbox: List<String>, sent: List<String>): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val listed = when (request.url.parameters["folder"]) {
                "inbox" -> inbox
                "sent" -> sent
                else -> emptyList()
            }
            val body = """{"messages":[${listed.joinToString(",")}],""" +
                """"paginator":{"page":1,"page_count":1,"results":${listed.size}}}"""
            respond(
                body,
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val http = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(http, FakeFeedTokenStorage())
    }

    @Test
    fun `the view model reports with the signed-in user it loaded for`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(
                client(
                    inbox = listOf(json(1, sender = "friend", recipient = ME)),
                    sent = listOf(
                        json(2, sender = ME, recipient = "friend", parent = 1),
                        json(5, sender = ME, recipient = "pal"),
                    ),
                ),
                this,
            )
            vm.load(Username(ME))
            awaitChildren(coroutineContext[Job]!!)
            val threads = (vm.state.value as MessagesState.Loaded).threads.associateBy { it.rootId }

            assertEquals(1L, vm.reportableMessage(threads.getValue(1))?.id)
            assertNull(vm.reportableMessage(threads.getValue(5)))
        }
}
