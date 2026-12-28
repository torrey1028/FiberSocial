package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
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
        snapshot(dir, "chat-send-$name.png")
    }

    private fun snapshot(dir: String, file: String) {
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
        javax.imageio.ImageIO.write(bi, "png", java.io.File(dir, file))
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

    private fun joined(id: Long) = ChatMessage(
        id = id,
        kind = ChatMessageKind.Presence,
        authorUsername = Username("testuser2"),
        avatarUrl = null,
        timeText = "",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>testuser2 has joined the chat</p>"),
    )

    @Test
    fun `render here now and collapsed notices`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        val state = ChatState.Loaded(
            ChatHistory(
                chatId = 1,
                title = "Test Group chat",
                messages = listOf(
                    line(1, "testuser1", "4:55 PM", "<p>Hello knitters</p>"),
                    joined(2), joined(3), joined(4), joined(5), joined(6), joined(7),
                    line(8, "testuser2", "4:58 PM", "<p>Back again</p>"),
                    joined(9),
                ),
            ),
        )
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.myhobbyislearning.fibersocial.profile.LocalProfileOpener provides {},
            ) {
                ChatScreen(
                    state = state,
                    fallbackTitle = "KAL Hub chat",
                    onBack = {},
                    onRefresh = {},
                    presence = ChatPresence(listOf(Username("testuser1"), Username("testuser2")), emptyList()),
                )
            }
        }
        compose.waitForIdle()
        snapshot(dir, "chat-presence-here-now.png")
    }

    @Test
    fun `render new messages chip`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        var count by androidx.compose.runtime.mutableStateOf(40)
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.myhobbyislearning.fibersocial.profile.LocalProfileOpener provides {},
            ) {
                ChatScreen(
                    state = ChatState.Loaded(
                        ChatHistory(
                            chatId = 1,
                            title = "Test Group chat",
                            messages = (1L..count).map { line(it, "testuser1", "4:55 PM", "<p>Line number $it</p>") },
                        ),
                    ),
                    fallbackTitle = "KAL Hub chat",
                    onBack = {},
                    onRefresh = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        count = 41
        compose.waitForIdle()
        snapshot(dir, "chat-presence-new-messages.png")
    }

    @Test
    fun `render here now sheet`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        compose.setContent {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                HereNowSheetContent(listOf(Username("testuser1"), Username("testuser2")))
            }
        }
        snapshot(dir, "chat-presence-here-now-sheet.png")
    }

    private fun renderBlocked(name: String, blocked: Set<Username>) {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        val state = ChatState.Loaded(
            ChatHistory(
                chatId = 1,
                title = "Test Group chat",
                messages = listOf(
                    line(1, "testuser1", "4:55 PM", "<p>Hello knitters</p>"),
                    joined(2),
                    line(3, "testuser2", "4:57 PM", "<p>Anyone casting on tonight?</p>"),
                    line(4, "testuser1", "4:58 PM", "<p>Yes, a hat</p>"),
                    joined(5),
                ),
            ),
        )
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.myhobbyislearning.fibersocial.profile.LocalProfileOpener provides {},
            ) {
                ChatScreen(
                    state = state,
                    fallbackTitle = "KAL Hub chat",
                    onBack = {},
                    onRefresh = {},
                    presence = ChatPresence(listOf(Username("testuser1"), Username("testuser2")), listOf(1, 2)),
                    blockedUsernames = blocked,
                )
            }
        }
        snapshot(dir, "chat-block-$name.png")
    }

    @Test fun `render room before block`() = renderBlocked("before", emptySet())

    @Test fun `render room after block`() = renderBlocked("after", setOf(Username("testuser2")))
}
