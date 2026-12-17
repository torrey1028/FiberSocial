package com.myhobbyislearning.fibersocial.messages

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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

    private fun setScreen(sending: Boolean) = compose.setContent {
        NewMessageScreen(
            sendState = if (sending) SendMessageState.Sending else SendMessageState.Idle,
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
}
