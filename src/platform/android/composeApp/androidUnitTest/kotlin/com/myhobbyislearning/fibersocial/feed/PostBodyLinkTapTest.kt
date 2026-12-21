package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import com.myhobbyislearning.fibersocial.feed.html.Inline
import com.myhobbyislearning.fibersocial.feed.html.PostBlock
import com.myhobbyislearning.fibersocial.feed.html.PostDocument
import com.myhobbyislearning.fibersocial.feed.html.TableCell
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.projects.ProjectLink
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pins which handler a tap on a post-body link reaches, and that other taps reach none. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class PostBodyLinkTapTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<String>()
    private val projects = mutableListOf<ProjectLink>()

    private fun linkDoc(href: String, label: String = "LINKLINKLINKLINKLINK") = PostDocument(
        listOf(PostBlock.Paragraph(listOf(Inline.Link(href, listOf(Inline.Text(label))), Inline.Text(" tail words")))),
    )

    private fun show(
        document: PostDocument,
        interactive: Boolean = true,
        projectOpener: ((ProjectLink) -> Unit)? = null,
        openUri: (String) -> Unit = { opened += it },
    ) {
        compose.setContent {
            CompositionLocalProvider(
                LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) = openUri(uri)
                },
                LocalProjectLinkOpener provides projectOpener,
            ) { PostBody(document, interactive = interactive) }
        }
    }

    @Test
    fun `tapping a web link opens it through the uri handler`() {
        show(linkDoc("https://example.com/a"))
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/a"), opened) }
    }

    @Test
    fun `tapping a site-relative link opens the ravelry url`() {
        show(linkDoc("/groups/ravelry-api"))
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://www.ravelry.com/groups/ravelry-api"), opened) }
    }

    @Test
    fun `tapping a project link opens it in-app and not in the browser`() {
        show(linkDoc("https://www.ravelry.com/projects/yarnie/autumn-socks"), projectOpener = { projects += it })
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle {
            assertEquals(listOf(ProjectLink(Username("yarnie"), "autumn-socks")), projects)
            assertTrue(opened.isEmpty())
        }
    }

    @Test
    fun `a failing uri handler does not crash the tap`() {
        var attempts = 0
        show(linkDoc("https://example.com/a"), openUri = { attempts++; error("no activity") })
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(1, attempts) }
    }

    @Test
    fun `tapping plain text after a link fires nothing`() {
        show(linkDoc("https://example.com/a"))
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true)
            .performTouchInput { click(Offset(width - 3f, centerY)) }
        compose.runOnIdle { assertTrue(opened.isEmpty() && projects.isEmpty()) }
    }

    @Test
    fun `a footnote link is inert`() {
        show(linkDoc("#fn1"))
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test
    fun `a javascript link is inert`() {
        show(linkDoc("javascript:alert(1)"))
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test
    fun `a non-interactive body fires nothing`() {
        show(linkDoc("https://example.com/a"), interactive = false)
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test
    fun `a link beside inline emoji still opens`() {
        val emoji = Inline.Image("https://img.example/smile.png", "smile", "emo", 20, 20)
        show(
            PostDocument(listOf(PostBlock.Paragraph(listOf(
                Inline.Link("https://example.com/e", listOf(Inline.Text("LINKLINKLINKLINKLINK"))),
                Inline.Text(" "), emoji,
            )))),
        )
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/e"), opened) }
    }

    @Test
    fun `a link in a heading opens`() {
        show(PostDocument(listOf(PostBlock.Heading(2, listOf(
            Inline.Link("https://example.com/h", listOf(Inline.Text("LINKLINKLINKLINKLINK"))), Inline.Text(" tail"),
        )))))
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/h"), opened) }
    }

    /** Every unmerged node a screen reader can activate; the link tests narrow it further. */
    private fun linkNodes() = compose.onAllNodes(
        SemanticsMatcher("is a link node") { it.config.contains(SemanticsActions.OnClick) },
        useUnmergedTree = true,
    )

    @Test
    fun `a link is exposed as its own focusable clickable node`() {
        show(linkDoc("https://example.com/a"))
        val focusable = linkNodes().fetchSemanticsNodes().filter {
            it.config.contains(SemanticsActions.RequestFocus) && !it.config.contains(SemanticsProperties.Text)
        }
        assertEquals(1, focusable.size, compose.onRoot(useUnmergedTree = true).printToString())
    }

    private fun clickableNodeCount() = linkNodes().fetchSemanticsNodes().size

    @Test
    fun `a footnote link exposes no link node`() {
        show(linkDoc("#fn1"))
        assertEquals(0, clickableNodeCount())
    }

    @Test
    fun `a link in a non-interactive body exposes no link node`() {
        show(linkDoc("https://example.com/a"), interactive = false)
        assertEquals(0, clickableNodeCount())
    }

    @Test
    fun `activating two adjacent links reaches their own targets`() {
        // Robolectric gives link nodes empty bounds, so a coordinate tap cannot tell adjacent links apart there.
        // Activating each link node (as TalkBack does) checks each link carries its own target.
        show(
            PostDocument(listOf(PostBlock.Paragraph(listOf(
                Inline.Link("https://example.com/first", listOf(Inline.Text("AAAAAA"))),
                Inline.Link("https://example.com/second", listOf(Inline.Text("BBBBBB"))),
            )))),
        )
        val links = linkNodes()
        assertEquals(2, links.fetchSemanticsNodes().size)
        compose.runOnUiThread { links[1].fetchSemanticsNode().config[SemanticsActions.OnClick].action?.invoke() }
        compose.runOnUiThread { links[0].fetchSemanticsNode().config[SemanticsActions.OnClick].action?.invoke() }
        compose.runOnIdle { assertEquals(listOf("https://example.com/second", "https://example.com/first"), opened) }
    }

    @Test
    fun `a link that contains an inline emoji still opens`() {
        val emoji = Inline.Image("https://img.example/smile.png", "smile", "emo", 20, 20)
        show(
            PostDocument(listOf(PostBlock.Paragraph(listOf(
                Inline.Link("https://example.com/in", listOf(Inline.Text("LINKLINKLINKLINKLINK "), emoji)),
                Inline.Text(" tail words"),
            )))),
        )
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/in"), opened) }
    }

    @Test
    fun `tapping the emoji inside a link opens the link`() {
        val emoji = Inline.Image("https://img.example/smile.png", "smile", "emo", 20, 20)
        show(
            PostDocument(listOf(PostBlock.Paragraph(listOf(
                Inline.Link("https://example.com/in", listOf(Inline.Text("LINKLINKLINKLINKLINK "), emoji)),
            )))),
        )
        // The emoji is the last thing in the Text node, so its right edge is the placeholder.
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true)
            .performTouchInput { click(Offset(width - 3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/in"), opened) }
    }

    @Test
    fun `a link in a table cell opens`() {
        show(
            PostDocument(listOf(PostBlock.Table(
                headerRow = listOf(TableCell(listOf(Inline.Text("Header")))),
                rows = listOf(listOf(TableCell(listOf(
                    Inline.Link("https://example.com/cell", listOf(Inline.Text("LINKLINKLINKLINKLINK"))),
                    Inline.Text(" tail"),
                )))),
            ))),
        )
        compose.onNodeWithText("LINKLINKLINKLINKLINK", substring = true).performTouchInput { click(Offset(3f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/cell"), opened) }
    }

    @Test
    fun `tapping each of two adjacent links by position reaches its own target`() {
        // Native graphics gives the text real bounds, so the tap position decides the link.
        show(
            PostDocument(listOf(PostBlock.Paragraph(listOf(
                Inline.Link("https://example.com/first", listOf(Inline.Text("AAAAAAAAAAAA"))),
                Inline.Link("https://example.com/second", listOf(Inline.Text("BBBBBBBBBBBB"))),
            )))),
        )
        val text = compose.onNodeWithText("AAAAAAAAAAAABBBBBBBBBBBB", substring = true)
        // The 0.1 and 0.9 fractions rely on the Text node wrapping its text (PostBody gives it no
        // fillMaxWidth), so the node's width is the text's width and each end lands in its own link.
        text.performTouchInput { click(Offset(width * 0.1f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("https://example.com/first"), opened) }
        text.performTouchInput { click(Offset(width * 0.9f, centerY)) }
        compose.runOnIdle {
            assertEquals(listOf("https://example.com/first", "https://example.com/second"), opened)
        }
    }
}
