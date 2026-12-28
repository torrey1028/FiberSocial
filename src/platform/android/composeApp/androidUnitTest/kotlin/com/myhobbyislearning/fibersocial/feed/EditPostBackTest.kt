package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.UiStrings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Pins what closing the full-screen post editor leaves behind: the reply draft typed before
 * the editor opened comes back, and system Back closes only the editor, not the topic.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp")
class EditPostBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topic = FeedItem(
        id = TopicId(10L), groupId = GroupId(1L), groupName = "G", lastPostAt = null,
        author = RavelryUser(username = Username("someone")), title = "T",
        bodySummary = "", postCount = 1,
    )

    private var topicBackCount = 0

    private fun show() {
        val post = Post(
            id = 1L, bodyHtml = "<p>mine</p>", body = "mine", editable = true,
            user = RavelryUser(username = Username("me")),
        )
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(listOf(post)),
                onBack = { topicBackCount++ },
                onVote = { _, _ -> },
                currentUsername = Username("me"),
            )
        }
    }

    private fun pressSystemBack() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Test
    fun `a reply draft typed before editing is still there after the editor closes`() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("my unsent reply")

        compose.onNodeWithContentDescription(UiStrings.EDIT_POST).performClick()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertExists()
        compose.onNodeWithContentDescription(UiStrings.BACK).performClick()

        compose.onNodeWithTag(EDIT_FIELD_TAG).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertTextContains("my unsent reply")
    }

    @Test
    fun `system back closes the editor and keeps the user on the topic`() {
        show()
        compose.onNodeWithContentDescription(UiStrings.EDIT_POST).performClick()
        compose.onNodeWithTag(EDIT_FIELD_TAG).assertExists()

        pressSystemBack()

        compose.onNodeWithTag(EDIT_FIELD_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription(UiStrings.EDIT_POST).assertExists()
        assertEquals(0, topicBackCount, "Back left the topic")

        // A second Back, now on the topic, does leave it.
        pressSystemBack()
        assertEquals(1, topicBackCount)
    }
}
