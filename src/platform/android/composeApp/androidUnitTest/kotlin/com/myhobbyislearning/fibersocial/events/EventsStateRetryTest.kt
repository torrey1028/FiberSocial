package com.myhobbyislearning.fibersocial.events

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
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

    private val group = Group(id = GroupId(1L), name = "Example Knitters", permalink = "example-knitters", forumId = ForumId(1L))

    @Test
    fun `Retry on the events error reloads`() {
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
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, reloads) }
    }

    @Test
    fun `Retry on the event detail error reloads`() {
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
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, reloads) }
    }

    private val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `Retry after a failed refresh shows the refresh spinner on the events list`() {
        var state by mutableStateOf<EventsState>(EventsState.Loaded(events = emptyList()))
        compose.setContent {
            EventsScreen(
                state = state,
                group = group,
                onBack = {},
                onEventClick = {},
                onRefresh = { state = EventsState.Loaded(events = emptyList(), refreshing = true) },
            )
        }
        compose.runOnIdle { state = EventsState.Error("boom") }
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No upcoming events in this group.").assertIsDisplayed()
        compose.onNode(spinner).assertExists()
    }

    @Test
    fun `Retry after a failed refresh shows the refresh spinner on the event detail`() {
        val loaded = EventDetailState.Loaded(
            detail = EventDetail(
                title = "Stitch n Bitch",
                eventType = null,
                startsAt = null,
                whenText = "July 10, 2026 @ 5:30 PM",
                venue = null,
                descriptionHtml = "",
                discussions = emptyList(),
            ),
        )
        var state by mutableStateOf<EventDetailState>(loaded)
        compose.setContent {
            EventDetailScreen(
                eventPermalink = "stitch-n-bitch",
                state = state,
                attendees = emptyList(),
                onBack = {},
                onToggleAttendance = {},
                onRefresh = { state = loaded.copy(refreshing = true) },
            )
        }
        compose.runOnIdle { state = EventDetailState.Error("Couldn't load this event. Check your connection and try again.") }
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Stitch n Bitch").assertIsDisplayed()
        compose.onNode(spinner).assertExists()
    }

    @Test
    fun `A fast failing retry clears the refresh spinner on the events list`() {
        var state by mutableStateOf<EventsState>(EventsState.Loaded(events = emptyList()))
        compose.setContent {
            EventsScreen(
                state = state,
                group = group,
                onBack = {},
                onEventClick = {},
                onRefresh = { state = EventsState.Loaded(events = emptyList(), refreshing = true); state = EventsState.Error("boom") },
            )
        }
        compose.runOnIdle { state = EventsState.Error("boom") }
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.onNode(spinner).assertDoesNotExist()
    }

    @Test
    fun `A fast failing retry clears the refresh spinner on the event detail`() {
        val message = "Couldn't load this event. Check your connection and try again."
        val loaded = EventDetailState.Loaded(
            detail = EventDetail(
                title = "Stitch n Bitch",
                eventType = null,
                startsAt = null,
                whenText = "July 10, 2026 @ 5:30 PM",
                venue = null,
                descriptionHtml = "",
                discussions = emptyList(),
            ),
        )
        var state by mutableStateOf<EventDetailState>(loaded)
        compose.setContent {
            EventDetailScreen(
                eventPermalink = "stitch-n-bitch",
                state = state,
                attendees = emptyList(),
                onBack = {},
                onToggleAttendance = {},
                onRefresh = { state = loaded.copy(refreshing = true); state = EventDetailState.Error(message) },
            )
        }
        compose.runOnIdle { state = EventDetailState.Error(message) }
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.onNode(spinner).assertDoesNotExist()
    }
}
