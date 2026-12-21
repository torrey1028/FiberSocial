package com.myhobbyislearning.fibersocial.ui

import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.profile.UserProfileScreen
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class ThrowingUriHandler : UriHandler {
    val opened = mutableListOf<String>()
    override fun openUri(uri: String) {
        opened += uri
        throw ActivityNotFoundException("No app can open $uri")
    }
}

@RunWith(RobolectricTestRunner::class)
class OpenSafelyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a handler that throws does not crash and reports failure`() {
        val handler = ThrowingUriHandler()
        assertFalse(handler.openSafely("mailto:dev@example.com"))
        assertEquals(listOf("mailto:dev@example.com"), handler.opened)
    }

    @Test
    fun `a handler that accepts the uri reports success`() {
        val opened = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        assertTrue(handler.openSafely("https://www.ravelry.com"))
        assertEquals(listOf("https://www.ravelry.com"), opened)
    }

    @Test
    fun `a link opener tells the notifier when the handler throws`() {
        val told = mutableListOf<String>()
        val opener = LinkOpener(ThrowingUriHandler()) { told += it }
        assertFalse(opener.openSafely("https://example.com"))
        assertEquals(listOf(UiStrings.NO_APP_FOR_LINK_MESSAGE), told)
    }

    @Test
    fun `a link opener stays quiet when the handler accepts the uri`() {
        val told = mutableListOf<String>()
        val opener = LinkOpener(object : UriHandler { override fun openUri(uri: String) = Unit }) { told += it }
        assertTrue(opener.openSafely("https://example.com"))
        assertEquals(emptyList(), told)
    }

    // Open on Ravelry in the profile error state was an unguarded openUri before.
    @Test
    fun `tapping a formerly unguarded link with no handler app does not crash and tells the person`() {
        val handler = ThrowingUriHandler()
        val told = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler, LocalLinkFailureNotifier provides { told += it }) {
                UserProfileScreen(UserProfileState.Error(Username("yarnie"), "boom"), onBack = {}, onRetry = {})
            }
        }
        compose.onNodeWithText("Open on Ravelry").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://www.ravelry.com/people/yarnie"), handler.opened)
        assertEquals(listOf(UiStrings.NO_APP_FOR_LINK_MESSAGE), told)
        compose.onNodeWithText("Open on Ravelry").assertIsDisplayed()
    }
}
