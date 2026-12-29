package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.notifications.DeepLink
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

    private var deepLink by mutableStateOf<DeepLink?>(null)

    private fun showFeed() {
        val model = FakeFeedScreenModel(navTestApiClient(topicsRead = true), scope)
        model.feed.load()
        compose.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        compose.awaitText("Topic 100")
    }

    @Test
    fun `choosing Unread only in the sheet filters the feed and shows a chip`() {
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()

        // The feed has one section, so the sheet closes after the choice.
        compose.awaitNoText("Show")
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
        // Tap the chip only once the sheet has closed: a path a person can take.
        compose.awaitNoText("Show")
        compose.awaitNoText("Topic 100")

        compose.onNodeWithContentDescription("Clear Unread only").performClick()

        compose.awaitText("Topic 100")
        compose.awaitNoDescription("Clear Unread only")
    }

    private fun openGroupFromDrawer() {
        compose.onNodeWithContentDescription("Select group").performClick()
        compose.awaitText("KAL Hub")
        compose.onAllNodesWithText("KAL Hub").onFirst().performClick()
    }

    @Test
    fun `the feed's unread chip is not shown while Messages is up`() {
        showFeed()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()
        compose.awaitNoText("Show")
        compose.onNodeWithContentDescription("Clear Unread only").assertIsDisplayed()

        deepLink = DeepLink.Messages
        compose.awaitDescription("New message")

        // Messages has its own choices: the feed's Show choice neither shows nor applies there.
        compose.onNodeWithContentDescription("Clear Unread only").assertDoesNotExist()
        compose.onNodeWithContentDescription("Filter and sort: Unread only. Tap to change.")
            .assertDoesNotExist()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").assertIsDisplayed()
    }

    @Test
    fun `a sheet left open when Messages opens does not come back with the feed`() {
        showFeed()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Show")

        deepLink = DeepLink.Messages
        compose.awaitDescription("New message")
        openGroupFromDrawer()
        compose.awaitText("Topic 100")

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").assertIsDisplayed()
        compose.onNodeWithText("Show").assertDoesNotExist()
    }

    private fun showMyPosts(): FakeFeedScreenModel {
        val model = FakeFeedScreenModel(navTestApiClient(topicsRead = true), scope)
        model.feed.load()
        compose.setContent {
            FeedScreen(viewModel = model, onLogout = {}, deepLink = deepLink, onDeepLinkConsumed = { deepLink = null })
        }
        compose.awaitText("Topic 100")
        deepLink = DeepLink.MyPosts
        compose.awaitState { (model.feed.state.value as? FeedState.Loaded)?.myPosts == true }
        compose.awaitText("Topic 100")
        return model
    }

    @Test
    fun `My Posts offers a Sort section whose choice shows as a chip`() {
        val model = showMyPosts()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Sort by")
        compose.onNodeWithText("Newest activity").assertIsDisplayed()
        compose.onNodeWithText("Oldest started").assertIsDisplayed()
        compose.onNodeWithText("Newest started").performClick()

        compose.awaitState { model.feed.myPostsSortChoice.value == "started" }
        // Two sections: the sheet stays open until dismissed, so both can be set in one visit.
        compose.onNodeWithText("Show").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear Newest started").assertIsDisplayed()
        compose.onNodeWithText("Newest activity").performClick()
        compose.awaitState { model.feed.myPostsSortChoice.value == "last_activity" }
        compose.awaitNoDescription("Clear Newest started")
    }

    @Test
    fun `the group feed sheet has no Sort section`() {
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Show")

        compose.onNodeWithText("Sort by").assertDoesNotExist()
    }
}
