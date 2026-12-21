package com.myhobbyislearning.fibersocial.ui

import android.webkit.WebSettings
import android.webkit.WebView

/**
 * Locks down the settings both in-app web views (login and the account-deletion page) share.
 *
 * These pages load Ravelry over https (and whatever third-party subframes Ravelry embeds),
 * so nothing here needs the local disk or insecure content. `allowFileAccess` defaults to true
 * below API 30 and minSdk is 26, so it must be set explicitly (BLD-S5).
 */
internal fun WebView.applyHardenedSettings() {
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.safeBrowsingEnabled = true
}
