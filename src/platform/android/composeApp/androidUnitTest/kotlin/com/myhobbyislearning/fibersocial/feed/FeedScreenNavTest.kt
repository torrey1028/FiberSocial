package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Drives the real [FeedScreen] over the real view models, with only the HTTP layer faked, to
 * pin the navigation behaviour the route split (WP9 step 2) must not change: opening a topic
 * and backing out, a deep link winning over an open destination, and a rotation-like
 * recreation keeping an open destination.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedScreenNavTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `opening a topic then Back returns to the feed`() {
        val model = FakeFeedScreenModel(navTestApiClient(), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }

        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        // The topic page has its own back arrow; the feed's drawer button is gone.
        compose.awaitDescription("Back")
        compose.onAllNodesWithContentDescription("Select group").assertCountEquals(0)

        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitDescription("Select group")
        compose.onNodeWithText("Topic 100").assertIsDisplayed()
    }

    @Test
    fun `a deep link over an open topic shows the deep link target`() {
        val model = FakeFeedScreenModel(navTestApiClient(), scope)
        model.feed.load()
        var deepLink by mutableStateOf<DeepLink?>(null)
        compose.setContent {
            FeedScreen(viewModel = model, onLogout = {}, deepLink = deepLink, onDeepLinkConsumed = { deepLink = null })
        }

        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitDescription("Back")

        // A reminder-style event link carries no group, so back would go straight to the feed.
        deepLink = DeepLink.Event(permalink = "spring-meetup", groupId = null)
        compose.awaitText("Event")
        compose.onNodeWithText("Event").assertIsDisplayed()
        // The open topic was cleared, so the feed is what is under the event.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitDescription("Select group")
    }

    @Test
    fun `a rotation like recreation keeps the open destination`() {
        val model = FakeFeedScreenModel(navTestApiClient(), scope)
        model.feed.load()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { FeedScreen(viewModel = model, onLogout = {}) }

        compose.awaitDescription("New topic")
        compose.onNodeWithContentDescription("New topic").performClick()
        compose.awaitText("New topic")
        compose.awaitDescription("Back")

        restoration.emulateSavedInstanceStateRestore()

        // Still on the composer after recreation, not back on the feed.
        compose.awaitDescription("Back")
        compose.onNodeWithText("New topic").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Select group").assertCountEquals(0)
    }
}

