package com.myhobbyislearning.fibersocial.feed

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.myhobbyislearning.fibersocial.app.ForegroundActivations
import com.myhobbyislearning.fibersocial.auth.ravelryAccountDeletionUrl
import com.myhobbyislearning.fibersocial.chat.ChatState
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugPanel
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.events.EventDetailState
import com.myhobbyislearning.fibersocial.events.NewEventState
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.routes.AboutRoute
import com.myhobbyislearning.fibersocial.feed.routes.BlockedUsersRoute
import com.myhobbyislearning.fibersocial.feed.routes.ChatRoute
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
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.messages.MessageListView
import com.myhobbyislearning.fibersocial.messages.MessageThread
import com.myhobbyislearning.fibersocial.messages.MessagesScreen
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.NewMessageScreen
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.MutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.SubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.SettingsViewModel
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.settings.ThemeMode
import com.myhobbyislearning.fibersocial.ui.AppBackHandler
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: FeedScreenModel,
    onLogout: () -> Unit,
    // Settings' "Sign out and erase settings": signs out and deletes this account's settings.
    onSignOutAndErase: () -> Unit = {},
    // False while no account is selected: the erase would delete nothing.
    signOutAndEraseEnabled: Boolean = true,
    // Where a tapped notification wants to land (issue #351). Consume-once: the host
    // nulls its flow when onDeepLinkConsumed fires, so a recomposition can't replay it.
    deepLink: DeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    themeMode: ThemeMode? = null,
    onThemeModeSelected: (ThemeMode) -> Unit = {},
    // Platform seams, injected by the host (`AppHost` through `App`):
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
    // Join on the chat screen asks for the notification permission through this (chat-7d). The
    // default allows, for previews and tests that do not care.
    ensureNotificationPermission: suspend () -> Boolean = { true },
    debugPanelEnabled: Boolean = false,
    onRunNotificationSync: () -> Unit = {},
    deviceInfo: String = "",
    appVersion: String = "",
    // Flag for Messages (on in every build). A parameter so a test can run the
    // screen with Messages off; production always uses the flag value.
    messagesEnabled: Boolean = FeatureFlags.messagesEnabled,
    // Flag for Join and Leave on the chat screen and the chat button's mark (chat-7d). A
    // parameter so a test can run the screen with it either way.
    chatJoinEnabled: Boolean = FeatureFlags.chatJoinEnabled,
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
        if (feedEverLoaded.value) viewModel.feed.refreshDrawerUnreadOnce(foregroundTick)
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
    // Read through rememberUpdatedState: the message-link park effect reads it long after composition.
    val currentSelectedGroupId = rememberUpdatedState(selectedGroupId)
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
    // The group feed's Show choice (issue #210, saved per account by #779): all, unread or started
    // by me, read from Ravelry. It lives in the view model, which saves it. Unlike feedListState
    // above, it is intentionally NOT scoped per group: it is a standing preference the user sets
    // once and expects to carry across group switches.
    val savedShowChoice by viewModel.feed.showChoice.collectAsState()
    // The group feed's Sort choice (#779), saved per account like the Show choice. Together they
    // pick the view: the default stays on the JSON list, any other reads Ravelry's browse page.
    val feedSort by viewModel.feed.feedSortChoice.collectAsState()
    // My Posts' own sort, Show and Group choices (#779), saved per account, apart from the feed's.
    val myPostsSort by viewModel.feed.myPostsSortChoice.collectAsState()
    val myPostsShow by viewModel.feed.myPostsShowChoice.collectAsState()
    val myPostsGroup by viewModel.feed.myPostsGroupChoice.collectAsState()
    // Collapsed state of the pinned-topics section. Hoisted here (not owned by FeedList)
    // for the same reason as feedListState: FeedList is removed from composition while a
    // topic is open, so state owned by it would reset on return. Like the unread filter it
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
    // the stack screens: those are pushed sub-screens with their own back arrow.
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
        if (shouldRestoreMessages(destination, deepLinkNow, messagesEnabled)) {
            showingMessages = true
        }
    }
    // THE pushed-screen back stack (#535): every destination that used to be its own
    // flag (topic, settings, about, composers, events, ...) is one entry here, saved across
    // recreation. Empty means the home shows. The profile, project page, group preview and
    // open message thread stay owned by their view models (they outlive a recreation on
    // their own) and are layered against this stack by Screen.layer. The Messages tab flag
    // above is a drawer destination of the home, not a pushed screen, so it stays a flag.
    val stack = rememberScreenStack()
    // Process death restores the stack but not the view models: a restored Topic,
    // EventDetail, NewEvent or Chat meets a fresh model in Loading with no load behind it, and
    // a restored ReplyMessage meets a closed thread. The stack is read once, at first
    // composition: a normal open starts empty, so it never loads here (the click handler
    // loads), and a rotation finds its models already loaded, so the guards skip it.
    val restoredScreens = remember { stack.entries }
    LaunchedEffect(Unit) {
        restoredScreens.filterIsInstance<Screen.Topic>().lastOrNull()?.let {
            if (viewModel.topicDetail.state.value is TopicDetailState.Loading) viewModel.topicDetail.load(it.item.id)
        }
        restoredScreens.filterIsInstance<Screen.EventDetail>().lastOrNull()?.let {
            if (viewModel.eventDetail.state.value is EventDetailState.Loading) viewModel.eventDetail.load(it.permalink)
        }
        restoredScreens.filterIsInstance<Screen.NewEvent>().lastOrNull()?.let {
            if (viewModel.newEvent.state.value is NewEventState.Loading) viewModel.newEvent.loadForm(it.group.id)
        }
        restoredScreens.filterIsInstance<Screen.Chat>().lastOrNull()?.let {
            if (viewModel.chat.state.value is ChatState.Loading) viewModel.chat.load(it.chatId)
        }
        // The thread the reply belongs to is gone and cannot be shown again from the root
        // id alone, so the reply screen is dropped and the user lands on the Messages list.
        if (viewModel.messages.openThread.value == null) {
            stack.removeAll { it is Screen.ReplyMessage }
        }
    }
    // Declared here (not at the feed chrome below) so the Settings block above can open it (#207).
    // Settings is the only way to open it, and the panel is a modal sheet. Back cannot remove
    // Settings while the sheet shows. A deep link can: clearNavigationForDeepLink empties the
    // stack and resets this flag itself, so the sheet cannot stay open over a new destination.
    var showDebugPanel by remember { mutableStateOf(false) }
    // The persistence view models run their writes in the app-lifetime scope of the view
    // models, not in a composition scope: the Settings, topic and profile blocks are early
    // returns, so Back drops them from composition at once, and a composition scope would
    // cancel an in-flight write (#343, #360, #410). The writes are also NonCancellable.
    val settingsViewModel = remember(viewModel, notificationSettingsStore, subscribedGroupsStore, lastDestinationStore) {
        SettingsViewModel(
            viewModel.persistenceScope,
            notificationSettingsStore,
            subscribedGroupsStore,
            lastDestinationStore,
        )
    }
    val moderationViewModel = remember(viewModel, blockedUsersStore, mutedTopicsStore) {
        ModerationViewModel(viewModel.persistenceScope, blockedUsersStore, mutedTopicsStore)
    }
    // The whole NotificationSettings object is held (not just the cadence) so a per-kind
    // toggle change (issue #335) saves a mutated copy and never clobbers the cadence or the
    // other toggles — they all live in one serialized object.
    //
    // Held at screen lifetime rather than inside the Settings block because a
    // block-scoped one-shot load re-read disk on *every* entry: toggle, Back, reopen faster
    // than the save lands, and the fresh load returned the pre-write value and rendered the
    // toggle back where it started. The app is the only writer of this store — the event
    // sync only load()s it — so once loaded the in-memory value is authoritative.
    val notificationSettings by settingsViewModel.settings.collectAsState()
    // Loaded once on first composition, not lazily on the first Settings open as it was
    // before #510: the feed's own subscribe control is gated on groupPostsEnabled, so
    // the value is needed by users who never open Settings at all. Still one local disk
    // read for the whole session — load() is a no-op once the value is there, so this
    // re-runs on each Settings open without clobbering an in-flight optimistic edit. A
    // cancelled read leaves it null and the next open retries.
    LaunchedEffect(Screen.Settings in stack) { settingsViewModel.load() }
    // The message composer (issue #374) has two entries with different ways back: Screen.NewMessage
    // (the Messages FAB) lands on the list, or on the still-open profile when a profile with
    // a locked recipient opened it (issues #373 and #393), and Screen.ReplyMessage (from an open thread) lands on the still-open thread. Two
    // screens, not one with a nullable, so "new message" and "reply to thread 0" never mix.
    // The delete-account page (issues #478, #481) carries the username it was OPENED for
    // in Screen.DeleteAccount: the feed's copy of the signed-in user is null for a moment
    // while the feed reloads (after a process death or a new session, issue #406), and the
    // allowlist must not follow that.

    // Deep-link ids parked until the feed data needed to act on them arrives; see the
    // two resolver effects below for why each resolution has to be deferred.
    var pendingDeepLinkTopicId by remember { mutableStateOf<TopicId?>(null) }
    var pendingDeepLinkMessage by remember { mutableStateOf<ParkedMessageLink?>(null) }
    var pendingDeepLinkEventGroup by remember { mutableStateOf<Pair<String, GroupId>?>(null) }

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
        stack.clear()
        showDebugPanel = false
        showingMessages = false
        closeOverlaysForDeepLink(viewModel.groupPreview, viewModel.messages, viewModel.projectPage)
        // The parks count as navigation state too: without this, a Topic link parked
        // while My Posts was still loading would resolve *after* a second tap sent the
        // user to an event, and the topic early return (which sits above the event one)
        // would cover the event they actually asked for.
        pendingDeepLinkTopicId = null
        pendingDeepLinkEventGroup = null
        pendingDeepLinkMessage = null
        // This path closes the composers without going through their onBack
        // handlers, so their attachment flows must be reset here too.
        viewModel.replyImage.reset()
        viewModel.newTopicImage.reset()
        viewModel.feedbackImage.reset()
        viewModel.newEvent.reset()
        viewModel.projectPicker.dismiss()
        viewModel.userProfile.dismiss()
        // The topic is left without Back or Discard, so its typed reply goes too.
        viewModel.topicDetail.clearReplyDrafts()
    }

    // Deleting the opening post deletes the whole topic on Ravelry (issue #247): close
    // the now-gone thread view immediately instead of leaving it open, and refresh the
    // feed so the stale card disappears without waiting for a manual pull-to-refresh.
    LaunchedEffect(Unit) {
        viewModel.topicDetail.topicDeleted.collect {
            viewModel.replyImage.reset()
            viewModel.projectPicker.dismiss()
            viewModel.topicDetail.clearReplyDrafts()
            stack.removeAll { it is Screen.Topic }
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
    // Also hand it over without loading, so a send from a profile knows who is signed in.
    LaunchedEffect(user?.username) { user?.username?.let { viewModel.messages.setUsername(it) } }
    LaunchedEffect(showingMessages, user?.username) {
        val username = user?.username ?: return@LaunchedEffect
        if (messagesEnabled && showingMessages) viewModel.messages.load(username)
    }
    // Phase 2 of a Message deep link: open the conversation after a fresh load.
    // The link starts its own load here. A cached list from an earlier visit may lack the
    // new message, and a list that is already showing does not reload by itself.
    // The effect then waits on the view model's own state flow for the first value that is
    // not Loading. `load` sets Loading before it returns, so that value comes from this
    // fetch. The wait does not depend on effect order or on when Compose collects the state.
    // The message id is the exact key. A best-effort root may no longer be a root.
    // The root id is the fallback. Only page 1 is searched.
    // A thread that is not found, or a failed load, leaves the list showing. A later Retry
    // does not open the thread, because the effect has already cleared the parked link.
    // The thread opens only if the user has not navigated since the tap (owner decision,
    // 2026-12-21). The screen stack and the group preview are recorded when the link is
    // parked, so navigation before the signed-in user is known (a cold start) counts too.
    // A change to the stack (a drawer screen, Settings, a topic), to the group preview, or
    // to the selected group after the fetch starts drops the parked link. So does being off
    // Messages when the fetch lands. Leaving Messages and coming back before the fetch lands
    // keeps the park, and the thread opens. So a late thread never opens over or under
    // another screen. If the user stays on Messages, the thread opens when the fetch lands.
    // A newer deep link always starts a new park, even an identical one: each park is its
    // own object, so it restarts this effect.
    LaunchedEffect(pendingDeepLinkMessage, user?.username) {
        val parked = pendingDeepLinkMessage ?: return@LaunchedEffect
        val rootId = parked.rootId
        val messageId = parked.messageId
        // The router already drops a Message link when Messages is off. This is the second
        // gate, so a parked link can never reach the network in a release build.
        if (!messagesEnabled) {
            pendingDeepLinkMessage = null
            return@LaunchedEffect
        }
        val username = user?.username ?: return@LaunchedEffect
        // A new message is in the inbox, and the lookup below searches the listed view. The
        // list may still show Saved from an earlier visit (the view outlives leaving Messages).
        viewModel.messages.showView(MessageListView.INBOX)
        viewModel.messages.load(username)
        // Watch for navigation while the fetch runs. The stack and preview are compared with
        // the park-time record. The selected group is null on a cold start until the restored
        // group loads, so its baseline is the value when the fetch starts.
        val startGroup = currentSelectedGroupId.value
        var navigated = false
        val watcher = launch {
            combine(
                snapshotFlow { stack.entries },
                viewModel.groupPreview.state.map { it !is GroupPreviewState.Hidden },
                snapshotFlow { currentSelectedGroupId.value },
            ) { entries, previewOpen, group ->
                entries != parked.stackEntries || previewOpen != parked.previewOpen || group != startGroup
            }.first { it }
            navigated = true
        }
        val state = viewModel.messages.state.first { it !is MessagesState.Loading }
        watcher.cancel()
        pendingDeepLinkMessage = null
        if (!navigated && state is MessagesState.Loaded && showingMessages) {
            val thread = state.threads.firstOrNull { t -> t.messages.any { it.id == messageId } }
                ?: state.threads.firstOrNull { it.rootId == rootId }
            if (thread != null) {
                viewModel.messages.openThread(thread.rootId) { viewModel.feed.refreshMessagesUnreadAfterReading() }
            }
        }
    }
    // The My Posts items available right now — Loaded, or a Refreshing snapshot of them.
    // This is the lookup table a Topic deep link resolves its id against.
    val myPostsItems = if (loaded?.myPosts == true) loaded.items else emptyList()

    // A tapped notification lands here and is routed to one of five destinations. The two
    // feed-backed ones must wait for the feed to load — selectMyPosts() no-ops
    // before FeedState.Loaded, and a cold start from a notification arrives mid-load — so
    // the effect keys on the loaded flag too and consumes the link only once it has acted.
    LaunchedEffect(deepLink, feedIsLoaded) {
        val link = deepLink ?: return@LaunchedEffect
        val plan = routeDeepLink(
            link = link,
            feed = DeepLinkFeedSnapshot(
                isLoaded = feedIsLoaded,
                myPostsShowing = loaded?.myPosts == true,
                selectedGroupId = loaded?.selectedGroup?.id,
                groupIds = groups.mapTo(mutableSetOf()) { it.id },
            ),
            messagesEnabled = messagesEnabled,
        )
        // Not consumed means wait: the effect re-runs when the feed loads.
        if (!plan.consume) return@LaunchedEffect
        if (plan.clearNavigation) clearNavigationForDeepLink()
        when (val action = plan.feedAction) {
            DeepLinkFeedAction.None -> Unit
            DeepLinkFeedAction.SelectMyPosts -> viewModel.feed.selectMyPosts()
            // selectMyPosts() and selectGroup() no-op when already active, so a second
            // tap on the same notification refreshes instead.
            DeepLinkFeedAction.RefreshMyPosts, DeepLinkFeedAction.RefreshGroup -> viewModel.feed.refresh()
            is DeepLinkFeedAction.SelectGroup ->
                groups.firstOrNull { it.id == action.groupId }?.let { viewModel.feed.selectGroup(it) }
        }
        // A reply notification means content moved under the drawer's unread dots too.
        if (plan.refreshDrawerUnread) viewModel.feed.refreshDrawerUnread()
        if (plan.groupNotJoined) {
            // Left the group since the notification was posted; there is no row to land
            // on, so the tap just opens the app where it already was.
            AppLog.d("group or chat deep link -> the group is no longer joined")
        }
        plan.openChat?.let { (chatId, groupId) ->
            // The router sets openChat only for a group in this same list, so the lookup
            // cannot miss here; a group the user has left never reaches this point
            // (groupNotJoined, tested in DeepLinkRouterTest).
            groups.firstOrNull { it.id == groupId }?.let { group ->
                // Same as onOpenGroupChat: a fresh Loading state for the room.
                viewModel.chat.load(chatId)
                stack.push(Screen.Chat(group, chatId))
            }
        }
        plan.parkTopicId?.let { pendingDeepLinkTopicId = it }
        plan.openEventPermalink?.let { permalink ->
            viewModel.eventDetail.load(permalink)
            // The events list underneath is what makes back land there (issue #351).
            plan.eventsGroupId?.let { id ->
                groups.firstOrNull { it.id == id }?.let { stack.push(Screen.Events(it)) }
            }
            stack.push(Screen.EventDetail(permalink))
            pendingDeepLinkEventGroup = plan.parkEventGroup
        }
        if (plan.showMessages) {
            showingMessages = true
            // The screen state is recorded here, at the tap, after the link's own clearing.
            // The park effect may start much later (a cold start waits for the signed-in
            // user), and navigation in between must still count.
            pendingDeepLinkMessage = plan.openMessage?.let { (rootId, messageId) ->
                ParkedMessageLink(
                    rootId, messageId, stack.entries,
                    viewModel.groupPreview.state.value !is GroupPreviewState.Hidden,
                )
            }
        }
        onDeepLinkConsumed()
    }

    // Phase 2 of a Topic deep link. `Screen.Topic` is a whole FeedItem (author, post
    // count, unread counts, first-unread anchor…) and the notification carries only an
    // id, so the item is looked up in the My Posts page the branch above switched to
    // rather than synthesized — a synthetic item would show bogus unread state and no
    // first-unread anchor to jump to.
    // Keyed on the whole loaded snapshot, not just its items: a My Posts feed that loads
    // empty leaves the item list unchanged, and this effect still has to run so it can
    // release the parked id instead of waiting on a page that will never arrive.
    LaunchedEffect(pendingDeepLinkTopicId, loaded) {
        val topicId = pendingDeepLinkTopicId ?: return@LaunchedEffect
        // Releasing the park invalidates this effect's own key, so everything below must
        // stay non-suspending — a suspension point here would be cancelled mid-flight and
        // the navigation would silently not happen.
        //
        // Wait: no content yet. A Refreshing snapshot is fine, and preferable: its unread
        // state is the pre-notification one, where "jump to first unread" should land.
        // Drop: the user left My Posts while it loaded; a link left parked would fire
        // minutes later and yank them into a topic out of nowhere.
        val step = resolveParkedTopic(
            topicId = topicId,
            hasSnapshot = loaded != null,
            myPostsShowing = loaded?.myPosts == true,
            feedIsLoaded = feedIsLoaded,
            topicIds = myPostsItems.map { it.id },
        )
        if (step == ParkedTopicStep.Wait) return@LaunchedEffect
        pendingDeepLinkTopicId = null
        if (step == ParkedTopicStep.Drop) return@LaunchedEffect
        val topic = myPostsItems.firstOrNull { it.id == topicId }
        if (step == ParkedTopicStep.NotFound || topic == null) {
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
        // Under any screen the user opened while the link waited, as before: Settings stays
        // on top and the topic shows after Back.
        stack.pushBelowHigher(Screen.Topic(topic))
    }

    // Phase 2 of an Event deep link whose group wasn't loaded when the tap arrived.
    // The events list goes in under the event detail, so filling it in late is
    // invisible — it only decides where back lands.
    LaunchedEffect(pendingDeepLinkEventGroup, groups) {
        val (permalink, groupId) = pendingDeepLinkEventGroup ?: return@LaunchedEffect
        val step = resolveParkedEventGroup(
            permalink = permalink,
            groupsLoaded = groups.isNotEmpty(),
            openEventPermalink = stack.entries.filterIsInstance<Screen.EventDetail>().lastOrNull()?.permalink,
        )
        if (step == ParkedEventGroupStep.Wait) return@LaunchedEffect
        // Same non-suspending caveat as the topic resolver above.
        pendingDeepLinkEventGroup = null
        // Drop: the user already backed out of the event, so an events list pushed under
        // them now would yank them into a screen they never asked for. A group that isn't
        // found (they left it) stays null, so back goes to the feed.
        if (step == ParkedEventGroupStep.Drop) return@LaunchedEffect
        val group = groups.firstOrNull { it.id == groupId } ?: return@LaunchedEffect
        stack.insertBelow(Screen.EventDetail(permalink), Screen.Events(group))
    }

    // Scrape events in the background as soon as the groups are known so the drawer's
    // per-group calendar badges are populated by the time it opens. Keyed on group
    // membership, NOT the list instance: drag-reordering the drawer (issue #97) replaces
    // the list with the same groups in a new order, and re-scraping on that briefly
    // knocks eventsState out of Loaded — visibly blinking every calendar badge off.
    val memberGroupIds = groups.map { it.id }.toSet()
    LaunchedEffect(memberGroupIds) {
        if (groups.isNotEmpty()) viewModel.events.loadOnce(groups)
    }

    // Opens a topic from the feed or a group preview. Reset on open as well as on back, so
    // this topic's reply composer starts from a clean attachment flow no matter how the
    // previous one was left. The shared project picker is dismissed too — it outlives a
    // config change in the ViewModel and would otherwise reappear over this topic's composer.
    fun openTopic(topic: FeedItem) {
        viewModel.replyImage.reset()
        viewModel.projectPicker.dismiss()
        viewModel.topicDetail.load(topic.id)
        stack.push(Screen.Topic(topic))
    }

    // THE DESTINATION ORDER. Each early return below is one destination and the order is the
    // z-order: a destination listed earlier shows over every later one, and backing out of it
    // returns to whichever is still open underneath. Each route collects only the flows it
    // reads, so what recomposes follows what is on screen. Do not reorder these without
    // working out which flag must win over which (see clearNavigationForDeepLink).

    // State of the group screen opened from a profile (issue #538). It is declared here,
    // above the project-page early return: a slot that composition skips through an early
    // return is forgotten, so a project page opened from a topic in the group would reset it.
    val userProfileState by viewModel.userProfile.state.collectAsState()
    val groupPreviewState by viewModel.groupPreview.state.collectAsState()
    val previewOpen = groupPreviewState !is GroupPreviewState.Hidden
    // The group screen shows over the profile it was opened from, over every screen below
    // it. It is a view-model overlay, so these two values say which profile open it belongs
    // to and which topics were opened from it (those sit above the stack depth at the tap).
    // Every profile open bumps [UserProfileViewModel.openCount], so another profile, or the
    // same profile opened again from a topic in the group, is a different open: that
    // profile shows. The count is read as state, so no timing of Loading is needed.
    val profileOpenCount by viewModel.userProfile.openCount.collectAsState()
    // groupOverProfileOpen is saved across process death, but the open count it is compared
    // to is not: [GroupPreviewViewModel] state is not restored, so the preview is Hidden after
    // a restart and the saved value is cleared by the effect below before it can match.
    var groupOverProfileOpen by rememberSaveable { mutableIntStateOf(NO_PROFILE_OPEN) }
    var groupOverProfileDepth by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(previewOpen) { if (!previewOpen) groupOverProfileOpen = NO_PROFILE_OPEN }
    val groupOverProfileActive = previewOpen &&
        userProfileState !is UserProfileState.Hidden &&
        groupOverProfileOpen == profileOpenCount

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
    //
    // The message composer opened from the profile ("Send message") is the one screen that
    // shows over it: the profile stays open underneath, so Back from the composer (or a
    // sent message) returns to the profile (issue #393).
    // ReplyMessage is defensive: no UI opens a profile from the reply composer today.
    val composerOverProfile = stack.top.let { it is Screen.NewMessage || it is Screen.ReplyMessage }
    if (groupOverProfileActive) {
        val groupTopic = stack.top as? Screen.Topic
        if (groupTopic != null && stack.entries.size > groupOverProfileDepth) {
            TopicRoute(
                viewModel = viewModel,
                topic = groupTopic.item,
                groups = groups,
                currentUsername = user?.username,
                blockedUsersStore = blockedUsersStore,
                moderation = moderationViewModel,
                onClose = { stack.remove(groupTopic) },
            )
        } else {
            GroupPreviewRoute(
                viewModel,
                groupPreviewState,
                isMember = { group -> groups.any { it.id == group.id } },
                onOpenTopic = { openTopic(it) },
            )
        }
        return
    }
    if (userProfileState !is UserProfileState.Hidden && !composerOverProfile) {
        ProfileRoute(
            viewModel = viewModel,
            state = userProfileState,
            currentUsername = user?.username,
            blockedUsersStore = blockedUsersStore,
            moderation = moderationViewModel,
            onSendMessage = { recipient ->
                stack.push(Screen.NewMessage(recipient))
            },
            // Opens the group on its own screen over the profile. The feed keeps its group
            // and the saved last destination is not written (issue #538).
            onOpenGroup = { group ->
                groupOverProfileDepth = stack.entries.size
                groupOverProfileOpen = profileOpenCount
                viewModel.groupPreview.open(group)
            },
        )
        return
    }

    // What shows over the home: the highest layer among the stack's top screen and the two
    // view-model overlays that sit between its screens (see Screen.layer). Backing out of
    // the one on top returns to whichever is still open underneath.
    val threadState = openMessageThread
    val topScreen = stack.top
    val stackLayer = topScreen?.layer ?: -1
    val threadLayer = if (threadState != null) Screen.LAYER_THREAD else -1
    val previewLayer = if (previewOpen) Screen.LAYER_PREVIEW else -1
    if (topScreen != null && stackLayer > Screen.LAYER_THREAD) {
        when (topScreen) {
            // Layered over Settings: "Send feedback", the deletion page, About and blocked users.
            Screen.Feedback ->
                FeedbackRoute(viewModel, deviceInfo, onClose = { stack.remove(Screen.Feedback) })
            is Screen.DeleteAccount -> DeleteAccountRoute(
                viewModel = viewModel,
                url = topScreen.url,
                username = topScreen.username,
                // Signing out here rather than at the tap: returning from the deletion page
                // should land on the login screen, not in the settings of an account that may
                // no longer exist (the confirmation dialog says so). The app cannot observe
                // whether the deletion went through, and of the two guesses this is the safe
                // one — a session held open against a deleted account 403s on every call,
                // while a user who changed their mind just signs back in.
                onClose = {
                    stack.remove(topScreen)
                    onLogout()
                },
            )
            Screen.About -> AboutRoute(appVersion = appVersion, onBack = { stack.remove(Screen.About) })
            Screen.BlockedUsers ->
                BlockedUsersRoute(blockedUsersStore, moderationViewModel, onBack = { stack.remove(Screen.BlockedUsers) })
            Screen.Settings -> {
                SettingsRoute(
                    user = user,
                    notificationSettings = notificationSettings,
                    onUpdateSettings = { transform -> settingsViewModel.update(transform) },
                    themeMode = themeMode,
                    onThemeModeSelected = onThemeModeSelected,
                    onPollCadenceChanged = onPollCadenceChanged,
                    onRunNotificationSync = onRunNotificationSync,
                    onLogout = onLogout,
                    onSignOutAndErase = onSignOutAndErase,
                    signOutAndEraseEnabled = signOutAndEraseEnabled,
                    onBack = { stack.remove(Screen.Settings) },
                    onOpenDebugPanel = if (debugPanelEnabled) {
                        { showDebugPanel = true }
                    } else {
                        null
                    },
                    onOpenAbout = { stack.push(Screen.About) },
                    onOpenBlockedUsers = { stack.push(Screen.BlockedUsers) },
                    // Guideline 5.1.1(v). Ravelry's deletion control is a logged-in
                    // profile-edit link with no API behind it, so the last step is necessarily a
                    // web page — but it opens IN the app, not by punting to the default browser,
                    // which is what guideline 4 rejected 0.3.2 for (issue #481). Sign-out happens
                    // when that page is closed, not here: this screen is inside FeedScreen, so
                    // logging out now would tear the page down before the user ever saw it.
                    onDeleteAccount = {
                        // Captured at tap time into the screen, so the page and the allowlist
                        // guarding it can never be resolved against different identities.
                        val handle = user?.username
                        stack.push(Screen.DeleteAccount(ravelryAccountDeletionUrl(handle), handle))
                    },
                )
                // Over Settings, not the feed: Back from the panel returns here (#540).
                // showDebugPanel is set only when debugPanelEnabled.
                if (showDebugPanel) {
                    DebugPanel(
                        onForceSessionExpiry = { viewModel.debugForceSessionExpiry() },
                        onForceFeedError = { viewModel.debugForceFeedError() },
                        onRunNotificationSync = onRunNotificationSync,
                        onDismiss = { showDebugPanel = false },
                    )
                }
            }
            // ABOVE the open thread on purpose: a reply is composed from inside a thread,
            // exactly as the topic composer sits above the feed it posts to.
            is Screen.NewMessage -> MessageComposerRoute(
                viewModel = viewModel,
                openMessageThread = openMessageThread,
                replyingToRootId = null,
                lockedRecipient = topScreen.lockedRecipient,
                onLeave = { stack.remove(topScreen) },
            )
            is Screen.ReplyMessage -> MessageComposerRoute(
                viewModel = viewModel,
                openMessageThread = openMessageThread,
                replyingToRootId = topScreen.rootId,
                lockedRecipient = null,
                onLeave = { stack.remove(topScreen) },
            )
            // Low-layer screens are drawn further down. Listing them keeps the `when`
            // exhaustive: a new high-layer Screen without a branch is a compile error.
            is Screen.Topic, Screen.GroupSearch, Screen.NewTopic, is Screen.EventDetail,
            is Screen.NewEvent, is Screen.Events, is Screen.Chat,
            -> Unit
        }
        return
    }

    // A conversation is open (issue #371). A pushed sub-screen with its own back arrow, so
    // it early-returns like the topic detail rather than rendering inside the Scaffold the
    // way the messages LIST does — the list is a drawer destination and has to keep the
    // drawer; a thread is one level down from it and back is the way out.
    if (threadState != null && threadLayer > previewLayer && threadLayer > stackLayer) {
        MessageThreadRoute(
            viewModel,
            threadState,
            moderationViewModel,
            onReply = { rootId -> stack.push(Screen.ReplyMessage(rootId)) },
        )
        return
    }

    // The preview of a not-yet-joined group (issue #232). A topic opened from it layers
    // over it, exactly as one opened from the feed does; it is opened from a search result,
    // so it sits over the group browser.
    if (previewOpen && previewLayer > stackLayer) {
        GroupPreviewRoute(
            viewModel,
            groupPreviewState,
            isMember = { group -> groups.any { it.id == group.id } },
            onOpenTopic = { openTopic(it) },
        )
        return
    }

    when (topScreen) {
        is Screen.Topic -> {
            TopicRoute(
                viewModel = viewModel,
                topic = topScreen.item,
                groups = groups,
                currentUsername = user?.username,
                blockedUsersStore = blockedUsersStore,
                moderation = moderationViewModel,
                onClose = { stack.remove(topScreen) },
            )
            return
        }
        Screen.GroupSearch -> {
            GroupSearchRoute(viewModel, onBack = { stack.remove(Screen.GroupSearch) })
            return
        }
        Screen.NewTopic -> {
            NewTopicRoute(
                viewModel = viewModel,
                groups = groups,
                initialGroup = loaded?.selectedGroup,
                user = loaded?.user,
                onClose = { stack.remove(Screen.NewTopic) },
                // onClose has already removed the form, so this pushes the new topic and Back
                // from it lands on the feed, as on main.
                onCreated = { item -> stack.push(Screen.Topic(item)) },
            )
            return
        }
        is Screen.EventDetail -> {
            EventRoute(viewModel, topScreen.permalink, onBack = { stack.remove(topScreen) })
            return
        }
        is Screen.NewEvent -> {
            NewEventRoute(
                viewModel = viewModel,
                group = topScreen.group,
                groups = groups,
                onClose = { stack.remove(topScreen) },
                onCreated = { permalink -> stack.push(Screen.EventDetail(permalink)) },
            )
            return
        }
        is Screen.Events -> {
            EventsRoute(
                viewModel = viewModel,
                group = topScreen.group,
                groups = groups,
                onBack = { stack.remove(topScreen) },
                onEventClick = { permalink -> stack.push(Screen.EventDetail(permalink)) },
                onAddEvent = { group -> stack.push(Screen.NewEvent(group)) },
            )
            return
        }
        is Screen.Chat -> {
            ChatRoute(
                viewModel = viewModel,
                group = topScreen.group,
                chatId = topScreen.chatId,
                onBack = { stack.remove(topScreen) },
                blockedUsersStore = blockedUsersStore,
                currentUsername = user?.username,
                moderation = moderationViewModel,
                notificationSettingsStore = notificationSettingsStore,
                ensureNotificationPermission = ensureNotificationPermission,
                chatJoinEnabled = chatJoinEnabled,
            )
            return
        }
        else -> Unit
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
        chatJoinEnabled = chatJoinEnabled,
        state = state,
        loaded = loaded,
        showingMessages = showingMessages,
        onShowingMessagesChange = { showingMessages = it },
        showingMyPosts = showingMyPosts,
        feedListState = feedListState,
        messagesListState = messagesListState,
        feedShow = savedShowChoice,
        onFeedShowChange = { viewModel.feed.setShowChoice(it) },
        feedSort = feedSort,
        onFeedSortChange = { viewModel.feed.setFeedSortChoice(it) },
        myPostsSort = myPostsSort,
        onMyPostsSortChange = { viewModel.feed.setMyPostsSortChoice(it) },
        myPostsShow = myPostsShow,
        onMyPostsShowChange = { viewModel.feed.setMyPostsShowChoice(it) },
        myPostsGroup = myPostsGroup,
        onMyPostsGroupChange = { viewModel.feed.setMyPostsGroupChoice(it) },
        pinnedCollapsed = pinnedCollapsed,
        onTogglePinnedCollapsed = { pinnedCollapsed = !pinnedCollapsed },
        notificationSettings = notificationSettings,
        blockedUsersStore = blockedUsersStore,
        moderation = moderationViewModel,
        subscribedGroupsStore = subscribedGroupsStore,
        settings = settingsViewModel,
        onOpenTopic = { openTopic(it) },
        onOpenGroupSearch = { stack.push(Screen.GroupSearch) },
        onOpenGroupEvents = { group -> stack.push(Screen.Events(group)) },
        onOpenGroupChat = { group, chatId ->
            // Fresh Loading state for the room: no lines of an earlier visit flash first.
            viewModel.chat.load(chatId)
            stack.push(Screen.Chat(group, chatId))
        },
        onOpenSettings = { stack.push(Screen.Settings) },
        onSendFeedback = {
            // Reset on open as well as on close (the ImageAttachmentViewModel
            // contract, same as onNewTopicClick): the composer can unmount
            // without any close callback firing — e.g. session expiry swapping
            // FeedScreen for login mid-upload — and the platform models outlive
            // logout, so a stale Error/Ready would greet the next feedback draft.
            viewModel.feedbackImage.reset()
            stack.push(Screen.Feedback)
        },
        onNewMessage = {
            viewModel.messages.resetCompose()
            stack.push(Screen.NewMessage(null))
        },
        onNewTopic = {
            viewModel.newTopic.reset()
            viewModel.newTopicImage.reset()
            // Also dismiss the shared project picker: it survives config
            // changes in the ViewModel, so a picker left open in a prior
            // composer would otherwise reappear over this fresh one.
            viewModel.projectPicker.dismiss()
            stack.push(Screen.NewTopic)
        },
    )
}

/**
 * Purely client-side block filter (issue #410) over the Messages conversation list: a
 * thread whose [MessageThread.counterpart] is blocked is dropped entirely, so no message
 * from (or to) that person shows in the mailbox. A thread with no resolvable counterpart
 * (see `MessageThreads.kt`) is never filtered — there's no username to have blocked.
 */
internal fun filterBlockedThreads(threads: List<MessageThread>, blockedUsernames: Set<Username>): List<MessageThread> =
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
 * - A build with Messages off (a test can run one) has no drawer row to navigate back out
 *   with.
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
    AppBackHandler(enabled = enabled, onBack = onBack)
}

/**
 * Whether system Back goes to the default destination (issue #537). It does when a default
 * group exists, the drawer is closed and not animating, and the screen shows Messages,
 * Posts or a group other than the default one. On the default group it is `false`, so Back
 * exits the app as before.
 */
internal fun backGoesToDefault(
    defaultGroupId: GroupId?,
    selectedGroupId: GroupId?,
    showingMessages: Boolean,
    showingMyPosts: Boolean,
    drawerIdle: Boolean,
): Boolean = defaultGroupId != null && drawerIdle &&
    (showingMessages || showingMyPosts || selectedGroupId != defaultGroupId)

// No profile open recorded for the group screen opened from a profile (issue #538).
private const val NO_PROFILE_OPEN = -1

/**
 * A Message deep link parked until the inbox fetch lands. A plain class, so two parks never
 * compare equal and a repeated identical link restarts the park effect. It carries the screen
 * state at the tap: the stack entries and whether the group preview was open.
 */
private class ParkedMessageLink(
    val rootId: Long,
    val messageId: Long,
    val stackEntries: List<Screen>,
    val previewOpen: Boolean,
)
