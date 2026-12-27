package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real [FeedScreen]: the unread filter (issue #210) is now reached through the shared
 * filter-and-sort sheet (issue #779). The mock feed has one topic, "Topic 100", with no
 * unread posts (its read marker is past its only post), so the unread filter hides it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedFilterSheetTest {
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun showFeed() {
        val model = FakeFeedScreenModel(navTestApiClient(topicsRead = true), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }
        compose.awaitText("Topic 100")
    }

    @Test
    fun `choosing Unread only in the sheet filters the feed and shows a chip`() {
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()

        compose.awaitNoText("Topic 100")
        compose.awaitText("No unread topics")
        compose.onNodeWithContentDescription("Clear Unread only").assertIsDisplayed()
        compose.onNodeWithContentDescription("Filter and sort: Unread only. Tap to change.")
            .assertIsDisplayed()
    }

    @Test
    fun `tapping the chip clears the filter and the topic returns`() {
        showFeed()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()
        compose.awaitNoText("Topic 100")

        compose.onNodeWithContentDescription("Clear Unread only").performClick()

        compose.awaitText("Topic 100")
        compose.awaitNoDescription("Clear Unread only")
    }
}
