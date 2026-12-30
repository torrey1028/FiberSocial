package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.UiStrings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Back from the inline topic reply and from the full-screen post editor asks before it throws
 * typed text away, with the same dialog as the new-topic screen. Blank text, an unchanged
 * edit and a reply that is being sent leave at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp")
class InlineReplyDiscardTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topic = FeedItem(
        id = TopicId(10L), groupId = GroupId(1L), groupName = "G", lastPostAt = null,
        author = RavelryUser(username = Username("someone")), title = "T",
        bodySummary = "", postCount = 1,
    )
    private var backs = 0

    private var replyState by mutableStateOf<ReplyState>(ReplyState.Idle)

    private fun show() {
        val post = Post(
            id = 1L, bodyHtml = "<p>mine</p>", body = "mine", editable = true,
            user = RavelryUser(username = Username("me")),
        )
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(listOf(post)),
                replyState = replyState,
                onBack = { backs++ },
                onVote = { _, _ -> },
                currentUsername = Username("me"),
            )
        }
    }

    private fun pressSystemBack() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    // The reply field is the only text field while the thread shows.
    private fun typeReply(text: String) = compose.onNode(hasSetTextAction()).performTextInput(text)

    private fun openEditor() {
        compose.onNodeWithContentDescription(UiStrings.EDIT_POST).performClick()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertIsDisplayed()
    }

    @Test
    fun `system back with a reply draft asks before leaving`() {
        show()
        typeReply("half a reply")
        pressSystemBack()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `the top bar arrow with a reply draft asks before leaving`() {
        show()
        typeReply("half a reply")
        compose.onNodeWithContentDescription(UiStrings.BACK).performClick()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `keep editing keeps the reply text`() {
        show()
        typeReply("half a reply")
        pressSystemBack()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertTextContains("half a reply")
        assertEquals(0, backs)
    }

    @Test
    fun `discard leaves the topic`() {
        show()
        typeReply("half a reply")
        pressSystemBack()
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `back with a blank reply leaves at once`() {
        show()
        typeReply("   ")
        pressSystemBack()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `back with a reply that is being sent does not ask`() {
        show()
        typeReply("on its way")
        replyState = ReplyState.Sending
        compose.waitForIdle()
        pressSystemBack()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `back after a failed send keeps asking`() {
        show()
        typeReply("not delivered")
        replyState = ReplyState.Error("no network")
        compose.waitForIdle()
        pressSystemBack()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `back after a delivered reply leaves at once`() {
        show()
        typeReply("delivered")
        replyState = ReplyState.Sent()
        compose.waitForIdle()
        pressSystemBack()
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `back from an edited post asks and the topic stays`() {
        show()
        openEditor()
        compose.onNodeWithTag(EDIT_FIELD_TAG).performTextReplacement("mine, changed")
        pressSystemBack()
        compose.onNodeWithTag(EDIT_DISCARD_TAG).assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `the arrow from an edited post asks`() {
        show()
        openEditor()
        compose.onNodeWithTag(EDIT_FIELD_TAG).performTextReplacement("mine, changed")
        compose.onNodeWithContentDescription(UiStrings.BACK).performClick()
        compose.onNodeWithTag(EDIT_DISCARD_TAG).assertIsDisplayed()
    }

    @Test
    fun `keep editing keeps the edited text`() {
        show()
        openEditor()
        compose.onNodeWithTag(EDIT_FIELD_TAG).performTextReplacement("mine, changed")
        pressSystemBack()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag(EDIT_DISCARD_TAG).assertDoesNotExist()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertTextContains("mine, changed")
    }

    @Test
    fun `discard closes the editor and shows the topic`() {
        show()
        openEditor()
        compose.onNodeWithTag(EDIT_FIELD_TAG).performTextReplacement("mine, changed")
        pressSystemBack()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription(UiStrings.EDIT_POST).assertExists()
        assertEquals(0, backs)
    }

    @Test
    fun `back from an unchanged or blank edit closes the editor at once`() {
        show()
        openEditor()
        pressSystemBack()
        compose.onNodeWithTag(EDIT_DISCARD_TAG).assertDoesNotExist()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertDoesNotExist()

        openEditor()
        compose.onNodeWithTag(EDIT_FIELD_TAG).performTextReplacement("   ")
        pressSystemBack()
        compose.onNodeWithTag(EDIT_DISCARD_TAG).assertDoesNotExist()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertDoesNotExist()
    }
}
