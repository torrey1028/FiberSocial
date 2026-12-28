package com.myhobbyislearning.fibersocial.messages

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Messages' view of the shared sheet, and the empty list wording for each filter. */
@RunWith(RobolectricTestRunner::class)
class MessagesFilterSortTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the inbox offers All and Unread only with All as the default`() {
        val show = messagesFilterSort(MessagesFilter(), MessageListView.INBOX).show!!

        assertEquals(listOf("all", "unread"), show.options.map { it.id })
        assertEquals("all", show.defaultId)
        assertEquals("all", show.currentId)
        assertNull(show.activeOption)
    }

    @Test
    fun `unread only is the active choice and has its own chip text`() {
        val state = messagesFilterSort(MessagesFilter(unreadOnly = true), MessageListView.INBOX)

        assertEquals("Unread only", state.activeChoices.single().option.label)
        assertEquals("Filter and sort: Unread only. Tap to change.", state.description)
    }

    @Test
    fun `Saved leaves out the Show section and keeps the search`() {
        val state = messagesFilterSort(
            MessagesFilter(unreadOnly = true, searchText = "so", query = "so"),
            MessageListView.SAVED,
        )

        assertNull(state.show)
        assertEquals("so", state.activeQuery)
        // Unread only is in force for the inbox, but not shown or applied here.
        assertTrue(state.activeChoices.isEmpty())
    }

    @Test
    fun `the search field carries the typed text and the chip the applied query`() {
        val state = messagesFilterSort(
            MessagesFilter(searchText = "  soc", query = ""),
            MessageListView.INBOX,
        )

        assertEquals("  soc", state.search!!.text)
        assertNull(state.activeQuery)
    }

    @Test
    fun `an unread mailbox with nothing unread says so`() {
        compose.setContent { MessagesEmptyState(filter = MessagesFilter(unreadOnly = true)) }

        compose.onNodeWithText("No unread messages").assertIsDisplayed()
    }

    @Test
    fun `a search with no hits names the search`() {
        compose.setContent {
            MessagesEmptyState(filter = MessagesFilter(unreadOnly = true, searchText = "x", query = "x"))
        }

        compose.onNodeWithText("No messages match \"x\"").assertIsDisplayed()
    }

    @Test
    fun `Saved with unread only on still says no saved messages`() {
        compose.setContent { MessagesEmptyState(saved = true, filter = MessagesFilter(unreadOnly = true)) }

        compose.onNodeWithText("No saved messages").assertIsDisplayed()
    }

    @Test
    fun `a blocked sender stays hidden in an unread list`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = MessagesViewModel(navTestApiClient(), scope)
            vm.setUnreadOnly(true)
            val loaded = withTimeout(10_000) {
                vm.state.first { it is MessagesState.Loaded }
            } as MessagesState.Loaded
            assertEquals(1, loaded.threads.size)

            val hidden = withoutBlockedThreads(loaded, setOf(Username("pal")))
            val kept = withoutBlockedThreads(loaded, setOf(Username("someoneElse")))

            assertTrue((hidden as MessagesState.Loaded).threads.isEmpty())
            assertEquals(1, (kept as MessagesState.Loaded).threads.size)
        } finally {
            scope.cancel()
        }
    }
}
