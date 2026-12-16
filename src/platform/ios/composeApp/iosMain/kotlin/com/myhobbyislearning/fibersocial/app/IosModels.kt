package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.storage.BLOCKED_USERS_STORE_NAME
import com.myhobbyislearning.fibersocial.notifications.KeyValueSubscribedGroupsStore
import com.myhobbyislearning.fibersocial.notifications.KeyValueMutedTopicsStore
import com.myhobbyislearning.fibersocial.notifications.IosSessionPlatform
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionResetter
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.auth.RavelryAuthManager
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.events.EventDetailViewModel
import com.myhobbyislearning.fibersocial.events.EventsViewModel
import com.myhobbyislearning.fibersocial.events.NewEventViewModel
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.FeedViewModel
import com.myhobbyislearning.fibersocial.feed.GroupPreviewViewModel
import com.myhobbyislearning.fibersocial.feed.GroupSearchViewModel
import com.myhobbyislearning.fibersocial.feed.ImageAttachmentViewModel
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.KeyValueLastDestinationStore
import com.myhobbyislearning.fibersocial.feed.KeyValueGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.readPickedImage
import com.myhobbyislearning.fibersocial.feed.NewTopicViewModel
import com.myhobbyislearning.fibersocial.feed.TopicDetailViewModel
import com.myhobbyislearning.fibersocial.feedback.FeedbackViewModel
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.profile.UserProfileViewModel
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.notifications.EventSync
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationStateStore
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPhotoPickerViewModel
import com.myhobbyislearning.fibersocial.storage.AUTH_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.GROUP_LAST_VIEWED_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.LAST_DESTINATION_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.GROUP_ORDER_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.NOTIFICATION_STATE_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.KeychainKeyValueStore
import com.myhobbyislearning.fibersocial.storage.NsUserDefaultsKeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * iOS counterpart of `AuthAndroidViewModel`: owns the auth flow and its client graph.
 * Lives for the app's lifetime on [scope] (a single-window iOS app has no
 * Activity-recreation lifecycle to scope to).
 */
class IosAuthModel(scope: CoroutineScope) {

    private val httpClient = ravelryHttpClient()
    private val authManager = RavelryAuthManager()
    private val tokenStorage = KeyValueTokenStorage(KeychainKeyValueStore(AUTH_STORE_NAME))
    private val repository = ravelryAuthRepository(
        httpClient = httpClient,
        tokenStorage = tokenStorage,
        clientId = ravelryClientId(),
        clientSecret = ravelryClientSecret(),
    )

    val auth = AuthViewModel(repository, scope)

    init {
        // Builds without injected credentials fail token exchange with an opaque
        // invalid_client; say why up front (same warning as Android).
        val missing = listOfNotNull(
            "RAVELRY_CLIENT_ID".takeIf { ravelryClientId().isBlank() },
            "RAVELRY_CLIENT_SECRET".takeIf { ravelryClientSecret().isBlank() },
        )
        if (missing.isNotEmpty()) {
            // Through DebugLog, not bare println: in a debug build this warning names the
            // actual cause of the token-exchange failure the tester will export.
            DebugLog.log(
                "WARNING — ${missing.joinToString(" and ")} " +
                    "${if (missing.size == 1) "is" else "are"} blank. OAuth login will " +
                    "fail with invalid_client. Set them in Config.local.xcconfig " +
                    "(see src/platform/ios/README.md) and rebuild."
            )
        }
        auth.checkStoredAuth()
    }

    fun buildAuthUrl(): String = authManager.buildAuthUrl(ravelryClientId())

    fun handleAuthCode(code: String, state: String?, sessionCookie: String) {
        // Reject a redirect whose state doesn't match the one we issued before exchanging
        // the code — login-CSRF defense (issue #149), same as Android.
        if (!authManager.validateState(state)) {
            DebugLog.log("OAuth state mismatch — rejecting login (possible CSRF)")
            auth.failLogin("Login could not be verified. Please try again.")
            return
        }
        auth.onAuthCodeReceived(
            authCode = code,
            codeVerifier = authManager.consumeCodeVerifier(),
            redirectUri = RavelryAuthManager.REDIRECT_URI,
            sessionCookie = sessionCookie,
        )
    }
}

/**
 * iOS counterpart of `FeedAndroidViewModel`: the [FeedScreenModel] bundle over the
 * common ViewModels, with iOS stores behind them.
 */
class IosFeedModel(private val scope: CoroutineScope) : FeedScreenModel {

    private val httpClient = ravelryHttpClient()
    internal val tokenStorage = KeyValueTokenStorage(KeychainKeyValueStore(AUTH_STORE_NAME))
    private val authRepository = ravelryAuthRepository(
        httpClient = httpClient,
        tokenStorage = tokenStorage,
        clientId = ravelryClientId(),
        clientSecret = ravelryClientSecret(),
    )
    private val apiClient = ravelryApiClient(httpClient, tokenStorage, authRepository)
    private val repository = FeedRepository(apiClient)

    override val feed = FeedViewModel(
        repository,
        scope,
        KeyValueGroupOrderStore(NsUserDefaultsKeyValueStore(GROUP_ORDER_STORE_NAME)),
        KeyValueGroupLastViewedStore(NsUserDefaultsKeyValueStore(GROUP_LAST_VIEWED_STORE_NAME)),
        // Last viewed feed destination (issue #381) — the same store MainViewController
        // hands FeedScreen for the Messages leg; both wrap the same defaults namespace.
        KeyValueLastDestinationStore(NsUserDefaultsKeyValueStore(LAST_DESTINATION_STORE_NAME)),
    )
    // Joining from the group browser changes membership, so the feed re-scrapes it and
    // the drawer picks the new group up without the user backing out and pulling to
    // refresh (issue #232).
    override val groupSearch = GroupSearchViewModel(
        repository,
        scope,
        onGroupsChanged = { feed.refresh() },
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
    override val messages = MessagesViewModel(apiClient, scope)
    override val newEvent = NewEventViewModel(
        apiClient,
        scope,
        // Same store as EventSync: a just-created event is pre-seeded as known so the
        // next sync doesn't pop a "new event" notification at its own creator.
        KeyValueNotificationStateStore(NsUserDefaultsKeyValueStore(NOTIFICATION_STATE_STORE_NAME)),
    )
    override val eventDetail = EventDetailViewModel(
        apiClient,
        scope,
        // RSVP changes resync notifications immediately: reminders for a fresh RSVP
        // are scheduled — and pending ones for a withdrawn RSVP cancelled — without
        // waiting for the next foreground/background sync (same as Android).
        onAttendanceChanged = { EventSync.runOnce() },
    )

    /** Emits when any screen's data source encounters a session expiry. */
    val sessionExpired: Flow<Unit> = merge(
        feed.sessionExpired,
        groupSearch.sessionExpired,
        groupPreview.sessionExpired,
        topicDetail.sessionExpired,
        newTopic.sessionExpired,
        newTopicImage.sessionExpired,
        replyImage.sessionExpired,
        projectPicker.sessionExpired,
        projectPage.sessionExpired,
        userProfile.sessionExpired,
        feedback.sessionExpired,
        feedbackImage.sessionExpired,
        events.sessionExpired,
        eventDetail.sessionExpired,
        newEvent.sessionExpired,
        messages.sessionExpired,
    )

    init {
        // Keep the events list's "N going" counts in step with RSVP changes made on
        // the detail screen — the counts come from a one-time scrape (issue #74).
        scope.launch {
            eventDetail.attendanceChanged.collect { change ->
                events.applyAttendanceChange(change.permalink, change.attending)
            }
        }
    }

    /** Reads the picked image behind [uri] (a tmp-file path from the PHPicker
     *  bridge) and uploads it for the new-topic composer. */
    override fun attachNewTopicImage(uri: String) =
        newTopicImage.attach { readPickedImage(uri) }

    /** Reads the picked image behind [uri] and uploads it for the reply composer. */
    override fun attachReplyImage(uri: String) =
        replyImage.attach { readPickedImage(uri) }

    /** Reads the picked image behind [uri] and uploads it for the feedback composer. */
    override fun attachFeedbackImage(uri: String) =
        feedbackImage.attach { readPickedImage(uri) }

    fun load() = feed.load()

    /**
     * Ends the session: clears everything that belongs to the account. The explicit logout
     * and the session expiry both call this, so neither one can leave data behind (same as
     * Android). [afterReset] runs when every step has finished, also when a step failed; it
     * updates the UI state (`AuthViewModel.logout`).
     */
    fun endSession(afterReset: () -> Unit) {
        scope.launch {
            try {
                sessionResetter.resetSession()
            } catch (e: Exception) {
                AppLog.error("ending the session failed", e)
            } finally {
                afterReset()
            }
        }
    }

    private val sessionResetter = SessionResetter(
        authRepository = authRepository,
        viewModels = listOf(
            feed, groupSearch, groupPreview, topicDetail, newTopic, newTopicImage, replyImage,
            projectPicker, projectPage, userProfile, feedback, feedbackImage, events, messages,
            newEvent, eventDetail,
        ),
        accountStores = listOf(
            KeyValueNotificationStateStore(NsUserDefaultsKeyValueStore(NOTIFICATION_STATE_STORE_NAME)),
            KeyValueMutedTopicsStore(NsUserDefaultsKeyValueStore(NOTIFICATION_STATE_STORE_NAME)),
            KeyValueSubscribedGroupsStore(NsUserDefaultsKeyValueStore(NOTIFICATION_STATE_STORE_NAME)),
            KeyValueBlockedUsersStore(NsUserDefaultsKeyValueStore(BLOCKED_USERS_STORE_NAME)),
            KeyValueLastDestinationStore(NsUserDefaultsKeyValueStore(LAST_DESTINATION_STORE_NAME)),
            KeyValueGroupOrderStore(NsUserDefaultsKeyValueStore(GROUP_ORDER_STORE_NAME)),
            KeyValueGroupLastViewedStore(NsUserDefaultsKeyValueStore(GROUP_LAST_VIEWED_STORE_NAME)),
        ),
        notificationState = KeyValueNotificationStateStore(NsUserDefaultsKeyValueStore(NOTIFICATION_STATE_STORE_NAME)),
        platform = IosSessionPlatform(),
        clearApiCache = { apiClient.clearSessionCache() },
    )

    override suspend fun ravelrySessionCookie(): String? = tokenStorage.load()?.sessionCookie

    override fun debugForceSessionExpiry() = feed.forceSessionExpiry()

    override fun debugForceFeedError() = feed.forceError()
}
