package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import kotlin.math.abs
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Presence, grouping of notices, scrolling and touch targets of the chat screen. */
@RunWith(RobolectricTestRunner::class)
class ChatPresenceScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun line(id: Long, text: String = "Line number $id") = ChatMessage(
        id = id,
        kind = ChatMessageKind.Message,
        authorUsername = Username("sam"),
        avatarUrl = null,
        timeText = "4:55 PM",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>$text</p>"),
    )

    private fun joined(id: Long, who: String = "sam") = ChatMessage(
        id = id,
        kind = ChatMessageKind.Presence,
        authorUsername = Username(who),
        avatarUrl = null,
        timeText = "",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>$who has joined the chat</p>"),
    )

    private fun loaded(messages: List<ChatMessage>) =
        ChatState.Loaded(ChatHistory(chatId = 1, title = "Knit Chat", messages = messages))

    @Test
    fun `a run of join notices shows once with its count`() {
        compose.setContent {
            ChatScreen(
                state = loaded(listOf(joined(1), joined(2), joined(3), line(4), joined(5, "bo"))),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
            )
        }
        compose.onAllNodesWithTag("ChatPresenceLine").assertCountEquals(2)
        compose.onNodeWithText("sam has joined the chat · 3 times").assertIsDisplayed()
        compose.onNodeWithText("bo has joined the chat").assertIsDisplayed()
    }

    @Test
    fun `a notice is one item described as a notice`() {
        compose.setContent {
            ChatScreen(state = loaded(listOf(joined(1))), fallbackTitle = "x", onBack = {}, onRefresh = {})
        }
        compose.onNode(hasContentDescription("Notice: sam has joined the chat")).assertExists()
    }

    @Test
    fun `no count shows without presence or with an empty list`() {
        compose.setContent {
            ChatScreen(state = loaded(listOf(line(1))), fallbackTitle = "x", onBack = {}, onRefresh = {})
        }
        compose.onAllNodesWithTag("ChatHereNow").assertCountEquals(0)
    }

    @Test
    fun `the here now count opens a list of names that open profiles`() {
        val opened = mutableListOf<Username>()
        compose.setContent {
            CompositionLocalProvider(LocalProfileOpener provides { opened += it }) {
                ChatScreen(
                    state = loaded(listOf(line(1))),
                    fallbackTitle = "x",
                    onBack = {},
                    onRefresh = {},
                    presence = ChatPresence(listOf(Username("ann"), Username("bo")), listOf(1, 2)),
                )
            }
        }
        compose.onNodeWithTag("ChatHereNow").assertTextContains("2 here now").assertHeightIsAtLeast(48.dp)
        compose.onNode(hasContentDescription("2 people are here now. Show who.")).assertExists()
        compose.onNodeWithTag("ChatHereNow").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("@ann").assertIsDisplayed()
        compose.onNodeWithText("@bo").assertIsDisplayed()
        compose.onNodeWithText("@bo").performClick()
        compose.runOnIdle { kotlin.test.assertEquals(listOf(Username("bo")), opened) }
    }

    @Test
    fun `one person is named in the singular`() {
        compose.setContent {
            ChatScreen(
                state = loaded(listOf(line(1))),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                presence = ChatPresence(listOf(Username("ann")), emptyList()),
            )
        }
        compose.onNode(hasContentDescription("1 person is here now. Show who.")).assertExists()
    }

    private fun many(n: Int) = (1L..n).map { line(it) }

    /** How many sends have succeeded: the test raises it where the view model would. */
    private var sent by mutableStateOf(0)

    /** Shows the screen with lines the test can grow; the draft and send handler are real. */
    private fun showGrowing(initial: Int, onSend: () -> Unit = {}): (Int) -> Unit {
        var count by mutableStateOf(initial)
        compose.setContent {
            ChatScreen(
                state = loaded(many(count)),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                draft = "hi",
                onSend = onSend,
                sentCount = sent,
            )
        }
        compose.waitForIdle()
        return { count = it; compose.waitForIdle() }
    }

    /** Shows the screen with a message list the test can replace. */
    private fun showList(initial: List<ChatMessage>): (List<ChatMessage>) -> Unit {
        var shown by mutableStateOf(initial)
        compose.setContent {
            ChatScreen(state = loaded(shown), fallbackTitle = "x", onBack = {}, onRefresh = {})
        }
        compose.waitForIdle()
        return { shown = it; compose.waitForIdle() }
    }

    @Test
    fun `at the bottom a new line is followed and no chip shows`() {
        val grow = showGrowing(60)
        compose.onNodeWithText("Line number 60").assertIsDisplayed()
        grow(61)
        compose.onNodeWithText("Line number 61").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
    }

    @Test
    fun `scrolled up a new line does not move the list and a chip jumps to it`() {
        val grow = showGrowing(60)
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        grow(61)
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNode(hasContentDescription("Jump to new messages")).assertExists()
        compose.onNodeWithTag("ChatNewMessages").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Line number 61").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
    }

    @Test
    fun `reaching the end by hand clears the chip`() {
        val grow = showGrowing(60)
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        grow(61)
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(60)
        compose.waitForIdle()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
    }

    @Test
    fun `after a send that succeeded the list follows it even when scrolled up`() {
        var taps = 0
        val grow = showGrowing(60, onSend = { taps++ })
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithTag("ChatSendButton").performClick()
        // The view model counts the send when it went through, then the own line arrives.
        sent = 1
        grow(61)
        compose.onNodeWithText("Line number 61").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.runOnIdle { kotlin.test.assertEquals(1, taps) }
    }

    @Test
    fun `a send that failed does not make the next line of someone else jump the list`() {
        var taps = 0
        val grow = showGrowing(60, onSend = { taps++ })
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        // The tap happened but the send failed: the count did not change.
        compose.onNodeWithTag("ChatSendButton").performClick()
        grow(61)
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed()
        compose.runOnIdle { kotlin.test.assertEquals(1, taps) }
    }

    @Test
    fun `a burst of lines while at the bottom ends at the bottom with no chip`() {
        var count by mutableStateOf(60)
        compose.setContent {
            ChatScreen(state = loaded(many(count)), fallbackTitle = "x", onBack = {}, onRefresh = {})
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        // Each line arrives while the follow animation of the one before has not got far, so the
        // next run finds the list above the bottom although the user never scrolled.
        for (n in 61..63) {
            count = n
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Line number 63").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
    }

    @Test
    fun `a follow that the next line cancelled still counts as at the bottom`() {
        // 61 rows were shown, the follow to row 60 was cancelled when row 61 came, so the last
        // visible row is still 59: only the pending follow tells this from a user who scrolled up.
        assertTrue(wasAtBottom(shownRows = 62, lastVisible = 59, followPending = true))
        assertTrue(!wasAtBottom(shownRows = 62, lastVisible = 59, followPending = false))
        assertTrue(wasAtBottom(shownRows = 62, lastVisible = 61, followPending = false))
        assertTrue(wasAtBottom(shownRows = 0, lastVisible = 0, followPending = false))
    }

    @Test
    fun `a repeated join that only grows the run on screen raises no chip`() {
        val grow = showList(many(60) + joined(100))
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        grow(many(60) + joined(100) + joined(101))
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
    }

    @Test
    fun `a join by someone else is a new row and raises the chip`() {
        val grow = showList(many(60) + joined(100))
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        grow(many(60) + joined(100) + joined(101, "bo"))
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed()
    }

    @Test
    fun `the author name and the time share one line`() {
        compose.setContent {
            CompositionLocalProvider(LocalProfileOpener provides {}) {
                ChatScreen(state = loaded(listOf(line(1))), fallbackTitle = "x", onBack = {}, onRefresh = {})
            }
        }
        val name = glyphCenterY("@sam")
        val time = glyphCenterY("4:55 PM")
        // Within 3 dp: both texts are centred in the 48 dp row, whatever their sizes.
        val tolerance = with(compose.density) { 3.dp.toPx() }
        assertTrue(abs(name - time) <= tolerance, "name at $name px and time at $time px")
        // The name is on the left of the time, not above it.
        val nameBox = compose.onNodeWithText("@sam", useUnmergedTree = true).getBoundsInRoot()
        val timeBox = compose.onNodeWithText("4:55 PM", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(timeBox.left >= nameBox.right, "time starts at ${timeBox.left}, name ends at ${nameBox.right}")
    }

    @Test
    fun `a plain text author gets no extra height`() {
        compose.setContent {
            ChatScreen(state = loaded(listOf(line(1))), fallbackTitle = "x", onBack = {}, onRefresh = {})
        }
        // No profile opener: nothing to tap, so no 48 dp box around the name. The box would
        // push the body down, so the body starts less than 48 dp below the top of the line.
        val line = compose.onNodeWithTag("ChatLine-1", useUnmergedTree = true).getBoundsInRoot()
        val body = compose.onNodeWithText("Line number 1", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(body.top - line.top < 48.dp, "body starts ${body.top - line.top} below the line top")
    }

    /** The vertical middle (in px, root coordinates) of the first line of glyphs of a text. */
    private fun glyphCenterY(text: String): Float {
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
        val layout = results.single()
        val top = node.fetchSemanticsNode().boundsInRoot.top
        return top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
    }

    @Test
    fun `the send button and the author link are at least 48 dp`() {
        compose.setContent {
            CompositionLocalProvider(LocalProfileOpener provides {}) {
                ChatScreen(
                    state = loaded(listOf(line(1))),
                    fallbackTitle = "x",
                    onBack = {},
                    onRefresh = {},
                    draft = "hi",
                )
            }
        }
        compose.onNodeWithTag("ChatSendButton").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("@sam").assertHeightIsAtLeast(48.dp)
    }
}
