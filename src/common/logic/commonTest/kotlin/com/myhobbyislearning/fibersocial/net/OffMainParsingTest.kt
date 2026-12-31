package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.chat.CHAT_PAGE_HISTORY_HTML
import com.myhobbyislearning.fibersocial.chat.CHAT_USERS_RESPONSE
import com.myhobbyislearning.fibersocial.chat.GROUP_PAGE_CHAT_BOX_HTML
import com.myhobbyislearning.fibersocial.chat.ChatPageParser
import com.myhobbyislearning.fibersocial.events.GROUP_PAGE_HTML
import com.myhobbyislearning.fibersocial.events.GroupEventsParser
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.html.bodyDocument
import com.myhobbyislearning.fibersocial.feed.html.summaryDocument
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import com.myhobbyislearning.fibersocial.feed.forumPostJson
import com.myhobbyislearning.fibersocial.feed.topicDetailJson
import com.myhobbyislearning.fibersocial.feed.topicsJson
import com.myhobbyislearning.fibersocial.messages.Message
import com.myhobbyislearning.fibersocial.messages.MessageFolder
import com.myhobbyislearning.fibersocial.messages.messageDocument
import com.myhobbyislearning.fibersocial.messages.messagePreviewLine
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.withRealTimeout
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.headersOf
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

/**
 * Decoding and parsing must not run on the caller's dispatcher: the view models' scopes run
 * on the main thread. Each test swaps [ParseDispatcher] for a recording dispatcher, runs one
 * path, and asserts the path handed work to it. Without `offMain` in the path, nothing is
 * dispatched and the count stays 0.
 */
class OffMainParsingTest {

    /** Runs each task inline (deterministic, no threads) and counts how many it got. */
    private class RecordingDispatcher : CoroutineDispatcher() {
        var dispatched = 0
            private set

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatched++
            block.run()
        }
    }

    /**
     * Runs [block] with a [RecordingDispatcher] as [ParseDispatcher] and returns how often it
     * was used. Build every client BEFORE calling this: `inlineMockEngine` and
     * `suspendableRoutingApiClient` set [ParseDispatcher] when they build an engine, so a
     * client built inside [block] replaces the recorder and the count stays 0.
     */
    private suspend fun recording(block: suspend () -> Unit): Int {
        val recorder = RecordingDispatcher()
        val previous = ParseDispatcher.dispatcher
        ParseDispatcher.dispatcher = recorder
        try {
            block()
        } finally {
            ParseDispatcher.dispatcher = previous
        }
        return recorder.dispatched
    }

    private val group = Group(id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L))

    private fun htmlClient(body: String) = RavelryApiClient(
        HttpClient(
            inlineMockEngine {
                respond(body, headers = headersOf("Content-Type", ContentType.Text.Html.toString()))
            },
        ),
        FakeFeedTokenStorage(),
    )

    @Test
    fun `a topic list is decoded off the caller's dispatcher`() = runTest {
        val client = routingApiClient { topicsJson(1L, 2L) }
        val dispatched = recording { client.getGroupTopics(ForumId(42L)) }
        assertTrue(dispatched > 0)
    }

    @Test
    fun `a topic detail is decoded off the caller's dispatcher`() = runTest {
        val client = routingApiClient { topicDetailJson(7L) }
        val dispatched = recording { client.getTopicDetail(TopicId(7L)) }
        assertTrue(dispatched > 0)
    }

    @Test
    fun `post bodies are parsed off the caller's dispatcher and kept on the post`() = runTest {
        val client = routingApiClient {
            """{"posts":[{"id":5,"body":"**bold** text","body_html":"<p><strong>bold</strong> text</p>"}]}"""
        }
        var posts: List<Post> = emptyList()
        val dispatched = recording { posts = client.getTopicPosts(TopicId(1L)).posts }
        assertTrue(dispatched > 0)
        val post = posts.single()
        assertNotNull(post.parsedBody)
        // The screen reads the kept document: no second parse of the same text.
        assertTrue(post.bodyDocument() === post.parsedBody!!.document)
    }

    @Test
    fun `a post whose text changed does not show its stale document`() = runTest {
        val client = routingApiClient { """{"posts":[{"id":5,"body":"old","body_html":"<p>old</p>"}]}""" }
        val post = client.getTopicPosts(TopicId(1L)).posts.single()
        val edited = post.copy(body = "new", bodyHtml = "<p>new</p>")
        assertTrue(edited.bodyDocument() !== post.parsedBody!!.document)
        assertEquals(post.copy(body = "new", bodyHtml = "<p>new</p>", parsedBody = null).bodyDocument(), edited.bodyDocument())
    }

    @Test
    fun `a feed card summary is parsed off the caller's dispatcher and kept on the card`() = runTest {
        val repo = FeedRepository(
            routingApiClient { path ->
                if (path.contains("/forums/")) topicsJson(7L)
                else topicDetailJson(7L, summary = "Hello summary")
            },
            messagesEnabled = true,
        )
        var item: com.myhobbyislearning.fibersocial.feed.models.FeedItem? = null
        val dispatched = recording { item = repo.getFeedItemsPage(group, page = 1).items.single() }
        // Decode of the list, decode of the detail, parse of the summary: at least three hops.
        assertTrue(dispatched >= 3)
        val card = item!!
        assertNotNull(card.parsedSummary)
        assertTrue(card.summaryDocument() === card.parsedSummary!!.document)
    }

    @Test
    fun `a card without a summary keeps no document`() = runTest {
        val repo = FeedRepository(
            routingApiClient { path ->
                if (path.contains("/forums/")) topicsJson(7L) else topicDetailJson(7L, summary = null)
            },
            messagesEnabled = true,
        )
        assertNull(repo.getFeedItemsPage(group, page = 1).items.single().parsedSummary)
    }

    @Test
    fun `message bodies are parsed off the caller's dispatcher and kept on the message`() = runTest {
        val client = routingApiClient {
            """{"messages":[{"id":3,"content_html":"<p>Hello there</p>"},{"id":4}]}"""
        }
        var messages: List<Message> = emptyList()
        val dispatched = recording { messages = client.getMessages(MessageFolder.INBOX, full = true).messages }
        assertTrue(dispatched > 0)
        val withBody = messages.first { it.id == 3L }
        assertNotNull(withBody.parsedBody)
        assertTrue(withBody.messageDocument() === withBody.parsedBody!!.document)
        assertEquals("Hello there", messagePreviewLine(withBody))
        assertNull(messages.first { it.id == 4L }.parsedBody)
    }

    @Test
    fun `a message whose body changed does not show its stale document`() = runTest {
        val client = routingApiClient { """{"messages":[{"id":3,"content_html":"<p>old</p>"}]}""" }
        val message = client.getMessages(MessageFolder.INBOX).messages.single()
        val changed = message.copy(contentHtml = "<p>new</p>")
        assertEquals("new", messagePreviewLine(changed))
    }

    @Test
    fun `a group page is parsed off the caller's dispatcher`() = runTest {
        val client = htmlClient(GROUP_PAGE_HTML)
        val dispatched = recording { client.getGroupPage("example-fiber-circle-2") }
        assertTrue(dispatched > 0)
    }

    @Test
    fun `a group page yields the events and the moderator flag from one parse`() {
        val info = GroupEventsParser.parsePage(GROUP_PAGE_HTML)
        assertEquals(GroupEventsParser.parse(GROUP_PAGE_HTML), info.events)
        assertEquals(GroupEventsParser.parseIsModerator(GROUP_PAGE_HTML), info.isModerator)
    }

    @Test
    fun `a chat history is parsed off the caller's dispatcher`() = runTest {
        val client = htmlClient("<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>")
        val dispatched = recording { client.getChatHistory(25058L) }
        assertTrue(dispatched > 0)
    }

    @Test
    fun `the chat users answer is parsed off the caller's dispatcher`() = runTest {
        val client = htmlClient(CHAT_USERS_RESPONSE)
        val dispatched = recording { client.getChatUsers(25058L) }
        assertTrue(dispatched > 0)
    }

    @Test
    fun `the chat id of a group page is the same from either reader`() {
        // The fixture page has no chat box (both readers give null); the chat box page has one.
        val withChat = "<html><body>$GROUP_PAGE_CHAT_BOX_HTML</body></html>"
        assertEquals(GroupEventsParser.parsePage(GROUP_PAGE_HTML).chatId, ChatPageParser.parseChatId(GROUP_PAGE_HTML))
        assertEquals(25058L, GroupEventsParser.parsePage(withChat).chatId)
        assertEquals(GroupEventsParser.parsePage(withChat).chatId, ChatPageParser.parseChatId(withChat))
    }

    @Test
    fun `the current user is decoded off the caller's dispatcher`() = runTest {
        val client = routingApiClient { """{"user":{"id":42,"username":"yarnie"}}""" }
        val dispatched = recording { client.getCurrentUser() }
        assertTrue(dispatched > 0)
    }

    @Test
    fun `the group memberships page is read off the caller's dispatcher`() = runTest {
        val client = routingApiClient { path ->
            if (path.contains("groups/search")) {
                """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42}]}"""
            } else {
                """<a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>"""
            }
        }
        val dispatched = recording {
            client.getUserGroupsResult(com.myhobbyislearning.fibersocial.feed.models.Username("yarnie"))
        }
        assertTrue(dispatched >= 2)
    }

    /** Takes the work it receives and keeps it until the test runs it. */
    private class HoldingDispatcher : CoroutineDispatcher() {
        val held = Channel<Runnable>(Channel.UNLIMITED)

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            held.trySend(block)
        }
    }

    /**
     * Starts [call], cancels it while its decode waits on the parse dispatcher and returns what
     * [call] threw. The decode does not run before the cancel, so the cancel reaches `offMain`.
     */
    private suspend fun kotlinx.coroutines.CoroutineScope.thrownWhenCancelledDuringDecode(
        call: suspend () -> Unit,
    ): Throwable? {
        val holder = HoldingDispatcher()
        val previous = ParseDispatcher.dispatcher
        ParseDispatcher.dispatcher = holder
        try {
            val outcome = CompletableDeferred<Throwable?>()
            val job = launch(Dispatchers.Default) {
                try {
                    call()
                    outcome.complete(null)
                } catch (e: Throwable) {
                    outcome.complete(e)
                }
            }
            val work = withRealTimeout { holder.held.receive() }
            job.cancel()
            // `withContext` ends only after the work it started has ended, so run it now.
            work.run()
            val thrown = withRealTimeout { outcome.await() }
            job.join()
            return thrown
        } finally {
            ParseDispatcher.dispatcher = previous
        }
    }

    @Test
    fun `a reply cancelled during its decode is a cancellation and not a bad response`() = runTest {
        val client = routingApiClient { forumPostJson(id = 9L, body = "hi", bodyHtml = "<p>hi</p>") }
        val thrown = thrownWhenCancelledDuringDecode { client.postReply(TopicId(1L), "hi") }
        assertIs<CancellationException>(thrown)
    }

    @Test
    fun `an edit cancelled during its decode is a cancellation and not a bad response`() = runTest {
        val client = routingApiClient { forumPostJson(id = 9L, body = "hi", bodyHtml = "<p>hi</p>") }
        val thrown = thrownWhenCancelledDuringDecode { client.editPost(9L, "hi") }
        assertIs<CancellationException>(thrown)
    }

    @Test
    fun `a reply with an undecodable response still reports a bad response`() = runTest {
        val client = routingApiClient { "not json" }
        val failure = runCatching { client.postReply(TopicId(1L), "hi") }.exceptionOrNull()
        assertIs<IllegalStateException>(failure)
    }
}
