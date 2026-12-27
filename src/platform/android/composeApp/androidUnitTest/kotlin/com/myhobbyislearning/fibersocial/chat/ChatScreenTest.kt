package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** The chat screen draws every [ChatState] and passes Back and Retry on. */
@RunWith(RobolectricTestRunner::class)
class ChatScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun line(id: Long, author: String, time: String, html: String) = ChatMessage(
        id = id,
        kind = ChatMessageKind.Message,
        authorUsername = Username(author),
        avatarUrl = null,
        timeText = time,
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse(html),
    )

    private fun joined(id: Long, author: String) = ChatMessage(
        id = id,
        kind = ChatMessageKind.Presence,
        authorUsername = Username(author),
        avatarUrl = null,
        timeText = "",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>$author has joined the chat</p>"),
    )

    private fun loaded(vararg messages: ChatMessage, title: String? = "Knit Chat") =
        ChatState.Loaded(ChatHistory(chatId = 1, title = title, messages = messages.toList()))

    private fun show(
        state: ChatState,
        onBack: () -> Unit = {},
        onRefresh: () -> Unit = {},
    ) = compose.setContent {
        ChatScreen(state = state, fallbackTitle = "KAL Hub chat", onBack = onBack, onRefresh = onRefresh)
    }

    @Test
    fun `a line shows its author then the time as captured then its body`() {
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hello knitters</p>")))
        compose.onNodeWithText("Knit Chat").assertIsDisplayed()
        compose.onNodeWithText("@sam").assertIsDisplayed()
        // Exactly the page's text: not converted to the device zone and with no date added.
        compose.onNodeWithText("4:55 PM").assertIsDisplayed()
        compose.onNodeWithText("Hello knitters").assertIsDisplayed()
    }

    @Test
    fun `without a profile opener a line is one item with author time and text`() {
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hello knitters</p>")))
        compose.onNode(hasText("@sam") and hasText("4:55 PM") and hasText("Hello knitters")).assertExists()
    }

    @Test
    fun `with a profile opener the author is its own item and opens the profile`() {
        val opened = mutableListOf<Username>()
        compose.setContent {
            CompositionLocalProvider(LocalProfileOpener provides { opened += it }) {
                ChatScreen(
                    state = loaded(line(1, "sam", "4:55 PM", "<p>Hello knitters</p>")),
                    fallbackTitle = "KAL Hub chat",
                    onBack = {},
                    onRefresh = {},
                )
            }
        }
        // The author is a button (a clickable node is its own TalkBack item); the time and
        // the text are the second item.
        compose.onNodeWithText("@sam").assertHasClickAction()
        compose.onNode(hasText("4:55 PM") and hasText("Hello knitters")).assertExists()
        compose.onNode(hasText("@sam") and hasText("Hello knitters")).assertDoesNotExist()
        compose.onNodeWithText("@sam").performClick()
        compose.runOnIdle { assertEquals(listOf(Username("sam")), opened) }
    }

    @Test
    fun `the list opens scrolled to the newest line`() {
        val many = (1L..60L).map { line(it, "sam", "4:55 PM", "<p>Line number $it</p>") }
        show(loaded(*many.toTypedArray()))
        compose.waitForIdle()
        compose.onNodeWithText("Line number 60").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatLog").assertCountEquals(1)
    }

    @Test
    fun `a presence line shows as a quiet notice`() {
        show(loaded(joined(1, "sam"), line(2, "sam", "4:55 PM", "<p>Hi</p>")))
        compose.onNodeWithText("sam has joined the chat").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatPresenceLine").assertCountEquals(1)
    }

    @Test
    fun `the page title is replaced by the fallback when it has none`() {
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>"), title = null))
        compose.onNodeWithText("KAL Hub chat").assertIsDisplayed()
    }

    @Test
    fun `a room with no lines shows the empty text`() {
        show(loaded())
        compose.onNodeWithText("No messages in this chat yet.").assertIsDisplayed()
    }

    @Test
    fun `the error state shows its message and Retry reloads`() {
        var reloads = 0
        show(ChatState.Error("Chat isn't available right now"), onRefresh = { reloads++ })
        compose.onNodeWithText("Chat isn't available right now").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, reloads) }
    }

    @Test
    fun `the loading state shows the fallback title and no lines`() {
        show(ChatState.Loading)
        compose.onNodeWithText("KAL Hub chat").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatLog").assertCountEquals(0)
    }

    @Test
    fun `the back arrow calls back`() {
        var backs = 0
        show(loaded(), onBack = { backs++ })
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `there is no input field and no send button`() {
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")))
        compose.onAllNodesWithTag("ChatInput").assertCountEquals(0)
        compose.onNodeWithContentDescription("Send").assertDoesNotExist()
    }
}
