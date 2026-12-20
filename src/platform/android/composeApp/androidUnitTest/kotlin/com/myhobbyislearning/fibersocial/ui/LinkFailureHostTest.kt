package com.myhobbyislearning.fibersocial.ui

import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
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
        compose.onNodeWithText(NO_APP_FOR_LINK_MESSAGE).assertDoesNotExist()
        compose.onNodeWithText("Open link").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText(NO_APP_FOR_LINK_MESSAGE).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(NO_APP_FOR_LINK_MESSAGE).assertIsDisplayed()
    }
}
