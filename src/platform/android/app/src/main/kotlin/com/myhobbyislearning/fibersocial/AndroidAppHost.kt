package com.myhobbyislearning.fibersocial

import android.content.Context
import com.myhobbyislearning.fibersocial.about.formatAppVersion
import com.myhobbyislearning.fibersocial.app.AppHost
import com.myhobbyislearning.fibersocial.auth.AuthViewModel
import com.myhobbyislearning.fibersocial.feedback.deviceContext
import com.myhobbyislearning.fibersocial.login.AuthAndroidViewModel
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.notifications.EventSyncWorker
import com.myhobbyislearning.fibersocial.notifications.NotificationPermissionPrompt
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The Android side of the shared app root. [MainActivity] owns the deep link, because it comes
 * from the launch intent; sync runs on `WorkManager`.
 */
class AndroidAppHost(
    private val context: Context,
    private val authModel: AuthAndroidViewModel,
    private val permissionPrompt: NotificationPermissionPrompt,
    private val schedulePeriodic: (Context, PollCadence) -> Unit = EventSyncWorker.Companion::schedulePeriodic,
) : AppHost {

    override val auth: AuthViewModel get() = authModel.auth

    override val isDebugBuild: Boolean = BuildConfig.DEBUG

    override val deviceInfo: String = deviceContext()

    override val appVersion: String =
        formatAppVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString())

    private val _deepLink = MutableStateFlow<DeepLink?>(null)

    /** Destination from a tapped notification; consumed once by FeedScreen (issue #351). */
    override val deepLink: StateFlow<DeepLink?> = _deepLink

    /** Called by the Activity with the destination of its launch or new intent. */
    fun setDeepLink(link: DeepLink?) {
        _deepLink.value = link
    }

    override fun consumeDeepLink() = setDeepLink(null)

    override fun buildAuthUrl(): String = authModel.buildAuthUrl()

    override fun handleAuthCode(code: String, state: String?, sessionCookie: String) =
        authModel.handleAuthCode(code, state, sessionCookie)

    // Runs only after the terms gate and the login, so the notification permission is asked
    // here and not at launch. The periodic sync is registered again on each login, because
    // the session reset cancels it. A failure to schedule must not skip the prompt.
    override suspend fun onAuthenticated(pollCadence: PollCadence) {
        try {
            schedulePeriodic(context, pollCadence)
        } finally {
            permissionPrompt.requestIfNeeded()
        }
    }

    // The UPDATE policy of schedulePeriodic registers the periodic sync again at the new cadence.
    override fun onPollCadenceChanged(pollCadence: PollCadence) {
        schedulePeriodic(context, pollCadence)
    }

    override suspend fun ensureNotificationPermission(): Boolean = permissionPrompt.requestAndAwait()

    override fun runNotificationSync() {
        EventSyncWorker.runOnce(context)
    }
}
