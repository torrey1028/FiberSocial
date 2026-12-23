package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.relativeTimeSince
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private fun user(name: String) = RavelryUser(username = Username(name))

private fun message(
    id: Long,
    subject: String = "Yarn talk",
    sender: RavelryUser? = user("friend"),
    recipient: RavelryUser? = user("yarnie"),
    sentAt: Instant? = Instant.parse("2026-07-03T10:00:00Z"),
    contentHtml: String? = "<p>Do you have any merino left?</p>",
) = Message(
    id = id,
    subject = subject,
    sender = sender,
    recipient = recipient,
    sentAt = sentAt,
    readMessage = true,
    contentHtml = contentHtml,
)

private fun thread(
    rootId: Long = 1,
    subject: String = "Yarn talk",
    counterpart: RavelryUser? = user("friend"),
    lastActivityAt: Long? = 1_780_000_000_000,
    hasUnread: Boolean = false,
    messages: List<Message> = listOf(message(rootId, subject)),
) = MessageThread(
    rootId = rootId,
    messages = messages,
    subject = subject,
    counterpart = counterpart,
    lastActivityAt = lastActivityAt,
    hasUnread = hasUnread,
)

@RunWith(RobolectricTestRunner::class)
class MessagesScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun setScreen(
        state: MessagesState,
        onRetry: () -> Unit = {},
        onLoadMore: () -> Unit = {},
        onThreadClick: (MessageThread) -> Unit = {},
        onOpenProfile: ((Username) -> Unit)? = null,
        onViewChange: ((MessageListView) -> Unit)? = null,
        actionsFor: ((MessageThread) -> MessageThreadActions)? = null,
    ) = compose.setContent {
        CompositionLocalProvider(LocalProfileOpener provides onOpenProfile) {
            MessagesScreen(
                onViewChange = onViewChange,
                actionsFor = actionsFor,
                state = state,
                onRefresh = {},
                onRetry = onRetry,
                onLoadMore = onLoadMore,
                onThreadClick = onThreadClick,
            )
        }
    }

    @Test
    fun `the Inbox and Saved chips switch the view`() {
        val views = mutableListOf<MessageListView>()
        setScreen(MessagesState.Loaded(threads = listOf(thread())), onViewChange = { views += it })

        compose.onNodeWithTag("MessagesChipSaved").performClick()
        compose.onNodeWithTag("MessagesChipInbox").performClick()

        assertEquals(listOf(MessageListView.SAVED, MessageListView.INBOX), views)
    }

    @Test
    fun `no chips show without a view handler`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread())))

        compose.onAllNodesWithTag("MessagesChipSaved").assertCountEquals(0)
    }

    @Test
    fun `an empty Saved view says there are no saved messages`() {
        setScreen(
            MessagesState.Loaded(threads = emptyList(), view = MessageListView.SAVED),
            onViewChange = {},
        )

        compose.onNodeWithText("No saved messages").assertIsDisplayed()
    }

    @Test
    fun `a long press on a row offers the actions for that conversation`() {
        val log = mutableListOf<String>()
        val opened = mutableListOf<MessageThread>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            onThreadClick = { opened += it },
            actionsFor = { t ->
                MessageThreadActions(
                    saved = false,
                    onToggleSaved = { log += "save ${t.rootId}" },
                    canMarkUnread = true,
                    onMarkUnread = { log += "unread ${t.rootId}" },
                    onDelete = { log += "delete ${t.rootId}" },
                )
            },
        )

        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithText("Save").performClick()

        assertEquals(listOf("save 1"), log)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `delete from a row closes the menu and deletes after the dialog is confirmed`() {
        val log = mutableListOf<String>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            actionsFor = { t ->
                MessageThreadActions(
                    saved = false,
                    onToggleSaved = {},
                    canMarkUnread = true,
                    onMarkUnread = {},
                    onDelete = { log += "delete ${t.rootId}" },
                )
            },
        )

        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithTag("ThreadActionDelete").performClick()

        compose.onNodeWithTag("DeleteConversationDialog").assertIsDisplayed()
        compose.onAllNodesWithTag("ThreadActionDelete").assertCountEquals(0)
        assertTrue(log.isEmpty())
        compose.onNodeWithTag("ConfirmDeleteConversation").performClick()
        assertEquals(listOf("delete 1"), log)
        compose.onAllNodesWithTag("DeleteConversationDialog").assertCountEquals(0)
    }

    private fun reportActions(report: MessageReportTarget?) = MessageThreadActions(
        saved = false,
        onToggleSaved = {},
        canMarkUnread = true,
        onMarkUnread = {},
        onDelete = {},
        report = report,
    )

    @Test
    fun `a long press offers Report and opens the report dialog`() {
        val target = MessageReportTarget(message(1), Username("friend"), onBlockSender = {})
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            actionsFor = { reportActions(target) },
        )

        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithText("Report message…").performClick()

        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()
        compose.onAllNodesWithTag("ThreadActionReport").assertCountEquals(0)
    }

    @Test
    fun `the report dialog from a long press stays open across a recreation`() {
        val target = MessageReportTarget(message(1), Username("friend"), onBlockSender = {})
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MessagesScreen(
                actionsFor = { reportActions(target) },
                state = MessagesState.Loaded(threads = listOf(thread())),
                onRefresh = {},
                onRetry = {},
                onLoadMore = {},
                onThreadClick = {},
            )
        }
        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithText("Report message…").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()
    }

    @Test
    fun `the report dialog from a long press closes for good when the target goes away`() {
        val target = MessageReportTarget(message(1), Username("friend"), onBlockSender = {})
        val current = mutableStateOf<MessageReportTarget?>(target)
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            actionsFor = { reportActions(current.value) },
        )
        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithText("Report message…").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        compose.runOnIdle { current.value = null }
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
        compose.runOnIdle { current.value = target }

        // Not opened again by itself: only the menu item opens it.
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
    }

    @Test
    fun `a restored report dialog from a long press closes for good when the list has no target`() {
        val target = MessageReportTarget(message(1), Username("friend"), onBlockSender = {})
        // Plain var: read when a composition runs, so only the recreation sees it change.
        var targetLoaded = true
        val recompose = mutableStateOf(0)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            recompose.value
            MessagesScreen(
                actionsFor = { reportActions(if (targetLoaded) target else null) },
                state = MessagesState.Loaded(threads = listOf(thread())),
                onRefresh = {},
                onRetry = {},
                onLoadMore = {},
                onThreadClick = {},
            )
        }
        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithText("Report message…").performClick()
        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()

        targetLoaded = false
        restoration.emulateSavedInstanceStateRestore()
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)

        // A target that appears later must not open the dialog by itself.
        targetLoaded = true
        compose.runOnIdle { recompose.value += 1 }
        compose.onAllNodesWithTag("ReportMessageDialog").assertCountEquals(0)
    }

    @Test
    fun `a closed row does not read its report target`() {
        val target = MessageReportTarget(message(1), Username("friend"), onBlockSender = {})
        var reads = 0
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            actionsFor = { reads++; reportActions(target) },
        )
        // A closed row neither lists its menu items nor reads the target.
        assertEquals(0, compose.runOnIdle { reads })

        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }
        compose.onNodeWithText("Report message…").performClick()

        compose.onNodeWithTag("ReportMessageDialog").assertIsDisplayed()
        assertTrue(compose.runOnIdle { reads } > 0)
    }

    @Test
    fun `a long press offers no Report for a conversation with only sent messages`() {
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            actionsFor = { reportActions(null) },
        )

        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }

        compose.onNodeWithTag("ThreadActionDelete").assertIsDisplayed()
        compose.onAllNodesWithTag("ThreadActionReport").assertCountEquals(0)
    }

    @Test
    fun `a long press without actions opens no menu`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread())))

        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput { longClick() }

        compose.onAllNodesWithText("Save").assertCountEquals(0)
    }

    @Test
    fun `tapping the counterpart name opens their profile and not the thread`() {
        val opened = mutableListOf<Username>()
        val clicked = mutableListOf<MessageThread>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            onThreadClick = { clicked += it },
            onOpenProfile = { opened += it },
        )

        compose.onNodeWithText("@friend").performClick()

        assertEquals(listOf(Username("friend")), opened)
        assertTrue(clicked.isEmpty())
    }

    @Test
    fun `tapping elsewhere on the row still opens the thread`() {
        val opened = mutableListOf<Username>()
        val clicked = mutableListOf<MessageThread>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            onThreadClick = { clicked += it },
            onOpenProfile = { opened += it },
        )

        compose.onNodeWithTag("MessageThreadRow-1")
            .performTouchInput { click(bottomRight - Offset(8f, 8f)) }

        assertEquals(1, clicked.size)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `tapping the blank first line beside a short name opens the thread`() {
        val opened = mutableListOf<Username>()
        val clicked = mutableListOf<MessageThread>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread(counterpart = user("bo")))),
            onThreadClick = { clicked += it },
            onOpenProfile = { opened += it },
        )
        val row = compose.onNodeWithTag("MessageThreadRow-1").getBoundsInRoot()
        val name = compose.onNodeWithText("@bo").getBoundsInRoot()
        val time = compose.onNodeWithText(relativeTimeSince(1_780_000_000_000), useUnmergedTree = true).getBoundsInRoot()
        val tapOffset = 60.dp

        // Preconditions: the drawn name is narrower than the tap offset, and the tap point
        // lies inside the slot the name used to fill (between the name and the timestamp).
        // With a weighted link that slot was all link, so the tap would open the profile.
        assertTrue("name must be narrower than the tap offset", name.width < tapOffset)
        assertTrue("tap point must sit before the timestamp", name.left + tapOffset < time.left)
        compose.onNodeWithTag("MessageThreadRow-1").performTouchInput {
            click(
                Offset(
                    (name.left - row.left + tapOffset).toPx(),
                    (name.top - row.top).toPx() + (name.height / 2).toPx(),
                ),
            )
        }

        assertEquals(1, clicked.size)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `the name link is a button with an action label and the row names its counterpart`() {
        setScreen(
            MessagesState.Loaded(threads = listOf(thread())),
            onOpenProfile = {},
        )

        compose.onNodeWithText("@friend")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        // TalkBack reads the description in place of the row's text, so it must carry the
        // subject, the preview and the time too.
        val description = compose.onNodeWithTag("MessageThreadRow-1")
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString(", ")
        assertTrue(description, description.startsWith("Conversation with friend"))
        assertTrue(description, "Yarn talk" in description)
        assertTrue(description, "Do you have any merino left?" in description)
        assertTrue(description, relativeTimeSince(1_780_000_000_000) in description)
    }

    @Test
    fun `an unknown counterpart is plain text that opens the thread`() {
        val opened = mutableListOf<Username>()
        val clicked = mutableListOf<MessageThread>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread(counterpart = null))),
            onThreadClick = { clicked += it },
            onOpenProfile = { opened += it },
        )

        compose.onNodeWithText("(unknown user)").performClick()

        assertTrue(opened.isEmpty())
        assertEquals(1, clicked.size)
    }

    @Test
    fun `a row renders the counterpart subject and preview`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread())))

        compose.onNodeWithTag("MessagesList").assertIsDisplayed()
        compose.onNodeWithText("@friend").assertIsDisplayed()
        compose.onNodeWithText("Yarn talk").assertIsDisplayed()
        // Preview text comes from content_html flattened through the shared preview
        // machinery — the tags must not reach the screen.
        compose.onNodeWithText("Do you have any merino left?").assertIsDisplayed()
    }

    @Test
    fun `the empty state shows the no-messages copy`() {
        setScreen(MessagesState.Loaded(threads = emptyList()))

        compose.onNodeWithTag("MessagesEmpty").assertIsDisplayed()
        compose.onNodeWithText("No messages yet").assertIsDisplayed()
    }

    @Test
    fun `tapping a row invokes the open callback with that thread`() {
        val opened = mutableListOf<Long>()
        setScreen(
            MessagesState.Loaded(threads = listOf(thread(rootId = 1), thread(rootId = 2))),
            onThreadClick = { opened += it.rootId },
        )

        compose.onNodeWithTag("MessageThreadRow-2").performClick()

        assertEquals(listOf(2L), opened)
    }

    @Test
    fun `an unread thread says unread once in the row description and not on the dot`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread(hasUnread = true))))

        val row = compose.onNodeWithTag("MessageThreadRow-1").fetchSemanticsNode().config
        val description = row.getOrNull(SemanticsProperties.ContentDescription).toString()
        assertTrue(description, description.contains("Unread messages"))
        // The dot is decorative here: TalkBack would read it a second time otherwise.
        compose.onAllNodesWithContentDescription("Unread messages", useUnmergedTree = true)
            .assertCountEquals(0)
    }

    @Test
    fun `an unread thread with no counterpart announces unread on the dot`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread(counterpart = null, hasUnread = true))))

        compose.onNodeWithContentDescription("Unread messages").assertIsDisplayed()
    }

    @Test
    fun `a read thread shows no unread dot`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread(hasUnread = false))))

        assertEquals(
            0,
            compose.onAllNodesWithContentDescription("Unread messages").fetchSemanticsNodes().size,
        )
    }

    /**
     * A null counterpart is a real state (system notices, deleted accounts) and
     * `RavelryUser` carries nothing to synthesize a name from — the row must name the
     * unknown rather than render a blank where the name goes.
     */
    @Test
    fun `a thread with no counterpart renders the unknown fallback`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread(counterpart = null))))

        compose.onNodeWithText("(unknown user)").assertIsDisplayed()
    }

    /**
     * lastActivityAt is nullable and null means "no parseable timestamp anywhere in the
     * thread". Formatting that as epoch millis would print a 1970-relative age.
     */
    @Test
    fun `a thread with unknown activity renders a placeholder instead of a 1970 age`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread(lastActivityAt = null))))

        compose.onNodeWithText("—").assertIsDisplayed()
    }

    @Test
    fun `a thread with a blank subject renders a subject placeholder`() {
        setScreen(MessagesState.Loaded(threads = listOf(thread(subject = ""))))

        compose.onNodeWithText("(no subject)").assertIsDisplayed()
    }

    @Test
    fun `a message with no body renders the row without a preview line`() {
        val bodyless = thread(messages = listOf(message(1, contentHtml = null)))
        setScreen(MessagesState.Loaded(threads = listOf(bodyless)))

        // The row still identifies itself; only the preview line is absent.
        compose.onNodeWithText("@friend").assertIsDisplayed()
        compose.onNodeWithText("Yarn talk").assertIsDisplayed()
    }

    @Test
    fun `the loading state shows a spinner`() {
        setScreen(MessagesState.Loading)

        compose.onNodeWithTag("MessagesLoading").assertIsDisplayed()
    }

    @Test
    fun `a missing message-read scope shows the sign-in copy instead of the connection copy`() {
        setScreen(
            MessagesState.Error("Sign out and back in to fix it.", signInAgain = true),
            onRetry = {},
        )

        compose.onNodeWithText("Sign out and back in to fix it.").assertIsDisplayed()
    }

    /**
     * Issue #330 is the open bug where the events screen's error state had no working way
     * out. The Retry button must be present AND must actually invoke the retry callback.
     */
    @Test
    fun `the error state offers a retry that fires the callback`() {
        var retries = 0
        setScreen(MessagesState.Error("boom"), onRetry = { retries++ })

        compose.onNodeWithTag("MessagesError").assertIsDisplayed()
        compose.onNodeWithText("Couldn't load your messages. Check your connection and try again.")
            .assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()

        assertEquals(1, retries)
    }

    @Test
    fun `an auth-shaped error explains the session expired`() {
        setScreen(MessagesState.Error("HTTP 401 Unauthorized"))

        compose.onNodeWithText("Session expired. Please log out and sign in again.")
            .assertIsDisplayed()
    }

    /** The newest message drives the preview — threads order oldest to newest. */
    @Test
    fun `the preview comes from the newest message in the thread`() {
        val conversation = thread(
            messages = listOf(
                message(1, contentHtml = "<p>Oldest message</p>"),
                message(2, contentHtml = "<p>Newest message</p>"),
            ),
        )
        setScreen(MessagesState.Loaded(threads = listOf(conversation)))

        compose.onNodeWithText("Newest message").assertIsDisplayed()
        assertTrue(
            compose.onAllNodesWithText("Oldest message").fetchSemanticsNodes().isEmpty(),
        )
    }
}
