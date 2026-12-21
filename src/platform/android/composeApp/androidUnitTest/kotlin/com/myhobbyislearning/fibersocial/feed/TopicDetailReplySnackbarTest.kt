package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.imageio.ImageIO

/** A reply to a partly loaded topic is not in the list, so the screen says it went out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TopicDetailReplySnackbarTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topic = FeedItem(
        id = TopicId(1L), groupId = GroupId(2L), groupName = "Example Group", lastPostAt = null,
        author = RavelryUser(username = Username("tester")), title = "A topic", bodySummary = "",
        postCount = 40, unreadCount = 0, firstUnreadPostNumber = null,
    )
    private val posts = (1L..3L).map {
        Post(id = it, bodyHtml = "<p>Invented post $it</p>", user = RavelryUser(username = Username("user$it")))
    }

    private fun show(reply: androidx.compose.runtime.MutableState<ReplyState>) {
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(posts = posts, hasMore = true),
                onBack = {},
                onVote = { _, _ -> },
                replyState = reply.value,
                onReplySent = { reply.value = ReplyState.Idle },
            )
        }
    }

    @Test
    fun `an offscreen reply shows the snackbar`() {
        val reply = mutableStateOf<ReplyState>(ReplyState.Idle)
        show(reply)
        compose.onNodeWithText(REPLY_OFFSCREEN_MESSAGE).assertDoesNotExist()
        reply.value = ReplyState.Sent(offscreen = true)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTextCount(REPLY_OFFSCREEN_MESSAGE) > 0
        }
    }

    @Test
    fun `a reply placed in the list shows no snackbar`() {
        val reply = mutableStateOf<ReplyState>(ReplyState.Idle)
        show(reply)
        reply.value = ReplyState.Sent(offscreen = false)
        compose.waitForIdle()
        compose.onNodeWithText(REPLY_OFFSCREEN_MESSAGE).assertDoesNotExist()
    }

    /** Renders before/after PNGs when FIBERSOCIAL_RENDER_DIR is set; otherwise does nothing. */
    @Test
    fun `render before and after`() {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        val reply = mutableStateOf<ReplyState>(ReplyState.Idle)
        show(reply)
        compose.waitForIdle()
        save(File(dir, "before.png"))
        reply.value = ReplyState.Sent(offscreen = true)
        compose.waitUntil(5_000) { compose.onAllNodesWithTextCount(REPLY_OFFSCREEN_MESSAGE) > 0 }
        compose.waitForIdle()
        save(File(dir, "after.png"))
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCount(t: String) =
        onAllNodes(androidx.compose.ui.test.hasText(t)).fetchSemanticsNodes().size

    private fun save(file: File) {
        // captureToImage() waits for a PixelCopy that never completes under Robolectric
        // here, so draw the window directly (same approach as FontScaleRenderTest).
        val view = compose.activity.window.decorView
        val img = android.graphics.Bitmap.createBitmap(
            view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888,
        )
        view.draw(android.graphics.Canvas(img))
        file.parentFile?.mkdirs()
        val bi = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val px = IntArray(img.width * img.height)
        img.getPixels(px, 0, img.width, 0, 0, img.width, img.height)
        bi.setRGB(0, 0, img.width, img.height, px, 0, img.width)
        ImageIO.write(bi, "png", file)
    }
}
