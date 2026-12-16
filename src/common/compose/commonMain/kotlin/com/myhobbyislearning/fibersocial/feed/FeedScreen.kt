@file:OptIn(ExperimentalComposeUiApi::class)

package com.myhobbyislearning.fibersocial.feed

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.myhobbyislearning.fibersocial.app.ForegroundActivations
import com.myhobbyislearning.fibersocial.auth.ravelryAccountDeletionUrl
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugPanel
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.feed.routes.AboutRoute
import com.myhobbyislearning.fibersocial.feed.routes.BlockedUsersRoute
import com.myhobbyislearning.fibersocial.feed.routes.DeleteAccountRoute
import com.myhobbyislearning.fibersocial.feed.routes.EventRoute
import com.myhobbyislearning.fibersocial.feed.routes.EventsRoute
import com.myhobbyislearning.fibersocial.feed.routes.FeedHome
import com.myhobbyislearning.fibersocial.feed.routes.FeedbackRoute
import com.myhobbyislearning.fibersocial.feed.routes.GroupPreviewRoute
import com.myhobbyislearning.fibersocial.feed.routes.GroupSearchRoute
import com.myhobbyislearning.fibersocial.feed.routes.MessageComposerRoute
import com.myhobbyislearning.fibersocial.feed.routes.MessageThreadRoute
import com.myhobbyislearning.fibersocial.feed.routes.NewEventRoute
import com.myhobbyislearning.fibersocial.feed.routes.NewTopicRoute
import com.myhobbyislearning.fibersocial.feed.routes.ProfileRoute
import com.myhobbyislearning.fibersocial.feed.routes.ProjectRoute
import com.myhobbyislearning.fibersocial.feed.routes.SettingsRoute
import com.myhobbyislearning.fibersocial.feed.routes.TopicRoute
import com.myhobbyislearning.fibersocial.auth.ravelryAccountDeletionUrl
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.messages.MessageThread
import com.myhobbyislearning.fibersocial.messages.MessagesScreen
import com.myhobbyislearning.fibersocial.messages.NewMessageScreen
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.SubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.settings.ThemeMode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // THE conversation-detail nav flag (issue #371). Non-null means a thread is open, and
    // it is the ViewModel's own state rather than a screen-level `mutableStateOf` like the
    // other destinations here: the thread's content, its mark-read pass and the list row's
    // dot are one piece of state, so a second flag beside it could only ever disagree with
    // it. The cost is that a process death closes the thread and lands the user back on the
    // list — the mailbox they can see the conversation in, with its read state applied.
    val openMessageThread by viewModel.messages.openThread.collectAsState()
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

    // Opens a topic from the feed or a group preview. Reset on open as well as on back, so
    // this topic's reply composer starts from a clean attachment flow no matter how the
    // previous one was left. The shared project picker is dismissed too — it outlives a
    // config change in the ViewModel and would otherwise reappear over this topic's composer.
    fun openTopic(topic: FeedItem) {
        viewModel.replyImage.reset()
        viewModel.projectPicker.dismiss()
        viewModel.topicDetail.load(topic.id)
        selectedTopic = topic
    }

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

    // THE DESTINATION ORDER. Each early return below is one destination and the order is the
    // z-order: a destination listed earlier shows over every later one, and backing out of it
    // returns to whichever is still open underneath. Each route collects only the flows it
    // reads, so what recomposes follows what is on screen. Do not reorder these without
    // working out which flag must win over which (see clearNavigationForDeepLink).

    // Rendered before every other screen: a project link can be tapped from a topic,
    // an event description, or the feedback preview, and the page must show over
    // whichever of them is open — backing out returns there untouched.
    val projectPageState by viewModel.projectPage.state.collectAsState()
    if (projectPageState !is ProjectPageState.Hidden) {
        ProjectRoute(viewModel, projectPageState, loaded?.user?.username, blockedUsersStore)
        return
    }

    // Rendered before everything else: a username can be tapped from a topic, a feed card,
    // or an event's attendee list, and the profile must show over whichever is open —
    // backing out returns there untouched.
    val userProfileState by viewModel.userProfile.state.collectAsState()
    if (userProfileState !is UserProfileState.Hidden) {
        ProfileRoute(
            viewModel = viewModel,
            state = userProfileState,
            currentUsername = user?.username,
            blockedUsersStore = blockedUsersStore,
            blockScope = blockScope,
            onSendMessage = { recipient ->
                lockedMessageRecipient = recipient
                composingMessage = true
            },
        )
        return
    }

    // Rendered before settings so "Send feedback" (opened from Settings) shows over it;
    // backing out returns to the still-open settings screen.
    if (sendingFeedback) {
        FeedbackRoute(viewModel, deviceInfo, onClose = { sendingFeedback = false })
        return
    }

    // Rendered before settings, same layering trick as About below: the deletion page
    // (issue #478) shows over Settings, which is still open behind it.
    val deletionPageUrl = webPageUrl
    if (deletionPageUrl != null) {
        DeleteAccountRoute(
            viewModel = viewModel,
            url = deletionPageUrl,
            username = webPageUsername,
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
        AboutRoute(onBack = { showAbout = false })
        return
    }

    // Rendered before settings, same shape as showAbout above (issue #410).
    if (showBlockedUsers) {
        BlockedUsersRoute(blockedUsersStore, blockScope, onBack = { showBlockedUsers = false })
        return
    }

    if (showSettings) {
        SettingsRoute(
            user = user,
            notificationSettings = notificationSettings,
            onUpdateSettings = { transform -> updateSettings(transform) },
            themeMode = themeMode,
            onThemeModeSelected = onThemeModeSelected,
            onPollCadenceChanged = onPollCadenceChanged,
            onRunEventSync = onRunEventSync,
            onLogout = onLogout,
            onBack = { showSettings = false },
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
        MessageComposerRoute(
            viewModel = viewModel,
            openMessageThread = openMessageThread,
            replyingToRootId = replyingToRootId,
            lockedRecipient = lockedMessageRecipient,
            onLeave = {
                composingMessage = false
                lockedMessageRecipient = null
                replyingToRootId = null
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
        MessageThreadRoute(viewModel, threadState, onReply = { rootId -> replyingToRootId = rootId })
        return
    }

    // Captured once: lambdas run later, when another handler may already have nulled the
    // flag in the same frame.
    val openTopicItem = selectedTopic
    if (openTopicItem != null) {
        TopicRoute(
            viewModel = viewModel,
            topic = openTopicItem,
            groups = groups,
            currentUsername = user?.username,
            mutedTopicsStore = mutedTopicsStore,
            blockedUsersStore = blockedUsersStore,
            muteScope = muteScope,
            blockScope = blockScope,
            onClose = { selectedTopic = null },
        )
        return
    }

    // The group browser and the preview of a not-yet-joined group (issue #232). Rendered
    // AFTER the topic-detail block on purpose: a topic opened from a previewed group has
    // to layer over it, exactly as one opened from the feed does. The preview sits ahead
    // of the browser because it is opened from a search result.
    val groupPreviewState by viewModel.groupPreview.state.collectAsState()
    if (groupPreviewState !is GroupPreviewState.Hidden) {
        GroupPreviewRoute(viewModel, groupPreviewState, onOpenTopic = { openTopic(it) })
        return
    }

    if (showGroupSearch) {
        GroupSearchRoute(viewModel, onBack = { showGroupSearch = false })
        return
    }

    if (composingTopic) {
        NewTopicRoute(
            viewModel = viewModel,
            groups = groups,
            initialGroup = loaded?.selectedGroup,
            user = loaded?.user,
            onClose = { composingTopic = false },
            onCreated = { item -> selectedTopic = item },
        )
        return
    }

    val eventPermalink = selectedEventPermalink
    if (eventPermalink != null) {
        EventRoute(viewModel, eventPermalink, onBack = { selectedEventPermalink = null })
        return
    }

    val newEventGroup = composingEventGroup
    if (newEventGroup != null) {
        NewEventRoute(
            viewModel = viewModel,
            group = newEventGroup,
            groups = groups,
            onClose = { composingEventGroup = null },
            onCreated = { permalink -> selectedEventPermalink = permalink },
        )
        return
    }

    val eventsListGroup = eventsGroup
    if (eventsListGroup != null) {
        EventsRoute(
            viewModel = viewModel,
            group = eventsListGroup,
            groups = groups,
            onBack = { eventsGroup = null },
            onEventClick = { permalink -> selectedEventPermalink = permalink },
            onAddEvent = { group -> composingEventGroup = group },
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

    FeedHome(
        viewModel = viewModel,
        state = state,
        loaded = loaded,
        showingMessages = showingMessages,
        onShowingMessagesChange = { showingMessages = it },
        showingMyPosts = showingMyPosts,
        feedListState = feedListState,
        messagesListState = messagesListState,
        showUnreadOnly = showUnreadOnly,
        onToggleUnreadOnly = { showUnreadOnly = !showUnreadOnly },
        pinnedCollapsed = pinnedCollapsed,
        onTogglePinnedCollapsed = { pinnedCollapsed = !pinnedCollapsed },
        notificationSettings = notificationSettings,
        blockedUsersStore = blockedUsersStore,
        subscribedGroupsStore = subscribedGroupsStore,
        lastDestinationStore = lastDestinationStore,
        subscribeScope = subscribeScope,
        onOpenTopic = { openTopic(it) },
        onOpenGroupSearch = { showGroupSearch = true },
        onOpenGroupEvents = { group -> eventsGroup = group },
        onOpenSettings = { showSettings = true },
        onSendFeedback = {
            // Reset on open as well as on close (the ImageAttachmentViewModel
            // contract, same as onNewTopicClick): the composer can unmount
            // without any close callback firing — e.g. session expiry swapping
            // FeedScreen for login mid-upload — and the platform models outlive
            // logout, so a stale Error/Ready would greet the next feedback draft.
            viewModel.feedbackImage.reset()
            sendingFeedback = true
        },
        onNewMessage = {
            viewModel.messages.resetCompose()
            composingMessage = true
        },
        onNewTopic = {
            viewModel.newTopic.reset()
            viewModel.newTopicImage.reset()
            // Also dismiss the shared project picker: it survives config
            // changes in the ViewModel, so a picker left open in a prior
            // composer would otherwise reappear over this fresh one.
            viewModel.projectPicker.dismiss()
            composingTopic = true
        },
    )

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
