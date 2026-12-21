package com.myhobbyislearning.fibersocial.ui

import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.myhobbyislearning.fibersocial.login.WebViewLoginScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
class WebViewHardeningTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun findWebViews(view: View, into: MutableList<WebView> = mutableListOf()): List<WebView> {
        if (view is WebView) into += view
        if (view is ViewGroup) for (i in 0 until view.childCount) findWebViews(view.getChildAt(i), into)
        return into
    }

    private fun assertHardened(webView: WebView) {
        assertFalse(webView.settings.allowFileAccess)
        assertFalse(webView.settings.allowContentAccess)
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, webView.settings.mixedContentMode)
    }

    @Test
    fun `the page web view applies the hardened settings`() {
        compose.setContent {
            PlatformWebView(
                url = "https://www.ravelry.com/",
                isAllowedNavigation = { true },
                onBackExhausted = {},
                modifier = Modifier,
                sessionCookie = null,
            )
        }
        compose.waitForIdle()
        assertHardened(findWebViews(compose.activity.window.decorView).single())
    }

    @Test
    fun `the login web view applies the hardened settings`() {
        compose.setContent {
            WebViewLoginScreen(
                buildAuthUrl = { "https://www.ravelry.com/oauth2/auth" },
                onAuthComplete = { _, _, _ -> },
                onAuthError = {},
                onBack = {},
            )
        }
        compose.waitForIdle()
        assertHardened(findWebViews(compose.activity.window.decorView).single())
    }

    @Test
    fun `turns off local file and content access and blocks mixed content`() {
        val webView = WebView(ApplicationProvider.getApplicationContext())
        // Start from the permissive values so the test proves the function changed them.
        webView.settings.allowFileAccess = true
        webView.settings.allowContentAccess = true
        webView.settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

        webView.applyHardenedSettings()

        assertFalse(webView.settings.allowFileAccess)
        assertFalse(webView.settings.allowContentAccess)
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, webView.settings.mixedContentMode)
        // safeBrowsingEnabled is not asserted: Robolectric's WebSettings shadow does not
        // keep that value, so a read-back would not show what the real WebView does.
    }
}
