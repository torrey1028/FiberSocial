package com.myhobbyislearning.fibersocial.ui

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
class WebViewHardeningTest {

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
