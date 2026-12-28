package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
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
            )
        }
        compose.waitForIdle()
        return { count = it; compose.waitForIdle() }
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
    fun `after the user sends a line the list follows it even when scrolled up`() {
        var sent = 0
        val grow = showGrowing(60, onSend = { sent++ })
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithTag("ChatSendButton").performClick()
        grow(61)
        compose.onNodeWithText("Line number 61").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.runOnIdle { kotlin.test.assertEquals(1, sent) }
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
