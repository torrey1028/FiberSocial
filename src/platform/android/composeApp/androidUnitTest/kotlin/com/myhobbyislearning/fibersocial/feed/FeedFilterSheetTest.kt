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
import kotlin.test.assertEquals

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

    private val browseLog = mutableListOf<io.ktor.http.Url>()
    private var browseHtml: (io.ktor.http.Url) -> String = { browseTable("Browse topic A", "Browse topic B") }
    private var browseDown = false

    private fun showFeed(): FakeFeedScreenModel {
        val model = FakeFeedScreenModel(
            navTestApiClient(
                topicsRead = true,
                browseBody = { browseHtml(it) },
                browseFailing = { browseDown },
                browseLog = browseLog,
            ),
            scope,
        )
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
        return model
    }

    @Test
    fun `choosing Unread only in the sheet reads Ravelry's unread page and shows a chip`() {
        val model = showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()

        // Ravelry's page lists the rows. The feed does not filter its own list.
        compose.awaitText("Browse topic A")
        compose.awaitNoText("Topic 100")
        assertEquals("unread", browseLog.last().parameters["status"])
        assertEquals("unread", model.feed.showChoice.value)
        compose.onNodeWithContentDescription("Clear Unread only").assertIsDisplayed()
        compose.onNodeWithContentDescription("Filter and sort: Unread only. Tap to change.")
            .assertIsDisplayed()
    }

    @Test
    fun `an unread page with no rows says there are no unread topics`() {
        browseHtml = { browseTable() }
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()

        // A table with no rows is a real answer: no note and no plain list.
        compose.awaitText("No unread topics")
        compose.onNodeWithText(FEED_FALLBACK_NOTE).assertDoesNotExist()
    }

    @Test
    fun `a started by me page with no rows says no topic was started here`() {
        browseHtml = { browseTable() }
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Started by me")
        compose.onNodeWithText("Started by me").performClick()

        compose.awaitText("You have not started a topic here")
        assertEquals("mine", browseLog.last().parameters["status"])
    }

    @Test
    fun `the sheet offers every sort and every show choice of the group feed`() {
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Sort by")

        listOf(
            "Newest activity", "Newest started", "Oldest started",
            "All topics", "Unread only", "Started by me",
        ).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Show").assertIsDisplayed()
    }

    @Test
    fun `choosing Newest started asks for the started order and shows the page's first row first`() {
        val model = showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Newest started")
        compose.onNodeWithText("Newest started").performClick()

        compose.awaitText("Browse topic A")
        assertEquals("started", browseLog.last().parameters["sort"])
        assertEquals("started", model.feed.feedSortChoice.value)
        compose.onNodeWithContentDescription("Clear Newest started").assertIsDisplayed()

        compose.onNodeWithText("Oldest started").performClick()
        compose.awaitState { browseLog.last().parameters["sort"] == "started_" }
        compose.onNodeWithContentDescription("Clear Oldest started").assertIsDisplayed()
    }

    @Test
    fun `a browse page that fails shows the plain list and a note, and the choice stays on its chip`() {
        browseDown = true
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Newest started")
        compose.onNodeWithText("Newest started").performClick()

        compose.awaitText(FEED_FALLBACK_NOTE)
        compose.awaitText("Topic 100")
        compose.onNodeWithContentDescription("Clear Newest started").assertIsDisplayed()
    }

    @Test
    fun `a page with a layout the reader does not know also shows the plain list and the note`() {
        browseHtml = { "<html><body>new layout</body></html>" }
        showFeed()

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Started by me")
        compose.onNodeWithText("Started by me").performClick()

        compose.awaitText(FEED_FALLBACK_NOTE)
        compose.awaitText("Topic 100")
        compose.onNodeWithText("You have not started a topic here").assertDoesNotExist()
    }

    @Test
    fun `clearing a chip puts the plain list back and removes the note`() {
        browseDown = true
        showFeed()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Newest started")
        compose.onNodeWithText("Newest started").performClick()
        compose.awaitText(FEED_FALLBACK_NOTE)

        compose.onNodeWithContentDescription("Clear Newest started").performClick()

        compose.awaitNoText(FEED_FALLBACK_NOTE)
        compose.awaitText("Topic 100")
    }

    @Test
    fun `tapping the chip clears the filter and the topic returns`() {
        showFeed()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()
        compose.awaitText("Unread only")
        compose.onNodeWithText("Unread only").performClick()
        compose.awaitText("Browse topic A")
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
        compose.awaitText("Browse topic A")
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
}
