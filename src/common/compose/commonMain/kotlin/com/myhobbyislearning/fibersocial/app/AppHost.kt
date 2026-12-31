package com.myhobbyislearning.fibersocial.app

import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import kotlinx.coroutines.flow.StateFlow

/**
 * What the shared [App] root needs from the platform. Each member exists because Android and
 * iOS cannot do it the same way. Everything that is the same on both platforms lives in [App].
 */
interface AppHost {

    /**
     * The auth view model. The two platforms build it with their own client graph and token
     * storage (Android: a `ViewModel` that survives rotation; iOS: a model that lives as long
     * as the process), so [App] only reads its state and starts its logout.
     */
    val auth: AuthViewModel

    /** True in a debug build. It turns on the debug panel. Android reads `BuildConfig`, iOS reads the binary. */
    val isDebugBuild: Boolean

    /** App version and device line that the feedback composer pre-fills. Each OS has its own source. */
    val deviceInfo: String

    /** Installed app version line for the About screen, built with [formatAppVersion]. */
    val appVersion: String

    /**
     * Destination of a tapped notification. Who owns it differs: on Android the Activity sets it
     * from the launch intent, on iOS the notification delegate sets it. [App] shows it once and
     * then calls [consumeDeepLink].
     */
    val deepLink: StateFlow<DeepLink?>

    /** Clears [deepLink] after [App] has shown it, so a recomposition cannot show it again. */
    fun consumeDeepLink()

    /**
     * Makes a fresh authorize URL. [App] calls it again when the login web view must restart.
     * The client id comes from `BuildConfig` on Android and from the xcconfig on iOS.
     */
    fun buildAuthUrl(): String

    /**
     * Finishes the OAuth login with the code that the web view caught. The platform's login
     * helper checks `state` and holds the PKCE verifier, so this stays on the platform side.
     */
    fun handleAuthCode(code: String, state: String?, sessionCookie: String)

    /**
     * Runs once each time the feed opens for a logged-in user, after the feed starts to load.
     * Android schedules its periodic `WorkManager` sync at [pollCadence] here. Both platforms
     * ask for the notification permission here. iOS has no periodic job to start.
     */
    suspend fun onAuthenticated(pollCadence: PollCadence)

    /**
     * Makes sure the app may post notifications, asking the user when it does not yet (Join on the
     * chat screen calls it). Android asks for `POST_NOTIFICATIONS` at run time on Android 13 and
     * later (below that it is granted), iOS asks for the notification authorization. Returns
     * whether notifications are allowed now: false when the user refuses, or when a refusal made
     * earlier stops the system from asking again.
     */
    suspend fun ensureNotificationPermission(): Boolean

    /**
     * The user changed the poll cadence in Settings. Android registers the periodic sync again.
     * iOS only moves the next background refresh request, because iOS treats the cadence as a floor.
     */
    fun onPollCadenceChanged(pollCadence: PollCadence)

    /**
     * Runs the whole notification sync now (events, group posts, My Posts replies, messages).
     * The debug panel's "Run Notification Sync Now" button calls it. So does Settings when the
     * event reminders are switched, in release builds too: that forced sync cancels or moves a
     * reminder alarm that is already scheduled (#185). Each platform has its own sync entry point.
     */
    fun runNotificationSync()
}
