package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** A topic with no creator shows the unknown-user label, not a link to the "unknown" account. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TopicDetailUnknownAuthorTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a topic with no creator shows the unknown user label and no at unknown link`() {
        val topic = FeedItem(
            id = TopicId(1L),
            groupId = GroupId(2L),
            groupName = "Test Group",
            lastPostAt = null,
            author = RavelryUser(username = UNKNOWN_AUTHOR_USERNAME),
            title = "A topic",
            bodySummary = "",
            postCount = 0,
            unreadCount = 0,
            firstUnreadPostNumber = null,
        )
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(posts = emptyList()),
                onBack = {},
                onVote = { _, _ -> },
            )
        }
        compose.onNodeWithText(UiStrings.UNKNOWN_USER_LABEL).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("@unknown").fetchSemanticsNodes().size)
    }
}
