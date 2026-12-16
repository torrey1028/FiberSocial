package com.myhobbyislearning.fibersocial.projects

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import java.io.File
import javax.imageio.ImageIO
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Back from project B to project A shows A as the user left it, with no spinner (#539).
 * When FIBERSOCIAL_RENDER_DIR is set, it also writes PNG files of the old screen (a spinner)
 * and the new screen, for the PR. Run it alone then (`--tests '*ProjectPageBackTest'`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class ProjectPageBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val linkA = ProjectLink("exampleknitter", "autumn-socks")
    private val linkB = ProjectLink("examplecrocheter", "granny-blanket")
    private val projectA = ProjectDetail(
        id = 1L, name = "Autumn Socks", permalink = "autumn-socks", statusName = "In progress",
        craftName = "Knitting", progress = 60, notes = "Cozy socks in an example yarn.",
    )
    private val projectB = ProjectDetail(
        id = 2L, name = "Granny Blanket", permalink = "granny-blanket", statusName = "Finished",
        craftName = "Crochet", progress = 100,
    )
    private val commentsA = ProjectCommentsState.Loaded(
        listOf(ProjectComment(id = 5L, commentHtml = "<p>Lovely colours!</p>")),
    )

    private fun show(state: () -> ProjectPageState) {
        compose.setContent {
            MaterialTheme {
                ProjectPageScreen(
                    state = state(),
                    commentsState = commentsA,
                    postState = CommentPostState.Idle,
                    pattern = null,
                    currentUsername = null,
                    onBack = {},
                    onRetry = {},
                    onPostComment = {},
                    onPostErrorShown = {},
                    onDeleteComment = {},
                    blockedUsernames = emptySet(),
                )
            }
        }
    }

    @Test
    fun `Back from B shows A at once without a spinner`() {
        var state by mutableStateOf<ProjectPageState>(ProjectPageState.Loaded(linkB, projectB))
        show { state }
        compose.onNodeWithText("Granny Blanket").assertIsDisplayed()

        state = ProjectPageState.Loaded(linkA, projectA)
        compose.waitForIdle()

        compose.onNodeWithText("Autumn Socks").assertIsDisplayed()
        compose.onNodeWithText("Lovely colours!").assertIsDisplayed()
    }

    private fun snapshot(name: String) {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val img = android.graphics.Bitmap.createBitmap(
            view.width.coerceAtLeast(1), view.height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        view.draw(android.graphics.Canvas(img))
        File(dir).mkdirs()
        val bi = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val px = IntArray(img.width * img.height)
        img.getPixels(px, 0, img.width, 0, 0, img.width, img.height)
        bi.setRGB(0, 0, img.width, img.height, px, 0, img.width)
        ImageIO.write(bi, "png", File(dir, "$name.png"))
    }

    @Test
    fun `render before and after`() {
        if (System.getenv("FIBERSOCIAL_RENDER_DIR") == null) return
        var state by mutableStateOf<ProjectPageState>(ProjectPageState.Loaded(linkB, projectB))
        show { state }
        snapshot("1-page-B")
        state = ProjectPageState.Loading(linkA) // what Back showed before the fix
        snapshot("2-back-before")
        state = ProjectPageState.Loaded(linkA, projectA) // what Back shows now
        snapshot("3-back-after")
    }
}
