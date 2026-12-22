package com.myhobbyislearning.fibersocial.events

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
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
private val FORM = NewEventForm(
    authenticityToken = "t",
    creationId = "c",
    countries = emptyList(),
    onlineCategories = emptyList(),
    inPersonCategories = emptyList(),
    estimatedAttendanceOptions = emptyList(),
    timezones = emptyList(),
)

@RunWith(RobolectricTestRunner::class)
class NewEventScreenBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var backs = 0

    private var state by mutableStateOf<NewEventState>(NewEventState.Ready(form = FORM))

    private fun setScreen(sending: Boolean) {
        state = NewEventState.Ready(form = FORM, sending = sending)
        compose.setContent { Screen() }
    }

    @Composable
    private fun Screen() {
        NewEventScreen(
            group = Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42)),
            state = state,
            statesForCountry = emptyList(),
            onBack = { backs++ },
            onCountrySelected = {},
            onCreate = {},
            onCreated = {},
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
        compose.onNodeWithText("Event name").performTextInput("Spin night")
        pressBack()
        compose.onNodeWithText("Discard this event?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, backs) }
    }

    @Test
    fun `back with only the event URL typed shows the discard dialog`() {
        setScreen(sending = false)
        compose.onNodeWithText("Event URL (optional)").performScrollTo().performTextInput("https://example.com")
        pressBack()
        compose.onNodeWithText("Discard this event?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, backs) }
    }

    @Test
    fun `back works again after a failed send`() {
        setScreen(sending = true)
        pressBack()
        compose.runOnIdle { assertEquals(0, backs) }

        compose.runOnIdle { state = NewEventState.Ready(form = FORM, sending = false, error = "Name is taken") }
        pressBack()
        compose.runOnIdle {
            assertEquals(1, backs)
            assertFalse(compose.activity.isFinishing)
        }
    }
}
