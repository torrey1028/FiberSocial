package com.myhobbyislearning.fibersocial.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.moderation.containsUsername

/**
 * Purely client-side "unread only" filter (issue #210) — no new API call, since
 * [FeedItem.unreadCount] is already tracked per topic. `sticky` is just a sort-order flag on
 * [FeedItem] (pinned topics live in the same flat list, sorted first), not a separate list, so
 * this predicate covers sticky and non-sticky topics identically: a read sticky topic is
 * filtered out just like any other read topic.
 */
internal fun filterUnread(items: List<FeedItem>, showUnreadOnly: Boolean): List<FeedItem> =
    if (showUnreadOnly) items.filter { it.unreadCount > 0 } else items

/**
 * Purely client-side block filter (issue #410), applied after [filterUnread] wherever the
 * feed renders topic cards. A topic's card is attributed to its STARTER ([FeedItem.author]
 * — see the class KDoc), so blocking hides topics that person opened; a reply from a
 * blocked user deep inside someone else's topic is instead hidden at the post level (see
 * `filterBlockedPosts` in `TopicDetailScreen.kt`), since the card itself carries no
 * per-reply author to filter on. Compared case-insensitively via [containsUsername].
 */
internal fun filterBlocked(items: List<FeedItem>, blockedUsernames: Set<String>): List<FeedItem> =
    items.filterNot { blockedUsernames.containsUsername(it.author.username) }

/** Visible-item slack before the end of the list that triggers [onLoadMore]. */
private const val LOAD_MORE_THRESHOLD = 5

@Composable
internal fun FeedList(
    items: List<FeedItem>,
    hasMore: Boolean,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    pinnedCollapsed: Boolean = false,
    onTogglePinnedCollapsed: () -> Unit = {},
    pinnedSectionEnabled: Boolean = true,
    showGroupNames: Boolean = false,
    onTopicClick: (FeedItem) -> Unit,
) {
    // Fires onLoadMore once the user has scrolled within LOAD_MORE_THRESHOLD items of the
    // bottom, so the next page arrives before they hit the end (issue #106).
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisibleIndex >= layoutInfo.totalItemsCount - 1 - LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loadingMore) {
        if (shouldLoadMore && hasMore && !loadingMore) onLoadMore()
    }

    // Sticky topics are already sorted first within the flat list (FeedRepository), but
    // partition rather than split at the first non-sticky index so a sticky item is never
    // stranded outside the section if the ordering assumption ever changes upstream.
    //
    // The section is disabled entirely for the cross-group "My Posts" feed: sticky means
    // "pinned in its own forum", which isn't a meaningful grouping across groups — there
    // the sticky flag stays a per-card label only.
    val (pinnedItems, regularItems) = if (pinnedSectionEnabled) {
        items.partition { it.sticky }
    } else {
        emptyList<FeedItem>() to items
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pinnedItems.isNotEmpty()) {
            item(key = "pinned-header") {
                PinnedSectionHeader(
                    count = pinnedItems.size,
                    unreadCount = pinnedItems.sumOf { it.unreadCount },
                    collapsed = pinnedCollapsed,
                    onToggle = onTogglePinnedCollapsed,
                    modifier = Modifier.animateItem().padding(horizontal = 16.dp),
                )
            }
            if (!pinnedCollapsed) {
                items(pinnedItems, key = { it.id }) { item ->
                    // Indented past the regular cards, with an accent rail in the
                    // header's tint attaching them to it, so the open section reads
                    // as "these belong to the header above" rather than more feed.
                    // animateItem() makes the fold visible motion (fade + the list
                    // resettling) instead of an instant layout jump.
                    Row(
                        modifier = Modifier
                            .animateItem()
                            .padding(start = 20.dp, end = 16.dp)
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                        )
                        Spacer(modifier = Modifier.width(9.dp))
                        TopicCard(
                            item = item,
                            onClick = { onTopicClick(item) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        items(regularItems, key = { it.id }) { item ->
            TopicCard(
                item = item,
                onClick = { onTopicClick(item) },
                showGroupName = showGroupNames,
                modifier = Modifier.animateItem().padding(horizontal = 16.dp),
            )
        }
        if (items.isNotEmpty()) {
            item(key = "feed-footer") {
                FeedListFooter(loadingMore = loadingMore, hasMore = hasMore)
            }
        }
    }
}

/**
 * Header row above the pinned (sticky) topics in the feed. Tapping anywhere on it folds
 * the section closed or back open — the chevron only mirrors the state. Only rendered
 * when the feed actually has pinned topics, so a collapsed-but-empty section can't leave
 * a dangling header behind.
 *
 * While folded, the header carries the section's total unread count (summed over the
 * hidden cards' [FeedItem.unreadCount]) so collapsing can't silently swallow new
 * replies. Expanded it stays quiet — each visible card already wears its own "N new"
 * badge, and doubling that up on the header would just be noise.
 */
@Composable
private fun PinnedSectionHeader(
    count: Int,
    unreadCount: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // A filled tonal band, deliberately unlike the elevated surface-colored TopicCards
    // around it, so the row reads as a section control and not as just another post.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = if (count == 1) "📌 1 pinned topic" else "📌 $count pinned topics",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (collapsed && unreadCount > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            // Bold like TopicCard's per-topic unread badge, so the folded header
            // reads as the sum of the badges it's hiding.
            Text(
                text = "$unreadCount new",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        // Disclosure-style chevron: points right while folded, rotates to point down
        // while open — the folder/accordion convention, less ambiguous than up/down
        // arrows ("is down the state or the action?"). The rotation is animated so a
        // tap visibly turns the chevron rather than swapping it.
        val chevronRotation by animateFloatAsState(
            disclosureChevronRotation(collapsed, LocalLayoutDirection.current),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (collapsed) "Expand pinned topics" else "Collapse pinned topics",
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.rotate(chevronRotation),
        )
    }
}

/**
 * Rotation (clockwise degrees) for a disclosure chevron — [PinnedSectionHeader] is its
 * only caller (the drawer's "Groups" header used it too until the collapse toggle was
 * removed, issue #364).
 *
 * `Icons.AutoMirrored.Filled.KeyboardArrowRight` flips horizontally in RTL layouts (it
 * points left while folded there, matching every other directional icon in this app), but
 * [androidx.compose.ui.Modifier.rotate] always turns clockwise in screen space regardless
 * of layout direction. A fixed +90° would rotate the already-mirrored (left-pointing) icon
 * up instead of down once expanded, so the sign flips for RTL to keep "expanded" pointing
 * down in both directions.
 */
internal fun disclosureChevronRotation(collapsed: Boolean, layoutDirection: LayoutDirection): Float =
    if (collapsed) 0f else if (layoutDirection == LayoutDirection.Rtl) -90f else 90f

/**
 * Trailing row below the last topic card: a spinner while [loadingMore] fetches the next
 * page, or an "end of feed" message once [hasMore] goes `false` (issue #106).
 */
@Composable
private fun FeedListFooter(loadingMore: Boolean, hasMore: Boolean) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadingMore -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
            !hasMore -> Text(
                text = "You're all caught up",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
