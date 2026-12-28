package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.chat.ChatState
import com.myhobbyislearning.fibersocial.events.EventDetailState
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.events.NewEventState
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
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
    // The feature flags follow DebugFlags, which each app seeds at startup; a unit test is a debug build.
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var deepLink by mutableStateOf<DeepLink?>(null)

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

    @Test
    fun `posting a new topic opens it and Back lands on the feed`() {
        val model = FakeFeedScreenModel(navTestApiClient(), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }

        compose.awaitDescription("New topic")
        compose.onNodeWithContentDescription("New topic").performClick()
        compose.awaitText("Your post")
        compose.onNodeWithText("Title").performTextInput("Freshly posted")
        compose.onNodeWithText("Your post").performTextInput("Hello")
        compose.onNodeWithText("Post").performClick()

        // The new topic opens: its own screen with a Back arrow, not the feed.
        // Wait for the composer to leave first: its Title field also shows the text and its
        // Back arrow is disabled while sending, so a click then would be dropped.
        compose.awaitNoText("Your post")
        compose.awaitText("Freshly posted")
        compose.awaitDescription("Back")
        compose.onAllNodesWithContentDescription("Select group").assertCountEquals(0)

        // As on main, the composer is already gone, so Back lands on the feed.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitDescription("Select group")
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
    }

    /**
     * Process death: the stack comes back, the view models do not. Opens a screen in a
     * first model, then restores into a second, fresh model that has loaded nothing.
     */
    private fun restoreIntoFreshModel(
        log: MutableList<String>,
        groupHasChat: Boolean = false,
        open: (FakeFeedScreenModel) -> Unit,
    ): FakeFeedScreenModel {
        val first = FakeFeedScreenModel(navTestApiClient(groupHasChat = { groupHasChat }), scope)
        first.feed.load()
        val fresh = FakeFeedScreenModel(navTestApiClient(requestLog = log, groupHasChat = { groupHasChat }), scope)
        fresh.feed.load()
        var current by mutableStateOf(first)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            FeedScreen(
                viewModel = current,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        compose.awaitText("Topic 100")
        open(first)
        current = fresh
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        return fresh
    }

    @Test
    fun `a restored topic loads into a fresh model`() {
        val log = mutableListOf<String>()
        val fresh = restoreIntoFreshModel(log) {
            compose.onNodeWithText("Topic 100").performClick()
            compose.awaitDescription("Back")
        }
        compose.awaitState { fresh.topicDetail.state.value !is TopicDetailState.Loading }
        assertEquals(1, log.count { it == "GET /topics/100/posts.json" })
    }

    @Test
    fun `a restored event detail loads into a fresh model`() {
        val log = mutableListOf<String>()
        val fresh = restoreIntoFreshModel(log) {
            deepLink = DeepLink.Event(permalink = "spring-meetup", groupId = null)
            compose.awaitText("Event")
        }
        compose.awaitState { fresh.eventDetail.state.value !is EventDetailState.Loading }
    }

    @Test
    fun `a restored new event form loads into a fresh model`() {
        val log = mutableListOf<String>()
        val fresh = restoreIntoFreshModel(log) {
            compose.onNodeWithContentDescription("Group events").performClick()
            compose.awaitDescription("Add event")
            compose.onNodeWithContentDescription("Add event").performClick()
            compose.awaitText("New event")
        }
        compose.awaitState { fresh.newEvent.state.value !is NewEventState.Loading }
    }

    @Test
    fun `a restored chat loads into a fresh model`() {
        val log = mutableListOf<String>()
        val fresh = restoreIntoFreshModel(log, groupHasChat = true) { first ->
            compose.awaitState { first.events.state.value is EventsState.Loaded }
            compose.awaitDescription("Group chat")
            compose.onNodeWithContentDescription("Group chat").performClick()
            compose.awaitText("Hello knitters")
        }
        compose.awaitText("Hello knitters")
        compose.awaitState { fresh.chat.state.value is ChatState.Loaded }
        // The exact page path: a /users call (or any other chat request) can never count.
        val pageReads = log.count { it == "GET /chats/$NAV_CHAT_ID" }
        assertEquals("requests: $log", 1, pageReads)
    }

    @Test
    fun `a restored reply composer over a lost thread is dropped`() {
        val fresh = restoreIntoFreshModel(mutableListOf()) {
            compose.onNodeWithContentDescription("Select group").performClick()
            compose.awaitText("Messages")
            compose.onAllNodesWithText("Messages").onFirst().performClick()
            compose.awaitText("Hello there")
            compose.onNodeWithText("Hello there").performClick()
            compose.awaitTag("ReplyFab")
            compose.onNodeWithTag("ReplyFab").performClick()
            compose.awaitText("Send")
        }
        // The thread is gone with the old model, so the composer goes too.
        compose.awaitNoText("Send")
        compose.runOnIdle { assertNull(fresh.messages.openThread.value) }
    }

    @Test
    fun `a normal open of a topic loads once`() {
        val log = mutableListOf<String>()
        val model = FakeFeedScreenModel(navTestApiClient(requestLog = log), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitState { model.topicDetail.state.value !is TopicDetailState.Loading }
        compose.waitForIdle()
        assertEquals(1, log.count { it == "GET /topics/100/posts.json" })
    }
}
