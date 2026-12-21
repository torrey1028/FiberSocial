package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/**
 * Covers the shared pull-to-refresh wrapper (issue #69), which every refreshable screen
 * uses (the feed, the drawer, messages, events and the detail screens) — a swipe-down over its
 * scrollable content invokes [onRefresh], and the wrapped content stays displayed
 * whether or not a refresh is in flight (unlike a full-screen loading state).
 */
@RunWith(RobolectricTestRunner::class)
class PullToRefreshBoxTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val indicator = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `swiping down over the content invokes onRefresh`() {
        var refreshCount = 0
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = { refreshCount++ }) {
                LazyColumn(modifier = Modifier.testTag("list")) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }

        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(1, refreshCount)
    }

    @Test
    fun `swiping down does nothing when disabled`() {
        // Issue #246: the group drawer suppresses the gesture entirely during reorder
        // mode, since a refresh mid-drag would corrupt the in-progress reorder.
        var refreshCount = 0
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = { refreshCount++ }, enabled = false) {
                LazyColumn(modifier = Modifier.testTag("list")) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }

        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(0, refreshCount)
    }

    @Test
    fun `content stays displayed while refreshing`() {
        compose.setContent {
            PullToRefreshBox(refreshing = true, onRefresh = {}) {
                Text("Still here")
            }
        }

        compose.onNodeWithText("Still here").assertIsDisplayed()
    }

    @Test
    fun `content stays displayed when not refreshing`() {
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = {}) {
                Text("Still here")
            }
        }

        compose.onNodeWithText("Still here").assertIsDisplayed()
    }

    @Test
    fun `indicator shows while refreshing and hides after`() {
        var refreshing by mutableStateOf(true)
        compose.setContent {
            PullToRefreshBox(refreshing = refreshing, onRefresh = {}) { Text("Body") }
        }
        compose.onAllNodes(indicator).assertCountEquals(1)

        refreshing = false
        compose.waitForIdle()

        compose.onAllNodes(indicator).assertCountEquals(0)
    }

    @Test
    fun `dragging down shows the indicator when enabled`() {
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = {}) {
                LazyColumn(modifier = Modifier.testTag("list")) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }

        compose.onNodeWithTag("list").performTouchInput {
            down(center)
            moveBy(Offset(0f, 150f))
        }
        compose.waitForIdle()

        compose.onAllNodes(indicator).assertCountEquals(1)
    }

    @Test
    fun `dragging down does not show the indicator when disabled`() {
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = {}, enabled = false) {
                LazyColumn(modifier = Modifier.testTag("list")) {
                    items(20) { index -> Text("Item $index") }
                }
            }
        }

        compose.onNodeWithTag("list").performTouchInput {
            down(center)
            moveBy(Offset(0f, 150f))
        }
        compose.waitForIdle()

        compose.onAllNodes(indicator).assertCountEquals(0)
    }

    @Test
    fun `indicator is hidden when idle`() {
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = {}) { Text("Body") }
        }

        compose.onAllNodes(indicator).assertCountEquals(0)
    }

    @Test
    fun `content still scrolls inside the wrapper`() {
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = {}) {
                LazyColumn(modifier = Modifier.testTag("list")) {
                    items(100) { index -> Text("Item $index") }
                }
            }
        }
        compose.onNodeWithText("Item 0").assertIsDisplayed()

        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()

        compose.onNodeWithText("Item 0").assertIsNotDisplayed()
    }

    @Test
    fun `swiping down over a scrollable error column invokes onRefresh once`() {
        var refreshCount = 0
        compose.setContent {
            PullToRefreshBox(refreshing = false, onRefresh = { refreshCount++ }) {
                Column(modifier = Modifier.fillMaxSize().testTag("error").verticalScroll(rememberScrollState())) {
                    Text("Could not load")
                }
            }
        }

        compose.onNodeWithTag("error").performTouchInput { swipeDown() }
        compose.waitForIdle()

        assertEquals(1, refreshCount)
    }
}
