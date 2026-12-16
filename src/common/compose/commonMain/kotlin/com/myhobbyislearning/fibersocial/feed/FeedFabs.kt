package com.myhobbyislearning.fibersocial.feed

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.materialIcon
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.Group

/**
 * Material's "notifications_none" glyph — the hollow bell that pairs with the filled
 * `Icons.Default.Notifications`, for the unsubscribed state of the feed's subscribe
 * control (issue #510). Defined inline for the same reason [FilterListIcon] is: the app
 * only ships material-icons-core, which carries the filled bell but not the outline one.
 */
private val NotificationsNoneIcon: ImageVector by lazy {
    materialIcon(name = "Filled.NotificationsNone") {
        addPath(
            pathData = addPathNodes(
                "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0" +
                    "-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v" +
                    "-1l-2-2zm-2 1H8v-6c0-2.48 1.51-4.5 4-4.5s4 2.02 4 4.5v6z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

/**
 * The feed's floating action buttons: a small notification-subscribe bell (issue #510) and
 * a small calendar button for the selected group's events (issue #179), stacked above the
 * new-topic button. Both small buttons act on a group, so they render only when
 * [selectedGroup] is non-null; at the FeedScreen call site that is the currently-viewed
 * group, which is null both when the user belongs to no groups and while viewing the
 * cross-group My Posts feed.
 *
 * @param subscribedGroupIds The groups the user gets forum-activity notifications for, or
 *   null to hide the bell entirely — which is what happens when the settings-level
 *   "New posts in subscribed groups" switch is off. A hidden control is deliberate rather than a
 *   disabled one: with the kind off the toggle would record a preference nothing acts on.
 * @param onToggleSubscribe Invoked with the group and its new subscribed state.
 */
@Composable
internal fun FeedFabs(
    selectedGroup: Group?,
    onGroupEventsClick: (Group) -> Unit,
    onNewTopicClick: () -> Unit,
    subscribedGroupIds: Set<Long>? = null,
    onToggleSubscribe: (Group, Boolean) -> Unit = { _, _ -> },
) {
    Column(horizontalAlignment = Alignment.End) {
        selectedGroup?.let { group ->
            if (subscribedGroupIds != null) {
                val subscribed = group.id in subscribedGroupIds
                SmallFloatingActionButton(
                    onClick = { onToggleSubscribe(group, !subscribed) },
                    modifier = Modifier.testTag("SubscribeFab"),
                ) {
                    // Filled bell subscribed, hollow bell not — the same filled/outline
                    // pair Material uses for favourite toggles. The state also has to reach
                    // a screen reader, hence a contentDescription that names the action
                    // rather than the glyph.
                    Icon(
                        imageVector = if (subscribed) Icons.Default.Notifications else NotificationsNoneIcon,
                        contentDescription = if (subscribed) {
                            "Stop notifying me about new posts in ${group.name}"
                        } else {
                            "Notify me about new posts in ${group.name}"
                        },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
            SmallFloatingActionButton(onClick = { onGroupEventsClick(group) }) {
                Icon(Icons.Default.DateRange, contentDescription = "Group events")
            }
            Spacer(Modifier.height(16.dp))
        }
        FloatingActionButton(onClick = onNewTopicClick) {
            Icon(Icons.Default.Edit, contentDescription = "New topic")
        }
    }
}
