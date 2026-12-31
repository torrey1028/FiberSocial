package com.myhobbyislearning.fibersocial.feed

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.myhobbyislearning.fibersocial.BuildConfig
import com.myhobbyislearning.fibersocial.app.AppStores
import com.myhobbyislearning.fibersocial.app.FeedScreenModels
import com.myhobbyislearning.fibersocial.chat.AndroidChatRoomLauncher
import com.myhobbyislearning.fibersocial.chat.ChatRoomProcess
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.notifications.AndroidSessionPlatform
import com.myhobbyislearning.fibersocial.notifications.EventSyncWorker
import com.myhobbyislearning.fibersocial.notifications.NotificationPermissionAsker
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Android host of [FeedScreenModels]: supplies the Android client graph, the plain
 * `SharedPreferences` store factory, the image reader and the view-model scope, and closes
 * the HTTP client when the view model is cleared. Everything else is shared with iOS.
 */
class FeedAndroidViewModel private constructor(private val parts: Parts) :
    AndroidViewModel(parts.app), FeedScreenModel by parts.models {

    constructor(app: Application) : this(Parts(app))

    /** What the shared models need from Android. Built before the view model, so it can be delegated to. */
    private class Parts(val app: Application) {
        val httpClient = ravelryHttpClient()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val tokenStorage = KeyValueTokenStorage(encryptedKeyValueStore(app, AUTH_PREFS_NAME))
        private val authRepository = ravelryAuthRepository(
            httpClient = httpClient,
            tokenStorage = tokenStorage,
            clientId = BuildConfig.RAVELRY_CLIENT_ID,
            clientSecret = BuildConfig.RAVELRY_CLIENT_SECRET,
        )
        private val stores = AppStores { name -> plainKeyValueStore(app, name) }
        private val apiClient = ravelryApiClient(
            httpClient,
            tokenStorage,
            authRepository,
            groupMap = stores.newGroupMap(),
            groupMemberships = stores.newGroupMemberships(),
        )
        val models = FeedScreenModels(
            apiClient = apiClient,
            repository = FeedRepository(apiClient, messagesEnabled = FeatureFlags.messagesEnabled),
            authRepository = authRepository,
            tokenStorage = tokenStorage,
            scope = scope,
            stores = stores,
            sessionPlatform = AndroidSessionPlatform(app),
            readImage = { uri -> readImageForUpload(app, Uri.parse(uri)) },
            onAttendanceChanged = { EventSyncWorker.runSavedEventsOnce(app) },
            // The service and the screens meet in one holder per process (chat-7e).
            chatRoomHolder = ChatRoomProcess.holder,
            chatRoomLauncher = AndroidChatRoomLauncher(app),
        )
    }

    /** The shared models. The app root reads the session wiring and the stores from here. */
    val models: FeedScreenModels get() = parts.models

    /**
     * The notification-permission ask of the chat Join action. It lives here, not on the
     * activity, so a rotation while the system dialog is up does not lose the answer.
     */
    val permissionAsker = NotificationPermissionAsker()

    override fun onCleared() {
        super.onCleared()
        parts.scope.cancel()
        parts.httpClient.close()
    }
}
