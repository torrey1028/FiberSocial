package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.ui.AppBackHandler
import com.myhobbyislearning.fibersocial.ui.AppIcons
import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.FilterSortChips
import com.myhobbyislearning.fibersocial.ui.FilterSortSheet
import com.myhobbyislearning.fibersocial.ui.GroupBadge
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.ui.UnreadDot
import com.myhobbyislearning.fibersocial.ui.UserAvatar
import kotlinx.coroutines.launch

/**
 * Reorders [list] by moving the element at [from] to [to] (both must be valid indices).
 */
internal fun <T> moveItem(list: List<T>, from: Int, to: Int): List<T> =
    if (from == to || from !in list.indices || to !in list.indices) list
    else list.toMutableList().apply { add(to, removeAt(from)) }

/**
 * Thumb size and position of the drawer scrollbar as (visible fraction, scroll fraction),
 * or null when there is nothing to scroll.
 */
internal fun scrollbarThumb(total: Int, visible: Int, firstVisibleIndex: Int): Pair<Float, Float>? {
    if (total == 0 || visible == 0 || visible >= total) return null
    // The last scroll position puts the final item on screen, so the furthest the first
    // visible index can reach is total - visible, not total.
    val maxFirstIndex = (total - visible).coerceAtLeast(1)
    val scrollFraction = (firstVisibleIndex.toFloat() / maxFirstIndex).coerceIn(0f, 1f)
    return visible.toFloat() / total to scrollFraction
}

/**
 * A thin scroll indicator for the drawer's group list (issue #347).
 *
 * Compose Multiplatform has no built-in scrollbar for `LazyColumn` on Android/iOS, so
 * this derives one from [state]. It renders nothing when everything already fits — the
 * point is to signal "there is more below", and a permanently-visible bar on a short
 * list would be noise rather than information.
 *
 * The thumb is sized and positioned from ITEM COUNTS, not pixel offsets: exact pixel
 * extents aren't knowable for a lazy list whose off-screen rows have never been measured.
 * Rows here are near enough uniform height that the approximation reads correctly, and
 * it degrades gracefully — the thumb tracks proportionally even if a row is taller.
 */
@Composable
private fun GroupListScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    // Read the scroll state inside derivedStateOf so this composable recomposes only when
    // the thumb's size or position changes, not on every scroll frame.
    val thumb by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            scrollbarThumb(info.totalItemsCount, info.visibleItemsInfo.size, state.firstVisibleItemIndex)
        }
    }
    // Nothing to scroll (or nothing laid out yet) — draw nothing at all.
    val (visibleFraction, scrollFraction) = thumb ?: return
    BoxWithConstraints(modifier.fillMaxHeight().width(4.dp).padding(vertical = 4.dp)) {
        val thumbHeight = maxHeight * visibleFraction
        Box(
            Modifier
                .offset(y = (maxHeight - thumbHeight) * scrollFraction)
                .height(thumbHeight)
                .width(4.dp)
                .background(
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                    RoundedCornerShape(2.dp),
                ),
        )
    }
}

/** The classic six-dot drag affordance shown on rows while reordering is active. */
@Composable
private fun DragHandle(contentDescription: String, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        modifier = modifier
            .size(24.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val radius = 1.5.dp.toPx()
        val xs = listOf(size.width * 0.38f, size.width * 0.62f)
        val ys = listOf(size.height * 0.3f, size.height * 0.5f, size.height * 0.7f)
        xs.forEach { x -> ys.forEach { y -> drawCircle(color, radius, Offset(x, y)) } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GroupDrawer(
    groups: List<Group>,
    selectedGroup: Group?,
    myPostsSelected: Boolean = false,
    onMyPostsSelected: () -> Unit = {},
    messagesSelected: Boolean = false,
    onMessagesSelected: () -> Unit = {},
    // Unread indicators (unread dots): forum ids of groups with unread posts, and whether
    // the user's own posts have unread replies. A dot appears on the matching rows.
    unreadGroupForumIds: Set<ForumId> = emptySet(),
    myPostsHasUnread: Boolean = false,
    // Whether the message inbox holds anything unread (#372). Unlike the group dots this is
    // a straight server answer — Ravelry has a real per-message read flag — so there is no
    // local last-viewed state behind it.
    messagesHasUnread: Boolean = false,
    eventCounts: Map<GroupId, Int>,
    user: RavelryUser?,
    isFeedbackGroupMember: Boolean = false,
    joinState: JoinState = JoinState.Idle,
    onSendFeedback: () -> Unit = {},
    onJoinFeedbackGroup: () -> Unit = {},
    onGroupSelected: (Group) -> Unit,
    onGroupEventsClick: (Group) -> Unit,
    onSettingsClick: () -> Unit,
    onReorder: (List<Group>) -> Unit = {},
    onFindGroups: () -> Unit = {},
    onLeaveGroup: (Group) -> Unit = {},
    leavingGroupId: GroupId? = null,
    leaveError: String? = null,
    onAcknowledgeLeaveError: () -> Unit = {},
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    // How the list is shown (a view over the custom order in [groups], see [drawerGroups]): the
    // saved sort and Show ids, and the sheet's callback. Edit works only in the plain view.
    drawerSort: String? = null,
    drawerShow: String? = null,
    onDrawerChoice: (group: ChoiceGroup, optionId: String) -> Unit = { _, _ -> },
    // The group list's scroll state. A parameter only so that a test can set and read the
    // scroll position.
    listState: LazyListState = rememberLazyListState(),
) {
    // The group awaiting a leave confirmation (issue #231), if any.
    var pendingLeave by remember { mutableStateOf<Group?>(null) }
    pendingLeave?.let { group ->
        // Leaving takes a moment (the app re-scrapes memberships), so the dialog stays open
        // and turns into a spinner until it's done. It used to unconditionally auto-dismiss
        // once the spinner cleared, whether the leave succeeded or failed — a non-session
        // failure (e.g. a 403 or transient network error) left the group in the drawer with
        // zero feedback that anything went wrong (issue #263). Now it only auto-dismisses on
        // success; a failure keeps it open with the error message and a Retry.
        val leaving = leavingGroupId == group.id
        var started by remember(group.id) { mutableStateOf(false) }
        LaunchedEffect(leaving) {
            if (started && !leaving && leaveError == null) pendingLeave = null
        }
        AlertDialog(
            // Can't dismiss mid-leave — the spinner is doing work.
            onDismissRequest = {
                if (!leaving) {
                    pendingLeave = null
                    onAcknowledgeLeaveError()
                }
            },
            title = { Text("Leave ${group.name}?") },
            text = {
                when {
                    leaving -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Leaving ${group.name}…")
                    }
                    leaveError != null -> Text(leaveError, color = MaterialTheme.colorScheme.error)
                    else -> Text("You'll stop seeing this group's topics. You can re-join it from Ravelry.")
                }
            },
            confirmButton = {
                if (!leaving) {
                    TextButton(onClick = { started = true; onLeaveGroup(group) }) {
                        Text(if (leaveError != null) UiStrings.RETRY else "Leave")
                    }
                }
            },
            dismissButton = {
                if (!leaving) {
                    TextButton(onClick = { pendingLeave = null; onAcknowledgeLeaveError() }) { Text(UiStrings.CANCEL) }
                }
            },
        )
    }
    // Reordering is an explicit mode (issue #97): outside it the list is locked; inside
    // it each row grows a drag handle, row taps are disabled, and rows can be dragged —
    // immediately from the handle, or via long-press anywhere on the row.
    var editRequested by remember { mutableStateOf(false) }
    val sort = DrawerSort.fromId(drawerSort)
    val unreadOnly = drawerShow == DRAWER_SHOW_UNREAD
    // Dragging rewrites the custom order, so it needs the whole list in that order.
    val editAllowed = sort == DrawerSort.CUSTOM && !unreadOnly
    // Edit mode only exists while the list is the custom order, whole. A saved sort or show
    // choice restored after Edit was tapped ends it, so no handle, leave button or move
    // action can touch the custom order through a list the view has arranged.
    val reorderMode = editRequested && editAllowed
    LaunchedEffect(editAllowed) { if (!editAllowed) editRequested = false }
    var filterSheetOpen by remember { mutableStateOf(false) }

    // Rows move live in a local working copy so the list follows the finger; the new
    // order is committed upstream (and persisted) once at drop. One state object for
    // the drawer's lifetime — NOT remember(groups) — because the per-row pointerInput
    // coroutines capture it once and never restart; a re-keyed remember would leave
    // them mutating an orphaned copy the list no longer renders (each drag could then
    // commit only its first swap). The source list and callback are re-read through
    // rememberUpdatedState for the same reason.
    var localGroups by remember { mutableStateOf(groups) }
    val latestGroups by rememberUpdatedState(groups)
    val latestOnReorder by rememberUpdatedState(onReorder)
    LaunchedEffect(groups) { localGroups = groups }
    var draggingId by remember { mutableStateOf<GroupId?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    fun startDrag(id: GroupId) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        draggingId = id
        dragOffset = 0f
    }

    fun dragBy(id: GroupId, deltaY: Float) {
        dragOffset += deltaY
        val visible = listState.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == id.value } ?: return
        val from = localGroups.indexOfFirst { it.id == id }
        // Drag events can outpace layout: right after a swap the offsets in layoutInfo
        // still describe the pre-swap order, and acting on them re-applies the same
        // swap, making the row ping-pong. Only swap when layout reflects the working
        // list.
        if (current.index != from) return
        // The neighbor whose midpoint the dragged row covers becomes the drop slot.
        val top = current.offset + dragOffset
        val bottom = top + current.size
        val target = visible.firstOrNull { info ->
            info.key != id.value &&
                localGroups.any { it.id.value == info.key } &&
                (info.offset + info.size / 2f) in top..bottom &&
                info.index == localGroups.indexOfFirst { it.id.value == info.key }
        } ?: return
        val to = target.index
        if (from != to) {
            // Keep the scroll position by index across the swap. By default LazyListState
            // keeps the KEY of its first visible item in place when the data changes. When
            // the dragged row (or the target) was the first visible row, the list then
            // scrolled under the row instead of moving it: the row stayed at the top, a
            // row away from the finger, and the user dragged it past more rows than meant.
            // Without this the swap also repeated: the drag detectors sit under the row's
            // moving graphicsLayer, so an on-screen jump of the row read as finger movement
            // and fed the next swap.
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            localGroups = moveItem(localGroups, from, to)
            // The swap moves the dragged row's base slot to the target's; compensate so
            // it stays under the finger.
            dragOffset += current.offset - target.offset
        }
    }

    fun endDrag() {
        draggingId = null
        dragOffset = 0f
        if (localGroups != latestGroups) latestOnReorder(localGroups)
    }

    // Move up/down for screen readers: the same working-copy move the drag makes, then
    // the same upstream commit endDrag makes at drop (which persists the order).
    fun moveRowBy(id: GroupId, delta: Int): Boolean {
        if (!editAllowed) return false
        val from = localGroups.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in localGroups.indices) return false
        localGroups = moveItem(localGroups, from, to)
        latestOnReorder(localGroups)
        return true
    }

    fun cancelDrag() {
        draggingId = null
        dragOffset = 0f
        localGroups = latestGroups
    }

    val filterState = drawerFilterSort(drawerSort, drawerShow)
    if (filterSheetOpen) {
        FilterSortSheet(
            state = filterState,
            onSelect = onDrawerChoice,
            onDismiss = { filterSheetOpen = false },
        )
    }

    ModalDrawerSheet {
        Column {
            // The cross-group "My Posts" entry and the "Groups" section header. Both sit
            // ABOVE the scrolling list, not inside it (issue #347): they are the drawer's
            // fixed navigation, so they stay put while the group list scrolls under them
            // rather than sliding away once a user with many groups scrolls down.
            //
            // Consequence worth knowing: because they left the LazyColumn, the group rows
            // now start at lazy index 0, which is why DRAWER_ITEMS_BEFORE_GROUPS (formerly
            // 2, compensating for these two items) is gone from the drag-to-reorder math.
            //
            // "Posts", "Messages" and "Groups" each get a HorizontalDivider ABOVE them, the
            // same treatment the "Send feedback" row gets at the bottom of the sheet.
            // Unselected NavigationDrawerItems paint no pill, so on their own they read as
            // flat text on the sheet surface and don't look tappable; a rule above each one
            // reads as a list of discrete tappable rows, which bracketing the group as a
            // single block did not. There is deliberately NO rule below "Groups" — it heads
            // the group list beneath it, so a line there would cut the header off from its
            // own children rather than separating two peers.
            //
            // The test tags name the row each rule sits above, so adding a destination is a
            // matter of adding one more "AboveX" tag rather than renumbering Top/Middle/Bottom
            // (which is what these were before Messages landed between Posts and Groups).
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(Modifier.testTag("DrawerNavDividerAbovePosts"))
            Spacer(Modifier.height(8.dp))
            NavigationDrawerItem(
                label = { Text(UiStrings.POSTS) },
                selected = myPostsSelected,
                onClick = { if (!reorderMode) onMyPostsSelected() },
                icon = {
                    IconWithUnreadDot(hasUnread = myPostsHasUnread) {
                        Icon(Icons.Default.Person, contentDescription = null)
                    }
                },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            // The drawer entry, deep links and new-message notifications all key off the same
            // FeatureFlags.messagesEnabled. It is on in every build; when off, the entry is
            // hidden rather than disabled so no entry point leads to an unreachable destination.
            if (FeatureFlags.messagesEnabled) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(Modifier.testTag("DrawerNavDividerAboveMessages"))
                Spacer(Modifier.height(8.dp))
                // Direct messages (#369). A peer of "Posts" rather than a group-list entry, so
                // it gets the same row treatment, including the unread-dot slot.
                NavigationDrawerItem(
                    label = { Text(UiStrings.MESSAGES) },
                    selected = messagesSelected,
                    onClick = { if (!reorderMode) onMessagesSelected() },
                    icon = {
                        IconWithUnreadDot(hasUnread = messagesHasUnread) {
                            Icon(Icons.Default.Email, contentDescription = null)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(Modifier.testTag("DrawerNavDividerAboveGroups"))
            Spacer(Modifier.height(8.dp))
            // The section header is a plain Row with a heading label, not a
            // NavigationDrawerItem (issue #451): the item announced as a dead "tab" with a
            // ripple and a focus stop that did nothing. The collapse toggle it once carried
            // was removed as visual clutter (issue #364), so the group list is always
            // visible. The Edit/Done button keeps its own button semantics. The label
            // starts 64dp in (12dp margin + 16dp item padding + 24dp icon + 12dp gap) so it
            // lines up with "Posts", "Messages" and the group rows below.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .testTag("GroupsHeader")
                    .fillMaxWidth()
                    // At least the 56dp of the item this row replaces; it grows with a
                    // large font so the Edit/Done button is not clipped.
                    .heightIn(min = 56.dp)
                    // 12dp margin + 24dp item end padding: the Edit/Done button ends where it ended
                    // in the badge slot of the item this row replaces.
                    .padding(start = 64.dp, end = 36.dp),
            ) {
                Text(
                    text = UiStrings.GROUPS,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(
                    onClick = { filterSheetOpen = true },
                    // The view cannot change mid-arrangement: Edit needs the plain view.
                    enabled = !reorderMode,
                    modifier = Modifier.testTag("DrawerFilterButton"),
                ) {
                    Icon(
                        imageVector = AppIcons.FilterList,
                        // Starts with the list's name: the feed's own filter icon says the same words.
                        contentDescription = "${UiStrings.GROUPS}. ${filterState.description}",
                        tint = if (filterState.isActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { editRequested = !editRequested },
                    enabled = editAllowed,
                ) {
                    Text(if (reorderMode) "Done" else "Edit")
                }
            }
            FilterSortChips(
                state = filterState,
                onClear = onDrawerChoice,
                modifier = Modifier.testTag("DrawerChips"),
            )
            if (!editAllowed) {
                Text(
                    text = UiStrings.EDIT_CUSTOM_ORDER_ONLY,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("DrawerEditNote").padding(horizontal = 28.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            // Issue #246: joining a group elsewhere in the app left no way to refresh the
            // drawer's list short of leaving and re-entering the app. Pull-to-refresh over
            // the group list matches every other interactable list/drawer in the app
            // (feed, events, topic detail) instead of a one-off icon button; it runs
            // the full refresh that re-fetches the groups (FeedViewModel.refreshGroups());
            // the feed's own pull-to-refresh reloads the topic list only.
            //
            // Disabled during reorder mode: FeedViewModel.refreshGroups() synchronously flips
            // state away from Loaded, which makes reorderGroups() silently no-op (dropping
            // an in-progress drag without persisting it), and the LaunchedEffect(groups)
            // resync that follows would clobber the drawer's working localGroups copy
            // mid-drag. Row taps and the events badge already lock the same way (#231).
            PullToRefreshBox(
                refreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f),
                enabled = !reorderMode,
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("GroupList"),
                ) {
                    // Read here, inside the list, and not above it: the working copy changes on
                    // every swap of a drag, and a read in the drawer's own body would recompose
                    // the whole drawer for each swap.
                    val shownGroups = if (editAllowed) {
                        localGroups
                    } else {
                        drawerGroups(localGroups, sort, unreadOnly, unreadGroupForumIds, selectedGroup?.id)
                    }
                    if (shownGroups.isEmpty() && groups.isNotEmpty()) {
                        item(key = "NoGroupsWithActivity") {
                            Text(
                                text = UiStrings.NO_GROUPS_WITH_ACTIVITY,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
                            )
                        }
                    }
                    itemsIndexed(shownGroups, key = { _, group -> group.id.value }) { index, group ->
                        val eventCount = eventCounts[group.id] ?: 0
                        val dragging = draggingId == group.id
                        // Read here, in composition, and never inside the semantics block
                        // below. A snapshot read in a semantics block subscribes that row's
                        // semantics to localGroups: every swap of a drag then recalculates the
                        // semantics of every row, also of rows the LazyColumn has already
                        // detached, and Material 3's Surface semantics node throws
                        // "visitAncestors called on an unattached node" on those. This crashed
                        // the app during a drag in a group list longer than the screen.
                        // `index` comes from itemsIndexed, so it is also read in composition
                        // and costs no search per row.
                        val lastIndex = localGroups.lastIndex
                        NavigationDrawerItem(
                            label = { Text(group.name) },
                            selected = selectedGroup?.id == group.id,
                            // While reordering, taps must not navigate away mid-arrangement.
                            onClick = { if (!reorderMode) onGroupSelected(group) },
                            // The badge image yields to the drag handle in reorder mode —
                            // both compete for the leading slot, and mid-reorder the handle
                            // is the one doing work.
                            icon = if (!reorderMode) {
                                {
                                    IconWithUnreadDot(hasUnread = group.forumId in unreadGroupForumIds) {
                                        GroupBadge(group = group, size = 28.dp)
                                    }
                                }
                            } else {
                                {
                                    DragHandle(
                                        contentDescription = "Reorder ${group.name}",
                                        modifier = Modifier.pointerInput(group.id) {
                                            detectDragGestures(
                                                onDragStart = { startDrag(group.id) },
                                                onDrag = { change, amount ->
                                                    change.consume()
                                                    dragBy(group.id, amount.y)
                                                },
                                                onDragEnd = ::endDrag,
                                                onDragCancel = ::cancelDrag,
                                            )
                                        },
                                    )
                                }
                            },
                            badge = when {
                                // In edit mode the trailing slot offers "leave this group" (#231)
                                // in place of the event badge.
                                reorderMode -> {
                                    {
                                        IconButton(
                                            onClick = {
                                                // Clears any leaveError left over from a
                                                // previous group's dialog that got dismissed
                                                // without going through Cancel/onDismissRequest
                                                // (e.g. a deep link tearing the drawer down
                                                // while an error was showing) — otherwise this
                                                // fresh dialog for a DIFFERENT group would open
                                                // already showing that stale error/Retry.
                                                onAcknowledgeLeaveError()
                                                pendingLeave = group
                                            },
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Leave ${group.name}",
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                                eventCount > 0 -> {
                                    {
                                        GroupEventsBadge(
                                            count = eventCount,
                                            groupName = group.name,
                                            // Same reasoning as the row's own onClick above: a
                                            // rearrange can't be allowed to navigate away.
                                            onClick = { if (!reorderMode) onGroupEventsClick(group) },
                                        )
                                    }
                                }
                                else -> null
                            },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .then(
                                    if (!reorderMode) Modifier
                                    else Modifier.semantics(mergeDescendants = true) {
                                        // Drag is not operable with a screen reader, so offer
                                        // the same move as actions. An action at the list edge
                                        // would do nothing, so it is left out.
                                        customActions = buildList {
                                            if (index > 0) {
                                                add(CustomAccessibilityAction("Move up") { moveRowBy(group.id, -1) })
                                            }
                                            if (index in 0 until lastIndex) {
                                                add(CustomAccessibilityAction("Move down") { moveRowBy(group.id, 1) })
                                            }
                                        }
                                    },
                                )
                                // Displaced rows slide to their new slot so the reorder is
                                // visible; the dragged row itself must not animate — it is
                                // positioned by the finger (translationY below), and a
                                // placement animation would fight the swap compensation.
                                .then(if (dragging) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (dragging) dragOffset else 0f
                                    shadowElevation = if (dragging) 8.dp.toPx() else 0f
                                    // Match the pill shape of the drawer item's highlight so
                                    // the drag shadow isn't a bare rectangle behind it.
                                    shape = CircleShape
                                }
                                .then(
                                    if (!reorderMode) Modifier
                                    else Modifier.pointerInput(group.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { startDrag(group.id) },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragBy(group.id, amount.y)
                                            },
                                            onDragEnd = ::endDrag,
                                            onDragCancel = ::cancelDrag,
                                        )
                                    },
                                ),
                        )
                    }
                    // Opens the in-app group browser (issue #232). This used to link out to
                    // Ravelry's own search page in a real browser.
                    item(key = "find-groups") {
                        NavigationDrawerItem(
                            label = { Text(UiStrings.FIND_GROUPS) },
                            selected = false,
                            onClick = onFindGroups,
                            icon = { Icon(Icons.Default.Search, contentDescription = null) },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                    item(key = "drawer-footer-spacer") { Spacer(Modifier.height(16.dp)) }
                }
                GroupListScrollbar(state = listState, modifier = Modifier.align(Alignment.CenterEnd))
            }
            HorizontalDivider()
            FeedbackDrawerAction(
                isMember = isFeedbackGroupMember,
                joinState = joinState,
                onSendFeedback = onSendFeedback,
                onJoin = onJoinFeedbackGroup,
            )
            HorizontalDivider()
            ProfileFooter(user = user, onClick = onSettingsClick)
        }
    }
}

/**
 * Drawer row for app feedback (issue #57): "Send feedback" once the user is a member of the
 * support group, or "Join feedback group" beforehand — joining is a prerequisite for posting.
 * While a join is in flight the row shows a spinner; a failed join surfaces an inline message.
 */
@Composable
private fun FeedbackDrawerAction(
    isMember: Boolean,
    joinState: JoinState,
    onSendFeedback: () -> Unit,
    onJoin: () -> Unit,
) {
    val joining = joinState is JoinState.Joining
    val label = when {
        isMember -> UiStrings.SEND_FEEDBACK
        joining -> "Joining…"
        else -> "Join feedback group"
    }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = !joining,
                    onClick = if (isMember) onSendFeedback else onJoin,
                    onClickLabel = label,
                    role = Role.Button,
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (joining) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    if (isMember) Icons.AutoMirrored.Filled.Send else Icons.Default.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.bodyLarge)
                if (!isMember && !joining) {
                    Text(
                        text = "Join to report bugs and request features",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (joinState is JoinState.Error) {
            Text(
                text = joinState.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun ProfileFooter(user: RavelryUser?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick, onClickLabel = "Open settings", role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(user, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user?.username?.value ?: "Account",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = UiStrings.SETTINGS,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Overlays an [UnreadDot] on the top-trailing corner of [content] (a drawer row's leading
 * icon) when [hasUnread]. The dot sits on the icon rather than the trailing badge slot,
 * which the group rows already use for the events count / leave control.
 */
@Composable
private fun IconWithUnreadDot(hasUnread: Boolean, content: @Composable () -> Unit) {
    Box {
        content()
        if (hasUnread) {
            UnreadDot(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp),
            )
        }
    }
}

/**
 * Calendar icon + upcoming-event count shown at the trailing edge of a drawer group row.
 * Tapping it opens that group's events (the row itself still selects the feed filter).
 */
@Composable
internal fun GroupEventsBadge(count: Int, groupName: String, onClick: () -> Unit) {
    val label = if (count == 1) "1 upcoming event in $groupName" else "$count upcoming events in $groupName"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Icon(
            Icons.Default.DateRange,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            // 18sp: the icon grows with the count beside it, same size at scale 1.0.
            modifier = Modifier.size(with(LocalDensity.current) { 18.sp.toDp() }).testTag("EventsBadgeIcon"),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Closes an open navigation drawer on system back instead of letting the
 * press fall through and exit the app (issue #38). No-op while the drawer
 * is closed so normal back behavior is unaffected.
 *
 * Also enabled while the drawer is animating: isOpen tracks the *settled*
 * value, which is still Closed for the first half of the opening animation
 * and already Closed for the second half of the closing one — a back press
 * in either window would otherwise fall through and exit the app while the
 * drawer is visibly on screen (e.g. a habitual double-press of back).
 */
@Composable
internal fun CloseDrawerOnBack(drawerState: DrawerState) {
    val scope = rememberCoroutineScope()
    AppBackHandler(enabled = drawerState.isOpen || drawerState.isAnimationRunning) {
        scope.launch { drawerState.close() }
    }
}
