package com.myhobbyislearning.fibersocial.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {
    // The feature flags follow DebugFlags, which each app seeds at startup; a unit test is a debug build.
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val user = RavelryUser(username = Username("knitwit"))

    @Test
    fun `shows the signed-in username`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {})
        }
        compose.onNodeWithText("knitwit").assertIsDisplayed()
        compose.onNodeWithText("Sign out").assertIsDisplayed()
    }

    @Test
    fun `tapping sign out opens a confirmation dialog without signing out yet`() {
        // Issue #262: a single tap must not sign out directly — it's the only other
        // tappable row on this screen and has no undo.
        var signOuts = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = { signOuts++ })
        }
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Sign out of FiberSocial?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, signOuts) }
    }

    @Test
    fun `confirming the sign out dialog invokes onSignOut`() {
        var signOuts = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = { signOuts++ })
        }
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithTag("ConfirmSignOut").performClick()
        compose.runOnIdle { assertEquals(1, signOuts) }
        compose.onNodeWithText("Sign out of FiberSocial?").assertDoesNotExist()
    }

    @Test
    fun `tapping sign out and erase settings asks first and then invokes only onSignOutAndErase`() {
        var signOuts = 0
        var erases = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = { signOuts++ }, onSignOutAndErase = { erases++ })
        }
        compose.onNodeWithText("Sign out and erase settings").performScrollTo().performClick()
        compose.onNodeWithText("Sign out and erase settings?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, erases) }

        compose.onNodeWithTag("ConfirmSignOutAndErase").performClick()

        compose.runOnIdle {
            assertEquals(1, erases)
            assertEquals(0, signOuts)
        }
        compose.onNodeWithText("Sign out and erase settings?").assertDoesNotExist()
    }

    @Test
    fun `sign out and erase settings is off while no account is selected`() {
        var erases = 0
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                onSignOutAndErase = { erases++ }, signOutAndEraseEnabled = false,
            )
        }
        compose.onNodeWithText("Sign out and erase settings").performScrollTo().assertIsNotEnabled().performClick()

        compose.onNodeWithText("Sign out and erase settings?").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, erases) }
    }

    @Test
    fun `canceling the sign out and erase dialog erases nothing`() {
        var erases = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onSignOutAndErase = { erases++ })
        }
        compose.onNodeWithText("Sign out and erase settings").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()

        compose.runOnIdle { assertEquals(0, erases) }
        compose.onNodeWithText("Sign out and erase settings?").assertDoesNotExist()
    }

    @Test
    fun `the sign out dialog says that the settings stay`() {
        compose.setContent { SettingsScreen(user = user, onBack = {}, onSignOut = {}) }
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Your settings stay on this device", substring = true).assertIsDisplayed()
    }

    @Test
    fun `canceling the sign out dialog does not sign out`() {
        var signOuts = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = { signOuts++ })
        }
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, signOuts) }
        compose.onNodeWithText("Sign out of FiberSocial?").assertDoesNotExist()
    }

    @Test
    fun `system back press while the sign out dialog is open does not navigate out of Settings`() {
        // Regression: BackHandler(onBack = onBack) covering the whole screen was still
        // enabled while the dialog was up, so a back press invoked onBack directly —
        // navigating out of Settings with the confirmation dialog left dangling open over
        // whatever screen came next, instead of the back press being reserved for the
        // dialog (whose own dismiss-on-back is a framework/library concern, not something
        // this composable's own BackHandler should also be racing to handle).
        var signOuts = 0
        var backs = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = { backs++ }, onSignOut = { signOuts++ })
        }
        compose.onNodeWithText("Sign out").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertEquals(0, signOuts)
            assertEquals(0, backs)
        }
    }

    @Test
    fun `top-bar back arrow invokes onBack`() {
        var backs = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = { backs++ }, onSignOut = {})
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `system back press invokes onBack`() {
        var backs = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = { backs++ }, onSignOut = {})
        }
        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test
    fun `a line about late reminders and a button show while exact alarms are not allowed`() {
        var opened = 0
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {}, pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                exactAlarmAccess = ExactAlarmAccess(blocked = true, openSettings = { opened++ }),
            )
        }
        compose.onNodeWithText("Reminders may arrive", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open alarm settings").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun `no line about late reminders shows while event reminders are off`() {
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {}, pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                eventRemindersEnabled = false,
                exactAlarmAccess = ExactAlarmAccess(blocked = true, openSettings = {}),
            )
        }
        compose.onNodeWithText("Reminders may arrive", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Open alarm settings").assertDoesNotExist()
    }

    @Test
    fun `no line about late reminders shows while exact alarms are allowed`() {
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {}, pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                exactAlarmAccess = ExactAlarmAccess(blocked = false, openSettings = {}),
            )
        }
        compose.onNodeWithText("Reminders may arrive", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Open alarm settings").assertDoesNotExist()
    }

    @Test
    fun `poll interval row is hidden while loading`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, pollCadence = null)
        }
        compose.onNodeWithText("Check for new events").assertDoesNotExist()
    }

    @Test
    fun `poll interval row shows the current cadence`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, pollCadence = PollCadence.A_FEW_TIMES_A_DAY)
        }
        compose.onNodeWithText("Check for new events").assertIsDisplayed()
        compose.onNodeWithText("A few times a day").assertIsDisplayed()
    }

    @Test
    fun `choosing a cadence from the dialog invokes the callback and closes it`() {
        var selected: PollCadence? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                onPollCadenceSelected = { selected = it },
            )
        }
        compose.onNodeWithText("Check for new events").performClick()
        compose.onNodeWithText("Hourly").performClick()
        compose.runOnIdle { assertEquals(PollCadence.HOURLY, selected) }
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun `cancel dismisses the dialog without selecting`() {
        var selected: PollCadence? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                onPollCadenceSelected = { selected = it },
            )
        }
        compose.onNodeWithText("Check for new events").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(null, selected) }
    }

    @Test
    fun `blocked users row is always shown and invokes its handler`() {
        var opened = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onOpenBlockedUsers = { opened++ })
        }
        compose.onNodeWithText("Blocked users").assertIsDisplayed()
        compose.onNodeWithText("Blocked users").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun `about row is always shown and invokes its handler`() {
        var opened = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onOpenAbout = { opened++ })
        }
        compose.onNodeWithText("About FiberSocial").assertIsDisplayed()
        compose.onNodeWithText("About FiberSocial").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun `debug panel row is hidden when no handler is provided`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {})
        }
        compose.onNodeWithText("Debug panel").assertDoesNotExist()
    }

    @Test
    fun `debug panel row shows and invokes its handler on debug builds`() {
        var opened = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onOpenDebugPanel = { opened++ })
        }
        compose.onNodeWithText("Debug panel").assertIsDisplayed()
        compose.onNodeWithText("Debug panel").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun `theme row is hidden while loading`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, themeMode = null)
        }
        compose.onNodeWithText("App theme").assertDoesNotExist()
    }

    @Test
    fun `theme row shows the current mode`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, themeMode = ThemeMode.SYSTEM)
        }
        compose.onNodeWithText("App theme").assertIsDisplayed()
        compose.onNodeWithText("Follow system").assertIsDisplayed()
    }

    @Test
    fun `choosing a theme from the dialog invokes the callback and closes it`() {
        var selected: ThemeMode? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                themeMode = ThemeMode.SYSTEM,
                onThemeModeSelected = { selected = it },
            )
        }
        compose.onNodeWithText("App theme").performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.runOnIdle { assertEquals(ThemeMode.DARK, selected) }
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun `cancel dismisses the theme dialog without selecting`() {
        var selected: ThemeMode? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                themeMode = ThemeMode.LIGHT,
                onThemeModeSelected = { selected = it },
            )
        }
        compose.onNodeWithText("App theme").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(null, selected) }
    }

    @Test
    fun `notification kind toggles are hidden while settings load`() {
        // They share the cadence row's loaded-settings gate, so a null cadence hides them.
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, pollCadence = null)
        }
        compose.onNodeWithText("Event reminders").assertDoesNotExist()
        compose.onNodeWithText("New group events").assertDoesNotExist()
        compose.onNodeWithText("Replies to your topics").assertDoesNotExist()
        compose.onNodeWithText("New messages").assertDoesNotExist()
        compose.onNodeWithText("Chat messages").assertDoesNotExist()
    }

    @Test
    fun `notification kind toggles show once settings load`() {
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
            )
        }
        compose.onNodeWithText("Event reminders").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("New group events").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Replies to your topics").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("New messages").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("New posts in subscribed groups").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `toggling group posts invokes its callback with the flipped value`() {
        var groupPosts: Boolean? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                groupPostsEnabled = true,
                onGroupPostsEnabledChange = { groupPosts = it },
            )
        }
        compose.onNodeWithText("New posts in subscribed groups").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, groupPosts) }
    }

    @Test
    fun `the group posts row reflects a disabled setting`() {
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                groupPostsEnabled = false,
            )
        }
        compose.onNodeWithText("New posts in subscribed groups").assertIsOff()
    }

    @Test
    fun `toggling chat messages invokes its callback with the flipped value`() {
        var chat: Boolean? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                chatMessagesEnabled = true,
                onChatMessagesEnabledChange = { chat = it },
            )
        }
        compose.onNodeWithText("Chat messages").performScrollTo()
        compose.onNodeWithText("Lines in a chat room you joined").assertIsDisplayed()
        compose.onNodeWithText("Chat messages").performClick()
        compose.runOnIdle { assertEquals(false, chat) }
    }

    @Test
    fun `the chat messages row reflects a disabled setting`() {
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                chatMessagesEnabled = false,
            )
        }
        compose.onNodeWithText("Chat messages").performScrollTo().assertIsOff()
    }

    @Test
    fun `toggling a notification kind invokes its callback with the flipped value`() {
        var replies: Boolean? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                topicRepliesEnabled = true,
                onTopicRepliesEnabledChange = { replies = it },
            )
        }
        compose.onNodeWithText("Replies to your topics").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, replies) }
    }

    @Test
    fun `toggling new messages invokes its callback with the flipped value`() {
        var messages: Boolean? = null
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                newMessagesEnabled = true,
                onNewMessagesEnabledChange = { messages = it },
            )
        }
        compose.onNodeWithText("New messages").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, messages) }
    }

    @Test
    fun `the new messages row reflects a disabled setting`() {
        compose.setContent {
            SettingsScreen(
                user = user, onBack = {}, onSignOut = {},
                pollCadence = PollCadence.A_FEW_TIMES_A_DAY,
                newMessagesEnabled = false,
            )
        }
        compose.onNodeWithText("New messages").performScrollTo().assertIsOff()
    }

    // App Store guideline 5.1.1(v) — the rejection of 1.0 (3001) on 2026-08-07. The row
    // has to exist unconditionally: a reviewer following the "navigate to the account
    // deletion option" step will not supply any optional handler to make it appear.
    @Test
    fun `delete account row is always shown`() {
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {})
        }
        compose.onNodeWithText("Delete account").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `tapping delete account opens a confirmation dialog without leaving the app yet`() {
        var deletes = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onDeleteAccount = { deletes++ })
        }
        compose.onNodeWithText("Delete account").performScrollTo().performClick()
        compose.onNodeWithText("Delete your Ravelry account?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, deletes) }
    }

    @Test
    fun `confirming delete account invokes its handler`() {
        var deletes = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onDeleteAccount = { deletes++ })
        }
        compose.onNodeWithText("Delete account").performScrollTo().performClick()
        compose.onNodeWithTag("ConfirmDeleteAccount").performClick()
        compose.runOnIdle { assertEquals(1, deletes) }
    }

    @Test
    fun `cancelling the delete account dialog leaves the account alone`() {
        var deletes = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = {}, onSignOut = {}, onDeleteAccount = { deletes++ })
        }
        compose.onNodeWithText("Delete account").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, deletes) }
        compose.onNodeWithText("Delete your Ravelry account?").assertDoesNotExist()
    }

    @Test
    fun `back is consumed by the delete account dialog rather than leaving settings`() {
        // Same trap the sign-out dialog covers: without the BackHandler guard, back
        // navigates out of Settings and leaves the dialog dangling over the feed.
        var backs = 0
        compose.setContent {
            SettingsScreen(user = user, onBack = { backs++ }, onSignOut = {})
        }
        compose.onNodeWithText("Delete account").performScrollTo().performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(0, backs) }
    }
}
