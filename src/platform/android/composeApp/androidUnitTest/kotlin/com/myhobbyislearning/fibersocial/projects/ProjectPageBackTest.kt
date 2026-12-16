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
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.onAllNodesWithText
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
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

    /**
     * The real [ProjectPageViewModel] over a MockEngine client, collected and wired the way
     * `ProjectRoute` does it (that function is internal to another module, so its
     * `onScrollChanged = { link, offset -> projectPage.saveScroll(link, offset) }` is mirrored here).
     * If `saveScroll`, the saved offset on Back or that wiring breaks, this test fails.
     */
    @Test
    fun `A scrolled to the bottom is still there after A then B then A again and Back twice`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = ProjectPageViewModel(RavelryApiClient(mockClient(), MemoryTokens()), scope)
            compose.setContent {
                val state by vm.state.collectAsState()
                val comments by vm.commentsState.collectAsState()
                MaterialTheme {
                    ProjectPageScreen(
                        state = state,
                        commentsState = comments,
                        postState = CommentPostState.Idle,
                        pattern = null,
                        currentUsername = null,
                        onBack = { vm.dismiss() },
                        onRetry = {},
                        onPostComment = {},
                        onPostErrorShown = {},
                        onDeleteComment = {},
                        blockedUsernames = emptySet(),
                        onScrollChanged = { link, offset -> vm.saveScroll(link, offset) },
                    )
                }
            }
            fun awaitText(text: String) = compose.waitUntil(10_000) {
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }

            vm.open(linkA)
            awaitText("Comment number 30")
            compose.onNodeWithText("Comment number 30").performScrollTo()  // A, to the bottom
            compose.waitForIdle()

            vm.open(linkB)
            awaitText("Granny Blanket")
            vm.open(linkA)                                                 // A again, a new page
            awaitText("Comment number 5")
            compose.onNodeWithText("Comment number 30").assertIsNotDisplayed() // A' starts at the top
            compose.onNodeWithText("Comment number 5").performScrollTo()       // a little way down
            compose.waitForIdle()

            vm.dismiss()
            awaitText("Granny Blanket")
            vm.dismiss()
            awaitText("Autumn Socks")
            compose.waitForIdle()

            compose.onNodeWithText("Comment number 30").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    private class MemoryTokens : TokenStorage {
        private var token: AuthToken? = AuthToken("t", "r", Long.MAX_VALUE, "sess=test")
        override suspend fun save(token: AuthToken) { this.token = token }
        override suspend fun load(): AuthToken? = token
        override suspend fun clear() { token = null }
    }

    /** Routes are keyed by method and path, never by arrival order. */
    private fun mockClient(): HttpClient {
        val thirty = (1..30).joinToString(",") { """{"id":$it,"comment_html":"<p>Comment number $it</p>"}""" }
        val engine = MockEngine { request ->
            val body = when (request.method.value + " " + request.url.encodedPath) {
                "GET /projects/exampleknitter/autumn-socks.json" ->
                    """{"project":{"id":1,"name":"Autumn Socks","permalink":"autumn-socks","status_name":"In progress","craft_name":"Knitting","progress":60,"notes":"Cozy socks in an example yarn."}}"""
                "GET /projects/examplecrocheter/granny-blanket.json" ->
                    """{"project":{"id":2,"name":"Granny Blanket","permalink":"granny-blanket","status_name":"Finished","craft_name":"Crochet","progress":100}}"""
                "GET /projects/exampleknitter/1/comments.json" -> """{"comments":[$thirty]}"""
                "GET /projects/examplecrocheter/2/comments.json" -> """{"comments":[]}"""
                else -> return@MockEngine respond("{}", HttpStatusCode.NotFound,
                    headersOf("Content-Type", ContentType.Application.Json.toString()))
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        return HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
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
