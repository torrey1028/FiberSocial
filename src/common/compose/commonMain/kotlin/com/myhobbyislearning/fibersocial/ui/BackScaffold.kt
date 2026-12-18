@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)

package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.style.TextOverflow

/**
 * A [Scaffold] with the app's standard back-navigation top bar (issue UI-F13): a title, a
 * back arrow whose content description is "Back", and a system-back handler that mirrors
 * the arrow. Screens that only differ by their title, actions and body use this instead of
 * repeating the bar and the handler.
 *
 * @param title Top-bar title.
 * @param onBack Invoked by the back arrow and by system back.
 * @param backEnabled When false, the arrow is disabled and system back is swallowed (it does
 *   nothing and does not reach any handler below). A screen uses this while a send is in
 *   flight, or while a dialog in front of it owns Back.
 * @param singleLineTitle Shrinks a long title to one line with an ellipsis.
 * @param actions Trailing top-bar actions.
 * @param floatingActionButton The floating action button, if any.
 * @param content The body; receives the insets the bar and button leave free.
 */
@Composable
fun BackScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    singleLineTitle: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    // Always registered, so a disabled screen swallows system back rather than letting it
    // fall through to the handler underneath (that would leave the screen mid-send).
    BackHandler { if (backEnabled) onBack() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    if (singleLineTitle) {
                        Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(title)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = backEnabled) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = actions,
            )
        },
        floatingActionButton = floatingActionButton,
        content = content,
    )
}
