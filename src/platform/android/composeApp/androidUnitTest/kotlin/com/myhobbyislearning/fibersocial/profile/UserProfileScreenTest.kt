package com.myhobbyislearning.fibersocial.profile

import com.myhobbyislearning.fibersocial.debug.DebugFlags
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
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.projects.ProjectLink
import com.myhobbyislearning.fibersocial.projects.ProjectPhoto
import com.myhobbyislearning.fibersocial.projects.ProjectSummary
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserProfileScreenTest {
    // The feature flags follow DebugFlags, which each app seeds at startup; a unit test is a debug build.
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)


    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val profile = UserProfile(
        id = 9, username = Username("yarnie"), firstName = "Yarnie", location = "Seattle",
        aboutHtml = "<p>I knit socks</p>",
    )
    private val kalHub = Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42))
    private val withPhoto = ProjectSummary(
        id = 1, name = "Autumn Socks", permalink = "autumn-socks",
        firstPhoto = ProjectPhoto(id = 901, mediumUrl = "https://img/m.jpg"),
    )
    private val noPhoto = ProjectSummary(id = 2, name = "Cabled Hat", permalink = "cabled-hat")

    @Test
    fun `hidden state renders nothing`() {
        compose.setContent { UserProfileScreen(UserProfileState.Hidden, onBack = {}, onRetry = {}) }
        compose.onNodeWithText("Projects").assertDoesNotExist()
    }

    @Test
    fun `loaded state shows the header, projects, and groups`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, listOf(withPhoto, noPhoto), listOf(kalHub)),
                onBack = {}, onRetry = {},
            )
        }
        compose.onNodeWithText("Yarnie").assertIsDisplayed()
        compose.onNodeWithText("Seattle").assertExists()
        compose.onNodeWithText("I knit socks").assertExists()
        compose.onNodeWithText("Projects").assertExists()
        compose.onNodeWithText("Groups").assertExists()
        compose.onNodeWithText("KAL Hub").assertExists()
        // The photoless project renders its name on the placeholder tile.
        compose.onNodeWithText("Cabled Hat").assertExists()
    }

    @Test
    fun `tapping a project invokes onOpenProject with an in-app project link`() {
        var opened: ProjectLink? = null
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, listOf(withPhoto), emptyList()),
                onBack = {}, onRetry = {}, onOpenProject = { opened = it },
            )
        }
        compose.onNodeWithContentDescription("Autumn Socks").performClick()
        compose.runOnIdle { assertEquals(ProjectLink(Username("yarnie"), "autumn-socks"), opened) }
    }

    @Test
    fun `tapping a group invokes onGroupClick`() {
        var clicked: Group? = null
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), listOf(kalHub)),
                onBack = {}, onRetry = {}, onGroupClick = { clicked = it },
            )
        }
        compose.onNodeWithText("KAL Hub").performClick()
        compose.runOnIdle { assertEquals(kalHub, clicked) }
    }

    @Test
    fun `empty projects and groups shows the empty note`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {},
            )
        }
        compose.onNodeWithText("No public projects or groups to show.").assertExists()
    }

    @Test
    fun `error state offers retry`() {
        var retries = 0
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Error(Username("yarnie"), "private profile"),
                onBack = {}, onRetry = { retries++ },
            )
        }
        compose.onNodeWithText("private profile").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    // --- "Send message" action (issue #373) ---

    @Test
    fun `loaded state offers send message when viewing someone else`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
            )
        }
        compose.onNodeWithText("Send message").assertIsDisplayed()
    }

    @Test
    fun `tapping send message invokes onSendMessage with the profile username`() {
        var messaged: Username? = null
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {},
                onSendMessage = { messaged = it },
                currentUsername = Username("someoneelse"),
            )
        }
        compose.onNodeWithText("Send message").performClick()
        // The handle, never the display name — it is what create.json addresses.
        compose.runOnIdle { assertEquals(Username("yarnie"), messaged) }
    }

    @Test
    fun `send message is absent on your own profile`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("yarnie"),
            )
        }
        compose.onNodeWithText("Send message").assertDoesNotExist()
    }

    @Test
    fun `send message is absent when your own username differs only in case`() {
        // Ravelry handles are case-insensitive, so a casing mismatch between the feed's
        // resolved user and the profile fetch must not resurrect the action.
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("YarNie"),
            )
        }
        compose.onNodeWithText("Send message").assertDoesNotExist()
    }

    @Test
    fun `send message is absent while the current user is still unknown`() {
        // currentUsername defaults to null (feed not yet loaded); hiding beats risking an
        // offer to message yourself.
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {},
            )
        }
        compose.onNodeWithText("Send message").assertDoesNotExist()
    }

    @Test
    fun `send message is absent in the loading and error states`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Error(Username("yarnie"), "private profile"),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
            )
        }
        compose.onNodeWithText("Send message").assertDoesNotExist()
    }

    @Test
    fun `back arrow invokes onBack`() {
        var backs = 0
        compose.setContent {
            UserProfileScreen(UserProfileState.Loading(Username("yarnie")), onBack = { backs++ }, onRetry = {})
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    // --- Block/unblock a user (issue #410) ---

    @Test
    fun `loaded state offers block when viewing someone else`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
            )
        }
        compose.onNodeWithText("Block").assertIsDisplayed()
    }

    @Test
    fun `block is absent on your own profile`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("yarnie"),
            )
        }
        compose.onNodeWithText("Block").assertDoesNotExist()
    }

    @Test
    fun `tapping block opens a confirmation dialog naming the profile owner`() {
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
            )
        }
        compose.onNodeWithText("Block").performClick()
        compose.onNodeWithText("Block @yarnie?").assertIsDisplayed()
    }

    @Test
    fun `confirming the block dialog invokes onBlockUser`() {
        var blocked: Boolean? = null
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
                onBlockUser = { notify -> blocked = notify },
            )
        }
        compose.onNodeWithText("Block").performClick()
        // Tagged: the row's own "Block" button stays in the tree behind the dialog, so a
        // second onNodeWithText("Block") here would match both and fail as ambiguous.
        compose.onNodeWithTag("ConfirmBlockUser").performClick()
        compose.runOnIdle { assertEquals(false, blocked) }
    }

    @Test
    fun `canceling the block dialog does not invoke onBlockUser`() {
        var invoked = false
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
                onBlockUser = { invoked = true },
            )
        }
        compose.onNodeWithText("Block").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Block @yarnie?").assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, invoked) }
    }

    @Test
    fun `when already blocked the action reads Unblock and needs no confirmation`() {
        var unblocked = false
        compose.setContent {
            UserProfileScreen(
                UserProfileState.Loaded(profile, emptyList(), emptyList()),
                onBack = {}, onRetry = {}, currentUsername = Username("someoneelse"),
                isBlocked = true,
                onUnblockUser = { unblocked = true },
            )
        }
        compose.onNodeWithText("Block").assertDoesNotExist()
        compose.onNodeWithText("Unblock").performClick()
        compose.runOnIdle { assertEquals(true, unblocked) }
    }
}
