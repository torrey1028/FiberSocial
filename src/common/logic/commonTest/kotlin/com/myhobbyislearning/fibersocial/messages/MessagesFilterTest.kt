package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.suspendableRoutingApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import com.myhobbyislearning.fibersocial.testing.pinToTestScheduler
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.http.Url
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

/**
 * Messages: server-side Unread only and Search (issue #779). Each test checks the request the
 * choice sends, because the filter is Ravelry's: a list filtered on the device would pass a
 * test on the threads alone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MessagesFilterTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    /**
     * A mailbox that answers `messages/list.json` with one message per folder and page, whose
     * id tells where it came from: `<folder digit><page>0<n>`. Every message has its own
     * sender, so each one is its own conversation.
     */
    private inner class Mailbox(private val pageCount: Int = 1) {
        val requests = mutableListOf<Url>()

        /** A request with this `search` value waits for its gate. */
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()

        /** Subjects by `search` value; a search that is not listed lists nothing. */
        var searchHits: Map<String, List<String>> = emptyMap()

        val listRequests get() = requests.filter { it.encodedPath.endsWith("/list.json") }

        fun lists(folder: String) = listRequests.filter { it.parameters["folder"] == folder }

        fun client(scope: kotlinx.coroutines.test.TestScope): RavelryApiClient =
            suspendableRoutingApiClient(dispatcher = scope.pinToTestScheduler()) { url ->
                requests += url
                val folder = url.parameters["folder"] ?: "inbox"
                val page = url.parameters["page"]?.toInt() ?: 1
                val search = url.parameters["search"]
                search?.let { gates[it] }?.await()
                val subjects = when {
                    search != null -> searchHits[search].orEmpty()
                    else -> listOf("$folder page $page")
                }
                val digit = when (folder) {
                    "inbox" -> 1
                    "sent" -> 2
                    else -> 3
                }
                pageJson(
                    subjects.mapIndexed { i, subject ->
                        val id = digit * 1000L + page * 100 + i
                        messageObject(id, subject, sender = "friend$id", recipient = "yarnie")
                    },
                    page = page,
                    pageCount = pageCount,
                )
            }
    }

    private fun messageObject(id: Long, subject: String, sender: String, recipient: String) = """
        {"id": $id, "subject": "$subject", "sender": {"username": "$sender"},
         "recipient": {"username": "$recipient"}, "sent_at": "2026/07/03 10:00:00 +0000",
         "read_message": false, "parent_message_id": null, "content_html": "<p>Hi</p>"}
    """.trimIndent()

    private fun pageJson(messages: List<String>, page: Int, pageCount: Int) = """
        {"messages": [${messages.joinToString(",")}],
         "paginator": {"page": $page, "page_count": $pageCount, "results": ${messages.size}}}
    """.trimIndent()

    private fun CoroutineScope.settle() = coroutineContext[Job]!!

    private fun MessagesViewModel.subjects(): List<String> =
        assertIs<MessagesState.Loaded>(state.value).threads.map { it.subject }

    private suspend fun CoroutineScope.loaded(vm: MessagesViewModel) {
        vm.load(Username("yarnie"))
        awaitChildren(settle())
    }

    @Test
    fun `no filter lists inbox and sent and sends neither unread_only nor search`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            loaded(MessagesViewModel(mailbox.client(this), this))

            assertEquals(listOf("inbox", "sent"), mailbox.listRequests.mapNotNull { it.parameters["folder"] }.sorted())
            mailbox.listRequests.forEach {
                assertNull(it.parameters["unread_only"])
                assertNull(it.parameters["search"])
            }
        }

    @Test
    fun `unread only asks the inbox for unread_only and does not list sent`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            mailbox.requests.clear()

            vm.setUnreadOnly(true)
            awaitChildren(settle())

            val sent = mailbox.listRequests
            assertEquals(1, sent.size)
            assertEquals("inbox", sent.single().parameters["folder"])
            assertEquals("1", sent.single().parameters["unread_only"])
            assertEquals("1", sent.single().parameters["page"])
            assertEquals(listOf("inbox page 1"), vm.subjects())
        }

    @Test
    fun `switching unread only off lists sent again and drops the parameter`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            vm.setUnreadOnly(true)
            awaitChildren(settle())
            mailbox.requests.clear()

            vm.setUnreadOnly(false)
            awaitChildren(settle())

            assertEquals(listOf("inbox", "sent"), mailbox.listRequests.mapNotNull { it.parameters["folder"] }.sorted())
            mailbox.listRequests.forEach { assertNull(it.parameters["unread_only"]) }
        }

    @Test
    fun `search sends the text encoded for every listed folder and not unread_only`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            mailbox.requests.clear()
            val text = "red & blue ñ"

            vm.setSearchText("  $text  ")
            vm.applySearch()
            awaitChildren(settle())

            assertEquals(listOf("inbox", "sent"), mailbox.listRequests.mapNotNull { it.parameters["folder"] }.sorted())
            mailbox.listRequests.forEach {
                // The decoded value is the trimmed text, as one parameter.
                assertEquals(listOf(text), it.parameters.getAll("search"))
                // On the wire the `&` and the space are escaped, so the text stays one parameter.
                val query = it.encodedQuery
                assertTrue("search=red" in query, query)
                assertTrue("%26" in query, query)
                assertFalse("&blue" in query, query)
                assertTrue("%C3%B1" in query, query)
                assertNull(it.parameters["unread_only"])
            }
        }

    @Test
    fun `unread only and search together send both on the inbox`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            vm.setUnreadOnly(true)
            awaitChildren(settle())
            mailbox.requests.clear()

            vm.setSearchText("socks")
            vm.applySearch()
            awaitChildren(settle())

            val request = mailbox.listRequests.single()
            assertEquals("inbox", request.parameters["folder"])
            assertEquals("1", request.parameters["unread_only"])
            assertEquals("socks", request.parameters["search"])
        }

    @Test
    fun `a blank query sends no search and reloads nothing`() = runTest(UnconfinedTestDispatcher()) {
        val mailbox = Mailbox()
        val vm = MessagesViewModel(mailbox.client(this), this)
        loaded(vm)
        mailbox.requests.clear()

        vm.setSearchText("   ")
        vm.applySearch()
        awaitChildren(settle())

        assertTrue(mailbox.listRequests.isEmpty())
        assertEquals("", vm.filter.value.query)
        assertEquals("   ", vm.filter.value.searchText)
    }

    @Test
    fun `clearing a search lists again without the parameter`() = runTest(UnconfinedTestDispatcher()) {
        val mailbox = Mailbox()
        val vm = MessagesViewModel(mailbox.client(this), this)
        loaded(vm)
        vm.setSearchText("socks")
        vm.applySearch()
        awaitChildren(settle())
        mailbox.requests.clear()

        vm.clearSearch()
        awaitChildren(settle())

        assertEquals(2, mailbox.listRequests.size)
        mailbox.listRequests.forEach { assertNull(it.parameters["search"]) }
        assertEquals(MessagesFilter(), vm.filter.value)
    }

    @Test
    fun `typing waits for a pause and sends one request for the last text`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            mailbox.requests.clear()

            vm.setSearchText("s")
            advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
            vm.setSearchText("so")
            advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
            // Two edits, each less than the pause apart: nothing is sent yet.
            assertTrue(mailbox.listRequests.isEmpty())
            assertEquals("", vm.filter.value.query)
            assertEquals("so", vm.filter.value.searchText)

            awaitChildren(settle())

            assertEquals(2, mailbox.listRequests.size)
            mailbox.listRequests.forEach { assertEquals("so", it.parameters["search"]) }
            assertEquals("so", vm.filter.value.query)
        }

    @Test
    fun `a search result shows only what Ravelry returned for the query`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox().apply { searchHits = mapOf("socks" to listOf("Sock pattern")) }
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            assertEquals(listOf("inbox page 1", "sent page 1").sorted(), vm.subjects().sorted())

            vm.setSearchText("socks")
            vm.applySearch()
            awaitChildren(settle())

            // One hit per listed folder; the unfiltered rows are gone, not filtered on the device.
            assertEquals(listOf("Sock pattern", "Sock pattern"), vm.subjects())
        }

    @Test
    fun `a change of filter reloads from page one and paging keeps the parameters`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox(pageCount = 3)
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            vm.loadMore()
            awaitChildren(settle())
            assertEquals(setOf("1", "2"), mailbox.lists("inbox").map { it.parameters["page"] }.toSet())
            mailbox.requests.clear()

            vm.setUnreadOnly(true)
            awaitChildren(settle())
            vm.loadMore()
            awaitChildren(settle())

            // Page 1 again, then page 2 with the same parameters.
            assertEquals(listOf("1", "2"), mailbox.listRequests.map { it.parameters["page"] })
            mailbox.listRequests.forEach {
                assertEquals("inbox", it.parameters["folder"])
                assertEquals("1", it.parameters["unread_only"])
            }
            // No conversation twice across the pages.
            val ids = assertIs<MessagesState.Loaded>(vm.state.value).threads.map { it.rootId }
            assertEquals(ids.distinct(), ids)
            assertEquals(2, ids.size)
        }

    @Test
    fun `a search keeps its parameters while paging`() = runTest(UnconfinedTestDispatcher()) {
        val mailbox = Mailbox(pageCount = 2).apply { searchHits = mapOf("wool" to listOf("Wool")) }
        val vm = MessagesViewModel(mailbox.client(this), this)
        loaded(vm)
        vm.setSearchText("wool")
        vm.applySearch()
        awaitChildren(settle())
        mailbox.requests.clear()

        vm.loadMore()
        awaitChildren(settle())

        assertTrue(mailbox.listRequests.isNotEmpty())
        mailbox.listRequests.forEach {
            assertEquals("2", it.parameters["page"])
            assertEquals("wool", it.parameters["search"])
        }
    }

    @Test
    fun `the saved view takes the search but never unread_only`() = runTest(UnconfinedTestDispatcher()) {
        val mailbox = Mailbox()
        val vm = MessagesViewModel(mailbox.client(this), this)
        loaded(vm)
        vm.setUnreadOnly(true)
        vm.setSearchText("socks")
        vm.applySearch()
        awaitChildren(settle())
        mailbox.requests.clear()

        vm.showView(MessageListView.SAVED)
        awaitChildren(settle())

        val archived = mailbox.lists("archived").single()
        assertEquals("socks", archived.parameters["search"])
        assertNull(archived.parameters["unread_only"])
    }

    @Test
    fun `a change of search drops the saved side that was fetched for the old search`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox()
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)
            vm.showView(MessageListView.SAVED)
            awaitChildren(settle())
            assertEquals(1, mailbox.lists("archived").size)

            vm.setSearchText("socks")
            vm.applySearch()
            awaitChildren(settle())

            // The Saved side is fetched again, now with the search.
            assertEquals(listOf(null, "socks"), mailbox.lists("archived").map { it.parameters["search"] })
        }

    @Test
    fun `an answer to an older filter does not replace the list of the newer one`() =
        runTest(UnconfinedTestDispatcher()) {
            val mailbox = Mailbox().apply {
                searchHits = mapOf("old" to listOf("Old hit"), "new" to listOf("New hit"))
                gates["old"] = CompletableDeferred()
            }
            val vm = MessagesViewModel(mailbox.client(this), this)
            loaded(vm)

            vm.setSearchText("old")
            vm.applySearch()
            // The "old" request is still waiting when the next search starts.
            vm.setSearchText("new")
            vm.applySearch()
            awaitChildren(settle())
            mailbox.gates.getValue("old").complete(Unit)
            awaitChildren(settle())

            assertEquals(listOf("New hit", "New hit"), vm.subjects())
        }

    @Test
    fun `a saved unread choice is used by the first request`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("messages", "show", "unread")
        val mailbox = Mailbox()

        loaded(MessagesViewModel(mailbox.client(this), this, viewStateStore = device.viewState))

        val request = mailbox.listRequests.single()
        assertEquals("inbox", request.parameters["folder"])
        assertEquals("1", request.parameters["unread_only"])
    }

    @Test
    fun `no saved choice and an unknown one both mean all messages`() = runTest(UnconfinedTestDispatcher()) {
        listOf(null, "all", "somethingElse").forEach { saved ->
            val device = TestDevice()
            device.logIn("1")
            saved?.let { device.viewState.save("messages", "show", it) }
            val mailbox = Mailbox()

            val vm = MessagesViewModel(mailbox.client(this), this, viewStateStore = device.viewState)
            loaded(vm)

            assertEquals(2, mailbox.listRequests.size, "saved=$saved")
            mailbox.listRequests.forEach { assertNull(it.parameters["unread_only"], "saved=$saved") }
            assertFalse(vm.filter.value.unreadOnly)
        }
    }

    @Test
    fun `choosing unread only saves it and choosing all saves that`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("1")
        val vm = MessagesViewModel(Mailbox().client(this), this, viewStateStore = device.viewState)
        loaded(vm)

        vm.setUnreadOnly(true)
        awaitChildren(settle())
        assertEquals("unread", device.viewState.load("messages", "show"))

        vm.setUnreadOnly(false)
        awaitChildren(settle())
        assertEquals("all", device.viewState.load("messages", "show"))
    }

    @Test
    fun `the search text is not saved`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("1")
        val vm = MessagesViewModel(Mailbox().client(this), this, viewStateStore = device.viewState)
        loaded(vm)

        vm.setSearchText("socks")
        vm.applySearch()
        awaitChildren(settle())

        assertNull(device.viewState.load("messages", "search"))
        assertNull(device.viewState.load("messages", "show"))
        // A new session starts without it.
        vm.resetSession()
        assertEquals(MessagesFilter(), vm.filter.value)
    }

    @Test
    fun `the choice of each account is restored when it signs in again`() =
        runTest(UnconfinedTestDispatcher()) {
            val device = TestDevice()
            device.logIn("1")
            val vm = MessagesViewModel(Mailbox().client(this), this, viewStateStore = device.viewState)
            loaded(vm)
            vm.setUnreadOnly(true)
            awaitChildren(settle())
            vm.resetSession()
            device.accounts.detachAccount()

            // Another account has chosen nothing.
            device.logIn("2")
            val second = Mailbox()
            val vmTwo = MessagesViewModel(second.client(this), this, viewStateStore = device.viewState)
            loaded(vmTwo)
            assertFalse(vmTwo.filter.value.unreadOnly)
            assertNull(second.listRequests.first().parameters["unread_only"])
            vmTwo.resetSession()
            device.accounts.detachAccount()

            // The first account comes back to its own.
            device.logIn("1")
            val third = Mailbox()
            val vmThree = MessagesViewModel(third.client(this), this, viewStateStore = device.viewState)
            loaded(vmThree)
            assertTrue(vmThree.filter.value.unreadOnly)
            assertEquals("1", third.listRequests.single().parameters["unread_only"])
        }

    @Test
    fun `a choice made before the saved one was read is kept`() = runTest(UnconfinedTestDispatcher()) {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("messages", "show", "unread")
        val mailbox = Mailbox()
        val vm = MessagesViewModel(mailbox.client(this), this, viewStateStore = device.viewState)

        // The user picks All before the first page loads; the saved "unread" must not undo it.
        vm.setUnreadOnly(false)
        awaitChildren(settle())

        assertFalse(vm.filter.value.unreadOnly)
        assertEquals("all", device.viewState.load("messages", "show"))
    }

    @Test
    fun `a sign out and erase removes the saved choice`() = runTest {
        val device = TestDevice()
        device.logIn("1")
        device.viewState.save("messages", "show", "unread")

        device.viewState.clearAccountData()

        assertNull(device.viewState.load("messages", "show"))
    }
}
