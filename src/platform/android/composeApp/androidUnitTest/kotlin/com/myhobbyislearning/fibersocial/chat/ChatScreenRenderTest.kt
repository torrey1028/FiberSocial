package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Writes the chat input screenshots for the PR. Without `FIBERSOCIAL_RENDER_DIR` each test
 * returns at once. Kept apart from [ChatScreenTest] so the native graphics mode and the
 * SDK level do not change the environment of the behaviour tests.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class ChatScreenRenderTest {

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

    private fun render(name: String, draft: String, sendState: ChatSendState) {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        val state = ChatState.Loaded(
            ChatHistory(
                chatId = 1,
                title = "Test Group chat",
                messages = listOf(
                    line(1, "testuser1", "4:55 PM", "<p>Hello knitters</p>"),
                    line(2, "testuser2", "4:56 PM", "<p>Anyone casting on tonight?</p>"),
                ),
            ),
        )
        compose.setContent {
            ChatScreen(
                state = state,
                fallbackTitle = "KAL Hub chat",
                onBack = {},
                onRefresh = {},
                draft = draft,
                sendState = sendState,
            )
        }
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
