package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the chat screen shows for a block list: lines, notices, here now, the chip, live changes. */
@RunWith(RobolectricTestRunner::class)
class ChatBlockedScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun line(id: Long, who: String = "sam", text: String = "Line number $id") = ChatMessage(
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

    private fun loaded(messages: List<ChatMessage>) =
        ChatState.Loaded(ChatHistory(chatId = 1, title = "Knit Chat", messages = messages))

    private val bo = setOf(Username("bo"))

    @Test
    fun `a blocked user's lines and notices are not shown`() {
        compose.setContent {
            ChatScreen(
                state = loaded(listOf(line(1), line(2, "bo", "From the blocked one"), joined(3, "bo"), joined(4, "sam"))),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = bo,
            )
        }
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        compose.onAllNodesWithText("From the blocked one").assertCountEquals(0)
        compose.onAllNodesWithText("bo has joined the chat").assertCountEquals(0)
        compose.onAllNodesWithTag("ChatPresenceLine").assertCountEquals(1)
    }

    @Test
    fun `here now shows the count and names without the blocked user`() {
        compose.setContent {
            CompositionLocalProvider(LocalProfileOpener provides {}) {
                ChatScreen(
                    state = loaded(listOf(line(1))),
                    fallbackTitle = "x",
                    onBack = {},
                    onRefresh = {},
                    presence = ChatPresence(listOf(Username("sam"), Username("bo"), Username("kit")), listOf(1, 2, 3)),
                    blockedUsernames = bo,
                )
            }
        }
        compose.onNodeWithTag("ChatHereNow").assertTextContains("2 here now")
        // The sheet lists the same shown names (see the filter test): its list comes from them.
    }

    @Test
    fun `here now is hidden when only blocked users are here`() {
        compose.setContent {
            ChatScreen(
                state = loaded(listOf(line(1))),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                presence = ChatPresence(listOf(Username("bo")), listOf(1)),
                blockedUsernames = bo,
            )
        }
        compose.onAllNodesWithTag("ChatHereNow").assertCountEquals(0)
    }

    @Test
    fun `a new line of a blocked user raises no chip and does not move the list`() {
        var shown by mutableStateOf((1L..60L).map { line(it) })
        compose.setContent {
            ChatScreen(state = loaded(shown), fallbackTitle = "x", onBack = {}, onRefresh = {}, blockedUsernames = bo)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        shown = shown + line(61, "bo")
        compose.waitForIdle()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        // The same position with a line of someone else does raise it.
        shown = shown + line(62)
        compose.waitForIdle()
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed()
    }

    @Test
    fun `blocking and unblocking while the room is open changes it at once`() {
        var blocked by mutableStateOf(emptySet<Username>())
        compose.setContent {
            ChatScreen(
                state = loaded(listOf(line(1), line(2, "bo", "From the blocked one"))),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.onNodeWithText("From the blocked one").assertIsDisplayed()
        blocked = bo
        compose.waitForIdle()
        compose.onAllNodesWithText("From the blocked one").assertCountEquals(0)
        blocked = emptySet()
        compose.waitForIdle()
        compose.onNodeWithText("From the blocked one").assertIsDisplayed()
    }

    /** Sixty lines; every fifth one, the newest included, is by "bo". */
    private fun mixedLines() = (1L..60L).map { line(it, if (it % 5 == 0L) "bo" else "sam") }

    @Test
    fun `blocking while scrolled up raises no chip and keeps the place`() {
        var blocked by mutableStateOf(emptySet<Username>())
        compose.setContent {
            ChatScreen(
                state = loaded(mixedLines()),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        blocked = bo
        compose.waitForIdle()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
    }

    @Test
    fun `blocking at the bottom raises no chip and stays at the newest line`() {
        var blocked by mutableStateOf(emptySet<Username>())
        compose.setContent {
            ChatScreen(
                state = loaded(mixedLines()),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("Line number 60").assertIsDisplayed()
        blocked = bo
        compose.waitForIdle()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        // The newest line of "bo" is gone: the one before it is now the last.
        compose.onNodeWithText("Line number 59").assertIsDisplayed()
    }

    @Test
    fun `unblocking while scrolled up raises no chip`() {
        var blocked by mutableStateOf(bo)
        compose.setContent {
            ChatScreen(
                state = loaded(mixedLines()),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        blocked = emptySet()
        compose.waitForIdle()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
    }

    @Test
    fun `a real new line after a block still raises the chip when scrolled up`() {
        var shown by mutableStateOf(mixedLines())
        var blocked by mutableStateOf(emptySet<Username>())
        compose.setContent {
            ChatScreen(
                state = loaded(shown),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        blocked = bo
        compose.waitForIdle()
        shown = shown + line(61)
        compose.waitForIdle()
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed()
    }

    @Test
    fun `a scroll up before the follow settles is kept when a block comes later`() {
        var shown by mutableStateOf(mixedLines())
        var blocked by mutableStateOf(emptySet<Username>())
        compose.setContent {
            ChatScreen(
                state = loaded(shown),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        // At the bottom a line arrives and the user scrolls up before the layout is idle.
        compose.mainClock.autoAdvance = false
        shown = shown + line(61)
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
        blocked = bo
        compose.waitForIdle()
        compose.onNodeWithText("Line number 1").assertIsDisplayed()
    }

    @Test
    fun `a room where every line is blocked shows the empty text`() {
        compose.setContent {
            ChatScreen(
                state = loaded(listOf(line(1, "bo"), joined(2, "bo"), line(3, "bo"))),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = bo,
            )
        }
        compose.onNodeWithText("No messages in this chat yet.").assertIsDisplayed()
        compose.onAllNodesWithTag("ChatLog").assertCountEquals(0)
    }

    @Test
    fun `a block and a new line in one run raise the chip while scrolled up`() {
        var blocked by mutableStateOf(emptySet<Username>())
        var shown by mutableStateOf(mixedLines())
        compose.setContent {
            ChatScreen(
                state = loaded(shown),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatLog").performScrollToIndex(0)
        compose.waitForIdle()
        Snapshot.withMutableSnapshot {
            blocked = bo
            shown = shown + line(61)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatNewMessages").assertIsDisplayed()
    }

    @Test
    fun `a block and a new line in one run follow to the new line at the bottom`() {
        var blocked by mutableStateOf(emptySet<Username>())
        var shown by mutableStateOf(mixedLines())
        compose.setContent {
            ChatScreen(
                state = loaded(shown),
                fallbackTitle = "x",
                onBack = {},
                onRefresh = {},
                blockedUsernames = blocked,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("Line number 60").assertIsDisplayed()
        Snapshot.withMutableSnapshot {
            blocked = bo
            shown = shown + line(61)
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
        compose.onNodeWithText("Line number 61").assertIsDisplayed()
    }
}
