package com.myhobbyislearning.fibersocial.events

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** Covers issue #69: pulling down on the events list calls the screen's onRefresh. */
@RunWith(RobolectricTestRunner::class)
class EventsScreenPullToRefreshTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val group = Group(id = GroupId(1L), name = "Example Knitters", permalink = "example-knitters", forumId = ForumId(1L))

    private val loaded = EventsState.Loaded(
        events = listOf(
            GroupEvent(
                group = group,
                event = EventSummary(
                    permalink = "stitch-n-bitch",
                    title = "Stitch n Bitch",
                    startsAt = null,
                    whenText = "July 10, 2026 @ 5:30 PM",
                    attendeeCount = 3,
                ),
            ),
        ),
    )

    @Test
    fun `pulling down on a loaded events list invokes onRefresh`() {
        var refreshCount = 0
        compose.setContent {
            EventsScreen(
                state = loaded,
                group = group,
                onBack = {},
                onEventClick = {},
                onRefresh = { refreshCount++ },
            )
        }

        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(1, refreshCount)
    }

    @Test
    fun `pulling down on the empty-events state invokes onRefresh`() {
        var refreshCount = 0
        compose.setContent {
            EventsScreen(
                state = EventsState.Loaded(events = emptyList()),
                group = group,
                onBack = {},
                onEventClick = {},
                onRefresh = { refreshCount++ },
            )
        }

        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(1, refreshCount)
    }

    @Test
    fun `pulling down on the events error state invokes onRefresh`() {
        var refreshCount = 0
        compose.setContent {
            EventsScreen(
                state = EventsState.Error("boom"),
                group = group,
                onBack = {},
                onEventClick = {},
                onRefresh = { refreshCount++ },
            )
        }

        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(1, refreshCount)
    }

    private val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `a refreshing state keeps the events on screen under the pull spinner`() {
        compose.setContent {
            EventsScreen(
                state = loaded.copy(refreshing = true),
                group = group,
                onBack = {},
                onEventClick = {},
            )
        }

        compose.onNodeWithText("Stitch n Bitch").assertIsDisplayed()
        compose.onNode(spinner).assertExists()
    }

    @Test
    fun `a loaded state that is not refreshing shows no spinner`() {
        compose.setContent {
            EventsScreen(
                state = loaded,
                group = group,
                onBack = {},
                onEventClick = {},
            )
        }

        compose.onNodeWithText("Stitch n Bitch").assertIsDisplayed()
        compose.onNode(spinner).assertDoesNotExist()
    }

    @Test
    fun `an error after a refresh shows the error and not the stale events`() {
        compose.setContent {
            EventsScreen(
                state = EventsState.Error("boom", stale = loaded),
                group = group,
                onBack = {},
                onEventClick = {},
            )
        }

        compose.onNodeWithText("Couldn't load events. Check your connection and try again.").assertIsDisplayed()
        compose.onNodeWithText("Stitch n Bitch").assertDoesNotExist()
    }
}
