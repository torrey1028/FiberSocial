package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.StateRestorationTester
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * System Back while a send is in flight must do nothing (issue #536): with no enabled
 * handler the Activity would take Back and send the app to the background mid-send.
 */
@RunWith(RobolectricTestRunner::class)
class NewTopicScreenBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var backs = 0

    private fun setScreen(sending: Boolean, initialGroup: Group? = null) = compose.setContent {
        NewTopicScreen(
            groups = emptyList(),
            initialGroup = initialGroup,
            state = if (sending) NewTopicState.Sending else NewTopicState.Idle,
            onBack = { backs++ },
            onPost = { _, _, _, _ -> },
            onCreated = { _, _ -> },
        )
    }

    private fun pressBack() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun `back while sending is ignored and does not finish the activity`() {
        setScreen(sending = true)
        pressBack()
        compose.runOnIdle {
            assertEquals(0, backs)
            assertFalse(compose.activity.isFinishing)
        }
    }

    @Test
    fun `back when not sending calls onBack`() {
        setScreen(sending = false)
        pressBack()
        compose.runOnIdle {
            assertEquals(1, backs)
            assertFalse(compose.activity.isFinishing)
        }
    }

    private fun typeDraft() {
        compose.onNodeWithText("Title").performTextInput("Half a thought")
    }

    @Test
    fun `back with a draft asks before leaving`() {
        setScreen(sending = false)
        typeDraft()
        pressBack()
        compose.onNodeWithTag("TopicDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `the arrow with a draft asks before leaving`() {
        setScreen(sending = false)
        typeDraft()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("TopicDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `keep editing keeps the text`() {
        setScreen(sending = false)
        typeDraft()
        pressBack()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag("TopicDiscardConfirm").assertDoesNotExist()
        compose.onNodeWithText("Half a thought").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `discard leaves the screen`() {
        setScreen(sending = false)
        typeDraft()
        pressBack()
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `the arrow without a draft leaves at once`() {
        setScreen(sending = false)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("TopicDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `the dialog survives a rotation`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            NewTopicScreen(
                groups = emptyList(),
                initialGroup = null,
                state = NewTopicState.Idle,
                onBack = { backs++ },
                onPost = { _, _, _, _ -> },
                onCreated = { _, _ -> },
            )
        }
        typeDraft()
        pressBack()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("TopicDiscardConfirm").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Half a thought").assertIsDisplayed()
    }

    @Test
    fun `a whitespace only title is not a draft`() {
        setScreen(sending = false)
        compose.onNodeWithText("Title").performTextInput("   ")
        pressBack()
        compose.onNodeWithTag("TopicDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `a summary alone is a draft`() {
        setScreen(sending = false)
        compose.onNodeWithText("Summary (optional)").performTextInput("In short")
        pressBack()
        compose.onNodeWithTag("TopicDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `a body alone is a draft`() {
        setScreen(sending = false)
        compose.onNodeWithText("Your post").performTextInput("Hello")
        pressBack()
        compose.onNodeWithTag("TopicDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `a group alone is not a draft`() {
        setScreen(
            sending = false,
            initialGroup = Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42)),
        )
        pressBack()
        compose.onNodeWithTag("TopicDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }
}
