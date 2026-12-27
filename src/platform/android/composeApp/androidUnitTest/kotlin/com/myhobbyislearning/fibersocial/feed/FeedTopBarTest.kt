package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The feed top bar layout: group badge + name on the left, drawer nav icon (issue #207). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FeedTopBarTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val group = Group(id = GroupId(10L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L))

    @Test
    fun `shows the group name and its badge`() {
        compose.setContent { FeedTopBar(title = "KAL Hub", selectedGroup = group, onOpenDrawer = {}) }

        compose.onNodeWithText("KAL Hub").assertIsDisplayed()
        // The group has no badge image, so its monogram stands in.
        compose.onNodeWithTag("GroupBadgeMonogram").assertIsDisplayed()
    }

    @Test
    fun `the navigation icon opens the drawer`() {
        var opened = 0
        compose.setContent { FeedTopBar(title = "KAL Hub", selectedGroup = group, onOpenDrawer = { opened++ }) }

        compose.onNodeWithContentDescription("Select group").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `shows no badge when no group is selected`() {
        compose.setContent { FeedTopBar(title = "FiberSocial", selectedGroup = null, onOpenDrawer = {}) }

        compose.onNodeWithText("FiberSocial").assertIsDisplayed()
        compose.onNodeWithTag("GroupBadgeMonogram").assertDoesNotExist()
        compose.onNodeWithTag("GroupBadgeImage").assertDoesNotExist()
    }

    @Test
    fun `the filter button asks to open the sheet`() {
        var opened = 0
        compose.setContent {
            FeedTopBar(
                title = "KAL Hub",
                selectedGroup = group,
                onOpenDrawer = {},
                filterSort = feedFilterSort(showUnreadOnly = false),
                onOpenFilterSheet = { opened++ },
            )
        }

        compose.onNodeWithContentDescription("Filter and sort. Tap to change.").performClick()

        assertEquals(1, opened)
    }

    @Test
    fun `the icon's description names an active unread filter`() {
        compose.setContent {
            FeedTopBar(
                title = "KAL Hub",
                selectedGroup = group,
                onOpenDrawer = {},
                filterSort = feedFilterSort(showUnreadOnly = true),
            )
        }

        compose.onNodeWithContentDescription("Filter and sort: Unread only. Tap to change.")
            .assertIsDisplayed()
    }

    /**
     * Issue #369: the Messages destination reuses this top bar, but the unread filter acts on
     * the topic feed Messages has replaced — showing it there would offer a dead control.
     */
    @Test
    fun `the filter is hidden when showFilter is off`() {
        compose.setContent {
            FeedTopBar(
                title = "Messages",
                selectedGroup = null,
                onOpenDrawer = {},
                showFilter = false,
            )
        }

        compose.onNodeWithText("Messages").assertIsDisplayed()
        compose.onNodeWithContentDescription("Filter and sort. Tap to change.")
            .assertDoesNotExist()
    }
}
