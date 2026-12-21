package com.myhobbyislearning.fibersocial.messages

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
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
class NewMessageScreenBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var backs = 0

    private var sendState by mutableStateOf<SendMessageState>(SendMessageState.Idle)

    private fun setScreen(sending: Boolean) {
        sendState = if (sending) SendMessageState.Sending else SendMessageState.Idle
        compose.setContent { Screen() }
    }

    @Composable
    private fun Screen() {
        NewMessageScreen(
            sendState = sendState,
            searchState = RecipientSearchState.Idle,
            onQueryChange = {},
            onSend = { _, _, _ -> },
            onSent = {},
            onBack = { backs++ },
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

    @Test
    fun `back with a draft shows the discard dialog and keeps the screen`() {
        setScreen(sending = false)
        compose.onNodeWithTag("MessageBodyField").performTextInput("Half a thought")
        pressBack()
        compose.onNodeWithTag("MessageDiscardConfirm").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, backs) }
    }

    @Test
    fun `back with only a recipient query typed shows the discard dialog`() {
        setScreen(sending = false)
        compose.onNodeWithTag("RecipientQueryField").performTextInput("someone")
        pressBack()
        compose.onNodeWithTag("MessageDiscardConfirm").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, backs) }
    }

    @Test
    fun `back while sending with a draft shows no dialog`() {
        setScreen(sending = false)
        compose.onNodeWithTag("MessageBodyField").performTextInput("Half a thought")
        compose.runOnIdle { sendState = SendMessageState.Sending }
        pressBack()
        compose.onNodeWithTag("MessageDiscardConfirm").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, backs) }
    }

    @Test
    fun `back works again after a failed send`() {
        setScreen(sending = true)
        pressBack()
        compose.runOnIdle { assertEquals(0, backs) }

        compose.runOnIdle { sendState = SendMessageState.Error("Could not send") }
        pressBack()
        compose.runOnIdle {
            assertEquals(1, backs)
            assertFalse(compose.activity.isFinishing)
        }
    }
}
