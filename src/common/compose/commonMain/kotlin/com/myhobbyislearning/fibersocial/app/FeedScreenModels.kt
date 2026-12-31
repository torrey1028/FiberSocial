package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.AuthRepository
import com.myhobbyislearning.fibersocial.auth.SessionEnd
import com.myhobbyislearning.fibersocial.auth.SessionPlatform
import com.myhobbyislearning.fibersocial.auth.SessionResetter
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.chat.ChatMembership
import com.myhobbyislearning.fibersocial.chat.ChatRoomHolder
import com.myhobbyislearning.fibersocial.chat.ChatRoomLauncher
import com.myhobbyislearning.fibersocial.chat.ColdStartChatClear
import com.myhobbyislearning.fibersocial.chat.ChatViewModel
import com.myhobbyislearning.fibersocial.events.EventDetailViewModel
import com.myhobbyislearning.fibersocial.events.EventsViewModel
import com.myhobbyislearning.fibersocial.events.NewEventViewModel
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.FeedViewModel
import com.myhobbyislearning.fibersocial.feed.GroupPreviewViewModel
import com.myhobbyislearning.fibersocial.feed.GroupSearchViewModel
import com.myhobbyislearning.fibersocial.feed.ImageAttachmentViewModel
import com.myhobbyislearning.fibersocial.feed.NewTopicViewModel
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.TopicDetailViewModel
import com.myhobbyislearning.fibersocial.feed.UploadableImage
import com.myhobbyislearning.fibersocial.feedback.FeedbackViewModel
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.profile.UserProfileViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPhotoPickerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * The [FeedScreenModel] of both platforms: the view models, the session wiring and the stores.
 * Android wraps it in an `AndroidViewModel` and iOS in `IosFeedModel`. A platform supplies
 * only what differs: the [scope], how to read a picked image ([readImage]), the OS part of a
 * session reset ([sessionPlatform]) and what to do when an RSVP changes ([onAttendanceChanged]).
 * The [scope] must be main-confined (single-threaded): `FeedViewModel`'s last-destination
 * writes depend on launch order.
 *
 * Every view model is listed once in [sessionViewModels], with its expiry flow. The session
 * expiry merge and [resetSession] both read that list, so a view
 * model cannot be in one and missing from another. A test checks that no view model of
 * [FeedScreenModel] is missing from the list.
 */
class FeedScreenModels(
    private val apiClient: RavelryApiClient,
    repository: FeedRepository,
    authRepository: AuthRepository,
    private val tokenStorage: TokenStorage,
    scope: CoroutineScope,
    val stores: AppStores,
    sessionPlatform: SessionPlatform,
    private val readImage: suspend (uri: String) -> UploadableImage?,
    onAttendanceChanged: () -> Unit,
    /** The process-wide holder of the joined room's connection; Android shares it with its service. */
    override val chatRoomHolder: ChatRoomHolder = ChatRoomHolder(),
    /** Starts and stops what holds the joined room's connection (Android's service). */
    private val chatRoomLauncher: ChatRoomLauncher = ChatRoomLauncher.None,
) : FeedScreenModel {

    /**
     * The one blocked-users store of the app. The feed selects the account of this store before
     * it publishes the feed, the UI reads the same instance, and the session reset detaches it.
     */
    val blockedUsersStore = stores.blockedUsers

    override val persistenceScope: CoroutineScope = scope

    override val feed = FeedViewModel(
        repository,
        scope,
        stores.newGroupOrder(),
        stores.newGroupLastViewed(),
        // Last viewed feed destination (issue #381): the same store the host hands FeedScreen
        // for the Messages leg; both wrap the same prefs file or defaults namespace.
        stores.newLastDestination(),
        viewStateStore = stores.newViewState(),
        onUserKnown = { user, generation -> onAccountKnown(user.accountKey, generation) },
    )

    // Joining from the group browser changes membership, so the feed re-scrapes it and
    // the drawer picks the new group up without the user backing out and pulling to
    // refresh (issue #232).
    override val groupSearch = GroupSearchViewModel(
        repository,
        scope,
        onGroupsChanged = { feed.refreshGroups() },
    )
    override val groupPreview = GroupPreviewViewModel(repository, scope)
    override val topicDetail = TopicDetailViewModel(apiClient, scope)
    override val newTopic = NewTopicViewModel(apiClient, scope)

    // One attach-image flow per composer, so an upload finishing for one composer
    // can never deliver its markdown into the other's draft.
    override val newTopicImage = ImageAttachmentViewModel(apiClient, scope)
    override val replyImage = ImageAttachmentViewModel(apiClient, scope)

    // Shared by both composers: only one is visible at a time, and the picked photo
    // is routed to the visible composer's ImageAttachmentViewModel at the call site.
    override val projectPicker = ProjectPhotoPickerViewModel(apiClient, scope)

    // In-app project page for tapped ravelry.com/projects links (issue #103).
    override val projectPage = ProjectPageViewModel(apiClient, scope)

    // In-app user profile for tapped usernames (issue #194).
    override val userProfile = UserProfileViewModel(apiClient, scope)
    override val feedback = FeedbackViewModel(apiClient, scope)

    // Screenshot uploads for the feedback composer (issue #429); its own instance for
    // the same one-flow-per-composer reason as newTopicImage/replyImage.
    override val feedbackImage = ImageAttachmentViewModel(apiClient, scope)
    override val events = EventsViewModel(apiClient, scope)

    // Private-message conversation list (issue #370, epic #365).
    override val messages =
        MessagesViewModel(apiClient, scope, viewStateStore = stores.newViewState())

    // Group chat history (chat-3 of epic #754); read-only.
    override val chat = ChatViewModel(apiClient, scope)

    // Join and Leave (chat-7d). The sign-out leaves through the same instance, so the screens
    // and the reset agree on what is joined.
    // The launcher runs after the flag is set, so the cold-start clear sees a service that is
    // on its way and leaves the stored room alone.
    override val chatMembership = ChatMembership(
        stores.newJoinedChats(),
        apiClient::leaveChat,
        onJoined = { room ->
            chatRoomHolder.setServiceExpected(true)
            chatRoomLauncher.start(room)
        },
        onRoomLeft = chatRoomHolder::roomLeft,
        onLeft = {
            chatRoomHolder.setServiceExpected(false)
            chatRoomLauncher.stop()
        },
    )
    private val coldStartChatClear = ColdStartChatClear(stores.newJoinedChats(), chatRoomHolder)

    // The account whose joined room [chatMembership] shows, or null before the first one and
    // after a sign-out.
    private var chatAccountKey: String? = null

    /**
     * Selects the account in the stores, then (chat-7e) clears a joined room that no service
     * holds, which is what a process death leaves behind, and reads the joined room again for the
     * screens. The clear runs once per account and process; see [ColdStartChatClear].
     */
    internal suspend fun onAccountKnown(accountKey: String, generation: Long): Boolean {
        val selected = stores.selectAccount(accountKey, generation)
        if (selected) {
            // Only an account change forgets the joined state: a feed refresh of the same
            // account keeps it, so the chat button keeps its count. Sign-out resets it itself.
            if (accountKey != chatAccountKey) {
                chatMembership.reset()
                // In the normal switch the sign-out's own leave already stopped the launcher and
                // cleared chatAccountKey, so this line does not run. It runs when that leave did
                // not finish before chatAccountKey was cleared. If the request timed out, the
                // launcher was already stopped, so this second stop changes nothing. If the store
                // failed, it is needed: it drops what holds the previous account's room, so the
                // iOS "joined in this process" marker (a chat id, no account) cannot name a room
                // of the new account. Not for the first account of the process.
                if (chatAccountKey != null) chatRoomLauncher.stop()
            }
            chatAccountKey = accountKey
            coldStartChatClear.onAccountSelected(accountKey)
            chatMembership.refresh()
        }
        return selected
    }
    override val newEvent = NewEventViewModel(
        apiClient,
        scope,
        // Same store as the event sync: a just-created event is pre-seeded as known so
        // the next sync doesn't pop a "new event" notification at its own creator.
        stores.newNotificationState(),
    )
    override val eventDetail = EventDetailViewModel(
        apiClient,
        scope,
        // RSVP changes resync notifications immediately: reminders for a fresh RSVP are
        // scheduled, and pending ones for a withdrawn RSVP cancelled, without waiting
        // for the next sync.
        onAttendanceChanged = onAttendanceChanged,
    )

    /** One view model with the flow that tells its session has expired. */
    internal class SessionViewModel(val viewModel: SessionScoped, val sessionExpired: Flow<Unit>)

    /** Every view model of the bundle. The one list that the expiry merge and the reset read. */
    internal val sessionViewModels: List<SessionViewModel> = listOf(
        SessionViewModel(feed, feed.sessionExpired),
        SessionViewModel(groupSearch, groupSearch.sessionExpired),
        SessionViewModel(groupPreview, groupPreview.sessionExpired),
        SessionViewModel(topicDetail, topicDetail.sessionExpired),
        SessionViewModel(newTopic, newTopic.sessionExpired),
        SessionViewModel(newTopicImage, newTopicImage.sessionExpired),
        SessionViewModel(replyImage, replyImage.sessionExpired),
        SessionViewModel(projectPicker, projectPicker.sessionExpired),
        SessionViewModel(projectPage, projectPage.sessionExpired),
        SessionViewModel(userProfile, userProfile.sessionExpired),
        SessionViewModel(feedback, feedback.sessionExpired),
        SessionViewModel(feedbackImage, feedbackImage.sessionExpired),
        SessionViewModel(events, events.sessionExpired),
        SessionViewModel(messages, messages.sessionExpired),
        SessionViewModel(chat, chat.sessionExpired),
        SessionViewModel(newEvent, newEvent.sessionExpired),
        SessionViewModel(eventDetail, eventDetail.sessionExpired),
    )

    /** Emits when any screen's data source encounters a session expiry. */
    val sessionExpired: Flow<Unit> = merge(*sessionViewModels.map { it.sessionExpired }.toTypedArray())

    init {
        // Keep the events list's "N going" counts in step with RSVP changes made on
        // the detail screen — the counts come from a one-time scrape (issue #74).
        // The service can leave on its own (the notification's Leave, the 8 h auto-leave): read
        // the stored room again whenever its connection is published or withdrawn.
        scope.launch { chatRoomHolder.active.drop(1).collect { chatMembership.refresh() } }
        // A service that failed to start clears the stored room and then stops: that is the only
        // change a screen sees, because no connection was published.
        scope.launch { chatRoomHolder.serviceExpected.drop(1).collect { chatMembership.refresh() } }
        scope.launch {
            eventDetail.attendanceChanged.collect { change ->
                events.applyAttendanceChange(change.permalink, change.attending)
            }
        }
    }

    private val sessionResetter = SessionResetter(
        authRepository = authRepository,
        viewModels = sessionViewModels.map { it.viewModel },
        accountStores = stores.newAccountStores(),
        // The settings and the blocked users of every account stay on disk (Ravelry has no copy).
        accountScopedStores = stores.accountScopedStores(),
        notificationState = stores.newNotificationState(),
        platform = sessionPlatform,
        clearApiCache = { apiClient.clearSessionCache() },
        // The forced sign-out of issue #392 can run before the feed selected the account.
        identifyAccount = {
            if (stores.accountSettings.active() == null) {
                // Read before the slow request: a select that finishes after the reset is refused.
                val generation = AccountSelection.generation
                stores.selectAccount(apiClient.getCurrentUser().accountKey, generation)
            }
        },
        legacyReminders = { stores.legacyScheduledReminders() },
        leaveJoinedChat = {
            chatMembership.leaveForSignOut()
            chatAccountKey = null
        },
    )

    /**
     * Ends the session. Sign out, session expiry and the forced re-login (#392) keep the
     * settings of every account. [SessionEnd.endAndErase] also erases the signed-in account's.
     */
    val sessionEnd = SessionEnd(sessionResetter, scope)

    override fun attachNewTopicImage(uri: String) = newTopicImage.attach { readImage(uri) }

    override fun attachReplyImage(uri: String) = replyImage.attach { readImage(uri) }

    override fun attachFeedbackImage(uri: String) = feedbackImage.attach { readImage(uri) }

    fun load() = feed.load()

    override suspend fun ravelrySessionCookie(): String? = tokenStorage.load()?.sessionCookie

    override fun debugForceSessionExpiry() = feed.forceSessionExpiry()

    override fun debugForceFeedError() = feed.forceError()
}
