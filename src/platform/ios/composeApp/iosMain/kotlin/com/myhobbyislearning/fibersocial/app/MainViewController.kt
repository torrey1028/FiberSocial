package com.myhobbyislearning.fibersocial.app

import androidx.compose.ui.window.ComposeUIViewController
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.myhobbyislearning.fibersocial.app.deepLink as notificationDeepLink
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.NotificationSync
import com.myhobbyislearning.fibersocial.notifications.IosSyncNotifier
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.api.createClientPlugin
import kotlin.experimental.ExperimentalNativeApi
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSBundle
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController

/**
 * The app's Compose root, embedded by the SwiftUI host (src/platform/ios). The iOS
 * counterpart of `MainActivity.onCreate/setContent`: it builds the models and the [AppHost],
 * then hands both to the shared [App].
 */
@OptIn(ExperimentalNativeApi::class)
fun MainViewController(): UIViewController {
    // Before anything can log: DebugFlags defaults to "not a debug build", so a missed
    // call here fails closed (nothing sensitive logged) rather than open (issue #395).
    // Same signal that gates the debug panel below.
    DebugFlags.initDebugBuild(Platform.isDebugBinary)
    // App-lifetime scope: a single-window iOS app has no Activity recreation, so the
    // models simply live as long as the process (the ViewModel-shaped equivalent of
    // `by viewModels()` retention).
    val scope = MainScope()
    val authModel = IosAuthModel(scope)
    val feedModel = IosFeedModel(scope)
    configureImageLoader(feedModel.tokenStorage)
    val host = IosAppHost(authModel)
    return ComposeUIViewController {
        App(host, feedModel.models)
    }
}

/**
 * Coil image loading over the same Ktor Darwin engine the API client uses. The plugin
 * mirrors Android's OkHttp network interceptor: login-gated Ravelry images (issue #102)
 * need the `_ravelry_session` cookie, sent to ravelry.com hosts only — never onto the
 * public image CDN a gated URL redirects to (Ktor re-runs the request pipeline per
 * redirect hop, so the host check applies to every hop like a network interceptor).
 */
private fun configureImageLoader(tokenStorage: KeyValueTokenStorage) {
    // Short-lived cache: an image-heavy thread fires dozens of concurrent requests, and
    // a Keychain read per request is needless repeated IO. The TTL bounds how long a
    // stale cookie lingers after a re-login (same trade-off as Android's interceptor).
    var cached: String? = null
    var cachedAt = TimeSource.Monotonic.markNow() - 1.seconds
    val cookiePlugin = createClientPlugin("RavelrySessionCookie") {
        onRequest { request, _ ->
            val host = request.url.host
            if (host == "ravelry.com" || host.endsWith(".ravelry.com")) {
                if (cachedAt.elapsedNow() > CACHE_TTL) {
                    cached = tokenStorage.load()?.sessionCookie
                    cachedAt = TimeSource.Monotonic.markNow()
                }
                cached?.takeIf { it.isNotEmpty() }?.let { cookie ->
                    val existing = request.headers["Cookie"]
                    request.headers["Cookie"] = if (existing == null) cookie else "$existing; $cookie"
                }
            }
        }
    }
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components {
                add(
                    KtorNetworkFetcherFactory(httpClient = {
                        HttpClient(Darwin) { install(cookiePlugin) }
                    }),
                )
            }
            .build()
    }
}

private val CACHE_TTL = 30.seconds

/**
 * The iOS side of the shared app root. The notification delegate owns the deep link (see
 * `AppSetup.kt`); sync is the foreground sync plus opportunistic `BGAppRefreshTask`.
 */
@OptIn(ExperimentalNativeApi::class)
private class IosAppHost(private val authModel: IosAuthModel) : AppHost {

    override val auth get() = authModel.auth

    override val isDebugBuild: Boolean = Platform.isDebugBinary

    override val deviceInfo: String = deviceContext()

    override val deepLink: StateFlow<DeepLink?> = notificationDeepLink

    override fun consumeDeepLink() {
        notificationDeepLink.value = null
    }

    override fun buildAuthUrl(): String = authModel.buildAuthUrl()

    override fun handleAuthCode(code: String, state: String?, sessionCookie: String) =
        authModel.handleAuthCode(code, state, sessionCookie)

    // iOS has no periodic job to start. It asks for the notification permission here, after the
    // login. Android asks at the same point.
    override suspend fun onAuthenticated(pollCadence: PollCadence) {
        IosSyncNotifier().requestAuthorization()
    }

    // A cadence change re-baselines the next background-refresh request (iOS treats it as a
    // floor, not a schedule).
    override fun onPollCadenceChanged(pollCadence: PollCadence) {
        NotificationSync.scheduleBackgroundRefresh(pollCadence)
    }

    override fun runEventSync() {
        NotificationSync.runOnce()
    }
}

/**
 * App version + device/OS line pre-filled into the feedback composer — the iOS analog
 * of the Android `deviceContext()`.
 */
private fun deviceContext(): String {
    val version = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "dev"
    val build = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String ?: "0"
    val device = UIDevice.currentDevice
    return "App: FiberSocial $version (build $build)\n" +
        "Device: ${device.model} · ${device.systemName} ${device.systemVersion}"
}
