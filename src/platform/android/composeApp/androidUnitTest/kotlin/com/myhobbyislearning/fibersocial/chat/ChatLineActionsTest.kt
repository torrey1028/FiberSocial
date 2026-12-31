package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.RAVELRY_REPORT_VIOLATION_URL
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import com.myhobbyislearning.fibersocial.ui.UiStrings
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The long-press menu on a member's chat line, the report dialog and the block confirm. */
@RunWith(RobolectricTestRunner::class)
class ChatLineActionsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun line(id: Long, who: String, text: String = "Line number $id") = ChatMessage(
        id = id,
        kind = ChatMessageKind.Message,
        authorUsername = Username(who),
        avatarUrl = null,
        timeText = "4:55 PM",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>$text</p>"),
    )

    private fun joined(id: Long, who: String) = ChatMessage(
        id = id,
        kind = ChatMessageKind.Presence,
        authorUsername = Username(who),
        avatarUrl = null,
        timeText = "",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>$who has joined the chat</p>"),
    )

    private val blocked = mutableListOf<Username>()
    private val opened = mutableListOf<String>()

    private fun show(
        vararg messages: ChatMessage,
        me: Username? = Username("me"),
        actions: Boolean = true,
    ) = compose.setContent {
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        CompositionLocalProvider(
            LocalUriHandler provides handler,
            LocalProfileOpener provides {},
        ) {
            ChatScreen(
                state = ChatState.Loaded(ChatHistory(25058, "Knit Chat", messages.toList())),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                lineActions = if (actions) ChatLineActions("Knit & Purl", me) { blocked += it } else null,
            )
        }
    }

    private fun longPress(id: Long) {
        compose.onNodeWithTag("ChatLine-$id").performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun `a long press on a member line opens the menu with Report and Block`() {
        show(line(1, "sam"))
        longPress(1)

        compose.onNodeWithTag("ChatLineReport").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("ChatLineBlock").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Block @sam").assertIsDisplayed()
    }

    @Test
    fun `there is no menu on the own lines even in another letter case`() {
        show(line(1, "ME"), me = Username("me"))
        longPress(1)

        compose.onAllNodesWithTag("ChatLineReport").assertCountEquals(0)
        compose.onAllNodesWithTag("ChatLineBlock").assertCountEquals(0)
    }

    @Test
    fun `there is no menu on a join notice`() {
        show(line(1, "sam"), joined(2, "bo"))
        compose.onNodeWithTag("ChatPresenceLine").performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onAllNodesWithTag("ChatLineReport").assertCountEquals(0)
        compose.onAllNodesWithTag("ChatLineBlock").assertCountEquals(0)
    }

    @Test
    fun `there is no menu without line actions`() {
        show(line(1, "sam"), actions = false)
        longPress(1)

        compose.onAllNodesWithTag("ChatLineReport").assertCountEquals(0)
    }

    @Test
    fun `the menu is reachable without a long press by an accessibility action`() {
        show(line(1, "sam"))
        val actions = compose.onNodeWithTag("ChatLine-1").fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
        assertEquals(listOf("Report or block"), actions.map { it.label })

        compose.runOnUiThread { actions.single().action() }
        compose.waitForIdle()

        compose.onNodeWithTag("ChatLineReport").assertIsDisplayed()
    }

    @Test
    fun `a member line has no click action so a tap does nothing and TalkBack offers none`() {
        show(line(1, "sam"))
        val config = compose.onNodeWithTag("ChatLine-1").fetchSemanticsNode().config

        assertTrue(SemanticsActions.OnClick !in config)
    }

    @Test
    fun `a member line has a long press action that opens the menu`() {
        show(line(1, "sam"))
        val action = compose.onNodeWithTag("ChatLine-1").fetchSemanticsNode()
            .config[SemanticsActions.OnLongClick]
        assertEquals("Report or block", action.label)

        compose.runOnUiThread { action.action?.invoke() }
        compose.waitForIdle()

        compose.onNodeWithTag("ChatLineReport").assertIsDisplayed()
    }

    @Test
    fun `an own line has no long press action`() {
        show(line(1, "me"))
        val config = compose.onNodeWithTag("ChatLine-1").fetchSemanticsNode().config

        assertTrue(SemanticsActions.OnLongClick !in config)
    }

    @Test
    fun `a long press on the author name still opens the menu`() {
        show(line(1, "sam"))
        compose.onNodeWithText("@sam", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithTag("ChatLineReport").assertIsDisplayed()
    }

    @Test
    fun `the own lines have no accessibility action`() {
        show(line(1, "me"))
        val config = compose.onNodeWithTag("ChatLine-1").fetchSemanticsNode().config

        assertTrue(SemanticsActions.CustomActions !in config)
    }

    @Test
    fun `Report opens the dialog with both routes and the block option`() {
        show(line(1, "sam"))
        longPress(1)
        compose.onNodeWithTag("ChatLineReport").performClick()

        compose.onNodeWithTag("ReportChatLineDialog").assertIsDisplayed()
        compose.onNodeWithText(UiStrings.REPORT_ON_RAVELRY_WEB).assertIsDisplayed()
        compose.onNodeWithText(UiStrings.REPORT_TO_DEVELOPER).assertIsDisplayed()
        compose.onNodeWithText("Also block this user").assertIsDisplayed()
        assertTrue(blocked.isEmpty())
    }

    @Test
    fun `Report to Ravelry opens the contact page and blocks nobody`() {
        show(line(1, "sam"))
        longPress(1)
        compose.onNodeWithTag("ChatLineReport").performClick()
        compose.onNodeWithTag("ReportOnRavelryWeb").performClick()

        assertEquals(listOf(RAVELRY_REPORT_VIOLATION_URL), opened)
        assertTrue(blocked.isEmpty())
        compose.onAllNodesWithTag("ReportChatLineDialog").assertCountEquals(0)
    }

    @Test
    fun `Report to the developer opens a draft with no line text`() {
        show(line(1, "sam", "secret words"))
        longPress(1)
        compose.onNodeWithTag("ChatLineReport").performClick()
        compose.onNodeWithTag("ReportToDeveloper").performClick()

        val uri = opened.single()
        assertTrue(uri.startsWith("mailto:"))
        assertTrue(uri.contains("25058"))
        assertTrue(!uri.contains("secret"))
        assertTrue(blocked.isEmpty())
    }

    @Test
    fun `Also block this user blocks the author when a route is chosen`() {
        show(line(1, "sam"))
        longPress(1)
        compose.onNodeWithTag("ChatLineReport").performClick()
        compose.onNodeWithTag("ReportAlsoBlockSender").performClick().assertIsOn()
        compose.onNodeWithTag("ReportToDeveloper").performClick()

        assertEquals(listOf(Username("sam")), blocked)
        assertEquals(1, opened.size)
    }

    @Test
    fun `Block asks first and blocks only after the confirm`() {
        show(line(1, "sam"))
        longPress(1)
        compose.onNodeWithTag("ChatLineBlock").performClick()

        compose.onNodeWithText("Block @sam?").assertIsDisplayed()
        assertTrue(blocked.isEmpty())
        compose.onNodeWithTag("ConfirmBlockUser").performClick()

        assertEquals(listOf(Username("sam")), blocked)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `cancel in the block confirm blocks nobody`() {
        show(line(1, "sam"))
        longPress(1)
        compose.onNodeWithTag("ChatLineBlock").performClick()
        compose.onNodeWithText(UiStrings.CANCEL).performClick()

        assertTrue(blocked.isEmpty())
        compose.onAllNodesWithTag("ConfirmBlockUser").assertCountEquals(0)
    }

    private var shown by mutableStateOf(emptyList<ChatMessage>())

    /** A room whose lines the test can grow, with `bo` as the author of every line. */
    private fun showGrowing(count: Long) {
        shown = (1L..count).map { line(it, "bo") }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }) {
                ChatScreen(
                    state = ChatState.Loaded(ChatHistory(25058, "Knit Chat", shown)),
                    fallbackTitle = "x",
                    onBack = {},
                    onRefresh = {},
                    lineActions = ChatLineActions("Knit & Purl", Username("me")) { blocked += it },
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the report dialog stays open when its line scrolls out of the list`() {
        showGrowing(20)
        longPress(20)
        compose.onNodeWithTag("ChatLineReport").performClick()
        compose.onNodeWithTag("ReportChatLineDialog").assertIsDisplayed()

        shown = shown + (21L..60L).map { line(it, "bo") }
        compose.waitForIdle()

        compose.onNodeWithTag("ReportChatLineDialog").assertIsDisplayed()
    }

    @Test
    fun `the block confirm stays open when its line scrolls out of the list`() {
        showGrowing(20)
        longPress(20)
        compose.onNodeWithTag("ChatLineBlock").performClick()
        compose.onNodeWithTag("ConfirmBlockUser").assertIsDisplayed()

        shown = shown + (21L..60L).map { line(it, "bo") }
        compose.waitForIdle()

        compose.onNodeWithTag("ConfirmBlockUser").assertIsDisplayed()
        compose.onNodeWithTag("ConfirmBlockUser").performClick()
        assertEquals(listOf(Username("bo")), blocked)
    }

    @Test
    fun `scrolling back to a line does not reopen a closed dialog`() {
        showGrowing(20)
        longPress(20)
        compose.onNodeWithTag("ChatLineReport").performClick()
        compose.onNodeWithText(UiStrings.CANCEL).performClick()
        shown = shown + (21L..60L).map { line(it, "bo") }
        compose.waitForIdle()

        compose.onNodeWithTag("ChatLog").performScrollToIndex(19)
        compose.waitForIdle()

        compose.onAllNodesWithTag("ReportChatLineDialog").assertCountEquals(0)
    }

    @Test
    fun `a long press on the author name opens the menu`() {
        show(line(1, "sam"))
        compose.onNodeWithText("@sam").performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithTag("ChatLineReport").assertIsDisplayed()
    }

    @Test
    fun `without the signed in name Report is offered and Block is not`() {
        show(line(1, "sam"), me = null)
        longPress(1)

        compose.onNodeWithTag("ChatLineReport").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatLineBlock").assertCountEquals(0)
        compose.onNodeWithTag("ChatLineReport").performClick()
        compose.onAllNodesWithText("Also block this user").assertCountEquals(0)
    }

    @Test
    fun `the block confirm names chat lines`() {
        show(line(1, "sam"))
        longPress(1)
        compose.onNodeWithTag("ChatLineBlock").performClick()

        compose.onNodeWithText("chat lines", substring = true).assertIsDisplayed()
    }
}
