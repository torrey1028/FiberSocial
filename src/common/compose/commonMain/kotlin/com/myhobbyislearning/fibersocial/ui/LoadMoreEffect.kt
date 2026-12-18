package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember

/**
 * Calls [onLoadMore] once the user has scrolled within [threshold] items of the end of
 * [listState]'s list, so the next page arrives before they reach the end (issue #106).
 * Nothing is requested while [hasMore] is `false` or a page is already [loading].
 *
 * @param requireItems When `true`, an empty list never counts as "near the end". Without
 * it an empty list counts as near the end, so a feed that is still empty asks for its
 * first page.
 */
@Composable
fun LoadMoreEffect(
    listState: LazyListState,
    hasMore: Boolean,
    loading: Boolean,
    threshold: Int,
    onLoadMore: () -> Unit,
    requireItems: Boolean = false,
) {
    val nearEnd by remember(listState, threshold, requireItems) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            (!requireItems || total > 0) && lastVisibleIndex >= total - 1 - threshold
        }
    }
    LaunchedEffect(nearEnd, hasMore, loading) {
        if (nearEnd && hasMore && !loading) onLoadMore()
    }
}
