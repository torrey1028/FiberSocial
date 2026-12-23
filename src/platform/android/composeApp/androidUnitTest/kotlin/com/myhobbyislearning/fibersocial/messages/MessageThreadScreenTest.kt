package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val ME = "yarnie"

private fun user(name: String) = RavelryUser(username = Username(name))

private fun message(
    id: Long,
    from: String,
    to: String,
    body: String?,
    sentAt: Instant? = Instant.parse("2026-07-03T10:00:00Z"),
) = Message(
    id = id,
    subject = "Yarn talk",
    sender = user(from),
    recipient = user(to),
    sentAt = sentAt,
    readMessage = true,
    contentHtml = body?.let { "<p>$it</p>" },
)

/**
 * A three-message back-and-forth: they opened it, we answered, they answered back. Held in
 * the order `MessageThread` guarantees — OLDEST FIRST — since that is what the screen
 * renders and what the ordering test below asserts about.
 */
private fun conversation(
    messages: List<Message> = listOf(
        message(1, from = "friend", to = ME, body = "First message"),
        message(2, from = ME, to = "friend", body = "Second message"),
        message(3, from = "friend", to = ME, body = "Third message"),
    ),
) = MessageThread(
    rootId = 1,
    messages = messages,
    subject = "Yarn talk",
    counterpart = user("friend"),
    lastActivityAt = 1_780_000_000_000,
    hasUnread = false,
)

/** An open conversation for the signed-in [ME], as the view model hands it to the screen. */
private fun openState(
    thread: MessageThread,
    loadingBodies: Boolean = false,
    bodyError: String? = null,
    currentUsername: Username = Username(ME),
) = OpenThreadState(thread, loadingBodies, bodyError, currentUsername)

@RunWith(RobolectricTestRunner::class)
class MessageThreadScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun setScreen(
        state: OpenThreadState = openState(conversation()),
        onBack: () -> Unit = {},
        onReply: (() -> Unit)? = null,
        onToggleMute: (() -> Unit)? = null,
        onOpenProfile: ((Username) -> Unit)? = null,
        refreshing: Boolean = false,
        onRefresh: (() -> Unit)? = null,
        actions: MessageThreadActions? = null,
    ) = compose.setContent {
        CompositionLocalProvider(LocalProfileOpener provides onOpenProfile) {
            MessageThreadScreen(
                actions = actions,
                state = state,
                onBack = onBack,
                onReply = onReply,
                onToggleMute = onToggleMute,
                refreshing = refreshing,
                onRefresh = onRefresh,
            )
        }
    }

    @Test
    fun `the state's current username tells sent messages from received ones`() {
        setScreen()

        compose.onNodeWithTag("MessageSent-2").assertIsDisplayed()
        compose.onNodeWithTag("MessageReceived-1").assertIsDisplayed()
    }

    @Test
    fun `a blank current username in the state shows every message as received`() {
        setScreen(state = openState(conversation(), currentUsername = Username("")))

        compose.onNodeWithTag("MessageReceived-2").assertIsDisplayed()
        compose.onNodeWithTag("MessageSent-2").assertDoesNotExist()
    }

    @Test
    fun `tapping a sender name opens that profile`() {
        val opened = mutableListOf<Username>()
        setScreen(onOpenProfile = { opened += it })

        compose.onAllNodesWithText("@friend")[0].performClick()

        assertEquals(listOf(Username("friend")), opened)
    }

    @Test
    fun `tapping the blank attribution line beside a short name opens no profile`() {
        val opened = mutableListOf<Username>()
        setScreen(
            state = openState(
                conversation(
                    listOf(message(1, from = "bo", to = ME, body = "First message")),
                ).copy(counterpart = user("bo")),
            ),
            onOpenProfile = { opened += it },
        )
        val bubble = compose.onNodeWithTag("MessageReceived-1").getBoundsInRoot()
        val name = compose.onNodeWithText("@bo").getBoundsInRoot()
        val tapOffset = 60.dp

        // Preconditions: the drawn name is narrower than the tap offset, and the tap point
        // is still inside the bubble. With a weighted link the slot (and the link) would
        // reach that point and the tap would open the profile.
        assertTrue("name must be narrower than the tap offset", name.width < tapOffset)
        assertTrue("tap point must sit inside the bubble", name.left + tapOffset < bubble.right)
        compose.onNodeWithTag("MessageReceived-1").performTouchInput {
            click(
                Offset(
                    (name.left - bubble.left + tapOffset).toPx(),
                    (name.top - bubble.top).toPx() + (name.height / 2).toPx(),
                ),
            )
        }

        assertTrue(opened.isEmpty())
    }

    @Test
    fun `a missing sender falls back to the counterpart as the link`() {
        val opened = mutableListOf<Username>()
        val noSender = Message(
            id = 9, subject = "Notice", sender = null, recipient = user(ME),
            sentAt = Instant.parse("2026-07-03T10:00:00Z"), readMessage = true,
            contentHtml = "<p>Hello</p>",
        )
        setScreen(
            state = openState(conversation(listOf(noSender))),
            onOpenProfile = { opened += it },
        )

        compose.onNodeWithText("@friend").performClick()

        assertEquals(listOf(Username("friend")), opened)
    }

    @Test
    fun `your own You label is not a link`() {
        val opened = mutableListOf<Username>()
        setScreen(onOpenProfile = { opened += it })

        compose.onNodeWithText("You").performClick()

        assertTrue(opened.isEmpty())
    }

    @Test
    fun `an unnamed sender shows unknown as plain text`() {
        val opened = mutableListOf<Username>()
        val noSender = Message(
            id = 9, subject = "Notice", sender = null, recipient = user(ME),
            sentAt = Instant.parse("2026-07-03T10:00:00Z"), readMessage = true,
            contentHtml = "<p>System notice</p>",
        )
        setScreen(
            state = openState(conversation(listOf(noSender)).copy(counterpart = null)),
            onOpenProfile = { opened += it },
        )

        compose.onNodeWithText("(unknown user)").performClick()

        assertTrue(opened.isEmpty())
    }

    /**
     * OLDEST → NEWEST, asserted by where the bodies actually land on screen rather than by
     * the order they were passed in — a reversed `LazyColumn` would satisfy the latter.
     */
    @Test
    fun `messages render oldest first`() {
        setScreen()

        val first = compose.onNodeWithText("First message").getBoundsInRoot().top
        val second = compose.onNodeWithText("Second message").getBoundsInRoot().top
        val third = compose.onNodeWithText("Third message").getBoundsInRoot().top

        assertTrue("first should sit above second", first < second)
        assertTrue("second should sit above third", second < third)
    }

    /**
     * Issue #401: the Reply button floats above the list, so the list must reserve room for it.
     * With a thread long enough to scroll, the newest message — scrolled fully into view — must
     * end above the button instead of underneath it.
     */
    @Test
    fun `last message clears the reply button at the end of a long thread`() {
        val count = 30
        val messages = (1..count).map { n ->
            message(
                n.toLong(),
                from = if (n % 2 == 0) ME else "friend",
                to = if (n % 2 == 0) "friend" else ME,
                body = "Message number $n",
            )
        }
        setScreen(openState(conversation(messages)), onReply = {})

        compose.onNodeWithTag("MessageThreadList").performScrollToIndex(count - 1)
        compose.waitForIdle()

        val last = compose.onNodeWithTag("MessageSent-$count")
            .getBoundsInRoot()
        val fab = compose.onNodeWithTag("ReplyFab").getBoundsInRoot()
        assertTrue(
            "last message (bottom ${last.bottom}) overlaps the reply button (top ${fab.top})",
            last.bottom <= fab.top,
        )
    }

    /**
     * Sent and received must be TELLABLE APART. Colour is the least of the four signals the
     * screen uses and the one a test can least honestly assert, so this checks the two that
     * carry to a screen reader and a greyscale display: which side the bubble is on (its
     * tag) and how it is attributed ("You" versus the sender's name).
     */
    @Test
    fun `sent and received messages are rendered differently`() {
        setScreen()

        compose.onNodeWithTag("MessageReceived-1").assertIsDisplayed()
        compose.onNodeWithTag("MessageSent-2").assertIsDisplayed()
        compose.onNodeWithTag("MessageReceived-3").assertIsDisplayed()
        // The user's own message is attributed to them, not to their username.
        compose.onNodeWithText("You").assertIsDisplayed()
    }

    /** Bodies go through the shared PostBody renderer — no HTML may reach the screen. */
    @Test
    fun `bodies render as text rather than as markup`() {
        setScreen(
            openState(
                conversation(
                    listOf(message(1, from = "friend", to = ME, body = "<b>bold</b> words")),
                ),
            ),
        )

        compose.onNodeWithText("bold words").assertIsDisplayed()
    }

    @Test
    fun `the top bar back arrow invokes the back callback`() {
        var backs = 0
        setScreen(onBack = { backs++ })

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(1, backs)
    }

    @Test
    fun `the subject is the screen title`() {
        setScreen()

        compose.onNodeWithText("Yarn talk").assertIsDisplayed()
    }

    /** The mute affordance is present — disabled — while issue #377 is unbuilt. */
    @Test
    fun `the overflow menu offers the mute placeholder`() {
        setScreen(onToggleMute = null)

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onNodeWithText("Mute notifications").assertIsDisplayed()
        compose.onNodeWithText("Mute notifications").assertIsNotEnabled()
    }

    /**
     * The other half of the placeholder contract: handing #377's behaviour in is all that
     * is left to do here. If this ever stops passing the hook has rotted.
     */
    @Test
    fun `supplying a mute handler makes the menu item live`() {
        var mutes = 0
        setScreen(onToggleMute = { mutes++ })

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Mute notifications").performClick()

        assertEquals(1, mutes)
    }

    private fun actions(
        saved: Boolean = false,
        canMarkUnread: Boolean = true,
        canToggleSaved: Boolean = true,
        log: MutableList<String> = mutableListOf(),
        report: MessageReportTarget? = null,
    ) = MessageThreadActions(
        saved = saved,
        onToggleSaved = { log += "toggle" },
        canMarkUnread = canMarkUnread,
        onMarkUnread = { log += "unread" },
        onDelete = { log += "delete" },
        canToggleSaved = canToggleSaved,
        report = report,
    )

    private fun reportTarget() = MessageReportTarget(
        message = message(3, from = "friend", to = ME, body = "Third message"),
        sender = Username("friend"),
        onBlockSender = {},
    )

    @Test
    fun `the overflow menu offers Report for a conversation with a received message`() {
        setScreen(actions = actions(report = reportTarget()))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag("ThreadActionReport").performClick()

        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()
        // The menu closed: it is not open behind the dialog.
        compose.onAllNodesWithTag("ThreadActionReport").assertCountEquals(0)
    }

    @Test
    fun `Report is hidden for a conversation with only sent messages`() {
        setScreen(actions = actions(report = null))

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithTag("ThreadActionReport").assertCountEquals(0)
        compose.onNodeWithText("Delete conversation…").assertExists()
    }

    @Test
    fun `cancelling the report dialog closes it`() {
        setScreen(actions = actions(report = reportTarget()))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag("ThreadActionReport").performClick()
        compose.onNodeWithText("Cancel").performClick()

        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
    }

    @Test
    fun `the report dialog stays open across a recreation`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MessageThreadScreen(
                state = openState(conversation()),
                onBack = {},
                actions = actions(report = reportTarget()),
            )
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag("ThreadActionReport").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()
    }

    @Test
    fun `the report dialog closes for good when the report target goes away`() {
        val current = mutableStateOf<MessageThreadActions?>(actions(report = reportTarget()))
        compose.setContent {
            MessageThreadScreen(
                state = openState(conversation()),
                onBack = {},
                actions = current.value,
            )
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag("ThreadActionReport").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        compose.runOnIdle { current.value = actions(report = null) }
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
        compose.runOnIdle { current.value = actions(report = reportTarget()) }

        // Not opened again by itself: only the menu item opens it.
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
    }

    @Test
    fun `a restored report dialog waits for a report target while the username is unknown`() {
        // Plain vars: read when a composition runs, so only the recreation sees them change.
        var targetLoaded = true
        var username = Username(ME)
        val recompose = mutableStateOf(0)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            recompose.value
            MessageThreadScreen(
                state = openState(conversation(), currentUsername = username),
                onBack = {},
                actions = actions(report = if (targetLoaded) reportTarget() else null),
            )
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag("ThreadActionReport").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        targetLoaded = false
        username = Username("")
        restoration.emulateSavedInstanceStateRestore()
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)

        targetLoaded = true
        compose.runOnIdle { recompose.value += 1 }
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        // Once the dialog has been seen, a target that goes away closes it for good.
        targetLoaded = false
        compose.runOnIdle { recompose.value += 1 }
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
    }

    @Test
    fun `a restored report dialog closes for good when the load settles without a target`() {
        var targetLoaded = true
        var username = Username(ME)
        val recompose = mutableStateOf(0)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            recompose.value
            MessageThreadScreen(
                state = openState(conversation(), currentUsername = username),
                onBack = {},
                actions = actions(report = if (targetLoaded) reportTarget() else null),
            )
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithTag("ThreadActionReport").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        // The recreation meets a thread with no username yet and no target: it waits.
        targetLoaded = false
        username = Username("")
        restoration.emulateSavedInstanceStateRestore()
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)

        // The username arrives and there is still no target: the load has settled.
        username = Username(ME)
        compose.runOnIdle { recompose.value += 1 }
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)

        // A target that appears later must not open the dialog by itself.
        targetLoaded = true
        compose.runOnIdle { recompose.value += 1 }
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
    }

    @Test
    fun `Save is hidden for a conversation with nothing to file`() {
        setScreen(actions = actions(canToggleSaved = false))

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithText("Save").assertCountEquals(0)
        compose.onNodeWithText("Delete conversation…").assertExists()
    }

    @Test
    fun `the overflow menu offers Save and runs it`() {
        val log = mutableListOf<String>()
        setScreen(actions = actions(log = log))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Save").performClick()

        assertEquals(listOf("toggle"), log)
    }

    @Test
    fun `a saved conversation offers Move to inbox in place of Save`() {
        setScreen(actions = actions(saved = true))

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onNodeWithText("Move to inbox").assertIsDisplayed()
        compose.onAllNodesWithText("Save").assertCountEquals(0)
    }

    @Test
    fun `Mark unread is hidden when it does not apply`() {
        setScreen(actions = actions(canMarkUnread = false))

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onNodeWithText("Save").assertIsDisplayed()
        compose.onAllNodesWithText("Mark unread").assertCountEquals(0)
    }

    @Test
    fun `the overflow menu offers Mark unread and runs it`() {
        val log = mutableListOf<String>()
        setScreen(actions = actions(log = log))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Mark unread").performClick()

        assertEquals(listOf("unread"), log)
    }

    /** Ravelry has no undelete: nothing is deleted until the dialog is confirmed. */
    @Test
    fun `delete asks first and deletes only after Delete is confirmed`() {
        val log = mutableListOf<String>()
        setScreen(actions = actions(log = log))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete conversation…").performClick()
        compose.onNodeWithTag("DeleteConversationDialog").assertIsDisplayed()
        // The menu closed: it is not open behind the dialog.
        compose.onAllNodesWithTag("ThreadActionDelete").assertCountEquals(0)
        assertEquals(emptyList<String>(), log)

        compose.onNodeWithTag("ConfirmDeleteConversation").performClick()

        assertEquals(listOf("delete"), log)
    }

    @Test
    fun `cancelling the delete dialog deletes nothing`() {
        val log = mutableListOf<String>()
        setScreen(actions = actions(log = log))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Delete conversation…").performClick()
        compose.onNodeWithText("Cancel").performClick()

        assertEquals(emptyList<String>(), log)
        compose.onAllNodesWithTag("DeleteConversationDialog").assertCountEquals(0)
    }

    @Test
    fun `without actions the menu shows only the mute placeholder`() {
        setScreen(actions = null)

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithText("Save").assertCountEquals(0)
        compose.onAllNodesWithText("Delete conversation…").assertCountEquals(0)
    }

    /** A missing body is routine — it says so rather than rendering an empty bubble. */
    @Test
    fun `a message with no body shows a placeholder`() {
        setScreen(
            openState(
                conversation(listOf(message(1, from = "friend", to = ME, body = null))),
            ),
        )

        compose.onNodeWithText("(no message body)").assertIsDisplayed()
    }

    @Test
    fun `a failed body backfill is reported above the thread`() {
        setScreen(openState(conversation(), bodyError = "boom"))

        compose.onNodeWithTag("MessageBodiesError").assertIsDisplayed()
        // The conversation is still there — a failed backfill is not a dead screen.
        compose.onNodeWithText("First message").assertIsDisplayed()
    }

    /** The reply entry point (issue #374) — the only way into the composer from a thread. */
    @Test
    fun `the reply button opens the composer`() {
        var replies = 0
        setScreen(onReply = { replies++ })

        compose.onNodeWithTag("ReplyFab").assertIsDisplayed()
        compose.onNodeWithTag("ReplyFab").performClick()

        assertEquals(1, replies)
    }

    /** A caller with no composer wired up gets no dead control. */
    @Test
    fun `no reply button without a reply handler`() {
        setScreen()

        compose.onNodeWithTag("ReplyFab").assertDoesNotExist()
    }

    private fun longConversation(count: Int, upTo: Int = count) = conversation(
        (1..upTo).map { n ->
            message(
                n.toLong(),
                from = if (n % 2 == 0) ME else "friend",
                to = if (n % 2 == 0) "friend" else ME,
                body = "Message number $n",
            )
        },
    )

    /** Owner decision 2026-12-15: a conversation opens at its newest message. */
    @Test
    fun `a long conversation opens at the newest message`() {
        setScreen(openState(longConversation(30)))
        compose.waitForIdle()

        compose.onNodeWithTag("MessageReceived-29").assertIsDisplayed()
        compose.onNodeWithTag("MessageSent-30").assertIsDisplayed()
        compose.onNodeWithTag("MessageReceived-1").assertDoesNotExist()
    }

    @Test
    fun `a newer message keeps the list at the end for a reader at the newest`() {
        val state = mutableStateOf(openState(longConversation(30)))
        compose.setContent { MessageThreadScreen(state = state.value, onBack = {}) }
        compose.waitForIdle()

        state.value = openState(longConversation(30, upTo = 31))
        compose.waitForIdle()

        compose.onNodeWithTag("MessageReceived-31").assertIsDisplayed()
    }

    @Test
    fun `a newer message does not move a reader who scrolled up`() {
        val state = mutableStateOf(openState(longConversation(30)))
        compose.setContent { MessageThreadScreen(state = state.value, onBack = {}) }
        compose.waitForIdle()
        compose.onNodeWithTag("MessageThreadList").performScrollToIndex(2)
        compose.waitForIdle()
        compose.onNodeWithTag("MessageReceived-3").assertIsDisplayed()

        state.value = openState(longConversation(30, upTo = 31))
        compose.waitForIdle()

        compose.onNodeWithTag("MessageReceived-3").assertIsDisplayed()
        compose.onNodeWithTag("MessageReceived-31").assertDoesNotExist()
    }

    @Test
    fun `pulling down in a conversation asks for a refresh`() {
        var refreshes = 0
        setScreen(onRefresh = { refreshes++ })
        compose.waitForIdle()

        compose.onNodeWithTag("MessageThreadList").performScrollToIndex(0)
        compose.onNodeWithTag("MessageThreadList").performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(1, refreshes)
    }

    @Test
    fun `the messages stay on screen while refreshing`() {
        setScreen(refreshing = true, onRefresh = {})

        compose.onNodeWithText("Third message").assertIsDisplayed()
    }

    /** Round 1, B1: opening at the newest must not leave it under the Reply button. */
    @Test
    fun `a long conversation opens with the newest message above the reply button`() {
        setScreen(openState(longConversation(30)), onReply = {})
        compose.waitForIdle()

        val last = compose.onNodeWithTag("MessageSent-30").getBoundsInRoot()
        val fab = compose.onNodeWithTag("ReplyFab").getBoundsInRoot()
        assertTrue(
            "newest message (bottom ${last.bottom}) overlaps the reply button (top ${fab.top})",
            last.bottom <= fab.top,
        )
    }

    @Test
    fun `the list gives the room back when the reply button goes away`() {
        val replyAvailable = mutableStateOf(true)
        compose.setContent {
            MessageThreadScreen(
                state = openState(longConversation(30)),
                onBack = {},
                onReply = if (replyAvailable.value) ({}) else null,
            )
        }
        compose.waitForIdle()

        replyAvailable.value = false
        compose.waitForIdle()

        val list = compose.onNodeWithTag("MessageThreadList").getBoundsInRoot()
        val last = compose.onNodeWithTag("MessageSent-30").getBoundsInRoot()
        assertTrue(
            "a gap of ${list.bottom - last.bottom} stays under the newest message with no reply button",
            list.bottom - last.bottom < 24.dp,
        )
    }

    @Test
    fun `a thread that opens without a reply handler leaves no gap under the newest message`() {
        setScreen(openState(longConversation(30)))
        compose.waitForIdle()

        val list = compose.onNodeWithTag("MessageThreadList").getBoundsInRoot()
        val last = compose.onNodeWithTag("MessageSent-30").getBoundsInRoot()
        assertTrue(
            "a gap of ${list.bottom - last.bottom} sits under the newest message with no reply button",
            list.bottom - last.bottom < 24.dp,
        )
    }

    /** Round 1, item 5: recreation (rotation) must not throw a reader who scrolled up to the end. */
    @Test
    fun `recreating the screen keeps a reader who scrolled up where they were`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MessageThreadScreen(
                state = openState(longConversation(30)),
                onBack = {},
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("MessageThreadList").performScrollToIndex(2)
        compose.waitForIdle()
        compose.onNodeWithTag("MessageReceived-3").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNodeWithTag("MessageReceived-3").assertIsDisplayed()
        compose.onNodeWithTag("MessageSent-30").assertDoesNotExist()
    }
}
