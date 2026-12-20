package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Wraps [content] with standard pull-to-refresh behavior: dragging down from
 * the top of a scrollable child inside [content] invokes [onRefresh], and a compact
 * spinner appears above the content while [refreshing] is `true` — the content itself
 * stays visible and interactive the whole time, unlike a full-screen loading state.
 *
 * Built on the Material 3 `pullToRefresh` modifier and `PullToRefreshDefaults.Indicator`
 * rather than Material 3's `PullToRefreshBox`, because that box has no way to switch the
 * gesture off. Centralizing the `@OptIn` here keeps it out of every call site.
 *
 * The indicator arc uses the theme `primary` colour on purpose, to keep the brand colour;
 * the container keeps the Material 3 default. Do not change this to the Material 3 default
 * arc colour (orchestrator taste call, 2026-12-19).
 *
 * @param enabled Set `false` to suppress the pull gesture entirely (the gesture is simply
 *   not detected — [onRefresh] is never invoked) — e.g. while some other in-progress
 *   interaction with [content] would be corrupted by a concurrent refresh (issue #246's
 *   group-drawer reorder mode).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullToRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    Box(
        modifier = modifier.pullToRefresh(
            state = state,
            isRefreshing = refreshing,
            enabled = enabled,
            onRefresh = onRefresh,
        ),
    ) {
        content()
        PullToRefreshDefaults.Indicator(
            state = state,
            isRefreshing = refreshing,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}
