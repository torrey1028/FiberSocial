package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.chat.ChatLineSink
import com.myhobbyislearning.fibersocial.chat.ChatRoomHolder
import com.myhobbyislearning.fibersocial.chat.ChatRoomSessionInputs
import com.myhobbyislearning.fibersocial.chat.ForegroundChatRoom
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.auth.RavelryAuthManager
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.FeedState
import com.myhobbyislearning.fibersocial.feed.readPickedImage
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.notifications.IosSessionPlatform
import com.myhobbyislearning.fibersocial.notifications.IosSyncNotifier
import com.myhobbyislearning.fibersocial.notifications.NotificationSync
import com.myhobbyislearning.fibersocial.storage.AUTH_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.KeychainKeyValueStore
import com.myhobbyislearning.fibersocial.storage.NsUserDefaultsKeyValueStore
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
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
        missingCredentialsWarning(ravelryClientId(), ravelryClientSecret())?.let {
            // Through DebugLog, not bare println: in a debug build this warning names the
            // actual cause of the token-exchange failure the tester will export.
            DebugLog.log(it)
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
 * iOS host of [FeedScreenModels]: supplies the iOS client graph, the `NSUserDefaults` store
 * factory and the image reader. Everything else is shared with Android.
 */
class IosFeedModel private constructor(private val parts: Parts) : FeedScreenModel by parts.models {

    constructor(scope: CoroutineScope) : this(Parts(scope))

    private class Parts(scope: CoroutineScope) {
        val tokenStorage = KeyValueTokenStorage(KeychainKeyValueStore(AUTH_STORE_NAME))
        private val httpClient = ravelryHttpClient()
        private val authRepository = ravelryAuthRepository(
            httpClient = httpClient,
            tokenStorage = tokenStorage,
            clientId = ravelryClientId(),
            clientSecret = ravelryClientSecret(),
        )
        private val stores = AppStores(::NsUserDefaultsKeyValueStore)
        private val apiClient = ravelryApiClient(
            httpClient,
            tokenStorage,
            authRepository,
            groupMap = stores.newGroupMap(),
            groupMemberships = stores.newGroupMemberships(),
        )

        // One holder for the process: the joined room's connection, the room on screen and the
        // missed count (chat-7f). The same instance goes to the models and to the launcher.
        private val chatRoomHolder = ChatRoomHolder()
        private val chatRoom = ForegroundChatRoom(
            store = stores.newJoinedChats(),
            apiClient = apiClient,
            holder = chatRoomHolder,
            inputs = ChatRoomSessionInputs(
                // The room stores the username at the join; this is the fallback when it has none.
                username = {
                    try {
                        apiClient.getCurrentUser().username
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.error("chat room username failed", e)
                        null
                    }
                },
                blockedUsernames = {
                    // The list changes on the screen: read what is on disk now.
                    stores.blockedUsers.load()
                    stores.blockedUsers.blockedUsernames.value
                },
                chatMessagesEnabled = { stores.newNotificationSettings().load().chatMessagesEnabled },
            ),
            sink = ChatLineSink { IosSyncNotifier().showChatLine(it) },
            scope = scope,
            enabled = { FeatureFlags.chatJoinEnabled },
            foreground = AppForeground.active,
            resumes = AppForeground.resumes,
        )
        val models = FeedScreenModels(
            apiClient = apiClient,
            repository = FeedRepository(apiClient, messagesEnabled = FeatureFlags.messagesEnabled),
            authRepository = authRepository,
            tokenStorage = tokenStorage,
            scope = scope,
            stores = stores,
            sessionPlatform = IosSessionPlatform(),
            readImage = ::readPickedImage,
            // An RSVP change moves only the reminders: the saved-events leg alone.
            onAttendanceChanged = { NotificationSync.runSavedEventsOnce() },
            chatRoomHolder = chatRoomHolder,
            chatRoomLauncher = chatRoom,
        )

        init {
            // The first feed state that is not Loading (content or an error) releases the
            // foreground sync that a cold-start activation held back.
            scope.launch {
                models.feed.state.first { it !is FeedState.Loading }
                NotificationSync.onFeedContent()
            }
        }
    }

    internal val tokenStorage get() = parts.tokenStorage

    /** The shared models. The app root reads the session wiring and the stores from here. */
    val models: FeedScreenModels get() = parts.models
}
