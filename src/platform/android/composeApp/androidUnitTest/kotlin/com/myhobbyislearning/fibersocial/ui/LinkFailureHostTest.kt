package com.myhobbyislearning.fibersocial.ui

import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowCompat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LinkFailureHostTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val throwing = object : UriHandler {
        override fun openUri(uri: String) = throw ActivityNotFoundException("none")
    }

    @Test
    fun `a failed link open shows the no app message in the host`() {
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides throwing) {
                LinkFailureHost {
                    val opener = rememberLinkOpener()
                    TextButton(onClick = { opener.openSafely("mailto:dev@example.com") }) { Text("Open link") }
                }
            }
        }
        compose.onNodeWithText(UiStrings.NO_APP_FOR_LINK_MESSAGE).assertDoesNotExist()
        compose.onNodeWithText("Open link").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText(UiStrings.NO_APP_FOR_LINK_MESSAGE).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(UiStrings.NO_APP_FOR_LINK_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun `the snackbar sits above the system bars`() {
        val barHeightPx = 144
        // The app calls enableEdgeToEdge(), so its content gets the window insets.
        WindowCompat.setDecorFitsSystemWindows(compose.activity.window, false)
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides throwing) {
                LinkFailureHost {
                    val opener = rememberLinkOpener()
                    TextButton(onClick = { opener.openSafely("mailto:dev@example.com") }) { Text("Open link") }
                }
            }
        }
        compose.runOnIdle {
            val decor = compose.activity.window.decorView
            val plat = android.view.WindowInsets.Builder()
                .setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, barHeightPx))
                .setVisible(android.view.WindowInsets.Type.navigationBars(), true)
                .build()
            decor.dispatchApplyWindowInsets(plat)
        }
        compose.onNodeWithText("Open link").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText(UiStrings.NO_APP_FOR_LINK_MESSAGE).fetchSemanticsNodes().isNotEmpty()
        }
        val bottom = compose.onNodeWithText(UiStrings.NO_APP_FOR_LINK_MESSAGE).fetchSemanticsNode().boundsInRoot.bottom
        val rootHeight = compose.onRoot().fetchSemanticsNode().boundsInRoot.height
        assertTrue(bottom <= rootHeight - barHeightPx, "snackbar bottom $bottom is under the bar (root $rootHeight)")
    }
}
