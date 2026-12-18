package com.myhobbyislearning.fibersocial.events

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.Group
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** Issue #330: the Events and EventDetail error states offer a Try again that reloads. */
@RunWith(RobolectricTestRunner::class)
class EventsStateRetryTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val group = Group(id = 1L, name = "Example Knitters", permalink = "example-knitters", forumId = 1L)

    @Test
    fun `Try again on the events error reloads`() {
        var reloads = 0
        compose.setContent {
            EventsScreen(
                state = EventsState.Error("boom"),
                group = group,
                onBack = {},
                onEventClick = {},
                onRefresh = { reloads++ },
            )
        }
        compose.onNodeWithText("Couldn't load events. Check your connection and try again.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(1, reloads) }
    }

    @Test
    fun `Try again on the event detail error reloads`() {
        var reloads = 0
        compose.setContent {
            EventDetailScreen(
                eventPermalink = "stitch-n-bitch",
                state = EventDetailState.Error("Couldn't load this event. Check your connection and try again."),
                attendees = null,
                onBack = {},
                onToggleAttendance = {},
                onRefresh = { reloads++ },
            )
        }
        compose.onNodeWithText("Couldn't load this event. Check your connection and try again.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(1, reloads) }
    }
}
