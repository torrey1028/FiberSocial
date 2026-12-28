package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Writes the line menu, report dialog and block confirm screenshots for the PR. Without
 * `FIBERSOCIAL_RENDER_DIR` each test returns at once. The menu and the dialogs sit in their own
 * windows, so every window of the process is drawn on top of the screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class ChatLineActionsRenderTest {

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

    private fun open(step: Int, dir: String, name: String) {
        compose.setContent {
            CompositionLocalProvider(LocalProfileOpener provides {}) {
                ChatScreen(
                    state = ChatState.Loaded(
                        ChatHistory(
                            chatId = 1,
                            title = "Test Group chat",
                            messages = listOf(
                                line(1, "testuser1", "4:55 PM", "<p>Hello knitters</p>"),
                                line(2, "testuser2", "4:56 PM", "<p>Anyone casting on tonight?</p>"),
                            ),
                        ),
                    ),
                    fallbackTitle = "x",
                    onBack = {},
                    onRefresh = {},
                    lineActions = ChatLineActions("Test Group", Username("testuser1")) {},
                )
            }
        }
        compose.onNodeWithTag("ChatLine-2").performTouchInput { longClick() }
        compose.waitForIdle()
        if (step >= 1) {
            compose.onNodeWithTag(if (step == 1) "ChatLineReport" else "ChatLineBlock").performClick()
            compose.waitForIdle()
        }
        snapshot(dir, name)
    }

    private fun snapshot(dir: String, file: String) {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val views = global.getMethod("getInstance").invoke(null).let { inst ->
            val f = global.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (f.get(inst) as List<android.view.View>).toList()
        }
        val base = compose.activity.window.decorView
        val img = android.graphics.Bitmap.createBitmap(
            base.width.coerceAtLeast(1), base.height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        val canvas = android.graphics.Canvas(img)
        for (v in views) {
            canvas.save()
            val p = v.layoutParams as? android.view.WindowManager.LayoutParams
            val x = if (v === base) 0f else (p?.x ?: 0).toFloat()
            val y = if (v === base) 0f else (p?.y ?: 0).toFloat()
            // A window that is smaller than the screen is centred, as a dialog is.
            val cx = if (v === base || p == null || p.x != 0) x else ((img.width - v.width) / 2f)
            val cy = if (v === base || p == null || p.y != 0) y else ((img.height - v.height) / 2f)
            canvas.translate(cx, cy)
            v.draw(canvas)
            canvas.restore()
        }
        java.io.File(dir).mkdirs()
        val w = img.width
        val h = img.height
        val bi = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val px = IntArray(w * h)
        img.getPixels(px, 0, w, 0, 0, w, h)
        bi.setRGB(0, 0, w, h, px, 0, w)
        javax.imageio.ImageIO.write(bi, "png", java.io.File(dir, file))
    }

    @Test fun `render line menu`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        open(0, dir, "chat-line-menu.png")
    }

    @Test fun `render report dialog`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        open(1, dir, "chat-line-report.png")
    }

    @Test fun `render block confirm`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        open(2, dir, "chat-line-block.png")
    }
}
