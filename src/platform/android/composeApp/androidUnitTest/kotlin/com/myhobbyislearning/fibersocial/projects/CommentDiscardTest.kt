package com.myhobbyislearning.fibersocial.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** Back from the project page asks before it throws away a typed comment. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CommentDiscardTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val link = ProjectLink(Username("yarnie"), "autumn-socks")
    private val project = ProjectDetail(
        id = 7L, name = "Autumn Socks", permalink = "autumn-socks", statusName = "In progress",
    )
    private var backs = 0

    private var postState by mutableStateOf<CommentPostState>(CommentPostState.Idle)

    private fun show() {
        compose.setContent {
            ProjectPageScreen(
                state = ProjectPageState.Loaded(link, project),
                commentsState = ProjectCommentsState.Loaded(emptyList()),
                postState = postState,
                onBack = { backs++ },
                onRetry = {},
                onPostComment = {},
                onPostErrorShown = {},
            )
        }
    }

    private fun pressSystemBack() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun typeComment(text: String) =
        compose.onNodeWithText("Add a comment…").performTextInput(text)

    @Test
    fun `system back with a comment draft asks before leaving`() {
        show()
        typeComment("nice socks")
        pressSystemBack()
        compose.onNodeWithTag("CommentDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `the arrow with a comment draft asks before leaving`() {
        show()
        typeComment("nice socks")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("CommentDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `keep editing keeps the comment text`() {
        show()
        typeComment("nice socks")
        pressSystemBack()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag("CommentDiscardConfirm").assertDoesNotExist()
        compose.onNodeWithText("nice socks").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `discard leaves the project page`() {
        show()
        typeComment("nice socks")
        pressSystemBack()
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `back with a comment that is being sent does not ask`() {
        show()
        typeComment("on its way")
        postState = CommentPostState.Sending
        compose.waitForIdle()
        pressSystemBack()
        compose.onNodeWithTag("CommentDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `back after a failed comment keeps asking`() {
        show()
        typeComment("not posted")
        postState = CommentPostState.Error("no network")
        compose.waitForIdle()
        pressSystemBack()
        compose.onNodeWithTag("CommentDiscardConfirm").assertIsDisplayed()
        assertEquals(0, backs)
    }

    @Test
    fun `back after a posted comment leaves at once`() {
        show()
        typeComment("posted")
        postState = CommentPostState.Posted
        compose.waitForIdle()
        pressSystemBack()
        compose.onNodeWithTag("CommentDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test
    fun `back with a blank comment leaves at once`() {
        show()
        typeComment("   ")
        pressSystemBack()
        compose.onNodeWithTag("CommentDiscardConfirm").assertDoesNotExist()
        assertEquals(1, backs)
    }
}
