package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [TopicJumpState] on a real list: the guards, the busy flags and the read-marker tracker. */
@RunWith(RobolectricTestRunner::class)
class TopicJumpStateTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topic = FeedItem(
        id = TopicId(1L),
        groupId = GroupId(2L),
        groupName = "Test Group",
        lastPostAt = null,
        author = RavelryUser(username = Username("tester")),
        title = "A topic",
        bodySummary = "",
        postCount = POSTS,
        unreadCount = 20,
        firstUnreadPostNumber = 80,
    )

    private lateinit var jump: TopicJumpState
    private lateinit var listState: LazyListState
    private lateinit var scope: CoroutineScope
    private val loadRequests = mutableListOf<Int>()

    private fun setContent(
        hasMore: Boolean,
        isLoadingMore: Boolean,
        loadedPosts: Int = POSTS,
        hasMoreSource: State<Boolean>? = null,
    ) {
        compose.setContent {
            listState = rememberLazyListState()
            scope = rememberCoroutineScope()
            jump = rememberTopicJumpState(
                listState = listState,
                topic = topic,
                loaded = TopicDetailState.Loaded(
                    posts = (1..loadedPosts.toLong()).map { Post(id = it, bodyHtml = "<p>$it</p>") },
                    hasMore = hasMoreSource?.value ?: hasMore,
                    isLoadingMore = isLoadingMore,
                ),
                onLoadUntil = { loadRequests += it },
            )
            LazyColumn(state = listState, modifier = Modifier.height(300.dp)) {
                items(loadedPosts) { Text("item $it", modifier = Modifier.height(50.dp)) }
            }
        }
    }

    @Test
    fun `a second jump to last read while one waits for pages asks for no more`() {
        // Fewer posts are loaded than the jump target, so the jump must ask for pages.
        setContent(hasMore = true, isLoadingMore = true, loadedPosts = 50)

        compose.runOnUiThread {
            jump.jumpToLastRead()
            jump.jumpToLastRead()
        }

        compose.runOnIdle {
            assertEquals(1, loadRequests.size)
            assertTrue(jump.pendingJump)
            assertTrue(jump.isBusy)
        }
    }

    @Test
    fun `a second jump to newest while one waits for pages asks for no more`() {
        // Fewer posts are loaded than the jump target, so the jump must ask for pages.
        setContent(hasMore = true, isLoadingMore = true, loadedPosts = 50)

        compose.runOnUiThread {
            jump.jumpToNewest()
            jump.jumpToNewest()
        }

        compose.runOnIdle {
            assertEquals(listOf(Int.MAX_VALUE), loadRequests)
            assertTrue(jump.pendingJumpToNewest)
        }
    }

    @Test
    fun `a jump is ignored while another scroll runs and the tracker ignores that scroll`() {
        // All posts are loaded and more exist: the last-read jump scrolls at once, while a
        // jump to newest would have to load first. Only the isJumping guard stops that load.
        setContent(hasMore = true, isLoadingMore = false)
        compose.mainClock.autoAdvance = false

        val seenBefore = jump.furthestSeen
        compose.runOnUiThread { jump.jumpToLastRead() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertTrue(jump.isJumping)
            // The other destination must not start a second scroll or a load.
            jump.jumpToNewest()
            assertFalse(jump.pendingJumpToNewest)
            assertEquals(emptyList(), loadRequests)
            // The scroll shows posts the reader has not read; the tracker must not count them.
            assertEquals(seenBefore, jump.furthestSeen)
        }

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(jump.isJumping)
            assertTrue(jump.furthestSeen > seenBefore)
        }
    }

    @Test
    fun `a jump to last read is ignored while a jump to newest scrolls even when it would load`() {
        // The last-read target (80) is past the 50 loaded posts, so once more pages exist
        // jumpToLastRead would plan a load. Only the isJumping guard stops it.
        val hasMore = mutableStateOf(false)
        setContent(hasMore = false, isLoadingMore = false, loadedPosts = 50, hasMoreSource = hasMore)
        compose.mainClock.autoAdvance = false

        // Nothing more to load: the jump to newest scrolls at once, and the scroll runs for frames.
        compose.runOnUiThread { jump.jumpToNewest() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(jump.isJumping) }
        // More pages appear while it runs.
        hasMore.value = true
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertTrue(jump.isJumping)
            jump.jumpToLastRead()
            assertFalse(jump.pendingJump)
            assertEquals(emptyList(), loadRequests)
        }
    }

    @Test
    fun `isJumping resets when a competing scroll cancels the jump`() {
        setContent(hasMore = false, isLoadingMore = false)
        compose.mainClock.autoAdvance = false

        compose.runOnUiThread { jump.jumpToNewest() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(jump.isJumping) }

        // A scroll on the same list takes the mutex and cancels the running jump.
        compose.runOnUiThread { scope.launch { listState.scrollToItem(0) } }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.runOnIdle {
            assertFalse(jump.isJumping)
            assertFalse(jump.isBusy)
        }
    }

    @Test
    fun `marking all as read hides the jump to last read button`() {
        setContent(hasMore = false, isLoadingMore = false)
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(jump.showJump) }

        compose.runOnUiThread { jump.markedAllRead = true }

        compose.runOnIdle { assertFalse(jump.showJump) }
    }

    private companion object {
        const val POSTS = 100
    }
}
