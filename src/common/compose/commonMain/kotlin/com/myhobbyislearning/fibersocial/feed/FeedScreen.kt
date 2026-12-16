@file:OptIn(ExperimentalComposeUiApi::class)

package com.myhobbyislearning.fibersocial.feed

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.myhobbyislearning.fibersocial.about.AboutScreen
import com.myhobbyislearning.fibersocial.app.ForegroundActivations
import com.myhobbyislearning.fibersocial.auth.isAllowedAccountDeletionNavigation
import com.myhobbyislearning.fibersocial.auth.ravelryAccountDeletionUrl
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugPanel
import com.myhobbyislearning.fibersocial.events.EventDetailScreen
import com.myhobbyislearning.fibersocial.events.EventsScreen
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.events.NewEventScreen
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.projects.ProjectPageScreen
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import com.myhobbyislearning.fibersocial.projects.ProjectCommentsState
import com.myhobbyislearning.fibersocial.projects.CommentPostState
import com.myhobbyislearning.fibersocial.projects.ProjectPhotoPickerDialog
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.composeapp.resources.Res
import com.myhobbyislearning.fibersocial.composeapp.resources.app_logo_content_description
import com.myhobbyislearning.fibersocial.messages.MessageThread
import com.myhobbyislearning.fibersocial.messages.MessageThreadScreen
import com.myhobbyislearning.fibersocial.messages.MessagesScreen
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.NewMessageScreen
import com.myhobbyislearning.fibersocial.messages.ReplyContext
import com.myhobbyislearning.fibersocial.messages.replySubject
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersScreen
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.profile.UserProfileScreen
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.SubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.feedback.FeedbackScreen
import com.myhobbyislearning.fibersocial.feedback.SupportGroup
import com.myhobbyislearning.fibersocial.settings.SettingsScreen
import com.myhobbyislearning.fibersocial.settings.ThemeMode
import com.myhobbyislearning.fibersocial.ui.AppBranding
import com.myhobbyislearning.fibersocial.ui.GroupBadge
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.ui.appLogoResource
import com.myhobbyislearning.fibersocial.ui.WebPageScreen
import com.myhobbyislearning.fibersocial.ui.UserAvatar
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: FeedScreenModel,
    onLogout: () -> Unit,
    // Where a tapped notification wants to land (issue #351). Consume-once: the host
    // nulls its flow when onDeepLinkConsumed fires, so a recomposition can't replay it.
    deepLink: DeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    themeMode: ThemeMode? = null,
    onThemeModeSelected: (ThemeMode) -> Unit = {},
    // Platform seams, injected by the host (MainActivity today, an iOS host in #117):
    // the settings store lives wherever the platform keeps preferences, and cadence
    // changes / debug sync-now must reach the platform's background scheduler.
    notificationSettingsStore: NotificationSettingsStore? = null,
    // Where per-topic reply mutes are persisted (issue #338); read for the topic overflow
    // menu's mute state and written when the user toggles it.
    mutedTopicsStore: MutedTopicsStore? = null,
    // Which groups the user wants forum-activity notifications for (issue #510). Reactive,
    // like blockedUsersStore below: the feed's subscribe control renders off this flow, so
    // a tap flips the bell without waiting on the disk write. Null in previews/tests, which
    // hides the control the same way turning the settings toggle off does.
    subscribedGroupsStore: SubscribedGroupsStore? = null,
    // Local blocked-users list (issue #410). Reactive: every surface that filters user
    // content below collects blockedUsersStore.blockedUsernames directly (not a one-shot
    // load()), so a block/unblock takes effect instantly everywhere without a refresh.
    blockedUsersStore: BlockedUsersStore? = null,
    // Last viewed feed destination (issue #381). FeedViewModel restores (and persists)
    // the group / My Posts legs through the same store; this screen owns only the
    // Messages leg, because Messages is the screen-level showingMessages flag below, not
    // part of FeedState.
    lastDestinationStore: LastDestinationStore? = null,
    onPollCadenceChanged: (PollCadence) -> Unit = {},
    debugPanelEnabled: Boolean = false,
    onRunEventSync: () -> Unit = {},
    deviceInfo: String = "",
) {
    val state by viewModel.feed.state.collectAsState()
    val topicDetailState by viewModel.topicDetail.state.collectAsState()
    val eventsState by viewModel.events.state.collectAsState()
    val eventDetailState by viewModel.eventDetail.state.collectAsState()
    val messagesState by viewModel.messages.state.collectAsState()
    // Blocked usernames (issue #410), collected directly from the store's StateFlow so a
    // block/unblock anywhere below recomposes every filter that reads this immediately —
    // no host wires blockedUsersStore in previews/tests, hence the empty fallback State.
    val blockedUsernames by blockedUsersStore?.blockedUsernames?.collectAsState()
        ?: remember { mutableStateOf(emptySet<String>()) }
    // The blocked list belongs to the signed-in account. The account is selected by
    // FeedViewModel (onUserKnown) before the feed state is published, not here: an effect
    // runs after the first frame, which would draw the feed once without the filter.
    // Same shape for the group subscriptions (issue #510) — collected, not read once, so
    // the subscribe control reflects a tap immediately.
    val subscribedGroupIds by subscribedGroupsStore?.subscribedGroupIds?.collectAsState()
        ?: remember { mutableStateOf(emptySet<Long>()) }
    // THE conversation-detail nav flag (issue #371). Non-null means a thread is open, and
    // it is the ViewModel's own state rather than a screen-level `mutableStateOf` like the
    // other destinations here: the thread's content, its mark-read pass and the list row's
    // dot are one piece of state, so a second flag beside it could only ever disagree with
    // it. The cost is that a process death closes the thread and lands the user back on the
    // list — the mailbox they can see the conversation in, with its read state applied.
    val openMessageThread by viewModel.messages.openThread.collectAsState()
    val joinState by viewModel.feed.joinState.collectAsState()
    val leavingGroupId by viewModel.feed.leavingGroupId.collectAsState()
    val leaveError by viewModel.feed.leaveError.collectAsState()
    val drawerUnread by viewModel.feed.drawerUnread.collectAsState()
    // Fetch the drawer's unread dots once the authenticated feed is showing (issue: unread
    // indicators), and again on every real foreground resume (issue #350 part 1). Kept a
    // UI-driven side channel — not folded into load()/refresh() — so it never blocks or
    // interferes with the feed fetch; drawer pull-to-refresh re-fires it too.
    //
    // Keyed on the activation counter rather than Unit: ForegroundActivations is a
    // StateFlow, so this effect runs immediately on first composition with whatever value
    // is current (cold start / login) AND restarts on each later resume. A separate
    // LaunchedEffect(Unit) for the initial fetch would be redundant — and would double
    // the cold-start network pass — so it is deliberately gone.
    //
    // Also keyed on "the feed has loaded at least once": the per-group dots are derived
    // from the user's groups (issue #350 part 3), which don't exist yet on a cold start's
    // first composition, so firing then would waste a pass and leave the group dots blank
    // until the next resume. The flag is monotonic — set once and never cleared — rather
    // than `state is Loaded`, which flaps false on every pull-to-refresh and would
    // re-trigger this 1 + groups.size-request pass each time.
    val foregroundTick by ForegroundActivations.ticks.collectAsState()
    val feedEverLoaded = remember { mutableStateOf(false) }
    if (state is FeedState.Loaded) feedEverLoaded.value = true
    LaunchedEffect(foregroundTick, feedEverLoaded.value) {
        if (feedEverLoaded.value) viewModel.feed.refreshDrawerUnread()
    }
    // Hoisted above the topic-detail early-return below so the feed's scroll position
    // survives opening a topic and coming back (issue #204): FeedList is removed from
    // composition while a topic is open, so a list state owned by it would reset to top.
    // Keyed by the selected group so it resets to the top on a group SWITCH (the new
    // group is different content) while still surviving a topic open/return within the
    // same group — without the key, switching groups would leave the list at the old
    // group's stale scroll offset (and could fire a spurious load-more). `key { … }`
    // keeps rememberLazyListState's own rememberSaveable, so config-change restore still
    // works; a plain remember(groupId) would drop it.
    val selectedGroupId = when (val s = state) {
        is FeedState.Loaded -> s.selectedGroup?.id
        is FeedState.Refreshing -> s.stale.selectedGroup?.id
        else -> null
    }
    // Whether the cross-group "My Posts" feed is showing (drawer item above the groups).
    // Derived alongside selectedGroupId because the two are the feed's selection identity:
    // My Posts has a null selectedGroupId, so the list-state key below needs this flag to
    // tell it apart from the no-groups case and reset scroll on a group ↔ My Posts switch.
    val showingMyPosts = when (val s = state) {
        is FeedState.Loaded -> s.myPosts
        is FeedState.Refreshing -> s.stale.myPosts
        else -> false
    }
    val feedListState = key(if (showingMyPosts) "my-posts" else selectedGroupId) { rememberLazyListState() }
    // Messages' own scroll position, hoisted for the same reason as feedListState: the
    // Messages body is removed from composition whenever the user switches to Posts or a
    // group, so a list state owned down inside MessagesScreen would reset scroll (and
    // re-trigger paging from the top) on every visit.
    val messagesListState = rememberLazyListState()
    // "Unread only" filter (issue #210): a purely client-side toggle over the already-
    // loaded feed. Unlike feedListState above, this is intentionally NOT scoped per
    // group — it's a standing preference the user sets once and expects to carry across
    // group switches, not a per-group default that resets to "show all" each time.
    var showUnreadOnly by remember { mutableStateOf(false) }
    // Collapsed state of the pinned-topics section. Hoisted here (not owned by FeedList)
    // for the same reason as feedListState: FeedList is removed from composition while a
    // topic is open, so state owned by it would reset on return. Like showUnreadOnly it
    // deliberately carries across group switches — folding the pinned section away is a
    // standing "I don't need these" preference, not a per-group choice.
    var pinnedCollapsed by remember { mutableStateOf(false) }
    // THE Messages destination flag (issue #369, epic #365). This single boolean is how
    // Messages is selected — programmatically, set it to `true` (and it wins over whatever
    // the feed's own selection is, without disturbing it). Later work in this epic — the
    // drawer unread dot (#372) and the message-notification deep link (#375) — should drive
    // this flag rather than inventing a second mechanism.
    //
    // Why a screen-level flag and NOT a third field on FeedState.Loaded: Messages doesn't
    // share the feed's item pipeline at all, so threading it through FeedState would mean
    // touching every copy(...) in selectGroup/selectMyPosts/refresh/fetchFeed to carry a
    // value none of them can act on — and it would put a third mode into the feedListState
    // key (:433), which currently distinguishes "My Posts" from a group id and would collide
    // with the no-groups null case exactly as the comment above that key warns.
    //
    // Why it renders INSIDE the Scaffold rather than as a top-level early return like
    // eventsGroup/showSettings: those are pushed sub-screens with their own back arrow.
    // Messages is a peer drawer destination, so it has to keep the drawer and the top bar —
    // otherwise the user would land somewhere with no way back to Posts or Groups. Selecting
    // Posts or a group clears it (see the drawer call site below), which is the "back" here.
    var showingMessages by rememberSaveable { mutableStateOf(false) }
    // One-shot restore of the Messages destination on a cold start (issue #381). The
    // group / My Posts legs are restored inside FeedViewModel.load(); Messages is this
    // screen-level flag, so its leg is applied here — driving the existing flag, not a
    // second mechanism. The latch is rememberSaveable because showingMessages itself
    // already survives config changes and saved-instance restores, and re-running the
    // restore there could resurrect Messages after the user had navigated away.
    //
    // THE DEEP-LINK GUARD: a cold start from a notification runs this concurrently with
    // the routing effect below, and the tap must win — a restore landing after
    // clearNavigationForDeepLink() would stomp the destination the tap navigated to (or,
    // by design of shouldRestoreMessages never touching the feed's own selection, at
    // worst cover it — still wrong). The link is read through rememberUpdatedState and
    // checked both before and after the suspending store read, so a link that arrives
    // while the read is in flight still wins. The latch is set first, so this can never
    // re-fire later and undo a deep link (or a user navigation) after the fact.
    val deepLinkNow by rememberUpdatedState(deepLink)
    var lastDestinationRestored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (lastDestinationRestored) return@LaunchedEffect
        lastDestinationRestored = true
        if (deepLinkNow != null) return@LaunchedEffect // the tap wins; skip the read too
        val destination = lastDestinationStore?.load()
        if (shouldRestoreMessages(destination, deepLinkNow, FeatureFlags.messagesEnabled)) {
            showingMessages = true
        }
    }
    var selectedTopic by remember { mutableStateOf<FeedItem?>(null) }
    var selectedEventPermalink by remember { mutableStateOf<String?>(null) }
    var eventsGroup by remember { mutableStateOf<Group?>(null) }
    var composingEventGroup by remember { mutableStateOf<Group?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // Declared here (not at the feed chrome below) so the Settings block above can open it (#207).
    var showDebugPanel by remember { mutableStateOf(false) }
    // Declared here (not inside the Settings block above) so it outlives that subtree (#343).
    // The block is an early return, so tapping Back drops it out of composition immediately —
    // a scope remembered in there would be cancelled with it, killing an in-flight settings
    // save mid-write and silently reverting the toggle the user just flipped.
    val settingsScope = rememberCoroutineScope()
    // Hoisted here for the same lifetime reason as settingsScope, one step further (#360).
    // The whole NotificationSettings object is held (not just the cadence) so a per-kind
    // toggle change (issue #335) saves a mutated copy and never clobbers the cadence or the
    // other toggles — they all live in one serialized object.
    //
    // Remembered at screen lifetime rather than inside the Settings block because a
    // block-scoped `remember` + one-shot load re-read disk on *every* entry: toggle, Back,
    // reopen faster than the (now NonCancellable) save lands, and the fresh load returned
    // the pre-write value and rendered the toggle back where it started, with nothing left
    // to re-trigger a reload. The app is the only writer of this store — the event sync only
    // load()s it — so once loaded the in-memory value is authoritative and re-reading buys
    // nothing but that race.
    var notificationSettings by remember { mutableStateOf<NotificationSettings?>(null) }
    // Loaded once on first composition, not lazily on the first Settings open as it was
    // before #510: the feed's own subscribe control is gated on groupPostsEnabled, so
    // the value is needed by users who never open Settings at all. Still one local disk
    // read for the whole session — the null guard is what makes it once-only, so this
    // re-runs on each Settings open and immediately no-ops rather than clobbering an
    // in-flight optimistic edit. A cancelled read leaves it null and the next open retries.
    LaunchedEffect(showSettings) {
        if (notificationSettings == null) {
            notificationSettingsStore?.let { notificationSettings = it.load() }
        }
    }
    // Same reasoning as the scopes below, for the subscribe control's write: tapping the
    // bell and immediately opening a topic (or backing out of the group) must not cancel
    // the persist half of the optimistic update.
    val subscribeScope = rememberCoroutineScope()
    // Same reasoning as settingsScope above, for the topic-detail mute toggle's early-return
    // block: hoisted here so tapping Back right after toggling mute doesn't cancel the write.
    val muteScope = rememberCoroutineScope()
    // Same reasoning again, for block/unblock writes (issue #410): hoisted so navigating
    // away from the post/profile that triggered the write (which the confirmation dialog
    // dismisses immediately, before the suspend call above necessarily lands) can't cancel
    // it mid-flight.
    val blockScope = rememberCoroutineScope()
    // Opened from the Settings block below without clearing showSettings, so backing out
    // of About returns to the still-open Settings screen (issue #289).
    var showAbout by remember { mutableStateOf(false) }
    // Opened from Settings, same nav shape as showAbout (issue #410).
    var showBlockedUsers by remember { mutableStateOf(false) }
    // The in-app group browser (issue #232), opened from the drawer's "Find groups" row
    // and from the no-groups onboarding. rememberSaveable so a rotation mid-search keeps
    // the screen open.
    var showGroupSearch by rememberSaveable { mutableStateOf(false) }
    // Non-null while the in-app Ravelry web page is open — currently only the
    // account-deletion page (issues #478, #481). rememberSaveable so it survives the
    // configuration change a rotation causes mid-flow.
    var webPageUrl by rememberSaveable { mutableStateOf<String?>(null) }
    // Captured at the same instant as webPageUrl, and saved beside it, so the allowlist
    // is evaluated against the identity the page was OPENED for (issue #406's lesson).
    // Reading `user?.username` live at navigation time instead would be wrong for
    // exactly the reason #406 documents: the feed's copy of the signed-in user is
    // momentarily null while the feed reloads, which a rotation triggers — and this page
    // survives rotation (rememberSaveable). During that window the allowlist would
    // resolve to the handle-less /people/edit while the page sits on
    // /people/<handle>/edit, so the next navigation — Ravelry's own redirect, the login
    // POST, the delete link itself — would be cancelled as off-flow.
    var webPageUsername by rememberSaveable { mutableStateOf<String?>(null) }
    var composingTopic by rememberSaveable { mutableStateOf(false) }
    // The message composer (issue #374), following composingTopic's shape exactly: a
    // rememberSaveable flag plus an early return, not a new navigation mechanism.
    //
    // TWO flags rather than one, because the composer serves two entries with different
    // ways back: composingMessage is a new conversation reached from the Messages list's
    // FAB, and replyingToRootId is a reply reached from an open thread. Collapsing them into
    // one nullable would make "new message" and "reply to thread 0" the same value, and the
    // reply's Back has to land on the still-open thread while the new message's lands on the
    // list — which is exactly the distinction the early return below reads.
    var composingMessage by rememberSaveable { mutableStateOf(false) }
    // Set when the composer was opened from someone's PROFILE (issue #373) rather than from
    // the Messages FAB: the recipient is already decided, so the picker is skipped and this
    // person is addressed. Rides alongside composingMessage rather than replacing it — the
    // FAB entry still opens the same composer with this null and the picker showing.
    //
    // Plain remember, not rememberSaveable: UserSearchResult is not Saveable, the same trade
    // NewMessageScreen documents for its own picked recipient. A process death mid-compose
    // therefore degrades a locked composer to a searching one with the typing intact, which
    // is a recoverable inconvenience rather than a wrong recipient.
    var lockedMessageRecipient by remember { mutableStateOf<UserSearchResult?>(null) }
    var replyingToRootId by rememberSaveable { mutableStateOf<Long?>(null) }
    var sendingFeedback by rememberSaveable { mutableStateOf(false) }

    // Deep-link ids parked until the feed data needed to act on them arrives; see the
    // two resolver effects below for why each resolution has to be deferred.
    var pendingDeepLinkTopicId by remember { mutableStateOf<Long?>(null) }
    var pendingDeepLinkEventGroup by remember { mutableStateOf<Pair<String, Long>?>(null) }

    /**
     * Clears every navigation flag ahead of acting on a deep link.
     *
     * A tap must win over whatever screen is open — the early returns below (topic,
     * settings, events list, composers) would otherwise swallow it and the notification
     * would visibly do nothing. Factored out of the deep-link branches so a nav flag added
     * later can't be cleared in one of them and forgotten in the others — `showingMessages`
     * is in here for exactly that reason, and the Message/Messages branches then set it
     * back to true after this has cleared everything else (issue #375).
     */
    fun clearNavigationForDeepLink() {
        selectedTopic = null
        selectedEventPermalink = null
        showSettings = false
        showAbout = false
        showBlockedUsers = false
        showDebugPanel = false
        eventsGroup = null
        showingMessages = false
        composingTopic = false
        composingMessage = false
        lockedMessageRecipient = null
        replyingToRootId = null
        composingEventGroup = null
        sendingFeedback = false
        // These destinations also sit above the event/topic early returns, so a tap would
        // be swallowed while any of them is open (UI-F2).
        showGroupSearch = false
        webPageUrl = null
        webPageUsername = null
        closeOverlaysForDeepLink(viewModel.groupPreview, viewModel.messages, viewModel.projectPage)
        // The parks count as navigation state too: without this, a Topic link parked
        // while My Posts was still loading would resolve *after* a second tap sent the
        // user to an event, and the topic early return (which sits above the event one)
        // would cover the event they actually asked for.
        pendingDeepLinkTopicId = null
        pendingDeepLinkEventGroup = null
        // This path closes the composers without going through their onBack
        // handlers, so their attachment flows must be reset here too.
        viewModel.replyImage.reset()
        viewModel.newTopicImage.reset()
        viewModel.feedbackImage.reset()
        viewModel.newEvent.reset()
        viewModel.projectPicker.dismiss()
        viewModel.userProfile.dismiss()
    }

    /**
     * Brings the cross-group My Posts feed up, the shared first step of the Topic and
     * MyPosts deep links.
     *
     * `selectMyPosts()` no-ops when My Posts is already the active view (it's a "switch
     * to" call, not a "load" call) — which would otherwise strand a second notification
     * tap on stale content, since that is exactly the state a reply notification arrives
     * in. Refresh instead, so the tap that reported new replies actually pulls them in.
     */
    fun showMyPostsFeed(alreadyShowing: Boolean) {
        if (alreadyShowing) viewModel.feed.refresh() else viewModel.feed.selectMyPosts()
        // A reply notification means content moved under the drawer's unread dots too,
        // so re-evaluate them rather than leaving the tap to fix only the feed.
        viewModel.feed.refreshDrawerUnread()
    }

    // Deleting the opening post deletes the whole topic on Ravelry (issue #247): close
    // the now-gone thread view immediately instead of leaving it open, and refresh the
    // feed so the stale card disappears without waiting for a manual pull-to-refresh.
    LaunchedEffect(Unit) {
        viewModel.topicDetail.topicDeleted.collect {
            viewModel.replyImage.reset()
            viewModel.projectPicker.dismiss()
            selectedTopic = null
            viewModel.feed.refresh()
        }
    }

    // One unwrap for every stale-capable field: Loaded directly, Refreshing via
    // its stale snapshot, anything else has no data yet.
    val loaded = when (val s = state) {
        is FeedState.Loaded -> s
        is FeedState.Refreshing -> s.stale
        else -> null
    }
    val user = loaded?.user
    val groups = loaded?.groups ?: emptyList()

    val feedIsLoaded = state is FeedState.Loaded

    // Load the inbox when the Messages destination opens (issue #370).
    //
    // The username comes from the feed's ALREADY-RESOLVED current user rather than a fresh
    // getCurrentUser() call — MessagesViewModel needs it to tell inbound from outbound, and
    // the feed has fetched it before Messages can be reached. Keying on it (not just on
    // showingMessages) is what handles the one case where it isn't available yet:
    // showingMessages is rememberSaveable, so a process death while Messages was open
    // restores it as true while the feed is still loading. The effect then simply re-runs
    // once the user arrives instead of loading with a blank username.
    //
    // Re-entering Messages reloads rather than showing a cached list — a mailbox the user
    // just navigated back to is exactly where stale contents are most noticeable.
    LaunchedEffect(showingMessages, user?.username) {
        val username = user?.username ?: return@LaunchedEffect
        if (showingMessages) viewModel.messages.load(username)
    }
    // The My Posts items available right now — Loaded, or a Refreshing snapshot of them.
    // This is the lookup table a Topic deep link resolves its id against.
    val myPostsItems = if (loaded?.myPosts == true) loaded.items else emptyList()

    // A tapped notification lands here and is routed to one of five destinations. The two
    // feed-backed ones must wait for the feed to load — selectMyPosts() no-ops
    // before FeedState.Loaded, and a cold start from a notification arrives mid-load — so
    // the effect keys on the loaded flag too and consumes the link only once it has acted.
    LaunchedEffect(deepLink, feedIsLoaded) {
        when (val link = deepLink) {
            null -> Unit

            // Acts immediately rather than waiting for feedIsLoaded: the event detail
            // fetches its own data, and gating it here would strand the tap entirely if
            // the feed happened to fail to load.
            is DeepLink.Event -> {
                clearNavigationForDeepLink()
                viewModel.eventDetail.load(link.permalink)
                selectedEventPermalink = link.permalink
                // Putting the group's events list underneath is what makes back land
                // there, and a second back reach the feed (issue #351) — the
                // selectedEventPermalink early return sits above the eventsGroup one.
                // Null for reminder notifications, which carry no group at all — back
                // from the event then goes straight to the feed. See DeepLink.Event.
                val groupId = link.groupId
                if (groupId != null) {
                    val group = groups.firstOrNull { it.id == groupId }
                    // Groups not loaded yet (the usual cold-start-from-a-tap case) —
                    // park it for the resolver below.
                    if (group != null) eventsGroup = group
                    else pendingDeepLinkEventGroup = link.permalink to groupId
                }
                onDeepLinkConsumed()
            }

            // Switches to My Posts and parks the topic id; the resolver below opens the
            // thread once that feed has content to look the id up in.
            is DeepLink.Topic -> {
                if (!feedIsLoaded) return@LaunchedEffect // re-runs when it loads
                clearNavigationForDeepLink()
                showMyPostsFeed(alreadyShowing = loaded?.myPosts == true)
                pendingDeepLinkTopicId = link.topicId
                onDeepLinkConsumed()
            }

            DeepLink.MyPosts -> {
                if (!feedIsLoaded) return@LaunchedEffect
                clearNavigationForDeepLink()
                showMyPostsFeed(alreadyShowing = loaded?.myPosts == true)
                onDeepLinkConsumed()
            }

            // Feed-backed like the two above, so it waits for the load: the notification
            // carries only a group id, and the Group it resolves to is the one the drawer
            // lists (selectGroup takes the whole object, and a synthesized one would carry
            // a forum id nothing verified).
            is DeepLink.Group -> {
                if (!feedIsLoaded) return@LaunchedEffect // re-runs when it loads
                clearNavigationForDeepLink()
                val group = groups.firstOrNull { it.id == link.groupId }
                if (group != null) {
                    // selectGroup no-ops when that group is already the active filter — the
                    // state a second tap on the same group's notification arrives in — so
                    // refresh instead, exactly as showMyPostsFeed does for replies.
                    if (loaded?.selectedGroup?.id == group.id) viewModel.feed.refresh()
                    else viewModel.feed.selectGroup(group)
                    viewModel.feed.refreshDrawerUnread()
                } else {
                    // Left the group since the notification was posted; there is no row to
                    // land on, so the tap just opens the app where it already was.
                    AppLog.d("group deep link -> ${link.groupId} is no longer joined")
                }
                onDeepLinkConsumed()
            }

            // Acts immediately rather than waiting for feedIsLoaded (like Event, unlike the
            // two feed-backed destinations): the Messages destination replaces the feed body
            // entirely and reads none of its state, so gating on the feed would strand the
            // tap whenever the feed happened to fail to load.
            is DeepLink.Message -> {
                // Messages is compile-time gated out of release builds — see FeatureFlags.
                // A stale notification or shared link tapped on a release build must not
                // route here at all, since there's no drawer entry or FAB to land the user
                // on afterward.
                if (!FeatureFlags.messagesEnabled) {
                    onDeepLinkConsumed()
                    return@LaunchedEffect
                }
                clearNavigationForDeepLink()
                showingMessages = true
                // PARKED FOR #371. Selecting Messages is as far as this can route today —
                // the conversation detail screen doesn't exist yet, so there is nothing to
                // open the thread *in*. When #371 lands, this is where its id gets parked
                // for a resolver effect, following the pattern pendingDeepLinkTopicId uses
                // above; resolve on link.messageId ("the thread containing this message")
                // rather than link.threadRootId, which is best-effort — see DeepLink.Message.
                AppLog.d(
                    "message deep link -> thread ${link.threadRootId} " +
                        "message ${link.messageId}; showing Messages (conversation detail is #371)",
                )
                onDeepLinkConsumed()
            }

            DeepLink.Messages -> {
                if (!FeatureFlags.messagesEnabled) {
                    onDeepLinkConsumed()
                    return@LaunchedEffect
                }
                clearNavigationForDeepLink()
                showingMessages = true
                onDeepLinkConsumed()
            }
        }
    }

    // Phase 2 of a Topic deep link. `selectedTopic` is a whole FeedItem (author, post
    // count, unread counts, first-unread anchor…) and the notification carries only an
    // id, so the item is looked up in the My Posts page the branch above switched to
    // rather than synthesized — a synthetic item would show bogus unread state and no
    // first-unread anchor to jump to.
    // Keyed on the whole loaded snapshot, not just its items: a My Posts feed that loads
    // empty leaves the item list unchanged, and this effect still has to run so it can
    // release the parked id instead of waiting on a page that will never arrive.
    LaunchedEffect(pendingDeepLinkTopicId, loaded) {
        val topicId = pendingDeepLinkTopicId ?: return@LaunchedEffect
        // The branch that parked this id switched to My Posts synchronously
        // (selectMyPosts flips the chrome on the same frame), so a feed that is no
        // longer on My Posts means the user navigated away while the page was still
        // loading. Drop the link rather than leaving it parked to fire minutes later
        // and yank them into a topic out of nowhere — the same hazard the event
        // resolver below guards against.
        if (loaded?.myPosts != true) {
            if (loaded != null) pendingDeepLinkTopicId = null
            return@LaunchedEffect
        }
        // Wait until My Posts actually has content. A Refreshing snapshot is fine, and
        // in fact preferable: its unread state is the pre-notification one, which is
        // exactly where "jump to first unread" should land the user.
        if (myPostsItems.isEmpty() && !feedIsLoaded) return@LaunchedEffect
        // Releasing the park invalidates this effect's own key, so everything below must
        // stay non-suspending — a suspension point here would be cancelled mid-flight and
        // the navigation would silently not happen.
        pendingDeepLinkTopicId = null
        val topic = myPostsItems.firstOrNull { it.id == topicId }
        if (topic == null) {
            // The topic fell off page 1 of filtered_topics between the sync that
            // notified and the tap. Degrade to the My Posts feed that's already on
            // screen — better than a dead tap or a fabricated item.
            AppLog.d("deep-linked topic $topicId is not on the My Posts page; showing the feed")
            return@LaunchedEffect
        }
        // Mirrors onTopicClick below, including its composer resets.
        viewModel.replyImage.reset()
        viewModel.projectPicker.dismiss()
        viewModel.topicDetail.load(topic.id)
        selectedTopic = topic
    }

    // Phase 2 of an Event deep link whose group wasn't loaded when the tap arrived.
    // eventsGroup sits below the event-detail early return, so filling it in late is
    // invisible — it only decides where back lands.
    LaunchedEffect(pendingDeepLinkEventGroup, groups) {
        val (permalink, groupId) = pendingDeepLinkEventGroup ?: return@LaunchedEffect
        if (groups.isEmpty()) return@LaunchedEffect
        // Same non-suspending caveat as the topic resolver above.
        pendingDeepLinkEventGroup = null
        // If the user already backed out of the deep-linked event, leave them where they
        // are — pushing an events list under them now would yank them into a screen they
        // never asked for. A group that isn't found (they left it) also stays null,
        // which just means back goes to the feed.
        if (selectedEventPermalink != permalink) return@LaunchedEffect
        eventsGroup = groups.firstOrNull { it.id == groupId }
    }

    // Scrape events in the background as soon as the groups are known so the drawer's
    // per-group calendar badges are populated by the time it opens. Keyed on group
    // membership, NOT the list instance: drag-reordering the drawer (issue #97) replaces
    // the list with the same groups in a new order, and re-scraping on that briefly
    // knocks eventsState out of Loaded — visibly blinking every calendar badge off.
    val memberGroupIds = groups.map { it.id }.toSet()
    LaunchedEffect(memberGroupIds) {
        if (groups.isNotEmpty()) viewModel.events.load(groups)
    }

    // Per-group upcoming-event counts for the drawer badges. Events listed by several
    // groups are attributed to the first group that listed them (see EventsViewModel).
    val eventCounts: Map<Long, Int> = when (val s = eventsState) {
        is EventsState.Loaded -> s.events.groupingBy { it.group.id }.eachCount()
        else -> emptyMap()
    }

    // Rendered before every other screen: a project link can be tapped from a topic,
    // an event description, or the feedback preview, and the page must show over
    // whichever of them is open — backing out returns there untouched.
    val projectPageState by viewModel.projectPage.state.collectAsState()
    if (projectPageState !is ProjectPageState.Hidden) {
        val commentsState by viewModel.projectPage.commentsState.collectAsState()
        val postState by viewModel.projectPage.postState.collectAsState()
        val pattern by viewModel.projectPage.pattern.collectAsState()
        ProjectPageScreen(
            state = projectPageState,
            commentsState = commentsState,
            postState = postState,
            pattern = pattern,
            currentUsername = loaded?.user?.username,
            onBack = { viewModel.projectPage.dismiss() },
            onRetry = { viewModel.projectPage.retry() },
            onPostComment = { viewModel.projectPage.postComment(it) },
            onPostErrorShown = { viewModel.projectPage.acknowledgePostError() },
            onDeleteComment = { viewModel.projectPage.deleteComment(it) },
            onPostAcknowledged = { viewModel.projectPage.acknowledgePosted() },
            blockedUsernames = blockedUsernames,
        )
        return
    }

    // Rendered before everything: a username can be tapped from a topic, a feed card,
    // or an event's attendee list, and the profile must show over whichever is open —
    // backing out returns there untouched.
    val userProfileState by viewModel.userProfile.state.collectAsState()
    if (userProfileState !is UserProfileState.Hidden) {
        val profileUriHandler = LocalUriHandler.current
        val profileUsername = (userProfileState as? UserProfileState.Loaded)?.profile?.username
        UserProfileScreen(
            state = userProfileState,
            onBack = { viewModel.userProfile.dismiss() },
            onRetry = { viewModel.userProfile.retry() },
            onOpenProject = { project -> viewModel.projectPage.open(project) },
            onGroupClick = { group ->
                viewModel.userProfile.dismiss()
                viewModel.feed.selectGroup(group)
            },
            // Block a user (issue #410) from their own profile page. Stays open after
            // blocking (unlike onSendMessage/onGroupClick, which dismiss to hand off to
            // another screen) — blocking is complete in itself, and the header's action
            // flips to "Unblock" immediately from the same reactive blockedUsernames read.
            isBlocked = blockedUsernames.containsUsername(profileUsername),
            onBlockUser = { notifyDeveloper ->
                if (profileUsername != null) {
                    blockScope.launch {
                        withContext(NonCancellable) { blockedUsersStore?.block(profileUsername) }
                    }
                    if (notifyDeveloper) {
                        profileUriHandler.openUri(blockUserEmailUri(profileUsername))
                    }
                }
            },
            onUnblockUser = {
                if (profileUsername != null) {
                    blockScope.launch {
                        withContext(NonCancellable) { blockedUsersStore?.unblock(profileUsername) }
                    }
                }
            },
            // Opens the composer addressed to this person (issue #373). The profile is
            // DISMISSED rather than left underneath because this early return sits above
            // the composer's — leaving it open would swallow the composer and the button
            // would visibly do nothing. Back from the composer therefore lands on whatever
            // the profile was opened over, which is where the user was reading anyway.
            onSendMessage = { username ->
                val profile = (userProfileState as? UserProfileState.Loaded)?.profile
                lockedMessageRecipient = UserSearchResult(
                    // UserProfile.id defaults to 0, which is "not supplied", not user 0.
                    // Nothing reads it today — sendMessage addresses by username — but a
                    // real id is worth carrying for the same reason UserSearchResult keeps
                    // one at all: usernames are user-changeable, ids are not.
                    id = profile?.id?.takeIf { it != 0L },
                    username = username,
                    // Falls back to the handle so the "To:" row is never blank for a user
                    // who has set no first name.
                    displayName = profile?.firstName?.takeIf { it.isNotBlank() } ?: username,
                    avatarUrl = profile?.avatarUrl,
                )
                viewModel.userProfile.dismiss()
                // Clears any error or stale picker state left by a previous compose, so the
                // composer opens blank exactly as the FAB entry does.
                viewModel.messages.resetCompose()
                composingMessage = true
            },
            currentUsername = user?.username,
        )
        return
    }

    // Rendered before settings so "Send feedback" (opened from Settings) shows over it;
    // backing out returns to the still-open settings screen.
    if (sendingFeedback) {
        val feedbackState by viewModel.feedback.state.collectAsState()
        val feedbackAttachment by viewModel.feedbackImage.state.collectAsState()
        val uriHandler = LocalUriHandler.current
        FeedbackScreen(
            state = feedbackState,
            deviceInfo = deviceInfo,
            onBack = {
                sendingFeedback = false
                viewModel.feedback.reset()
                viewModel.feedbackImage.reset()
            },
            onSend = { title, description, details -> viewModel.feedback.send(title, description, details) },
            onSent = {
                sendingFeedback = false
                viewModel.feedback.acknowledgeSent()
                viewModel.feedbackImage.reset()
            },
            onOpenSupportGroup = {
                uriHandler.openUri("https://www.ravelry.com/groups/${SupportGroup.PERMALINK}")
            },
            attachment = feedbackAttachment,
            onImagePicked = { uri -> viewModel.attachFeedbackImage(uri) },
            onAttachmentInserted = { viewModel.feedbackImage.acknowledgeInserted() },
        )
        return
    }

    // Rendered before settings, same layering trick as About below: the deletion page
    // (issue #478) shows over Settings, which is still open behind it.
    webPageUrl?.let { pageUrl ->
        // The web view is created once, by the platform view's factory, and loads
        // immediately — so the cookie has to be in hand BEFORE the screen first composes.
        // Rendering it with a null cookie and filling it in from a LaunchedEffect would
        // land after that factory had already run, and the seeding would silently do
        // nothing. Hence: hold the render until the (local, fast) read completes.
        var deletionSessionCookie by remember { mutableStateOf<String?>(null) }
        var deletionSessionRead by remember { mutableStateOf(false) }
        LaunchedEffect(pageUrl) {
            deletionSessionCookie = viewModel.ravelrySessionCookie()
            deletionSessionRead = true
        }
        if (!deletionSessionRead) {
            Box(Modifier.fillMaxSize())
            return
        }
        WebPageScreen(
            url = pageUrl,
            title = "Delete account",
            // Seeded so iOS doesn't ask the user to sign in to Ravelry a second time just
            // to delete their account (Android already inherits the session).
            sessionCookie = deletionSessionCookie,
            // Only the pages the deletion flow actually walks — NOT "anything on
            // ravelry.com". The 2.1(a) crash came from a reviewer roaming Ravelry inside
            // a web view we had opened for them (issue #425); staying on Ravelry was
            // never the safety property.
            isAllowedNavigation = { isAllowedAccountDeletionNavigation(it, webPageUsername) },
            // Signing out here rather than at the tap: returning from the deletion page
            // should land on the login screen, not in the settings of an account that may
            // no longer exist (the confirmation dialog says so). The app cannot observe
            // whether the deletion went through, and of the two guesses this is the safe
            // one — a session held open against a deleted account 403s on every call,
            // while a user who changed their mind just signs back in.
            onClose = {
                webPageUrl = null
                webPageUsername = null
                onLogout()
            },
        )
        return
    }

    // Rendered before settings so "About FiberSocial" (opened from Settings, issue #289)
    // shows over it; backing out returns to the still-open settings screen.
    if (showAbout) {
        val uriHandler = LocalUriHandler.current
        AboutScreen(
            onBack = { showAbout = false },
            onOpenRepo = { uriHandler.openUri("https://github.com/torrey1028/FiberSocial") },
            onOpenPrivacyPolicy = { uriHandler.openUri("https://torrey1028.github.io/FiberSocial/") },
            onOpenTermsOfUse = { uriHandler.openUri("https://torrey1028.github.io/FiberSocial/terms-of-use.html") },
            // Private mailto, deliberately not the public "Send feedback" flow — see the
            // param KDoc on AboutScreen. Also reported to NCMEC/Ravelry per
            // legal/child-safety-standards.html; this is just the in-app entry point.
            onReportChildSafetyConcern = {
                uriHandler.openUri(
                    "mailto:$DEVELOPER_EMAIL" +
                        "?subject=FiberSocial%20child%20safety%20concern" +
                        "&body=Please%20describe%20what%20you%20observed%2C%20including%20a%20" +
                        "Ravelry%20username%2C%20group%2C%20or%20topic%20link%20if%20possible.",
                )
            },
        )
        return
    }

    // Rendered before settings, same shape as showAbout above (issue #410): "Blocked
    // users" (opened from Settings) shows over it; backing out returns to Settings.
    if (showBlockedUsers) {
        BlockedUsersScreen(
            // Sorted so the list has a stable, predictable order — a Set's iteration
            // order isn't guaranteed, and re-sorting on every recomposition (as opposed
            // to once when the set changes) would be wasted work for a list this small
            // that's never in the reactive hot path.
            blockedUsernames = remember(blockedUsernames) { blockedUsernames.sorted() },
            onBack = { showBlockedUsers = false },
            onUnblock = { username ->
                blockScope.launch { withContext(NonCancellable) { blockedUsersStore?.unblock(username) } }
            },
        )
        return
    }

    if (showSettings) {
        // notificationSettings and its one-shot load are hoisted to FeedScreen's state block
        // (see #360 there) so the optimistic value survives leaving and re-entering Settings.
        // Optimistically update local state, then persist. Null (still loading) is a no-op.
        // settingsScope is hoisted to FeedScreen's state block (see #343 there) so leaving
        // Settings doesn't cancel the save; NonCancellable covers the remaining case that
        // hoisting can't — FeedScreen itself leaving composition (logout, teardown) while a
        // save is in flight — so a started write always runs to completion either way.
        fun updateSettings(transform: (NotificationSettings) -> NotificationSettings) {
            val updated = notificationSettings?.let(transform) ?: return
            notificationSettings = updated
            settingsScope.launch { withContext(NonCancellable) { notificationSettingsStore?.save(updated) } }
        }
        SettingsScreen(
            user = user,
            onBack = { showSettings = false },
            onSignOut = onLogout,
            themeMode = themeMode,
            onThemeModeSelected = onThemeModeSelected,
            // effective: a legacy stored hours value migrates to a cadence bucket rather
            // than the dialog having nothing to render. Null while loading hides the row.
            pollCadence = notificationSettings?.effectivePollCadence,
            onPollCadenceSelected = { cadence ->
                updateSettings { it.copy(pollCadence = cadence) }
                // The host re-registers the periodic sync at the new cadence.
                onPollCadenceChanged(cadence)
            },
            eventRemindersEnabled = notificationSettings?.eventRemindersEnabled ?: true,
            onEventRemindersEnabledChange = { enabled ->
                updateSettings { it.copy(eventRemindersEnabled = enabled) }
                // Unlike the other two kinds, reminders have already-scheduled OS alarms
                // that only get cancelled/rescheduled when a sync actually runs — and the
                // next periodic one could be up to a day away (ONCE_A_DAY cadence). Force
                // it now, the same way an RSVP change already does (issue #185), so turning
                // reminders off actually silences an imminent one instead of letting it
                // fire anyway.
                onRunEventSync()
            },
            newGroupEventsEnabled = notificationSettings?.newGroupEventsEnabled ?: true,
            onNewGroupEventsEnabledChange = { enabled ->
                updateSettings { it.copy(newGroupEventsEnabled = enabled) }
            },
            topicRepliesEnabled = notificationSettings?.topicRepliesEnabled ?: true,
            onTopicRepliesEnabledChange = { enabled ->
                updateSettings { it.copy(topicRepliesEnabled = enabled) }
            },
            newMessagesEnabled = notificationSettings?.newMessagesEnabled ?: true,
            onNewMessagesEnabledChange = { enabled ->
                // No onRunEventSync() here, unlike the reminders toggle above: messages
                // schedule no OS alarms, so there's nothing already queued that a forced
                // sync would have to cancel. Turning the kind off just means the next sync
                // skips the inbox fetch and clears the mark (EventSyncRunner.sync), which
                // is exactly what the other two alarm-less kinds do.
                updateSettings { it.copy(newMessagesEnabled = enabled) }
            },
            groupPostsEnabled = notificationSettings?.groupPostsEnabled ?: true,
            onGroupPostsEnabledChange = { enabled ->
                // No onRunEventSync() here, same as the messages toggle: no OS alarms are
                // queued for this kind, so there is nothing an immediate sync would cancel.
                // Turning it off makes the next sync skip the per-group topic pages and
                // clear the marks (EventSyncRunner.sync); the per-group subscriptions
                // themselves are deliberately left alone, so turning it back on restores
                // the user's choices instead of asking them to pick every group again.
                updateSettings { it.copy(groupPostsEnabled = enabled) }
            },
            // Debug panel now lives in Settings (debug builds only) instead of the top bar (#207).
            onOpenDebugPanel = if (debugPanelEnabled) {
                { showSettings = false; showDebugPanel = true }
            } else {
                null
            },
            onOpenAbout = { showAbout = true },
            onOpenBlockedUsers = { showBlockedUsers = true },
            // Guideline 5.1.1(v). Ravelry's deletion control is a logged-in
            // profile-edit link with no API behind it, so the last step is necessarily a
            // web page — but it opens IN the app, not by punting to the default browser,
            // which is what guideline 4 rejected 0.3.2 for (issue #481). Sign-out happens
            // when that page is closed, not here: this screen is inside FeedScreen, so
            // logging out now would tear the page down before the user ever saw it.
            onDeleteAccount = {
                // Both captured from the same read of `user`, so the page and the
                // allowlist guarding it can never be resolved against different
                // identities. See webPageUsername's declaration.
                val handle = user?.username
                webPageUsername = handle
                webPageUrl = ravelryAccountDeletionUrl(handle)
            },
        )
        return
    }

    // The message composer (issue #374). ABOVE the open-thread return on purpose: a reply is
    // composed from inside a thread, so it has to win over the screen it was launched from,
    // exactly as the topic composer sits above the feed it posts to.
    if (composingMessage || replyingToRootId != null) {
        val sendState by viewModel.messages.sendState.collectAsState()
        val recipientSearch by viewModel.messages.recipientSearch.collectAsState()
        val replyRootId = replyingToRootId
        val replyThread = openMessageThread?.thread?.takeIf { it.rootId == replyRootId }
        // Leaves the composer without sending; the reply case lands back on its thread,
        // which is still open behind this.
        val leaveComposer = {
            composingMessage = false
            lockedMessageRecipient = null
            replyingToRootId = null
            viewModel.messages.resetCompose()
        }
        NewMessageScreen(
            sendState = sendState,
            searchState = recipientSearch,
            onQueryChange = { viewModel.messages.searchRecipients(it) },
            onSend = { recipient, subject, bodyText ->
                if (replyRootId != null) {
                    // reply.json, never create.json — see MessagesViewModel.sendReply.
                    viewModel.messages.sendReply(replyRootId, bodyText)
                } else {
                    // Non-null by construction: Send is disabled until a recipient is
                    // committed from the picker, and a typed name is never a recipient.
                    recipient?.let { viewModel.messages.sendNewMessage(it.username, subject, bodyText) }
                }
            },
            onSent = {
                leaveComposer()
                viewModel.messages.acknowledgeSent()
                // No refetch: the sent message was appended to the accumulated list and the
                // threads regrouped, so the conversation behind this — and its list row —
                // already show it.
            },
            onBack = leaveComposer,
            // Null for the FAB entry, which searches; non-null only for the profile entry
            // (issue #373). Ignored in reply mode, which fixes the recipient its own way.
            lockedRecipient = lockedMessageRecipient,
            replyTo = replyThread?.let {
                ReplyContext(
                    counterpartName = it.counterpart?.username?.takeIf { name -> name.isNotBlank() }
                        ?: "this conversation",
                    subject = replySubject(it.subject),
                )
            },
        )
        return
    }

    // A conversation is open (issue #371). A pushed sub-screen with its own back arrow, so
    // it early-returns like the topic detail rather than rendering inside the Scaffold the
    // way the messages LIST does — the list is a drawer destination and has to keep the
    // drawer; a thread is one level down from it and back is the way out.
    val threadState = openMessageThread
    if (threadState != null) {
        MessageThreadScreen(
            state = threadState,
            // From the retained ViewModel, not the feed's `user`: the feed reloads after a
            // rotation, so its user is null for a frame and sent messages looked received
            // (issue #406).
            currentUsername = threadState.currentUsername,
            // Read state is already applied by the time this fires: openThread() marked the
            // thread read when it opened it, and updated the list row from the same
            // regrouping, so the row behind is correct the instant it reappears.
            onBack = { viewModel.messages.closeThread() },
            onReply = {
                viewModel.messages.resetCompose()
                replyingToRootId = threadState.thread.rootId
            },
            // Left null on purpose — the mute affordance renders disabled until issue #377
            // supplies the behaviour. See MessageThreadScreen.
            onToggleMute = null,
        )
        return
    }

    if (selectedTopic != null) {
        // Captured once: the send lambda runs later, when another handler may already
        // have nulled selectedTopic in the same frame — a !! there would crash.
        val topic = selectedTopic!!
        val replyState by viewModel.topicDetail.replyState.collectAsState()
        val deleteState by viewModel.topicDetail.deleteState.collectAsState()
        val editState by viewModel.topicDetail.editState.collectAsState()
        val reportState by viewModel.topicDetail.reportState.collectAsState()
        val replyAttachment by viewModel.replyImage.state.collectAsState()
        val uriHandler = LocalUriHandler.current
        // Best-effort group permalink for the "report to app developer" email's post
        // link (issue #409): neither FeedItem nor Post carries a Ravelry permalink of
        // its own (see reportPostEmailUri), so this resolves it from whichever groups
        // are already loaded in the feed. Null (e.g. state still Loading) just means the
        // email body falls back to identifying details instead of a clickable link.
        val groupPermalink = remember(topic.groupId, state) {
            val groups = when (val s = state) {
                is FeedState.Loaded -> s.groups
                is FeedState.Refreshing -> s.stale.groups
                else -> emptyList()
            }
            groups.firstOrNull { it.id == topic.groupId }?.permalink
        }
        val currentUsername = when (val s = state) {
            is FeedState.Loaded -> s.user.username
            is FeedState.Refreshing -> s.stale.user.username
            else -> null
        }
        // Per-topic reply mute (issue #338): load this topic's muted state, then persist a
        // toggle back to the dedicated store. Keyed on topic.id so re-entry reloads it.
        var topicMuted by remember(topic.id) { mutableStateOf(false) }
        LaunchedEffect(topic.id) {
            mutedTopicsStore?.let { topicMuted = topic.id in it.load() }
        }
        TopicDetailRoute(
            topic = topic,
            postsState = topicDetailState,
            isMuted = topicMuted,
            onToggleMute = {
                val store = mutedTopicsStore ?: return@TopicDetailRoute
                val nowMuted = !topicMuted
                topicMuted = nowMuted // optimistic; the store write follows
                muteScope.launch {
                    // mutate(), not load()-then-save(): a background sync's retention
                    // pruning can run concurrently, and separate load/save calls here
                    // could race it and silently lose this toggle (or resurrect a mute
                    // the sync just pruned).
                    withContext(NonCancellable) {
                        store.mutate { current ->
                            if (nowMuted) current + topic.id else current - topic.id
                        }
                    }
                }
            },
            replyState = replyState,
            onVote = { post, type -> viewModel.topicDetail.toggleVote(post, type) },
            onSendReply = { body -> viewModel.topicDetail.sendReply(topic.id, body) },
            onReplySent = { viewModel.topicDetail.acknowledgeReplySent() },
            onBack = {
                // An upload result that lands after leaving must not append into the
                // next topic's draft.
                viewModel.replyImage.reset()
                viewModel.projectPicker.dismiss()
                selectedTopic = null
            },
            // A reply bumps its topic to the top of the website's feed; refresh here so
            // the app catches up instead of showing stale ordering/last-reply data until
            // the next natural reload (issue #88). Skipped when the user merely browsed
            // and backed out, to avoid an unnecessary network call/spinner flash.
            onRefreshFeed = { viewModel.feed.refresh() },
            onRefresh = { viewModel.topicDetail.load(topic.id) },
            onLoadMore = { viewModel.topicDetail.loadMore() },
            onLoadUntil = { target -> viewModel.topicDetail.loadUntilPost(target) },
            // Leaving the thread: sync Ravelry's read marker to how far the user scrolled
            // and mirror it in the feed card's unread badge (issue #206).
            onMarkRead = { lastRead ->
                // The "Your Posts" dot re-check is sequenced behind the mark-read (issue
                // #350 part 2), not fired next to it: it is a GET that would race this
                // POST and, on winning, report the pre-read state.
                viewModel.topicDetail.markRead(topic.id, lastRead) {
                    viewModel.feed.refreshDrawerUnreadAfterReading(topic.id)
                }
                viewModel.feed.markTopicReadUpTo(topic.id, lastRead)
            },
            currentUsername = currentUsername,
            deleteState = deleteState,
            onDeletePost = { post -> viewModel.topicDetail.deletePost(post) },
            onDeleteErrorShown = { viewModel.topicDetail.acknowledgeDeleteError() },
            editState = editState,
            onEditPost = { post, newBody -> viewModel.topicDetail.editPost(post, newBody) },
            onEditErrorShown = { viewModel.topicDetail.acknowledgeEditError() },
            reportState = reportState,
            onReportPost = { post -> viewModel.topicDetail.openReportDialog(post) },
            onSubmitReport = { reasonId, escalate, comment ->
                viewModel.topicDetail.submitReport(reasonId, escalate, comment)
            },
            onDismissReport = { viewModel.topicDetail.dismissReport() },
            onReportSent = { viewModel.topicDetail.acknowledgeReportSent() },
            // Secondary channel (issue #409): a private, pre-addressed email — same
            // mechanism as AboutScreen's onReportChildSafetyConcern — that the user still
            // has to send themself. Never auto-sent.
            onReportToDeveloper = { post ->
                uriHandler.openUri(reportPostEmailUri(topic, post, groupPermalink))
            },
            // Block a user (issue #410): the per-post overflow menu's second action.
            // blockedUsernames drives the reply list's instant filtering; onBlockUser
            // persists the block (and, if requested, opens the same drafts-only
            // notify-the-developer mailto as onReportToDeveloper above) after the
            // confirmation dialog TopicDetailScreen itself renders.
            blockedUsernames = blockedUsernames,
            onBlockUser = { post, notifyDeveloper ->
                val username = post.user?.username
                if (username != null) {
                    blockScope.launch {
                        withContext(NonCancellable) { blockedUsersStore?.block(username) }
                    }
                    if (notifyDeveloper) {
                        uriHandler.openUri(blockUserEmailUri(username, topic, post, groupPermalink))
                    }
                }
            },
            attachment = replyAttachment,
            onImagePicked = { uri -> viewModel.attachReplyImage(uri) },
            onAttachmentInserted = { viewModel.replyImage.acknowledgeInserted() },
            onPickFromProjects = currentUsername?.let { u -> { viewModel.projectPicker.open(u) } },
            // Restores the reply list's scroll position on re-entry (issue #243): opening a
            // project link from within a topic composes the project page over this route via
            // an early-return above, tearing TopicDetailScreen (and its rememberLazyListState)
            // down; the ViewModel's plain field is what survives to seed it back on return.
            initialScrollPosition = viewModel.topicDetail.scrollPositionFor(topic.id),
            onScrollPositionChanged = { index, offset ->
                viewModel.topicDetail.setScrollPosition(topic.id, index, offset)
            },
        )
        ProjectPhotoPickerHost(viewModel, target = viewModel.replyImage)
        return
    }

    // The group browser and the preview of a not-yet-joined group (issue #232). Rendered
    // AFTER the topic-detail block on purpose: a topic opened from a previewed group has
    // to layer over it, exactly as one opened from the feed does. The preview sits ahead
    // of the browser because it is opened from a search result.
    val groupSearch = viewModel.groupSearch
    val joiningPermalink by groupSearch.joiningPermalink.collectAsState()
    val joinedPermalinks by groupSearch.joinedPermalinks.collectAsState()
    val joinError by groupSearch.joinError.collectAsState()
    val groupPreviewState by viewModel.groupPreview.state.collectAsState()

    if (groupPreviewState !is GroupPreviewState.Hidden) {
        val previewGroup = (groupPreviewState as? GroupPreviewState.Loaded)?.group
            ?: (groupPreviewState as? GroupPreviewState.Loading)?.group
            ?: (groupPreviewState as? GroupPreviewState.Error)?.group
        GroupPreviewScreen(
            state = groupPreviewState,
            onBack = { viewModel.groupPreview.close() },
            onTopicClick = { topic ->
                // Same resets as the feed's own topic open, for the same reasons.
                viewModel.replyImage.reset()
                viewModel.projectPicker.dismiss()
                viewModel.topicDetail.load(topic.id)
                selectedTopic = topic
            },
            isJoining = previewGroup != null && joiningPermalink == previewGroup.permalink,
            isJoined = previewGroup != null && previewGroup.permalink in joinedPermalinks,
            joinError = joinError,
            onJoin = { group -> groupSearch.join(group) },
            onDismissJoinError = groupSearch::dismissJoinError,
            onRetry = { viewModel.groupPreview.retry() },
            onLoadMore = { viewModel.groupPreview.loadMore() },
        )
        return
    }

    if (showGroupSearch) {
        val groupSearchState by groupSearch.state.collectAsState()
        val groupSearchQuery by groupSearch.query.collectAsState()
        // Loads the browse listing on first entry; the ViewModel makes repeat calls a
        // no-op, so re-entering the screen doesn't re-fetch what's already there.
        LaunchedEffect(Unit) { groupSearch.start() }
        GroupSearchScreen(
            state = groupSearchState,
            query = groupSearchQuery,
            onQueryChange = groupSearch::onQueryChanged,
            joiningPermalink = joiningPermalink,
            joinedPermalinks = joinedPermalinks,
            joinError = joinError,
            onRetry = groupSearch::retry,
            onLoadMore = groupSearch::loadMore,
            onJoin = groupSearch::join,
            onDismissJoinError = groupSearch::dismissJoinError,
            onBack = { showGroupSearch = false },
            // Opens the group in-app rather than bouncing to ravelry.com: its topics read
            // exactly as a joined group's do, with a Join button on top.
            onOpenGroup = { group -> viewModel.groupPreview.open(group) },
        )
        return
    }

    if (composingTopic) {
        val newTopicState by viewModel.newTopic.state.collectAsState()
        val newTopicAttachment by viewModel.newTopicImage.state.collectAsState()
        NewTopicScreen(
            groups = groups,
            initialGroup = loaded?.selectedGroup,
            state = newTopicState,
            attachment = newTopicAttachment,
            onImagePicked = { uri -> viewModel.attachNewTopicImage(uri) },
            onAttachmentInserted = { viewModel.newTopicImage.acknowledgeInserted() },
            onPickFromProjects = loaded?.user?.username?.let { u -> { viewModel.projectPicker.open(u) } },
            onBack = {
                composingTopic = false
                viewModel.newTopic.reset()
                viewModel.newTopicImage.reset()
                viewModel.projectPicker.dismiss()
            },
            onPost = { group, title, body, summary ->
                viewModel.newTopic.create(group.forumId, title, body, summary)
            },
            onCreated = { topic, group ->
                composingTopic = false
                viewModel.newTopic.acknowledgeCreated()
                viewModel.newTopicImage.reset()
                viewModel.projectPicker.dismiss()
                // Land the author inside their new topic, and refresh so the feed
                // shows it once they navigate back.
                viewModel.topicDetail.load(topic.id)
                selectedTopic = FeedItem(
                    id = topic.id,
                    groupId = group.id,
                    groupName = group.name,
                    lastPostAt = topic.repliedAt ?: topic.createdAt,
                    // The create response includes created_by_user; the signed-in user
                    // is the same person if it ever doesn't.
                    author = topic.createdByUser ?: loaded?.user ?: RavelryUser(username = "unknown"),
                    title = topic.title,
                    bodySummary = topic.summary.orEmpty(),
                    bodySummaryHtml = topic.summaryHtml.orEmpty(),
                    // A just-created topic has only the opening post and the author has,
                    // by definition, read it — nothing unread to scroll to.
                    postCount = topic.postsCount,
                )
                viewModel.feed.refresh()
            },
        )
        ProjectPhotoPickerHost(viewModel, target = viewModel.newTopicImage)
        return
    }

    if (selectedEventPermalink != null) {
        // Captured once for the same reason as `topic` above: onRefresh runs later,
        // when another handler may already have nulled selectedEventPermalink.
        val permalink = selectedEventPermalink!!
        val attendees by viewModel.eventDetail.attendees.collectAsState()
        EventDetailScreen(
            eventPermalink = permalink,
            state = eventDetailState,
            attendees = attendees,
            onBack = { selectedEventPermalink = null },
            onToggleAttendance = { viewModel.eventDetail.toggleAttendance() },
            onRefresh = { viewModel.eventDetail.load(permalink) },
        )
        return
    }

    if (composingEventGroup != null) {
        // Captured once for the same reason as `topic`/`permalink` above.
        val group = composingEventGroup!!
        val newEventState by viewModel.newEvent.state.collectAsState()
        val newEventStates by viewModel.newEvent.states.collectAsState()
        NewEventScreen(
            group = group,
            state = newEventState,
            statesForCountry = newEventStates,
            onBack = {
                composingEventGroup = null
                viewModel.newEvent.reset()
            },
            onCountrySelected = { countryId -> viewModel.newEvent.loadStates(countryId) },
            onCreate = { input -> viewModel.newEvent.create(input) },
            onCreated = { permalink ->
                composingEventGroup = null
                viewModel.newEvent.reset()
                // Land the moderator inside their new event, and refresh the events
                // list so it shows up once they navigate back.
                viewModel.eventDetail.load(permalink)
                selectedEventPermalink = permalink
                viewModel.events.load(groups)
            },
        )
        return
    }

    if (eventsGroup != null) {
        EventsScreen(
            state = eventsState,
            group = eventsGroup!!,
            onBack = { eventsGroup = null },
            onEventClick = { groupEvent ->
                viewModel.eventDetail.load(groupEvent.event.permalink)
                selectedEventPermalink = groupEvent.event.permalink
            },
            onRefresh = { viewModel.events.load(groups) },
            onAddEvent = {
                val group = eventsGroup!!
                composingEventGroup = group
                viewModel.newEvent.loadForm(group.id)
            },
        )
        return
    }

    // Initial load: show a full-page loading screen instead of the drawer + empty group
    // list + a settings page with nothing to act on, so the user can't click around
    // half-built chrome while groups are still loading (issue #233).
    //
    // ...but never over Messages (#369). Messages doesn't read the feed state at all, so
    // a Loading state while it's up would replace a perfectly valid screen with a
    // full-page spinner AND take the drawer away, stranding the user. No current caller
    // can reach that combination — feed.load() runs once on entry, and the other two
    // callers (Error retry, pull-to-refresh) are unreachable while Messages covers the
    // feed — so this guard is insurance, not a bug fix. It stops being insurance the
    // moment anything else routes through load().
    if (state is FeedState.Loading && !showingMessages) {
        LaunchLoadingScreen()
        return
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    // Shared by the drawer's "Find groups" row and the no-groups onboarding state
    // (issue #431). Both now open the in-app browser (issue #232); this used to send the
    // user out to ravelry.com/groups/search in a real browser, which left the app for a
    // job the API can do natively — search and join both already have first-class calls.
    val onFindGroups = {
        scope.launch { drawerState.close() }
        showGroupSearch = true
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
            showingMessages = false
            defaultGroup?.let { viewModel.feed.selectGroup(it) }
        },
    )
    CloseDrawerOnBack(drawerState)

    val title = when {
        showingMessages -> "Messages"
        showingMyPosts -> "Posts"
        else -> loaded?.selectedGroup?.name ?: "FiberSocial"
    }
    val selectedGroup = loaded?.selectedGroup
    // What the chrome treats as the active feed selection. Messages overrides the feed's own
    // selection without clearing it (see showingMessages above), so while it's up neither the
    // group rows nor "Posts" may paint as selected and the top bar must drop the group badge —
    // otherwise two destinations look active at once and the badge contradicts the title.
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
                    showingMessages = false
                    viewModel.feed.selectMyPosts()
                },
                messagesSelected = showingMessages,
                onMessagesSelected = {
                    scope.launch { drawerState.close() }
                    showingMessages = true
                    // The Messages leg of the issue #381 persist; the Posts and group
                    // rows persist theirs inside selectMyPosts/selectGroup.
                    lastDestinationStore?.let { store ->
                        scope.launch { store.save(LastDestination.Messages) }
                    }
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
                    // Reset on open as well as on close (the ImageAttachmentViewModel
                    // contract, same as onNewTopicClick): the composer can unmount
                    // without any close callback firing — e.g. session expiry swapping
                    // FeedScreen for login mid-upload — and the platform models outlive
                    // logout, so a stale Error/Ready would greet the next feedback draft.
                    viewModel.feedbackImage.reset()
                    sendingFeedback = true
                },
                onJoinFeedbackGroup = { viewModel.feed.joinSupportGroup(SupportGroup.PERMALINK) },
                onGroupSelected = { group ->
                    scope.launch { drawerState.close() }
                    showingMessages = false
                    viewModel.feed.selectGroup(group)
                },
                onReorder = { viewModel.feed.reorderGroups(it) },
                onFindGroups = onFindGroups,
                isRefreshing = state is FeedState.Refreshing,
                onRefresh = {
                    viewModel.feed.refresh()
                    // Re-check the unread dots on a drawer pull-to-refresh (unread indicators).
                    viewModel.feed.refreshDrawerUnread()
                },
                onLeaveGroup = { group -> viewModel.feed.leaveGroup(group) },
                leavingGroupId = leavingGroupId,
                leaveError = leaveError,
                onAcknowledgeLeaveError = { viewModel.feed.acknowledgeLeaveError() },
                onGroupEventsClick = { group ->
                    scope.launch { drawerState.close() }
                    eventsGroup = group
                },
                onSettingsClick = {
                    scope.launch { drawerState.close() }
                    showSettings = true
                },
            )
        },
    ) {
        Scaffold(
            topBar = {
                FeedTopBar(
                    title = title,
                    selectedGroup = chromeSelectedGroup,
                    onOpenDrawer = {
                        viewModel.feed.acknowledgeJoinError()
                        scope.launch { drawerState.open() }
                    },
                    showUnreadOnly = showUnreadOnly,
                    onToggleUnreadOnly = { showUnreadOnly = !showUnreadOnly },
                    // The unread filter acts on the topic feed, which isn't what's on screen
                    // while Messages is up — leaving it there would offer a control that
                    // silently does nothing. Same while the no-groups onboarding is up:
                    // there are no topics to filter yet, and the onboarding deliberately
                    // wins over the filter's empty state below.
                    showFilter = !showingMessages &&
                        !(loaded != null && groups.isEmpty() && !showingMyPosts),
                )
            },
            floatingActionButton = {
                // Messages gets the FAB slot the feed's own FABs vacate here (issue #374):
                // "New topic" and the events shortcut both act on the topic feed that
                // Messages has replaced, so the slot is free for "New message".
                if (showingMessages) {
                    FloatingActionButton(
                        onClick = {
                            viewModel.messages.resetCompose()
                            composingMessage = true
                        },
                        modifier = Modifier.testTag("NewMessageFab"),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "New message")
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
                            val store = subscribedGroupsStore ?: return@FeedFabs
                            subscribeScope.launch {
                                withContext(NonCancellable) { store.setSubscribed(group.id, subscribe) }
                            }
                        },
                        onGroupEventsClick = { group -> eventsGroup = group },
                        onNewTopicClick = {
                            viewModel.newTopic.reset()
                            viewModel.newTopicImage.reset()
                            // Also dismiss the shared project picker: it survives config
                            // changes in the ViewModel, so a picker left open in a prior
                            // composer would otherwise reappear over this fresh one.
                            viewModel.projectPicker.dismiss()
                            composingTopic = true
                        },
                    )
                }
            },
        ) { padding ->
            // Messages replaces the feed content while keeping the drawer and top bar, so the
            // user can navigate back out to Posts or a group (issue #370, epic #365).
            // Blocked-user filtering (issue #410): a conversation whose counterpart is
            // blocked is dropped entirely from the mailbox, reactively — see
            // filterBlockedThreads. remember(..) avoids rebuilding the state (and its
            // wrapped List) on every unrelated recomposition of this large composable.
            val displayedMessagesState = remember(messagesState, blockedUsernames) {
                val snapshot = messagesState
                when (snapshot) {
                    is MessagesState.Loaded -> snapshot.copy(
                        threads = filterBlockedThreads(snapshot.threads, blockedUsernames),
                    )
                    else -> snapshot
                }
            }
            if (showingMessages) MessagesScreen(
                state = displayedMessagesState,
                onRefresh = { viewModel.messages.refresh() },
                // NOT refresh(): retry has to work from the error state, where refresh has
                // no loaded content to refresh and would no-op — that is exactly the open
                // bug #330 on the events screen ("pull-to-refresh doesn't work on 'Couldn't
                // load events.'"). retry() always restarts the load.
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
                // RavelryApiClient.markMessageRead, and the same shape FeedScreen already
                // sequences for topics via TopicDetailViewModel.markRead's onMarked.
                onThreadClick = { thread ->
                    viewModel.messages.openThread(thread.rootId) {
                        viewModel.feed.refreshMessagesUnreadAfterReading()
                    }
                },
                modifier = Modifier.padding(padding),
                listState = messagesListState,
            )
            else when (val s = state) {
                // Loading is handled by the full-page LaunchLoadingScreen early-return
                // above (issue #233), so it never reaches the Scaffold; this arm only
                // keeps the sealed `when` exhaustive.
                FeedState.Loading -> Unit

                // Recovery must go through load(), not refresh(): refresh() no-ops
                // unless the state is Loaded, so from Error it can never leave the
                // error screen (issue: feed stuck on "couldn't load" until the app
                // was force-restarted).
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

                is FeedState.Loaded -> PullToRefreshBox(
                    refreshing = false,
                    onRefresh = { viewModel.feed.refresh() },
                    modifier = Modifier.padding(padding),
                ) {
                    val displayedItems = filterBlocked(filterUnread(s.items, showUnreadOnly), blockedUsernames)
                    // A brand-new Ravelry user with no groups would otherwise land on a
                    // blank page (issue #431) — welcome them and point at the same
                    // in-app group browser the drawer offers. Checked before the
                    // unread filter so toggling the filter can't replace the onboarding
                    // with a misleading "No unread topics". Group feed only: Messages has
                    // its own empty presentation; My Posts renders a bare empty list for
                    // a zero-groups user — a known gap tracked as issue #456.
                    if (s.groups.isEmpty() && !s.myPosts) {
                        NoGroupsOnboarding(onFindGroups = onFindGroups)
                    } else if (showUnreadOnly && displayedItems.isEmpty()) {
                        UnreadFilterEmptyState(
                            hasMore = s.hasMore,
                            loadingMore = s.loadingMore,
                            onLoadMore = { viewModel.feed.loadMore() },
                        )
                    } else {
                        FeedList(
                            items = displayedItems,
                            hasMore = s.hasMore,
                            loadingMore = s.loadingMore,
                            onLoadMore = { viewModel.feed.loadMore() },
                            listState = feedListState,
                            pinnedCollapsed = pinnedCollapsed,
                            onTogglePinnedCollapsed = { pinnedCollapsed = !pinnedCollapsed },
                            pinnedSectionEnabled = !showingMyPosts,
                            showGroupNames = showingMyPosts,
                            onTopicClick = { topic ->
                                // Reset on open as well as on back, so this topic's reply
                                // composer starts from a clean attachment flow no matter how
                                // the previous one was left. Dismiss the shared project picker
                                // too — it outlives a config change in the ViewModel and would
                                // otherwise reappear over this topic's composer.
                                viewModel.replyImage.reset()
                                viewModel.projectPicker.dismiss()
                                viewModel.topicDetail.load(topic.id)
                                selectedTopic = topic
                            },
                        )
                    }
                }
                // Switching groups (issue #214) empties the content while the new group
                // loads: show a centered spinner over the blank area instead of an empty
                // list under the pull indicator. A normal refresh keeps its stale content.
                // (This still gates on the RAW stale list, not the filtered one below — it's
                // asking "is there any previous content at all yet", not "did the filter
                // match anything".)
                is FeedState.Refreshing -> if (s.stale.items.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(padding),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                } else PullToRefreshBox(
                    refreshing = true,
                    onRefresh = { viewModel.feed.refresh() },
                    modifier = Modifier.padding(padding),
                ) {
                    val displayedItems = filterBlocked(filterUnread(s.stale.items, showUnreadOnly), blockedUsernames)
                    if (showUnreadOnly && displayedItems.isEmpty()) {
                        UnreadFilterEmptyState(
                            hasMore = s.stale.hasMore,
                            loadingMore = s.stale.loadingMore,
                            onLoadMore = { viewModel.feed.loadMore() },
                        )
                    } else {
                        FeedList(
                            items = displayedItems,
                            hasMore = s.stale.hasMore,
                            loadingMore = s.stale.loadingMore,
                            onLoadMore = { viewModel.feed.loadMore() },
                            listState = feedListState,
                            pinnedCollapsed = pinnedCollapsed,
                            onTogglePinnedCollapsed = { pinnedCollapsed = !pinnedCollapsed },
                            pinnedSectionEnabled = !showingMyPosts,
                            showGroupNames = showingMyPosts,
                            onTopicClick = { topic ->
                                // Reset on open as well as on back, so this topic's reply
                                // composer starts from a clean attachment flow no matter how
                                // the previous one was left. Dismiss the shared project picker
                                // too — it outlives a config change in the ViewModel and would
                                // otherwise reappear over this topic's composer.
                                viewModel.replyImage.reset()
                                viewModel.projectPicker.dismiss()
                                viewModel.topicDetail.load(topic.id)
                                selectedTopic = topic
                            },
                        )
                    }
                }
            }
        }
    }

    if (showDebugPanel) {
        DebugPanel(
            onForceSessionExpiry = { viewModel.debugForceSessionExpiry() },
            onForceFeedError = { viewModel.debugForceFeedError() },
            onRunEventSync = onRunEventSync,
            onDismiss = { showDebugPanel = false },
        )
    }
}

/**
 * Wraps [TopicDetailScreen] with tracking of whether a reply was successfully sent during
 * this visit to the topic. If so, navigating back also invokes [onRefreshFeed] so the feed
 * catches up with the new latest-reply/bump-to-top the website would show (issue #88).
 *
 * The refresh is skipped when the user only browsed the thread and backed out without
 * replying, so a plain back-navigation doesn't trigger an unnecessary network call/spinner
 * flash on the feed.
 */
@Composable
internal fun TopicDetailRoute(
    topic: FeedItem,
    postsState: TopicDetailState,
    replyState: ReplyState,
    onVote: (Post, VoteType) -> Unit,
    onSendReply: (String) -> Unit,
    onReplySent: () -> Unit,
    onBack: () -> Unit,
    onRefreshFeed: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit = {},
    onLoadUntil: (Int) -> Unit = {},
    onMarkRead: (Int) -> Unit = {},
    isMuted: Boolean = false,
    onToggleMute: () -> Unit = {},
    currentUsername: String? = null,
    deleteState: DeleteState = DeleteState.Idle,
    onDeletePost: (Post) -> Unit = {},
    onDeleteErrorShown: () -> Unit = {},
    editState: EditState = EditState.Idle,
    onEditPost: (Post, String) -> Unit = { _, _ -> },
    onEditErrorShown: () -> Unit = {},
    reportState: ReportState = ReportState.Idle,
    onReportPost: (Post) -> Unit = {},
    onSubmitReport: (reasonId: String, escalate: Boolean, comment: String) -> Unit = { _, _, _ -> },
    onDismissReport: () -> Unit = {},
    onReportSent: () -> Unit = {},
    onReportToDeveloper: (Post) -> Unit = {},
    blockedUsernames: Set<String> = emptySet(),
    onBlockUser: (post: Post, notifyDeveloper: Boolean) -> Unit = { _, _ -> },
    attachment: ImageAttachmentState = ImageAttachmentState.Idle,
    onImagePicked: (String) -> Unit = {},
    onAttachmentInserted: () -> Unit = {},
    onPickFromProjects: (() -> Unit)? = null,
    initialScrollPosition: ScrollPosition = ScrollPosition.TOP,
    onScrollPositionChanged: (index: Int, offset: Int) -> Unit = { _, _ -> },
) {
    // ReplyState is transient — it flips Sent -> Idle again as soon as the composer
    // acknowledges it (see ReplyComposer/acknowledgeReplySent) — so whether a reply went
    // out has to be latched here rather than read directly off replyState at onBack time.
    // Updated inline during composition, not via LaunchedEffect: an effect only runs in a
    // later apply-changes phase, leaving a window where onBack (composed in the same pass
    // that observed Sent) could read the not-yet-updated latch if back-navigation happens
    // before that effect gets a chance to run.
    var repliedThisVisit by remember { mutableStateOf(false) }
    repliedThisVisit = trackReplySent(repliedThisVisit, replyState)
    TopicDetailScreen(
        topic = topic,
        postsState = postsState,
        onBack = {
            if (repliedThisVisit) onRefreshFeed()
            onBack()
        },
        onVote = onVote,
        replyState = replyState,
        onSendReply = onSendReply,
        onReplySent = onReplySent,
        onRefresh = onRefresh,
        onLoadMore = onLoadMore,
        onLoadUntil = onLoadUntil,
        onMarkRead = onMarkRead,
        isMuted = isMuted,
        onToggleMute = onToggleMute,
        currentUsername = currentUsername,
        deleteState = deleteState,
        onDeletePost = onDeletePost,
        onDeleteErrorShown = onDeleteErrorShown,
        editState = editState,
        onEditPost = onEditPost,
        onEditErrorShown = onEditErrorShown,
        reportState = reportState,
        onReportPost = onReportPost,
        onSubmitReport = onSubmitReport,
        onDismissReport = onDismissReport,
        onReportSent = onReportSent,
        onReportToDeveloper = onReportToDeveloper,
        blockedUsernames = blockedUsernames,
        onBlockUser = onBlockUser,
        attachment = attachment,
        onImagePicked = onImagePicked,
        onAttachmentInserted = onAttachmentInserted,
        onPickFromProjects = onPickFromProjects,
        initialScrollPosition = initialScrollPosition,
        onScrollPositionChanged = onScrollPositionChanged,
    )
}

/**
 * Renders the pick-a-project-photo dialog for whichever composer is on screen and
 * routes the picked photo's markdown into that composer's attachment flow ([target]).
 * The dialog state lives in [FeedScreenModel.projectPicker]; only one composer
 * is ever visible at a time, so a single picker instance is safe to share.
 */
@Composable
private fun ProjectPhotoPickerHost(viewModel: FeedScreenModel, target: ImageAttachmentViewModel) {
    val pickerState by viewModel.projectPicker.state.collectAsState()
    ProjectPhotoPickerDialog(
        state = pickerState,
        onProjectSelected = { viewModel.projectPicker.selectProject(it) },
        onPhotoPicked = { project, photo ->
            viewModel.projectPicker.markdownFor(project, photo)?.let { target.insertExisting(it) }
            viewModel.projectPicker.dismiss()
        },
        onBackToProjects = { viewModel.projectPicker.backToProjects() },
        onDismiss = { viewModel.projectPicker.dismiss() },
    )
}

/**
 * Pure decision function backing [TopicDetailRoute]'s latch: once a reply has been sent
 * during a visit, it stays "true" regardless of later [replyState] transitions (e.g. the
 * Sent -> Idle flip that follows acknowledgement) until the composable is torn down.
 */
internal fun trackReplySent(repliedThisVisit: Boolean, replyState: ReplyState): Boolean =
    repliedThisVisit || replyState is ReplyState.Sent

/**
 * Where every "contact the developer" mailto in the app is addressed — the report-post
 * and block-user drafts below, and the About screen's child-safety report wired above.
 */
private const val DEVELOPER_EMAIL = "myhobbyislearning@gmail.com"

/**
 * Builds the pre-addressed "report to app developer" mailto URI for [post] in [topic]
 * (issue #409's secondary reporting channel — the same private-mailto mechanism as
 * [com.myhobbyislearning.fibersocial.about.AboutScreen]'s onReportChildSafetyConcern,
 * wired the same way in [FeedScreen] rather than triggering any network call itself).
 *
 * Neither [FeedItem] nor [Post] carries a Ravelry permalink of its own, so [groupPermalink]
 * (resolved from whichever groups the feed already has loaded) is best-effort: when it's
 * known, the body includes a real `www.ravelry.com/discuss/{group}/{topicId}` link
 * (matching the URL shape `EventPageParser` scrapes back out of similar links elsewhere);
 * when it's null, the body still identifies the post by group name, topic title, and post
 * ID/author so the report is still actionable without one.
 */
internal fun reportPostEmailUri(topic: FeedItem, post: Post, groupPermalink: String?): String {
    val subject = "FiberSocial post report: ${topic.title}".encodeURLParameter()
    val link = groupPermalink?.let { "https://www.ravelry.com/discuss/$it/${topic.id}" }
    val body = listOfNotNull(
        "Please describe what's objectionable about this post.",
        "",
        "Group: ${topic.groupName}",
        "Topic: ${topic.title}",
        link?.let { "Topic link: $it" },
        "Post author: ${post.user?.username ?: "unknown"}",
        "Post ID: ${post.id}",
    ).joinToString("\n").encodeURLParameter()
    return "mailto:$DEVELOPER_EMAIL?subject=$subject&body=$body"
}

/**
 * Builds the pre-addressed "notify the developer" mailto URI for blocking [username]
 * (issue #410's developer-notification step — the same drafts-only mechanism as
 * [reportPostEmailUri] and [com.myhobbyislearning.fibersocial.about.AboutScreen]'s
 * child-safety report). Never auto-sent: this only builds the URI, the caller opens it,
 * and the user still has to tap send themself, keeping the About screen's "nothing you do
 * in FiberSocial is sent to the developer" statement true.
 *
 * @param topic The topic the block was initiated from, if any (null when blocked from the
 *   profile screen rather than a post's overflow menu). Mirrors [reportPostEmailUri]'s
 *   best-effort context: identifying details when known, a plain block notice otherwise.
 * @param post The specific post that prompted the block, if any.
 * @param groupPermalink Same best-effort permalink [reportPostEmailUri] resolves, for a
 *   real topic link when [topic] is supplied and the group is known.
 */
internal fun blockUserEmailUri(
    username: String,
    topic: FeedItem? = null,
    post: Post? = null,
    groupPermalink: String? = null,
): String {
    val subject = "FiberSocial user block: $username".encodeURLParameter()
    val link = if (topic != null && groupPermalink != null) {
        "https://www.ravelry.com/discuss/$groupPermalink/${topic.id}"
    } else {
        null
    }
    val body = listOfNotNull(
        "Please describe why you blocked this user, if you'd like to.",
        "",
        "Blocked user: @$username",
        topic?.let { "Topic: ${it.title}" },
        link?.let { "Topic link: $it" },
        post?.let { "Post ID: ${it.id}" },
    ).joinToString("\n").encodeURLParameter()
    return "mailto:$DEVELOPER_EMAIL?subject=$subject&body=$body"
}

/**
 * A small filled dot marking unread activity — the drawer's unread indicator, shown via
 * [IconWithUnreadDot] on a "Posts" / group row whose posts have unread replies.
 */
@Composable
internal fun UnreadDot(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(9.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = "Unread posts" },
    )
}

/**
 * Purely client-side block filter (issue #410) over the Messages conversation list: a
 * thread whose [MessageThread.counterpart] is blocked is dropped entirely, so no message
 * from (or to) that person shows in the mailbox. A thread with no resolvable counterpart
 * (see `MessageThreads.kt`) is never filtered — there's no username to have blocked.
 */
internal fun filterBlockedThreads(threads: List<MessageThread>, blockedUsernames: Set<String>): List<MessageThread> =
    threads.filterNot { blockedUsernames.containsUsername(it.counterpart?.username) }

/**
 * Whether a restored [destination] should flip the Messages flag on at launch (issue
 * #381) — the decision behind FeedScreen's one-shot restore effect, factored out so the
 * guards are testable:
 *
 * - Only [LastDestination.Messages] restores here; the group / My Posts legs belong to
 *   `FeedViewModel.load()`, and anything else (including `null` from missing or corrupt
 *   data) leaves the feed's own default in place.
 * - A pending [deepLink] wins outright: a notification tapped on a cold start must land
 *   where it points, not where the user happened to be last.
 * - Messages is compile-time gated out of release builds, and a gated build has no
 *   drawer row to navigate back out with.
 */
internal fun shouldRestoreMessages(
    destination: LastDestination?,
    deepLink: DeepLink?,
    messagesEnabled: Boolean,
): Boolean = destination == LastDestination.Messages && deepLink == null && messagesEnabled

/**
 * Sends system back to the default destination (the first group in the drawer order)
 * instead of letting it exit the app (issue #537). Pass `enabled = false` on the default
 * destination itself, so Back exits there as before.
 *
 * Compose this BEFORE [CloseDrawerOnBack]: the last-composed enabled handler takes Back,
 * so an open drawer closes first.
 */
@Composable
internal fun BackToDefaultDestination(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

/**
 * Whether system Back goes to the default destination (issue #537). It does when a default
 * group exists, the drawer is closed and not animating, and the screen shows Messages,
 * Posts or a group other than the default one. On the default group it is `false`, so Back
 * exits the app as before.
 */
internal fun backGoesToDefault(
    defaultGroupId: Long?,
    selectedGroupId: Long?,
    showingMessages: Boolean,
    showingMyPosts: Boolean,
    drawerIdle: Boolean,
): Boolean = defaultGroupId != null && drawerIdle &&
    (showingMessages || showingMyPosts || selectedGroupId != defaultGroupId)
