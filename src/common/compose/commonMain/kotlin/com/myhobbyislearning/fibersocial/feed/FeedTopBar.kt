package com.myhobbyislearning.fibersocial.feed

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.composeapp.resources.Res
import com.myhobbyislearning.fibersocial.composeapp.resources.app_logo_content_description
import com.myhobbyislearning.fibersocial.ui.GroupBadge
import com.myhobbyislearning.fibersocial.ui.appLogoResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Softly fades [fadeWidth] of a composable's leading and/or trailing edge to transparent
 * (issue #207): a horizontally-scrolling group title that overruns the bar fades into
 * whichever edge has more content off-screen, hinting you can scroll that way instead of
 * hard-clipping. Each side is gated by [fadeStart]/[fadeEnd] (typically the scroll state's
 * `canScrollBackward`/`canScrollForward`), so a fully-visible title shows no fade.
 */
private fun Modifier.horizontalEdgeFade(
    fadeWidth: Dp,
    fadeStart: Boolean,
    fadeEnd: Boolean,
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val fadePx = fadeWidth.toPx()
        if (size.width <= fadePx) return@drawWithContent
        if (fadeStart) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startX = 0f,
                    endX = fadePx,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
        if (fadeEnd) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startX = size.width - fadePx,
                    endX = size.width,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * Material's "filter_list" glyph, defined inline because the app only ships
 * material-icons-core, which doesn't include it (issue #210's unread-topics toggle).
 */
private val FilterListIcon: ImageVector by lazy {
    materialIcon(name = "Filled.FilterList") {
        materialPath {
            moveTo(10.0f, 18.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-4.0f)
            close()
            moveTo(3.0f, 6.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(6.0f, 13.0f)
            horizontalLineToRelative(12.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-12.0f)
            close()
        }
    }
}

/**
 * The feed's top bar (issue #207): the selected group's badge and name on the left (the
 * name scrolls sideways with an edge fade when it's too long to fit), and the FiberSocial
 * logo pinned to the far right. The navigation icon opens the group drawer.
 *
 * A topic filter menu (issue #210) sits between the title and the logo — a client-side
 * filter over the already-loaded feed (including sticky/pinned topics — sticky is just a
 * sort-order flag on [com.myhobbyislearning.fibersocial.feed.models.FeedItem], not a separate list,
 * so the same predicate covers both), so flipping it needs no network call.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedTopBar(
    title: String,
    selectedGroup: Group?,
    onOpenDrawer: () -> Unit,
    showUnreadOnly: Boolean = false,
    onToggleUnreadOnly: () -> Unit = {},
    // Hidden on destinations that aren't the topic feed (currently Messages, #369), where the
    // filter would have nothing to act on. Defaults to true so the feed keeps its behaviour.
    showFilter: Boolean = true,
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The group's badge takes the slot the logo used to sit in (#207).
                selectedGroup?.let { group ->
                    GroupBadge(group = group, size = 28.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                // A long group name scrolls sideways instead of wrapping to a second line,
                // and fades on whichever side has more off-screen: trailing only at the
                // start, both in the middle, leading only once fully scrolled (#207).
                val titleScroll = rememberScrollState()
                Text(
                    text = title,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .weight(1f)
                        .horizontalEdgeFade(
                            fadeWidth = 24.dp,
                            fadeStart = titleScroll.canScrollBackward,
                            fadeEnd = titleScroll.canScrollForward,
                        )
                        .horizontalScroll(titleScroll),
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Default.Menu, contentDescription = "Select group")
            }
        },
        actions = {
            // Topic filter menu (#210): a dropdown rather than a bare toggle, since a
            // plain icon tint alone didn't clearly communicate what tapping it would do.
            // The icon itself still tints to the theme's primary color while a filter is
            // active, so the state is visible without opening the menu.
            var filterMenuExpanded by remember { mutableStateOf(false) }
            if (showFilter) Box {
                IconButton(onClick = { filterMenuExpanded = true }) {
                    Icon(
                        imageVector = FilterListIcon,
                        tint = if (showUnreadOnly) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            LocalContentColor.current
                        },
                        contentDescription = if (showUnreadOnly) {
                            "Filter: showing unread topics only. Tap to change."
                        } else {
                            "Filter: showing all topics. Tap to change."
                        },
                    )
                }
                DropdownMenu(expanded = filterMenuExpanded, onDismissRequest = { filterMenuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("All topics") },
                        leadingIcon = if (!showUnreadOnly) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            filterMenuExpanded = false
                            if (showUnreadOnly) onToggleUnreadOnly()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Unread only") },
                        leadingIcon = if (showUnreadOnly) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            filterMenuExpanded = false
                            if (!showUnreadOnly) onToggleUnreadOnly()
                        },
                    )
                }
            }
            // FiberSocial logo pinned to the far right of the bar (#207).
            Image(
                painter = painterResource(appLogoResource()),
                contentDescription = stringResource(Res.string.app_logo_content_description),
                modifier = Modifier.padding(end = 12.dp).size(28.dp),
            )
        },
    )
}
