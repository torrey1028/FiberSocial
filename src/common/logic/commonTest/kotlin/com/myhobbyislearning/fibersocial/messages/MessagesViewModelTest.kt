package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.errorApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.routingApiClientCapturing
import com.myhobbyislearning.fibersocial.feed.sessionExpiredApiClient
import com.myhobbyislearning.fibersocial.feed.suspendableRoutingApiClient
import com.myhobbyislearning.fibersocial.testing.RequestCounter
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.awaitSignal
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import com.myhobbyislearning.fibersocial.testing.withRealTimeout
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One message as `/messages/list.json` serves it. [sender] and [recipient] are emitted as
 * JSON `null` when absent, which is the shape behind a null counterpart (system notices,
 * deleted accounts).
 */
private fun messageJson(
    id: Long,
    subject: String = "Yarn talk",
    sender: String? = "friend",
    recipient: String? = "yarnie",
    sentAt: String? = "2026/07/03 10:00:00 +0000",
    read: Boolean = true,
    parentId: Long? = null,
    contentHtml: String? = "<p>Hello there</p>",
): String {
    fun user(name: String?) =
        if (name == null) "null" else """{"username":"$name"}"""
    return """
        {
          "id": $id,
          "subject": "$subject",
          "sender": ${user(sender)},
          "recipient": ${user(recipient)},
          "sent_at": ${sentAt?.let { "\"$it\"" } ?: "null"},
          "read_message": $read,
          "parent_message_id": ${parentId ?: "null"},
          "content_html": ${contentHtml?.let { "\"$it\"" } ?: "null"}
        }
    """.trimIndent()
}

private fun listJson(
    messages: List<String>,
    page: Int = 1,
    pageCount: Int = 1,
): String = """
    {
      "messages": [${messages.joinToString(",")}],
      "paginator": {"page": $page, "page_count": $pageCount, "results": ${messages.size}}
    }
""".trimIndent()

/**
 * The message id in a `GET /messages/{id}.json`, or `null` for any other request —
 * notably `/messages/list.json`, which the digits-only group is what excludes.
 */
private fun messageIdIn(url: Url): Long? =
    Regex("""^/messages/(\d+)\.json$""").find(url.encodedPath)?.groupValues?.get(1)?.toLong()

private const val EMPTY_LIST_JSON =
    """{"messages":[],"paginator":{"page":1,"page_count":1,"results":0}}"""

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MessagesViewModelTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    @Test
    fun `initial state is Loading`() = runTest(UnconfinedTestDispatcher()) {
        val vm = MessagesViewModel(routingApiClientCapturing(onRequest = {}) { EMPTY_LIST_JSON }, this)
        assertIs<MessagesState.Loading>(vm.state.value)
    }

    /**
     * THE cross-folder contract (`MessageThreads.kt`): `groupIntoThreads` is folder-agnostic
     * and threads exactly what it is handed, so an inbox-only fetch would hide every
     * conversation the user started and leave the rest one-sided. This asserts the requests
     * themselves, not just the merged output — an implementation that fetched the inbox
     * twice would still produce plausible-looking threads.
     */
    @Test
    fun `load requests both the inbox and the sent folder`() = runTest(UnconfinedTestDispatcher()) {
        val folders = requestRecorder<String>()
        val client = routingApiClientCapturing(
            onRequest = { url -> url.parameters["folder"]?.let { folders += it } },
        ) { EMPTY_LIST_JSON }

        MessagesViewModel(client, this).load(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)

        assertEquals(listOf("inbox", "sent"), folders.sorted())
    }

    /**
     * The merge has to actually reach `groupIntoThreads` as ONE list: a reply living in
     * `sent` must join its parent from `inbox` rather than forming a second thread.
     */
    @Test
    fun `load merges inbox and sent into one thread`() = runTest(UnconfinedTestDispatcher()) {
        val client = suspendableRoutingApiClient { url ->
            when (url.parameters["folder"]) {
                "inbox" -> listJson(listOf(messageJson(id = 1, subject = "Yarn talk")))
                else -> listJson(
                    listOf(
                        messageJson(
                            id = 2,
                            subject = "Re: Yarn talk",
                            sender = "yarnie",
                            recipient = "friend",
                            sentAt = "2026/07/03 11:00:00 +0000",
                            parentId = 1,
                        ),
                    ),
                )
            }
        }

        val vm = MessagesViewModel(client, this)
        vm.load(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)

        val state = assertIs<MessagesState.Loaded>(vm.state.value)
        assertEquals(1, state.threads.size)
        assertEquals(listOf(1L, 2L), state.threads.single().messages.map { it.id })
        assertEquals("Yarn talk", state.threads.single().subject)
        assertEquals(Username("friend"), state.threads.single().counterpart?.username)
    }

    @Test
    fun `an empty mailbox loads as an empty thread list rather than an error`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(
                routingApiClientCapturing(onRequest = {}) { EMPTY_LIST_JSON },
                this,
            )
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            assertTrue(state.threads.isEmpty())
            assertTrue(!state.hasMore)
        }

    @Test
    fun `a failed load surfaces an error`() = runTest(UnconfinedTestDispatcher()) {
        val vm = MessagesViewModel(errorApiClient(), this)
        vm.load(Username("yarnie"))
        awaitChildren(coroutineContext[Job]!!)

        assertIs<MessagesState.Error>(vm.state.value)
    }

    @Test
    fun `a load refused for a missing message-read scope asks the user to sign in again`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = inlineMockEngine {
                respond(
                    """{"error":"message-read scope is required for this action"}""",
                    HttpStatusCode.Forbidden,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val http = HttpClient(engine)
            val client = RavelryApiClient(
                http,
                FakeFeedTokenStorage(),
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Error>(vm.state.value)
            assertTrue(state.signInAgain)
            assertTrue(state.message.contains("Sign out and back in"))
        }

    @Test
    fun `a load refused with a 403 for another reason is a plain error`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = inlineMockEngine {
                respond(
                    """{"error":"not your message"}""",
                    HttpStatusCode.Forbidden,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val vm = MessagesViewModel(RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage()), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Error>(vm.state.value)
            assertTrue(!state.signInAgain)
            // A 403 is never session expiry (issue #82).
            assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
        }

    @Test
    fun `a message-read 403 is not session expiry`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = inlineMockEngine {
                respond(
                    """{"error":"message-read scope is required for this action"}""",
                    HttpStatusCode.Forbidden,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val vm = MessagesViewModel(RavelryApiClient(HttpClient(engine), FakeFeedTokenStorage()), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(assertIs<MessagesState.Error>(vm.state.value).signInAgain)
            assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
        }

    /**
     * Issue #330 in miniature: the events screen's error recovery called a refresh that
     * no-ops unless already loaded, so its error screen could never be left. [retry] must
     * work from [MessagesState.Error] and must not need the username handed back.
     */
    @Test
    fun `retry after an error succeeds without being given the username again`() =
        runTest(UnconfinedTestDispatcher()) {
            var fail = true
            val client = suspendableRoutingApiClient { _ ->
                if (fail) error("Simulated network error")
                listJson(listOf(messageJson(id = 1)))
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<MessagesState.Error>(vm.state.value)

            fail = false
            vm.retry()
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            assertEquals(1, state.threads.size)
            // The retained username still drove the threading: `friend` is the counterpart
            // only if `yarnie` was recognised as us.
            assertEquals(Username("friend"), state.threads.single().counterpart?.username)
        }

    /** Page 2 must ADD conversations, not replace page 1's. */
    @Test
    fun `loadMore appends the next page rather than replacing it`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                val page = url.parameters["page"]?.toInt() ?: 1
                val folder = url.parameters["folder"]
                when {
                    // Only the inbox has a second page; `sent` finishes at page 1. The
                    // folders therefore page independently, which is the point. Distinct
                    // subjects keep the three conversations apart.
                    folder == "sent" -> listJson(listOf(messageJson(id = 100, subject = "Sent talk")), pageCount = 1)
                    page == 1 -> listJson(listOf(messageJson(id = 1, subject = "Page one")), page = 1, pageCount = 2)
                    else -> listJson(listOf(messageJson(id = 2, subject = "Page two")), page = 2, pageCount = 2)
                }
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val first = assertIs<MessagesState.Loaded>(vm.state.value)
            assertEquals(setOf(1L, 100L), first.threads.map { it.rootId }.toSet())
            assertTrue(first.hasMore)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            val second = assertIs<MessagesState.Loaded>(vm.state.value)
            assertEquals(setOf(1L, 2L, 100L), second.threads.map { it.rootId }.toSet())
        }

    /**
     * A reply whose parent id we do not have joins its conversation by counterpart and
     * subject. When the older start of that conversation arrives on a later page, the
     * merged thread's rootId becomes the older root. A reply sent from the open
     * conversation after that must still reach the open conversation.
     */
    @Test
    fun `a reply reaches the open thread after loadMore gives it an older root`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                val page = url.parameters["page"]?.toInt() ?: 1
                when {
                    url.encodedPath == "/messages/10/reply.json" -> """{"message":${
                        messageJson(
                            id = 11,
                            subject = "Re: Yarn talk",
                            sender = "yarnie",
                            recipient = "friend",
                            sentAt = "2026/07/12 10:00:00 +0000",
                            parentId = 10,
                        )
                    }}"""
                    url.parameters["folder"] == "sent" -> EMPTY_LIST_JSON
                    page == 1 -> listJson(
                        listOf(
                            messageJson(
                                id = 10,
                                subject = "Re: Yarn talk",
                                sentAt = "2026/07/10 10:00:00 +0000",
                                parentId = 999,
                            ),
                        ),
                        page = 1,
                        pageCount = 2,
                    )
                    else -> listJson(
                        listOf(messageJson(id = 1, subject = "Yarn talk", sentAt = "2026/07/01 10:00:00 +0000")),
                        page = 2,
                        pageCount = 2,
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 10)
            awaitChildren(coroutineContext[Job]!!)

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            val merged = assertIs<MessagesState.Loaded>(vm.state.value).threads.single()
            assertEquals(1L, merged.rootId)

            vm.sendReply(rootId = 10, content = "Yes please")
            awaitChildren(coroutineContext[Job]!!)

            assertIs<SendMessageState.Sent>(vm.sendState.value)
            val open = assertNotNull(vm.openThread.value).thread
            assertEquals(1L, open.rootId)
            assertEquals(listOf(1L, 10L, 11L), open.messages.map { it.id })
        }

    /**
     * The composer holds the rootId the conversation had when it opened. A regroup while it
     * is open (here: loadMore brings the older start, then the body backfill republishes
     * the open thread) gives the conversation an older root. Send must still reach it.
     */
    @Test
    fun `a reply sent with the old rootId reaches the open thread after it is re rooted`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val bodyStarted = CompletableDeferred<Unit>()
            val client = suspendableRoutingApiClient { url ->
                val page = url.parameters["page"]?.toInt() ?: 1
                when {
                    url.encodedPath == "/messages/10/reply.json" -> """{"message":${
                        messageJson(
                            id = 11,
                            subject = "Re: Yarn talk",
                            sender = "yarnie",
                            recipient = "friend",
                            sentAt = "2026/07/12 10:00:00 +0000",
                            parentId = 10,
                        )
                    }}"""
                    messageIdIn(url) == 10L -> {
                        bodyStarted.complete(Unit)
                        gate.await()
                        """{"message":${messageJson(id = 10, subject = "Re: Yarn talk", parentId = 999)}}"""
                    }
                    url.parameters["folder"] == "sent" -> EMPTY_LIST_JSON
                    page == 1 -> listJson(
                        listOf(
                            messageJson(
                                id = 10,
                                subject = "Re: Yarn talk",
                                sentAt = "2026/07/10 10:00:00 +0000",
                                parentId = 999,
                                contentHtml = null,
                            ),
                        ),
                        page = 1,
                        pageCount = 2,
                    )
                    else -> listJson(
                        listOf(messageJson(id = 1, subject = "Yarn talk", sentAt = "2026/07/01 10:00:00 +0000")),
                        page = 2,
                        pageCount = 2,
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 10)
            bodyStarted.await()
            // The composer opens now, keyed on rootId 10.

            vm.loadMore()
            // Not awaitChildren: the backfill is still held at the gate.
            vm.state.first { it is MessagesState.Loaded && it.threads.single().rootId == 1L }
            assertEquals(10L, assertNotNull(vm.openThread.value).thread.rootId)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1L, assertNotNull(vm.openThread.value).thread.rootId)

            vm.sendReply(rootId = 10, content = "Yes please")
            awaitChildren(coroutineContext[Job]!!)

            assertIs<SendMessageState.Sent>(vm.sendState.value)
            val open = assertNotNull(vm.openThread.value).thread
            assertEquals(1L, open.rootId)
            assertEquals(listOf(1L, 10L, 11L), open.messages.map { it.id })
        }

    /** A folder that ran out must not keep being asked for pages past its end. */
    @Test
    fun `loadMore stops requesting a folder that has no further pages`() =
        runTest(UnconfinedTestDispatcher()) {
            val requested = requestRecorder<Pair<String, String>>()
            val client = suspendableRoutingApiClient { url ->
                requested += (url.parameters["folder"] ?: "") to (url.parameters["page"] ?: "")
                val page = url.parameters["page"]?.toInt() ?: 1
                if (url.parameters["folder"] == "sent") {
                    listJson(listOf(messageJson(id = 100)), pageCount = 1)
                } else {
                    listJson(listOf(messageJson(id = page.toLong())), page = page, pageCount = 2)
                }
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(requested.contains("inbox" to "2"))
            assertTrue(!requested.contains("sent" to "2"))
        }

    /**
     * Expiry is signalled, never swallowed into an error screen — the host logs the user
     * out. (A plain 403 is NOT expiry, issue #82; only the client's own exception is, and
     * that is what `sessionExpiredApiClient` throws.)
     */
    @Test
    fun `session expiry signals instead of surfacing an error`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(sessionExpiredApiClient(), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            // Loading, not Error: the app is about to navigate to login, so an error
            // flash would be misleading (matches FeedViewModel/EventsViewModel).
            assertIs<MessagesState.Loading>(vm.state.value)
            // The signal is a BUFFERED channel, so collecting after the fact still sees it.
            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    /**
     * Both parties can be absent (a system notice, a deleted account). The thread must
     * still be produced with a null counterpart — the screen renders "(unknown user)" for it —
     * rather than the ViewModel crashing or dropping the conversation.
     */
    @Test
    fun `a thread whose parties are both absent loads with a null counterpart`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                if (url.parameters["folder"] == "inbox") {
                    listJson(
                        listOf(
                            messageJson(
                                id = 7,
                                subject = "System notice",
                                sender = null,
                                recipient = null,
                            ),
                        ),
                    )
                } else {
                    EMPTY_LIST_JSON
                }
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            val thread = state.threads.single()
            assertNull(thread.counterpart)
            assertEquals("System notice", thread.subject)
        }

    /**
     * `lastActivityAt` is `Long?` and must stay null for an unparseable `sent_at` rather
     * than collapsing to 0L — the screen renders unknown, and 0L would sort a live
     * conversation to 1970.
     */
    @Test
    fun `a thread with no parseable timestamp reports null activity`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                if (url.parameters["folder"] == "inbox") {
                    listJson(listOf(messageJson(id = 9, sentAt = null)))
                } else {
                    EMPTY_LIST_JSON
                }
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            assertNull(state.threads.single().lastActivityAt)
        }

    /**
     * A failed page-2 fetch must keep page 1 on screen AND stop paging — the list's scroll
     * trigger re-arms when `loadingMore` drops, so leaving `hasMore` true would loop on the
     * failing endpoint.
     */
    @Test
    fun `a failed loadMore keeps existing threads and suspends paging`() =
        runTest(UnconfinedTestDispatcher()) {
            var firstRound = true
            val client = suspendableRoutingApiClient { url ->
                if (!firstRound) error("Simulated network error")
                val page = url.parameters["page"]?.toInt() ?: 1
                listJson(listOf(messageJson(id = 1)), page = page, pageCount = 2)
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(assertIs<MessagesState.Loaded>(vm.state.value).hasMore)

            firstRound = false
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            assertEquals(1, state.threads.size)
            assertTrue(!state.hasMore)
            assertTrue(!state.loadingMore)
        }

    /**
     * A failed pull-to-refresh reports the failure rather than silently leaving stale
     * content under a spinner that stopped, and the resulting error screen is recoverable
     * by the same [MessagesViewModel.retry] the error state offers.
     */
    @Test
    fun `a failed refresh surfaces a retryable error`() =
        runTest(UnconfinedTestDispatcher()) {
            var fail = false
            val client = suspendableRoutingApiClient { _ ->
                if (fail) error("Simulated network error")
                listJson(listOf(messageJson(id = 1)))
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            assertIs<MessagesState.Loaded>(vm.state.value)

            fail = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)
            assertIs<MessagesState.Error>(vm.state.value)

            fail = false
            vm.retry()
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(1, assertIs<MessagesState.Loaded>(vm.state.value).threads.size)
        }

    /** A refresh while a conversation is open re-resolves it by root id and shows the new reply. */
    @Test
    fun `a refresh adds a newer message to the open conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            var withReply = false
            val client = suspendableRoutingApiClient { _ ->
                listJson(
                    buildList {
                        add(messageJson(id = 1))
                        if (withReply) add(messageJson(id = 2, parentId = 1))
                    },
                )
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(1L), vm.openThread.value?.thread?.messages?.map { it.id })

            withReply = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L, 2L), vm.openThread.value?.thread?.messages?.map { it.id })
        }

    /** The refresh replaces the accumulation wholesale, so bodies already fetched must survive it. */
    @Test
    fun `a refresh keeps bodies already backfilled and does not fetch them again`() =
        runTest(UnconfinedTestDispatcher()) {
            val singleFetches = RequestCounter()
            val client = suspendableRoutingApiClient { url ->
                if (messageIdIn(url) != null) {
                    singleFetches.increment()
                    """{"message": ${messageJson(id = 1, contentHtml = "<p>Full body</p>")}}"""
                } else {
                    listJson(listOf(messageJson(id = 1, contentHtml = null)))
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals("<p>Full body</p>", vm.openThread.value?.thread?.messages?.single()?.contentHtml)

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals("<p>Full body</p>", vm.openThread.value?.thread?.messages?.single()?.contentHtml)
            val listed = assertIs<MessagesState.Loaded>(vm.state.value).threads.single()
            assertEquals("<p>Full body</p>", listed.messages.single().contentHtml)
            assertEquals(1, singleFetches.count)
        }

    /**
     * Round 1, B2: the first page is only 25 messages per folder. The root of a long
     * conversation can sit on page 2, so a pull must not close it or drop its older messages.
     */
    @Test
    fun `a refresh keeps an open conversation whose root was on a later page`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                val page = url.parameters["page"]?.toInt() ?: 1
                when {
                    url.parameters["folder"] == "sent" -> listJson(emptyList())
                    page == 1 -> listJson(
                        listOf(
                            messageJson(id = 2, parentId = 1, sentAt = "2026/07/03 11:00:00 +0000"),
                            messageJson(id = 3, parentId = 2, sentAt = "2026/07/03 12:00:00 +0000"),
                        ),
                        page = 1,
                        pageCount = 2,
                    )
                    else -> listJson(listOf(messageJson(id = 1)), page = 2, pageCount = 2)
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(listOf(1L, 2L, 3L), vm.openThread.value?.thread?.messages?.map { it.id })

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1L, vm.openThread.value?.thread?.rootId)
            assertEquals(listOf(1L, 2L, 3L), vm.openThread.value?.thread?.messages?.map { it.id })
        }

    /** Round 1, B2: a new message pushes the oldest one of a long conversation off page 1. */
    @Test
    fun `a refresh keeps the oldest message when a new one pushes it off the first page`() =
        runTest(UnconfinedTestDispatcher()) {
            var refreshed = false
            val client = suspendableRoutingApiClient { url ->
                when {
                    url.parameters["folder"] == "sent" -> listJson(emptyList())
                    refreshed -> listJson(
                        listOf(
                            messageJson(id = 2, parentId = 1, sentAt = "2026/07/03 11:00:00 +0000"),
                            messageJson(id = 3, parentId = 2, sentAt = "2026/07/03 12:00:00 +0000"),
                            messageJson(id = 4, parentId = 3, sentAt = "2026/07/03 13:00:00 +0000"),
                        ),
                    )
                    else -> listJson(
                        listOf(
                            messageJson(id = 1),
                            messageJson(id = 2, parentId = 1, sentAt = "2026/07/03 11:00:00 +0000"),
                            messageJson(id = 3, parentId = 2, sentAt = "2026/07/03 12:00:00 +0000"),
                        ),
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            refreshed = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1L, vm.openThread.value?.thread?.rootId)
            assertEquals(listOf(1L, 2L, 3L, 4L), vm.openThread.value?.thread?.messages?.map { it.id })
            assertEquals(1L, assertIs<MessagesState.Loaded>(vm.state.value).threads.single().rootId)
        }

    /** Round 1, item 4: a refresh must not light the dot of a message this device already read. */
    @Test
    fun `a refresh keeps the read flag of a message read on this device`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val vm = MessagesViewModel(conversationClient(onRequest = { urls += it }), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(false, vm.openThread.value?.thread?.hasUnread)

            // The server's copy still says unread (conversationClient never changes it).
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(false, vm.openThread.value?.thread?.hasUnread)
            assertEquals(false, assertIs<MessagesState.Loaded>(vm.state.value).threads.single().hasUnread)
            assertEquals(listOf("/messages/1/mark_read.json"), markReadPaths(urls))
        }

    /** Round 1, item 3: a message a refresh puts in front of the reader is read, so it is marked. */
    @Test
    fun `a refresh marks a new inbound message in the open conversation read`() =
        runTest(UnconfinedTestDispatcher()) {
            var withReply = false
            val urls = requestRecorder<Url>()
            val client = suspendableRoutingApiClient { url ->
                urls += url
                when {
                    url.encodedPath.endsWith("/mark_read.json") -> "{}"
                    url.parameters["folder"] == "sent" -> listJson(emptyList())
                    else -> listJson(
                        buildList {
                            add(messageJson(id = 1))
                            if (withReply) {
                                add(
                                    messageJson(
                                        id = 2,
                                        parentId = 1,
                                        read = false,
                                        sentAt = "2026/07/03 11:00:00 +0000",
                                    ),
                                )
                            }
                        },
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            var reProbes = 0
            vm.openThread(rootId = 1) { reProbes++ }
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(emptyList(), markReadPaths(urls))

            withReply = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("/messages/2/mark_read.json"), markReadPaths(urls))
            assertEquals(false, vm.openThread.value?.thread?.hasUnread)
            assertEquals(false, assertIs<MessagesState.Loaded>(vm.state.value).threads.single().hasUnread)
            // The drawer dot is probed again after those POSTs.
            assertEquals(1, reProbes)
        }

    /** Round 1, item 6: a refresh that lands while the body backfill runs starts no second one. */
    @Test
    fun `a refresh during a running body backfill starts no second backfill`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val singleFetches = RequestCounter()
            val client = suspendableRoutingApiClient { url ->
                if (messageIdIn(url) != null) {
                    singleFetches.increment()
                    started.complete(Unit)
                    gate.await()
                    """{"message": ${messageJson(id = 1, contentHtml = "<p>Full body</p>")}}"""
                } else {
                    listJson(listOf(messageJson(id = 1, contentHtml = null)))
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            started.await()

            vm.refresh()
            vm.state.first { it is MessagesState.Loaded && !it.refreshing }
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(1, singleFetches.count)
            assertEquals("<p>Full body</p>", vm.openThread.value?.thread?.messages?.single()?.contentHtml)
        }

    /** Round 2: a backfill for one conversation must not block the backfill of the next one. */
    @Test
    fun `a backfill for a closed conversation does not block the next conversation`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val client = suspendableRoutingApiClient { url ->
                val id = messageIdIn(url)
                when {
                    id == 1L -> {
                        started.complete(Unit)
                        gate.await()
                        """{"message": ${messageJson(id = 1, contentHtml = "<p>Body A</p>")}}"""
                    }
                    id != null -> """{"message": ${messageJson(id = id, contentHtml = "<p>Body B</p>")}}"""
                    else -> listJson(
                        listOf(
                            messageJson(id = 1, subject = "A", contentHtml = null),
                            messageJson(id = 10, subject = "B", contentHtml = null),
                        ),
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            started.await()
            vm.closeThread()
            vm.openThread(rootId = 10)

            val opened = vm.openThread.first { it?.thread?.rootId == 10L && !it.loadingBodies }
            assertEquals("<p>Body B</p>", opened?.thread?.messages?.single()?.contentHtml)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
        }

    /** Round 2: a refresh that re-roots the open conversation while a backfill runs still ends the spinner. */
    @Test
    fun `a refresh that re-roots the open conversation during a backfill still loads its bodies`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var rootListed = false
            // The engine answers on the test's scheduler, so every coroutine resumes on the
            // test thread, as the app's main thread would run them.
            val client = suspendableRoutingApiClient(
                dispatcher = pinToTestScheduler(),
            ) { url ->
                val id = messageIdIn(url)
                when {
                    id == 1L -> """{"message": ${messageJson(id = 1, contentHtml = "<p>Body 1</p>")}}"""
                    id != null -> {
                        gate.await()
                        """{"message": ${messageJson(id = id, parentId = id - 1, contentHtml = "<p>Body $id</p>")}}"""
                    }
                    else -> listJson(
                        listOfNotNull(
                            if (rootListed) messageJson(id = 1, contentHtml = null) else null,
                            messageJson(id = 2, parentId = 1, contentHtml = null),
                            messageJson(id = 3, parentId = 2, contentHtml = null),
                        ),
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            val parentJob = coroutineContext[Job]!!
            vm.openThread(rootId = 2)
            assertEquals(true, vm.openThread.value?.loadingBodies)

            rootListed = true
            vm.refresh()
            withRealTimeout { vm.state.first { it is MessagesState.Loaded && !it.refreshing } }
            assertEquals(1L, vm.openThread.value?.thread?.rootId)
            // The first backfill is parked on the gate with the bodies of 2 and 3 requested.
            assertEquals(
                "<p>Body 1</p>",
                vm.openThread.value?.thread?.messages?.first()?.contentHtml,
            )
            assertEquals(true, vm.openThread.value?.loadingBodies)
            // The second one (the body of message 1) has finished, so release the gate. The
            // waits are bounded, so a hang fails in seconds and not at the 60 s limit of
            // runTest: the refresh wait protects against a refresh that never finishes, the
            // last one against a first backfill that stays parked after the release.
            gate.complete(Unit)
            withRealTimeout { awaitChildren(parentJob) }

            assertEquals(false, vm.openThread.value?.loadingBodies)
            assertEquals(
                listOf("<p>Body 1</p>", "<p>Body 2</p>", "<p>Body 3</p>"),
                vm.openThread.value?.thread?.messages?.map { it.contentHtml },
            )
        }

    /** A failed backfill keeps the spinner while another backfill still owns missing bodies. */
    @Test
    fun `a failed backfill keeps the spinner while another backfill owns missing bodies`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var rootListed = false
            val client = suspendableRoutingApiClient(
                dispatcher = pinToTestScheduler(),
            ) { url ->
                val id = messageIdIn(url)
                when {
                    id == 1L -> error("body of message 1 exploded")
                    id != null -> {
                        gate.await()
                        """{"message": ${messageJson(id = id, parentId = id - 1, contentHtml = "<p>Body $id</p>")}}"""
                    }
                    else -> listJson(
                        listOfNotNull(
                            if (rootListed) messageJson(id = 1, contentHtml = null) else null,
                            messageJson(id = 2, parentId = 1, contentHtml = null),
                            messageJson(id = 3, parentId = 2, contentHtml = null),
                        ),
                    )
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            val parentJob = coroutineContext[Job]!!
            // The first backfill owns the bodies of 2 and 3 and waits at the gate.
            vm.openThread(rootId = 2)
            rootListed = true
            // The refresh adds message 1: a second backfill fetches it, and it fails.
            vm.refresh()
            withRealTimeout { vm.state.first { it is MessagesState.Loaded && !it.refreshing } }
            withRealTimeout { vm.openThread.first { it?.bodyError != null } }

            assertEquals(true, vm.openThread.value?.loadingBodies)

            gate.complete(Unit)
            withRealTimeout { awaitChildren(parentJob) }
            assertEquals(false, vm.openThread.value?.loadingBodies)
        }

    /** Round 1, item 6: a refresh that brings every body clears the notice that bodies failed. */
    @Test
    fun `a refresh that brings all bodies clears the body error`() =
        runTest(UnconfinedTestDispatcher()) {
            var withBodies = false
            val client = suspendableRoutingApiClient { url ->
                when {
                    messageIdIn(url) != null -> error("body fetch exploded")
                    else -> listJson(listOf(messageJson(id = 1, contentHtml = if (withBodies) "<p>Hi</p>" else null)))
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            assertNotNull(vm.openThread.value?.bodyError)

            withBodies = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.openThread.value?.bodyError)
            assertEquals(false, vm.openThread.value?.loadingBodies)
        }

    /** A failed refresh must leave the open conversation readable. */
    @Test
    fun `a failed refresh leaves the open conversation on screen`() =
        runTest(UnconfinedTestDispatcher()) {
            var fail = false
            val client = suspendableRoutingApiClient { _ ->
                if (fail) error("Simulated network error")
                listJson(listOf(messageJson(id = 1)))
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            fail = true
            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(1L), vm.openThread.value?.thread?.messages?.map { it.id })
        }

    @Test
    fun `loadMore is a no-op when there are no further pages`() =
        runTest(UnconfinedTestDispatcher()) {
            val requests = RequestCounter()
            val client = suspendableRoutingApiClient { _ ->
                requests.increment()
                listJson(listOf(messageJson(id = 1)))
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            val afterLoad = requests.count

            vm.loadMore()
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(afterLoad, requests.count)
        }

    /** Bodies drive the row preview, so they must survive decoding off the list call. */
    @Test
    fun `loaded threads carry the message body used for the row preview`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                if (url.parameters["folder"] == "inbox") {
                    listJson(listOf(messageJson(id = 1, contentHtml = "<p>Hello there</p>")))
                } else {
                    EMPTY_LIST_JSON
                }
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            val newest = state.threads.single().messages.last()
            assertEquals("Hello there", messagePreviewText(newest.contentHtml))
        }

    /** A body-less list response is a routine degrade, not a crash — see MessagesViewModel. */
    @Test
    fun `a message with no body previews as empty rather than failing`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = suspendableRoutingApiClient { url ->
                if (url.parameters["folder"] == "inbox") {
                    listJson(listOf(messageJson(id = 1, contentHtml = null)))
                } else {
                    EMPTY_LIST_JSON
                }
            }

            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            val state = assertIs<MessagesState.Loaded>(vm.state.value)
            val newest = state.threads.single().messages.last()
            assertEquals("", messagePreviewText(newest.contentHtml))
        }

    /** Ravelry's `folder=` param is case-sensitive wire text, not the enum's name. */
    @Test
    fun `folders are requested by their lowercase wire names`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val client = routingApiClientCapturing(onRequest = { urls += it }) { EMPTY_LIST_JSON }

            MessagesViewModel(client, this).load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(urls.all { it.encodedPath == "/messages/list.json" })
            assertEquals(
                setOf("inbox", "sent"),
                urls.mapNotNull { it.parameters["folder"] }.toSet(),
            )
        }

    // ---------------------------------------------------------------------------------
    // Conversation detail (issue #371): opening a thread reads it.
    // ---------------------------------------------------------------------------------

    /**
     * The three-message conversation every detail test below opens.
     *
     * Deliberately mixed so "only unread inbound" has something to get wrong:
     * - **1** inbound and UNREAD — the one and only message that may be marked read.
     * - **2** OUTBOUND and `read_message: false`, served from the `sent` folder. That flag
     *   describes whether *friend* has read it; POSTing mark_read for it would be marking
     *   someone else's mailbox.
     * - **3** inbound but ALREADY read — re-marking it is a wasted request.
     *
     * With `bodies = null`, opening it runs the mark-read POST and the body GETs in two
     * jobs at the same time. Such a test gives [dispatcher] a dispatcher on the test's
     * scheduler, so that the two jobs do not run on two engine threads at once (see
     * [suspendableRoutingApiClient]). Else one job's update of the list can overwrite the
     * other's, or reopen a conversation the test closed.
     */
    private fun conversationClient(
        bodies: String? = "<p>Hello there</p>",
        onRequest: (Url) -> Unit = {},
        route: suspend (Url) -> String? = { null },
        dispatcher: CoroutineDispatcher? = null,
    ) = suspendableRoutingApiClient(dispatcher = dispatcher) { url ->
        onRequest(url)
        route(url) ?: when {
            url.encodedPath != "/messages/list.json" -> "{}"
            url.parameters["folder"] == "inbox" -> listJson(
                listOf(
                    messageJson(id = 1, read = false, contentHtml = bodies),
                    messageJson(id = 3, read = true, parentId = 1, contentHtml = bodies),
                ),
            )
            else -> listJson(
                listOf(
                    messageJson(
                        id = 2,
                        sender = "yarnie",
                        recipient = "friend",
                        read = false,
                        parentId = 1,
                        contentHtml = bodies,
                    ),
                ),
            )
        }
    }

    private fun markReadPaths(urls: List<Url>) =
        urls.map { it.encodedPath }.filter { it.endsWith("/mark_read.json") }

    @Test
    fun `opening a thread marks only the unread inbound messages read`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val vm = MessagesViewModel(conversationClient(onRequest = { urls += it }), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            // NOT /messages/2/mark_read.json (outbound) and NOT /messages/3 (already read).
            assertEquals(listOf("/messages/1/mark_read.json"), markReadPaths(urls))
        }

    @Test
    fun `reading a thread clears the unread state on the thread and on its list row`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(conversationClient(), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(assertIs<MessagesState.Loaded>(vm.state.value).threads.single().hasUnread)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            // Both views come from one regrouping, so they cannot disagree — assert both.
            assertEquals(false, assertIs<MessagesState.Loaded>(vm.state.value).threads.single().hasUnread)
            assertEquals(false, vm.openThread.value?.thread?.hasUnread)
        }

    /**
     * A mark-read that fails must cost the user nothing but the dot: the conversation stays
     * open, ordered and readable, and the list behind it stays loaded.
     */
    @Test
    fun `a failed mark-read leaves the thread open and readable`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = conversationClient(
                route = { url ->
                    if (url.encodedPath.endsWith("/mark_read.json")) error("mark_read exploded") else null
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            val open = vm.openThread.value
            assertEquals(listOf(1L, 3L, 2L).sorted(), open?.thread?.messages?.map { it.id }?.sorted())
            // Still unread — nothing was marked, and pretending otherwise would hide the
            // message from the very dot that exists to surface it.
            assertEquals(true, open?.thread?.hasUnread)
            assertIs<MessagesState.Loaded>(vm.state.value)
        }

    /**
     * Issue #406: the open thread carries the username that interprets it. The screen used
     * the feed's user, which is null for a frame after a rotation, so sent messages looked
     * received. The ViewModel is retained, so its value must be on the thread state.
     */
    @Test
    fun `the open thread publishes the username that interprets it`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(conversationClient(), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(Username("yarnie"), vm.openThread.value?.currentUsername)
        }

    /**
     * THE MARK-READ RACE (issue #371; the same trap documented at
     * `FeedViewModel.refreshDrawerUnreadAfterReading` and `RavelryApiClient.markMessageRead`).
     *
     * The drawer dot's re-probe is a GET. Fired next to the mark_read POST rather than after
     * it, it can win, observe the pre-POST state and re-light the dot reading the thread just
     * cleared. This gates the POST open so the two would visibly overlap if they were
     * concurrent — asserting the callback has NOT run while the POST is still in flight is
     * what makes this a race test rather than an ordering-of-a-completed-list test.
     */
    @Test
    fun `the unread re-probe runs only after the mark-read POST has returned`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            // Ktor's engine does not necessarily run the request on the caller's dispatcher,
            // so the test waits for the POST to actually be in flight rather than assuming
            // launching openThread got it there.
            val postStarted = CompletableDeferred<Unit>()
            val order = requestRecorder<String>()
            val client = conversationClient(
                route = { url ->
                    if (!url.encodedPath.endsWith("/mark_read.json")) {
                        null
                    } else {
                        order += "post-started"
                        postStarted.complete(Unit)
                        gate.await()
                        order += "post-returned"
                        "{}"
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1) { order += "re-probe" }
            postStarted.await()

            assertEquals(listOf("post-started"), order)
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf("post-started", "post-returned", "re-probe"), order)
        }

    /** Backing out of an already-read conversation must cost no POST and no re-probe GET. */
    @Test
    fun `an already-read thread neither posts nor re-probes`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            var probes = 0
            val client = suspendableRoutingApiClient { url ->
                urls += url
                if (url.parameters["folder"] == "inbox") {
                    listJson(listOf(messageJson(id = 1, read = true)))
                } else {
                    EMPTY_LIST_JSON
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1) { probes++ }
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(emptyList(), markReadPaths(urls))
            assertEquals(0, probes)
        }

    /**
     * The body backfill (see `MessagesViewModel.backfillBodies`): the list shape may omit
     * `content_html`, so a body-less message is re-fetched through `getMessage`, which
     * always returns the full shape. Bounded to the ONE conversation the user opened.
     */
    @Test
    fun `opening a thread backfills the bodies the list did not carry`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val client = conversationClient(
                bodies = null,
                dispatcher = pinToTestScheduler(),
                onRequest = { urls += it },
                route = { url ->
                    messageIdIn(url)?.let {
                        """{"message": ${messageJson(id = it, contentHtml = "<p>Body $it</p>")}}"""
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(setOf(1L, 2L, 3L), urls.mapNotNull { messageIdIn(it) }.toSet())
            val open = assertNotNull(vm.openThread.value)
            assertEquals(false, open.loadingBodies)
            assertNull(open.bodyError)
            assertTrue(open.thread.messages.all { !it.contentHtml.isNullOrBlank() })
        }

    /**
     * The backfill copies the fetched body onto the listed message. The document parsed off the
     * main thread with the fetch must come with it, else the bubble parses the body again during
     * composition.
     */
    @Test
    fun `a backfilled body carries the document parsed when it was fetched`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = conversationClient(
                bodies = null,
                dispatcher = pinToTestScheduler(),
                route = { url ->
                    messageIdIn(url)?.let {
                        """{"message": ${messageJson(id = it, contentHtml = "<p>Body $it</p>")}}"""
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            val messages = assertNotNull(vm.openThread.value).thread.messages
            assertTrue(messages.isNotEmpty())
            for (message in messages) {
                val kept = assertNotNull(message.parsedBody)
                assertTrue(message.messageDocument() === kept.document)
            }
        }

    /** A refresh merges the new list into the old one: the kept body comes with its document. */
    @Test
    fun `a refresh keeps the document of a body already backfilled`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = conversationClient(
                bodies = null,
                dispatcher = pinToTestScheduler(),
                route = { url ->
                    messageIdIn(url)?.let {
                        """{"message": ${messageJson(id = it, contentHtml = "<p>Body $it</p>")}}"""
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)
            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            val before = assertNotNull(vm.openThread.value).thread.messages.first()
            val document = assertNotNull(before.parsedBody).document

            vm.refresh()
            awaitChildren(coroutineContext[Job]!!)

            val listed = assertIs<MessagesState.Loaded>(vm.state.value).threads
                .flatMap { it.messages }
                .first { it.id == before.id }
            assertEquals(before.contentHtml, listed.contentHtml)
            assertTrue(listed.messageDocument() === document)
        }

    /** A message whose body the list already carried is never re-fetched. */
    @Test
    fun `bodies already present cost no extra request`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val vm = MessagesViewModel(conversationClient(onRequest = { urls += it }), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            assertTrue(urls.none { messageIdIn(it) != null })
            assertEquals(false, vm.openThread.value?.loadingBodies)
        }

    /** A failed backfill is a partially blank conversation, never a dead screen. */
    @Test
    fun `a failed body backfill keeps the thread open and reports itself`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = conversationClient(
                bodies = null,
                dispatcher = pinToTestScheduler(),
                route = { url ->
                    if (messageIdIn(url) != null) {
                        error("show exploded")
                    } else {
                        null
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            val open = vm.openThread.value
            assertEquals(false, open?.loadingBodies)
            assertTrue(open?.bodyError != null)
            assertEquals(3, open?.thread?.messages?.size)
        }

    @Test
    fun `closing a thread returns to the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(conversationClient(), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)
            assertTrue(vm.openThread.value != null)

            vm.closeThread()

            assertNull(vm.openThread.value)
            assertIs<MessagesState.Loaded>(vm.state.value)
        }

    /**
     * Backing out of a conversation must not cancel the read it started.
     *
     * `openThread` deliberately does not tie its work to the screen's lifetime: a user who
     * taps Back faster than the network still expects the dot to go out, and losing the
     * POST would put it straight back on the next probe. The gate here holds the POST open
     * across the close so the two genuinely overlap.
     */
    @Test
    fun `closing a thread mid mark-read still clears the row`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val postStarted = CompletableDeferred<Unit>()
            val client = conversationClient(
                route = { url ->
                    if (!url.encodedPath.endsWith("/mark_read.json")) {
                        null
                    } else {
                        postStarted.complete(Unit)
                        gate.await()
                        "{}"
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            postStarted.await()
            vm.closeThread()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.openThread.value)
            assertEquals(false, assertIs<MessagesState.Loaded>(vm.state.value).threads.single().hasUnread)
        }

    @Test
    fun `a body backfill that outlives logout does not signal sessionExpired`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val getStarted = CompletableDeferred<Unit>()
            val client = conversationClient(
                bodies = null,
                dispatcher = pinToTestScheduler(),
                route = { url ->
                    if (messageIdIn(url) == null) {
                        null
                    } else {
                        getStarted.complete(Unit)
                        gate.await()
                        throw SessionExpiredException("Token expired")
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            getStarted.await()
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
        }

    @Test
    fun `a send that outlives logout does not signal sessionExpired`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val postStarted = CompletableDeferred<Unit>()
            val client = conversationClient(
                route = { url ->
                    if (url.encodedPath != "/messages/create.json") {
                        null
                    } else {
                        postStarted.complete(Unit)
                        gate.await()
                        throw SessionExpiredException("Token expired")
                    }
                },
            )
            val vm = MessagesViewModel(client, this)

            vm.sendNewMessage(Username("friend"), "Hello", "Body text")
            postStarted.await()
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
        }

    @Test
    fun `a send that fails with an expired session still signals when logout did not happen`() =
        runTest(UnconfinedTestDispatcher()) {
            val client = conversationClient(
                route = { url ->
                    if (url.encodedPath == "/messages/create.json") {
                        throw SessionExpiredException("Token expired")
                    }
                    null
                },
            )
            val vm = MessagesViewModel(client, this)

            vm.sendNewMessage(Username("friend"), "Hello", "Body text")
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(Unit, vm.sessionExpired.awaitSignal())
        }

    @Test
    fun `a mark-read that outlives logout does not signal sessionExpired`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val postStarted = CompletableDeferred<Unit>()
            val client = conversationClient(
                route = { url ->
                    if (!url.encodedPath.endsWith("/mark_read.json")) {
                        null
                    } else {
                        postStarted.complete(Unit)
                        gate.await()
                        throw SessionExpiredException("Token expired")
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            postStarted.await()
            vm.resetSession()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(withTimeoutOrNull(100) { vm.sessionExpired.first() })
        }

    /** Same contract for the backfill: a late body lands in the list the user went back to. */
    @Test
    fun `closing a thread mid backfill still lands the bodies in the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val showStarted = CompletableDeferred<Unit>()
            val client = conversationClient(
                bodies = null,
                dispatcher = pinToTestScheduler(),
                route = { url ->
                    val id = messageIdIn(url) ?: return@conversationClient null
                    showStarted.complete(Unit)
                    gate.await()
                    """{"message": ${messageJson(id = id, contentHtml = "<p>Body $id</p>")}}"""
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            showStarted.await()
            vm.closeThread()
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.openThread.value)
            val threads = assertIs<MessagesState.Loaded>(vm.state.value).threads
            assertTrue(threads.single().messages.all { !it.contentHtml.isNullOrBlank() })
        }

    /**
     * Only the body-less messages are re-fetched — including one whose `content_html` came
     * back as an empty string rather than absent, which is just as unrenderable. This is
     * what bounds the backfill's cost when `output_format=full` half-works.
     */
    @Test
    fun `only the messages actually missing a body are re-fetched`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val client = suspendableRoutingApiClient { url ->
                urls += url
                val id = messageIdIn(url)
                when {
                    id != null -> """
                        {"message": {
                          "id": $id, "subject": "Yarn talk",
                          "sender": {"username":"friend"}, "recipient": {"username":"yarnie"},
                          "read_message": true,
                          "content_html": "<p>Fetched $id</p>",
                          "folder_name": "inbox"
                        }}
                    """.trimIndent()
                    url.parameters["folder"] == "inbox" -> listJson(
                        listOf(
                            messageJson(id = 1, contentHtml = "<p>Already here</p>"),
                            messageJson(id = 3, parentId = 1, contentHtml = ""),
                        ),
                    )
                    else -> EMPTY_LIST_JSON
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(listOf(3L), urls.mapNotNull { messageIdIn(it) })
            val messages = assertNotNull(vm.openThread.value).thread.messages.associateBy { it.id }
            // Message 1 kept the body it already had; only 3 was replaced.
            assertEquals("<p>Already here</p>", messages.getValue(1L).contentHtml)
            assertEquals("<p>Fetched 3</p>", messages.getValue(3L).contentHtml)
            // The full shape's other fields come along when the response carries them.
            assertEquals("inbox", messages.getValue(3L).folderName)
        }

    /**
     * A message that names neither party — a system notice, or an account since deleted —
     * is [MessageDirection.UNKNOWN], and UNKNOWN is not INBOUND. Marking it read would be
     * acting on a guess about whose message it even is, and `groupIntoThreads` already
     * declines to make that guess for the unread dot.
     */
    @Test
    fun `a message of unknown direction is never marked read`() =
        runTest(UnconfinedTestDispatcher()) {
            val urls = requestRecorder<Url>()
            val client = suspendableRoutingApiClient { url ->
                urls += url
                if (url.parameters["folder"] == "inbox") {
                    listJson(
                        listOf(
                            messageJson(id = 1, sender = null, recipient = null, read = false),
                        ),
                    )
                } else {
                    EMPTY_LIST_JSON
                }
            }
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            assertEquals(emptyList(), markReadPaths(urls))
        }

    /**
     * A mark-read landing while the LIST has fallen into an error state must apply to the
     * open thread without resurrecting the list: republishing content over
     * [MessagesState.Error] would turn a failed refresh into a screen that silently looks
     * fine, hiding the failure the user still needs to retry.
     */
    @Test
    fun `a late mark-read does not turn a failed list back into content`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val postStarted = CompletableDeferred<Unit>()
            var failList = false
            val client = conversationClient(
                route = { url ->
                    when {
                        url.encodedPath.endsWith("/mark_read.json") -> {
                            postStarted.complete(Unit)
                            gate.await()
                            "{}"
                        }
                        failList && url.encodedPath == "/messages/list.json" ->
                            error("Simulated network error")
                        else -> null
                    }
                },
            )
            val vm = MessagesViewModel(client, this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 1)
            postStarted.await()
            failList = true
            vm.retry()
            // Awaited on the state rather than on the children: the gated mark-read job is
            // a child too, so joining them all here would deadlock against the gate below.
            assertIs<MessagesState.Error>(vm.state.first { it is MessagesState.Error })

            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)

            assertIs<MessagesState.Error>(vm.state.value)
            // The open conversation still took the read — it is what's on screen.
            assertEquals(false, vm.openThread.value?.thread?.hasUnread)
        }

    /** Reachable if a notification deep link ever opens a thread before the list loads. */
    @Test
    fun `opening a thread before the list has loaded is a no-op`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(conversationClient(), this)

            vm.openThread(rootId = 1)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.openThread.value)
            assertIs<MessagesState.Loading>(vm.state.value)
        }

    /** Only reachable if a refresh dropped the conversation between render and tap. */
    @Test
    fun `opening an unknown thread is a no-op`() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = MessagesViewModel(conversationClient(), this)
            vm.load(Username("yarnie"))
            awaitChildren(coroutineContext[Job]!!)

            vm.openThread(rootId = 999)
            awaitChildren(coroutineContext[Job]!!)

            assertNull(vm.openThread.value)
        }
}
