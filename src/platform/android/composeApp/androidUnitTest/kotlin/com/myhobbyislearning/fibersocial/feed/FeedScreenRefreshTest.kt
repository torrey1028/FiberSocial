package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertIs

/**
 * The real [FeedScreen] over the real view models, HTTP faked: while a refresh is in flight the
 * feed keeps its stale list on screen (the `Refreshing` state renders through the same arm as
 * `Loaded`), and a refresh that fails shows the error screen, not the stale list.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedScreenRefreshTest {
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

    @Test
    fun `the stale feed stays on screen while a refresh is in flight`() {
        var hold: CompletableDeferred<Unit>? = null
        val model = FakeFeedScreenModel(navTestApiClient(groupFeedHold = { hold }), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }
        compose.awaitText("Topic 100")

        hold = CompletableDeferred()
        model.feed.refresh()
        compose.awaitState { model.feed.state.value is FeedState.Refreshing }

        compose.onNodeWithText("Topic 100").assertIsDisplayed()
        hold.complete(Unit)
        compose.awaitState { model.feed.state.value is FeedState.Loaded }
        compose.onNodeWithText("Topic 100").assertIsDisplayed()
    }

    @Test
    fun `a refresh that fails shows the error screen and not the stale feed`() {
        var failing = false
        val model = FakeFeedScreenModel(navTestApiClient(groupFeedHold = { null }, groupFeedFailing = { failing }), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }
        compose.awaitText("Topic 100")

        failing = true
        model.feed.refresh()
        compose.awaitState { model.feed.state.value is FeedState.Error }

        assertIs<FeedState.Error>(model.feed.state.value)
        compose.awaitText("Retry")
        compose.awaitNoText("Topic 100")
    }
}
