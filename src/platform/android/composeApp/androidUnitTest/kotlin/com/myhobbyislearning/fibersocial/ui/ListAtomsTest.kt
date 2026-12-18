package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ListAtomsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** A 10-row list in a 100dp window with 20dp rows: rows 0 to 4 are laid out at first. */
    private fun setList(
        hasMore: Boolean,
        loading: Boolean,
        threshold: Int,
        requireItems: Boolean = false,
        rows: Int = 10,
        onLoadMore: () -> Unit,
    ): () -> LazyListState {
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            Column {
                LazyColumn(state = state, modifier = Modifier.height(100.dp)) {
                    items((0 until rows).toList()) { Text("row $it", modifier = Modifier.height(20.dp)) }
                }
                LoadMoreEffect(state, hasMore, loading, threshold, onLoadMore, requireItems)
            }
        }
        return { state }
    }

    @Test
    fun `load more waits until the list is within the threshold of its end`() {
        var loads = 0
        val state = setList(hasMore = true, loading = false, threshold = 2) { loads++ }
        compose.runOnIdle { assertEquals(0, loads) }
        compose.runOnIdle { kotlinx.coroutines.runBlocking { state().scrollToItem(9) } }
        compose.runOnIdle { assertEquals(1, loads) }
    }

    @Test
    fun `load more fires at the exact threshold row and not one row before`() {
        var loads = 0
        val state = setList(hasMore = true, loading = false, threshold = 2) { loads++ }
        // 10 rows and threshold 2: the first row that counts as near the end is index 7.
        compose.runOnIdle { kotlinx.coroutines.runBlocking { state().scrollToItem(2) } }
        compose.runOnIdle {
            assertEquals(6, state().layoutInfo.visibleItemsInfo.last().index)
            assertEquals(0, loads)
        }
        compose.runOnIdle { kotlinx.coroutines.runBlocking { state().scrollToItem(3) } }
        compose.runOnIdle {
            assertEquals(7, state().layoutInfo.visibleItemsInfo.last().index)
            assertEquals(1, loads)
        }
    }

    @Test
    fun `load more fires again when a page finishes and the list is still near the end`() {
        var loads = 0
        var loading by mutableStateOf(false)
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            Column {
                LazyColumn(state = state, modifier = Modifier.height(100.dp)) {
                    items((0 until 10).toList()) { Text("row $it", modifier = Modifier.height(20.dp)) }
                }
                LoadMoreEffect(state, hasMore = true, loading = loading, threshold = 2, onLoadMore = { loads++ })
            }
        }
        compose.runOnIdle { kotlinx.coroutines.runBlocking { state.scrollToItem(9) } }
        compose.runOnIdle { assertEquals(1, loads) }
        loading = true
        compose.runOnIdle { assertEquals(1, loads) }
        loading = false
        compose.runOnIdle { assertEquals(2, loads) }
    }

    @Test
    fun `a larger threshold loads sooner`() {
        var loads = 0
        setList(hasMore = true, loading = false, threshold = 5) { loads++ }
        compose.runOnIdle { assertEquals(1, loads) }
    }

    @Test
    fun `load more stays quiet when nothing more is left`() {
        var loads = 0
        setList(hasMore = false, loading = false, threshold = 9) { loads++ }
        compose.runOnIdle { assertEquals(0, loads) }
    }

    @Test
    fun `load more stays quiet while a page loads`() {
        var loads = 0
        setList(hasMore = true, loading = true, threshold = 9) { loads++ }
        compose.runOnIdle { assertEquals(0, loads) }
    }

    @Test
    fun `an empty list asks for its first page unless items are required`() {
        var loads = 0
        setList(hasMore = true, loading = false, threshold = 2, rows = 0) { loads++ }
        compose.runOnIdle { assertEquals(1, loads) }
    }

    @Test
    fun `an empty list asks for nothing when items are required`() {
        var loads = 0
        setList(hasMore = true, loading = false, threshold = 2, requireItems = true, rows = 0) { loads++ }
        compose.runOnIdle { assertEquals(0, loads) }
    }

    @Test
    fun `footer shows a spinner while loading`() {
        compose.setContent { ListFooter(loadingMore = true, endMessage = "That is all") }
        compose.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText("That is all").assertDoesNotExist()
    }

    @Test
    fun `footer shows the end message when idle`() {
        compose.setContent { ListFooter(loadingMore = false, endMessage = "That is all") }
        compose.onNodeWithText("That is all").assertIsDisplayed()
    }

    @Test
    fun `footer is empty when idle and no end message is given`() {
        compose.setContent { ListFooter(loadingMore = false) }
        compose.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
    }

    @Test
    fun `unread dot carries its description`() {
        compose.setContent { UnreadDot() }
        compose.onNodeWithContentDescription("Unread posts").assertIsDisplayed()
    }

    @Test
    fun `unread dot takes another description`() {
        compose.setContent { UnreadDot(description = "Unread messages") }
        compose.onNodeWithContentDescription("Unread messages").assertIsDisplayed()
    }
}
