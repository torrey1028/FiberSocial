package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** The chat screen draws every [ChatState] and passes Back and Retry on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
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
        draft: String = "",
        sendState: ChatSendState = ChatSendState.Idle,
        onDraftChange: (String) -> Unit = {},
        onSend: () -> Unit = {},
    ) = compose.setContent {
        ChatScreen(
            state = state,
            fallbackTitle = "KAL Hub chat",
            onBack = onBack,
            onRefresh = onRefresh,
            draft = draft,
            sendState = sendState,
            onDraftChange = onDraftChange,
            onSend = onSend,
        )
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
    fun `the loaded screen has an input and a Send button that is off while the text is blank`() {
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")))
        compose.onNodeWithTag("ChatInput").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
    }

    @Test
    fun `a whitespace only draft keeps Send off`() {
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")), draft = "   ")
        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
    }

    @Test
    fun `typing calls the change handler and Send calls send`() {
        val typed = mutableListOf<String>()
        var sends = 0
        show(
            loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")),
            draft = "hello",
            onDraftChange = { typed += it },
            onSend = { sends++ },
        )
        compose.onNodeWithTag("ChatInput").performTextInput("!")
        // The cursor starts at the front of a text set from outside.
        assertEquals(listOf("!hello"), typed)
        compose.onNodeWithContentDescription("Send message").assertIsEnabled().performClick()
        assertEquals(1, sends)
    }

    @Test
    fun `the keyboard Send action sends`() {
        var sends = 0
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")), draft = "hello", onSend = { sends++ })
        compose.onNodeWithTag("ChatInput").performImeAction()
        assertEquals(1, sends)
    }

    @Test
    fun `the keyboard Send action does nothing for a blank draft or while sending`() {
        var sends = 0
        show(loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")), draft = " ", onSend = { sends++ })
        compose.onNodeWithTag("ChatInput").performImeAction()
        assertEquals(0, sends)
    }

    @Test
    fun `while sending the button is off and shows progress`() {
        var sends = 0
        show(
            loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")),
            draft = "hello",
            sendState = ChatSendState.Sending,
            onSend = { sends++ },
        )
        compose.onNodeWithTag("ChatSendButton").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Sending").assertExists()
        compose.onNodeWithTag("ChatInput").performImeAction()
        assertEquals(0, sends)
    }

    @Test
    fun `a failed send shows its message and keeps the text`() {
        show(
            loaded(line(1, "sam", "4:55 PM", "<p>Hi</p>")),
            draft = "hello",
            sendState = ChatSendState.Failed("Couldn't send your message."),
        )
        compose.onNodeWithText("Couldn't send your message.").assertIsDisplayed()
        compose.onNodeWithText("hello").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send message").assertIsEnabled()
        compose.onNodeWithText("Hi").assertIsDisplayed()
    }

    @Test
    fun `an empty room still has the input`() {
        show(loaded())
        compose.onNodeWithText("No messages in this chat yet.").assertIsDisplayed()
        compose.onNodeWithTag("ChatInput").assertIsDisplayed()
    }

    @Test
    fun `loading and error states have no input`() {
        show(ChatState.Loading)
        compose.onAllNodesWithTag("ChatInput").assertCountEquals(0)
    }

    @Test
    fun `the error state has no input`() {
        show(ChatState.Error("Chat isn't available right now"))
        compose.onAllNodesWithTag("ChatInput").assertCountEquals(0)
    }

    // --- renders for the PR: set FIBERSOCIAL_RENDER_DIR to write PNGs --------------------

    private fun render(name: String, draft: String, sendState: ChatSendState) {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        show(
            loaded(
                line(1, "testuser1", "4:55 PM", "<p>Hello knitters</p>"),
                line(2, "testuser2", "4:56 PM", "<p>Anyone casting on tonight?</p>"),
                title = "Test Group chat",
            ),
            draft = draft,
            sendState = sendState,
        )
        compose.waitForIdle()
        // Draw the window directly: captureToImage() waits for a PixelCopy that never
        // completes under Robolectric on this host.
        val view = compose.activity.window.decorView
        val img = android.graphics.Bitmap.createBitmap(
            view.width.coerceAtLeast(1), view.height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        view.draw(android.graphics.Canvas(img))
        java.io.File(dir).mkdirs()
        val w = img.width
        val h = img.height
        val bi = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val px = IntArray(w * h)
        img.getPixels(px, 0, w, 0, 0, w, h)
        bi.setRGB(0, 0, w, h, px, 0, w)
        javax.imageio.ImageIO.write(bi, "png", java.io.File(dir, "chat-send-$name.png"))
    }

    @Test fun `render empty input`() = render("empty", "", ChatSendState.Idle)

    @Test fun `render typed input`() = render("typed", "Yes! Starting a hat.", ChatSendState.Idle)

    @Test fun `render sending`() = render("sending", "Yes! Starting a hat.", ChatSendState.Sending)

    @Test
    fun `render failed`() = render(
        "failed",
        "Yes! Starting a hat.",
        ChatSendState.Failed(ChatViewModel.CHAT_SEND_FAILED_MESSAGE),
    )
}
