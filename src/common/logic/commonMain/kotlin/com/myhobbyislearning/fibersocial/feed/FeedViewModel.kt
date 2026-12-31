package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.PerfLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.browse.BrowseSort
import com.myhobbyislearning.fibersocial.feed.browse.BrowseStatus
import com.myhobbyislearning.fibersocial.feed.browse.GroupFeedView
import com.myhobbyislearning.fibersocial.feed.browse.MyPostsView
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.TimeSource
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore

/**
 * Represents the group feed screen state emitted by [FeedViewModel].
 */
sealed class FeedState {
    /** Initial load in progress; no data is available yet. */
    object Loading : FeedState()

    /**
     * Feed data is available and up to date.
     *
     * @property user The authenticated Ravelry user.
     * @property groups All groups the user is a member of, in the user's stored display
     *   order (see [GroupOrderStore]); populates the group drawer.
     * @property selectedGroup The group whose topics are being shown. `null` when the
     *   user belongs to no groups — there is no "all groups" view (issue #97) — or when
     *   [myPosts] is showing (that feed spans all groups, so no single group is selected).
     * @property myPosts Whether the cross-group "My Posts" feed (topics the user has
     *   posted in) is being shown instead of a group's topics. Mutually exclusive with a
     *   non-null [selectedGroup].
     * @property items Feed items for the selected group, sorted newest-reply-first.
     * @property hasMore Whether [selectedGroup] has further pages of topics beyond
     *   [items] (issue #106). Always `false` when [selectedGroup] is `null`.
     * @property loadingMore Whether a [FeedViewModel.loadMore] fetch is in flight — the
     *   feed screen shows a footer spinner while this is `true`.
     * @property nextPage The page [FeedViewModel.loadMore] will request next.
     * @property fallbackNote Set when the sort or filter chosen for the group could not be read
     *   from Ravelry and [items] is the plain list of the group instead (issue #779). The feed
     *   shows these words above the list, and [FeedViewModel.loadMore] keeps paging the plain list.
     * @property view The group feed view (Show and Sort choices) that [items] were built with.
     *   [FeedViewModel.loadMore] pages by this view, not by the choices as they are now, so a
     *   list never gets a page of another view.
     * @property myPostsView The same for My Posts: the view [items] were built with. A My Posts list
     *   that fell back to the plain list has the sort of the chosen view only.
     */
    data class Loaded(
        val user: RavelryUser,
        val groups: List<Group>,
        val selectedGroup: Group?,
        val items: List<FeedItem>,
        val hasMore: Boolean = false,
        val loadingMore: Boolean = false,
        val nextPage: Int = 2,
        val myPosts: Boolean = false,
        val fallbackNote: String? = null,
        val view: GroupFeedView = GroupFeedView.DEFAULT,
        val myPostsView: MyPostsView = MyPostsView.DEFAULT,
    ) : FeedState()

    /**
     * A refresh is in progress; [stale] holds the last known good data for display.
     *
     * @property stale The previously loaded state shown while new data is fetched.
     */
    data class Refreshing(val stale: Loaded) : FeedState()

    /**
     * A load or refresh failed.
     *
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : FeedState()
}

/** State of an in-flight "join the support group" action (the drawer's feedback button). */
sealed class JoinState {
    /** No join in flight. */
    object Idle : JoinState()

    /** A join request is in flight. */
    object Joining : JoinState()

    /**
     * The join failed.
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : JoinState()
}

/**
 * Platform-agnostic ViewModel that drives the group feed screen.
 *
 * Exposes a [state] flow consumed by platform ViewModels (e.g. `FeedAndroidViewModel`).
 *
 * @param repository Feed data source.
 * @param scope Coroutine scope tied to the ViewModel's lifecycle.
 * @param groupOrderStore Persisted group display order; its first group is the default
 *   group opened on load (issue #97).
 * @param groupLastViewedStore Persisted per-group last-viewed timestamps, backing the
 *   drawer's activity dots (issue #350 part 3).
 * @param lastDestinationStore Persisted last viewed feed destination (issue #381), so a
 *   relaunch reopens where the user was instead of the first group. Defaulted to `null`
 *   (no persistence, today's behaviour) — the Messages leg of the restore lives in
 *   `FeedScreen`, which shares the same store.
 * @param viewStateStore Persisted filter-and-sort choices of the signed-in account (issue #779).
 *   Defaulted to `null` (nothing saved, today's behaviour). See [showChoice].
 * @param onUserKnown Called with the signed-in user right after the user is fetched and before
 *   any feed state with that user is published. The hosts select the account of the blocked-users
 *   store here, so the first frame of the feed is already filtered. The second argument is
 *   [AccountSelection.generation] as read before the request for the user. Pass it to
 *   [AccountSelection.selectIf], so a sign-out after the request refuses the select.
 * @param now Current epoch millis. Injectable so tests can drive the last-viewed
 *   comparison deterministically instead of racing the wall clock.
 */
class FeedViewModel(
    private val repository: FeedRepository,
    private val scope: CoroutineScope,
    private val groupOrderStore: GroupOrderStore,
    private val groupLastViewedStore: GroupLastViewedStore,
    private val lastDestinationStore: LastDestinationStore? = null,
    private val viewStateStore: ViewStateStore? = null,
    private val onUserKnown: suspend (RavelryUser, Long) -> Unit = { _, _ -> },
    private val blockedUsersStore: BlockedUsersStore? = null,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : SessionScoped {
    private val _state = MutableStateFlow<FeedState>(FeedState.Loading)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Observable feed state. */
    val state: StateFlow<FeedState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    private val _showChoice = MutableStateFlow<String?>(null)

    /**
     * The id of the feed's saved "Show" choice, or null when none was saved (or no account is
     * known yet). One choice for every group. The ids belong to the screen: an id that no
     * option has counts as the default there, so a stored id from another release is harmless.
     * Filled from the store once the account is known, and cleared by [reset].
     */
    val showChoice: StateFlow<String?> = _showChoice.asStateFlow()

    private val _myPostsSortChoice = MutableStateFlow<String?>(null)

    /**
     * The id of My Posts' saved "Sort" choice (a [MyPostsSort.id]), or null when none was saved
     * (or no account is known yet). An id that no [MyPostsSort] has counts as the default
     * ([MyPostsSort.DEFAULT]), so a stored id from another release is harmless. Filled from
     * the store once the account is known, and cleared by [reset].
     */
    val myPostsSortChoice: StateFlow<String?> = _myPostsSortChoice.asStateFlow()

    private val myPostsSort: MyPostsSort get() = MyPostsSort.fromId(_myPostsSortChoice.value)

    private val _myPostsShowChoice = MutableStateFlow<String?>(null)

    /**
     * The id of My Posts' saved "Show" choice (`all` or `unread`), or null when none was saved. An
     * id that is not `unread` counts as all posts. Separate from the group feed's [showChoice].
     * Filled from the store once the account is known, and cleared by [reset].
     */
    val myPostsShowChoice: StateFlow<String?> = _myPostsShowChoice.asStateFlow()

    private val _myPostsGroupChoice = MutableStateFlow<String?>(null)

    /**
     * The saved "Group" choice of My Posts: the forum id (as text) of the one group to show, or
     * null for every group. An id of a group the user is not in any more counts as every group
     * (see [myPostsViewFor]). Filled from the store once the account is known, and cleared by [reset].
     */
    val myPostsGroupChoice: StateFlow<String?> = _myPostsGroupChoice.asStateFlow()

    /**
     * The My Posts view the saved choices give for a user whose groups are [groups]. A group
     * choice names a group only while the user still belongs to it.
     */
    private fun myPostsViewFor(groups: List<Group>): MyPostsView {
        val forumId = _myPostsGroupChoice.value?.toLongOrNull()
            ?.let { id -> groups.firstOrNull { it.forumId.value == id }?.forumId }
        return MyPostsView(
            unreadOnly = _myPostsShowChoice.value == MY_POSTS_SHOW_UNREAD,
            forumId = forumId,
            sort = myPostsSort,
        )
    }

    // True once the user picked a My Posts Show or Group choice in this session (see [myPostsSortSet]).
    private var myPostsShowSet = false
    private var myPostsGroupSet = false

    private val _drawerSortChoice = MutableStateFlow<String?>(null)

    /**
     * The id of the drawer's saved "Sort" choice (a [DrawerSort.id]), or null when none was saved
     * (or no account is known yet). An id that no [DrawerSort] has counts as the custom order.
     * Only a view: it never changes the stored group order. Filled from the store once the
     * account is known, and cleared by [reset].
     */
    val drawerSortChoice: StateFlow<String?> = _drawerSortChoice.asStateFlow()

    private val _drawerShowChoice = MutableStateFlow<String?>(null)

    /**
     * The drawer's saved "Show" choice: [DRAWER_SHOW_UNREAD] for the groups with the unread dot
     * only, or null (any other id counts as all groups). Filled like [drawerSortChoice].
     */
    val drawerShowChoice: StateFlow<String?> = _drawerShowChoice.asStateFlow()

    // True once the user picked a drawer choice in this session (see [myPostsSortSet]).
    private var drawerSortSet = false
    private var drawerShowSet = false

    private val _feedSortChoice = MutableStateFlow<String?>(null)

    /**
     * The id of the group feed's saved "Sort" choice (a [BrowseSort.id]), or null when none was
     * saved (or no account is known yet). Like [showChoice] it is one choice for every group. An
     * id that no [BrowseSort] has counts as the default, newest activity. Filled from the store
     * once the account is known, and cleared by [reset].
     */
    val feedSortChoice: StateFlow<String?> = _feedSortChoice.asStateFlow()

    // What the group feed shows: the saved Show and Sort choices. The default view stays on the
    // JSON list; any other view reads discuss/browse (see FeedRepository.getFeedItemsPage).
    private val groupView: GroupFeedView
        get() = GroupFeedView(
            show = BrowseStatus.fromId(_showChoice.value),
            sort = BrowseSort.fromId(_feedSortChoice.value),
        )

    // Same as [showChoiceSet], for the group feed's sort.
    private var feedSortSet = false

    // Same as [showChoiceSet], for the My Posts sort.
    private var myPostsSortSet = false

    // True once the user picked a Show choice in this session. The load of the saved choice,
    // which can finish later, must not replace it.
    private var showChoiceSet = false

    // True once the saved choices of this session's account were read. [announceUser] can run
    // more than once in a session, but the saved choices are read once.
    private var viewStateLoaded = false

    private val _joinState = MutableStateFlow<JoinState>(JoinState.Idle)

    /** Observable state of a "join the support group" action (see [joinSupportGroup]). */
    val joinState: StateFlow<JoinState> = _joinState.asStateFlow()

    private val _leavingGroupId = MutableStateFlow<GroupId?>(null)

    /** Id of the group currently being left (see [leaveGroup]), or null — drives the
     *  leave confirmation's spinner (issue #231). */
    val leavingGroupId: StateFlow<GroupId?> = _leavingGroupId.asStateFlow()

    private val _leaveError = MutableStateFlow<String?>(null)

    /**
     * Human-readable message from the most recent failed [leaveGroup] call, or null.
     * A non-session failure previously left the confirmation dialog auto-dismissing as
     * if the leave had succeeded, with the group silently staying in the drawer and no
     * indication anything went wrong (issue #263) — this lets the dialog surface the
     * failure and offer a retry instead.
     */
    val leaveError: StateFlow<String?> = _leaveError.asStateFlow()

    private val _drawerUnread = MutableStateFlow(DrawerUnread())
    private var drawerUnreadJob: Job? = null

    // True once a dots pass has finished in this session; see refreshMessagesDotAfterBlockChange.
    private var dotsProbed = false

    // The one messages-dot re-probe in flight (a read or a block change): a new one cancels it,
    // so an older answer cannot land after a newer one (issue #814).
    private var messagesDotJob: Job? = null

    // Counts the block changes that started a re-probe. A dots pass that began before one
    // read the old blocked set, so its messages answer is dropped (issue #814).
    private var blockChanges = 0

    // The in-flight refresh or group/Posts switch. A new switch cancels it, so a late result
    // cannot overwrite the destination the user chose last (issue #537).
    private var switchJob: Job? = null

    /**
     * Counts account resets ([resetSession]). Every job that outlives the call that started
     * it captures this when it starts and drops its result, and its store writes, when the
     * value has changed: a request of the old account must not touch the next account.
     */
    private var sessionGeneration = 0

    // In-memory mirror of groupLastViewedStore, loaded on first use. Held here (rather
    // than re-read per call) so markGroupViewed and refreshDrawerUnread work off one
    // authoritative value instead of racing each other through the store.
    private var groupLastViewed: Map<GroupId, Long>? = null

    // Forum ids marked viewed since the in-flight refresh started. That refresh computed
    // its dots from the snapshot it began with, so when it lands it must not re-light a
    // group the user opened in the meantime — the persist-side equivalent is the merge in
    // persistGroupLastViewed.
    private var forumsViewedDuringRefresh = emptySet<ForumId>()

    // One-shot latch for the issue #381 restore. load() is also the error-retry and
    // error-pull-to-refresh path, and those must keep today's behaviour (fall back to the
    // default group) rather than re-applying a stale persisted destination — see
    // consumeRestoredDestination.
    private var lastDestinationRestored = false

    /**
     * Whether the drawer's group rows and "Posts" row should show a dot. Updated by
     * [refreshDrawerUnread] — see its doc for when that fires; a fetch failure leaves the
     * previous value rather than clearing the dots. See [DrawerUnread] for what each dot
     * actually means (the two are NOT derived the same way).
     */
    val drawerUnread: StateFlow<DrawerUnread> = _drawerUnread.asStateFlow()

    private suspend fun loadGroupLastViewed(generation: Int): Map<GroupId, Long> {
        groupLastViewed?.let { return it }
        // Read before the suspending load: an account that becomes known during the read
        // does not make this (possibly empty) result the account's map.
        val knownBeforeRead = accountKnown
        val loaded = groupLastViewedStore.load() ?: emptyMap()
        // A stale caller must not seed the new account's cache with the old account's map. Nor
        // may a read before the account is known: the store reads nothing then, and an empty
        // map in the cache would replace the account's real map on the next write.
        if (generation == sessionGeneration && knownBeforeRead) groupLastViewed = loaded
        return loaded
    }

    /**
     * Records [destination] as the feed the user is now on (issue #381), so the next app
     * launch reopens there. [markGroupViewed]'s precedent: the UI has already switched
     * synchronously, only the persist is deferred to [scope].
     */
    private fun persistLastDestination(destination: LastDestination) {
        val store = lastDestinationStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) store.save(destination)
        }
    }

    /**
     * Sets the feed's Show choice to [optionId] and saves it for the signed-in account. The UI
     * changes at once. The save runs in [scope], and a reset before it runs drops it.
     *
     * While a group's feed shows, a choice that changes what the group feed shows reloads it from
     * page 1 (see [reloadGroupFeed]). My Posts keeps its client-side unread filter.
     */
    fun setShowChoice(optionId: String) {
        val previous = groupView
        val previousChoices = SavedGroupChoices(_showChoice.value, _feedSortChoice.value)
        showChoiceSet = true
        _showChoice.value = optionId
        val store = viewStateStore
        val generation = sessionGeneration
        if (store != null) {
            scope.launch {
                if (generation == sessionGeneration) {
                    store.save(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SHOW_CHOICE, optionId)
                }
            }
        }
        reloadGroupFeed(previous, previousChoices)
    }

    /**
     * Sets the group feed's Sort choice to [optionId] (a [BrowseSort.id]) and saves it for the
     * signed-in account. Works like [setShowChoice]: the open group reloads from page 1 in the
     * new order. A sort other than newest activity reads `discuss/browse`.
     */
    fun setFeedSortChoice(optionId: String) {
        val previous = groupView
        val previousChoices = SavedGroupChoices(_showChoice.value, _feedSortChoice.value)
        feedSortSet = true
        _feedSortChoice.value = optionId
        saveFeedChoice(KeyValueViewStateStore.SORT_CHOICE, optionId)
        reloadGroupFeed(previous, previousChoices)
    }

    // Puts the group feed's two choices back to [saved], after a switch failed.
    private fun restoreGroupChoices(saved: SavedGroupChoices) {
        if (_showChoice.value != saved.show) {
            _showChoice.value = saved.show
            if (saved.show != null) saveFeedChoice(KeyValueViewStateStore.SHOW_CHOICE, saved.show)
            else removeFeedChoice(KeyValueViewStateStore.SHOW_CHOICE)
        }
        if (_feedSortChoice.value != saved.sort) {
            _feedSortChoice.value = saved.sort
            if (saved.sort != null) saveFeedChoice(KeyValueViewStateStore.SORT_CHOICE, saved.sort)
            else removeFeedChoice(KeyValueViewStateStore.SORT_CHOICE)
        }
    }

    private fun saveFeedChoice(choice: String, optionId: String) {
        val store = viewStateStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) store.save(KeyValueViewStateStore.FEED_SCREEN, choice, optionId)
        }
    }

    private fun removeFeedChoice(choice: String) {
        val store = viewStateStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) store.remove(KeyValueViewStateStore.FEED_SCREEN, choice)
        }
    }

    /**
     * Reloads the open group from page 1 when the choices changed what the group feed shows
     * (compared with [previous]). The list is blank until the page lands, as in a group switch.
     * If the reload throws (a session expiry, or the JSON list failing), the old list shows again
     * and the choices go back to those that belong to it, so the sheet never names a view the
     * list is not in. With several changes in a row (or a group switch after a change), these are
     * the choices before the first of them: see [switchFallbackChoices]. A browse page that
     * cannot be read does not throw: the repository answers with the plain list and a note.
     * Nothing changes while My Posts, Messages or no group shows.
     */
    private fun reloadGroupFeed(previous: GroupFeedView, previousChoices: SavedGroupChoices) {
        val view = groupView
        if (view == previous) return
        val current = switchableFeed()?.takeIf { it.selectedGroup != null && !it.myPosts } ?: return
        val group = current.selectedGroup ?: return
        AppLog.d("FeedViewModel.reloadGroupFeed(${group.name}) show=${view.show.param} sort=${view.sort.param}")
        // The choices that go with the fallback list: those before the first change in a row.
        switchFallbackChoices = (if (switchFallback != null) switchFallbackChoices else null) ?: previousChoices
        switchFeed(
            name = "reloadGroupFeed",
            startLog = "FeedViewModel.reloadGroupFeed(${group.name})",
            target = LastDestination.Group(group.id),
            alreadyShowing = { false },
            onSwitching = {},
            blank = { it.copy(fallbackNote = null) },
            fetch = { repository.getFeedItemsPage(group, page = 1, view = view) },
            loaded = { stale, page ->
                FeedState.Loaded(
                    user = stale.user,
                    groups = stale.groups,
                    selectedGroup = group,
                    items = page.items,
                    hasMore = page.hasMore,
                    fallbackNote = page.fallbackNote,
                    view = page.view,
                )
            },
        )
    }

    /** Sets the drawer's sort to [optionId] (a [DrawerSort.id]) and saves it for the account. */
    fun setDrawerSortChoice(optionId: String) {
        drawerSortSet = true
        _drawerSortChoice.value = optionId
        saveDrawerChoice(KeyValueViewStateStore.SORT_CHOICE, optionId)
    }

    /** Sets the drawer's Show choice to [optionId] (see [drawerShowChoice]) and saves it. */
    fun setDrawerShowChoice(optionId: String) {
        drawerShowSet = true
        _drawerShowChoice.value = optionId
        saveDrawerChoice(KeyValueViewStateStore.SHOW_CHOICE, optionId)
    }

    private fun saveDrawerChoice(choice: String, optionId: String) {
        val store = viewStateStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) store.save(KeyValueViewStateStore.DRAWER_SCREEN, choice, optionId)
        }
    }

    /**
     * Sets My Posts' sort to the option [optionId] (a [MyPostsSort.id]) and saves it for the
     * signed-in account. See [changeMyPostsChoice] for what a change does to the list.
     */
    fun setMyPostsSortChoice(optionId: String) = changeMyPostsChoice {
        myPostsSortSet = true
        _myPostsSortChoice.value = optionId
        saveMyPostsChoice(KeyValueViewStateStore.SORT_CHOICE, optionId)
    }

    /**
     * Sets My Posts' Show choice to [optionId] (`all` or `unread`) and saves it for the signed-in
     * account. Unread only is read from Ravelry's browse page, not filtered on the client. See
     * [changeMyPostsChoice].
     */
    fun setMyPostsShowChoice(optionId: String) = changeMyPostsChoice {
        myPostsShowSet = true
        _myPostsShowChoice.value = optionId
        saveMyPostsChoice(KeyValueViewStateStore.SHOW_CHOICE, optionId)
    }

    /**
     * Sets My Posts' Group choice to [forumId] (the forum id of a group as text) and saves it for the
     * signed-in account. [MY_POSTS_ALL_GROUPS] clears it. See [changeMyPostsChoice].
     */
    fun setMyPostsGroupChoice(forumId: String) = changeMyPostsChoice {
        myPostsGroupSet = true
        if (forumId == MY_POSTS_ALL_GROUPS) {
            _myPostsGroupChoice.value = null
            removeMyPostsChoice(KeyValueViewStateStore.GROUP_CHOICE)
        } else {
            _myPostsGroupChoice.value = forumId
            saveMyPostsChoice(KeyValueViewStateStore.GROUP_CHOICE, forumId)
        }
    }

    /**
     * Runs [change] (which sets one My Posts choice) and, while My Posts shows, reloads it from
     * page 1 when the choice changed the view. The list is blank until the first page lands, a
     * [loadMore] that is still in flight is dropped (so no row comes twice), and a failed load
     * shows the old list again with the old choices (all three, and the group feed's too: see
     * [switchFallbackChoices]). With several changes in a row, the old choices are those that
     * belong to the list that was on screen before the first of them. A failed load sends the
     * user back the same way a failed [selectMyPosts] does (to the feed shown before). A
     * successful load also saves My Posts as the last destination, because a change made while
     * My Posts' first page loads cancels the switch that would have saved it. A choice that
     * changes nothing reloads nothing. The saves run in [scope], and a reset before they run
     * drops them. A browse page that cannot be read does not throw: the repository answers with
     * the plain list and a note.
     */
    private fun changeMyPostsChoice(change: () -> Unit) {
        val groups = switchableFeed()?.groups.orEmpty()
        val previous = myPostsViewFor(groups)
        val previousChoices = SavedMyPostsChoices(
            _myPostsSortChoice.value, _myPostsShowChoice.value, _myPostsGroupChoice.value,
        )
        change()
        if (myPostsViewFor(groups) == previous) return
        val current = switchableFeed()?.takeIf { it.myPosts } ?: return
        val fallback = fallbackForSwitch(current)
        AppLog.d("FeedViewModel.changeMyPostsChoice() reloads My Posts")
        // The choices that go with the fallback list: those before the first change in a row.
        val fallbackChoices = (if (switchFallback != null) switchFallbackMyPosts else null) ?: previousChoices
        switchFallbackMyPosts = fallbackChoices
        switchFallback = fallback
        switchJob?.cancel()
        // The same blank, loading copy a feed switch shows, so the old order never stays on screen.
        _state.value = FeedState.Refreshing(
            current.copy(
                items = emptyList(), hasMore = false, loadingMore = false, nextPage = 2, fallbackNote = null,
            ),
        )
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        val view = myPostsViewFor(current.groups)
        switchJob = scope.launch {
            val result = try {
                val page = repository.getMyPostsPage(current.groups, page = 1, view = view)
                AppLog.d("changeMyPostsChoice loaded ${page.items.size} items")
                current.copy(
                    items = page.items,
                    hasMore = page.hasMore,
                    loadingMore = false,
                    nextPage = 2,
                    fallbackNote = page.fallbackNote,
                    myPostsView = page.myPostsView,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("changeMyPostsChoice session expired")
                sessionExpirySignal.signal(expiryToken)
                fallback
            } catch (e: Exception) {
                AppLog.error("changeMyPostsChoice error", e)
                fallback
            }
            if (generation != sessionGeneration) return@launch
            val savedGroupChoices = switchFallbackChoices
            switchFallback = null
            switchFallbackMyPosts = null
            switchFallbackChoices = null
            if (result === fallback) {
                restoreMyPostsChoices(fallbackChoices)
                // A group feed change this switch cancelled never restores its own choices.
                if (savedGroupChoices != null) restoreGroupChoices(savedGroupChoices)
            } else {
                val shown = destinationOf(fallback) ?: LastDestination.MyPosts
                if (shown != LastDestination.MyPosts) {
                    persistLastDestinationIfUnchanged(shown, LastDestination.MyPosts)
                }
            }
            _state.value = result
        }
    }

    /** The list on screen has the old view, so the choices and their saved values go back. */
    private fun restoreMyPostsChoices(saved: SavedMyPostsChoices) {
        restoreMyPostsChoice(_myPostsSortChoice, saved.sort, KeyValueViewStateStore.SORT_CHOICE)
        restoreMyPostsChoice(_myPostsShowChoice, saved.show, KeyValueViewStateStore.SHOW_CHOICE)
        restoreMyPostsChoice(_myPostsGroupChoice, saved.group, KeyValueViewStateStore.GROUP_CHOICE)
    }

    private fun restoreMyPostsChoice(flow: MutableStateFlow<String?>, back: String?, choice: String) {
        if (flow.value == back) return
        flow.value = back
        if (back != null) saveMyPostsChoice(choice, back) else removeMyPostsChoice(choice)
    }

    private fun removeMyPostsChoice(choice: String) {
        val store = viewStateStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) store.remove(KeyValueViewStateStore.MY_POSTS_SCREEN, choice)
        }
    }

    private fun saveMyPostsChoice(choice: String, optionId: String) {
        val store = viewStateStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) store.save(KeyValueViewStateStore.MY_POSTS_SCREEN, choice, optionId)
        }
    }

    // Reads the saved choices of the account that just became known (account stores are selected).
    private suspend fun loadViewState(generation: Int) {
        val store = viewStateStore ?: return
        if (viewStateLoaded) return
        viewStateLoaded = true
        val saved = store.load(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SHOW_CHOICE)
        val savedSort = store.load(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.SORT_CHOICE)
        val savedFeedSort = store.load(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SORT_CHOICE)
        val savedMyPostsShow = store.load(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.SHOW_CHOICE)
        val savedMyPostsGroup = store.load(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.GROUP_CHOICE)
        val savedDrawerSort = store.load(KeyValueViewStateStore.DRAWER_SCREEN, KeyValueViewStateStore.SORT_CHOICE)
        val savedDrawerShow = store.load(KeyValueViewStateStore.DRAWER_SCREEN, KeyValueViewStateStore.SHOW_CHOICE)
        if (generation != sessionGeneration) return
        if (drawerSortSet) {
            // Chosen before the account was known: that write was dropped, keep it now.
            _drawerSortChoice.value?.let {
                store.save(KeyValueViewStateStore.DRAWER_SCREEN, KeyValueViewStateStore.SORT_CHOICE, it)
            }
        } else {
            _drawerSortChoice.value = savedDrawerSort
        }
        if (drawerShowSet) {
            _drawerShowChoice.value?.let {
                store.save(KeyValueViewStateStore.DRAWER_SCREEN, KeyValueViewStateStore.SHOW_CHOICE, it)
            }
        } else {
            _drawerShowChoice.value = savedDrawerShow
        }
        if (feedSortSet) {
            _feedSortChoice.value?.let {
                store.save(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SORT_CHOICE, it)
            }
        } else {
            _feedSortChoice.value = savedFeedSort
        }
        if (myPostsSortSet) {
            // Chosen before the account was known: that write was dropped, keep it now.
            _myPostsSortChoice.value?.let {
                store.save(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.SORT_CHOICE, it)
            }
        } else {
            _myPostsSortChoice.value = savedSort
        }
        if (myPostsShowSet) {
            _myPostsShowChoice.value?.let {
                store.save(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.SHOW_CHOICE, it)
            }
        } else {
            _myPostsShowChoice.value = savedMyPostsShow
        }
        if (myPostsGroupSet) {
            _myPostsGroupChoice.value?.let {
                store.save(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.GROUP_CHOICE, it)
            } ?: store.remove(KeyValueViewStateStore.MY_POSTS_SCREEN, KeyValueViewStateStore.GROUP_CHOICE)
        } else {
            _myPostsGroupChoice.value = savedMyPostsGroup
        }
        if (showChoiceSet) {
            // The user chose before the account was known: that write was dropped, keep it now.
            _showChoice.value?.let {
                store.save(KeyValueViewStateStore.FEED_SCREEN, KeyValueViewStateStore.SHOW_CHOICE, it)
            }
        } else {
            _showChoice.value = saved
        }
    }

    /** The destination a feed shows, or null for a feed with neither a group nor My Posts. */
    private fun destinationOf(feed: FeedState.Loaded): LastDestination? = when {
        feed.myPosts -> LastDestination.MyPosts
        else -> feed.selectedGroup?.let { LastDestination.Group(it.id) }
    }

    /**
     * Saves [destination] only while the store still holds [expected]. A switch writes the
     * feed the user sees when it starts, and the target when it succeeds. If the user
     * opened Messages in between, the store no longer holds [expected], so the success
     * must not overwrite Messages (issue #381).
     *
     * The load and the save are two steps, so a Messages write by `FeedHome` (a different
     * store instance over the same key) could land between them. That window is accepted:
     * every [scope] that FeedScreenModels receives is main-confined (Android:
     * `Dispatchers.Main.immediate` in FeedAndroidViewModel; iOS: `MainScope()` in
     * MainViewController), so the two writes cannot run in parallel. On the same scope the
     * start write and this check also keep their launch order.
     */
    private fun persistLastDestinationIfUnchanged(
        expected: LastDestination,
        destination: LastDestination,
    ) {
        val store = lastDestinationStore ?: return
        val generation = sessionGeneration
        scope.launch {
            if (generation != sessionGeneration) return@launch
            val current = store.load()
            // load() can suspend: a reset during the read means the next account owns the store.
            if (generation == sessionGeneration && current == expected) store.save(destination)
        }
    }

    /**
     * Persists the destination for a switch to [target] that starts from [fallback] (issue
     * #381). The store names the feed the user sees now, never the target, until the
     * target loads. Returns the destination written. A feed with no destination of its
     * own writes [target] at once, as before. This is the case for a Loaded feed with no
     * group and not My Posts (a user with no groups): the switch can still fail, and the
     * store then keeps [target]. Accepted: there is no feed to restore on the next launch.
     */
    private fun persistSwitchStart(fallback: FeedState.Loaded, target: LastDestination): LastDestination {
        val visible = destinationOf(fallback) ?: target
        persistLastDestination(visible)
        return visible
    }

    /**
     * The persisted destination to restore, exactly once per ViewModel (issue #381).
     *
     * One-shot because [load] is reused by the error screen's Retry and pull-to-refresh:
     * re-applying the restore there could yank the user away from wherever they had
     * navigated since (e.g. a stale "My Posts" overriding the group they were on when the
     * refresh failed), and per the issue those paths keep today's default-group fallback.
     * The latch is set before the read so even a failed first load consumes the restore.
     */
    private suspend fun consumeRestoredDestination(generation: Int): LastDestination? {
        // Before the account is known the store reads nothing: keep the restore for the load
        // that knows the account.
        if (lastDestinationRestored || generation != sessionGeneration || !accountKnown) return null
        lastDestinationRestored = true
        return lastDestinationStore?.load()
    }

    /**
     * Persists [updated] as the new last-viewed map, merging rather than replacing: each
     * group keeps the LATER of the incoming and currently-cached timestamp.
     *
     * The merge is what makes the slow, networked [refreshDrawerUnread] safe to interleave
     * with an instant [markGroupViewed]. A refresh computes its map from the snapshot it
     * started with; if the user opened a group while it was in flight, a plain overwrite
     * would roll that group's timestamp back and re-light the dot they just cleared.
     * Timestamps only ever move forward, so taking the max is exactly the right reconcile.
     * Keys come from [updated] alone, so pruning of departed groups still applies.
     */
    private suspend fun persistGroupLastViewed(updated: Map<GroupId, Long>, generation: Int) {
        if (generation != sessionGeneration) return
        val current = groupLastViewed ?: emptyMap()
        val merged = updated.mapValues { (id, timestamp) ->
            maxOf(timestamp, current[id] ?: Long.MIN_VALUE)
        }
        if (merged == current) return
        groupLastViewed = merged
        groupLastViewedStore.save(merged)
    }

    /**
     * Records that the user is now looking at [group] and drops its dot (issue #350 part
     * 3) — the action that makes the per-group dots dismissible at all.
     *
     * The dot is cleared from [drawerUnread] synchronously so the drawer updates on this
     * frame; only the persist is deferred to [scope].
     */
    private fun markGroupViewed(group: Group) {
        _drawerUnread.value = _drawerUnread.value.copy(
            unreadGroupForumIds = _drawerUnread.value.unreadGroupForumIds - group.forumId,
        )
        forumsViewedDuringRefresh = forumsViewedDuringRefresh + group.forumId
        val generation = sessionGeneration
        scope.launch {
            val loaded = loadGroupLastViewed(generation)
            persistGroupLastViewed(loaded + (group.id to now()), generation)
        }
    }

    /**
     * Joins the current user to the group at [permalink] (the app support group, from the
     * drawer's "Join feedback group" button), then reloads so the drawer reflects the new
     * membership. Double-taps are ignored. A session expiry routes to login like any other
     * feed action; other failures land in [JoinState.Error] for the button to surface.
     */
    fun joinSupportGroup(permalink: String) {
        if (_joinState.value is JoinState.Joining) return
        _joinState.value = JoinState.Joining
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                repository.joinGroup(permalink)
                if (generation != sessionGeneration) return@launch
                // Re-scrape memberships so the just-joined group appears and the button
                // flips to "Send feedback"; keep whatever feed the user was viewing
                // (their group, or the My Posts view).
                val viewing = (_state.value as? FeedState.Loaded)
                    ?: (_state.value as? FeedState.Refreshing)?.stale
                val fetched = fetchFeed(
                    selectedGroupId = viewing?.selectedGroup?.id,
                    myPosts = viewing?.myPosts ?: false,
                    generation = generation,
                    expiryToken = expiryToken,
                )
                if (generation != sessionGeneration) return@launch
                _state.value = fetched
                _joinState.value = JoinState.Idle
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("joinSupportGroup session expired")
                _joinState.value = JoinState.Idle
                sessionExpirySignal.signal(expiryToken)
            } catch (e: Exception) {
                if (generation != sessionGeneration) return@launch
                AppLog.error("joinSupportGroup error", e)
                _joinState.value = JoinState.Error(e.message ?: "Couldn't join the group")
            }
        }
    }

    /**
     * Leaves [group] (issue #231), then re-scrapes memberships so it drops out of the
     * drawer. If the user was viewing the group they left, falls back to the default group;
     * otherwise the current selection is kept. No-ops if the feed isn't loaded.
     */
    fun leaveGroup(group: Group) {
        val current = _state.value as? FeedState.Loaded ?: return
        if (_leavingGroupId.value != null) return
        _leaveError.value = null
        _leavingGroupId.value = group.id
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                repository.leaveGroup(group.permalink)
                if (generation != sessionGeneration) return@launch
                val newSelection = if (current.selectedGroup?.id == group.id) null else current.selectedGroup
                val fetched = fetchFeed(
                    selectedGroupId = newSelection?.id,
                    myPosts = current.myPosts,
                    generation = generation,
                    expiryToken = expiryToken,
                )
                if (generation != sessionGeneration) return@launch
                _state.value = fetched
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("leaveGroup session expired")
                sessionExpirySignal.signal(expiryToken)
            } catch (e: Exception) {
                if (generation != sessionGeneration) return@launch
                AppLog.error("leaveGroup error", e)
                _leaveError.value = e.message ?: "Couldn't leave the group"
            } finally {
                if (generation == sessionGeneration) _leavingGroupId.value = null
            }
        }
    }

    /** Clears a stale [leaveError] (e.g. when the leave dialog is canceled/dismissed). */
    fun acknowledgeLeaveError() {
        _leaveError.value = null
    }

    /** Clears a stale [JoinState.Error] (e.g. when the drawer reopens). No-op mid-join. */
    fun acknowledgeJoinError() {
        if (_joinState.value is JoinState.Error) _joinState.value = JoinState.Idle
    }

    /** Sets the session-expired signal. Call only from platform debug tooling. */
    fun forceSessionExpiry() { sessionExpirySignal.signal(sessionExpirySignal.token()) }

    /** Drops the feed into [FeedState.Error]. Call only from platform debug tooling. */
    fun forceError() {
        _state.value = FeedState.Error("Forced from the debug panel")
    }

    /** Performs an initial full load: user → groups → feed items. */
    /**
     * Clears any loaded feed back to [FeedState.Loading]. Call on sign-out so a
     * subsequent login can't flash the previous account's feed, groups, or
     * profile row before its own load() lands.
     */
    fun reset() {
        sessionGeneration++
        switchJob?.cancel()
        switchJob = null
        switchFallback = null
        switchFallbackMyPosts = null
        switchFallbackChoices = null
        drawerUnreadJob?.cancel()
        drawerUnreadJob = null
        dotsProbed = false
        messagesDotJob?.cancel()
        messagesDotJob = null
        groupReconcileJob?.cancel()
        groupReconcileJob = null
        _state.value = FeedState.Loading
        _joinState.value = JoinState.Idle
        _leavingGroupId.value = null
        _leaveError.value = null
        _drawerUnread.value = DrawerUnread()
        // Per-account in-memory caches: the next account must reload its own last-viewed
        // map and may restore its own last destination.
        groupLastViewed = null
        prefetchedUser = null
        accountKnown = false
        forumsViewedDuringRefresh = emptySet()
        lastDestinationRestored = false
        _showChoice.value = null
        showChoiceSet = false
        _myPostsSortChoice.value = null
        myPostsSortSet = false
        _myPostsShowChoice.value = null
        myPostsShowSet = false
        _myPostsGroupChoice.value = null
        myPostsGroupSet = false
        _feedSortChoice.value = null
        feedSortSet = false
        _drawerSortChoice.value = null
        drawerSortSet = false
        _drawerShowChoice.value = null
        drawerShowSet = false
        viewStateLoaded = false
        lastDotsTick = null
    }

    /**
     * Also ignores every request that is still in flight (they are not cancelled): each
     * one drops its result and its store writes, so nothing of the old account lands
     * in the state or in the cleared stores. A request started after the reset is not
     * affected.
     */
    override fun resetSession() {
        reset()
        sessionExpirySignal.drain()
    }

    // The user that [prefetchUser] fetched, for the next [fetchFeed] to use once.
    private var prefetchedUser: RavelryUser? = null

    // True once [onUserKnown] ran for the current session: the account stores are selected.
    private var accountKnown = false

    private suspend fun announceUser(user: RavelryUser, generation: Int, selectionGeneration: Long) {
        if (generation != sessionGeneration) return
        onUserKnown(user, selectionGeneration)
        // A sign-out during the account select started a new session. Do not mark that one known.
        if (generation != sessionGeneration) return
        // The caches were filled (or left empty) before the account was selected.
        if (!accountKnown) groupLastViewed = null
        accountKnown = true
        loadViewState(generation)
    }

    private suspend fun prefetchUser(generation: Int) {
        // Read before the request: a select after a sign-out is refused.
        val selectionGeneration = AccountSelection.generation
        prefetchedUser = try {
            repository.getCurrentUser().also { announceUser(it, generation, selectionGeneration) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    fun load() {
        // A feed that is loaded for this session stays (D19). On Android an activity restart
        // (rotation, dark mode, font size) composes the app again and calls this again, while the
        // view model, and so the loaded feed, lives on. Pull to refresh is [refresh]. Sign-out and
        // an account switch call [reset], which sets Loading, so the next session still loads.
        // A failed load is Error and loads again.
        if (_state.value is FeedState.Loaded || _state.value is FeedState.Refreshing) {
            AppLog.d("FeedViewModel.load() skipped: the feed is already loaded")
            return
        }
        // A load that runs for this session is the only one: a restart during the first load
        // would otherwise start a second full load, which can replace the restored destination
        // (issue #381) and clear a group's dot. A new session (reset) has a new generation.
        if (loadInFlightGeneration == sessionGeneration) {
            AppLog.d("FeedViewModel.load() skipped: a load is already running")
            return
        }
        val generation = sessionGeneration
        loadInFlightGeneration = generation
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            if (generation != sessionGeneration) return@launch
            AppLog.d("FeedViewModel.load() starting")
            val loadStart = TimeSource.Monotonic.markNow()
            PerfLog.start("feed.load")
            _state.value = FeedState.Loading
            // Restoring here — as part of the initial fetch — is what keeps notification
            // deep links safe (issue #381): FeedScreen's deep-link effect only routes once
            // the feed is loaded, so it always runs after this and the tap still wins.
            // The settings belong to the account, and the account is known only from the user:
            // fetch the user first, so the stores read this account's last destination.
            // A failure here is not handled: fetchFeed asks again and reports it.
            prefetchUser(generation)
            if (generation != sessionGeneration) return@launch
            val restored = consumeRestoredDestination(generation)
            if (generation != sessionGeneration) return@launch
            AppLog.d("FeedViewModel.load() restored destination: $restored")
            val result = when (restored) {
                is LastDestination.Group -> fetchFeed(
                    selectedGroupId = restored.id,
                    generation = generation,
                    expiryToken = expiryToken,
                )
                // myPostsNeedsGroups: a zero-groups user who once tapped Posts must not
                // relaunch into the blank My Posts page forever (issue #456) — with no
                // groups the restore falls back to the group feed, where the no-groups
                // onboarding (#431) can show. Restore-only: in-session My Posts with zero
                // groups stays reachable (posts in since-left groups are deliberate).
                LastDestination.MyPosts ->
                    fetchFeed(
                        selectedGroupId = null,
                        myPosts = true,
                        myPostsNeedsGroups = true,
                        generation = generation,
                        expiryToken = expiryToken,
                    )
                // Messages is a screen-level flag restored by FeedScreen; the feed
                // underneath it — like a missing/corrupt destination — opens the default
                // group. markViewed only when that group is actually on screen: under a
                // restored Messages overlay it isn't, and marking it would clear its
                // activity dot for topics the user never saw.
                LastDestination.Messages, null ->
                    fetchFeed(
                        selectedGroupId = null,
                        markViewed = restored == null,
                        generation = generation,
                        expiryToken = expiryToken,
                    )
            }
            if (generation != sessionGeneration) return@launch
            _state.value = result
            PerfLog.end("feed.load", loadStart)
            AppLog.d("FeedViewModel.load() -> ${_state.value::class.simpleName}")
        }.invokeOnCompletion {
            if (loadInFlightGeneration == generation) loadInFlightGeneration = NO_LOAD
        }
    }

    // The session generation of the load that is running now; NO_LOAD when none runs.
    private var loadInFlightGeneration = NO_LOAD

    /**
     * Best-effort refresh of the drawer's dots ([drawerUnread]). Driven by the UI (once the
     * feed is loaded, on every real foreground activation, and on drawer pull-to-refresh)
     * rather than folded into [load]/[refresh], so it stays an independent, non-blocking
     * side channel: a failure just keeps the previous value so a transient error can't
     * wrongly clear the dots, and it never disrupts the feed itself. Session expiry IS
     * still signalled from here, though — this can be the only in-flight request (e.g. a
     * drawer pull-to-refresh while otherwise idle on an already-loaded feed), so it can't
     * assume some other fetch will always notice first.
     *
     * The per-group leg needs the user's groups, which only exist once the feed is loaded;
     * before that this still refreshes the (group-independent) "Posts" and "Messages" dots
     * and leaves the group dots alone. It is deliberately NOT fired on drawer open — that
     * stayed lazy per issue #349, and it now costs `2 + groups.size` requests.
     *
     * A new call cancels any still-in-flight previous one before starting, so responses
     * can never land out of order and let a slow, stale result overwrite a fresher one —
     * true last-*call*-wins, not just last-to-*complete*-wins.
     */
    fun refreshDrawerUnread() {
        refreshDrawerUnreadNow()
    }

    // The foreground tick the last [refreshDrawerUnreadOnce] pass ran for; null before the first.
    private var lastDotsTick: Long? = null

    /**
     * The dots pass for foreground activation [tick], at most once per tick and session (D19).
     * An activity restart composes the feed screen again with the same tick: the dots are as
     * fresh as they were, so this sends nothing. A new tick (a real foreground activation) or a
     * new session runs the pass.
     */
    fun refreshDrawerUnreadOnce(tick: Long) {
        if (lastDotsTick == tick) return
        lastDotsTick = tick
        refreshDrawerUnreadNow()
    }

    private fun refreshDrawerUnreadNow() {
        drawerUnreadJob?.cancel()
        forumsViewedDuringRefresh = emptySet()
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        val blockChangesAtStart = blockChanges
        drawerUnreadJob = scope.launch {
            try {
                val groups = loadedGroups()
                val result = repository.getDrawerUnread(
                    groups = groups,
                    groupLastViewed = loadGroupLastViewed(generation),
                    now = now(),
                    blockedUsernames = blockedNow(),
                )
                if (generation != sessionGeneration) return@launch
                dotsProbed = true
                // Subtract groups opened while this was in flight: their dots were already
                // cleared, and this result predates the visit that cleared them.
                val dots = result.unread.unreadGroupForumIds - forumsViewedDuringRefresh
                // A block change during the pass: this answer read the old blocked set, and
                // the re-probe that the change started owns the messages dot.
                val messages = if (blockChanges != blockChangesAtStart) {
                    _drawerUnread.value.messagesHaveUnread
                } else {
                    result.unread.messagesHaveUnread
                }
                _drawerUnread.value = result.unread.copy(
                    unreadGroupForumIds = dots,
                    messagesHaveUnread = messages,
                )
                persistGroupLastViewed(result.groupLastViewed, generation)
                AppLog.d(
                    "drawer unread -> ${dots.size} " +
                        "of ${groups.size} group(s), yourPosts=${result.unread.yourPostsHasUnread}, " +
                        "messages=${result.unread.messagesHaveUnread}, " +
                        "messagesNeedSignIn=${result.unread.messagesNeedSignIn}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("drawer unread refresh session expired")
                sessionExpirySignal.signal(expiryToken)
            } catch (e: Exception) {
                AppLog.error("drawer unread refresh failed", e)
            }
        }
    }

    /** The user's groups if the feed has them, else empty (still loading / errored). */
    private fun loadedGroups(): List<Group> = when (val s = _state.value) {
        is FeedState.Loaded -> s.groups
        is FeedState.Refreshing -> s.stale.groups
        else -> emptyList()
    }

    /**
     * Reloads the topic list of the current group (page 1 and its details) in the group feed's
     * chosen view (a sort or Show other than the default reads `discuss/browse`), and nothing else:
     * no `current_user`, no memberships page and no group search (performance note D7). The
     * group list, the user and the group order stay as they are. Callers: the feed's
     * pull-to-refresh, a reply or a new topic written in the app, a deleted topic and a
     * repeated tap on a notification.
     *
     * The My Posts feed (it spans all groups) and a user without groups take the full path,
     * [refreshGroups]. No-ops if the feed is not in [FeedState.Loaded].
     */
    fun refresh() {
        val current = _state.value as? FeedState.Loaded ?: return
        val group = current.selectedGroup
        if (current.myPosts || group == null) {
            refreshGroups()
            return
        }
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        switchJob = scope.launch {
            if (generation != sessionGeneration) return@launch
            AppLog.d("FeedViewModel.refresh() topic page only")
            _state.value = FeedState.Refreshing(current)
            val result: FeedState = try {
                markGroupViewed(group)
                val page = repository.getFeedItemsPage(group, page = 1, view = groupView)
                AppLog.d("fetched ${page.items.size} feed items")
                // Build on the state as it is now, not on the one read at the pull's start: a
                // leave or a join that finished during the pull changed the group list. If it
                // also changed the selection, the page belongs to another group: drop it.
                // If it is neither (a leave whose reload failed ended in Error, or a sign-out
                // reset to Loading), drop the page and keep that state as it is.
                val now = _state.value
                val latest = (now as? FeedState.Loaded) ?: (now as? FeedState.Refreshing)?.stale
                if (latest == null) {
                    now
                } else if (latest.myPosts || latest.selectedGroup?.id != group.id) {
                    latest
                } else {
                    latest.copy(
                        items = page.items,
                        hasMore = page.hasMore,
                        loadingMore = false,
                        nextPage = 2,
                        fallbackNote = page.fallbackNote,
                        view = page.view,
                    )
                }
            } catch (e: SessionExpiredException) {
                AppLog.d("refresh session expired — navigating to login")
                if (generation == sessionGeneration) sessionExpirySignal.signal(expiryToken)
                FeedState.Loading
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("refresh error", e)
                FeedState.Error(e.message ?: "Failed to load feed")
            }
            if (generation != sessionGeneration) return@launch
            _state.value = result
            AppLog.d("FeedViewModel.refresh() -> ${_state.value::class.simpleName}")
        }
    }

    /**
     * Reloads the user, the group list and the current feed, keeping the current group filter
     * (the same chain as a start, minus the restored destination). Used by the drawer's
     * pull-to-refresh and after a join from group search, so a membership change shows in the
     * drawer; the feed's own pull-to-refresh is [refresh]. The saved group list shows at once
     * and the memberships page is read behind it ([reconcileGroupsInBackground]).
     * No-ops if the feed is not in [FeedState.Loaded].
     */
    fun refreshGroups() {
        val current = _state.value as? FeedState.Loaded ?: return
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        switchJob = scope.launch {
            if (generation != sessionGeneration) return@launch
            AppLog.d("FeedViewModel.refreshGroups()")
            _state.value = FeedState.Refreshing(current)
            val result = fetchFeed(
                selectedGroupId = current.selectedGroup?.id,
                myPosts = current.myPosts,
                generation = generation,
                expiryToken = expiryToken,
            )
            if (generation != sessionGeneration) return@launch
            _state.value = result
            AppLog.d("FeedViewModel.refreshGroups() -> ${_state.value::class.simpleName}")
        }
    }

    /**
     * Updates [topicId]'s unread badge in the loaded feed to reflect that the user has
     * read up to post number [readUpTo] (issue #185). Viewing a topic only loads its
     * first page of posts, and Ravelry's marker is advanced to exactly that — so the
     * card should show the *remaining* unread (postCount − readUpTo), not zero, the
     * moment the user backs out, without waiting for a refetch. Only ever lowers the
     * count (Ravelry's marker also only advances), and no-ops if the feed isn't loaded
     * or nothing would change.
     *
     * Only touches the in-memory card. Re-checking the drawer's dots after a read is
     * [refreshDrawerUnreadAfterReading], which has to run *after* Ravelry's marker has
     * actually advanced — see its doc.
     */
    fun markTopicReadUpTo(topicId: TopicId, readUpTo: Int) {
        val current = _state.value as? FeedState.Loaded ?: return
        val target = current.items.firstOrNull { it.id == topicId } ?: return
        val newUnread = (target.postCount - readUpTo).coerceAtLeast(0)
        if (newUnread >= target.unreadCount) return
        _state.value = current.copy(
            items = current.items.map { item ->
                if (item.id == topicId) {
                    item.copy(
                        unreadCount = newUnread,
                        firstUnreadPostNumber = if (newUnread > 0) readUpTo + 1 else null,
                    )
                } else {
                    item
                }
            },
        )
    }

    /**
     * Re-checks the **"Posts"** dot after [topicId] has been read (issue #350 part 2,
     * as revised by part 3).
     *
     * That dot is read-marker based and cross-group, so reading is the only natural moment
     * it can go out — [markTopicReadUpTo] updates just the in-memory card, and drawer-open
     * deliberately doesn't refresh. The per-group dots no longer need this: under part 3
     * they clear by *visiting* the group ([markGroupViewed]), not by reading.
     *
     * **Call this only once Ravelry's read marker has actually advanced**
     * ([TopicDetailViewModel.markRead]'s `onMarked`), never alongside the POST that
     * advances it: the re-check is a GET that races such a POST, and a GET that wins
     * reports the pre-read state — re-lighting the very dot this exists to clear.
     *
     * Gated so the common case (backing out of a topic with nothing to clear) costs
     * nothing: it fires only when the dot is actually lit *and* the My Posts feed is what's
     * showing, where every topic is by definition one the user posted in. Reading from a
     * *group* feed is deliberately not treated as a candidate — whether the user posted in
     * that topic isn't known without another fetch, and the dot is lit often enough that
     * guessing yes would make the gate near-unconditional. It settles on the next
     * foreground activation or drawer pull-to-refresh instead.
     */
    fun refreshDrawerUnreadAfterReading(topicId: TopicId) {
        val current = _state.value as? FeedState.Loaded ?: return
        if (current.items.none { it.id == topicId }) return
        if (!_drawerUnread.value.yourPostsHasUnread || !current.myPosts) return
        reprobeDot(
            label = "your-posts",
            probe = { repository.getYourPostsUnread(current.groups.map { it.forumId }.toSet()) },
            read = { it.yourPostsHasUnread },
            write = { dots, unread -> dots.copy(yourPostsHasUnread = unread) },
        )
    }

    /**
     * Re-checks the **"Messages"** dot after the user has read a message (issue #372).
     *
     * The message-side twin of [refreshDrawerUnreadAfterReading], and narrow for the same
     * reason: it re-runs only the one-row inbox probe
     * ([FeedRepository.getMessagesUnread]), not the whole `2 + groups.size`
     * [FeedRepository.getDrawerUnread] pass. Reading is the natural moment this dot goes
     * out — drawer-open deliberately doesn't refresh (issue #349's lazy design), so
     * otherwise it would linger until the next foreground activation or drawer
     * pull-to-refresh.
     *
     * **Call this only once Ravelry has actually recorded the read** — after
     * [RavelryApiClient.markMessageRead]'s POST has returned, never concurrently with it.
     * Exactly the trap [refreshDrawerUnreadAfterReading] documents: this is a GET racing
     * that POST, and a GET that wins still sees the message as unread and re-lights the
     * very dot it exists to clear.
     *
     * Gated so that backing out of an already-read conversation costs nothing: it fires
     * only when the dot is currently lit. There is deliberately no second "is the messages
     * screen showing?" gate of the kind the Posts version has — the inbox probe is
     * cross-folder and cheap, and reading a message is by construction the only thing that
     * can clear it, so the state check the Posts version needs has no analogue here.
     *
     * NOT YET CALLED. The conversation detail screen that reads a message is issue #371
     * and does not exist yet, so there is no honest caller to wire this to — a fake one
     * (e.g. firing on drawer open) would either re-light the dot on the mark-read race or
     * quietly undo issue #349's lazy design. **#371: call this from the detail screen's
     * mark-read completion callback**, the same way `FeedScreen` sequences
     * [refreshDrawerUnreadAfterReading] after `TopicDetailViewModel.markRead`'s `onMarked`.
     */
    fun refreshMessagesUnreadAfterReading() {
        if (!_drawerUnread.value.messagesHaveUnread) return
        reprobeMessagesDot()
    }

    /**
     * Re-checks the "Messages" dot after the user blocked or unblocked someone (issue #814): the
     * dot ignores unread mail from blocked users, like the Messages list. Unlike
     * [refreshMessagesUnreadAfterReading] it runs with the dot out as well, because an unblock
     * can light it. Does nothing before the first dots pass, which reads the list itself.
     */
    fun refreshMessagesDotAfterBlockChange() {
        if (!dotsProbed) return
        blockChanges++
        reprobeMessagesDot()
    }

    private fun reprobeMessagesDot() {
        messagesDotJob?.cancel()
        messagesDotJob = reprobeDot(
            label = "messages",
            probe = { repository.getMessagesUnread(blockedNow()) },
            read = { it.messagesHaveUnread },
            write = { dots, unread -> dots.copy(messagesHaveUnread = unread) },
        )
    }

    private fun blockedNow(): Set<Username> = blockedUsersStore?.blockedUsernames?.value.orEmpty()

    /**
     * Re-runs one drawer dot's probe and writes the answer into [_drawerUnread]. Shared by
     * [refreshDrawerUnreadAfterReading], [refreshMessagesUnreadAfterReading] and
     * [refreshMessagesDotAfterBlockChange]; the gates stay with the callers. [label] prefixes
     * the log lines. An answer or a session expiry from before an account reset is dropped.
     * A failure keeps the dot as it is. Returns the job, so a caller can cancel it.
     */
    private fun reprobeDot(
        label: String,
        probe: suspend () -> Boolean,
        read: (DrawerUnread) -> Boolean,
        write: (DrawerUnread, Boolean) -> DrawerUnread,
    ): Job {
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        return scope.launch {
            try {
                val unread = probe()
                if (generation != sessionGeneration) return@launch
                _drawerUnread.value = write(_drawerUnread.value, unread)
                AppLog.d("$label dot re-probe -> ${read(_drawerUnread.value)}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("$label dot refresh session expired")
                sessionExpirySignal.signal(expiryToken)
            } catch (e: Exception) {
                AppLog.error("$label dot refresh failed", e)
            }
        }
    }

    /** The feed to switch from: the loaded one, or the stale one under a fetch in flight. */
    private fun switchableFeed(): FeedState.Loaded? = when (val s = _state.value) {
        is FeedState.Loaded -> s
        is FeedState.Refreshing -> s.stale
        else -> null
    }

    /**
     * The last real feed, kept while a group switch is in flight. The [FeedState.Refreshing]
     * state of a switch holds a blank copy for the new selection, so a failed switch that
     * was started from it must not fall back to that copy. Null when no switch is in flight.
     */
    private var switchFallback: FeedState.Loaded? = null

    /** The saved My Posts choices (ids), each null when none was saved. */
    private class SavedMyPostsChoices(val sort: String?, val show: String?, val group: String?)

    /** The My Posts choices that belong to [switchFallback], when a My Posts change set them. */
    private var switchFallbackMyPosts: SavedMyPostsChoices? = null

    /** The group feed's Show and Sort choices (ids), each null when none was saved. */
    private class SavedGroupChoices(val show: String?, val sort: String?)

    /**
     * The group feed choices that belong to [switchFallback], when a choice change set it. Any
     * failed switch puts them back, so a change that a later change or a group switch cancelled
     * does not leave choices behind that the fallback list was not built with.
     */
    private var switchFallbackChoices: SavedGroupChoices? = null

    /** The feed to show again if the switch that starts now fails. */
    private fun fallbackForSwitch(current: FeedState.Loaded): FeedState.Loaded =
        (if (_state.value is FeedState.Loaded) current else switchFallback ?: current)
            // A load-more the switch interrupts never lands (its snapshot is gone), so the
            // feed shown again after a failed switch must not keep its spinner.
            .let { if (it.loadingMore) it.copy(loadingMore = false) else it }

    /**
     * Shows [group]'s topics. While the feed is [FeedState.Refreshing] (a fetch is in
     * flight), the switch cancels that fetch and starts from the stale feed, so the
     * system Back action works at any time (issue #537). No-ops if the feed is
     * [FeedState.Loading] or [FeedState.Error].
     */
    fun selectGroup(group: Group) {
        // The store is written BEFORE every no-op below (issue #381): the drawer tap has
        // already dismissed the Messages overlay at the screen level, so the store must
        // not keep saying Messages. With no feed to fall back to (Loading/Error), the
        // group is where the next launch should land. Otherwise the store names the feed
        // the user sees; a switch that succeeds then moves it to the group.
        switchFeed(
            name = "selectGroup",
            startLog = "FeedViewModel.selectGroup(${group.name})",
            target = LastDestination.Group(group.id),
            // A tap on the group that is already loading keeps the fetch in flight.
            alreadyShowing = {
                switchJob?.isActive == true && !it.myPosts && it.selectedGroup?.id == group.id
            },
            // Opening a group is what clears its activity dot (issue #350 part 3).
            onSwitching = { markGroupViewed(group) },
            blank = { it.copy(selectedGroup = group, myPosts = false, fallbackNote = null) },
            fetch = { repository.getFeedItemsPage(group, page = 1, view = groupView) },
            loaded = { current, page ->
                FeedState.Loaded(
                    user = current.user,
                    groups = current.groups,
                    selectedGroup = group,
                    items = page.items,
                    hasMore = page.hasMore,
                    fallbackNote = page.fallbackNote,
                    view = page.view,
                )
            },
        )
    }

    /**
     * Shows the cross-group "My Posts" feed — topics the user has posted in, across all
     * groups (the drawer item above the group list). Mirrors [selectGroup]'s
     * switch-immediately shape: chrome flips to My Posts on this frame with a loading
     * content area, then the fetch fills it in. Like [selectGroup], it cancels a fetch in
     * flight. No-ops if the feed is [FeedState.Loading] or [FeedState.Error], or if My
     * Posts is already showing or loading.
     */
    fun selectMyPosts() {
        // The store is written BEFORE both no-ops below (issue #381): tapping "Posts" while
        // the Messages overlay covers an already-my-posts feed takes the already-showing
        // return, and a tap while the feed is Loading/Error takes the no-feed one — in
        // both cases the drawer tap already dismissed Messages at the screen level, so the
        // user still navigated somewhere the next launch should reopen. A switch that
        // starts names the feed the user sees until My Posts loads.
        switchFeed(
            name = "selectMyPosts",
            startLog = "FeedViewModel.selectMyPosts()",
            target = LastDestination.MyPosts,
            alreadyShowing = { it.myPosts },
            onSwitching = {},
            blank = { it.copy(selectedGroup = null, myPosts = true, fallbackNote = null) },
            fetch = { current ->
                repository.getMyPostsPage(current.groups, page = 1, view = myPostsViewFor(current.groups))
            },
            loaded = { current, page ->
                FeedState.Loaded(
                    user = current.user,
                    groups = current.groups,
                    selectedGroup = null,
                    myPosts = true,
                    items = page.items,
                    hasMore = page.hasMore,
                    fallbackNote = page.fallbackNote,
                    myPostsView = page.myPostsView,
                )
            },
        )
    }

    /**
     * The switch [selectGroup] and [selectMyPosts] share. Writes the store, then switches
     * the chrome to the new selection at once with a blank, loading content area and
     * fetches the first page.
     *
     * The store is written BEFORE every no-op (issue #381): the drawer tap has already
     * dismissed the Messages overlay at the screen level, so the store must not keep saying
     * Messages. With no feed to fall back to (Loading/Error), [target] is where the next
     * launch should land. When the feed is [alreadyShowing] the target, the store names the
     * feed the user sees. A switch that starts names the feed the user sees until the
     * target loads, and a switch that succeeds then moves it to [target].
     *
     * @param name Prefix of the log lines.
     * @param startLog Log line for a switch that starts.
     * @param alreadyShowing True when the stale feed already is, or is loading, the target.
     * @param onSwitching Runs once the switch is going ahead and the old fetch is cancelled.
     * @param blank The blank copy of the stale feed that shows the new selection while loading.
     * @param fetch Loads the first page. Gets the stale feed.
     * @param loaded The loaded feed for the fetched page. Gets the stale feed.
     */
    private fun switchFeed(
        name: String,
        startLog: String,
        target: LastDestination,
        alreadyShowing: (FeedState.Loaded) -> Boolean,
        onSwitching: () -> Unit,
        blank: (FeedState.Loaded) -> FeedState.Loaded,
        fetch: suspend (FeedState.Loaded) -> FeedItemsPage,
        loaded: (FeedState.Loaded, FeedItemsPage) -> FeedState.Loaded,
    ) {
        val current = switchableFeed()
        if (current == null) {
            persistLastDestination(target)
            return
        }
        val fallback = fallbackForSwitch(current)
        if (alreadyShowing(current)) {
            persistSwitchStart(fallback, target)
            return
        }
        AppLog.d(startLog)
        val written = persistSwitchStart(fallback, target)
        switchFallback = fallback
        switchJob?.cancel()
        onSwitching()
        // Set synchronously (before launching the fetch) so the chrome, which reads
        // title/drawer selection from stale, updates on this same frame (issue #214). The
        // empty items make the content show a spinner until the fetch lands.
        _state.value = FeedState.Refreshing(
            blank(current).copy(
                items = emptyList(),
                hasMore = false,
                loadingMore = false,
                nextPage = 2,
            ),
        )
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        switchJob = scope.launch {
            val result = try {
                val page = fetch(current)
                AppLog.d("$name loaded ${page.items.size} items")
                loaded(current, page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("$name session expired")
                sessionExpirySignal.signal(expiryToken)
                fallback
            } catch (e: Exception) {
                AppLog.error("$name error", e)
                fallback
            }
            if (generation != sessionGeneration) return@launch
            val savedMyPosts = switchFallbackMyPosts
            val savedChoices = switchFallbackChoices
            switchFallback = null
            switchFallbackMyPosts = null
            switchFallbackChoices = null
            // A My Posts change that this switch cancelled never restores its own choices.
            if (result === fallback && savedMyPosts != null) restoreMyPostsChoices(savedMyPosts)
            if (result === fallback && savedChoices != null) restoreGroupChoices(savedChoices)
            if (result !== fallback) persistLastDestinationIfUnchanged(written, target)
            _state.value = result
        }
    }

    /**
     * Fetches the next page of topics for the currently selected group and appends it to
     * [FeedState.Loaded.items] (issue #106 — infinite scroll). No-ops if the feed isn't
     * [FeedState.Loaded], there's no selected group, a fetch is already in flight, or
     * [FeedState.Loaded.hasMore] is already `false`.
     */
    fun loadMore() {
        val current = _state.value as? FeedState.Loaded ?: return
        if (!current.hasMore || current.loadingMore) return
        val group = current.selectedGroup
        if (group == null && !current.myPosts) return
        val loading = current.copy(loadingMore = true)
        _state.value = loading
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            AppLog.d("FeedViewModel.loadMore() page=${current.nextPage}")
            val next = try {
                val page = if (group != null) {
                    // The view the list was built with, not the choices as they are now. A
                    // list that fell back to the plain list has the default view.
                    repository.getFeedItemsPage(
                        group,
                        page = current.nextPage,
                        view = current.view,
                        pinnedIds = current.items.filter { it.sticky }.map { it.id }.toSet(),
                    )
                } else {
                    // The view the list was built with, not the choices as they are now.
                    repository.getMyPostsPage(current.groups, page = current.nextPage, view = current.myPostsView)
                }
                AppLog.d("loadMore appended ${page.items.size} items, hasMore=${page.hasMore}")
                loading.copy(
                    items = loading.items + page.items,
                    hasMore = page.hasMore,
                    loadingMore = false,
                    nextPage = loading.nextPage + 1,
                )
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("loadMore session expired")
                sessionExpirySignal.signal(expiryToken)
                loading.copy(loadingMore = false)
            } catch (e: Exception) {
                AppLog.error("loadMore error", e)
                loading.copy(loadingMore = false)
            }
            // The state may have moved on (group switch, refresh, another loadMore) while
            // this fetch was in flight — reference equality against the exact snapshot this
            // call installed catches ANY intervening change, not just a different group id.
            if (generation == sessionGeneration && _state.value === loading) _state.value = next
        }
    }

    /**
     * Applies a new drawer display order chosen by the user (drag-and-drop, issue #97)
     * and persists it — the first group of [orderedGroups] becomes the default group on
     * the next app open. The selection and items are untouched; this only reorders the
     * drawer. No-ops if the feed is not in [FeedState.Loaded], or if [orderedGroups]
     * isn't a permutation of the current groups (a caller bug — applying it anyway
     * could silently drop groups from the drawer and persist a corrupt order).
     */
    fun reorderGroups(orderedGroups: List<Group>) {
        val current = _state.value as? FeedState.Loaded ?: return
        val sameSize = orderedGroups.size == current.groups.size
        if (!sameSize || orderedGroups.map { it.id }.toSet() != current.groups.map { it.id }.toSet()) {
            AppLog.d("FeedViewModel.reorderGroups ignored — not a permutation of the current groups")
            return
        }
        AppLog.d("FeedViewModel.reorderGroups(${orderedGroups.map { it.name }})")
        _state.value = current.copy(groups = orderedGroups)
        val generation = sessionGeneration
        scope.launch {
            if (generation == sessionGeneration) groupOrderStore.save(orderedGroups.map { it.id })
        }
    }

    // The background read of the memberships page that follows a start from the saved groups.
    private var groupReconcileJob: Job? = null

    /**
     * Reads the memberships page behind a feed that showed the saved groups, and brings the
     * loaded feed's groups up to date: a group the page no longer lists leaves the drawer, a
     * newly listed one is added at the end (see [reconcileGroupOrder]). An incomplete result
     * (a search failed, or the page was not conclusive) adds and updates groups but removes
     * none, and the order is saved without any removal. A failure leaves the saved groups on
     * screen too. The saved list is written by the read itself (see
     * `GroupsApi.getUserGroupsResult`), unless the account was reset meanwhile.
     *
     * It waits for the first [FeedState.Loaded] at or after the call, so the result is not lost
     * under a state that is replaced a moment later. That holds for a start, a refresh and a
     * reload, which show `Loading` or `Refreshing` first. [joinSupportGroup] and [leaveGroup]
     * call [fetchFeed] with the old `Loaded` still current, so there the result may be applied
     * to the old state first; the new state, built from the saved list, then replaces it, and
     * the next load picks up a change made on the website in between. Each fetch cancels the
     * one before it.
     */
    private fun reconcileGroupsInBackground(user: RavelryUser, generation: Int) {
        groupReconcileJob?.cancel()
        groupReconcileJob = scope.launch {
            val result = try {
                repository.getUserGroupsResult(user.username) { generation == sessionGeneration }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A dead session shows on the next request that matters; this one is optional.
                AppLog.error("group reconcile failed", e)
                return@launch
            }
            _state.first { it is FeedState.Loaded }
            if (generation != sessionGeneration) return@launch
            var changed: List<GroupId>? = null
            _state.update { state ->
                if (state !is FeedState.Loaded) return@update state
                val groups = if (result.complete) {
                    reconcileGroupOrder(result.groups, state.groups.map { it.id })
                } else {
                    // Add and update only: a group missing from an incomplete result may
                    // still be a member.
                    val fresh = result.groups.associateBy { it.id }
                    val known = state.groups.map { it.id }.toSet()
                    state.groups.map { fresh[it.id] ?: it } + result.groups.filter { it.id !in known }
                }
                if (groups == state.groups) return@update state
                changed = groups.map { it.id }
                state.copy(
                    groups = groups,
                    selectedGroup = state.selectedGroup?.let { selected ->
                        groups.firstOrNull { it.id == selected.id } ?: selected
                    },
                )
            }
            changed?.let { groupOrderStore.save(it) }
        }
    }

    /**
     * @param selectedGroupId Id of the group to show (a refresh's current selection, or
     *   issue #381's restored destination), or `null` to open the default group — the
     *   first in the stored order. An id survives only while the user still belongs to
     *   that group: a stale id (group left since it was remembered) falls through to the
     *   default via the same `firstOrNull` fallback. Ignored when [myPosts] is set.
     * @param myPosts Keep showing the cross-group "My Posts" feed instead of a group
     *   (a refresh while it's selected, or a restored My Posts destination).
     */
    private suspend fun fetchFeed(
        selectedGroupId: GroupId?,
        myPosts: Boolean = false,
        // Restore-only (issue #456): fall back to the group feed when My Posts was
        // requested but the user has no groups. Never set on in-session paths — a
        // zero-groups user's My Posts can legitimately hold posts from since-left groups.
        myPostsNeedsGroups: Boolean = false,
        // False when the loaded group is hidden under a restored Messages overlay —
        // marking it viewed would clear its activity dot for topics never seen.
        markViewed: Boolean = true,
        // The [sessionGeneration] of the caller. When the account was reset in the
        // meantime, this writes nothing to the stores and does not signal an expiry.
        generation: Int,
        // Taken when fetchFeed starts, so a reset that runs later makes it stale.
        expiryToken: SessionExpirySignal.Token,
    ): FeedState = try {
        // A prefetched user was already announced to [onUserKnown] by [prefetchUser].
        val prefetched = prefetchedUser?.also { prefetchedUser = null }
        val selectionGeneration = AccountSelection.generation
        val user = prefetched ?: repository.getCurrentUser()
        AppLog.d("fetched user=${user.username}")
        // Before any state with this user is published: the blocked-users list of this account
        // must be in memory when the feed first renders, or the feed shows once unfiltered.
        // Skipped when the account was reset meanwhile, so the old account cannot be selected.
        if (prefetched == null) announceUser(user, generation, selectionGeneration)
        // The saved groups show at once; the memberships page is read behind them. With
        // nothing saved (the first start of an account) the groups are resolved here.
        val saved = repository.getSavedGroups()
        val resolution = if (saved != null) {
            UserGroupsResult(saved, complete = true)
        } else {
            repository.getUserGroupsResult(user.username) { generation == sessionGeneration }
        }
        val fetched = resolution.groups
        if (saved != null) reconcileGroupsInBackground(user, generation)
        AppLog.d("fetched ${fetched.size} groups (saved: ${saved != null}): ${fetched.map { it.name }}")
        val storedOrder = groupOrderStore.load()
        val groups = reconcileGroupOrder(fetched, storedOrder)
        // Persisting the reconciled result seeds the order on first run and applies the
        // issue #97 maintenance rules (joined groups appended, left groups pruned). An
        // incomplete resolution saves nothing: a group that did not resolve may still be a
        // member, and its place in the stored order must stay.
        val reconciledIds = groups.map { it.id }
        if (resolution.complete && reconciledIds != storedOrder && generation == sessionGeneration) {
            groupOrderStore.save(reconciledIds)
        }
        if (myPosts && !(myPostsNeedsGroups && groups.isEmpty())) {
            val page = repository.getMyPostsPage(groups, page = 1, view = myPostsViewFor(groups))
            AppLog.d("fetched ${page.items.size} my-posts items")
            FeedState.Loaded(
                user = user,
                groups = groups,
                selectedGroup = null,
                myPosts = true,
                items = page.items,
                hasMore = page.hasMore,
                fallbackNote = page.fallbackNote,
                myPostsView = page.myPostsView,
            )
        } else {
            val selected = selectedGroupId?.let { id -> groups.firstOrNull { it.id == id } }
                ?: groups.firstOrNull()
            // The group whose feed this load lands on is on screen, so it counts as viewed
            // (issue #350 part 3) — otherwise the default group would show a dot for
            // activity the user is looking at right now. With a restored group destination
            // (issue #381) this marks the RESTORED group, not the drawer's first; with a
            // restored Messages overlay the caller passes markViewed = false instead.
            if (markViewed && generation == sessionGeneration) selected?.let { markGroupViewed(it) }
            val page = selected?.let { repository.getFeedItemsPage(it, page = 1, view = groupView) }
            val items = page?.items ?: emptyList()
            AppLog.d("fetched ${items.size} feed items")
            FeedState.Loaded(
                user = user,
                groups = groups,
                selectedGroup = selected,
                items = items,
                hasMore = page?.hasMore ?: false,
                fallbackNote = page?.fallbackNote,
                view = page?.view ?: GroupFeedView.DEFAULT,
            )
        }
    } catch (e: SessionExpiredException) {
        AppLog.d("fetchFeed session expired — navigating to login")
        if (generation == sessionGeneration) sessionExpirySignal.signal(expiryToken)
        FeedState.Loading
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.error("fetchFeed error", e)
        FeedState.Error(e.message ?: "Failed to load feed")
    }
}

// No feed load runs (see FeedViewModel.loadInFlightGeneration); a session generation is never negative.
private const val NO_LOAD = -1
