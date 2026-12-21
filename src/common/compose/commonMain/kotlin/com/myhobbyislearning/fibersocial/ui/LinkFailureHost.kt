package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/**
 * Draws [content] and, over it, a snackbar for every link that could not be opened. It provides
 * [LocalLinkFailureNotifier], so every screen below it reports through one host on both
 * platforms, and no screen needs its own.
 */
@Composable
fun LinkFailureHost(content: @Composable () -> Unit) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notifier = remember(scope, snackbarHostState) {
        { message: String ->
            scope.launch { snackbarHostState.showSnackbar(message) }
            Unit
        }
    }
    CompositionLocalProvider(LocalLinkFailureNotifier provides notifier) {
        Box(Modifier.fillMaxSize()) {
            content()
            SnackbarHost(
                snackbarHostState,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing),
            )
        }
    }
}
