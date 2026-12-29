package com.myhobbyislearning.fibersocial.feed.routes

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsRouteTest {
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(
        settings: NotificationSettings?,
        updates: MutableList<(NotificationSettings) -> NotificationSettings>,
    ) {
        compose.setContent {
            SettingsRoute(
                user = null,
                notificationSettings = settings,
                onUpdateSettings = { updates += it },
                themeMode = null,
                onThemeModeSelected = {},
                onPollCadenceChanged = {},
                onRunNotificationSync = {},
                onLogout = {},
                onSignOutAndErase = {},
                signOutAndEraseEnabled = false,
                onBack = {},
                onOpenDebugPanel = null,
                onOpenAbout = {},
                onOpenBlockedUsers = {},
                onDeleteAccount = {},
            )
        }
    }

    @Test
    fun `the chat switch persists chatMessagesEnabled and nothing else`() {
        val updates = mutableListOf<(NotificationSettings) -> NotificationSettings>()
        val start = NotificationSettings()
        show(start, updates)
        compose.onNodeWithText("Chat messages").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, updates.size)
            assertEquals(start.copy(chatMessagesEnabled = false), updates.single()(start))
        }
    }

    @Test
    fun `the chat switch shows the stored value`() {
        val updates = mutableListOf<(NotificationSettings) -> NotificationSettings>()
        show(NotificationSettings(chatMessagesEnabled = false), updates)
        compose.onNodeWithText("Chat messages").performScrollTo().performClick()
        compose.runOnIdle {
            val turnedOn = updates.single()(NotificationSettings(chatMessagesEnabled = false))
            assertEquals(true, turnedOn.chatMessagesEnabled)
        }
    }
}
