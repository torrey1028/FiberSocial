package com.myhobbyislearning.fibersocial.feedback

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * System Back while a send is in flight must do nothing (issue #536): with no enabled
 * handler the Activity would take Back and send the app to the background mid-send.
 */
@RunWith(RobolectricTestRunner::class)
class FeedbackScreenBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var backs = 0

    private fun setScreen(sending: Boolean) = compose.setContent {
        FeedbackScreen(
            state = if (sending) FeedbackState.Sending else FeedbackState.Idle,
            deviceInfo = "device info",
            onBack = { backs++ },
            onSend = { _, _, _ -> },
            onSent = {},
            onOpenSupportGroup = {},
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
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `the arrow with a draft asks before leaving`() {
        setScreen(sending = false)
        typeDraft()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `keep editing keeps the text`() {
        setScreen(sending = false)
        typeDraft()
        pressBack()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertDoesNotExist()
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
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `the dialog survives a rotation`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            FeedbackScreen(
                state = FeedbackState.Idle,
                deviceInfo = "device info",
                onBack = { backs++ },
                onSend = { _, _, _ -> },
                onSent = {},
                onOpenSupportGroup = {},
            )
        }
        typeDraft()
        pressBack()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Half a thought").assertIsDisplayed()
    }

    @Test
    fun `back after a send does not ask about the posted draft`() {
        var state by mutableStateOf<FeedbackState>(FeedbackState.Idle)
        compose.setContent {
            FeedbackScreen(
                state = state,
                deviceInfo = "device info",
                onBack = { backs++ },
                onSend = { _, _, _ -> },
                onSent = {},
                onOpenSupportGroup = {},
            )
        }
        typeDraft()
        compose.runOnIdle { state = FeedbackState.Sent(Topic(id = TopicId(1), title = "t")) }
        pressBack()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `a whitespace only title is not a draft`() {
        setScreen(sending = false)
        compose.onNodeWithText("Title").performTextInput("   ")
        pressBack()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `a description alone is a draft`() {
        setScreen(sending = false)
        compose.onNodeWithText("Describe the issue or idea").performTextInput("It crashes")
        pressBack()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `back while sending with a draft shows no dialog`() {
        var state by mutableStateOf<FeedbackState>(FeedbackState.Idle)
        compose.setContent {
            FeedbackScreen(
                state = state,
                deviceInfo = "device info",
                onBack = { backs++ },
                onSend = { _, _, _ -> },
                onSent = {},
                onOpenSupportGroup = {},
            )
        }
        typeDraft()
        compose.runOnIdle { state = FeedbackState.Sending }
        pressBack()
        compose.onNodeWithTag("FeedbackDiscardConfirm").assertDoesNotExist()
        assertEquals(0, backs)
    }
}
