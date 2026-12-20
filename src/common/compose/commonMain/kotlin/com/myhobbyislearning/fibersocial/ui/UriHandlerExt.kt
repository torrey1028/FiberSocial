package com.myhobbyislearning.fibersocial.ui

import androidx.compose.ui.platform.UriHandler
import com.myhobbyislearning.fibersocial.debug.AppLog

/**
 * Opens [uri], and does nothing visible when it cannot. A link comes from user-generated
 * content, a mailto address or a fixed URL, and a device may have no app to handle it
 * (no browser, no mail app), in which case [UriHandler.openUri] throws. A dead tap is
 * better than a crash, so this never throws.
 *
 * @return true when the handler accepted the uri, false when it failed.
 */
fun UriHandler.openSafely(uri: String): Boolean =
    try {
        openUri(uri)
        true
    } catch (e: Exception) {
        AppLog.error("couldn't open link", e)
        false
    }
