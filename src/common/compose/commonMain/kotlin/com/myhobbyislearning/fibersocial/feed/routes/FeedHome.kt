package com.myhobbyislearning.fibersocial.feed.routes

import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.myhobbyislearning.fibersocial.messages.MessageActionSnackbars
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.events.knownChatIds
import com.myhobbyislearning.fibersocial.feed.BackToDefaultDestination
import com.myhobbyislearning.fibersocial.feed.CloseDrawerOnBack
import com.myhobbyislearning.fibersocial.feed.FeedErrorState
import com.myhobbyislearning.fibersocial.feed.FeedFabs
import com.myhobbyislearning.fibersocial.feed.FeedList
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.FeedState
import com.myhobbyislearning.fibersocial.feed.FeedTopBar
import com.myhobbyislearning.fibersocial.feed.GroupDrawer
import com.myhobbyislearning.fibersocial.feed.LastDestination
import com.myhobbyislearning.fibersocial.feed.NoGroupsOnboarding
import com.myhobbyislearning.fibersocial.feed.MY_POSTS_GROUP_SECTION
import com.myhobbyislearning.fibersocial.feed.MY_POSTS_SHOW_UNREAD
import com.myhobbyislearning.fibersocial.feed.myPostsEmptyMessage
import com.myhobbyislearning.fibersocial.feed.FeedFallbackNote
import com.myhobbyislearning.fibersocial.feed.browse.BrowseSort
import com.myhobbyislearning.fibersocial.feed.browse.BrowseStatus
import com.myhobbyislearning.fibersocial.feed.groupFeedFilterSort
import com.myhobbyislearning.fibersocial.feed.shouldAutoLoadMore
import com.myhobbyislearning.fibersocial.feed.UnreadFilterEmptyState
import com.myhobbyislearning.fibersocial.feed.SORT_GROUP
import com.myhobbyislearning.fibersocial.feed.routeDrawerChoice
import com.myhobbyislearning.fibersocial.feed.myPostsFilterSort
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.feed.backGoesToDefault
import com.myhobbyislearning.fibersocial.feed.filterBlocked
import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.FilterSortChips
import com.myhobbyislearning.fibersocial.ui.FilterSortSheet
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feedback.SupportGroup
import com.myhobbyislearning.fibersocial.messages.MessagesScreen
import com.myhobbyislearning.fibersocial.messages.MESSAGES_SHOW_UNREAD
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.messagesFilterSort
import com.myhobbyislearning.fibersocial.messages.withoutBlockedThreads
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.SettingsViewModel
import com.myhobbyislearning.fibersocial.notifications.SubscribedGroupsStore
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import kotlinx.coroutines.launch

/**
 * The main feed: the drawer, the top bar, the FABs and the body (Messages list, group feed
 * or My Posts). What FeedScreen falls through to when no pushed destination is open.
 *
 * The cross-destination state (the Messages flag, the list states, the unread filter and
 * the pinned fold) is owned and hoisted by FeedScreen — it has to survive this route
 * leaving composition when a topic or settings opens — and arrives here as values plus
 * setters. The flows only the feed chrome reads (the Messages list, the join/leave state,
 * the drawer's unread dots and event counts) are collected here, not in FeedScreen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedHome(
    viewModel: FeedScreenModel,
    state: FeedState,
    // The one stale-capable unwrap of [state] FeedScreen already computed.
    loaded: FeedState.Loaded?,
    showingMessages: Boolean,
    onShowingMessagesChange: (Boolean) -> Unit,
    showingMyPosts: Boolean,
    feedListState: LazyListState,
    messagesListState: LazyListState,
    feedShow: String?,
    onFeedShowChange: (String) -> Unit,
    feedSort: String?,
    onFeedSortChange: (String) -> Unit,
    // The saved My Posts sort id (null: none saved), and the change of it.
    myPostsSort: String?,
    onMyPostsSortChange: (String) -> Unit,
    myPostsShow: String?,
    onMyPostsShowChange: (String) -> Unit,
    myPostsGroup: String?,
    onMyPostsGroupChange: (String) -> Unit,
    pinnedCollapsed: Boolean,
    onTogglePinnedCollapsed: () -> Unit,
    notificationSettings: NotificationSettings?,
    blockedUsersStore: BlockedUsersStore?,
    // Runs the block of a conversation's Report outside this route's composition.
    moderation: ModerationViewModel,
    subscribedGroupsStore: SubscribedGroupsStore?,
    // Runs the subscribe and last-destination writes outside this route's composition.
    settings: SettingsViewModel,
    onOpenTopic: (FeedItem) -> Unit,
    onOpenGroupSearch: () -> Unit,
    onOpenGroupEvents: (Group) -> Unit,
    onOpenGroupChat: (Group, chatId: Long) -> Unit,
    onOpenSettings: () -> Unit,
    onSendFeedback: () -> Unit,
    onNewMessage: () -> Unit,
    onNewTopic: () -> Unit,
    // The chat button shows a "disconnected" mark for a room not joined (chat-7d).
    chatJoinEnabled: Boolean = false,
) {
    val groups = loaded?.groups ?: emptyList()
    val user = loaded?.user
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    val subscribedGroupIds by subscribedGroupsStore?.subscribedGroupIds?.collectAsState()
        ?: remember { mutableStateOf(emptySet<GroupId>()) }
    val messagesState by viewModel.messages.state.collectAsState()
    val messagesFilter by viewModel.messages.filter.collectAsState()
    val messagesView by viewModel.messages.currentView.collectAsState()
    val eventsState by viewModel.events.state.collectAsState()
    val joinState by viewModel.feed.joinState.collectAsState()
    val joinedChat by viewModel.chatMembership.joined.collectAsState()
    val joinedChatLoaded by viewModel.chatMembership.loaded.collectAsState()
    val chatMissed by viewModel.chatRoomHolder.missed.collectAsState()
    // The store is per account: read it when the home shows, so the mark is true for this account.
    if (chatJoinEnabled) LaunchedEffect(Unit) { viewModel.chatMembership.refresh() }
    val leavingGroupId by viewModel.feed.leavingGroupId.collectAsState()
    val leaveError by viewModel.feed.leaveError.collectAsState()
    val drawerUnread by viewModel.feed.drawerUnread.collectAsState()
    val drawerSort by viewModel.feed.drawerSortChoice.collectAsState()
    val drawerShow by viewModel.feed.drawerShowChoice.collectAsState()

    // Per-group upcoming-event counts for the drawer badges. Events listed by several
    // groups are attributed to the first group that listed them (see EventsViewModel).
    val eventCounts: Map<GroupId, Int> = when (val s = eventsState) {
        is EventsState.Loaded -> s.events.groupingBy { it.group.id }.eachCount()
        else -> emptyMap()
    }

    // The selected group's chat room, from the same group-page scrape as the event counts.
    // Null when the group shows no chat box (or the first scrape has not finished): no entry then.
    // A failed refresh keeps the ids of the load it was refreshing.
    val selectedChatId: Long? = eventsState.knownChatIds[loaded?.selectedGroup?.id]

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Shared by the drawer's "Find groups" row and the no-groups onboarding state
    // (issue #431). Both open the in-app browser (issue #232).
    val onFindGroups = {
        scope.launch { drawerState.close() }
        onOpenGroupSearch()
    }

    // Composed before CloseDrawerOnBack: the last-composed enabled handler takes Back, so an
    // open drawer still closes first (issue #537).
    val defaultGroup = groups.firstOrNull()
    BackToDefaultDestination(
        enabled = backGoesToDefault(
            defaultGroupId = defaultGroup?.id,
            selectedGroupId = loaded?.selectedGroup?.id,
            showingMessages = showingMessages,
            showingMyPosts = showingMyPosts,
            drawerIdle = drawerState.isClosed && !drawerState.isAnimationRunning,
        ),
        onBack = {
            onShowingMessagesChange(false)
            defaultGroup?.let { viewModel.feed.selectGroup(it) }
        },
    )
    CloseDrawerOnBack(drawerState)

    val title = when {
        showingMessages -> UiStrings.MESSAGES
        showingMyPosts -> UiStrings.POSTS
        else -> loaded?.selectedGroup?.name ?: "FiberSocial"
    }
    val selectedGroup = loaded?.selectedGroup
    // What the chrome treats as the active feed selection. Messages overrides the feed's own
    // selection without clearing it, so while it's up neither the group rows nor "Posts" may
    // paint as selected and the top bar must drop the group badge — otherwise two
    // destinations look active at once and the badge contradicts the title.
    val chromeSelectedGroup = if (showingMessages) null else selectedGroup

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            GroupDrawer(
                groups = groups,
                selectedGroup = chromeSelectedGroup,
                myPostsSelected = showingMyPosts && !showingMessages,
                onMyPostsSelected = {
                    scope.launch { drawerState.close() }
                    onShowingMessagesChange(false)
                    viewModel.feed.selectMyPosts()
                },
                messagesSelected = showingMessages,
                onMessagesSelected = {
                    scope.launch { drawerState.close() }
                    onShowingMessagesChange(true)
                    // The Messages leg of the issue #381 persist; the Posts and group
                    // rows persist theirs inside selectMyPosts/selectGroup.
                    settings.saveLastDestination(LastDestination.Messages)
                },
                messagesHasUnread = drawerUnread.messagesHaveUnread,
                unreadGroupForumIds = drawerUnread.unreadGroupForumIds,
                myPostsHasUnread = drawerUnread.yourPostsHasUnread,
                eventCounts = eventCounts,
                user = user,
                isFeedbackGroupMember = groups.any { it.permalink == SupportGroup.PERMALINK },
                joinState = joinState,
                onSendFeedback = {
                    scope.launch { drawerState.close() }
                    onSendFeedback()
                },
                onJoinFeedbackGroup = { viewModel.feed.joinSupportGroup(SupportGroup.PERMALINK) },
                onGroupSelected = { group ->
                    scope.launch { drawerState.close() }
                    onShowingMessagesChange(false)
                    viewModel.feed.selectGroup(group)
                },
                onReorder = { viewModel.feed.reorderGroups(it) },
                drawerSort = drawerSort,
                drawerShow = drawerShow,
                onDrawerChoice = { group, optionId ->
                    routeDrawerChoice(
                        group,
                        optionId,
                        onSort = viewModel.feed::setDrawerSortChoice,
                        onShow = viewModel.feed::setDrawerShowChoice,
                    )
                },
                onFindGroups = onFindGroups,
                isRefreshing = state is FeedState.Refreshing,
                onRefresh = {
                    viewModel.feed.refreshGroups()
                    // Re-check the unread dots on a drawer pull-to-refresh (unread indicators).
                    viewModel.feed.refreshDrawerUnread()
                },
                onLeaveGroup = { group -> viewModel.feed.leaveGroup(group) },
                leavingGroupId = leavingGroupId,
                leaveError = leaveError,
                onAcknowledgeLeaveError = { viewModel.feed.acknowledgeLeaveError() },
                onGroupEventsClick = { group ->
                    scope.launch { drawerState.close() }
                    onOpenGroupEvents(group)
                },
                onSettingsClick = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                },
            )
        },
    ) {
        val messageSnackbars = remember { SnackbarHostState() }
        if (showingMessages) {
            MessageActionSnackbars(
                events = viewModel.messages.actionEvents,
                hostState = messageSnackbars,
                onUndoSave = { ids ->
                    viewModel.messages.moveToInbox(ids) {
                        viewModel.feed.refreshMessagesUnreadAfterReading()
                    }
                },
            )
        }
        // The shared filter-and-sort sheet (#779). It replaces the old two-item dropdown.
        // FeedScreen owns the saved choices of each screen (the feed's and My Posts' are separate).
        val filterSort = if (showingMessages) {
            messagesFilterSort(messagesFilter, messagesView)
        } else if (showingMyPosts) {
            myPostsFilterSort(myPostsShow, myPostsGroup, myPostsSort, groups)
        } else {
            groupFeedFilterSort(feedShow, feedSort)
        }
        var filterSheetOpen by remember { mutableStateOf(false) }
        // Which screen's sheet was last composed, to close a sheet left open across the switch.
        var sheetForMessages by remember { mutableStateOf(showingMessages) }
        val applyFilterChoice = { group: ChoiceGroup, optionId: String ->
            if (showingMessages) {
                viewModel.messages.setUnreadOnly(optionId == MESSAGES_SHOW_UNREAD)
            } else if (showingMyPosts && group.id == SORT_GROUP) {
                onMyPostsSortChange(optionId)
            } else if (showingMyPosts && group.id == MY_POSTS_GROUP_SECTION) {
                onMyPostsGroupChange(optionId)
            } else if (showingMyPosts) {
                onMyPostsShowChange(optionId)
            } else if (group.id == SORT_GROUP) {
                onFeedSortChange(optionId)
            } else {
                onFeedShowChange(optionId)
            }
        }
        // A new sort starts at the top: the list reloads from page 1 in the new order.
        val sortKey = Triple(
            MyPostsSort.fromId(myPostsSort), myPostsShow == MY_POSTS_SHOW_UNREAD, myPostsGroup,
        )
        var shownSortKey by remember { mutableStateOf(sortKey) }
        LaunchedEffect(sortKey) {
            if (sortKey != shownSortKey) {
                shownSortKey = sortKey
                feedListState.scrollToItem(0)
            }
        }
        // The same for the group feed's Show and Sort choices (#779).
        val groupViewKey = BrowseStatus.fromId(feedShow) to BrowseSort.fromId(feedSort)
        var shownGroupViewKey by remember { mutableStateOf(groupViewKey) }
        LaunchedEffect(groupViewKey) {
            if (groupViewKey != shownGroupViewKey) {
                shownGroupViewKey = groupViewKey
                feedListState.scrollToItem(0)
            }
        }
        // A new filter or search starts at the top: the list reloads from page 1.
        // Only a real change scrolls: FeedHome also composes again after a conversation closes.
        val messagesFilterKey = messagesFilter.unreadOnly to messagesFilter.query
        var shownMessagesFilterKey by remember { mutableStateOf(messagesFilterKey) }
        LaunchedEffect(messagesFilterKey) {
            if (messagesFilterKey != shownMessagesFilterKey) {
                shownMessagesFilterKey = messagesFilterKey
                messagesListState.scrollToItem(0)
            }
        }
        val filterAvailable = showingMessages ||
            !(loaded != null && groups.isEmpty() && !showingMyPosts)
        // A sheet left open must not come back by itself when the filter returns. Messages has
        // its own choices, so a sheet open on the feed closes when Messages comes up, and the
        // other way round.
        LaunchedEffect(filterAvailable, showingMessages) {
            if (!filterAvailable || showingMessages != sheetForMessages) filterSheetOpen = false
            sheetForMessages = showingMessages
        }
        if (filterSheetOpen && filterAvailable) {
            FilterSortSheet(
                state = filterSort,
                onSelect = applyFilterChoice,
                onDismiss = { filterSheetOpen = false },
                onSearchChange = { viewModel.messages.setSearchText(it) },
                onSearchSubmit = { viewModel.messages.applySearch() },
            )
        }
        Scaffold(
            snackbarHost = { SnackbarHost(messageSnackbars) },
            topBar = {
                Column {
                    FeedTopBar(
                        title = title,
                        selectedGroup = chromeSelectedGroup,
                        onOpenDrawer = {
                            viewModel.feed.acknowledgeJoinError()
                            scope.launch { drawerState.open() }
                        },
                        filterSort = filterSort,
                        onOpenFilterSheet = { filterSheetOpen = true },
                        // Messages has its own choices in the same sheet (unread only and a
                        // search). While the no-groups onboarding is up the filter is hidden:
                        // there are no topics to filter yet, and the onboarding deliberately
                        // wins over the filter's empty state below.
                        showFilter = filterAvailable,
                    )
                    // An active choice is never hidden: its chip stays under the bar (#779).
                    if (filterAvailable) {
                        FilterSortChips(
                            state = filterSort,
                            onClear = applyFilterChoice,
                            onClearSearch = { viewModel.messages.clearSearch() },
                        )
                    }
                }
            },
            floatingActionButton = {
                // Messages gets the FAB slot the feed's own FABs vacate here (issue #374):
                // "New topic" and the events shortcut both act on the topic feed that
                // Messages has replaced, so the slot is free for "New message".
                if (showingMessages) {
                    FloatingActionButton(
                        onClick = onNewMessage,
                        modifier = Modifier.testTag("NewMessageFab"),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = UiStrings.NEW_MESSAGE)
                    }
                } else if (loaded != null && groups.isNotEmpty()) {
                    FeedFabs(
                        selectedGroup = loaded.selectedGroup,
                        // Null — hiding the bell — whenever the kind is off, no store is
                        // wired (previews/tests), or the settings are still loading: a bell
                        // rendered from a not-yet-known setting would flip under the user.
                        subscribedGroupIds = subscribedGroupIds.takeIf {
                            subscribedGroupsStore != null && notificationSettings?.groupPostsEnabled == true
                        },
                        onToggleSubscribe = { group, subscribe ->
                            settings.setSubscribed(group.id, subscribe)
                        },
                        onGroupEventsClick = onOpenGroupEvents,
                        onGroupChatClick = selectedChatId?.let { chatId ->
                            { group -> onOpenGroupChat(group, chatId) }
                        },
                        chatDisconnected = chatJoinEnabled && joinedChatLoaded && selectedChatId != null &&
                            joinedChat?.chatId != selectedChatId,
                        // Missed lines are counted for the joined room only, so another group's
                        // button shows none.
                        chatMissed = chatMissed.takeIf { chatJoinEnabled && joinedChat?.chatId == selectedChatId } ?: 0,
                        onNewTopicClick = onNewTopic,
                    )
                }
            },
        ) { padding ->
            // Messages replaces the feed content while keeping the drawer and top bar, so the
            // user can navigate back out to Posts or a group (issue #370, epic #365).
            // Blocked-user filtering (issue #410): a conversation whose counterpart is
            // blocked is dropped entirely from the mailbox, reactively — see
            // filterBlockedThreads.
            val displayedMessagesState = remember(messagesState, blockedUsernames) {
                withoutBlockedThreads(messagesState, blockedUsernames)
            }
            if (showingMessages) MessagesScreen(
                state = displayedMessagesState,
                onRefresh = { viewModel.messages.refresh() },
                // NOT refresh(): retry has to work from the error state, where refresh has
                // no loaded content to refresh and would no-op (bug #330 on the events
                // screen). retry() always restarts the load.
                onRetry = { viewModel.messages.retry() },
                onLoadMore = { viewModel.messages.loadMore() },
                // Opens the conversation detail (issue #371), which also marks it read.
                //
                // THE MARK-READ RACE, closed here: the lambda handed over is the drawer
                // dot's re-probe, and openThread() guarantees it runs only after every
                // mark_read POST has returned. Firing it next to them instead would let
                // the GET win and report the pre-read state, re-lighting the very dot
                // reading the thread just cleared — the trap documented on
                // FeedViewModel.refreshMessagesUnreadAfterReading and on
                // RavelryApiClient.markMessageRead.
                onThreadClick = { thread ->
                    viewModel.messages.openThread(thread.rootId) {
                        viewModel.feed.refreshMessagesUnreadAfterReading()
                    }
                },
                modifier = Modifier.padding(padding),
                listState = messagesListState,
                onViewChange = { viewModel.messages.showView(it) },
                filter = messagesFilter,
                actionsFor = { thread -> messageThreadActions(viewModel, thread, moderation) },
            )
            else when (val s = state) {
                // Loading is handled by the full-page LaunchLoadingScreen early-return in
                // FeedScreen (issue #233), so it never reaches the Scaffold; this arm only
                // keeps the sealed `when` exhaustive.
                FeedState.Loading -> Unit

                // Recovery must go through load(), not refresh(): refresh() no-ops
                // unless the state is Loaded, so from Error it can never leave the
                // error screen.
                is FeedState.Error -> PullToRefreshBox(
                    refreshing = false,
                    onRefresh = { viewModel.feed.load() },
                    modifier = Modifier.padding(padding),
                ) {
                    FeedErrorState(
                        rawMessage = s.message,
                        onRetry = { viewModel.feed.load() },
                    )
                }

                // One arm for both: a Refreshing state is the stale Loaded snapshot under the pull
                // spinner, so the list is composed once from `loaded` (the same unwrap FeedScreen
                // passes in) with `refreshing` set.
                is FeedState.Loaded, is FeedState.Refreshing -> if (loaded != null) {
                    val refreshing = s is FeedState.Refreshing
                    // Switching groups (issue #214) empties the content while the new group
                    // loads: show a centered spinner over the blank area instead of an empty
                    // list under the pull indicator. A normal refresh keeps its stale content.
                    // (This still gates on the RAW item list, not the filtered one below — it's
                    // asking "is there any previous content at all yet", not "did the filter
                    // match anything".)
                    if (refreshing && loaded.items.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(padding),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    } else PullToRefreshBox(
                        refreshing = refreshing,
                        onRefresh = { viewModel.feed.refresh() },
                        modifier = Modifier.padding(padding),
                    ) {
                        // Both screens show what Ravelry lists: no client filter of unread rows. A list
                        // that fell back to the plain list says so instead (#779).
                        val displayedItems = filterBlocked(loaded.items, blockedUsernames)
                        val groupShow = BrowseStatus.fromId(feedShow)
                        val serverFiltered = loaded.fallbackNote == null && if (showingMyPosts) {
                            loaded.myPostsView.usesBrowse
                        } else {
                            groupShow != BrowseStatus.ANY || BrowseSort.fromId(feedSort) != BrowseSort.DEFAULT
                        }
                        val emptyMessage = when {
                            loaded.fallbackNote != null -> null
                            showingMyPosts -> myPostsEmptyMessage(loaded.myPostsView)
                            groupShow == BrowseStatus.UNREAD -> UiStrings.NO_UNREAD_TOPICS
                            groupShow == BrowseStatus.MINE -> "You have not started a topic here"
                            else -> null
                        }
                        // The Q5 rule for a list with no card to scroll (an empty list only): load up to
                        // MAX_AUTO_LOAD_PAGES by itself, then wait for the "Load more" button.
                        var autoLoaded by remember(serverFiltered, groupShow, feedSort, myPostsShow, myPostsGroup) {
                            mutableStateOf(0)
                        }
                        LaunchedEffect(displayedItems.size, loaded.hasMore, loaded.loadingMore, autoLoaded) {
                            if (serverFiltered && displayedItems.isEmpty() &&
                                shouldAutoLoadMore(loaded.hasMore, loaded.loadingMore, autoLoaded)
                            ) {
                                autoLoaded++
                                viewModel.feed.loadMore()
                            }
                        }
                        // A brand-new Ravelry user with no groups would otherwise land on a
                        // blank page (issue #431) — welcome them and point at the same
                        // in-app group browser the drawer offers. Checked before the
                        // unread filter so toggling the filter can't replace the onboarding
                        // with a misleading "No unread topics". Group feed only: Messages has
                        // its own empty presentation; My Posts renders a bare empty list for
                        // a zero-groups user — a known gap tracked as issue #456.
                        Column(modifier = Modifier.fillMaxSize()) {
                            loaded.fallbackNote?.let { FeedFallbackNote(it) }
                            if (loaded.groups.isEmpty() && !loaded.myPosts) {
                                NoGroupsOnboarding(onFindGroups = onFindGroups)
                            } else if (emptyMessage != null && displayedItems.isEmpty()) {
                                UnreadFilterEmptyState(
                                    message = emptyMessage,
                                    hasMore = loaded.hasMore,
                                    loadingMore = loaded.loadingMore,
                                    onLoadMore = {
                                        autoLoaded = 0
                                        viewModel.feed.loadMore()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                FeedList(
                                    items = displayedItems,
                                    hasMore = loaded.hasMore,
                                    loadingMore = loaded.loadingMore,
                                    onLoadMore = { viewModel.feed.loadMore() },
                                    listState = feedListState,
                                    pinnedCollapsed = pinnedCollapsed,
                                    onTogglePinnedCollapsed = onTogglePinnedCollapsed,
                                    pinnedSectionEnabled = !showingMyPosts,
                                    showGroupNames = showingMyPosts,
                                    emptyMessage = emptyMessage,
                                    onTopicClick = onOpenTopic,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
