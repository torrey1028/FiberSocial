package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/**
 * Jump paths that must load pages first (issue #205): the screen asks for pages, shows the
 * busy state, and lands once the load settles.
 */
@RunWith(RobolectricTestRunner::class)
class TopicDetailScreenDeepJumpTest {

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
        postCount = 300,
        unreadCount = 250,
        firstUnreadPostNumber = 200,
    )

    private fun posts(count: Int) = (1..count.toLong()).map { id ->
        Post(id = id, bodyHtml = "<p>post $id</p>", user = RavelryUser(username = Username("a")))
    }

    private fun openJumpMenu() {
        compose.onNodeWithContentDescription("Jump").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `last read waits for the load then lands on the target and marks it read`() {
        var state by mutableStateOf<TopicDetailState>(TopicDetailState.Loaded(posts = posts(50), hasMore = true))
        val loadRequests = mutableListOf<Int>()
        var markedTo: Int? = null
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = state,
                onBack = {},
                onVote = { _, _ -> },
                onLoadUntil = {
                    loadRequests += it
                    // The view model flags the load at once; the screen waits for it to clear.
                    state = TopicDetailState.Loaded(posts = posts(50), hasMore = true, isLoadingMore = true)
                },
                onMarkRead = { markedTo = it },
            )
        }

        openJumpMenu()
        compose.onNodeWithText("Jump to last read").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf(200), loadRequests) }

        compose.runOnUiThread {
            state = TopicDetailState.Loaded(posts = posts(300), hasMore = false, isLoadingMore = false)
        }
        compose.waitForIdle()
        compose.onNodeWithText("post 200").assertIsDisplayed()

        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(200, markedTo) }
    }

    @Test
    fun `newest asks to load to the true end then lands on the last post`() {
        var state by mutableStateOf<TopicDetailState>(TopicDetailState.Loaded(posts = posts(50), hasMore = true))
        val loadRequests = mutableListOf<Int>()
        var markedTo: Int? = null
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = state,
                onBack = {},
                onVote = { _, _ -> },
                onLoadUntil = {
                    loadRequests += it
                    // The view model flags the load at once; the screen waits for it to clear.
                    state = TopicDetailState.Loaded(posts = posts(50), hasMore = true, isLoadingMore = true)
                },
                onMarkRead = { markedTo = it },
            )
        }

        openJumpMenu()
        compose.onNodeWithText("Jump to newest").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf(Int.MAX_VALUE), loadRequests) }

        compose.runOnUiThread {
            state = TopicDetailState.Loaded(posts = posts(300), hasMore = false, isLoadingMore = false)
        }
        compose.waitForIdle()
        compose.onNodeWithText("post 300").assertIsDisplayed()

        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(300, markedTo) }
    }
}
