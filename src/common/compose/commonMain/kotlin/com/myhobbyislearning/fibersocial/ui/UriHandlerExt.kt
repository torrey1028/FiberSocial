package com.myhobbyislearning.fibersocial.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.myhobbyislearning.fibersocial.debug.AppLog

/** Shown when nothing on the device can open a link (no browser, no mail app). */
const val NO_APP_FOR_LINK_MESSAGE = "No app found to open this link"

/**
 * Opens [uri], and does not throw when it cannot. A link comes from user-generated
 * content, a mailto address or a fixed URL, and a device may have no app to handle it
 * (no browser, no mail app), in which case [UriHandler.openUri] throws. A dead tap is
 * better than a crash, so this never throws. It stays silent: a screen that has a place to
 * tell the person uses [LinkOpener] (from [rememberLinkOpener]) instead.
 *
 * On iOS, Compose hands the URL to the system, which reports "no app" later and does not
 * throw, so only an unusable URL string fails here.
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

/**
 * Where a failed link open is reported to the person. The app root provides one that shows a
 * snackbar. The default does nothing, for previews and tests that do not care.
 */
val LocalLinkFailureNotifier = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * A [UriHandler] wrapper that tells the person, through [onFailure], when a link could not be
 * opened. Its [openSafely] has the same name and result as the [UriHandler] extension.
 */
class LinkOpener(
    private val handler: UriHandler,
    private val onFailure: (String) -> Unit,
) {
    /** @return true when the link opened. On false, [onFailure] got [NO_APP_FOR_LINK_MESSAGE]. */
    fun openSafely(uri: String): Boolean {
        val opened = handler.openSafely(uri)
        if (!opened) onFailure(NO_APP_FOR_LINK_MESSAGE)
        return opened
    }
}

/** A [LinkOpener] over the current [LocalUriHandler] and [LocalLinkFailureNotifier]. */
@Composable
fun rememberLinkOpener(): LinkOpener {
    val handler = LocalUriHandler.current
    val notifier = LocalLinkFailureNotifier.current
    return remember(handler, notifier) { LinkOpener(handler, notifier) }
}
