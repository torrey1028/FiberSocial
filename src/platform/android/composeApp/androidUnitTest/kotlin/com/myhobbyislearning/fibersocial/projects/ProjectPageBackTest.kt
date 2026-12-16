package com.myhobbyislearning.fibersocial.projects

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.performScrollTo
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

    private fun show(
        comments: ProjectCommentsState = commentsA,
        onScrollChanged: (ProjectLink, Int) -> Unit = { _, _ -> },
        state: () -> ProjectPageState,
    ) {
        compose.setContent {
            MaterialTheme {
                ProjectPageScreen(
                    state = state(),
                    commentsState = comments,
                    postState = CommentPostState.Idle,
                    pattern = null,
                    currentUsername = null,
                    onBack = {},
                    onRetry = {},
                    onPostComment = {},
                    onPostErrorShown = {},
                    onDeleteComment = {},
                    blockedUsernames = emptySet(),
                    onScrollChanged = onScrollChanged,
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

    private val many = ProjectCommentsState.Loaded(
        (1L..30L).map { ProjectComment(id = it, commentHtml = "<p>Comment number $it</p>") },
    )

    /** Stands in for the ViewModel: one offset per stack entry, handed back through [ProjectPageState.Loaded.scroll]. */
    @Test
    fun `A scrolled to the bottom is still there after A then B then A again and Back twice`() {
        val offsets = mutableListOf(0)  // one offset per stack entry; the last entry is on screen
        var state by mutableStateOf<ProjectPageState>(ProjectPageState.Loaded(linkA, projectA))
        show(many, onScrollChanged = { _, offset -> offsets[offsets.lastIndex] = offset }) { state }
        compose.onNodeWithText("Comment number 30").performScrollTo()  // A, to the bottom
        compose.waitForIdle()

        offsets += 0; state = ProjectPageState.Loaded(linkB, projectB)  // open B
        compose.waitForIdle()
        offsets += 0; state = ProjectPageState.Loading(linkA)           // open A again
        compose.waitForIdle()
        state = ProjectPageState.Loaded(linkA, projectA)
        compose.waitForIdle()
        compose.onNodeWithText("Comment number 30").assertIsNotDisplayed() // A' starts at the top
        compose.onNodeWithText("Comment number 5").performScrollTo()       // a little way down
        compose.waitForIdle()

        offsets.removeAt(offsets.lastIndex); state = ProjectPageState.Loaded(linkB, projectB, offsets.last())  // Back
        compose.waitForIdle()
        offsets.removeAt(offsets.lastIndex); state = ProjectPageState.Loaded(linkA, projectA, offsets.last())  // Back
        compose.waitForIdle()

        compose.onNodeWithText("Comment number 30").assertIsDisplayed()
    }

    @Test
    fun `a page opened anew starts at the top even if it was left scrolled`() {
        var state by mutableStateOf<ProjectPageState>(ProjectPageState.Loaded(linkA, projectA))
        show(many) { state }
        compose.onNodeWithText("Comment number 30").performScrollTo()
        state = ProjectPageState.Loaded(linkB, projectB)
        compose.waitForIdle()
        state = ProjectPageState.Loading(linkA)           // A opened anew: always loads first
        compose.waitForIdle()
        state = ProjectPageState.Loaded(linkA, projectA)
        compose.waitForIdle()

        compose.onNodeWithText("Comment number 30").assertIsNotDisplayed()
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

    @Test
    fun `render scrolled A after Back`() {
        if (System.getenv("FIBERSOCIAL_RENDER_DIR") == null) return
        var offset = 0
        var state by mutableStateOf<ProjectPageState>(ProjectPageState.Loaded(linkA, projectA))
        show(many, onScrollChanged = { _, o -> offset = o }) { state }
        compose.onNodeWithText("Comment number 30").performScrollTo()
        compose.waitForIdle()
        snapshot("4-A-scrolled")
        state = ProjectPageState.Loaded(linkB, projectB)
        compose.waitForIdle()
        state = ProjectPageState.Loaded(linkA, projectA, offset)
        snapshot("5-A-after-back")
    }
}
