package com.myhobbyislearning.fibersocial.ui

import androidx.compose.runtime.Composable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

/**
 * The system Back button and the iOS edge swipe, as one handler for every screen.
 *
 * The last registered enabled handler takes Back. A handler with [enabled] false lets Back fall
 * through to the one below it. The handler runs [onBack] when the gesture completes.
 */
@Composable
internal fun AppBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = enabled,
        onBackCompleted = onBack,
    )
}
