package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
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
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/**
 * Pins the layout of the post editor. In v1.0.2 the editor was a bar docked at the bottom of
 * the topic whose `imePadding` sat inside its surface: the field was a four-line box at the
 * top of a keyboard-high block, close to the status bar, so the text selection toolbar
 * (which opens above the selection) went under it. The editor is now a full screen under
 * the top bar, so the field fills the space and starts below the top bar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp")
class EditPostLayoutTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topic = FeedItem(
        id = TopicId(10L), groupId = GroupId(1L), groupName = "G", lastPostAt = null,
        author = RavelryUser(username = Username("someone")), title = "T",
        bodySummary = "", postCount = 1,
    )

    private fun openEditor(body: String) {
        val post = Post(
            id = 1L, bodyHtml = "<p>mine</p>", body = body, editable = true,
            user = RavelryUser(username = Username("me")),
        )
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(listOf(post)),
                onBack = {},
                onVote = { _, _ -> },
                currentUsername = Username("me"),
            )
        }
        compose.onNodeWithContentDescription("Edit post").performClick()
    }

    @Test
    fun `the edit field fills the screen below the top bar`() {
        openEditor("short text")

        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val field = compose.onNodeWithTag(EDIT_FIELD_TAG).getUnclippedBoundsInRoot()
        val save = compose.onNodeWithContentDescription("Save edit").getUnclippedBoundsInRoot()

        compose.onNodeWithTag(EDIT_FIELD_TAG).assertIsDisplayed()
        // Below the top bar that holds Save (a docked bar would put the field high with the
        // thread cut off; the top bar sits under the status bar, so the field does too).
        assertTrue(field.top >= save.bottom, "field ${field.top} starts above the top bar ${save.bottom}")
        // Fills most of the height instead of the four lines it had.
        assertTrue(
            field.height > root.height * 0.6f,
            "field is ${field.height} of a ${root.height} screen",
        )
        assertTrue(field.height > 300.dp, "field is only ${field.height} high")
        assertTrue(field.bottom <= root.bottom, "field runs past the screen")
    }

    @Test
    fun `a long post keeps the field inside the screen`() {
        openEditor("A long line of text that wraps. ".repeat(80))

        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val field = compose.onNodeWithTag(EDIT_FIELD_TAG).getUnclippedBoundsInRoot()

        assertTrue(field.bottom <= root.bottom, "field ${field.bottom} runs past ${root.bottom}")
        assertTrue(field.height > root.height * 0.6f, "field is ${field.height} of ${root.height}")
    }
}
