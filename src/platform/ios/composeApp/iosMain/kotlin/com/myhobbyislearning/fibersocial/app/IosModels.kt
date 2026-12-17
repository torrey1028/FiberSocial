package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.notifications.IosSessionPlatform
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.auth.RavelryAuthManager
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.readPickedImage
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.notifications.EventSync
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.storage.AUTH_STORE_NAME
import com.myhobbyislearning.fibersocial.storage.KeychainKeyValueStore
import com.myhobbyislearning.fibersocial.storage.NsUserDefaultsKeyValueStore
import kotlinx.coroutines.CoroutineScope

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
        private val apiClient = ravelryApiClient(httpClient, tokenStorage, authRepository)
        val models = FeedScreenModels(
            apiClient = apiClient,
            repository = FeedRepository(apiClient),
            authRepository = authRepository,
            tokenStorage = tokenStorage,
            scope = scope,
            stores = AppStores(::NsUserDefaultsKeyValueStore),
            sessionPlatform = IosSessionPlatform(),
            readImage = ::readPickedImage,
            onAttendanceChanged = { EventSync.runOnce() },
        )
    }

    internal val tokenStorage get() = parts.tokenStorage
    val blockedUsersStore get() = parts.models.blockedUsersStore
    val sessionExpired get() = parts.models.sessionExpired
    val sessionEnd get() = parts.models.sessionEnd

    fun load() = parts.models.load()
}
