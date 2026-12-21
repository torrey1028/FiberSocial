package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
class TopicDetailScreenBackTest {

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
        postCount = 0,
    )

    @Test
    fun `system back press invokes onBack instead of finishing the activity`() {
        var backCount = 0
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loading,
                onBack = { backCount++ },
                onVote = { _, _ -> },
            )
        }

        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }

        compose.runOnIdle {
            assertEquals(1, backCount)
            assertFalse(compose.activity.isFinishing)
        }
    }
}
