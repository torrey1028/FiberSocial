package com.myhobbyislearning.fibersocial.messages

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.FakeFeedScreenModel
import com.myhobbyislearning.fibersocial.feed.FeedScreen
import com.myhobbyislearning.fibersocial.feed.NAV_MESSAGES_JSON
import com.myhobbyislearning.fibersocial.feed.awaitDescription
import com.myhobbyislearning.fibersocial.feed.awaitNoDescription
import com.myhobbyislearning.fibersocial.feed.awaitNoText
import com.myhobbyislearning.fibersocial.feed.awaitState
import com.myhobbyislearning.fibersocial.feed.awaitTag
import com.myhobbyislearning.fibersocial.feed.awaitText
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import io.ktor.http.Url
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real [FeedScreen] on Messages: the top bar icon opens the shared sheet with Unread only
 * and a search, each choice reaches the request, and the chips and the icon say what is on.
 * The mock mailbox lists one conversation, "Hello there", and nothing when a filter is on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class MessagesFilterScreenTest {
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private var deepLink by mutableStateOf<DeepLink?>(null)
    private val requests = mutableListOf<Url>()

    private fun List<Url>.lists(folder: String) = filter { it.parameters["folder"] == folder }

    private fun showMessages(): FakeFeedScreenModel {
        val model = FakeFeedScreenModel(
            navTestApiClient(
                messageListLog = requests,
                // The last request decides: a filtered list is empty, so the empty text shows.
                messagesBody = {
                    val last = requests.lastOrNull()
                    if (last?.parameters["unread_only"] != null || last?.parameters["search"] != null) {
                        """{"messages":[]}"""
                    } else {
                        NAV_MESSAGES_JSON
                    }
                },
            ),
            scope,
        )
        model.feed.load()
        compose.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        compose.awaitText("Topic 100")
        deepLink = DeepLink.Messages
        compose.awaitText("Hello there")
        return model
    }

    private fun openSheet(description: String = "Filter and sort. Tap to change.") {
        compose.onNodeWithContentDescription(description).performClick()
        compose.awaitText("Search messages")
    }

    @Test
    fun `the filter icon is shown on Messages and opens Show and Search`() {
        showMessages()

        openSheet()

        compose.onNodeWithText("Show").assertIsDisplayed()
        compose.onNodeWithText("All messages").assertIsDisplayed()
        compose.onNodeWithText("Unread only").assertIsDisplayed()
        // The sheet states what Unread only lists.
        compose.onNodeWithText(UNREAD_NOTE).assertIsDisplayed()
        compose.onNodeWithText("Search messages").assertIsDisplayed()
        // No sort section: the list stays newest conversation first.
        compose.onNodeWithText("Sort by").assertDoesNotExist()
    }

    @Test
    fun `choosing Unread only reloads the inbox with unread_only and shows a chip`() {
        val model = showMessages()
        requests.clear()

        openSheet()
        compose.onNodeWithText("Unread only").performClick()

        compose.awaitState { model.messages.filter.value.unreadOnly }
        compose.awaitText("No unread messages")
        val sent = requests.toList()
        assertEquals(listOf("inbox"), sent.map { it.parameters["folder"] })
        assertEquals("1", sent.single().parameters["unread_only"])
        assertEquals("1", sent.single().parameters["page"])
        // Two sections: the sheet stays open, and the chip and the icon say what is on.
        compose.onNodeWithText("Search messages").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear Unread only").assertIsDisplayed()
        compose.onNodeWithContentDescription("Filter and sort: Unread only. Tap to change.")
            .assertExists()
    }

    @Test
    fun `the chip clears Unread only and the full list returns`() {
        val model = showMessages()
        openSheet()
        compose.onNodeWithText("Unread only").performClick()
        compose.awaitText("No unread messages")
        requests.clear()

        compose.onNodeWithContentDescription("Clear Unread only").performClick()

        compose.awaitText("Hello there")
        assertFalse(model.messages.filter.value.unreadOnly)
        assertEquals(setOf("inbox", "sent"), requests.mapNotNull { it.parameters["folder"] }.toSet())
        requests.forEach { assertNull(it.parameters["unread_only"]) }
        compose.awaitNoDescription("Clear Unread only")
    }

    @Test
    fun `the search key sends the text and a chip shows it`() {
        val model = showMessages()
        requests.clear()

        openSheet()
        compose.onNodeWithText("Search messages").performTextInput("red & blue")
        compose.onNodeWithText("Search messages").performImeAction()

        compose.awaitState { model.messages.filter.value.query == "red & blue" }
        compose.awaitText("No messages match \"red & blue\"")
        assertTrue(requests.isNotEmpty())
        requests.forEach { assertEquals("red & blue", it.parameters["search"]) }
        compose.onNodeWithContentDescription("Clear search: red & blue").assertIsDisplayed()
        compose.onNodeWithContentDescription("Filter and sort: Search: red & blue. Tap to change.")
            .assertExists()
    }

    @Test
    fun `clearing the search chip lists everything again`() {
        val model = showMessages()
        openSheet()
        compose.onNodeWithText("Search messages").performTextInput("socks")
        compose.onNodeWithText("Search messages").performImeAction()
        compose.awaitText("No messages match \"socks\"")
        requests.clear()

        compose.onNodeWithContentDescription("Clear search: socks").performClick()

        compose.awaitText("Hello there")
        assertEquals("", model.messages.filter.value.searchText)
        requests.forEach { assertNull(it.parameters["search"]) }
        compose.awaitNoText("No messages match \"socks\"")
    }

    @Test
    fun `the Saved view leaves out Show and keeps the search`() {
        showMessages()
        compose.onNodeWithText("Saved").performClick()
        compose.awaitText("No saved messages")

        openSheet()

        compose.onNodeWithText("Show").assertDoesNotExist()
        compose.onNodeWithText("Unread only").assertDoesNotExist()
        compose.onNodeWithText("Search messages").assertIsDisplayed()
    }

    /** 40 conversations from 40 senders, the list shows "Chat 40" first. */
    private val manyChats = "{\"messages\":[" + (1..40).joinToString(",") { n ->
        """{"id":$n,"subject":"Chat ${n.toString().padStart(2, '0')}","sender":{"id":${100 + n},""" +
            """"username":"pal$n"},"recipient":{"id":42,"username":"yarnie"},""" +
            """"sent_at":"2026-02-01T10:00:00Z","read_message":true,"content_html":"<p>Hi</p>"}"""
    } + "]}"

    @Test
    fun `coming back from a conversation keeps the place in the list`() {
        val model = FakeFeedScreenModel(
            navTestApiClient(messageListLog = requests, messagesBody = { manyChats }),
            scope,
        )
        model.feed.load()
        compose.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        compose.awaitText("Topic 100")
        deepLink = DeepLink.Messages
        compose.awaitText("Chat 40")
        compose.onNodeWithTag("MessagesList").performScrollToIndex(20)
        compose.awaitText("Chat 20")
        compose.onNodeWithText("Chat 40").assertDoesNotExist()

        compose.onNodeWithText("Chat 20").performClick()
        compose.awaitTag("ReplyFab")
        compose.onNodeWithContentDescription("Back").performClick()

        // Back at the place it was left, not at the top.
        compose.awaitText("Chat 20")
        compose.onNodeWithText("Chat 40").assertDoesNotExist()
    }

    @Test
    fun `a new filter still starts the list at the top`() {
        val model = FakeFeedScreenModel(
            navTestApiClient(messageListLog = requests, messagesBody = { manyChats }),
            scope,
        )
        model.feed.load()
        compose.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        compose.awaitText("Topic 100")
        deepLink = DeepLink.Messages
        compose.awaitText("Chat 40")
        compose.onNodeWithTag("MessagesList").performScrollToIndex(20)
        compose.awaitText("Chat 20")

        compose.runOnIdle { model.messages.setSearchText("Chat") }
        compose.runOnIdle { model.messages.applySearch() }

        compose.awaitText("Chat 40")
    }
}
